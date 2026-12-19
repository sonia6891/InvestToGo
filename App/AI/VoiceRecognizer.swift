import Foundation
import AVFoundation
import Speech

/// 問怪獸 and 語音記帳: Taiwanese Mandarin speech to text with the Speech framework, on the phone whenever the phone can
/// (`requiresOnDeviceRecognition`), otherwise through Apple's speech service. The audio is only streamed to the
/// recognizer while the person is speaking; it is never recorded to a file, kept or sent to our server.
/// Permission is asked the first time the person taps to speak, never before.
@MainActor final class VoiceRecognizer: ObservableObject {
    enum State: Equatable {
        case idle, listening
        /// 「說完了」 was pressed: no more audio, and the recognizer's last, final words are still on their way.
        case finishing
        /// Speech can't be used: why, in the screen's words.
        case blocked(String)
    }

    @Published private(set) var state: State = .idle
    /// What was heard so far; the person may also type or correct it.
    @Published var transcript = ""

    // Voice questions must never send a partial result on an error, cancellation or timeout.
    private(set) var receivedFinal = false
    private let transcriptLimit: Int

    init(transcriptLimit: Int = VoiceEntry.transcriptLimit) {
        self.transcriptLimit = transcriptLimit
    }

    /// Taiwan's Mandarin, with its words for money and dates.
    static let locale = Locale(identifier: "zh-TW")
    /// One go listens at most this long; a sentence about one record is far shorter.
    static let maxSeconds: UInt64 = 30

    private let engine = AVAudioEngine()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var timer: Task<Void, Never>?
    /// Bumped on every start and cancel, so a late result of an earlier go is ignored.
    private var session = 0

    /// Whether this phone has Taiwanese Mandarin recognition at all right now.
    static var available: Bool { SFSpeechRecognizer(locale: locale)?.isAvailable ?? false }

    /// Asks for permission when needed, then listens. `hints` are words the recognizer should expect (the person's
    /// fund names and codes).
    func start(hints: [String]) async {
        guard state != .listening, state != .finishing else { return }
        let starting = session
        guard !Task.isCancelled else { return }
        guard let recognizer = SFSpeechRecognizer(locale: Self.locale), recognizer.isAvailable else {
            state = .blocked(VoiceCopy.unavailable)
            return
        }
        let speech = await Self.speechAllowed()
        guard starting == session, !Task.isCancelled else { return }
        guard speech else { state = .blocked(VoiceCopy.speechDenied); return }
        let mic = await Self.microphoneAllowed()
        guard starting == session, !Task.isCancelled else { return }
        guard mic else { state = .blocked(VoiceCopy.microphoneDenied); return }
        do {
            try begin(recognizer, hints: hints)
        } catch {
            stopAudio()
            task?.cancel()
            task = nil
            state = .blocked(VoiceCopy.failed)
        }
    }

    /// 「說完了」: no more audio; the recognizer still delivers its last, final words.
    func stop() {
        guard state == .listening else { return }
        stopAudio()
        state = .finishing
        // The final words normally come within a moment; should they not, stop waiting and drop any that come later,
        // so they never overwrite what the person has typed since.
        let waiting = session
        timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 3_000_000_000)
            guard !Task.isCancelled, let self, self.state == .finishing, self.session == waiting else { return }
            self.session += 1
            self.task?.cancel()
            self.task = nil
            self.state = .idle
        }
    }

    /// Leaving the screen: stop at once and drop whatever is still coming.
    func cancel() {
        session += 1
        receivedFinal = false
        stopAudio()
        task?.cancel()
        task = nil
        if state == .listening || state == .finishing { state = .idle }
    }

    private func begin(_ recognizer: SFSpeechRecognizer, hints: [String]) throws {
        let audio = AVAudioSession.sharedInstance()
        try audio.setCategory(.record, mode: .measurement, options: .duckOthers)
        try audio.setActive(true, options: .notifyOthersOnDeactivation)
        let request = SFSpeechAudioBufferRecognitionRequest()
        self.request = request
        request.shouldReportPartialResults = true
        if recognizer.supportsOnDeviceRecognition { request.requiresOnDeviceRecognition = true }
        request.addsPunctuation = true
        request.taskHint = .dictation
        request.contextualStrings = Array(hints.prefix(100))
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else { throw VoiceProblem.noMicrophone }
        input.removeTap(onBus: 0)
        input.installTap(onBus: 0, bufferSize: 1024, format: format, block: Self.feed(request))
        engine.prepare()
        try engine.start()
        session += 1
        receivedFinal = false
        transcript = ""
        task?.cancel()
        task = recognizer.recognitionTask(with: request, resultHandler: Self.results(for: self, session: session))
        state = .listening
        timer?.cancel()
        timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: VoiceRecognizer.maxSeconds * 1_000_000_000)
            guard !Task.isCancelled else { return }
            self?.stop()
        }
    }

    /// The microphone, the session and the timer off; the recognition task is left to finish.
    private func stopAudio() {
        timer?.cancel()
        timer = nil
        // Nothing was started: the input node is not touched (asking for it wakes the audio hardware).
        guard request != nil else { return }
        if engine.isRunning { engine.stop() }
        engine.inputNode.removeTap(onBus: 0)
        request?.endAudio()
        request = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private func heard(_ text: String?, done: Bool, final: Bool, session: Int) {
        guard session == self.session else { return }
        if let text, !text.isEmpty { transcript = AIText.prefix(text, utf16: transcriptLimit) }
        if done {
            receivedFinal = final && text?.isEmpty == false
            if state == .listening || state == .finishing { stopAudio(); state = .idle }
            task = nil
            // Nothing after the final words: a later callback of this go is ignored.
            self.session += 1
        }
    }

    // The two callbacks run on the audio and recognizer threads, so they are made outside the main actor and hand
    // the words back to it.

    nonisolated private static func feed(_ request: SFSpeechAudioBufferRecognitionRequest) -> @Sendable (AVAudioPCMBuffer, AVAudioTime) -> Void {
        { buffer, _ in request.append(buffer) }
    }

    nonisolated private static func results(for owner: VoiceRecognizer, session: Int) -> @Sendable (SFSpeechRecognitionResult?, Error?) -> Void {
        { [weak owner] result, error in
            let text = result?.bestTranscription.formattedString
            let final = error == nil && result?.isFinal == true
            let done = error != nil || final
            guard let owner else { return }
            Task { @MainActor in owner.heard(text, done: done, final: final, session: session) }
        }
    }

    nonisolated private static func speechAllowed() async -> Bool {
        switch SFSpeechRecognizer.authorizationStatus() {
        case .authorized: return true
        case .denied, .restricted: return false
        case .notDetermined:
            await AppLock.shared.beginSystemPrompt()
            let status = await withCheckedContinuation { (continuation: CheckedContinuation<SFSpeechRecognizerAuthorizationStatus, Never>) in
                SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0) }
            }
            await AppLock.shared.endSystemPrompt()
            return status == .authorized
        @unknown default: return false
        }
    }

    nonisolated private static func microphoneAllowed() async -> Bool {
        switch AVAudioApplication.shared.recordPermission {
        case .granted: return true
        case .denied: return false
        case .undetermined:
            await AppLock.shared.beginSystemPrompt()
            let allowed = await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
                AVAudioApplication.requestRecordPermission { continuation.resume(returning: $0) }
            }
            await AppLock.shared.endSystemPrompt()
            return allowed
        @unknown default: return false
        }
    }
}

enum VoiceProblem: Error { case noMicrophone }

/// What the voice screen says when speech can't be used. Typing always works instead.
enum VoiceCopy {
    static let unavailable = "這支手機現在不能用語音辨識，可以直接打字。"
    static let speechDenied = "需要允許「語音辨識」才能用說的記帳。可到 iPhone 設定 › 存股獸 打開，或直接打字。"
    static let microphoneDenied = "需要允許使用麥克風才能用說的記帳。可到 iPhone 設定 › 存股獸 打開，或直接打字。"
    static let failed = "麥克風現在不能用，請稍後再試，或直接打字。"
}

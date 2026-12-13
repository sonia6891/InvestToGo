// From design/mascot/v2/realtime/ios/mascot-clips.json, written by animate_render.py (usdz mode) with mascot.usdz;
// export both again together, do not edit by hand.

/// First and last frame of each clip on mascot.usdz's one timeline, 30 frames a second.
enum MascotLiveClipFrames {
    static let frames: [MascotLiveClip: ClosedRange<Int>] = [
        .idle: 0 ... 60, .wave: 61 ... 145, .hop: 146 ... 186, .turn: 187 ... 297,
        .think: 298 ... 388, .lookaround: 389 ... 469, .cheer: 470 ... 542,
    ]
}

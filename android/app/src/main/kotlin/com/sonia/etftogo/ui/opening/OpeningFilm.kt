package com.sonia.etftogo.ui.opening

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView
import com.sonia.etftogo.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 開場動畫片 (iPhone `OpeningFilm`, 使用者 2026-12-13): the opening film the owner had made, played silent and full screen
 * in place of the drawn opening: the whole film (res/raw/opening_v1.mp4, 15 s) on the first launch and on the first
 * launch of each day, skippable with 略過. Neither file has a sound track and [MediaPlayer] asks for no audio focus, so the person's music goes on.
 * 「存股獸」 and its line come in [titleLead] seconds before the end, timed from the film's own clock.
 */
class OpeningFilm internal constructor(
    private val context: Context,
    @RawRes private val raw: Int?,
    private val scope: CoroutineScope,
) {
    /** The one film (使用者 2026-12-13: the whole film every time, no shorter cut). */
    enum class Cut(@RawRes val raw: Int) { FULL(R.raw.opening_v1) }

    companion object {
        /** The name and the line come in this long before the film ends. */
        const val titleLead = 2.4
        /** A film that has not started this long after [play] gives way to the drawn opening. */
        const val startWait = 4.0
    }

    /** The name and the line are on (the last [titleLead] seconds, or the film was skipped to its end). */
    var titled by mutableStateOf(false)
        private set
    /** The film reached its end (or was skipped there): the last frame stays on screen. */
    var finished by mutableStateOf(false)
        private set
    /** The film could not play: the drawn opening takes over. */
    var failed by mutableStateOf(raw == null)
        private set

    private var player: MediaPlayer? = null
    private var prepared = false
    private var wanted = false
    private var started = false
    /** 略過 before the file was ready: run its last moment as soon as it is. */
    private var jumpWhenReady = false
    private var surface: Surface? = null
    private var view: TextureView? = null
    private var videoWidth = 0
    private var videoHeight = 0
    private var watch: Job? = null
    private var clock: Job? = null

    /** The film's view (fills its space, cropping the sides like iPhone's `resizeAspectFill`). Decorative. */
    internal fun textureView(context: Context): TextureView = TextureView(context).also { tv ->
        view = tv
        tv.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = attach(st)
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = crop()
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                player?.setSurface(null)
                surface?.release(); surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> crop() }
    }

    private fun attach(st: SurfaceTexture) {
        if (failed) return
        val s = Surface(st).also { surface = it }
        val existing = player
        if (existing != null) {
            // Back from the background: show the frame it stopped on again.
            existing.setSurface(s)
            if (prepared) { if (finished) runLastMoment() else runCatching { existing.seekTo(existing.currentPosition.toLong(), MediaPlayer.SEEK_CLOSEST) } }
            return
        }
        val raw = raw ?: return
        try {
            player = MediaPlayer().apply {
                setDataSource(context, Uri.parse("android.resource://${context.packageName}/$raw"))
                setSurface(s)
                setVolume(0f, 0f)
                setOnVideoSizeChangedListener { _, w, h -> this@OpeningFilm.videoWidth = w; this@OpeningFilm.videoHeight = h; crop() }
                setOnPreparedListener { prepared = true; if (jumpWhenReady) runLastMoment() else if (wanted) begin() }
                setOnCompletionListener { end() }
                setOnErrorListener { _, _, _ -> fail(); true }
                prepareAsync()
            }
        } catch (_: Exception) {
            fail()
        }
    }

    /** Fills the view with the film and crops what does not fit, centred. */
    private fun crop() {
        val tv = view ?: return
        val vw = tv.width.toFloat(); val vh = tv.height.toFloat()
        if (vw <= 0 || vh <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val scale = maxOf(vw / videoWidth, vh / videoHeight)
        val sx = videoWidth * scale / vw
        val sy = videoHeight * scale / vh
        tv.setTransform(Matrix().apply { setScale(sx, sy, vw / 2, vh / 2) })
    }

    /** Starts the film (once); before the file is ready it starts as soon as it is. */
    fun play() {
        if (failed || wanted) return
        wanted = true
        // It has this long to start, from now, whatever happens to the file.
        watch = scope.launch {
            delay((startWait * 1000).toLong())
            if (finished || failed) return@launch
            val at = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
            if (!started || at < 100) { fail(); return@launch }
        }
        if (prepared) begin()
    }

    private fun begin() {
        val p = player ?: return
        if (started || finished || failed) return
        started = true
        p.start()
        val duration = p.duration.toDouble() / 1000
        // The name and the line, from the film's own clock so a stall never shows them early; and a cap.
        clock = scope.launch {
            val cap = (if (duration > 0) duration else 20.0) + 5
            val since = System.nanoTime()
            while (!finished && !failed) {
                val now = runCatching { p.currentPosition }.getOrDefault(0) / 1000.0
                if (duration <= titleLead || now >= duration - titleLead) titled = true
                if ((System.nanoTime() - since) / 1e9 > cap) { end(); break }
                delay(50)
            }
        }
    }

    /** 略過 on the first launch, or the app sent away part-way: the last frame with the name and the line. */
    fun skipToEnd() {
        if (failed || finished) return
        end()
        if (prepared) runLastMoment() else jumpWhenReady = true
    }

    /**
     * Plays only the film's last moment, so its last frame is drawn and stays (a seek while paused draws nothing on a
     * TextureView before the first frame has played).
     */
    private fun runLastMoment() {
        val p = player ?: return
        runCatching {
            p.seekTo((p.duration - 120).coerceAtLeast(0).toLong(), MediaPlayer.SEEK_CLOSEST)
            p.start()
        }
    }

    private fun end() {
        if (finished || failed) return
        watch?.cancel(); clock?.cancel()
        titled = true
        finished = true
    }

    private fun fail() {
        if (finished || failed) return
        watch?.cancel(); clock?.cancel()
        runCatching { player?.pause() }
        failed = true
    }

    /** Lets the player go (the screen left). */
    internal fun release() {
        watch?.cancel(); clock?.cancel()
        runCatching { player?.release() }
        player = null
        surface?.release(); surface = null
        view = null
    }
}

/** The film for this launch, or a failed one when there is none ([cut] null). Released when the screen goes. */
@Composable
fun rememberOpeningFilm(cut: OpeningFilm.Cut?): OpeningFilm {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val film = remember { OpeningFilm(context, cut?.raw, scope) }
    DisposableEffect(film) { onDispose { film.release() } }
    return film
}

/** The film filling its space. Decorative: hidden from TalkBack. */
@Composable
fun OpeningFilmLayer(film: OpeningFilm, modifier: Modifier = Modifier) {
    AndroidView(factory = { film.textureView(it) }, modifier = modifier.clearAndSetSemantics { })
}

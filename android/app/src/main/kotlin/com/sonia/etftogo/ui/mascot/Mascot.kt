package com.sonia.etftogo.ui.mascot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinMotion
import com.sonia.etftogo.ui.design.ambientAllowed
import com.sonia.etftogo.ui.design.rememberClock
import com.sonia.etftogo.ui.design.sharedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

// 存股獸 (the mascot): the lobby's pre-rendered 3D clips (iPhone `Mascot3D`, App/Lobby/Mascot3D.swift) and the flat
// picture that breathes and hops (iPhone `MascotMotion`). Both decorative.

/** The pre-rendered clips' frame (iPhone `MascotClipGeometry`, written by design/mascot/v2/app_clips.py). */
object MascotClipGeometry {
    /** One frame's box in dp (its pixels are 3×). */
    const val width = 230f
    const val height = 246.7f
    const val scale = 3
    /** Where the feet are across the frame (0…1), and how far the soles are above its bottom (dp). */
    const val feetMiddle = 0.5169f
    const val soleLift = 6.90f
    const val fps = 30
    val frames: Map<MascotClipName, Int> = mapOf(MascotClipName.IDLE to 60, MascotClipName.WAVE to 84, MascotClipName.HOP to 40, MascotClipName.TURN to 110)
}

/** The four clips, as named in the packed files (`mascot-<raw>.clip` in assets). */
enum class MascotClipName(val raw: String) { IDLE("idle"), WAVE("wave"), HOP("hop"), TURN("turn") }

/** One frame of one clip. */
data class MascotSpot(val clip: MascotClipName, val frame: Int) {
    companion object {
        /** The pose every clip starts and ends on. */
        val home = MascotSpot(MascotClipName.IDLE, 0)
    }
}

/** What plays when (iPhone `MascotReel`): mostly breathing, a hop, a wave and a look round now and then; about 22 s a pass. */
object MascotReel {
    val order = listOf(MascotClipName.IDLE, MascotClipName.IDLE, MascotClipName.HOP, MascotClipName.IDLE, MascotClipName.IDLE,
        MascotClipName.WAVE, MascotClipName.IDLE, MascotClipName.IDLE, MascotClipName.IDLE, MascotClipName.TURN)
    fun frames(clip: MascotClipName): Int = maxOf(1, MascotClipGeometry.frames[clip] ?: 1)
    val length: Int get() = order.sumOf(::frames)
    val cycle: Double get() = length.toDouble() / MascotClipGeometry.fps

    /** The frame showing [time] seconds after the reel started. */
    fun at(time: Double): MascotSpot {
        if (!time.isFinite() || time <= 0) return MascotSpot.home
        var n = floor(time * MascotClipGeometry.fps).toInt() % length
        for (clip in order) {
            val count = frames(clip)
            if (n < count) return MascotSpot(clip, n)
            n -= count
        }
        return MascotSpot.home
    }
}

/**
 * One packed clip (iPhone `MascotClipPack`): "MCL1", frames a second (u16), frame count (u16), each frame's length (u32),
 * then the WebP frames back to back; little-endian. Null when the bytes are not one.
 */
class MascotClipPack private constructor(val fps: Int, private val starts: IntArray, private val lengths: IntArray, private val bytes: ByteArray) {
    val count: Int get() = starts.size

    /** Frame [index]'s WebP bytes, or null out of range. */
    fun frameBytes(index: Int): ByteArray? = if (index in 0 until count) bytes.copyOfRange(starts[index], starts[index] + lengths[index]) else null

    /** Frame [index], decoded now (Android decodes WebP itself), or null. */
    fun bitmap(index: Int): Bitmap? = if (index in 0 until count) BitmapFactory.decodeByteArray(bytes, starts[index], lengths[index]) else null

    companion object {
        fun parse(bytes: ByteArray): MascotClipPack? {
            if (bytes.size < 8 || bytes.copyOfRange(0, 4).decodeToString() != "MCL1") return null
            fun u16(at: Int) = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)
            val count = u16(6)
            val tableEnd = 8 + 4 * count
            if (count <= 0 || bytes.size < tableEnd) return null
            val starts = IntArray(count); val lengths = IntArray(count)
            var at = tableEnd
            for (i in 0 until count) {
                var length = 0L
                for (k in 0 until 4) length = length or ((bytes[8 + 4 * i + k].toLong() and 0xff) shl (8 * k))
                if (length <= 0 || at + length > bytes.size) return null
                starts[i] = at; lengths[i] = length.toInt()
                at += length.toInt()
            }
            return MascotClipPack(u16(4), starts, lengths, bytes)
        }
    }
}

/** The packed clips in assets, read once; decoded a frame at a time. */
class MascotClipStore(context: Context) {
    private val packs: Map<MascotClipName, MascotClipPack> = MascotClipName.entries.mapNotNull { clip ->
        runCatching { context.assets.open("mascot-${clip.raw}.clip").use { it.readBytes() } }.getOrNull()
            ?.let(MascotClipPack::parse)?.let { clip to it }
    }.toMap()

    /** All four clips are there, so the lobby can show the 3D mascot; the flat picture otherwise. */
    val available: Boolean get() = packs.size == MascotClipName.entries.size
    fun bitmap(spot: MascotSpot): Bitmap? = packs[spot.clip]?.bitmap(spot.frame)

    companion object {
        @Volatile private var shared: MascotClipStore? = null
        fun of(context: Context): MascotClipStore = shared ?: synchronized(this) {
            shared ?: MascotClipStore(context.applicationContext).also { shared = it }
        }
    }
}

/**
 * The lobby's 3D mascot (iPhone `Mascot3D`): the reel at 30 frames a second, each frame decoded just before it shows,
 * off the main thread; frames asked for faster than they decode are skipped. The home pose while still. The frame is
 * [MascotClipGeometry]'s box; size it with [modifier]. The flat [MascotMotion] when the clips are missing.
 */
@Composable
fun Mascot3D(modifier: Modifier = Modifier, active: Boolean = true) {
    val context = LocalContext.current
    val store = remember { MascotClipStore.of(context) }
    if (!store.available) { MascotMotion(modifier, active); return }
    val motion = SkinMotion.of(LocalSkin.current)
    val moving = active && ambientAllowed()
    val time by rememberClock(moving)
    var image by remember { mutableStateOf(store.bitmap(MascotSpot.home)) }
    var shown by remember { mutableStateOf(MascotSpot.home) }
    LaunchedEffect(store, moving) {
        if (!moving) {
            if (shown != MascotSpot.home) { image = withContext(Dispatchers.Default) { store.bitmap(MascotSpot.home) } ?: image; shown = MascotSpot.home }
            return@LaunchedEffect
        }
        snapshotFlow { MascotReel.at(motion.clock(time.toDouble())) }.collectLatest { spot ->
            if (spot == shown) return@collectLatest
            val next = withContext(Dispatchers.Default) { store.bitmap(spot) }
            if (next != null) image = next
            shown = spot
        }
    }
    val bitmap = image
    Box(modifier.clearAndSetSemantics { }) {
        if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
    }
}

/** One moment of the flat mascot's loop (iPhone `MascotPose`): scaled from its feet, tilted about them and lifted (dp). */
data class MascotPose(val scaleX: Float = 1f, val scaleY: Float = 1f, val tilt: Float = 0f, val lift: Float = 0f) {
    companion object {
        val still = MascotPose()
        const val cycle = 5.0
        const val hopStart = 3.7
        const val hopLength = 0.9

        fun at(time: Double): MascotPose {
            val t = time % cycle
            val h = (t - hopStart) / hopLength
            val calm = if (h >= 0 && h < 1) 1 - sin(PI * h) else 1.0
            val breath = calm * sin(2 * PI * t / 1.25)
            val sway = calm * sin(2 * PI * t / cycle)
            var pose = MascotPose((1 - 0.012 * breath).toFloat(), (1 + 0.02 * breath).toFloat(), (2.5 * sway).toFloat(), 0f)
            if (h < 0 || h >= 1) return pose
            val squash: Double
            if (h < 0.2) {
                squash = sin(PI / 2 * h / 0.2)
            } else if (h < 0.75) {
                val k = (h - 0.2) / 0.55
                squash = cos(PI * k) * (1 - k.pow(4))
                pose = pose.copy(lift = (22 * sin(PI * k)).toFloat())
            } else {
                squash = 0.8 * sin(PI * (h - 0.75) / 0.25)
            }
            return pose.copy(scaleX = pose.scaleX + (0.08 * squash).toFloat(), scaleY = pose.scaleY - (0.1 * squash).toFloat())
        }
    }
}

/**
 * The flat mascot picture, alive (iPhone `MascotMotion`): it breathes, sways a little and hops every few seconds. Still
 * when motion is not allowed or [active] is false (the opening's own drop).
 */
@Composable
fun MascotMotion(modifier: Modifier = Modifier, active: Boolean = true) {
    val motion = SkinMotion.of(LocalSkin.current)
    val moving = active && ambientAllowed()
    val time by rememberClock(moving)
    val density = LocalDensity.current
    val id = sharedImage("Mascot") ?: return
    Image(painterResource(id), null, modifier.clearAndSetSemantics { }.graphicsLayer {
        val pose = if (moving) MascotPose.at(motion.clock(time.toDouble())) else MascotPose.still
        transformOrigin = TransformOrigin(0.5f, 1f)
        scaleX = pose.scaleX; scaleY = pose.scaleY; rotationZ = pose.tilt
        translationY = -with(density) { pose.lift.dp.toPx() }
    }, contentScale = ContentScale.Fit)
}

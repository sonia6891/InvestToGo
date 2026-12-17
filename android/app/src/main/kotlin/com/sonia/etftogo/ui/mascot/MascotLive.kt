package com.sonia.etftogo.ui.mascot

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.DisposableEffect
import com.google.android.filament.ColorGrading
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.ToneMapper
import com.google.android.filament.gltfio.Animator
import io.github.sceneview.createView
import io.github.sceneview.environment.Environment
import io.github.sceneview.math.Color
import io.github.sceneview.math.Direction
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberView
import com.sonia.etftogo.ui.design.ambientAllowed
import io.github.sceneview.ModelLoadState
import io.github.sceneview.SceneView
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Scale
import io.github.sceneview.node.ModelNode
import io.github.sceneview.node.Node
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelLoadState
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.SurfaceType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where the camera stands so the live mascot fills [MascotClipGeometry]'s box as the pre-rendered frames do: the model
 * is scaled to one unit tall with its soles on y = 0, seen from [elevation] degrees up through a [fov]-degree lens.
 */
object MascotLiveCamera {
    const val fov = 26.0
    const val elevation = 11.0
    /** The mascot's height as a share of the frame's height, and the soles above the frame's foot (both of the box). */
    const val heightShare = 0.96
    /** The film's vertical size Filament's lens projection assumes (35 mm film), so [focalLength] gives [fov]. */
    const val filmHeight = 24.0

    val focalLength: Double get() = filmHeight / 2 / tan(Math.toRadians(fov / 2))
    /** Visible height (units) at the target, so the 1-unit mascot takes [heightShare] of it. */
    val viewHeight: Double get() = 1 / heightShare
    val distance: Double get() = viewHeight / 2 / tan(Math.toRadians(fov / 2))
    /** The point looked at: the middle of the view, which puts the soles [MascotClipGeometry.soleLift] above the foot. */
    val target: Double get() = viewHeight / 2 - MascotClipGeometry.soleLift / MascotClipGeometry.height * viewHeight
    val eye: Triple<Double, Double, Double>
        get() {
            val e = Math.toRadians(elevation)
            return Triple(0.0, target + distance * sin(e), distance * cos(e))
        }
}

/**
 * The real-time 3D 存股獸 (使用者 2026-12-13): one GLB with seven clips, played as the approved preview page plays them —
 * idle on a loop, an action now and then, a wave or a hop on a tap, a finger drag spins it all the way round and it turns
 * back to the front five seconds after. Still on idle's first frame while motion isn't allowed (減少動態, 省電模式, UI
 * tests, the lobby off screen). [fallback] (the pre-rendered frames) shows until the model is drawn, and for good if it
 * fails to load or the phone can't draw it.
 */
/**
 * The Android emulator: its software GPU (SwiftShader) cannot compile Filament's FXAA program, and Filament then aborts
 * the whole app a few seconds into the lobby (API 36 emulator, 2026-12-17: 「OpenGL program fxaa failed to link or
 * compile」). There the pre-rendered frames stay; phones draw the 3D as before.
 */
internal val emulatorGpu: Boolean by lazy {
    android.os.Build.HARDWARE in setOf("ranchu", "goldfish") || android.os.Build.FINGERPRINT.startsWith("generic") ||
        android.os.Build.PRODUCT.startsWith("sdk_gphone")
}

@Composable
fun MascotLive(modifier: Modifier = Modifier, active: Boolean = true, fallback: @Composable () -> Unit) {
    // `--mascot-live` still draws it on an emulator, for checking the 3D on one with the host's GPU.
    if (emulatorGpu && !LocalLiveMascotInTests.current) { Box(modifier.clearAndSetSemantics { }) { fallback() }; return }
    // The 3D engine starts after the lobby's first frames are up (it takes the main thread a second or two), so the
    // lobby opens as fast as before, on the pre-rendered frames.
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        kotlinx.coroutines.delay(MascotLiveSpec.startDelayMillis)
        started = true
    }
    if (!started) Box(modifier.clearAndSetSemantics { }) { fallback() }
    else MascotLiveScene(modifier, active, fallback)
}

@Composable
private fun MascotLiveScene(modifier: Modifier, active: Boolean, fallback: @Composable () -> Unit) {
    val moving = active && (ambientAllowed() || LocalLiveMascotInTests.current)
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val state = rememberModelLoadState(modelLoader, MascotLiveSpec.asset)
    var drawn by remember { mutableStateOf(false) }
    val failed = state is ModelLoadState.Failed

    val spin = remember { MascotSpin() }
    var director by remember { mutableStateOf<MascotDirector?>(null) }
    var anim by remember { mutableStateOf<Animator?>(null) }
    var clipIndex by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var turntable by remember { mutableStateOf<Node?>(null) }
    var clock by remember { mutableStateOf(0.0) }
    var lastFrame by remember { mutableStateOf(0L) }
    var tapAsked by remember { mutableStateOf(false) }

    // Back to the home pose, facing front, whenever motion stops.
    LaunchedEffect(moving, anim) {
        if (!moving) {
            spin.reset()
            anim?.let { a -> clipIndex[MascotLiveSpec.idle]?.let { a.applyAnimation(it, 0f) } }
            turntable?.rotation = Rotation(y = 0f)
        } else {
            director = clipIndex.takeIf { it.isNotEmpty() }?.let { idx ->
                MascotDirector(idx.mapValues { (_, i) -> anim!!.getAnimationDuration(i).toDouble() }).also { clock = 0.0 }
            }
        }
    }

    // The page's light (lobby3d.html, tuned against the pre-rendered frames): no tone curve, a little less saturated,
    // a weak room light plus a sky/ground hemisphere (both folded into the image light), and three directional lights.
    // Declared before the view so it is freed after it.
    val grading = remember(engine) {
        ColorGrading.Builder().toneMapper(ToneMapper.Linear()).saturation(MascotLiveLight.saturation).build(engine)
    }
    DisposableEffect(grading) { onDispose { engine.destroyColorGrading(grading) } }
    val view = rememberView(engine) { createView(engine).apply { colorGrading = grading } }
    val environmentLoader = rememberEnvironmentLoader(engine)
    val neutral = rememberEnvironment(environmentLoader, isOpaque = false)
    val environment = rememberEnvironment(environmentLoader, isOpaque = false, key = neutral) {
        Environment(indirectLight = IndirectLight.Builder().apply { neutral.indirectLight?.reflectionsTexture?.let { reflections(it) } }
            .irradiance(3, MascotLiveLight.irradiance()).intensity(MascotLiveLight.room).build(engine))
    }

    val density = LocalDensity.current
    Box(modifier.clearAndSetSemantics { }) {
        if (!drawn || failed) fallback()
        if (!failed) {
            val camera = rememberCameraNode(engine) {
                val (x, y, z) = MascotLiveCamera.eye
                position = Position(x.toFloat(), y.toFloat(), z.toFloat())
                lookAt(Position(0f, MascotLiveCamera.target.toFloat(), 0f))
                focalLength = MascotLiveCamera.focalLength
                // Exposure 1: a directional light's lux then lights a surface as three.js's intensity does (both albedo·E/π).
                setExposure(1f)
            }
            SceneView(
                modifier = Modifier.fillMaxSize(),
                surfaceType = SurfaceType.TextureSurface,
                engine = engine,
                modelLoader = modelLoader,
                environmentLoader = environmentLoader,
                view = view,
                environment = environment,
                mainLightNode = null,
                fillLightNode = null,
                isOpaque = false,
                autoCenterContent = false,
                cameraNode = camera,
                cameraManipulator = null,
                onGestureListener = null,
                onFrame = { if (turntable != null && anim != null) drawn = true },
                onAnimationFrame = if (moving && anim != null) { now ->
                    val dt = if (lastFrame == 0L) 0.0 else ((now - lastFrame) / 1e9).coerceIn(0.0, 0.1)
                    lastFrame = now
                    clock += dt
                    val d = director
                    val a = anim
                    if (d != null && a != null) {
                        if (tapAsked) { tapAsked = false; spin.halt(); d.tap(clock) }
                        d.update(clock, allowAuto = !spin.dragging)
                        spin.step(dt, clock)
                        val pose = d.pose(clock)
                        clipIndex[pose.clip]?.let { a.applyAnimation(it, pose.time.toFloat()) }
                        val from = pose.from?.let { clipIndex[it] }
                        if (from != null) a.applyCrossFade(from, pose.fromTime.toFloat(), pose.weight.toFloat())
                        turntable?.rotation = Rotation(y = Math.toDegrees(spin.angle).toFloat())
                    }
                } else null,
            ) {
                for (l in MascotLiveLight.lights) {
                    LightNode(type = LightManager.Type.DIRECTIONAL, intensity = l.intensity, direction = l.direction,
                        color = l.linear, apply = { castShadows(l.shadows) })
                }
                val ready = state as? ModelLoadState.Ready
                if (ready != null) {
                    Node(apply = { turntable = this }) {
                        ModelNode(modelInstance = ready.instance, autoAnimate = false, apply = {
                            isShadowCaster = true
                            isShadowReceiver = true
                            // One unit tall, soles on the turntable, centred over its axis.
                            val box = boundingBox
                            val h = box.halfExtent[1] * 2
                            val s = if (h > 0) 1f / h else 1f
                            scale = Scale(s)
                            position = Position(-box.center[0] * s, -(box.center[1] - box.halfExtent[1]) * s, -box.center[2] * s)
                            val idx = (0 until animator.animationCount).associateBy { animator.getAnimationName(it) }
                            idx[MascotLiveSpec.idle]?.let { animator.applyAnimation(it, 0f) }
                            clipIndex = idx
                            anim = animator
                        })
                    }
                }
            }
            // Touch: a sideways drag spins it, a quick tap plays an action; an up-and-down drag is left to the page.
            if (moving) Box(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = System.nanoTime()
                    var total = androidx.compose.ui.geometry.Offset.Zero
                    var horizontal = false
                    val slop = viewConfiguration.touchSlop
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.positionChange()
                        total += delta
                        val now = clock
                        if (!horizontal && abs(total.x) > slop && abs(total.x) > abs(total.y)) { horizontal = true; spin.press(now) }
                        if (!horizontal && abs(total.y) > slop) break // a scroll: the page takes it
                        if (horizontal) { spin.drag(delta.x / density.density, now); change.consume() }
                        if (!change.pressed) {
                            if (horizontal) spin.release(now)
                            else if ((System.nanoTime() - start) / 1e9 < MascotLiveSpec.tapTime && total.getDistance() / density.density < MascotLiveSpec.tapSlop &&
                                MascotLiveHit.contains(down.position.x / size.width, down.position.y / size.height)) {
                                tapAsked = true; change.consume()
                            }
                            break
                        }
                    }
                }
            })
        }
    }
}

/**
 * The light of the approved preview page (design/mascot/v2/realtime/lobby3d.html, 2026-12-13, matched to the pre-rendered
 * frames): three.js numbers, which carry over because the camera's exposure is 1 (see [MascotLive]).
 */
object MascotLiveLight {
    data class Light(val srgb: Int, val intensity: Float, val from: Position, val shadows: Boolean = false) {
        /** Shining at the middle of the 1-unit-tall model. */
        val direction: Direction get() {
            val x = -from.x; val y = 0.5f - from.y; val z = -from.z
            val l = kotlin.math.sqrt(x * x + y * y + z * z)
            return Direction(x / l, y / l, z / l)
        }
        val linear: Color get() = Color(toLinear(srgb shr 16), toLinear(srgb shr 8), toLinear(srgb), 1f)
    }

    /** Key from the upper left front (casting the mascot's shadow on itself), a cool fill from the right, a warm rim behind. */
    val lights = listOf(
        Light(0xffedd1, 3.2f, Position(-1.6f, 3.0f, 2.2f), shadows = true),
        Light(0xd9e6ff, 0.6f, Position(2.0f, 0.6f, 1.8f)),
        Light(0xffdb9e, 2.4f, Position(0.8f, 1.6f, -2.2f)),
    )
    const val sky = 0xfff1dd
    const val ground = 0x2a241e
    const val hemisphere = 1.0f
    /** The room light's strength (three.js RoomEnvironment at 0.12): the image light's intensity, reflections included. */
    const val room = 0.12f
    /** The fur's colour pulled 10 % toward grey. */
    const val saturation = 0.9f

    /** SceneView's neutral image light (assets/environments/neutral/sh.txt in 4.79.0): 9 bands, grey, Filament's pre-scaled form. */
    private val neutral = floatArrayOf(0.976625383f, 0.552805722f, 0.022355316f, -0.031812120f, -0.059246447f, 0.062930234f,
        0.027763259f, 0.177627459f, 0.086373799f)

    fun toLinear(channel: Int): Float {
        val c = (channel and 0xff) / 255f
        return if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    }

    /**
     * The image light's irradiance, 3 bands × RGB in Filament's pre-scaled form (evaluated as L00 + L1-1·y + …): the
     * neutral room, plus the hemisphere — three.js lights a surface facing n with mix(ground, sky, (1 + n.y) / 2), i.e. a
     * constant (sky + ground) / 2 and a y term (sky − ground) / 2, over π — divided by [room] since the intensity scales it back.
     */
    fun irradiance(): FloatArray {
        val out = FloatArray(27)
        for (band in 0 until 9) for (c in 0 until 3) out[band * 3 + c] = neutral[band]
        for (c in 0 until 3) {
            val shift = 16 - 8 * c
            val s = toLinear(sky shr shift); val g = toLinear(ground shr shift)
            out[c] += hemisphere * (s + g) / 2 / Math.PI.toFloat() / room
            out[3 + c] += hemisphere * (s - g) / 2 / Math.PI.toFloat() / room
        }
        return out
    }
}

/** `--ui-testing --mascot-live` (iPhone's flag): let the live mascot move under UI tests (they otherwise keep it still). */
val LocalLiveMascotInTests = androidx.compose.runtime.compositionLocalOf { false }

/** The part of the frame a tap counts on (the page hit-tests a cylinder round the body): the middle, from the soles up. */
object MascotLiveHit {
    fun contains(x: Float, y: Float): Boolean = x in 0.25f..0.75f && y in 0.12f..0.98f
}

package com.music.bitchord.ui.haptics

import android.content.Context
import android.database.ContentObserver
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.concurrent.atomic.AtomicBoolean

actual class Haptics internal constructor(context: Context) {
    private val app = context.applicationContext

    actual fun play(haptic: Haptic) {
        if (!HapticsSettings.enabled) return
        if (HapticDevice.of(app)?.play(haptic) == true) PlaybackHapticGate.mark()
    }

    actual fun playPlayback(haptic: Haptic) {
        if (!HapticsSettings.enabled) return
        if (PlaybackHapticGate.recent()) return
        if (HapticDevice.of(app)?.play(haptic) == true) PlaybackHapticGate.mark()
    }
}

private object PlaybackHapticGate {
    private const val WINDOW_MS = 600L

    @Volatile private var lastAt = 0L

    fun mark() {
        lastAt = SystemClock.uptimeMillis()
    }

    fun recent(): Boolean = SystemClock.uptimeMillis() - lastAt < WINDOW_MS
}

fun hapticsFor(context: Context): Haptics = Haptics(context)

@Composable
actual fun rememberHaptics(): Haptics {
    val context = LocalContext.current
    return remember(context) { Haptics(context) }
}

private class Beat(val kind: Kind, val scale: Float, val gapMs: Long) {
    enum class Kind(val pulseMs: Long, val amplitude: Int) {
        Tick(5, 145),
        LowTick(8, 130),
        Click(10, 235),
        Thud(14, 250),
        QuickRise(11, 175),
    }
}

private fun rhythmOf(haptic: Haptic): List<Beat> = when (haptic) {
    Haptic.Tick -> listOf(Beat(Beat.Kind.Tick, 0.58f, 0))
    Haptic.Tap -> listOf(Beat(Beat.Kind.Click, 0.78f, 0))
    Haptic.Select -> listOf(Beat(Beat.Kind.Click, 0.92f, 0))
    Haptic.ToggleOn -> listOf(
        Beat(Beat.Kind.LowTick, 0.52f, 0),
        Beat(Beat.Kind.Click, 0.96f, 28),
    )
    Haptic.ToggleOff -> listOf(
        Beat(Beat.Kind.Click, 0.72f, 0),
        Beat(Beat.Kind.LowTick, 0.38f, 26),
    )
    Haptic.SkipNext -> listOf(
        Beat(Beat.Kind.Tick, 0.55f, 0),
        Beat(Beat.Kind.Click, 0.94f, 30),
    )
    Haptic.SkipPrevious -> listOf(
        Beat(Beat.Kind.Click, 0.94f, 0),
        Beat(Beat.Kind.Tick, 0.55f, 30),
    )
    Haptic.Resume -> listOf(
        Beat(Beat.Kind.LowTick, 0.56f, 0),
        Beat(Beat.Kind.Click, 0.98f, 34),
    )
    Haptic.Pause -> listOf(
        Beat(Beat.Kind.Click, 0.88f, 0),
        Beat(Beat.Kind.LowTick, 0.44f, 32),
    )
    Haptic.Expand -> listOf(
        Beat(Beat.Kind.QuickRise, 0.55f, 0),
        Beat(Beat.Kind.Click, 0.84f, 26),
    )
    Haptic.Slam -> listOf(
        Beat(Beat.Kind.Thud, 1.0f, 0),
        Beat(Beat.Kind.LowTick, 0.58f, 36),
    )
    Haptic.TrackChange -> listOf(Beat(Beat.Kind.LowTick, 0.65f, 0))
    Haptic.ScrubTick -> listOf(Beat(Beat.Kind.Tick, 0.38f, 0))
    Haptic.EdgeBump -> listOf(Beat(Beat.Kind.Thud, 0.74f, 0))
}

private class PrimitiveSupport(
    val base: Boolean,
    val lowTick: Boolean,
    val thud: Boolean,
    val quickRise: Boolean,
)

private class HapticDevice private constructor(
    private val vibrator: Vibrator,
    private val primitiveSupport: PrimitiveSupport?,
    private val canScaleAmplitude: Boolean,
    private val systemHapticsEnabled: () -> Boolean,
) {
    private val compiled = HashMap<Haptic, VibrationEffect>()

    fun play(haptic: Haptic): Boolean {
        if (!systemHapticsEnabled()) return false
        val effect = synchronized(compiled) {
            compiled.getOrPut(haptic) { compile(haptic, rhythmOf(haptic)) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            TouchVibration.send(vibrator, effect)
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, LEGACY_ATTRIBUTES)
        }
        return true
    }

    private fun compile(haptic: Haptic, beats: List<Beat>): VibrationEffect = when {
        primitiveSupport?.base == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            Primitives.compose(beats, primitiveSupport)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
            Predefined.forHaptic(haptic)
        canScaleAmplitude ->
            waveform(beats, coarse = false)
        else ->
            waveform(beats.outerTwo(), coarse = true)
    }

    private fun waveform(beats: List<Beat>, coarse: Boolean): VibrationEffect {
        val timings = LongArray(beats.size * 2)
        val amplitudes = IntArray(beats.size * 2)
        beats.forEachIndexed { i, beat ->
            timings[i * 2] = if (coarse) beat.gapMs.coerceAtLeast(if (i == 0) 0 else 20) else beat.gapMs
            timings[i * 2 + 1] = if (coarse) coarsePulseMs(beat) else beat.kind.pulseMs
            amplitudes[i * 2] = 0
            amplitudes[i * 2 + 1] = (beat.kind.amplitude * beat.scale).toInt().coerceIn(1, 255)
        }
        return if (coarse) {
            VibrationEffect.createWaveform(timings, -1)
        } else {
            VibrationEffect.createWaveform(timings, amplitudes, -1)
        }
    }

    private fun coarsePulseMs(beat: Beat): Long =
        (beat.kind.pulseMs * 2.5f * (0.6f + 0.4f * beat.scale)).toLong().coerceIn(18, 36)

    companion object {
        private fun List<Beat>.outerTwo(): List<Beat> =
            if (size > 2) listOf(first(), last()) else this

        private val LEGACY_ATTRIBUTES by lazy {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        }

        @Volatile
        private var instance: HapticDevice? = null

        @Volatile
        private var probed = false

        fun of(app: Context): HapticDevice? {
            instance?.let { return it }
            synchronized(this) {
                if (probed) return instance
                probed = true
                instance = probe(app)
                return instance
            }
        }

        private fun probe(app: Context): HapticDevice? {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Vibrator::class.java)
            }
            if (vibrator == null || !vibrator.hasVibrator()) return null

            val primitiveSupport = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Primitives.probe(vibrator)
            } else {
                null
            }

            return HapticDevice(
                vibrator = vibrator,
                primitiveSupport = primitiveSupport,
                canScaleAmplitude = vibrator.hasAmplitudeControl(),
                systemHapticsEnabled = systemHapticsWatcher(app),
            )
        }

        @Suppress("DEPRECATION")
        private fun systemHapticsWatcher(app: Context): () -> Boolean {
            val resolver = app.contentResolver
            val uri = Settings.System.getUriFor(Settings.System.HAPTIC_FEEDBACK_ENABLED)
            fun read() = Settings.System.getInt(
                resolver,
                Settings.System.HAPTIC_FEEDBACK_ENABLED,
                1,
            ) != 0

            val enabled = AtomicBoolean(read())
            val observer = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    enabled.set(read())
                }
            }
            runCatching { resolver.registerContentObserver(uri, false, observer) }
            return { enabled.get() }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private object Primitives {
    fun probe(vibrator: Vibrator): PrimitiveSupport {
        val base = vibrator.areAllPrimitivesSupported(
            VibrationEffect.Composition.PRIMITIVE_TICK,
            VibrationEffect.Composition.PRIMITIVE_CLICK,
        )
        if (!base) return PrimitiveSupport(base = false, lowTick = false, thud = false, quickRise = false)
        val lowTick = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
        val thud = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)
        val quickRise = vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE)
        return PrimitiveSupport(base = true, lowTick = lowTick, thud = thud, quickRise = quickRise)
    }

    fun compose(beats: List<Beat>, support: PrimitiveSupport): VibrationEffect {
        var composition = VibrationEffect.startComposition()
        beats.forEach { beat ->
            composition = composition.addPrimitive(
                beat.kind.primitive(support),
                beat.scale.coerceIn(0f, 1f),
                beat.gapMs.toInt(),
            )
        }
        return composition.compose()
    }

    private fun Beat.Kind.primitive(support: PrimitiveSupport): Int = when (this) {
        Beat.Kind.Tick -> VibrationEffect.Composition.PRIMITIVE_TICK
        Beat.Kind.Click -> VibrationEffect.Composition.PRIMITIVE_CLICK
        Beat.Kind.LowTick -> if (support.lowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK
        } else {
            VibrationEffect.Composition.PRIMITIVE_TICK
        }
        Beat.Kind.Thud -> if (support.thud && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibrationEffect.Composition.PRIMITIVE_THUD
        } else {
            VibrationEffect.Composition.PRIMITIVE_CLICK
        }
        Beat.Kind.QuickRise -> if (support.quickRise) {
            VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
        } else {
            VibrationEffect.Composition.PRIMITIVE_TICK
        }
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
private object Predefined {
    fun forHaptic(haptic: Haptic): VibrationEffect = when (haptic) {
        Haptic.Tick, Haptic.TrackChange, Haptic.ScrubTick ->
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        Haptic.Tap, Haptic.Select, Haptic.ToggleOff, Haptic.Pause, Haptic.SkipPrevious ->
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        Haptic.ToggleOn, Haptic.Resume, Haptic.SkipNext, Haptic.Expand ->
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
        Haptic.Slam, Haptic.EdgeBump ->
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object TouchVibration {
    private val attributes: VibrationAttributes = VibrationAttributes.Builder()
        .setUsage(VibrationAttributes.USAGE_TOUCH)
        .build()

    fun send(vibrator: Vibrator, effect: VibrationEffect) {
        vibrator.vibrate(effect, attributes)
    }
}

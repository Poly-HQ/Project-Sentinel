package com.music.bitchord.playback

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import com.music.bitchord.playback.audio.AudioBlock
import com.music.bitchord.playback.audio.SentinelDspNative
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class MusicHapticsEngine(context: Context) {
    @Volatile var enabled: Boolean = false
    @Volatile var intensity: Int = 1
    @Volatile var mode: Int = 1

    private val appContext = context.applicationContext
    private val vibrator: Vibrator? by lazy {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Vibrator::class.java)
        }
        v?.takeIf { it.hasVibrator() }
    }
    private val thread = HandlerThread("sentinel-music-haptics", -4).apply { start() }
    private val handler = Handler(thread.looper)

    private var nativeHandle: Long = 0L
    private val nativeEvents = IntArray(MAX_EVENTS * 4)

    private var sampleRate = 48_000
    private var subLpf = Biquad()
    private var kickBpf = Biquad()
    private var snareBpf = Biquad()
    private var subSqAcc = 0f
    private var kickSqAcc = 0f
    private var snareSqAcc = 0f
    private var fullSqAcc = 0f
    private var hopAcc = 0
    private var sampleClock = 0L
    private var subEnv = 0.015f
    private var kickEnv = 0.015f
    private var snareEnv = 0.015f
    private var bassRatioEma = 0.30f
    private var subDensityEma = 0f
    private var rhythmScore = 0f
    private var lastKickInterval = 0f
    private var danceFactor = 0f
    private var prevSubRms = 0f
    private var prevKickRms = 0f
    private var prevSnareRms = 0f
    private var lastKickSample = 0L
    private var lastSnareSample = 0L
    private var lastRumbleSample = 0L
    private var lastAnySample = 0L
    @Volatile private var lastScheduledAtMs = 0L

    private val canComposeBase: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vibrator?.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK,
            ) == true
    }
    private val hasLowTick: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK) == true
    }
    private val hasThud: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD) == true
    }
    private val hasAmplitudeControl: Boolean by lazy {
        vibrator?.hasAmplitudeControl() == true
    }

    fun configure(sampleRate: Int) {
        if (sampleRate <= 0) return
        this.sampleRate = sampleRate
        if (SentinelDspNative.available) {
            if (nativeHandle == 0L) {
                nativeHandle = runCatching { SentinelDspNative.nativeCreateHaptics(sampleRate) }.getOrDefault(0L)
            } else {
                runCatching { SentinelDspNative.nativeResetHaptics(nativeHandle, sampleRate) }
            }
        }
        subLpf.configureLowpass(sampleRate.toFloat(), 95f, 0.707f)
        kickBpf.configureBandpass(sampleRate.toFloat(), 110f, 1.05f)
        snareBpf.configureBandpass(sampleRate.toFloat(), 950f, 0.55f)
        reset()
    }

    fun reset() {
        if (nativeHandle != 0L && SentinelDspNative.available) {
            runCatching { SentinelDspNative.nativeResetHaptics(nativeHandle, sampleRate) }
        }
        subLpf.reset()
        kickBpf.reset()
        snareBpf.reset()
        subSqAcc = 0f
        kickSqAcc = 0f
        snareSqAcc = 0f
        fullSqAcc = 0f
        hopAcc = 0
        sampleClock = 0L
        subEnv = 0.015f
        kickEnv = 0.015f
        snareEnv = 0.015f
        bassRatioEma = 0.30f
        subDensityEma = 0f
        rhythmScore = 0f
        lastKickInterval = 0f
        danceFactor = 0f
        prevSubRms = 0f
        prevKickRms = 0f
        prevSnareRms = 0f
        lastKickSample = 0L
        lastSnareSample = 0L
        lastRumbleSample = 0L
        lastAnySample = 0L
        lastScheduledAtMs = 0L
    }

    fun flushPending() {
        handler.removeCallbacksAndMessages(HAPTIC_TOKEN)
        reset()
    }

    fun observe(block: AudioBlock, leadUs: Long = 0L, outputLatencyMs: Long = 0L) {
        if (!enabled || block.frameCount <= 0 || block.channelCount <= 0) return
        val channels = block.channelCount
        val samples = block.samples
        val maxFrames = minOf(block.frameCount, samples.size / channels)
        if (maxFrames <= 0) return
        val nowUptime = SystemClock.uptimeMillis()
        val baseDelayMs = (leadUs / 1000L) + outputLatencyMs - ACTUATOR_SPINUP_MS

        if (nativeHandle != 0L && SentinelDspNative.available) {
            val count = runCatching {
                SentinelDspNative.nativeProcessHaptics(
                    nativeHandle,
                    samples,
                    maxFrames,
                    channels,
                    intensity,
                    mode,
                    nativeEvents,
                )
            }.getOrDefault(0)
            for (i in 0 until count) {
                val o = i * 4
                val sampleOffset = nativeEvents[o]
                val kind = nativeEvents[o + 1]
                val strength = nativeEvents[o + 2] / 1000f
                val durationMs = nativeEvents[o + 3]
                val offsetMs = (sampleOffset * 1000L) / sampleRate.coerceAtLeast(1)
                schedule(kind, strength, durationMs, nowUptime + (baseDelayMs + offsetMs).coerceIn(0L, MAX_DELAY_MS))
            }
            return
        }

        val gain = when (intensity) {
            0 -> 0.65f
            2 -> 1.18f
            else -> 0.92f
        }
        val sensitivity = when (intensity) {
            0 -> 1.35f
            2 -> 0.92f
            else -> 1.12f
        }
        val hopFrames = (sampleRate / 120).coerceAtLeast(128)

        var frame = 0
        while (frame < maxFrames) {
            val base = frame * channels
            val mono = if (channels >= 2) (samples[base] + samples[base + 1]) * 0.5f else samples[base]
            val sub = subLpf.process(mono)
            val kick = kickBpf.process(mono)
            val snare = snareBpf.process(mono)
            subSqAcc += sub * sub
            kickSqAcc += kick * kick
            snareSqAcc += snare * snare
            fullSqAcc += mono * mono
            hopAcc++
            sampleClock++

            if (hopAcc >= hopFrames) {
                val inv = 1f / hopAcc
                val subRms = sqrt(subSqAcc * inv)
                val kickRms = sqrt(kickSqAcc * inv)
                val snareRms = sqrt(snareSqAcc * inv)
                val fullRms = sqrt(fullSqAcc * inv)
                subSqAcc = 0f
                kickSqAcc = 0f
                snareSqAcc = 0f
                fullSqAcc = 0f
                hopAcc = 0

                subEnv += 0.035f * (subRms - subEnv)
                kickEnv += 0.05f * (kickRms - kickEnv)
                snareEnv += 0.06f * (snareRms - snareEnv)

                val bassRatio = ((subRms + kickRms) / (fullRms + 0.025f)).coerceIn(0f, 1.5f)
                bassRatioEma += 0.008f * (bassRatio - bassRatioEma)
                val subHot = if (subRms > 0.105f) 1f else 0f
                subDensityEma += 0.012f * (subHot - subDensityEma)
                val sinceKickSec = (sampleClock - lastKickSample).toFloat() / sampleRate.coerceAtLeast(1)
                if (sinceKickSec > 0.75f) {
                    rhythmScore = (rhythmScore - 0.0045f).coerceAtLeast(0f)
                }
                val rawTarget = (
                    ((bassRatioEma - 0.36f) * 1.9f).coerceIn(0f, 1f) * 0.45f +
                        rhythmScore * 0.35f +
                        (subDensityEma * 1.4f).coerceIn(0f, 1f) * 0.20f
                    ).coerceIn(0f, 1f)
                val targetDance = if (mode == 2) 1f else rawTarget
                val rate = if (targetDance > danceFactor) 0.018f else 0.006f
                danceFactor += rate * (targetDance - danceFactor)
                val df = if (mode == 2) 1f else danceFactor.coerceIn(0f, 1f)

                val globalCooldown = (sampleRate * (0.135f - 0.057f * df)).toLong()
                val kickCooldown = (sampleRate * (0.185f - 0.077f * df)).toLong()
                val snareCooldown = (sampleRate * (0.200f - 0.045f * df)).toLong()
                val rumbleCooldown = (sampleRate * (0.250f - 0.150f * df)).toLong()

                val subDelta = (subRms - prevSubRms).coerceAtLeast(0f)
                val kickDelta = (kickRms - prevKickRms).coerceAtLeast(0f)
                val snareDelta = (snareRms - prevSnareRms).coerceAtLeast(0f)
                prevSubRms = subRms
                prevKickRms = kickRms
                prevSnareRms = snareRms

                val bassScore = kickDelta + subDelta * 1.1f
                val bassThresh = (kickEnv * (0.62f - 0.20f * df)).coerceAtLeast(0.038f - 0.012f * df) * sensitivity
                val kickRmsGate = 0.068f - 0.018f * df
                val subRmsGate = 0.078f - 0.018f * df
                val kickGain = gain * (0.90f + 0.46f * df)
                val snareScore = snareDelta
                val snareThresh = (snareEnv * 0.72f).coerceAtLeast(0.042f) * sensitivity
                val rumbleGate = (subEnv * (2.25f - 0.55f * df)).coerceAtLeast(0.165f - 0.045f * df) * sensitivity
                val offsetMs = (frame * 1000L) / sampleRate.coerceAtLeast(1)
                val atUptime = nowUptime + (baseDelayMs + offsetMs).coerceIn(0L, MAX_DELAY_MS)
                val globalReady = sampleClock - lastAnySample >= globalCooldown

                when {
                    globalReady && sampleClock - lastKickSample >= kickCooldown && bassScore > bassThresh && (kickRms > kickRmsGate || subRms > subRmsGate) -> {
                        if (lastKickSample > 0L) {
                            val ioi = (sampleClock - lastKickSample).toFloat() / sampleRate.coerceAtLeast(1)
                            if (ioi in 0.28f..0.66f) {
                                val consistent = lastKickInterval > 0f && (
                                    abs(ioi - lastKickInterval) < 0.085f ||
                                        abs(ioi * 2f - lastKickInterval) < 0.10f ||
                                        abs(ioi - lastKickInterval * 2f) < 0.10f
                                    )
                                rhythmScore = (rhythmScore + if (consistent) 0.24f else 0.08f).coerceAtMost(1f)
                                lastKickInterval = ioi
                            } else if (ioi > 0.90f) {
                                rhythmScore = (rhythmScore - 0.15f).coerceAtLeast(0f)
                                lastKickInterval = 0f
                            }
                        }
                        val norm = ((bassScore - bassThresh * 0.65f) / (bassThresh * 1.95f)).coerceIn(0f, 1f)
                        val strength = ((0.32f + norm * 0.64f) * kickGain).coerceIn(0.28f, 1f)
                        lastKickSample = sampleClock
                        lastAnySample = sampleClock
                        schedule(SentinelDspNative.HAPTIC_KIND_KICK, strength, (15 + (norm * 11f + df * 10f).toInt()), atUptime)
                    }
                    mode != 0 && globalReady && sampleClock - lastSnareSample >= snareCooldown && snareScore > snareThresh && snareRms > 0.060f -> {
                        val norm = ((snareScore - snareThresh * 0.70f) / (snareThresh * 2.0f)).coerceIn(0f, 1f)
                        val strength = ((0.24f + norm * 0.48f) * gain).coerceIn(0.22f, 0.72f)
                        lastSnareSample = sampleClock
                        lastAnySample = sampleClock
                        schedule(SentinelDspNative.HAPTIC_KIND_SNARE, strength, (8 + (norm * 5f).toInt()), atUptime)
                    }
                    df >= 0.36f && globalReady && sampleClock - lastRumbleSample >= rumbleCooldown && subRms > rumbleGate && sampleClock - lastKickSample >= kickCooldown -> {
                        val norm = ((subRms / (subEnv.coerceAtLeast(0.06f) * 3.0f)) - 0.5f).coerceIn(0f, 1f)
                        val strength = ((0.22f + norm * 0.44f + df * 0.22f) * gain).coerceIn(0.22f, 0.84f)
                        lastRumbleSample = sampleClock
                        lastAnySample = sampleClock
                        schedule(SentinelDspNative.HAPTIC_KIND_RUMBLE, strength, (22 + (norm * 14f + df * 8f).toInt()), atUptime)
                    }
                }
            }
            frame++
        }
    }

    private fun schedule(kind: Int, strength: Float, durationMs: Int, atUptimeMs: Long) {
        val motor = vibrator ?: return
        if (!thread.isAlive || !enabled) return
        if (atUptimeMs - lastScheduledAtMs < MIN_SCHEDULE_GAP_MS) return
        lastScheduledAtMs = atUptimeMs
        handler.postAtTime({
            if (!enabled) return@postAtTime
            runCatching {
                val effect = buildEffect(kind, strength, durationMs)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    MediaTouchVibration.send(motor, effect)
                } else {
                    @Suppress("DEPRECATION")
                    motor.vibrate(effect, LEGACY_MEDIA_ATTRS)
                }
            }
        }, HAPTIC_TOKEN, atUptimeMs)
    }

    private fun buildEffect(kind: Int, strength: Float, durationMs: Int): VibrationEffect {
        val s = strength.coerceIn(0.18f, 1f)
        if (canComposeBase && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val comp = VibrationEffect.startComposition()
            when (kind) {
                SentinelDspNative.HAPTIC_KIND_KICK -> {
                    if (hasThud && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, s, 0)
                        if (hasLowTick && (s >= 0.68f || durationMs >= 26)) {
                            comp.addPrimitive(
                                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                                (s * 0.58f).coerceIn(0.24f, 0.78f),
                                10,
                            )
                        }
                    } else if (hasLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s, 0)
                    } else {
                        comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, s, 0)
                    }
                    return comp.compose()
                }
                SentinelDspNative.HAPTIC_KIND_RUMBLE -> {
                    if (hasLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, (s * 0.82f).coerceIn(0.20f, 0.78f), 0)
                        return comp.compose()
                    }
                }
                else -> {
                    comp.addPrimitive(
                        if (s >= 0.55f) VibrationEffect.Composition.PRIMITIVE_CLICK else VibrationEffect.Composition.PRIMITIVE_TICK,
                        s,
                        0,
                    )
                    return comp.compose()
                }
            }
        }
        val amp = (s * 255f).toInt().coerceIn(36, 255)
        if (hasAmplitudeControl) {
            return when (kind) {
                SentinelDspNative.HAPTIC_KIND_KICK -> {
                    val body = durationMs.toLong().coerceIn(18L, 38L)
                    VibrationEffect.createWaveform(
                        longArrayOf(0L, 10L, (body - 10L).coerceAtLeast(8L)),
                        intArrayOf(0, amp, (amp * 0.45f).toInt().coerceAtLeast(24)),
                        -1,
                    )
                }
                SentinelDspNative.HAPTIC_KIND_RUMBLE -> {
                    val body = durationMs.toLong().coerceIn(26L, 52L)
                    val half = body / 2L
                    VibrationEffect.createWaveform(
                        longArrayOf(0L, half, body - half),
                        intArrayOf(0, (amp * 0.8f).toInt().coerceAtLeast(28), (amp * 0.38f).toInt().coerceAtLeast(18)),
                        -1,
                    )
                }
                else -> VibrationEffect.createOneShot(durationMs.toLong().coerceIn(8L, 16L), amp)
            }
        }
        return VibrationEffect.createOneShot(
            when (kind) {
                SentinelDspNative.HAPTIC_KIND_KICK -> 22L
                SentinelDspNative.HAPTIC_KIND_RUMBLE -> 28L
                else -> 10L
            },
            VibrationEffect.DEFAULT_AMPLITUDE,
        )
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        if (nativeHandle != 0L && SentinelDspNative.available) {
            runCatching { SentinelDspNative.nativeDestroyHaptics(nativeHandle) }
            nativeHandle = 0L
        }
        thread.quitSafely()
    }

    private class Biquad {
        private var b0 = 0f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1 = 0f
        private var z2 = 0f

        fun configureLowpass(sampleRate: Float, cutoff: Float, q: Float) {
            val w0 = 2.0 * PI * (cutoff / sampleRate).toDouble().coerceIn(0.0005, 0.45)
            val alpha = sin(w0) / (2.0 * q)
            val cosW = cos(w0)
            val norm = 1.0 / (1.0 + alpha)
            b1 = ((1.0 - cosW) * norm).toFloat()
            b0 = b1 * 0.5f
            b2 = b0
            a1 = ((-2.0 * cosW) * norm).toFloat()
            a2 = ((1.0 - alpha) * norm).toFloat()
            reset()
        }

        fun configureBandpass(sampleRate: Float, center: Float, q: Float) {
            val w0 = 2.0 * PI * (center / sampleRate).toDouble().coerceIn(0.0005, 0.45)
            val alpha = sin(w0) / (2.0 * q)
            val cosW = cos(w0)
            val norm = 1.0 / (1.0 + alpha)
            b0 = (alpha * norm).toFloat()
            b1 = 0f
            b2 = -b0
            a1 = ((-2.0 * cosW) * norm).toFloat()
            a2 = ((1.0 - alpha) * norm).toFloat()
            reset()
        }

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        fun reset() {
            z1 = 0f
            z2 = 0f
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object MediaTouchVibration {
        private val attrs = VibrationAttributes.Builder()
            .setUsage(VibrationAttributes.USAGE_MEDIA)
            .build()

        fun send(vibrator: Vibrator, effect: VibrationEffect) {
            vibrator.vibrate(effect, attrs)
        }
    }

    companion object {
        private val HAPTIC_TOKEN = Any()
        private const val MAX_EVENTS = 16
        private const val MAX_DELAY_MS = 4500L
        private const val MIN_SCHEDULE_GAP_MS = 72L
        private const val ACTUATOR_SPINUP_MS = 12L
        private val LEGACY_MEDIA_ATTRS by lazy {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        }
    }
}

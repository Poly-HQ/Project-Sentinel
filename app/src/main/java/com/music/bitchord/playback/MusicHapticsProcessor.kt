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
import kotlin.math.PI
import kotlin.math.exp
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
    private val thread = HandlerThread("sentinel-music-haptics").apply { start() }
    private val handler = Handler(thread.looper)

    private var sampleRate = 48_000
    private var lpCoeff = 0f
    private var hpCoeff = 0f
    private var lpState = 0f
    private var midState = 0f
    private var bassEnergyAcc = 0f
    private var midEnergyAcc = 0f
    private var frameAcc = 0
    private var bassAvg = 0.01f
    private var midAvg = 0.01f
    private var lastBass = 0f
    private var lastMid = 0f
    private var lastHitAtMs = 0L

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

    fun configure(sampleRate: Int) {
        if (sampleRate <= 0) return
        this.sampleRate = sampleRate
        lpCoeff = (1.0 - exp(-2.0 * PI * 115.0 / sampleRate)).toFloat()
        hpCoeff = (1.0 - exp(-2.0 * PI * 900.0 / sampleRate)).toFloat()
        reset()
    }

    fun reset() {
        lpState = 0f
        midState = 0f
        bassEnergyAcc = 0f
        midEnergyAcc = 0f
        frameAcc = 0
        bassAvg = 0.01f
        midAvg = 0.01f
        lastBass = 0f
        lastMid = 0f
    }

    fun observe(block: AudioBlock) {
        if (!enabled || block.frameCount <= 0 || block.channelCount <= 0) return
        val channels = block.channelCount
        val samples = block.samples
        val maxFrames = minOf(block.frameCount, samples.size / channels)
        if (maxFrames <= 0) return
        val windowFrames = (sampleRate / 60).coerceAtLeast(128)
        var i = 0
        while (i < maxFrames) {
            val base = i * channels
            val mono = if (channels >= 2) (samples[base] + samples[base + 1]) * 0.5f else samples[base]
            lpState += lpCoeff * (mono - lpState)
            val high = mono - lpState
            midState += hpCoeff * (high - midState)
            bassEnergyAcc += lpState * lpState
            midEnergyAcc += midState * midState
            frameAcc++
            if (frameAcc >= windowFrames) {
                evaluateWindow(
                    bassRms = sqrt(bassEnergyAcc / frameAcc),
                    midRms = sqrt(midEnergyAcc / frameAcc),
                )
                bassEnergyAcc = 0f
                midEnergyAcc = 0f
                frameAcc = 0
            }
            i++
        }
    }

    private fun evaluateWindow(bassRms: Float, midRms: Float) {
        bassAvg += 0.08f * (bassRms - bassAvg)
        midAvg += 0.10f * (midRms - midAvg)
        val bassFlux = (bassRms - lastBass).coerceAtLeast(0f)
        val midFlux = (midRms - lastMid).coerceAtLeast(0f)
        lastBass = bassRms
        lastMid = midRms

        val now = SystemClock.uptimeMillis()
        if (now - lastHitAtMs < COOLDOWN_MS) return

        val gain = when (intensity) {
            0 -> 0.62f
            2 -> 1.15f
            else -> 0.88f
        }
        val bassThreshold = (bassAvg * 0.42f).coerceAtLeast(0.025f)
        val midThreshold = (midAvg * 0.55f).coerceAtLeast(0.030f)

        when {
            bassFlux > bassThreshold && bassRms > 0.04f -> {
                val strength = ((bassFlux / (bassThreshold * 2.4f)) * gain).coerceIn(0.24f, 0.95f)
                lastHitAtMs = now
                dispatch(isBass = true, strength = strength)
            }
            mode == 1 && midFlux > midThreshold && midRms > 0.035f -> {
                val strength = ((midFlux / (midThreshold * 2.6f)) * gain * 0.72f).coerceIn(0.18f, 0.65f)
                lastHitAtMs = now
                dispatch(isBass = false, strength = strength)
            }
        }
    }

    private fun dispatch(isBass: Boolean, strength: Float) {
        val motor = vibrator ?: return
        if (!thread.isAlive) return
        handler.post {
            runCatching {
                val effect = buildEffect(isBass, strength)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    MediaTouchVibration.send(motor, effect)
                } else {
                    @Suppress("DEPRECATION")
                    motor.vibrate(effect, LEGACY_MEDIA_ATTRS)
                }
            }
        }
    }

    private fun buildEffect(isBass: Boolean, strength: Float): VibrationEffect {
        if (canComposeBase && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val primitive = when {
                isBass && hasThud && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    VibrationEffect.Composition.PRIMITIVE_THUD
                isBass && hasLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                isBass -> VibrationEffect.Composition.PRIMITIVE_CLICK
                else -> VibrationEffect.Composition.PRIMITIVE_TICK
            }
            return VibrationEffect.startComposition()
                .addPrimitive(primitive, strength.coerceIn(0.1f, 1f), 0)
                .compose()
        }
        val amp = (strength * 255f).toInt().coerceIn(24, 255)
        val ms = if (isBass) 16L else 8L
        return VibrationEffect.createOneShot(ms, amp)
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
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
        private const val COOLDOWN_MS = 92L
        private val LEGACY_MEDIA_ATTRS by lazy {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        }
    }
}

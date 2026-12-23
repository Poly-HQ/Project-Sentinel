package com.music.bitchord.playback.audio

import java.nio.ByteBuffer

object SentinelDspNative {
    const val HAPTIC_KIND_KICK = 1
    const val HAPTIC_KIND_SNARE = 2
    const val HAPTIC_KIND_RUMBLE = 3

    val available: Boolean = runCatching {
        System.loadLibrary("sentinel_dsp")
        true
    }.getOrDefault(false)

    @JvmStatic
    external fun nativeCreateHaptics(sampleRate: Int): Long

    @JvmStatic
    external fun nativeResetHaptics(handle: Long, sampleRate: Int)

    @JvmStatic
    external fun nativeDestroyHaptics(handle: Long)

    @JvmStatic
    external fun nativeProcessHaptics(
        handle: Long,
        samples: FloatArray,
        frameCount: Int,
        channels: Int,
        intensity: Int,
        mode: Int,
        outEvents: IntArray,
    ): Int

    @JvmStatic
    external fun nativeFft(real: FloatArray, imag: FloatArray, size: Int, inverse: Boolean)

    @JvmStatic
    external fun nativeDecodePcm16(src: ByteBuffer, srcOffset: Int, dst: FloatArray, sampleCount: Int)

    @JvmStatic
    external fun nativeEncodePcm16(
        src: FloatArray,
        dst: ByteBuffer,
        dstOffset: Int,
        sampleCount: Int,
        dither: Boolean,
        seed: Int,
    ): Int
}

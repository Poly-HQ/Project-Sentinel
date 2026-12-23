package com.music.bitchord.ui.player

import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

private var ambientShaderFailed = false

@Composable
internal fun AndroidAppleAmbientBackdrop(
    bitmap: ImageBitmap,
    timeSeconds: () -> Float,
    alpha: () -> Float,
    seamFraction: () -> Float,
    modifier: Modifier,
): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ambientShaderFailed) return false
    val shader = remember {
        runCatching { RuntimeShader(APPLE_AMBIENT_SHADER) }
            .onFailure { ambientShaderFailed = true }
            .getOrNull()
    } ?: return false
    val bitmapShader = remember(bitmap) {
        runCatching {
            BitmapShader(bitmap.asAndroidBitmap(), Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        }.getOrNull()
    } ?: return false
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
    val texW = bitmap.width.toFloat().coerceAtLeast(1f)
    val texH = bitmap.height.toFloat().coerceAtLeast(1f)

    Canvas(modifier = modifier.fillMaxSize()) {
        val a = alpha().coerceIn(0f, 1f)
        if (a <= 0.001f || size.width <= 0f || size.height <= 0f) return@Canvas
        val t = timeSeconds()
        val seam = seamFraction().coerceIn(0f, 1f)
        runCatching {
            shader.setInputShader("art", bitmapShader)
            shader.setFloatUniform("resolution", size.width, size.height)
            shader.setFloatUniform("texSize", texW, texH)
            shader.setFloatUniform("time", t)
            shader.setFloatUniform("seamFrac", seam)
            shader.setFloatUniform("layerAlpha", a)
            paint.shader = shader
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
            }
        }.onFailure {
            ambientShaderFailed = true
        }
    }
    return true
}

private const val APPLE_AMBIENT_SHADER = """
uniform shader art;
uniform float2 resolution;
uniform float2 texSize;
uniform float time;
uniform float seamFrac;
uniform float layerAlpha;

float2 twist(float2 p, float2 offset, float radius, float angle) {
    float2 d = p - offset;
    float dist = length(d);
    if (dist < radius) {
        float r = (radius - dist) / radius;
        float a = r * r * angle;
        float s = sin(a);
        float c = cos(a);
        d = float2(d.x * c - d.y * s, d.x * s + d.y * c);
    }
    return d + offset;
}

float2 rot2d(float2 p, float a) {
    float s = sin(a);
    float c = cos(a);
    return float2(p.x * c - p.y * s, p.x * s + p.y * c);
}

float3 sampleLayer(float2 uv, float2 center, float scale, float angle) {
    float2 local = rot2d((uv - center) / scale, angle) + float2(0.5, 0.5);
    return float3(art.eval(local * texSize).rgb);
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0, 1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;
    float2 centered = float2((uv.x - 0.5) * aspect, uv.y - 0.5);
    float t = time;

    float2 v1 = float2(0.24 * cos(t * 0.23), 0.28 * sin(t * 0.19));
    float2 v2 = float2(-0.26 * sin(t * 0.17 + 1.4), -0.24 * cos(t * 0.21 + 0.8));
    float2 p = twist(centered, v1, 0.92, 1.45 * sin(t * 0.13) + 1.15);
    p = twist(p, v2, 0.85, -1.35 * cos(t * 0.11 + 0.6) - 0.95);
    float2 warpedUv = float2(p.x / aspect + 0.5, p.y + 0.5);

    float3 col = sampleLayer(warpedUv, float2(0.5, 0.5), 1.28, t * 0.11);

    float2 c2 = float2(0.5 + 0.08 * cos(t * 0.16), 0.5 + 0.08 * sin(t * 0.14));
    float3 l2 = sampleLayer(warpedUv, c2, 0.85, -t * 0.15 + 0.9);
    float w2 = 0.52 * (1.0 - smoothstep(0.12, 0.95, length((uv - c2) * float2(aspect, 1.0))));
    col = mix(col, l2, w2);

    float2 c3 = float2(0.5 + 0.30 * cos(t * 0.22), 0.5 + 0.30 * sin(t * 0.18 + 0.7));
    float3 l3 = sampleLayer(warpedUv, c3, 0.58, t * 0.24 + 2.1);
    float w3 = 0.46 * (1.0 - smoothstep(0.06, 0.76, length((uv - c3) * float2(aspect, 1.0))));
    col = mix(col, l3, w3);

    float2 c4 = float2(0.5 + 0.34 * sin(t * 0.19 + 2.4), 0.5 + 0.32 * cos(t * 0.25 + 1.3));
    float3 l4 = sampleLayer(warpedUv, c4, 0.42, -t * 0.29 + 3.7);
    float w4 = 0.38 * (1.0 - smoothstep(0.05, 0.62, length((uv - c4) * float2(aspect, 1.0))));
    col = mix(col, l4, w4);

    if (seamFrac > 0.001) {
        float seamEdge0 = max(seamFrac - 0.04, 0.0);
        float seamEdge1 = max(seamFrac + 0.18, seamEdge0 + 0.001);
        float seamBlend = 1.0 - smoothstep(seamEdge0, seamEdge1, uv.y);
        float3 seamCol = float3(art.eval(float2(uv.x, 0.02) * texSize).rgb);
        col = mix(col, seamCol, seamBlend * 0.82);
    }

    float lum = dot(col, float3(0.2126, 0.7152, 0.0722));
    float satBoost = mix(1.06, 1.24, smoothstep(0.03, 0.28, lum));
    col = clamp(mix(float3(lum), col, satBoost), 0.0, 1.0);

    float noise = fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453);
    col = clamp(col + (noise - 0.5) / 255.0, 0.0, 1.0);

    return half4(half3(col * layerAlpha), half(layerAlpha));
}
"""

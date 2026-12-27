package com.music.bitchord.nfc

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private fun easeOutExpo(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x >= 1f) 1f else 1f - 2f.pow(-10f * x)
}

private fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3f) / 2f
}

private fun easeOutCubic(t: Float): Float {
    val x = 1f - t.coerceIn(0f, 1f)
    return 1f - x * x * x
}

private fun easeInQuart(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * x
}

private fun quadBezier(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    val x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x
    val y = u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y
    return Offset(x, y)
}

@Composable
fun NfcGlowWarpContainer(
    modifier: Modifier = Modifier,
    isRoot: Boolean = false,
    content: @Composable () -> Unit,
) {
    val playerSheetActive by NfcTapController.playerSheetActive.collectAsStateWithLifecycle()
    val warp by NfcTapController.warp.collectAsStateWithLifecycle()
    val renderEffects = !(isRoot && playerSheetActive)

    val timeline = remember { Animatable(0f) }
    val contactGlow by animateFloatAsState(
        targetValue = if (renderEffects && warp.phase == NfcWarpPhase.CONTACT) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "nfcContact",
    )
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var impactTriggeredForId by remember { mutableStateOf(warp.burstId) }
    var lastPlayedBurstId by remember { mutableStateOf(0L) }
    val density = LocalDensity.current

    LaunchedEffect(warp.burstId, warp.phase, renderEffects) {
        val ageMs = System.currentTimeMillis() - warp.startedAtMs
        if (renderEffects &&
            warp.burstId > 0L &&
            warp.phase == NfcWarpPhase.BURST &&
            warp.burstId != lastPlayedBurstId &&
            ageMs in 0L..450L
        ) {
            lastPlayedBurstId = warp.burstId
            timeline.snapTo(0f)
            timeline.animateTo(1f, animationSpec = tween(durationMillis = 1600, easing = LinearEasing))
            timeline.snapTo(0f)
        }
    }

    val raw = if (renderEffects) timeline.value else 0f
    val activeTimeline = renderEffects && raw > 0.001f && raw < 0.999f
    val activeContact = renderEffects && contactGlow > 0.01f

    val landed = activeTimeline && !warp.isSender && raw >= 0.58f
    LaunchedEffect(landed, warp.burstId) {
        if (landed && impactTriggeredForId != warp.burstId) {
            impactTriggeredForId = warp.burstId
            NfcTapController.notifyMiniPlayerImpact()
        }
    }

    val gather = if (activeTimeline) {
        when {
            raw < 0.24f -> easeOutCubic(raw / 0.24f)
            raw < 0.48f -> 1f
            else -> (1f - ((raw - 0.48f) / 0.46f)).coerceIn(0f, 1f)
        }
    } else {
        contactGlow
    }

    val rippleTime = if (activeTimeline && raw >= 0.36f) {
        val r = ((raw - 0.36f) / 0.58f).coerceIn(0f, 1f)
        easeOutCubic(r) * 1.38f
    } else {
        0f
    }

    val senderMorphRaw = if (activeTimeline && warp.isSender) ((raw - 0.06f) / 0.22f).coerceIn(0f, 1f) else 0f
    val senderEatRaw = if (activeTimeline && warp.isSender) ((raw - 0.28f) / 0.24f).coerceIn(0f, 1f) else 0f

    val receiverSpitRaw = if (activeTimeline && !warp.isSender) ((raw - 0.26f) / 0.30f).coerceIn(0f, 1f) else 0f
    val receiverSettleRaw = if (activeTimeline && !warp.isSender) ((raw - 0.56f) / 0.14f).coerceIn(0f, 1f) else 0f

    val bottomImpactRaw = if (activeTimeline && !warp.isSender) ((raw - 0.57f) / 0.42f).coerceIn(0f, 1f) else 0f
    val bottomImpact = if (bottomImpactRaw > 0f) {
        val rise = (bottomImpactRaw / 0.11f).coerceIn(0f, 1f)
        val decay = (1f - ((bottomImpactRaw - 0.11f).coerceAtLeast(0f) / 0.89f)).coerceIn(0f, 1f)
        rise * decay * decay
    } else 0f

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(NAMEDROP_AIRDROP_SHADER) }.getOrNull()
        } else null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (renderEffects &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        shader != null &&
                        (activeTimeline || activeContact) &&
                        boxSize.width > 0 &&
                        boxSize.height > 0
                    ) {
                        shader.setFloatUniform("resolution", boxSize.width.toFloat(), boxSize.height.toFloat())
                        shader.setFloatUniform("gather", gather)
                        shader.setFloatUniform("rippleTime", rippleTime)
                        shader.setFloatUniform("bottomImpact", bottomImpact)
                        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                    }
                },
        ) {
            content()
        }

        if (renderEffects && (activeTimeline || activeContact) && boxSize.width > 0 && boxSize.height > 0) {
            val wPx = boxSize.width.toFloat()
            val hPx = boxSize.height.toFloat()
            val miniWidthPx = (wPx - with(density) { 28.dp.toPx() }).coerceAtLeast(180f)
            val miniHeightPx = with(density) { 62.dp.toPx() }
            val appCardWidthPx = with(density) { 126.dp.toPx() }.coerceAtMost(wPx * 0.36f)
            val appCardHeightPx = with(density) { 228.dp.toPx() }.coerceAtMost(hPx * 0.28f)
            val miniBottomY = hPx * 0.905f

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f

                if (gather > 0.01f) {
                    val flatH = size.height * 0.135f
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.88f * gather),
                            0.25f to Color.White.copy(alpha = 0.42f * gather),
                            0.62f to Color.White.copy(alpha = 0.12f * gather),
                            1f to Color.Transparent,
                            startY = 0f,
                            endY = flatH,
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, flatH),
                    )
                    val cornerR = size.width * 0.44f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.80f * gather),
                            0.38f to Color.White.copy(alpha = 0.30f * gather),
                            1f to Color.Transparent,
                            center = Offset(0f, 0f),
                            radius = cornerR,
                        ),
                        radius = cornerR,
                        center = Offset(0f, 0f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.80f * gather),
                            0.38f to Color.White.copy(alpha = 0.30f * gather),
                            1f to Color.Transparent,
                            center = Offset(size.width, 0f),
                            radius = cornerR,
                        ),
                        radius = cornerR,
                        center = Offset(size.width, 0f),
                    )
                    val bhGlowR = size.width * (0.28f + 0.08f * gather)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.96f * gather),
                            0.42f to Color.White.copy(alpha = 0.42f * gather),
                            1f to Color.Transparent,
                            center = Offset(cx, 0f),
                            radius = bhGlowR,
                        ),
                        radius = bhGlowR,
                        center = Offset(cx, 0f),
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = 0.92f * gather),
                            0.22f to Color.White.copy(alpha = 0.66f * gather),
                            0.5f to Color.White.copy(alpha = 1.0f * gather),
                            0.78f to Color.White.copy(alpha = 0.66f * gather),
                            1f to Color.White.copy(alpha = 0.92f * gather),
                        ),
                        start = Offset(0f, 2f),
                        end = Offset(size.width, 2f),
                        strokeWidth = 6f,
                    )
                }

                if (bottomImpact > 0.01f) {
                    val botH = size.height * 0.22f
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.36f to Color.White.copy(alpha = 0.22f * bottomImpact),
                            0.74f to Color.White.copy(alpha = 0.64f * bottomImpact),
                            1f to Color.White.copy(alpha = 0.96f * bottomImpact),
                            startY = size.height - botH,
                            endY = size.height,
                        ),
                        topLeft = Offset(0f, size.height - botH),
                        size = Size(size.width, botH),
                    )
                    val bCornerR = size.width * 0.50f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.88f * bottomImpact),
                            0.42f to Color.White.copy(alpha = 0.36f * bottomImpact),
                            1f to Color.Transparent,
                            center = Offset(0f, size.height),
                            radius = bCornerR,
                        ),
                        radius = bCornerR,
                        center = Offset(0f, size.height),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.88f * bottomImpact),
                            0.42f to Color.White.copy(alpha = 0.36f * bottomImpact),
                            1f to Color.Transparent,
                            center = Offset(size.width, size.height),
                            radius = bCornerR,
                        ),
                        radius = bCornerR,
                        center = Offset(size.width, size.height),
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = 0.90f * bottomImpact),
                            0.5f to Color.White.copy(alpha = 1.0f * bottomImpact),
                            1f to Color.White.copy(alpha = 0.90f * bottomImpact),
                        ),
                        start = Offset(0f, size.height - 3f),
                        end = Offset(size.width, size.height - 3f),
                        strokeWidth = 8f,
                    )
                }
            }

            if (activeTimeline && warp.isSender && (senderMorphRaw > 0.01f || senderEatRaw > 0.01f) && senderEatRaw < 0.98f) {
                val cardW: Float
                val cardH: Float
                val center: Offset
                val blurDp: Float
                val alpha: Float
                val scaleX: Float
                val scaleY: Float
                if (senderEatRaw <= 0.001f) {
                    val t = easeOutCubic(senderMorphRaw)
                    cardW = miniWidthPx + (appCardWidthPx - miniWidthPx) * t
                    cardH = miniHeightPx + (appCardHeightPx - miniHeightPx) * t
                    val startY = miniBottomY - miniHeightPx * 0.5f
                    val liftY = hPx * 0.56f
                    center = Offset(wPx * 0.5f, startY + (liftY - startY) * t)
                    blurDp = 1.5f + 7f * t
                    alpha = (t * 3f).coerceIn(0f, 0.98f)
                    scaleX = 1f
                    scaleY = 1f
                } else {
                    val t = easeInQuart(senderEatRaw)
                    val p0 = Offset(wPx * 0.5f, hPx * 0.56f)
                    val p1 = Offset(wPx * 0.5f, hPx * 0.24f)
                    val p2 = Offset(wPx * 0.5f, hPx * 0.01f)
                    center = quadBezier(p0, p1, p2, t)
                    cardW = appCardWidthPx
                    cardH = appCardHeightPx
                    val stretch = sin(t * PI).toFloat()
                    scaleX = (1f - 0.92f * t) * (1f - 0.30f * stretch)
                    scaleY = (1f - 0.86f * t) * (1f + 0.55f * stretch)
                    blurDp = 8.5f + 26f * t
                    alpha = (1f - t * t).coerceIn(0f, 1f)
                }
                val blurPx = with(density) { blurDp.dp.toPx() }
                AppWindowThumbnailCard(
                    artworkUrl = warp.artworkUrl,
                    widthPx = cardW.coerceAtLeast(24f),
                    heightPx = cardH.coerceAtLeast(24f),
                    center = center,
                    scaleX = scaleX.coerceAtLeast(0.04f),
                    scaleY = scaleY.coerceAtLeast(0.06f),
                    alpha = alpha,
                    blurPx = blurPx,
                )
            }

            if (activeTimeline && !warp.isSender && (receiverSpitRaw > 0.01f || receiverSettleRaw > 0.01f) && receiverSettleRaw < 0.98f) {
                val cardW: Float
                val cardH: Float
                val center: Offset
                val blurDp: Float
                val alpha: Float
                val scaleX: Float
                val scaleY: Float
                if (receiverSettleRaw <= 0.001f) {
                    val t = easeOutExpo(receiverSpitRaw)
                    val p0 = Offset(wPx * 0.5f, hPx * 0.01f)
                    val p1 = Offset(wPx * 0.5f, hPx * 0.30f)
                    val p2 = Offset(wPx * 0.5f, hPx * 0.62f)
                    center = quadBezier(p0, p1, p2, t)
                    cardW = appCardWidthPx
                    cardH = appCardHeightPx
                    val stretch = sin(t * PI).toFloat()
                    scaleX = (0.08f + 0.92f * t) * (1f - 0.26f * stretch)
                    scaleY = (0.14f + 0.86f * t) * (1f + 0.48f * stretch)
                    blurDp = 28f * (1f - t) + 6f * stretch
                    alpha = (t * 4f).coerceIn(0f, 0.98f)
                } else {
                    val t = easeInOutCubic(receiverSettleRaw)
                    cardW = appCardWidthPx + (miniWidthPx - appCardWidthPx) * t
                    cardH = appCardHeightPx + (miniHeightPx - appCardHeightPx) * t
                    val startY = hPx * 0.62f
                    val endY = miniBottomY - miniHeightPx * 0.5f
                    center = Offset(wPx * 0.5f, startY + (endY - startY) * t)
                    scaleX = 1f
                    scaleY = 1f
                    blurDp = 6f * (1f - t)
                    alpha = (1f - t * t).coerceIn(0f, 1f)
                }
                val blurPx = with(density) { blurDp.dp.toPx() }
                AppWindowThumbnailCard(
                    artworkUrl = warp.artworkUrl,
                    widthPx = cardW.coerceAtLeast(24f),
                    heightPx = cardH.coerceAtLeast(24f),
                    center = center,
                    scaleX = scaleX.coerceAtLeast(0.05f),
                    scaleY = scaleY.coerceAtLeast(0.06f),
                    alpha = alpha,
                    blurPx = blurPx,
                )
            }
        }
    }
}

@Composable
private fun AppWindowThumbnailCard(
    artworkUrl: String,
    widthPx: Float,
    heightPx: Float,
    center: Offset,
    scaleX: Float,
    scaleY: Float,
    alpha: Float,
    blurPx: Float,
) {
    val density = LocalDensity.current
    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    val shape = RoundedCornerShape(26.dp)

    Box(
        modifier = Modifier
            .size(wDp, hDp)
            .graphicsLayer {
                translationX = center.x - widthPx * 0.5f
                translationY = center.y - heightPx * 0.5f
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.alpha = alpha
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.75f) {
                    renderEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                        .asComposeRenderEffect()
                }
            }
            .clip(shape)
            .background(Color.White.copy(alpha = 0.24f))
            .border(1.4.dp, Color.White.copy(alpha = 0.82f), shape),
    ) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.36f),
                            0.45f to Color.White.copy(alpha = 0.06f),
                            1f to Color.White.copy(alpha = 0.26f),
                        ),
                    ),
            )
        }
    }
}

private const val NAMEDROP_AIRDROP_SHADER = """
uniform shader content;
uniform float2 resolution;
uniform float gather;
uniform float rippleTime;
uniform float bottomImpact;

float3 diskBlur(float2 coord, float radius, float2 res) {
    float2 maxC = res - float2(1.0);
    if (radius < 0.6) {
        return float3(content.eval(clamp(coord, float2(0.0), maxC)).rgb);
    }
    float3 acc = float3(content.eval(clamp(coord, float2(0.0), maxC)).rgb) * 0.20;
    float r1 = radius * 0.52;
    acc += float3(content.eval(clamp(coord + float2(r1, 0.0), float2(0.0), maxC)).rgb) * 0.08;
    acc += float3(content.eval(clamp(coord + float2(-r1, 0.0), float2(0.0), maxC)).rgb) * 0.08;
    acc += float3(content.eval(clamp(coord + float2(0.0, r1), float2(0.0), maxC)).rgb) * 0.08;
    acc += float3(content.eval(clamp(coord + float2(0.0, -r1), float2(0.0), maxC)).rgb) * 0.08;
    float r2 = radius;
    acc += float3(content.eval(clamp(coord + float2(r2, 0.0), float2(0.0), maxC)).rgb) * 0.06;
    acc += float3(content.eval(clamp(coord + float2(-r2, 0.0), float2(0.0), maxC)).rgb) * 0.06;
    acc += float3(content.eval(clamp(coord + float2(0.0, r2), float2(0.0), maxC)).rgb) * 0.06;
    acc += float3(content.eval(clamp(coord + float2(0.0, -r2), float2(0.0), maxC)).rgb) * 0.06;
    float d = r2 * 0.707;
    acc += float3(content.eval(clamp(coord + float2(d, d), float2(0.0), maxC)).rgb) * 0.06;
    acc += float3(content.eval(clamp(coord + float2(-d, d), float2(0.0), maxC)).rgb) * 0.06;
    acc += float3(content.eval(clamp(coord + float2(d, -d), float2(0.0), maxC)).rgb) * 0.06;
    acc += float3(content.eval(clamp(coord + float2(-d, -d), float2(0.0), maxC)).rgb) * 0.06;
    return acc;
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0, 1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;
    float yTop = 1.0 - uv.y;

    float2 sampleUv = uv;
    float blurRadius = 0.0;
    float whiteGlow = 0.0;

    if (gather > 0.001) {
        float g2 = gather * gather;
        float topPow = pow(clamp(yTop, 0.0, 1.0), 5.0);
        sampleUv.x += (uv.x - 0.5) * topPow * g2 * 0.22;
        sampleUv.y = uv.y + topPow * g2 * 0.045;
        blurRadius += topPow * g2 * 22.0;

        float2 flatUv = float2((uv.x - 0.5) * aspect * 0.36, yTop - 0.97);
        float topBlob = smoothstep(0.0, 0.55, pow(max(0.0, 1.0 - length(flatUv)), 14.0)) * 0.56 * gather;
        float cornerL = 1.0 - smoothstep(0.0, 0.34, length(float2(uv.x * aspect, uv.y)));
        float cornerR = 1.0 - smoothstep(0.0, 0.34, length(float2((1.0 - uv.x) * aspect, uv.y)));
        whiteGlow += topBlob + (cornerL * cornerL + cornerR * cornerR) * 0.32 * gather;
    }

    float rippleBoost = 0.0;
    if (rippleTime > 0.01 && rippleTime < 1.36) {
        float2 waveCenter = float2(0.5, -0.04);
        float2 delta = float2((uv.x - waveCenter.x) * aspect, uv.y - waveCenter.y);
        float dist = length(delta);
        float spread = 0.14;
        float scale = 7.2;
        float sharpness = 0.78;
        if (dist <= rippleTime + spread && dist >= rippleTime - spread) {
            float diff = dist - rippleTime;
            float scaleDiff = max(0.0, 1.0 - pow(abs(diff * scale), sharpness));
            float diffTime = diff * scaleDiff;
            float2 diffDir = delta / max(dist, 0.0005);
            float denom = max(rippleTime * dist * 6.5, 0.14);
            float fade = clamp(1.0 - rippleTime / 1.38, 0.0, 1.0);
            sampleUv += float2((diffDir.x / aspect) * diffTime, diffDir.y * diffTime) / denom * fade;
            rippleBoost = (scaleDiff / max(rippleTime * dist * 16.0, 0.22)) * fade;
            blurRadius += scaleDiff * 12.0 * fade;
            whiteGlow += scaleDiff * 0.36 * fade;
        }
    }

    if (bottomImpact > 0.001) {
        float botPow = pow(clamp(uv.y, 0.0, 1.0), 5.0);
        sampleUv.y -= botPow * bottomImpact * 0.032;
        blurRadius += botPow * bottomImpact * 14.0;
        float cornerBL = 1.0 - smoothstep(0.0, 0.38, length(float2(uv.x * aspect, 1.0 - uv.y)));
        float cornerBR = 1.0 - smoothstep(0.0, 0.38, length(float2((1.0 - uv.x) * aspect, 1.0 - uv.y)));
        whiteGlow += (botPow * 0.52 + (cornerBL * cornerBL + cornerBR * cornerBR) * 0.36) * bottomImpact;
    }

    float2 samplePx = sampleUv * res;
    float3 col = diskBlur(samplePx, blurRadius, res);
    col += col * rippleBoost;
    col = clamp(col + float3(1.0, 1.0, 1.0) * whiteGlow * 0.64, 0.0, 1.0);
    float a = float(content.eval(clamp(samplePx, float2(0.0), res - float2(1.0))).a);

    return half4(half3(col), half(a));
}
"""

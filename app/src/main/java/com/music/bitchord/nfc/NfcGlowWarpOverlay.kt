package com.music.bitchord.nfc

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3f) / 2f
}

private fun easeOutCubic(t: Float): Float {
    val x = 1f - t.coerceIn(0f, 1f)
    return 1f - x * x * x
}

private fun easeInCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x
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
    val context = LocalContext.current
    val playerSheetActive by NfcTapController.playerSheetActive.collectAsStateWithLifecycle()
    val warp by NfcTapController.warp.collectAsStateWithLifecycle()
    val miniBounds by NfcTapController.miniPlayerBounds.collectAsStateWithLifecycle()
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
            ageMs in 0L..550L
        ) {
            lastPlayedBurstId = warp.burstId
            val durationMs = if (warp.isSender) 2_200 else 2_750
            timeline.snapTo(0f)
            timeline.animateTo(1f, animationSpec = tween(durationMillis = durationMs, easing = LinearEasing))
            timeline.snapTo(0f)
        }
    }

    val raw = if (renderEffects) timeline.value else 0f
    val activeTimeline = renderEffects && raw > 0.001f && raw < 0.999f
    val activeContact = renderEffects && contactGlow > 0.01f

    val landed = activeTimeline && !warp.isSender && !warp.isDetailShare && raw >= 0.875f
    LaunchedEffect(landed, warp.burstId) {
        if (landed && impactTriggeredForId != warp.burstId) {
            impactTriggeredForId = warp.burstId
            NfcTapController.notifyMiniPlayerImpact(context)
        }
    }

    val gather = if (activeTimeline) {
        if (warp.isSender) {
            when {
                raw < 0.14f -> easeOutCubic(raw / 0.14f)
                raw < 0.56f -> 1f
                else -> (1f - ((raw - 0.56f) / 0.40f)).coerceIn(0f, 1f)
            }
        } else {
            when {
                raw < 0.16f -> easeOutCubic(raw / 0.16f) * 0.88f
                raw < 0.52f -> {
                    val waitT = (raw - 0.16f) / 0.36f
                    0.82f + 0.14f * sin(waitT * PI * 2.0).toFloat()
                }
                raw < 0.64f -> 1f
                else -> (1f - ((raw - 0.64f) / 0.32f)).coerceIn(0f, 1f)
            }
        }
    } else {
        contactGlow
    }

    val rippleTime = if (activeTimeline) {
        val start = if (warp.isSender) 0.48f else 0.51f
        val span = if (warp.isSender) 0.48f else 0.44f
        if (raw >= start) {
            val r = ((raw - start) / span).coerceIn(0f, 1f)
            easeOutCubic(r) * 1.45f
        } else 0f
    } else 0f

    val senderMorphRaw = if (activeTimeline && warp.isSender) ((raw - 0.06f) / 0.23f).coerceIn(0f, 1f) else 0f
    val senderEatRaw = if (activeTimeline && warp.isSender) ((raw - 0.29f) / 0.25f).coerceIn(0f, 1f) else 0f

    val receiverSpitRaw = if (activeTimeline && !warp.isSender) ((raw - 0.54f) / 0.23f).coerceIn(0f, 1f) else 0f
    val receiverSettleRaw = if (activeTimeline && !warp.isSender) ((raw - 0.77f) / 0.12f).coerceIn(0f, 1f) else 0f

    val miniImpactRaw = if (activeTimeline && !warp.isSender && !warp.isDetailShare) {
        ((raw - 0.86f) / 0.14f).coerceIn(0f, 1f)
    } else 0f
    val miniImpactGlow = if (miniImpactRaw > 0f) {
        val rise = (miniImpactRaw / 0.22f).coerceIn(0f, 1f)
        val decay = (1f - ((miniImpactRaw - 0.22f).coerceAtLeast(0f) / 0.78f)).coerceIn(0f, 1f)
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
                        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                    }
                },
        ) {
            content()
        }

        if (renderEffects && (activeTimeline || activeContact) && boxSize.width > 0 && boxSize.height > 0) {
            val wPx = boxSize.width.toFloat()
            val hPx = boxSize.height.toFloat()
            val landscape = wPx > hPx
            val fallbackMiniW = (wPx - with(density) { 16.dp.toPx() }).coerceAtMost(with(density) { 520.dp.toPx() }).coerceAtLeast(180f)
            val fallbackMiniH = with(density) { 56.dp.toPx() }
            val fallbackMiniLeft = (wPx - fallbackMiniW) * 0.5f
            val fallbackMiniBottom = hPx - with(density) { 74.dp.toPx() }
            val fallbackMiniRect = Rect(
                left = fallbackMiniLeft,
                top = fallbackMiniBottom - fallbackMiniH,
                right = fallbackMiniLeft + fallbackMiniW,
                bottom = fallbackMiniBottom,
            )
            val targetMiniRect = if (isRoot && miniBounds != null && miniBounds!!.width > 40f && miniBounds!!.height > 20f) {
                miniBounds!!
            } else {
                fallbackMiniRect
            }

            val anchorStart = when {
                !isRoot && landscape -> Offset(wPx * 0.26f, hPx * 0.50f)
                !isRoot -> Offset(wPx * 0.50f, hPx * 0.36f)
                warp.isDetailShare -> Offset(wPx * 0.50f, hPx * 0.34f)
                else -> targetMiniRect.center
            }
            val anchorStartW = when {
                !isRoot || warp.isDetailShare -> if (landscape) hPx * 0.42f else wPx * 0.56f
                else -> targetMiniRect.width
            }
            val anchorStartH = when {
                !isRoot || warp.isDetailShare -> if (landscape) hPx * 0.42f else wPx * 0.56f
                else -> targetMiniRect.height
            }

            val appCardHeightPx = if (landscape) {
                (hPx * 0.48f).coerceIn(with(density) { 140.dp.toPx() }, with(density) { 220.dp.toPx() })
            } else {
                with(density) { 232.dp.toPx() }.coerceAtMost(hPx * 0.30f)
            }
            val appCardWidthPx = if (landscape) {
                appCardHeightPx * 0.56f
            } else {
                with(density) { 128.dp.toPx() }.coerceAtMost(wPx * 0.36f)
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val minSide = minOf(size.width, size.height)

                if (gather > 0.01f) {
                    val flatH = size.height * (if (landscape) 0.18f else 0.135f)
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.88f * gather),
                            0.26f to Color.White.copy(alpha = 0.42f * gather),
                            0.62f to Color.White.copy(alpha = 0.12f * gather),
                            1f to Color.Transparent,
                            startY = 0f,
                            endY = flatH,
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, flatH),
                    )
                    val cornerR = minSide * 0.44f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.78f * gather),
                            0.38f to Color.White.copy(alpha = 0.28f * gather),
                            1f to Color.Transparent,
                            center = Offset(0f, 0f),
                            radius = cornerR,
                        ),
                        radius = cornerR,
                        center = Offset(0f, 0f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.78f * gather),
                            0.38f to Color.White.copy(alpha = 0.28f * gather),
                            1f to Color.Transparent,
                            center = Offset(size.width, 0f),
                            radius = cornerR,
                        ),
                        radius = cornerR,
                        center = Offset(size.width, 0f),
                    )
                    val bhGlowR = minSide * (0.30f + 0.09f * gather)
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
                            0f to Color.White.copy(alpha = 0.90f * gather),
                            0.22f to Color.White.copy(alpha = 0.64f * gather),
                            0.5f to Color.White.copy(alpha = 1.0f * gather),
                            0.78f to Color.White.copy(alpha = 0.64f * gather),
                            1f to Color.White.copy(alpha = 0.90f * gather),
                        ),
                        start = Offset(0f, 2f),
                        end = Offset(size.width, 2f),
                        strokeWidth = 6f,
                    )
                }

                if (miniImpactGlow > 0.01f && isRoot) {
                    val padX = with(density) { 18.dp.toPx() }
                    val padY = with(density) { 16.dp.toPx() }
                    val glowRect = Rect(
                        left = targetMiniRect.left - padX,
                        top = targetMiniRect.top - padY,
                        right = targetMiniRect.right + padX,
                        bottom = targetMiniRect.bottom + padY,
                    )
                    val radius = maxOf(glowRect.width * 0.56f, glowRect.height * 1.45f)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.72f * miniImpactGlow),
                            0.52f to Color.White.copy(alpha = 0.28f * miniImpactGlow),
                            1f to Color.Transparent,
                            center = targetMiniRect.center,
                            radius = radius,
                        ),
                        topLeft = glowRect.topLeft,
                        size = glowRect.size,
                        cornerRadius = CornerRadius(with(density) { 28.dp.toPx() }),
                    )
                }
            }

            if (activeTimeline && warp.isSender && (senderMorphRaw > 0.01f || senderEatRaw > 0.01f) && senderEatRaw < 0.985f) {
                val cardW: Float
                val cardH: Float
                val center: Offset
                val edgeBlurDp: Float
                val coreBlurDp: Float
                val alpha: Float
                val scaleX: Float
                val scaleY: Float
                val midY = hPx * 0.54f
                if (senderEatRaw <= 0.001f) {
                    val t = easeOutCubic(senderMorphRaw)
                    cardW = anchorStartW + (appCardWidthPx - anchorStartW) * t
                    cardH = anchorStartH + (appCardHeightPx - anchorStartH) * t
                    center = Offset(
                        anchorStart.x + (wPx * 0.5f - anchorStart.x) * t,
                        anchorStart.y + (midY - anchorStart.y) * t,
                    )
                    edgeBlurDp = 4f + 12f * t
                    coreBlurDp = 0f
                    alpha = (t * 2.8f).coerceIn(0f, 1f)
                    scaleX = 1f
                    scaleY = 1f
                } else {
                    val t = easeInCubic(senderEatRaw)
                    val p0 = Offset(wPx * 0.5f, midY)
                    val p1 = Offset(wPx * 0.5f, hPx * 0.24f)
                    val p2 = Offset(wPx * 0.5f, -hPx * 0.04f)
                    center = quadBezier(p0, p1, p2, t)
                    cardW = appCardWidthPx
                    cardH = appCardHeightPx
                    val stretch = sin(t * PI).toFloat()
                    scaleX = (1f - 0.88f * t) * (1f - 0.26f * stretch)
                    scaleY = (1f - 0.72f * t) * (1f + 0.50f * stretch)
                    edgeBlurDp = 16f + 14f * t
                    coreBlurDp = if (t > 0.78f) ((t - 0.78f) / 0.22f) * 14f else 0f
                    alpha = (1f - t.pow(2.4f)).coerceIn(0f, 1f)
                }
                AppWindowThumbnailCard(
                    artworkUrl = warp.artworkUrl,
                    widthPx = cardW.coerceAtLeast(24f),
                    heightPx = cardH.coerceAtLeast(24f),
                    center = center,
                    scaleX = scaleX.coerceAtLeast(0.05f),
                    scaleY = scaleY.coerceAtLeast(0.08f),
                    alpha = alpha,
                    edgeBlurPx = with(density) { edgeBlurDp.dp.toPx() },
                    coreBlurPx = with(density) { coreBlurDp.dp.toPx() },
                )
            }

            if (activeTimeline && !warp.isSender && (receiverSpitRaw > 0.005f || receiverSettleRaw > 0.005f) && receiverSettleRaw < 0.985f) {
                val cardW: Float
                val cardH: Float
                val center: Offset
                val edgeBlurDp: Float
                val coreBlurDp: Float
                val alpha: Float
                val scaleX: Float
                val scaleY: Float
                val midY = hPx * 0.56f
                if (receiverSettleRaw <= 0.001f) {
                    val t = easeInOutCubic(receiverSpitRaw)
                    val p0 = Offset(wPx * 0.5f, -hPx * 0.04f)
                    val p1 = Offset(wPx * 0.5f, hPx * 0.22f)
                    val p2 = Offset(wPx * 0.5f, midY)
                    center = quadBezier(p0, p1, p2, t)
                    cardW = appCardWidthPx
                    cardH = appCardHeightPx
                    val stretch = sin(t * PI).toFloat()
                    scaleX = (0.22f + 0.78f * t) * (1f - 0.20f * stretch)
                    scaleY = (0.44f + 0.56f * t) * (1f + 0.36f * stretch)
                    edgeBlurDp = 18f - 4f * t
                    coreBlurDp = if (t < 0.20f) ((0.20f - t) / 0.20f) * 12f else 0f
                    alpha = (receiverSpitRaw / 0.09f).coerceIn(0f, 1f)
                } else {
                    val t = easeInOutCubic(receiverSettleRaw)
                    cardW = appCardWidthPx + (anchorStartW - appCardWidthPx) * t
                    cardH = appCardHeightPx + (anchorStartH - appCardHeightPx) * t
                    center = Offset(
                        wPx * 0.5f + (anchorStart.x - wPx * 0.5f) * t,
                        midY + (anchorStart.y - midY) * t,
                    )
                    scaleX = 1f
                    scaleY = 1f
                    edgeBlurDp = 14f * (1f - t)
                    coreBlurDp = 0f
                    alpha = (1f - t * t).coerceIn(0f, 1f)
                }
                AppWindowThumbnailCard(
                    artworkUrl = warp.artworkUrl,
                    widthPx = cardW.coerceAtLeast(24f),
                    heightPx = cardH.coerceAtLeast(24f),
                    center = center,
                    scaleX = scaleX.coerceAtLeast(0.06f),
                    scaleY = scaleY.coerceAtLeast(0.08f),
                    alpha = alpha,
                    edgeBlurPx = with(density) { edgeBlurDp.dp.toPx() },
                    coreBlurPx = with(density) { coreBlurDp.dp.toPx() },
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
    edgeBlurPx: Float,
    coreBlurPx: Float,
) {
    val density = LocalDensity.current
    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    val cornerPx = with(density) { 26.dp.toPx() }
    val shape = RoundedCornerShape(26.dp)
    val edgeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(EDGE_BLUR_CARD_SHADER) }.getOrNull()
        } else null
    }

    Box(
        modifier = Modifier
            .size(wDp, hDp)
            .graphicsLayer {
                translationX = center.x - widthPx * 0.5f
                translationY = center.y - heightPx * 0.5f
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.alpha = alpha
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    edgeShader != null &&
                    (edgeBlurPx > 0.5f || coreBlurPx > 0.5f)
                ) {
                    edgeShader.setFloatUniform("resolution", widthPx.coerceAtLeast(1f), heightPx.coerceAtLeast(1f))
                    edgeShader.setFloatUniform("edgeBlurPx", edgeBlurPx)
                    edgeShader.setFloatUniform("coreBlurPx", coreBlurPx)
                    edgeShader.setFloatUniform("cornerRadius", cornerPx)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(edgeShader, "content").asComposeRenderEffect()
                }
            }
            .clip(shape)
            .background(Color(0xFF0C0C10)),
    ) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private const val EDGE_BLUR_CARD_SHADER = """
uniform shader content;
uniform float2 resolution;
uniform float edgeBlurPx;
uniform float coreBlurPx;
uniform float cornerRadius;

float sdRoundRect(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 sampleBlurred(float2 coord, float radius, float2 res) {
    float2 maxC = res - float2(1.0);
    if (radius < 0.6) {
        return content.eval(clamp(coord, float2(0.0), maxC));
    }
    float4 acc = float4(content.eval(clamp(coord, float2(0.0), maxC))) * 0.20;
    float r1 = radius * 0.52;
    acc += float4(content.eval(clamp(coord + float2(r1, 0.0), float2(0.0), maxC))) * 0.08;
    acc += float4(content.eval(clamp(coord + float2(-r1, 0.0), float2(0.0), maxC))) * 0.08;
    acc += float4(content.eval(clamp(coord + float2(0.0, r1), float2(0.0), maxC))) * 0.08;
    acc += float4(content.eval(clamp(coord + float2(0.0, -r1), float2(0.0), maxC))) * 0.08;
    float r2 = radius;
    acc += float4(content.eval(clamp(coord + float2(r2, 0.0), float2(0.0), maxC))) * 0.06;
    acc += float4(content.eval(clamp(coord + float2(-r2, 0.0), float2(0.0), maxC))) * 0.06;
    acc += float4(content.eval(clamp(coord + float2(0.0, r2), float2(0.0), maxC))) * 0.06;
    acc += float4(content.eval(clamp(coord + float2(0.0, -r2), float2(0.0), maxC))) * 0.06;
    float d = r2 * 0.707;
    acc += float4(content.eval(clamp(coord + float2(d, d), float2(0.0), maxC))) * 0.06;
    acc += float4(content.eval(clamp(coord + float2(-d, d), float2(0.0), maxC))) * 0.06;
    acc += float4(content.eval(clamp(coord + float2(d, -d), float2(0.0), maxC))) * 0.06;
    acc += float4(content.eval(clamp(coord + float2(-d, -d), float2(0.0), maxC))) * 0.06;
    return half4(acc);
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0, 1.0));
    float2 halfSize = res * 0.5;
    float r = min(cornerRadius, min(halfSize.x, halfSize.y));
    float sdf = sdRoundRect(fragCoord - halfSize, halfSize, r);
    float distIn = max(0.0, -sdf);
    float minDim = min(res.x, res.y);
    float edgeBand = max(14.0, minDim * 0.24);
    float edgeFactor = 1.0 - smoothstep(0.0, edgeBand, distIn);
    float radius = mix(coreBlurPx, edgeBlurPx, edgeFactor * edgeFactor);
    half4 col = sampleBlurred(fragCoord, radius, res);
    float feather = smoothstep(0.0, max(5.0, minDim * 0.06), distIn);
    return half4(col.rgb * half(feather), col.a * half(feather));
}
"""

private const val NAMEDROP_AIRDROP_SHADER = """
uniform shader content;
uniform float2 resolution;
uniform float gather;
uniform float rippleTime;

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
    float maxDim = max(res.x, res.y);
    float2 normScale = res / maxDim;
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

        float2 flatUv = float2((uv.x - 0.5) * normScale.x * 0.72, (yTop - 0.97) * normScale.y);
        float topBlob = smoothstep(0.0, 0.55, pow(max(0.0, 1.0 - length(flatUv)), 14.0)) * 0.56 * gather;
        float cornerL = 1.0 - smoothstep(0.0, 0.34, length(float2(uv.x * normScale.x, uv.y * normScale.y)));
        float cornerR = 1.0 - smoothstep(0.0, 0.34, length(float2((1.0 - uv.x) * normScale.x, uv.y * normScale.y)));
        whiteGlow += topBlob + (cornerL * cornerL + cornerR * cornerR) * 0.32 * gather;
    }

    float rippleBoost = 0.0;
    if (rippleTime > 0.01 && rippleTime < 1.44) {
        float2 waveCenter = float2(0.5, -0.03);
        float2 delta = float2((uv.x - waveCenter.x) * normScale.x, (uv.y - waveCenter.y) * normScale.y);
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
            float fade = clamp(1.0 - rippleTime / 1.45, 0.0, 1.0);
            sampleUv += float2((diffDir.x / max(normScale.x, 0.1)) * diffTime, (diffDir.y / max(normScale.y, 0.1)) * diffTime) / denom * fade;
            rippleBoost = (scaleDiff / max(rippleTime * dist * 16.0, 0.22)) * fade;
            blurRadius += scaleDiff * 12.0 * fade;
            whiteGlow += scaleDiff * 0.36 * fade;
        }
    }

    float2 samplePx = sampleUv * res;
    float3 col = diskBlur(samplePx, blurRadius, res);
    col += col * rippleBoost;
    col = clamp(col + float3(1.0, 1.0, 1.0) * whiteGlow * 0.64, 0.0, 1.0);
    float a = float(content.eval(clamp(samplePx, float2(0.0), res - float2(1.0))).a);

    return half4(half3(col), half(a));
}
"""

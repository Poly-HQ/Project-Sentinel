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
import androidx.compose.ui.graphics.StrokeCap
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
import kotlin.math.hypot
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
    val playerSheetActive by NfcTapController.playerSheetActive.collectAsStateWithLifecycle()
    if (isRoot && playerSheetActive) {
        Box(modifier = modifier.fillMaxSize()) { content() }
        return
    }
    val warp by NfcTapController.warp.collectAsStateWithLifecycle()
    val timeline = remember { Animatable(0f) }
    val contactGlow by animateFloatAsState(
        targetValue = if (warp.phase == NfcWarpPhase.CONTACT) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "nfcContact",
    )
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var impactTriggeredForId by remember { mutableStateOf(warp.burstId) }
    var lastPlayedBurstId by remember { mutableStateOf(0L) }
    val density = LocalDensity.current

    LaunchedEffect(warp.burstId, warp.phase) {
        val ageMs = System.currentTimeMillis() - warp.startedAtMs
        if (warp.burstId > 0L &&
            warp.phase == NfcWarpPhase.BURST &&
            warp.burstId != lastPlayedBurstId &&
            ageMs in 0L..450L
        ) {
            lastPlayedBurstId = warp.burstId
            timeline.snapTo(0f)
            timeline.animateTo(1f, animationSpec = tween(durationMillis = 1650, easing = LinearEasing))
            timeline.snapTo(0f)
        }
    }

    val raw = timeline.value
    val activeTimeline = raw > 0.001f && raw < 0.999f
    val activeContact = contactGlow > 0.01f

    val landed = activeTimeline && !warp.isSender && raw >= 0.56f
    LaunchedEffect(landed, warp.burstId) {
        if (landed && impactTriggeredForId != warp.burstId) {
            impactTriggeredForId = warp.burstId
            NfcTapController.notifyMiniPlayerImpact()
        }
    }

    val gather = if (activeTimeline) {
        when {
            raw < 0.18f -> easeOutExpo(raw / 0.18f)
            raw < 0.56f -> 1f - 0.18f * ((raw - 0.18f) / 0.38f)
            else -> (0.82f * (1f - ((raw - 0.56f) / 0.44f))).coerceIn(0f, 1f)
        }
    } else {
        contactGlow
    }

    val waveRaw = if (activeTimeline) ((raw - 0.34f) / 0.38f).coerceIn(0f, 1f) else 0f
    val waveProgress = easeOutExpo(waveRaw)

    val senderStretchRaw = if (activeTimeline && warp.isSender) ((raw - 0.08f) / 0.22f).coerceIn(0f, 1f) else 0f
    val senderLaunchRaw = if (activeTimeline && warp.isSender) ((raw - 0.30f) / 0.26f).coerceIn(0f, 1f) else 0f

    val receiverDropRaw = if (activeTimeline && !warp.isSender) ((raw - 0.26f) / 0.30f).coerceIn(0f, 1f) else 0f
    val receiverSettleRaw = if (activeTimeline && !warp.isSender) ((raw - 0.56f) / 0.14f).coerceIn(0f, 1f) else 0f

    val bottomImpactRaw = if (activeTimeline && !warp.isSender) ((raw - 0.55f) / 0.44f).coerceIn(0f, 1f) else 0f
    val bottomImpact = if (bottomImpactRaw > 0f) {
        val rise = (bottomImpactRaw / 0.12f).coerceIn(0f, 1f)
        val decay = (1f - ((bottomImpactRaw - 0.12f).coerceAtLeast(0f) / 0.88f)).coerceIn(0f, 1f)
        rise * decay * decay
    } else 0f

    val breathScale = when {
        activeTimeline && waveProgress > 0.01f && waveProgress < 0.92f -> {
            val bell = sin(waveProgress * PI).toFloat()
            1f - 0.022f * bell * (1f - waveProgress * 0.35f)
        }
        gather > 0.01f -> 1f - 0.010f * gather
        else -> 1f
    }

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(APPLE_LIQUID_WAVE_SHADER) }.getOrNull()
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
                    scaleX = breathScale
                    scaleY = breathScale
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        shader != null &&
                        (activeTimeline || activeContact) &&
                        boxSize.width > 0 &&
                        boxSize.height > 0
                    ) {
                        shader.setFloatUniform("resolution", boxSize.width.toFloat(), boxSize.height.toFloat())
                        shader.setFloatUniform("gather", gather)
                        shader.setFloatUniform("wave", waveProgress)
                        shader.setFloatUniform("bottomImpact", bottomImpact)
                        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                    }
                },
        ) {
            content()
        }

        if ((activeTimeline || activeContact) && boxSize.width > 0 && boxSize.height > 0) {
            val wPx = boxSize.width.toFloat()
            val hPx = boxSize.height.toFloat()
            val miniWidthPx = (wPx - with(density) { 28.dp.toPx() }).coerceAtLeast(180f)
            val miniHeightPx = with(density) { 62.dp.toPx() }
            val stretchedHeightPx = with(density) { 178.dp.toPx() }
            val miniBottomY = hPx * 0.905f

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val maxR = hypot(size.width.toDouble(), size.height.toDouble()).toFloat() * 1.28f

                if (gather > 0.01f) {
                    val flatH = size.height * 0.145f
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.86f * gather),
                            0.24f to Color.White.copy(alpha = 0.44f * gather),
                            0.62f to Color.White.copy(alpha = 0.14f * gather),
                            1f to Color.Transparent,
                            startY = 0f,
                            endY = flatH,
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, flatH),
                    )
                    val cornerR = size.width * 0.46f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.82f * gather),
                            0.38f to Color.White.copy(alpha = 0.34f * gather),
                            1f to Color.Transparent,
                            center = Offset(0f, 0f),
                            radius = cornerR,
                        ),
                        radius = cornerR,
                        center = Offset(0f, 0f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.82f * gather),
                            0.38f to Color.White.copy(alpha = 0.34f * gather),
                            1f to Color.Transparent,
                            center = Offset(size.width, 0f),
                            radius = cornerR,
                        ),
                        radius = cornerR,
                        center = Offset(size.width, 0f),
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = 0.92f * gather),
                            0.22f to Color.White.copy(alpha = 0.65f * gather),
                            0.5f to Color.White.copy(alpha = 0.98f * gather),
                            0.78f to Color.White.copy(alpha = 0.65f * gather),
                            1f to Color.White.copy(alpha = 0.92f * gather),
                        ),
                        start = Offset(0f, 2f),
                        end = Offset(size.width, 2f),
                        strokeWidth = 6f,
                    )
                }

                if (waveProgress > 0.005f && waveProgress < 0.995f) {
                    val fade = (1f - waveProgress).coerceIn(0f, 1f)
                    val ringR = maxR * waveProgress
                    val band = (size.width * 0.38f).coerceAtLeast(110f)
                    if (ringR > 16f) {
                        val inner = ((ringR - band) / ringR).coerceIn(0f, 0.92f)
                        val mid = ((ringR - band * 0.32f) / ringR).coerceIn(inner + 0.02f, 0.97f)
                        val spec = ((ringR - band * 0.10f) / ringR).coerceIn(mid + 0.01f, 0.992f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to Color.Transparent,
                                inner to Color.Transparent,
                                mid to Color.White.copy(alpha = 0.30f * fade),
                                spec to Color.White.copy(alpha = 0.56f * fade),
                                1f to Color.Transparent,
                                center = Offset(cx, 0f),
                                radius = ringR,
                            ),
                            radius = ringR,
                            center = Offset(cx, 0f),
                        )
                    }
                }

                if (receiverDropRaw > 0.02f && receiverDropRaw < 0.98f) {
                    val p0 = Offset(cx, size.height * 0.02f)
                    val p1 = Offset(cx + size.width * 0.08f, size.height * 0.45f)
                    val p2 = Offset(cx, miniBottomY - miniHeightPx * 0.5f)
                    val headT = easeInOutCubic(receiverDropRaw)
                    val tailT = (headT - 0.24f).coerceAtLeast(0f)
                    val steps = 16
                    for (i in 0 until steps) {
                        val f0 = tailT + (headT - tailT) * (i.toFloat() / steps)
                        val f1 = tailT + (headT - tailT) * ((i + 1).toFloat() / steps)
                        val a = quadBezier(p0, p1, p2, f0)
                        val b = quadBezier(p0, p1, p2, f1)
                        val frac = (i + 1).toFloat() / steps
                        val alpha = frac * frac * (1f - receiverDropRaw * 0.35f)
                        drawLine(
                            color = Color.White.copy(alpha = 0.24f * alpha),
                            start = a,
                            end = b,
                            strokeWidth = 34f * frac + 6f,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                if (bottomImpact > 0.01f) {
                    val botH = size.height * 0.22f
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to Color.White.copy(alpha = 0.22f * bottomImpact),
                            0.74f to Color.White.copy(alpha = 0.62f * bottomImpact),
                            1f to Color.White.copy(alpha = 0.96f * bottomImpact),
                            startY = size.height - botH,
                            endY = size.height,
                        ),
                        topLeft = Offset(0f, size.height - botH),
                        size = Size(size.width, botH),
                    )
                    val bCornerR = size.width * 0.52f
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

            if (activeTimeline && warp.isSender && (senderStretchRaw > 0.01f || senderLaunchRaw > 0.01f) && senderLaunchRaw < 0.98f) {
                val cardW: Float
                val cardH: Float
                val center: Offset
                val blurDp: Float
                val alpha: Float
                val rot: Float
                if (senderLaunchRaw <= 0.001f) {
                    val t = easeOutCubic(senderStretchRaw)
                    cardW = miniWidthPx * (1f - 0.06f * t)
                    cardH = miniHeightPx + (stretchedHeightPx - miniHeightPx) * t
                    center = Offset(wPx * 0.5f, miniBottomY - cardH * 0.5f)
                    blurDp = 2f + 12f * t
                    alpha = (t * 2.5f).coerceIn(0f, 0.96f)
                    rot = 0f
                } else {
                    val t = easeInCubic(senderLaunchRaw)
                    val p0 = Offset(wPx * 0.5f, miniBottomY - stretchedHeightPx * 0.5f)
                    val p1 = Offset(wPx * 0.56f, hPx * 0.42f)
                    val p2 = Offset(wPx * 0.5f, hPx * 0.02f)
                    center = quadBezier(p0, p1, p2, t)
                    cardW = miniWidthPx * 0.94f * (1f - 0.78f * t)
                    cardH = stretchedHeightPx * (1f - 0.72f * t)
                    blurDp = 14f + 22f * t
                    alpha = (1f - t * t).coerceIn(0f, 1f)
                    rot = -5.5f * sin(t * PI).toFloat()
                }
                val blurPx = with(density) { blurDp.dp.toPx() }
                FlyingThumbnailCard(
                    artworkUrl = warp.artworkUrl,
                    widthPx = cardW.coerceAtLeast(32f),
                    heightPx = cardH.coerceAtLeast(32f),
                    center = center,
                    rotationZ = rot,
                    alpha = alpha,
                    blurPx = blurPx,
                )
            }

            if (activeTimeline && !warp.isSender && (receiverDropRaw > 0.01f || receiverSettleRaw > 0.01f) && receiverSettleRaw < 0.98f) {
                val cardW: Float
                val cardH: Float
                val center: Offset
                val blurDp: Float
                val alpha: Float
                val rot: Float
                if (receiverSettleRaw <= 0.001f) {
                    val t = easeInOutCubic(receiverDropRaw)
                    val p0 = Offset(wPx * 0.5f, hPx * 0.02f)
                    val p1 = Offset(wPx * 0.58f, hPx * 0.45f)
                    val p2 = Offset(wPx * 0.5f, miniBottomY - stretchedHeightPx * 0.5f)
                    center = quadBezier(p0, p1, p2, t)
                    cardW = miniWidthPx * (0.20f + 0.76f * easeOutExpo(t))
                    cardH = stretchedHeightPx * (0.34f + 0.66f * easeOutCubic(t))
                    blurDp = 30f * (1f - t) + 8f * sin(t * PI).toFloat()
                    alpha = (t * 4f).coerceIn(0f, 0.96f)
                    rot = 5.5f * sin(t * PI).toFloat()
                } else {
                    val t = easeOutExpo(receiverSettleRaw)
                    cardW = miniWidthPx * (0.96f + 0.04f * t)
                    cardH = stretchedHeightPx + (miniHeightPx - stretchedHeightPx) * t
                    center = Offset(wPx * 0.5f, miniBottomY - cardH * 0.5f)
                    blurDp = 8f * (1f - t)
                    alpha = (1f - t).coerceIn(0f, 1f)
                    rot = 0f
                }
                val blurPx = with(density) { blurDp.dp.toPx() }
                FlyingThumbnailCard(
                    artworkUrl = warp.artworkUrl,
                    widthPx = cardW.coerceAtLeast(32f),
                    heightPx = cardH.coerceAtLeast(32f),
                    center = center,
                    rotationZ = rot,
                    alpha = alpha,
                    blurPx = blurPx,
                )
            }
        }
    }
}

@Composable
private fun FlyingThumbnailCard(
    artworkUrl: String,
    widthPx: Float,
    heightPx: Float,
    center: Offset,
    rotationZ: Float,
    alpha: Float,
    blurPx: Float,
) {
    val density = LocalDensity.current
    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = Modifier
            .size(wDp, hDp)
            .graphicsLayer {
                translationX = center.x - widthPx * 0.5f
                translationY = center.y - heightPx * 0.5f
                this.rotationZ = rotationZ
                this.alpha = alpha
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.75f) {
                    renderEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                        .asComposeRenderEffect()
                }
            }
            .clip(shape)
            .background(Color.White.copy(alpha = 0.34f))
            .border(1.5.dp, Color.White.copy(alpha = 0.85f), shape),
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
                            0f to Color.White.copy(alpha = 0.32f),
                            0.5f to Color.White.copy(alpha = 0.08f),
                            1f to Color.White.copy(alpha = 0.24f),
                        ),
                    ),
            )
        }
    }
}

private const val APPLE_LIQUID_WAVE_SHADER = """
uniform shader content;
uniform float2 resolution;
uniform float gather;
uniform float wave;
uniform float bottomImpact;

float3 blurSample(float2 uv, float radius, float2 res) {
    float2 maxC = res - float2(1.0);
    if (radius < 0.5) {
        return float3(content.eval(clamp(uv, float2(0.0), maxC)).rgb);
    }
    float3 acc = float3(content.eval(clamp(uv, float2(0.0), maxC)).rgb) * 0.28;
    float r1 = radius * 0.65;
    acc += float3(content.eval(clamp(uv + float2(r1, 0.0), float2(0.0), maxC)).rgb) * 0.10;
    acc += float3(content.eval(clamp(uv + float2(-r1, 0.0), float2(0.0), maxC)).rgb) * 0.10;
    acc += float3(content.eval(clamp(uv + float2(0.0, r1), float2(0.0), maxC)).rgb) * 0.10;
    acc += float3(content.eval(clamp(uv + float2(0.0, -r1), float2(0.0), maxC)).rgb) * 0.10;
    float r2 = radius * 1.15;
    acc += float3(content.eval(clamp(uv + float2(r2, r2), float2(0.0), maxC)).rgb) * 0.08;
    acc += float3(content.eval(clamp(uv + float2(-r2, r2), float2(0.0), maxC)).rgb) * 0.08;
    acc += float3(content.eval(clamp(uv + float2(r2, -r2), float2(0.0), maxC)).rgb) * 0.08;
    acc += float3(content.eval(clamp(uv + float2(-r2, -r2), float2(0.0), maxC)).rgb) * 0.08;
    return acc;
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0, 1.0));
    float2 origin = float2(res.x * 0.5, 0.0);
    float2 delta = fragCoord - origin;
    float dist = length(delta);
    float maxDist = length(res) * 1.26;
    float2 dir = dist > 0.001 ? delta / dist : float2(0.0, 1.0);

    float2 sampleCoord = fragCoord;
    float blurRadius = 0.0;
    float whiteGlow = 0.0;

    if (gather > 0.001) {
        float yNorm = fragCoord.y / max(res.y * 0.20, 1.0);
        float flatBand = (1.0 - smoothstep(0.0, 1.0, yNorm));
        float cornerL = 1.0 - smoothstep(0.0, res.x * 0.45, length(fragCoord));
        float cornerR = 1.0 - smoothstep(0.0, res.x * 0.45, length(fragCoord - float2(res.x, 0.0)));
        float topField = clamp(flatBand * flatBand + (cornerL * cornerL + cornerR * cornerR) * 0.72, 0.0, 1.25);
        sampleCoord.y += topField * 26.0 * gather;
        blurRadius += topField * 14.0 * gather;
        float rim = (1.0 - smoothstep(0.0, 26.0, fragCoord.y)) * 0.42;
        whiteGlow += (topField * 0.42 + rim) * gather;
    }

    if (wave > 0.001 && wave < 0.999) {
        float waveR = wave * maxDist;
        float width = max(res.x * 0.30, 165.0);
        float dWave = (dist - waveR) / width;
        float ring = exp(-dWave * dWave * 2.6);
        float fade = (1.0 - wave) * (1.0 - wave * 0.22);
        float lensMag = -dWave * ring * 78.0 * fade;
        sampleCoord += dir * lensMag;
        blurRadius += ring * 13.0 * fade;
        float specularRim = exp(-abs(dWave - 0.16) * 8.5) * 0.58 * fade;
        whiteGlow += (ring * 0.34 + specularRim);
    }

    if (bottomImpact > 0.001) {
        float yBot = (res.y - fragCoord.y) / max(res.y * 0.24, 1.0);
        float botBand = 1.0 - smoothstep(0.0, 1.0, yBot);
        float bCornerL = 1.0 - smoothstep(0.0, res.x * 0.50, length(fragCoord - float2(0.0, res.y)));
        float bCornerR = 1.0 - smoothstep(0.0, res.x * 0.50, length(fragCoord - float2(res.x, res.y)));
        float botField = clamp(botBand * botBand + (bCornerL * bCornerL + bCornerR * bCornerR) * 0.78, 0.0, 1.35);
        sampleCoord.y -= botField * 22.0 * bottomImpact;
        blurRadius += botField * 12.0 * bottomImpact;
        float bRim = (1.0 - smoothstep(0.0, 28.0, res.y - fragCoord.y)) * 0.48;
        whiteGlow += (botField * 0.54 + bRim) * bottomImpact;
    }

    float3 col = blurSample(sampleCoord, blurRadius, res);
    float a = float(content.eval(clamp(sampleCoord, float2(0.0), res - float2(1.0))).a);
    col = clamp(col + float3(1.0, 1.0, 1.0) * whiteGlow * 0.68, 0.0, 1.0);

    return half4(half3(col), half(a));
}
"""

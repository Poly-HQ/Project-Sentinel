package com.music.bitchord.nfc

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    showBanner: Boolean = true,
    content: @Composable () -> Unit,
) {
    val warp by NfcTapController.warp.collectAsStateWithLifecycle()
    val syncSession by NfcTapSync.session.collectAsStateWithLifecycle()
    val timeline = remember { Animatable(0f) }
    val contactGlow by animateFloatAsState(
        targetValue = if (warp.phase == NfcWarpPhase.CONTACT) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "nfcContact",
    )
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current

    LaunchedEffect(warp.burstId) {
        if (warp.burstId > 0L) {
            timeline.snapTo(0f)
            timeline.animateTo(1f, animationSpec = tween(durationMillis = 1950, easing = LinearEasing))
            timeline.snapTo(0f)
        }
    }

    val raw = timeline.value
    val activeTimeline = raw > 0.001f && raw < 0.999f
    val activeContact = contactGlow > 0.01f

    val gather = if (activeTimeline) {
        when {
            raw < 0.22f -> easeOutExpo(raw / 0.22f)
            raw < 0.52f -> 1f - 0.35f * ((raw - 0.22f) / 0.30f)
            else -> (0.65f * (1f - ((raw - 0.52f) / 0.48f))).coerceIn(0f, 1f)
        }
    } else {
        contactGlow
    }

    val stage2Raw = if (activeTimeline) ((raw - 0.14f) / 0.36f).coerceIn(0f, 1f) else 0f
    val waveRaw = if (activeTimeline) ((raw - 0.38f) / 0.56f).coerceIn(0f, 1f) else 0f
    val waveProgress = easeOutExpo(waveRaw)

    val meteorRaw = if (activeTimeline && !warp.isSender) ((raw - 0.42f) / 0.30f).coerceIn(0f, 1f) else 0f
    val bottomImpactRaw = if (activeTimeline && !warp.isSender) ((raw - 0.68f) / 0.32f).coerceIn(0f, 1f) else 0f
    val bottomImpact = if (bottomImpactRaw > 0f) {
        val rise = (bottomImpactRaw / 0.16f).coerceIn(0f, 1f)
        val decay = (1f - ((bottomImpactRaw - 0.16f).coerceAtLeast(0f) / 0.84f)).coerceIn(0f, 1f)
        rise * decay * decay
    } else 0f

    val breathScale = when {
        activeTimeline && waveProgress > 0.01f && waveProgress < 0.95f -> {
            val bell = sin(waveProgress * PI).toFloat()
            1f - 0.024f * bell * (1f - waveProgress * 0.4f)
        }
        gather > 0.01f -> 1f - 0.014f * gather
        else -> 1f
    }

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(APPLE_WHITE_NFC_SHADER) }.getOrNull()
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

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val maxR = hypot(size.width.toDouble(), size.height.toDouble()).toFloat() * 1.25f

                if (gather > 0.01f) {
                    val crownR = size.width * (0.58f + 0.18f * gather)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.88f * gather),
                            0.22f to Color.White.copy(alpha = 0.56f * gather),
                            0.55f to Color.White.copy(alpha = 0.20f * gather),
                            1f to Color.Transparent,
                            center = Offset(cx, 0f),
                            radius = crownR,
                        ),
                        radius = crownR,
                        center = Offset(cx, 0f),
                    )
                    val coreR = size.width * (0.20f + 0.06f * gather)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.95f * gather),
                            0.55f to Color.White.copy(alpha = 0.35f * gather),
                            1f to Color.Transparent,
                            center = Offset(cx, 0f),
                            radius = coreR,
                        ),
                        radius = coreR,
                        center = Offset(cx, 0f),
                    )
                }

                if (activeTimeline && stage2Raw > 0.01f && stage2Raw < 0.99f) {
                    val beamAlpha = sin(stage2Raw * PI).toFloat()
                    val beamW = size.width * (0.34f + 0.14f * beamAlpha)
                    val beamH = size.height * (0.42f + 0.16f * stage2Raw)
                    drawOval(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.62f * beamAlpha),
                            0.45f to Color.White.copy(alpha = 0.22f * beamAlpha),
                            1f to Color.Transparent,
                            center = Offset(cx, size.height * 0.12f),
                            radius = maxOf(beamW, beamH * 0.6f),
                        ),
                        topLeft = Offset(cx - beamW * 0.5f, -beamH * 0.22f),
                        size = Size(beamW, beamH),
                    )
                }

                if (waveProgress > 0.005f && waveProgress < 0.995f) {
                    val fade = (1f - waveProgress).coerceIn(0f, 1f)
                    val ringR = maxR * waveProgress
                    val band = (size.width * 0.46f).coerceAtLeast(110f)
                    if (ringR > 16f) {
                        val inner = ((ringR - band) / ringR).coerceIn(0f, 0.92f)
                        val mid = ((ringR - band * 0.42f) / ringR).coerceIn(inner + 0.02f, 0.97f)
                        val outerPeak = ((ringR - band * 0.16f) / ringR).coerceIn(mid + 0.01f, 0.99f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to Color.Transparent,
                                inner to Color.Transparent,
                                mid to Color.White.copy(alpha = 0.42f * fade),
                                outerPeak to Color.White.copy(alpha = 0.26f * fade),
                                1f to Color.Transparent,
                                center = Offset(cx, 0f),
                                radius = ringR,
                            ),
                            radius = ringR,
                            center = Offset(cx, 0f),
                        )
                    }
                }

                if (meteorRaw > 0.01f && meteorRaw < 0.99f) {
                    val p0 = Offset(cx, size.height * 0.02f)
                    val p1 = Offset(cx + size.width * 0.14f, size.height * 0.44f)
                    val p2 = Offset(cx, size.height * 0.89f)
                    val headT = easeInOutCubic(meteorRaw)
                    val tailT = (headT - 0.34f).coerceAtLeast(0f)
                    val steps = 18
                    for (i in 0 until steps) {
                        val f0 = tailT + (headT - tailT) * (i.toFloat() / steps)
                        val f1 = tailT + (headT - tailT) * ((i + 1).toFloat() / steps)
                        val a = quadBezier(p0, p1, p2, f0)
                        val b = quadBezier(p0, p1, p2, f1)
                        val frac = (i + 1).toFloat() / steps
                        val alpha = frac * frac * (1f - meteorRaw * 0.25f)
                        drawLine(
                            color = Color.White.copy(alpha = 0.22f * alpha),
                            start = a,
                            end = b,
                            strokeWidth = 34f * frac + 8f,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.78f * alpha),
                            start = a,
                            end = b,
                            strokeWidth = 10f * frac + 2f,
                            cap = StrokeCap.Round,
                        )
                    }
                    val head = quadBezier(p0, p1, p2, headT)
                    val glowR = size.width * 0.24f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.92f),
                            0.35f to Color.White.copy(alpha = 0.45f),
                            1f to Color.Transparent,
                            center = head,
                            radius = glowR,
                        ),
                        radius = glowR,
                        center = head,
                    )
                }

                if (bottomImpact > 0.01f) {
                    val beamW = size.width * (1.28f + 0.22f * (1f - bottomImpact))
                    val beamH = size.height * 0.30f
                    drawOval(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.85f * bottomImpact),
                            0.34f to Color.White.copy(alpha = 0.44f * bottomImpact),
                            0.72f to Color.White.copy(alpha = 0.14f * bottomImpact),
                            1f to Color.Transparent,
                            center = Offset(cx, size.height * 0.94f),
                            radius = beamW * 0.52f,
                        ),
                        topLeft = Offset(cx - beamW * 0.5f, size.height - beamH * 0.72f),
                        size = Size(beamW, beamH),
                    )
                }
            }

            if (activeTimeline && warp.isSender && stage2Raw > 0.01f && stage2Raw < 0.98f) {
                val t = easeInOutCubic(stage2Raw)
                val p0 = Offset(wPx * 0.5f, hPx * 0.87f)
                val p1 = Offset(wPx * 0.62f, hPx * 0.46f)
                val p2 = Offset(wPx * 0.5f, hPx * 0.03f)
                val pos = quadBezier(p0, p1, p2, t)
                val stretch = sin(t * PI).toFloat()
                val sx = (1f - 0.84f * easeInQuart(t)) * (1f - 0.26f * stretch)
                val sy = (1f - 0.76f * easeInQuart(t)) * (1f + 0.52f * stretch)
                val rot = -10f * stretch
                val alpha = (1f - easeInQuart(t)).coerceIn(0f, 1f)
                val blurDp = 4f + 22f * stretch + 14f * t
                val blurPx = with(density) { blurDp.dp.toPx() }
                FlyingSongCapsule(
                    artworkUrl = warp.artworkUrl,
                    title = warp.trackTitle,
                    center = pos,
                    scaleX = sx.coerceAtLeast(0.08f),
                    scaleY = sy.coerceAtLeast(0.08f),
                    rotationZ = rot,
                    alpha = alpha,
                    blurPx = blurPx,
                )
            }

            if (activeTimeline && !warp.isSender && meteorRaw > 0.01f && meteorRaw < 0.99f) {
                val t = easeInOutCubic(meteorRaw)
                val p0 = Offset(wPx * 0.5f, hPx * 0.02f)
                val p1 = Offset(wPx * 0.64f, hPx * 0.44f)
                val p2 = Offset(wPx * 0.5f, hPx * 0.89f)
                val pos = quadBezier(p0, p1, p2, t)
                val stretch = sin(t * PI).toFloat()
                val sx = (0.16f + 0.84f * easeOutExpo(t)) * (1f - 0.22f * stretch)
                val sy = (0.24f + 0.76f * easeOutExpo(t)) * (1f + 0.46f * stretch)
                val rot = 9f * stretch
                val alpha = ((t / 0.15f).coerceIn(0f, 1f) * (1f - ((t - 0.84f).coerceAtLeast(0f) / 0.16f))).coerceIn(0f, 1f)
                val blurDp = (26f * (1f - t) + 12f * stretch).coerceAtLeast(0f)
                val blurPx = with(density) { blurDp.dp.toPx() }
                FlyingSongCapsule(
                    artworkUrl = warp.artworkUrl,
                    title = warp.trackTitle,
                    center = pos,
                    scaleX = sx.coerceAtLeast(0.1f),
                    scaleY = sy.coerceAtLeast(0.1f),
                    rotationZ = rot,
                    alpha = alpha,
                    blurPx = blurPx,
                )
            }
        }

        if (showBanner) {
            val pillTitle = warp.bannerTitle ?: if (syncSession.active) {
                val peer = syncSession.peerName.ifBlank { "Nearby phone" }
                if (syncSession.isHost) "Live Tap-Sync • $peer" else "Listening with $peer"
            } else null
            val pillSub = warp.bannerSubtitle ?: if (syncSession.active) {
                if (syncSession.isHost) "${syncSession.connectedPeers} connected on Wi-Fi" else "Synced in real time"
            } else null

            AnimatedVisibility(
                visible = !pillTitle.isNullOrBlank(),
                enter = fadeIn(tween(240)) + slideInVertically(
                    animationSpec = spring(stiffness = 320f, dampingRatio = 0.85f),
                    initialOffsetY = { -it },
                ),
                exit = fadeOut(tween(200)) + slideOutVertically(
                    animationSpec = tween(220),
                    targetOffsetY = { -it },
                ),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xE60D0D12))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
                        .clickable {
                            if (!syncSession.active) NfcTapController.dismissBanner()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (syncSession.active) Color(0xFF4ADE80) else Color.White),
                    )
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            text = pillTitle.orEmpty(),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.W600,
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!pillSub.isNullOrBlank()) {
                            Text(
                                text = pillSub,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = Color.White.copy(alpha = 0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (syncSession.active || warp.showLeaveSync) {
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .clickable {
                                    NfcTapSync.disconnect()
                                    NfcTapController.dismissBanner()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "Leave",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.W600,
                                ),
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlyingSongCapsule(
    artworkUrl: String,
    title: String,
    center: Offset,
    scaleX: Float,
    scaleY: Float,
    rotationZ: Float,
    alpha: Float,
    blurPx: Float,
) {
    val capsuleW = 240.dp
    val capsuleH = 58.dp
    val density = LocalDensity.current
    val halfW = with(density) { capsuleW.toPx() * 0.5f }
    val halfH = with(density) { capsuleH.toPx() * 0.5f }

    Row(
        modifier = Modifier
            .size(capsuleW, capsuleH)
            .graphicsLayer {
                translationX = center.x - halfW
                translationY = center.y - halfH
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.rotationZ = rotationZ
                this.alpha = alpha
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.75f) {
                    renderEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                        .asComposeRenderEffect()
                }
            }
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.28f))
            .border(1.25.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = title.ifBlank { "Now Playing" },
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.W700,
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val APPLE_WHITE_NFC_SHADER = """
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
    float maxDist = length(res) * 1.24;
    float2 dir = dist > 0.001 ? delta / dist : float2(0.0, 1.0);

    float2 sampleCoord = fragCoord;
    float blurRadius = 0.0;
    float whiteGlow = 0.0;

    if (gather > 0.001) {
        float gRadius = res.x * 0.85;
        float gFalloff = 1.0 - smoothstep(0.0, gRadius, dist);
        float pull = gFalloff * gFalloff * 38.0 * gather;
        sampleCoord += dir * pull;
        blurRadius += gFalloff * gFalloff * 18.0 * gather;
        whiteGlow += gFalloff * gFalloff * 0.52 * gather;
    }

    if (wave > 0.001 && wave < 0.999) {
        float waveR = wave * maxDist;
        float width = max(res.x * 0.40, 210.0);
        float dWave = (dist - waveR) / width;
        float ring = exp(-dWave * dWave * 2.1);
        float fade = (1.0 - wave) * (1.0 - wave * 0.28);
        float push = sin(dWave * 2.2) * ring * 58.0 * fade;
        sampleCoord -= dir * push;
        blurRadius += ring * 22.0 * fade;
        whiteGlow += ring * 0.44 * fade;
    }

    if (bottomImpact > 0.001) {
        float2 botOrigin = float2(res.x * 0.5, res.y * 0.94);
        float2 bDelta = (fragCoord - botOrigin) * float2(0.58, 1.35);
        float bDist = length(bDelta);
        float bFalloff = 1.0 - smoothstep(0.0, res.x * 0.72, bDist);
        blurRadius += bFalloff * bFalloff * 14.0 * bottomImpact;
        whiteGlow += bFalloff * bFalloff * 0.56 * bottomImpact;
    }

    float3 col = blurSample(sampleCoord, blurRadius, res);
    float a = float(content.eval(clamp(sampleCoord, float2(0.0), res - float2(1.0))).a);
    col = clamp(col + float3(1.0, 1.0, 1.0) * whiteGlow * 0.66, 0.0, 1.0);

    return half4(half3(col), half(a));
}
"""

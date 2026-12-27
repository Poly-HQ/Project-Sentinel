package com.music.bitchord.nfc

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val ExpoOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Composable
fun NfcGlowWarpContainer(
    modifier: Modifier = Modifier,
    showBanner: Boolean = true,
    content: @Composable () -> Unit,
) {
    val warp by NfcTapController.warp.collectAsStateWithLifecycle()
    val syncSession by NfcTapSync.session.collectAsStateWithLifecycle()
    val burstProgress = remember { Animatable(0f) }
    val contactGlow by animateFloatAsState(
        targetValue = if (warp.phase == NfcWarpPhase.CONTACT) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "nfcContact",
    )
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(warp.burstId) {
        if (warp.burstId > 0L) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(1f, animationSpec = tween(durationMillis = 1020, easing = ExpoOut))
            burstProgress.snapTo(0f)
        }
    }

    val p = burstProgress.value
    val activeBurst = p > 0.001f && p < 0.999f
    val activeContact = contactGlow > 0.01f
    val accent = Color(warp.accentColor)
    val secondary = Color(warp.secondaryColor)
    val breathScale = if (activeBurst) {
        val bell = kotlin.math.sin(p * Math.PI).toFloat()
        1f - 0.028f * bell * (1f - p * 0.45f)
    } else if (activeContact) {
        1f - 0.012f * contactGlow
    } else {
        1f
    }

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(APPLE_NFC_WARP_SHADER) }.getOrNull()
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
                        (activeBurst || activeContact) &&
                        boxSize.width > 0 &&
                        boxSize.height > 0
                    ) {
                        shader.setFloatUniform("resolution", boxSize.width.toFloat(), boxSize.height.toFloat())
                        shader.setFloatUniform("progress", p)
                        shader.setFloatUniform("contact", contactGlow)
                        shader.setFloatUniform("accentColor", accent.red, accent.green, accent.blue)
                        shader.setFloatUniform("secondaryColor", secondary.red, secondary.green, secondary.blue)
                        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
                    }
                },
        ) {
            content()
        }

        if ((activeBurst || activeContact) && boxSize.width > 0 && boxSize.height > 0) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val maxR = kotlin.math.hypot(size.width.toDouble(), size.height.toDouble()).toFloat() * 1.15f
                if (activeContact) {
                    val crownR = size.width * (0.48f + 0.14f * contactGlow)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.55f * contactGlow),
                            0.32f to accent.copy(alpha = 0.52f * contactGlow),
                            0.72f to secondary.copy(alpha = 0.22f * contactGlow),
                            1f to Color.Transparent,
                            center = Offset(cx, 0f),
                            radius = crownR,
                        ),
                        radius = crownR,
                        center = Offset(cx, 0f),
                    )
                }
                if (activeBurst) {
                    val fade = (1f - p).coerceIn(0f, 1f)
                    val ringR = maxR * p
                    val crownR = size.width * (0.65f + 0.35f * p)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.65f * fade * fade),
                            0.28f to accent.copy(alpha = 0.58f * fade),
                            0.68f to secondary.copy(alpha = 0.26f * fade),
                            1f to Color.Transparent,
                            center = Offset(cx, 0f),
                            radius = crownR,
                        ),
                        radius = crownR,
                        center = Offset(cx, 0f),
                    )
                    if (ringR > 8f) {
                        val band = (size.width * 0.26f).coerceAtLeast(40f)
                        val inner = ((ringR - band) / ringR).coerceIn(0f, 0.96f)
                        val peak = ((ringR - band * 0.35f) / ringR).coerceIn(inner + 0.01f, 0.99f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to Color.Transparent,
                                inner to Color.Transparent,
                                peak to Color.White.copy(alpha = 0.36f * fade),
                                0.98f to accent.copy(alpha = 0.42f * fade),
                                1f to Color.Transparent,
                                center = Offset(cx, 0f),
                                radius = ringR,
                            ),
                            radius = ringR,
                            center = Offset(cx, 0f),
                        )
                    }
                }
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
                        .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                        .clickable {
                            if (!syncSession.active) NfcTapController.dismissBanner()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (syncSession.active) Color(0xFF4ADE80) else accent),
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
                                .background(Color(0xFFFF6B63).copy(alpha = 0.2f))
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
                                color = Color(0xFFFF8A82),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val APPLE_NFC_WARP_SHADER = """
uniform shader content;
uniform float2 resolution;
uniform float progress;
uniform float contact;
uniform float3 accentColor;
uniform float3 secondaryColor;

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0, 1.0));
    float2 origin = float2(res.x * 0.5, 0.0);
    float2 delta = fragCoord - origin;
    float dist = length(delta);
    float maxDist = length(res) * 1.12;
    float2 dir = dist > 0.001 ? delta / dist : float2(0.0, 1.0);

    float2 sampleCoord = fragCoord;
    float chroma = 0.0;
    float glow = 0.0;

    if (contact > 0.001) {
        float cRadius = res.x * 0.62;
        float cFalloff = 1.0 - smoothstep(0.0, cRadius, dist);
        float pull = cFalloff * cFalloff * 24.0 * contact;
        sampleCoord -= dir * pull;
        chroma += cFalloff * 4.5 * contact;
        glow += cFalloff * cFalloff * 0.34 * contact;
    }

    if (progress > 0.001 && progress < 0.999) {
        float waveR = progress * maxDist;
        float width = max(res.x * 0.22, 120.0);
        float dWave = (dist - waveR) / width;
        float ring = exp(-dWave * dWave * 2.8);
        float fade = (1.0 - progress) * (1.0 - progress * 0.35);
        float push = sin(dWave * 2.4) * ring * 44.0 * fade;
        sampleCoord -= dir * push;
        chroma += ring * 13.0 * fade;
        glow += ring * 0.52 * fade;

        float crown = 1.0 - smoothstep(0.0, res.x * 0.82, dist);
        glow += crown * crown * 0.42 * fade;
    }

    float2 pR = clamp(sampleCoord + dir * chroma, float2(0.0), res - float2(1.0));
    float2 pG = clamp(sampleCoord, float2(0.0), res - float2(1.0));
    float2 pB = clamp(sampleCoord - dir * chroma, float2(0.0), res - float2(1.0));

    float r = float(content.eval(pR).r);
    float g = float(content.eval(pG).g);
    float b = float(content.eval(pB).b);
    float a = float(content.eval(pG).a);

    float mixFactor = clamp(dist / max(res.y * 0.75, 1.0), 0.0, 1.0);
    float3 tint = mix(accentColor, secondaryColor, mixFactor);
    float3 luminous = mix(tint, float3(1.0, 1.0, 1.0), 0.38);
    float3 col = clamp(float3(r, g, b) + luminous * glow * 0.62, 0.0, 1.0);

    return half4(half3(col), half(a));
}
"""

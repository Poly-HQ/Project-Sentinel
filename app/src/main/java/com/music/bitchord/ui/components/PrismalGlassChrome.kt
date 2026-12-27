package com.music.bitchord.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.styropyr0.prismal.drawPrismalGlass
import com.styropyr0.prismal.effects.applyPrismalGlassEffects
import com.styropyr0.prismal.sources.PrismalGlassLayer

val LocalPrismalBackdrop = staticCompositionLocalOf<PrismalGlassLayer?> { null }

val LocalPrismalGlassEnabled = staticCompositionLocalOf { false }

@Composable
fun Modifier.prismalGlassSurface(
    shape: () -> Shape,
    blurDp: Dp = 5.dp,
    refractionHeightDp: Dp = 12.dp,
    refractionAmountDp: Dp = 22.dp,
    chromaticAberration: Float = 0.25f,
    tint: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
): Modifier {
    val backdrop = LocalPrismalBackdrop.current
    if (!LocalPrismalGlassEnabled.current || backdrop == null) return this
    val density = LocalDensity.current
    return this.drawPrismalGlass(
        backdrop = backdrop,
        shape = shape,
        effects = {
            applyPrismalGlassEffects(
                density = density,
                adaptiveLuminance = false,
                luminance = 0.5f,
                blurRadiusPx = with(density) { blurDp.toPx() },
                refractionHeightPx = with(density) { refractionHeightDp.toPx() },
                refractionAmountPx = with(density) { refractionAmountDp.toPx() },
                chromaticAberration = chromaticAberration,
                useVibrancy = true,
            )
        },
        onDrawSurface = { drawRect(tint) },
    )
}

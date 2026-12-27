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
import com.styropyr0.prismal.PrismalBackdrop
import com.styropyr0.prismal.drawPrismalGlass
import com.styropyr0.prismal.effects.applyPrismalGlassEffects
import com.styropyr0.prismal.sources.PrismalGlassLayer
import com.styropyr0.prismal.specular.PrismalSpecular
import com.styropyr0.prismal.specular.PrismalSpecularStyle

val LocalPrismalBackdrop = staticCompositionLocalOf<PrismalGlassLayer?> { null }

val LocalPrismalGlassEnabled = staticCompositionLocalOf { false }

@Composable
fun Modifier.prismalGlassSurface(
    shape: () -> Shape,
    blurDp: Dp = 2.dp,
    refractionHeightDp: Dp = 16.dp,
    refractionAmountDp: Dp = 34.dp,
    chromaticAberration: Float = 0.48f,
    depthEffect: Boolean = true,
    specular: (() -> PrismalSpecular?)? = {
        PrismalSpecular(
            width = 0.5.dp,
            alpha = 0.42f,
            style = PrismalSpecularStyle.Default(
                color = Color.White.copy(alpha = 0.32f),
                angle = 45f,
                falloff = 1.4f,
            ),
        )
    },
    tint: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
): Modifier {
    val backdrop = LocalPrismalBackdrop.current ?: return this
    return this.prismalGlassSurface(
        backdrop = backdrop,
        shape = shape,
        blurDp = blurDp,
        refractionHeightDp = refractionHeightDp,
        refractionAmountDp = refractionAmountDp,
        chromaticAberration = chromaticAberration,
        depthEffect = depthEffect,
        specular = specular,
        tint = tint,
    )
}

@Composable
fun Modifier.prismalGlassSurface(
    backdrop: PrismalBackdrop,
    shape: () -> Shape,
    blurDp: Dp = 2.dp,
    refractionHeightDp: Dp = 16.dp,
    refractionAmountDp: Dp = 34.dp,
    chromaticAberration: Float = 0.48f,
    depthEffect: Boolean = true,
    specular: (() -> PrismalSpecular?)? = {
        PrismalSpecular(
            width = 0.5.dp,
            alpha = 0.42f,
            style = PrismalSpecularStyle.Default(
                color = Color.White.copy(alpha = 0.32f),
                angle = 45f,
                falloff = 1.4f,
            ),
        )
    },
    tint: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
): Modifier {
    if (!LocalPrismalGlassEnabled.current) return this
    val density = LocalDensity.current
    return this.drawPrismalGlass(
        backdrop = backdrop,
        shape = shape,
        specular = specular,
        effects = {
            applyPrismalGlassEffects(
                density = density,
                adaptiveLuminance = false,
                luminance = 0.5f,
                blurRadiusPx = with(density) { blurDp.toPx() },
                refractionHeightPx = with(density) { refractionHeightDp.toPx() },
                refractionAmountPx = with(density) { refractionAmountDp.toPx() },
                depthEffect = depthEffect,
                chromaticAberration = chromaticAberration,
                useVibrancy = true,
            )
        },
        onDrawSurface = { drawRect(tint) },
    )
}

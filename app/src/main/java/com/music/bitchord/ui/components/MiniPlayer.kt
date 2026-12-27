package com.music.bitchord.ui.components

import com.music.bitchord.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import com.music.bitchord.ui.player.rememberArtworkAuraColors
import com.music.bitchord.ui.rememberIsForeground
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.nfc.NfcTapController
import com.music.bitchord.ui.components.thumbnailBorder
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.playback.MusicOnlyPlayback
import com.music.bitchord.ui.player.PlayerDock
import com.music.bitchord.ui.player.PlayerSkipGlyph
import com.music.bitchord.ui.player.PlayerSkipMotion
import com.music.bitchord.ui.player.rememberPlayerSkipMotion
import com.music.bitchord.ui.player.PlayerPlayPauseGlyph
import com.music.bitchord.ui.player.rememberPlayerPlayPauseMotion
import com.music.bitchord.ui.player.AndroidMusicVideo
import com.music.bitchord.ui.player.androidAutoMixIncomingReveal
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.animateDpAsState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.canvas.CanvasSource
import com.music.bitchord.ui.player.AndroidCanvasArtworkPlayer
import com.music.bitchord.ui.player.CanvasContentMode
import com.styropyr0.prismal.shapes.PrismalRoundedRectangle
import com.styropyr0.prismal.sources.rememberPrismalCanvasSource
import com.styropyr0.prismal.sources.rememberPrismalMergedSource
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The transport buttons' touch target. Material's default 48dp is what a bar
 * this slim is really made of, so it sets the height on its own.
 */
private val GLYPH_SLOT = 40.dp

/**
 * The play and skip glyphs themselves.
 *
 * Deliberately grown inside [GLYPH_SLOT] rather than by growing the slot: the
 * slot is level with the 40dp artwork opposite it, and it is the taller of the
 * two that sets the row's height — so a bigger slot would make the whole bar
 * taller, which is not what a bigger glyph is being asked for. At 32 there is
 * still 4dp of clearance to the slot's edge on every side.
 */
private val GLYPH_SIZE = 32.dp

/** The spinner that stands in for the play glyph, kept in proportion to it. */
private val SPINNER_SIZE = 22.dp

/**
 * The gap between the two transport controls.
 *
 * Material asks for at least 8dp between adjacent touch targets, and these had
 * none: two [GLYPH_SLOT] boxes sharing an edge, so the boundary between "pause"
 * and "skip" was a line with nothing either side of it. What space there looked
 * to be was only the margin each glyph keeps inside its own slot, and a thumb
 * lands on a target's edge far more often than it lands on a glyph's.
 *
 * Taken from the title's width rather than the bar's height, so nothing above
 * or below it moves.
 */
private val TRANSPORT_GAP = 8.dp

/**
 * Vertical padding, which with the 40dp artwork sets the bar's height at 56dp
 * and so its pill radius at 28.
 */
private val ROW_PADDING_VERTICAL = 8.dp

/**
 * Horizontal padding, deliberately larger than the vertical.
 *
 * A pill's ends are semicircles, so the edge nearest the artwork is not the
 * one beside it but the one curving away above and below it. At the artwork's
 * top corner that edge has already come 8.4dp in from the left — level with
 * where square corners would have put the whole side. Padding the ends by the
 * vertical figure would leave the artwork touching the curve; 12 clears it
 * with room, and reads as centred rather than jammed into the round.
 */
private val ROW_PADDING_HORIZONTAL = 12.dp

/**
 * The artwork's corner, on the 8dp every other thumbnail in the app carries.
 *
 * It used to be 7, picked so the bar's corner could sit concentric with it.
 * A pill has no corner to be concentric with — its radius is whatever half the
 * height happens to be — so that constraint is gone and the artwork can go
 * back to matching [SongRow].
 */
private val ART_CORNER = 8.dp

/** Distance that makes a horizontal drag an intentional track change. */
private val TRACK_SWIPE_THRESHOLD = 72.dp

/**
 * How much further a drag may go sideways than up and still be a pull. A
 * thumb swiping up from the bottom of the screen travels on an arc, and judged
 * level, 1:1, a good share of real pulls came out sideways — too short to skip
 * a track, so they did nothing at all. Steeper than about 34 degrees above
 * level is a pull.
 */
private const val PULL_BIAS = 1.5f

/**
 * The finger distance over which the bar's own rise slows to about half its
 * starting rate. It is the player that follows the finger; the bar gives a
 * little and then less, so the pull visibly takes hold of something before
 * the player has come up over it.
 */
private val PULL_LIFT_EASE = 72.dp

/** The bar's rise per pixel of finger as a pull starts. */
private const val PULL_LIFT_RATE = 0.5f

/**
 * How far the bar rises for [pulled] pixels of finger: [PULL_LIFT_RATE] of the
 * finger to begin with, slowing the further it goes — a rubber band with no
 * end to it, so the bar keeps creeping up for as long as the finger does
 * rather than meeting a ceiling. Its rate is RATE / sqrt(1 + pulled / ease).
 */
private fun pullLift(pulled: Float, ease: Float): Float =
    if (pulled <= 0f || ease <= 0f) {
        0f
    } else {
        PULL_LIFT_RATE * 2f * ease * (sqrt(1f + pulled / ease) - 1f)
    }

/**
 * Pulling the mini player up into the full player, the way the full player is
 * pulled back down into it: the player follows the finger the whole way, and
 * on release carries on to whichever end the gesture meant — open for a flick
 * upwards or for most of the way up, closed for anything less.
 *
 * Implemented by the host, which owns the player's sheet.
 */
interface MiniPlayerPull {
    /** The finger moved this far, in pixels — negative is upwards. */
    fun drag(delta: Float)

    /** The finger lifted, moving this fast in pixels a second. */
    fun release(velocity: Float)
}

/**
 * Both of the bar's drags, for both mini-player materials: sideways through
 * the queue — a left swipe advances, a right one goes back, matching the full
 * player's artwork — and up into the player through [pull].
 *
 * One detector rather than one per axis, so a gesture is decided once, by the
 * way it is heading as it passes the touch slop. Two detectors raced each
 * other to their own axis's slop, and the sideways one was asked first — see
 * [PULL_BIAS] for what that did to pulls. The tap to expand is left to the
 * clickable, and is cancelled by this consuming the drag, as it was before.
 *
 * Under a pull the bar itself rises with it, less and less ([pullLift]), so this goes
 * where the bar's own transforms start: the finger is read outside that lift,
 * so a rising bar doesn't take distance off the finger it is following.
 *
 * Track swipes wait until the finger lifts, so one long gesture never skips
 * more than one item.
 */
@Composable
internal fun Modifier.miniPlayerGestures(
    pull: MiniPlayerPull?,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    locked: Boolean = false,
    onBlocked: () -> Unit = {},
    onHorizontalDrag: ((Float) -> Unit)? = null,
    onHorizontalDragEnd: ((draggedPx: Float, thresholdPx: Float) -> Boolean)? = null,
): Modifier {
    val currentPull by rememberUpdatedState(pull)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val currentLocked by rememberUpdatedState(locked)
    val currentOnBlocked by rememberUpdatedState(onBlocked)
    val currentOnHorizontalDrag by rememberUpdatedState(onHorizontalDrag)
    val currentOnHorizontalDragEnd by rememberUpdatedState(onHorizontalDragEnd)
    val scope = rememberCoroutineScope()
    val lift = remember { mutableFloatStateOf(0f) }
    val settle = remember { arrayOfNulls<Job>(1) }
    return pointerInput(Unit) {
        val trackThreshold = TRACK_SWIPE_THRESHOLD.toPx()
        val liftEase = PULL_LIFT_EASE.toPx()
        val maxVelocity = viewConfiguration.maximumFlingVelocity
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointer = down.id
            var start: PointerInputChange? = null
            var vertical = false
            while (start == null) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == pointer }
                    ?: return@awaitEachGesture
                if (!change.pressed || change.isConsumed) return@awaitEachGesture
                val moved = change.position - down.position
                if (moved.getDistance() < viewConfiguration.touchSlop) continue
                vertical = moved.y < 0f && abs(moved.x) < -moved.y * PULL_BIAS
                if (!vertical && abs(moved.x) < abs(moved.y)) return@awaitEachGesture
                if (vertical && currentPull == null) return@awaitEachGesture
                change.consume()
                start = change
            }
            val slopped = start ?: return@awaitEachGesture

            if (!vertical) {
                var dragged = slopped.position.x - down.position.x
                currentOnHorizontalDrag?.invoke(dragged)
                val finished = drag(pointer) { change ->
                    dragged += change.positionChange().x
                    currentOnHorizontalDrag?.invoke(dragged)
                    change.consume()
                }
                val handled = currentOnHorizontalDragEnd?.invoke(if (finished) dragged else 0f, trackThreshold) == true
                if (!finished || handled) return@awaitEachGesture
                val crossed = dragged <= -trackThreshold || dragged >= trackThreshold
                when {
                    currentLocked -> if (crossed) currentOnBlocked()
                    dragged <= -trackThreshold -> currentOnNext()
                    dragged >= trackThreshold -> currentOnPrevious()
                }
                return@awaitEachGesture
            }

            val target = currentPull ?: return@awaitEachGesture
            settle[0]?.cancel()
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            tracker.addPointerInputChange(slopped)
            target.drag(slopped.position.y - down.position.y)
            var pulled = 0f
            val finished = drag(pointer) { change ->
                val delta = change.positionChange().y
                change.consume()
                tracker.addPointerInputChange(change)
                pulled -= delta
                target.drag(delta)
                lift.floatValue = pullLift(pulled, liftEase)
            }
            target.release(
                if (finished) tracker.calculateVelocity().y.coerceIn(-maxVelocity, maxVelocity) else 0f,
            )
            val from = lift.floatValue
            settle[0] = scope.launch {
                animate(
                    initialValue = from,
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.65f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                ) { value, _ -> lift.floatValue = value }
            }
        }
    }.graphicsLayer { translationY = -lift.floatValue }
}

/**
 * The mini player's cover as one end of the player opening and closing — see
 * [PlayerDock]. Shared by both mini-player materials.
 *
 * Reports where it is on being placed, and nothing more: the coordinates are
 * the same object for as long as the cover is on screen, and the player turns
 * them into a position only on the frames it is actually flying to them, so a
 * bar folding and unfolding on every scroll pays nothing for this.
 *
 * Stands aside while the player's own artwork is on its way to or from here.
 * Read at draw, off the sheet's offset — a layer property per frame of the
 * sheet's travel, never a recomposition of the bar.
 */
@Composable
internal fun Modifier.playerDockArt(dock: PlayerDock?, corner: Dp): Modifier {
    if (dock == null) return this
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(dock) {
        onDispose { placed[0]?.let(dock::releaseMiniArt) }
    }
    return this
        .onPlaced { coordinates ->
            placed[0] = coordinates
            dock.reportMiniArt(coordinates, corner)
        }
        .graphicsLayer { alpha = if (dock.coversMiniArt) 0f else 1f }
}

/** The mini player's cover for a music video: 16:9 at the cover's 40dp height. */
private val VIDEO_ART_WIDTH = 71.dp

/** Frosted mini player that rides just above the floating tab bar. */
@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun MiniPlayer(
    song: Song,
    isPlaying: Boolean,
    isLoading: Boolean,
    hazeState: HazeState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onExpand: () -> Unit,
    controlsLocked: Boolean = false,
    onBlockedControl: () -> Unit = {},
    dock: PlayerDock? = null,
    pull: MiniPlayerPull? = null,
    animationsActive: Boolean = true,
    modifier: Modifier = Modifier,
    previousSong: Song? = null,
    nextSong: Song? = null,
    autoMixArtwork: (@Composable (String?, Modifier) -> Unit)? = null,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val nextMotion = rememberPlayerSkipMotion(active = animationsActive, reduceMotion = reduceAnimation)
    val playPauseMotion = rememberPlayerPlayPauseMotion(
        isPlaying = isPlaying,
        active = animationsActive && !isLoading,
        reduceMotion = reduceAnimation,
    )
    val shape = RoundedCornerShape(18.dp)
    val density = LocalDensity.current
    val cardGapPx = with(density) { MINI_CARD_GAP.toPx() }
    val scope = rememberCoroutineScope()
    val swipeOffsetX = remember { Animatable(0f) }
    var barWidthPx by remember { mutableFloatStateOf(0f) }
    var swipeJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(song.videoId) {
        if (swipeOffsetX.value != 0f) {
            swipeJob?.cancel()
            swipeOffsetX.snapTo(0f)
        }
    }

    val slideDistance = if (barWidthPx > 0f) barWidthPx + cardGapPx else 1f
    val showsPicture = song.isVideo && MusicOnlyPlayback.showsPicture(song.videoId)
    val animatedCanvasEnabled by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
    val canvasOverCellular by AppSettings.canvasOverCellular.collectAsStateWithLifecycle()
    val meteredConnection by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val disableSpotifyCanvas by AppSettings.disableSpotifyCanvas.collectAsStateWithLifecycle()
    val allowMiniCanvas = animatedCanvasEnabled && !showsPicture && (meteredConnection != true || canvasOverCellular)
    var miniCanvas by remember(song.videoId) {
        mutableStateOf(
            CanvasRepository.cached(song)?.takeUnless { disableSpotifyCanvas && it.source == CanvasSource.SPOTIFY },
        )
    }
    LaunchedEffect(song.videoId, song.albumName, allowMiniCanvas, disableSpotifyCanvas) {
        if (!allowMiniCanvas) {
            miniCanvas = null
            return@LaunchedEffect
        }
        val cached = CanvasRepository.cached(song)?.takeUnless { disableSpotifyCanvas && it.source == CanvasSource.SPOTIFY }
        miniCanvas = cached ?: CanvasRepository.canvasFor(song)
            ?.takeUnless { disableSpotifyCanvas && it.source == CanvasSource.SPOTIFY }
    }
    var showAnimatedArtwork by remember(song.videoId, miniCanvas?.url) { mutableStateOf(false) }
    var completedLoops by remember(song.videoId, miniCanvas?.url) { mutableIntStateOf(0) }
    var cycleToken by remember(song.videoId, miniCanvas?.url) { mutableIntStateOf(0) }
    var liveCanvasFrame by remember(song.videoId, miniCanvas?.url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(song.videoId, miniCanvas?.url, allowMiniCanvas, isPlaying, animationsActive, showAnimatedArtwork, cycleToken) {
        if (!allowMiniCanvas || miniCanvas == null) {
            showAnimatedArtwork = false
            liveCanvasFrame = null
            return@LaunchedEffect
        }
        if (!isPlaying || !animationsActive) return@LaunchedEffect
        if (!showAnimatedArtwork) {
            liveCanvasFrame = null
            delay(5_000L)
            completedLoops = 0
            showAnimatedArtwork = true
        } else {
            delay(26_000L)
            completedLoops = 0
            showAnimatedArtwork = false
            liveCanvasFrame = null
            cycleToken++
        }
    }
    val miniCanvasAlpha by animateFloatAsState(
        targetValue = if (showAnimatedArtwork && allowMiniCanvas && miniCanvas != null) 1f else 0f,
        animationSpec = tween(420),
        label = "miniCanvasCycleAlpha",
    )
    val mainAura = rememberMiniAuraState(
        song = song,
        liveFrame = liveCanvasFrame.takeIf { showAnimatedArtwork },
    )
    val pageBackdrop = LocalPrismalBackdrop.current
    val usePrismal = LocalPrismalGlassEnabled.current && pageBackdrop != null
    val cardSurfaceModifier: Modifier = if (usePrismal) {
        Modifier
            .prismalGlassSurface(
                shape = { PrismalRoundedRectangle(18.dp) },
                blurDp = 2.dp,
                refractionHeightDp = 16.dp,
                refractionAmountDp = 32.dp,
                chromaticAberration = 0.45f,
                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.24f),
            )
            .clip(shape)
    } else {
        Modifier
            .clip(shape)
            .then(
                if (reduceDynamicBlur) {
                    Modifier.background(MaterialTheme.colorScheme.surface)
                } else {
                    Modifier.optimizedHazeEffect(
                        state = hazeState,
                        style = HazeMaterials.thin(MaterialTheme.colorScheme.surface),
                    )
                },
            )
            .border(0.5.dp, Color.White.copy(alpha = 0.12f), shape)
    }
    val nfcImpactId by NfcTapController.miniPlayerImpact.collectAsStateWithLifecycle()
    val nfcApproachGlowState = NfcTapController.miniPlayerApproachGlow.collectAsStateWithLifecycle()
    val nfcWarpState = NfcTapController.warp.collectAsStateWithLifecycle()
    val outgoingNfcArtUrl by NfcTapController.outgoingMiniArtUrl.collectAsStateWithLifecycle()
    val pendingNfcRevealVid by NfcTapController.pendingMiniRevealVideoId.collectAsStateWithLifecycle()
    val freshImpactOnMount = remember {
        val age = System.currentTimeMillis() - NfcTapController.lastImpactAtMs
        NfcTapController.lastImpactAtMs > 0L && age in 0L..650L
    }
    var handledImpactId by remember {
        mutableStateOf(if (freshImpactOnMount) -1L else NfcTapController.miniPlayerImpact.value)
    }
    val jellyScaleX = remember { Animatable(if (freshImpactOnMount) 0.86f else 1f) }
    val jellyScaleY = remember { Animatable(if (freshImpactOnMount) 0.78f else 1f) }
    val jellyDropPx = remember { Animatable(if (freshImpactOnMount) 30f else 0f) }
    val nfcImpactGlow = remember { Animatable(if (freshImpactOnMount) 1f else 0f) }
    val nfcRevealProgress = remember { Animatable(1f) }
    var nfcRevealGen by remember { mutableStateOf(0L) }
    var nfcRevealOldArt by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(song.videoId, outgoingNfcArtUrl, pendingNfcRevealVid) {
        if (pendingNfcRevealVid == song.videoId && !outgoingNfcArtUrl.isNullOrBlank()) {
            nfcRevealOldArt = outgoingNfcArtUrl
            if (nfcRevealProgress.value >= 0.99f && System.currentTimeMillis() - NfcTapController.lastImpactAtMs > 650L) {
                nfcRevealProgress.snapTo(0f)
            }
        } else if (pendingNfcRevealVid != song.videoId) {
            nfcRevealOldArt = null
            nfcRevealProgress.snapTo(1f)
        }
    }

    LaunchedEffect(nfcImpactId) {
        val shouldTrigger = (nfcImpactId > 0L && nfcImpactId != handledImpactId) ||
            (handledImpactId == -1L && freshImpactOnMount)
        if (shouldTrigger) {
            handledImpactId = nfcImpactId
            launch {
                jellyScaleX.snapTo(1.095f)
                jellyScaleX.animateTo(1f, spring(dampingRatio = 0.36f, stiffness = 400f))
            }
            launch {
                jellyScaleY.snapTo(0.85f)
                jellyScaleY.animateTo(1f, spring(dampingRatio = 0.34f, stiffness = 400f))
            }
            launch {
                jellyDropPx.snapTo(24f)
                jellyDropPx.animateTo(0f, spring(dampingRatio = 0.38f, stiffness = 400f))
            }
            launch {
                nfcImpactGlow.snapTo(1f)
                nfcImpactGlow.animateTo(0f, tween(920, easing = FastOutSlowInEasing))
            }
            if (nfcRevealOldArt != null) {
                nfcRevealGen++
                launch {
                    nfcRevealProgress.snapTo(0f)
                    nfcRevealProgress.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
                    nfcRevealOldArt = null
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { NfcTapController.updateMiniPlayerBounds(null) }
    }

    val mainCardSurfaceModifier: Modifier = if (usePrismal) {
        val auraBackdrop = rememberPrismalCanvasSource {
            drawMiniAuraBlooms(mainAura, intensity = 1.15f)
            val approach = nfcApproachGlowState.value
            val glow = maxOf(nfcImpactGlow.value, approach * 0.72f)
            if (glow > 0.005f) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val radius = size.width * 0.74f
                val warpVal = nfcWarpState.value
                val warpAccent = Color(if (warpVal.isExchange) warpVal.peerAccentColor else warpVal.accentColor)
                if (approach > 0.01f) {
                    drawRect(
                        brush = Brush.radialGradient(
                            0f to warpAccent.copy(alpha = 0.78f * approach),
                            0.55f to warpAccent.copy(alpha = 0.34f * approach),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.5f, 0f),
                            radius = size.width * 0.68f,
                        ),
                    )
                }
                drawRect(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.96f * glow),
                        0.45f to Color.White.copy(alpha = 0.55f * glow),
                        1f to Color.White.copy(alpha = 0.16f * glow),
                        center = center,
                        radius = radius,
                    ),
                )
                drawLine(
                    brush = Brush.horizontalGradient(
                        0f to Color.White.copy(alpha = 0.5f * glow),
                        0.5f to Color.White.copy(alpha = 1.0f * glow),
                        1f to Color.White.copy(alpha = 0.5f * glow),
                    ),
                    start = Offset(0f, 3f),
                    end = Offset(size.width, 3f),
                    strokeWidth = 10f,
                )
            }
        }
        val mergedMiniBackdrop = rememberPrismalMergedSource(pageBackdrop!!, auraBackdrop)
        Modifier
            .prismalGlassSurface(
                backdrop = mergedMiniBackdrop,
                shape = { PrismalRoundedRectangle(18.dp) },
                blurDp = 2.dp,
                refractionHeightDp = 18.dp,
                refractionAmountDp = 36.dp,
                chromaticAberration = 0.52f,
                tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.22f),
            )
            .clip(shape)
    } else {
        cardSurfaceModifier
    }

    Box(
        modifier = modifier
            .padding(horizontal = MINI_PLAYER_GUTTER)
            .onSizeChanged { barWidthPx = it.width.toFloat() }
            .miniPlayerGestures(
                pull = pull,
                onNext = {
                    haptics.play(Haptic.SkipNext)
                    onNext()
                },
                onPrevious = {
                    haptics.play(Haptic.SkipPrevious)
                    onPrevious()
                },
                locked = controlsLocked,
                onBlocked = onBlockedControl,
                onHorizontalDrag = { dragged ->
                    if (controlsLocked || reduceAnimation) return@miniPlayerGestures
                    val canLeft = nextSong != null
                    val canRight = previousSong != null
                    val target = when {
                        dragged < 0f && !canLeft -> dragged * 0.2f
                        dragged > 0f && !canRight -> dragged * 0.2f
                        else -> dragged
                    }
                    swipeJob?.cancel()
                    scope.launch { swipeOffsetX.snapTo(target) }
                },
                onHorizontalDragEnd = { dragged, threshold ->
                    val crossedLeft = dragged <= -threshold
                    val crossedRight = dragged >= threshold
                    when {
                        controlsLocked -> {
                            swipeJob?.cancel()
                            swipeJob = scope.launch {
                                swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow))
                            }
                            if (crossedLeft || crossedRight) onBlockedControl()
                            true
                        }
                        crossedLeft && nextSong != null && !reduceAnimation -> {
                            haptics.play(Haptic.SkipNext)
                            swipeJob?.cancel()
                            swipeJob = scope.launch {
                                swipeOffsetX.animateTo(-slideDistance, tween(220, easing = FastOutSlowInEasing))
                                onNext()
                                swipeOffsetX.snapTo(0f)
                            }
                            true
                        }
                        crossedRight && previousSong != null && !reduceAnimation -> {
                            haptics.play(Haptic.SkipPrevious)
                            swipeJob?.cancel()
                            swipeJob = scope.launch {
                                swipeOffsetX.animateTo(slideDistance, tween(220, easing = FastOutSlowInEasing))
                                onPrevious()
                                swipeOffsetX.snapTo(0f)
                            }
                            true
                        }
                        else -> {
                            if (!reduceAnimation && swipeOffsetX.value != 0f) {
                                swipeJob?.cancel()
                                swipeJob = scope.launch {
                                    swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow))
                                }
                            }
                            false
                        }
                    }
                },
            ),
    ) {
        val offset = swipeOffsetX.value
        if (offset < -1f && nextSong != null && barWidthPx > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationX = slideDistance + offset }
                    .then(cardSurfaceModifier),
            ) {
                MiniThumbnailAura(song = nextSong, modifier = Modifier.matchParentSize())
                MiniPlayerPreviewRow(song = nextSong, modifier = Modifier.fillMaxWidth())
            }
        }
        if (offset > 1f && previousSong != null && barWidthPx > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationX = -slideDistance + offset }
                    .then(cardSurfaceModifier),
            ) {
                MiniThumbnailAura(song = previousSong, modifier = Modifier.matchParentSize())
                MiniPlayerPreviewRow(song = previousSong, modifier = Modifier.fillMaxWidth())
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    NfcTapController.updateMiniPlayerBounds(coords.boundsInRoot())
                }
                .graphicsLayer {
                    translationX = offset
                    translationY = jellyDropPx.value
                    scaleX = jellyScaleX.value
                    scaleY = jellyScaleY.value
                }
                .then(mainCardSurfaceModifier)
                .clickable(onClick = onExpand),
        ) {
            MiniThumbnailAura(
                song = song,
                modifier = Modifier.matchParentSize(),
                intensity = if (usePrismal) 0.48f else 1f,
                precomputed = mainAura,
            )
            Canvas(modifier = Modifier.matchParentSize()) {
                val approach = nfcApproachGlowState.value
                val glow = maxOf(nfcImpactGlow.value, approach * 0.65f)
                if (glow > 0.005f) {
                    val g2 = glow * glow
                    val center = Offset(size.width * 0.5f, size.height * 0.5f)
                    val r = maxOf(size.width * 0.62f, size.height * 1.4f)
                    if (approach > 0.01f) {
                        val warpVal = nfcWarpState.value
                        val warpAccent = Color(if (warpVal.isExchange) warpVal.peerAccentColor else warpVal.accentColor)
                        drawRect(
                            brush = Brush.radialGradient(
                                0f to warpAccent.copy(alpha = (if (usePrismal) 0.28f else 0.42f) * approach),
                                0.62f to Color.Transparent,
                                center = Offset(size.width * 0.5f, 0f),
                                radius = size.width * 0.64f,
                            ),
                        )
                    }
                    drawRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = (if (usePrismal) 0.34f else 0.56f) * glow),
                            0.55f to Color.White.copy(alpha = (if (usePrismal) 0.14f else 0.24f) * g2),
                            1f to Color.Transparent,
                            center = center,
                            radius = r,
                        ),
                    )
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.92f * glow),
                            0.5f to Color.White.copy(alpha = 0.42f * glow),
                            1f to Color.White.copy(alpha = 0.78f * glow),
                        ),
                        cornerRadius = CornerRadius(18.dp.toPx()),
                        style = Stroke(width = 2.2.dp.toPx()),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = ROW_PADDING_HORIZONTAL,
                        vertical = ROW_PADDING_VERTICAL,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            val artWidth by animateDpAsState(
                targetValue = if (showsPicture && !VideoThumbnails.square) VIDEO_ART_WIDTH else 40.dp,
                label = "miniArtWidth",
            )
            val artShape = RoundedCornerShape(ART_CORNER)
            Box(
                modifier = Modifier
                    .size(width = artWidth, height = 40.dp)
                    .playerDockArt(dock, ART_CORNER)
                    .graphicsLayer {
                        val thumbGlow = mainAura.c0.value
                        if (thumbGlow != Color.Transparent) {
                            this.shape = artShape
                            clip = false
                            shadowElevation = 14.dp.toPx()
                            ambientShadowColor = thumbGlow.copy(alpha = 0.85f)
                            spotShadowColor = thumbGlow.copy(alpha = 0.78f)
                        }
                    }
                    .clip(artShape)
                    .thumbnailBorder(artShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                val activeOldArt = nfcRevealOldArt
                if (!activeOldArt.isNullOrBlank()) {
                    AsyncImage(
                        model = activeOldArt.artworkAt(ROW_ART_PX),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    val revealMod = androidAutoMixIncomingReveal(
                        eased = { nfcRevealProgress.value },
                        reducedMotion = { reduceAnimation },
                        generation = nfcRevealGen,
                        blurEnabled = true,
                    )
                    Box(modifier = Modifier.fillMaxSize().then(revealMod)) {
                        MiniPlayerArtwork(song, autoMixArtwork)
                    }
                } else {
                    MiniPlayerArtwork(song, autoMixArtwork)
                }
                if (showsPicture) {
                    AndroidMusicVideo(
                        videoId = song.videoId,
                        fit = false,
                        onRenderedChanged = {},
                        modifier = Modifier.fillMaxSize(),
                        priority = 0,
                    )
                } else if (miniCanvas != null && allowMiniCanvas) {
                    AndroidCanvasArtworkPlayer(
                        canvas = miniCanvas!!,
                        isPlaying = isPlaying && animationsActive && showAnimatedArtwork,
                        contentMode = CanvasContentMode.CROP,
                        presentationAlpha = { miniCanvasAlpha },
                        frameCapturePx = 32,
                        refreshFrameEveryMs = 300L,
                        onFrameCaptured = { frame ->
                            if (showAnimatedArtwork) liveCanvasFrame = frame
                        },
                        onLoopCompleted = {
                            if (showAnimatedArtwork) {
                                completedLoops++
                                if (completedLoops >= 2) {
                                    completedLoops = 0
                                    showAnimatedArtwork = false
                                    liveCanvasFrame = null
                                    cycleToken++
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                ExplicitSongTitle(
                    song = song,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    badgeColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    fadeOverflow = true,
                )
                FadingLine(
                    text = song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isLoading) {
                Box(Modifier.size(GLYPH_SLOT), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onBackground,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(SPINNER_SIZE),
                    )
                }
            } else {
                IconButton(
                    onClick = {
                        haptics.play(if (isPlaying) Haptic.Pause else Haptic.Resume)
                        playPauseMotion.onTap()
                        onPlayPause()
                    },
                    modifier = Modifier.size(GLYPH_SLOT),
                ) {
                    PlayerPlayPauseGlyph(
                        motion = playPauseMotion,
                        play = Icons.Rounded.PlayArrow,
                        pause = Icons.Rounded.Pause,
                        playPainter = rememberVectorPainter(Icons.Rounded.PlayArrow),
                        pausePainter = rememberVectorPainter(Icons.Rounded.Pause),
                        contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(GLYPH_SIZE),
                    )
                }
            }
            Spacer(Modifier.width(TRANSPORT_GAP))
            IconButton(
                onClick = {
                    haptics.play(Haptic.SkipNext)
                    nextMotion.onTap()
                    onNext()
                },
                enabled = !controlsLocked,
                modifier = Modifier.size(GLYPH_SLOT),
            ) {
                MiniPlayerNextGlyph(
                    motion = nextMotion,
                    tint = MaterialTheme.colorScheme.onBackground
                        .copy(alpha = if (controlsLocked) 0.3f else 1f),
                )
            }
        }
        }
    }
}

internal class MiniAuraState(
    val c0: State<Color>,
    val c1: State<Color>,
    val c2: State<Color>,
    val c3: State<Color>,
    val phase: State<Float>,
)

private fun extractEdgeAmbilightColors(image: ImageBitmap): List<Color> {
    val bmp = image.asAndroidBitmap()
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) return emptyList()
    val hsv = FloatArray(3)
    fun sampleBand(x0: Int, y0: Int, x1: Int, y1: Int): Color {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        var fallbackR = 0L
        var fallbackG = 0L
        var fallbackB = 0L
        var fallbackCount = 0L
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val px = bmp.getPixel(x, y)
                val r = android.graphics.Color.red(px)
                val g = android.graphics.Color.green(px)
                val b = android.graphics.Color.blue(px)
                fallbackR += r
                fallbackG += g
                fallbackB += b
                fallbackCount++
                if (r + g + b > 36) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
            }
        }
        val denom = if (count > 0L) count else fallbackCount.coerceAtLeast(1L)
        val avgR = ((if (count > 0L) rSum else fallbackR) / denom).toInt().coerceIn(0, 255)
        val avgG = ((if (count > 0L) gSum else fallbackG) / denom).toInt().coerceIn(0, 255)
        val avgB = ((if (count > 0L) bSum else fallbackB) / denom).toInt().coerceIn(0, 255)
        android.graphics.Color.RGBToHSV(avgR, avgG, avgB, hsv)
        hsv[1] = (hsv[1] * 1.28f).coerceIn(0f, 1f)
        if (hsv[2] > 0.06f) hsv[2] = hsv[2].coerceIn(0.32f, 0.96f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }
    val bandY = (h / 3).coerceAtLeast(1)
    val bandX = (w / 3).coerceAtLeast(1)
    return listOf(
        sampleBand(0, 0, w, bandY),
        sampleBand((w - bandX).coerceAtLeast(0), 0, w, h),
        sampleBand(0, (h - bandY).coerceAtLeast(0), w, h),
        sampleBand(0, 0, bandX, h),
    )
}

@Composable
private fun rememberMiniAuraState(
    song: Song,
    liveFrame: ImageBitmap? = null,
): MiniAuraState {
    val model = rememberRemoteArtworkUrl(song)?.artworkAt(ROW_ART_PX)
    val staticPalette = rememberArtworkAuraColors(model)
    var dynamicPalette by remember(song.videoId) { mutableStateOf<List<Color>?>(null) }
    LaunchedEffect(liveFrame) {
        dynamicPalette = if (liveFrame == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                runCatching { extractEdgeAmbilightColors(liveFrame) }.getOrNull()
            }
        }
    }
    val palette = dynamicPalette?.takeIf { it.isNotEmpty() } ?: staticPalette
    val c0 = animateColorAsState(palette.getOrNull(0) ?: Color.Transparent, tween(300), label = "aura0")
    val c1 = animateColorAsState(palette.getOrNull(1) ?: palette.getOrNull(0) ?: Color.Transparent, tween(300), label = "aura1")
    val c2 = animateColorAsState(palette.getOrNull(2) ?: palette.getOrNull(0) ?: Color.Transparent, tween(300), label = "aura2")
    val c3 = animateColorAsState(palette.getOrNull(3) ?: palette.getOrNull(1) ?: palette.getOrNull(0) ?: Color.Transparent, tween(300), label = "aura3")
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val foreground = rememberIsForeground()
    val phase = remember { mutableFloatStateOf(0f) }
    val hasColor = palette.isNotEmpty()
    LaunchedEffect(reduceAnimation, foreground, hasColor) {
        if (reduceAnimation || !foreground || !hasColor) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phase.floatValue += dt * 1.15f
                }
                lastNanos = frameNanos
            }
        }
    }
    return remember(c0, c1, c2, c3, phase) { MiniAuraState(c0, c1, c2, c3, phase) }
}

private fun DrawScope.drawMiniAuraBlooms(aura: MiniAuraState, intensity: Float = 1f) {
    val col0 = aura.c0.value
    val col1 = aura.c1.value
    val col2 = aura.c2.value
    val col3 = aura.c3.value
    if (col0 == Color.Transparent && col1 == Color.Transparent && col2 == Color.Transparent && col3 == Color.Transparent) {
        return
    }
    val h = size.height
    val thumbCenterX = (ROW_PADDING_HORIZONTAL + 20.dp).toPx()
    val thumbCenterY = h * 0.5f
    val edgeOffset = h * 0.28f
    val sway = h * 0.08f
    val t = aura.phase.value
    val pulse0 = 1f + 0.07f * sin(t * 0.9f)
    val pulse1 = 1f + 0.07f * sin(t * 1.1f + 1.8f)
    val pulse2 = 1f + 0.07f * sin(t * 0.75f + 3.2f)
    val pulse3 = 1f + 0.07f * sin(t * 1.25f + 4.7f)
    val blooms = arrayOf(
        Triple(
            Offset(thumbCenterX + sway * sin(t * 0.9f), thumbCenterY - edgeOffset + sway * cos(t * 0.8f)),
            h * 0.90f * pulse0,
            col0 to 0.58f * intensity,
        ),
        Triple(
            Offset(thumbCenterX + edgeOffset + sway * cos(-t * 1.1f + 1.8f), thumbCenterY + sway * sin(-t * 0.95f + 1.4f)),
            h * 0.88f * pulse1,
            col1 to 0.52f * intensity,
        ),
        Triple(
            Offset(thumbCenterX + sway * sin(t * 0.75f + 3.2f), thumbCenterY + edgeOffset + sway * cos(t * 1.05f + 2.6f)),
            h * 0.92f * pulse2,
            col2 to 0.48f * intensity,
        ),
        Triple(
            Offset(thumbCenterX - edgeOffset + sway * cos(t * 1.25f + 4.7f), thumbCenterY + sway * sin(-t * 0.85f + 4.1f)),
            h * 0.84f * pulse3,
            col3 to 0.46f * intensity,
        ),
    )
    for ((center, radius, colorAndAlpha) in blooms) {
        val (color, peakAlpha) = colorAndAlpha
        if (color == Color.Transparent || peakAlpha <= 0f) continue
        drawCircle(
            brush = Brush.radialGradient(
                0f to color.copy(alpha = peakAlpha.coerceAtMost(1f)),
                0.52f to color.copy(alpha = (peakAlpha * 0.38f).coerceAtMost(1f)),
                1f to Color.Transparent,
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )
    }
}

@Composable
internal fun MiniThumbnailAura(
    song: Song,
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
    precomputed: MiniAuraState? = null,
) {
    val aura = precomputed ?: rememberMiniAuraState(song)
    Canvas(modifier = modifier) {
        drawMiniAuraBlooms(aura, intensity)
    }
}

private val MINI_PLAYER_GUTTER = 8.dp
private val MINI_CARD_GAP = 10.dp

@Composable
private fun MiniPlayerPreviewRow(song: Song, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(
                horizontal = ROW_PADDING_HORIZONTAL,
                vertical = ROW_PADDING_VERTICAL,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(ART_CORNER))
                .thumbnailBorder(RoundedCornerShape(ART_CORNER))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            MiniPlayerArtwork(song, autoMixArtwork = null)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            ExplicitSongTitle(
                song = song,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                badgeColor = MaterialTheme.colorScheme.onSurfaceVariant,
                fadeOverflow = true,
            )
            FadingLine(
                text = song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(GLYPH_SLOT + TRANSPORT_GAP + GLYPH_SLOT))
    }
}

@Composable
internal fun MiniPlayerArtwork(song: Song, autoMixArtwork: (@Composable (String?, Modifier) -> Unit)?) {
    val model = rememberRemoteArtworkUrl(song)?.artworkAt(ROW_ART_PX)
    val modifier = Modifier.fillMaxSize()
    if (autoMixArtwork != null) {
        autoMixArtwork(model, modifier)
    } else {
        AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    }
}

/**
 * The full player's skip-forward glyph, at the mini player's scale.
 *
 * Sized against the play glyph beside it the way the full player sizes it
 * against its own play button — about half as wide again and two thirds as
 * tall — and squashed by the same 0.85, so the two players' next buttons
 * read as one glyph at two sizes. Shared with the glass bar's docked player.
 */
@Composable
internal fun MiniPlayerNextGlyph(tint: Color, motion: PlayerSkipMotion) {
    PlayerSkipGlyph(
        motion = motion,
        contentDescription = stringResource(R.string.widget_next),
        tint = tint,
        modifier = Modifier
            .size(NEXT_GLYPH_SIZE)
            .graphicsLayer { scaleY = 0.85f },
    )
}

private val NEXT_GLYPH_SIZE = 25.dp

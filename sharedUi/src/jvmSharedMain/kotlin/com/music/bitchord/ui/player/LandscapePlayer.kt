package com.music.bitchord.ui.player

import com.music.bitchord.sharedui.resources.*

import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.ui.graphics.FADE_CURVE_STOPS
import com.music.bitchord.ui.graphics.smootherStep
import com.music.bitchord.ui.components.ExplicitBadge
import com.music.bitchord.ui.components.menuAnchor
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.theme.stableStatusBarInsets
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.canvas.CanvasSource
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.usesDeviceLikes

/**
 * The widest the two columns are allowed to get between them, centred in
 * whatever is left over.
 *
 * Without a cap the lyric column simply takes every pixel past the artwork,
 * and on a wide window that is a column of text with a hand's width of empty
 * backdrop trailing off the right of every line. Lyrics are read down, not
 * across: past a certain measure the extra width is further for the eye to
 * travel back rather than more room for the words.
 */
private val LANDSCAPE_PLAYER_MAX_WIDTH = 1100.dp

/**
 * Below this height the landscape player tightens its right column — smaller
 * transport, shorter gaps — so a phone on its side fits the credits, the
 * scrubber, the transport and the volume bar between its status and
 * navigation bars without any of them falling off the bottom.
 */
private val LANDSCAPE_COMPACT_HEIGHT = 440.dp

/**
 * Side margin of the landscape player's sleeve column and credits on a
 * phone-height window, in place of [PLAYER_GUTTER].
 */
private val LANDSCAPE_GUTTER_COMPACT = 20.dp

/**
 * How the right column hands over between the player, the lyrics and the
 * queue. The left column never moves, so a crossfade is the whole transition —
 * the same page being turned, not a panel being opened.
 */
private const val LANDSCAPE_PANE_FADE_IN_MS = 220
private const val LANDSCAPE_PANE_FADE_IN_DELAY_MS = 90
private const val LANDSCAPE_PANE_FADE_OUT_MS = 140

/** Which of its three things the player's content column is showing. */
internal enum class PlayerPane { Main, Lyrics, Queue }

/** The landscape sleeve's corner radius, at rest. */
internal val LANDSCAPE_ART_CORNER = 10.dp

/** The landscape sleeve's shape at rest, for a caller with no docking to do. */
private val LandscapeArtShape = RoundedCornerShape(LANDSCAPE_ART_CORNER)

/** Room above the landscape columns for the sheet's drag handle. */
private val LANDSCAPE_HANDLE_STRIP = 24.dp

/**
 * The player in a landscape window — a tablet, or a phone on its side. See
 * [landscapePlayerAvailable].
 *
 * Two columns of equal width. The left one is the same in every state: the
 * sleeve, and under it the lyrics / output / queue row with the output name —
 * the controls for *which* of the three the right column shows. The right one
 * is that one thing: the credits and transport, the lyric sheet or the queue.
 * Nothing else is drawn twice and nothing moves between columns, so opening
 * the lyrics or the queue is only ever the right column's page being turned.
 *
 * Purely the arrangement. Every slot is built by [NowPlayingScreen], which is
 * where the state behind all of them lives — the same state the portrait
 * player reads, so rotating mid-song carries the open panel, the scrub and the
 * translation mode straight across.
 *
 * Held to [LANDSCAPE_PLAYER_MAX_WIDTH] and centred, inside the safe-drawing
 * insets: a phone on its side has its status bar, navigation bar and camera
 * cutout down the short edges, and the player's content keeps clear of all
 * three while its backdrop still runs underneath them.
 */
internal const val LANDSCAPE_ART_FADE_FRACTION = 0.34f

private fun Modifier.artworkRightFade(shown: () -> Float, fraction: () -> Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val share = shown()
        val frac = fraction()
        if (share > 0f && frac > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colorStops = Array(FADE_CURVE_STOPS + 1) { i ->
                        val t = i / FADE_CURVE_STOPS.toFloat()
                        t to Color.Black.copy(alpha = 1f - share * smootherStep(t))
                    },
                    startX = size.width * (1f - frac),
                    endX = size.width,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
internal fun LandscapePlayerLayout(
    pane: PlayerPane,
    background: @Composable (Modifier) -> Unit,
    artwork: @Composable (Modifier) -> Unit,
    mainPane: @Composable (compact: Boolean) -> Unit,
    lyricsPane: @Composable () -> Unit,
    queuePane: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        background(Modifier.fillMaxSize())

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val compact = maxHeight < LANDSCAPE_COMPACT_HEIGHT
            val gutter = if (compact) LANDSCAPE_GUTTER_COMPACT else PLAYER_GUTTER
            val artWidth = minOf(maxWidth * 0.46f, maxHeight * 1.06f)
            val rightStart = (artWidth * 0.96f + 16.dp).coerceAtLeast(maxWidth * 0.48f)

            artwork(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(artWidth)
                    .fillMaxHeight(),
            )

            val paneEasing = remember { CubicBezierEasing(0.16f, 1f, 0.3f, 1f) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = rightStart)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing
                            .union(stableStatusBarInsets())
                            .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End),
                    )
                    .padding(
                        end = gutter,
                        top = if (compact) 10.dp else 18.dp,
                        bottom = if (compact) 8.dp else 16.dp,
                    ),
            ) {
                AnimatedContent(
                    targetState = pane,
                    transitionSpec = {
                        val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (fadeIn(tween(260, delayMillis = 40, easing = paneEasing)) +
                            slideInHorizontally(tween(280, easing = paneEasing)) { direction * 32 } +
                            scaleIn(initialScale = 0.97f, animationSpec = tween(280, easing = paneEasing))) togetherWith
                            (fadeOut(tween(170, easing = FastOutSlowInEasing)) +
                                slideOutHorizontally(tween(190, easing = FastOutSlowInEasing)) { -direction * 32 })
                    },
                    contentAlignment = Alignment.TopStart,
                    modifier = Modifier.fillMaxSize(),
                    label = "landscapePane",
                ) { shown ->
                    when (shown) {
                        PlayerPane.Main -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            mainPane(compact)
                        }
                        PlayerPane.Lyrics -> Box(modifier = Modifier.fillMaxSize()) {
                            lyricsPane()
                        }
                        PlayerPane.Queue -> Box(modifier = Modifier.fillMaxSize()) {
                            queuePane()
                        }
                    }
                }
            }
        }
    }
}

/**
 * The landscape player's sleeve: the still cover, and over it the looping
 * clip when there is one.
 *
 * Draws from the screen's own [request][PlayerArtwork.request] rather than a
 * request of its own, so it shares the portrait sleeve's bitmap, its retries
 * and its [loaded][PlayerArtwork.loaded] — rotating never reloads the cover.
 *
 * The clip keeps playing whichever pane is up. The portrait player stops it
 * because its sleeve shrinks to a thumbnail behind a panel; this one never
 * shrinks.
 */
@Composable
internal fun LandscapeArtwork(
    art: PlayerArtwork,
    autoMixFrames: AutoMixCoverFrames?,
    artLoaded: Boolean,
    canvas: CanvasArtwork?,
    canvasPair: AutoMixCanvasTracks?,
    canvasRendered: Boolean,
    isPlaying: Boolean,
    onCanvasRenderedChange: (Boolean) -> Unit,
    hideCanvas: Boolean,
    /** A hidden clip's opacity: zero, or an outgoing Spotify Canvas fading out before an AutoMix reveal. */
    hiddenCanvasAlpha: () -> Float = { 0f },
    /** Hold the outgoing clip on its frame for the AutoMix reveal. */
    freezeCanvas: Boolean = false,
    transitionAlpha: () -> Float,
    transitionStill: () -> ImageBitmap?,
    transitionStillVisible: () -> Boolean,
    captureStill: Boolean,
    onStillCaptured: (ImageBitmap?, Long) -> Unit,
    onClipResumed: () -> Unit,
    modifier: Modifier = Modifier,
    /** Halts the clip for a transition — see [CanvasArtworkPlayer]'s own. */
    pausedForTransition: Boolean = false,
    blended: Boolean = true,
    fadeShare: () -> Float = { 1f },
    sleeveShape: () -> Shape = { if (blended) RectangleShape else LandscapeArtShape },
    shadowFraction: () -> Float = { 1f },
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val casts = (artLoaded || canvasRendered) && !blended
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    shadowElevation = if (casts) 14.dp.toPx() * shadowFraction() else 0f
                    shape = sleeveShape()
                    clip = casts
                }
                .graphicsLayer {
                    shape = sleeveShape()
                    clip = true
                }
                .then(
                    if (blended) Modifier else Modifier.background(Color.Black.copy(alpha = 0.18f)),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (!artLoaded && !canvasRendered && !blended) {
                Icon(
                    imageVector = BitChordIcons.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxSize(0.36f),
                )
            }
            AutoMixPlayerCover(
                art = art,
                frames = autoMixFrames.baseUnderCanvas(canvasPair),
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (blended) {
                            Modifier.artworkRightFade(fadeShare) { LANDSCAPE_ART_FADE_FRACTION }
                        } else {
                            Modifier
                        },
                    )
                    .drawWithContent {
                        if (artLoaded || !canvasRendered) drawContent()
                        if (!hideCanvas && canvas?.source == CanvasSource.APPLE && transitionStillVisible()) {
                            transitionStill()?.let { drawCropped(it, if (artLoaded) transitionAlpha() else 1f) }
                        }
                    },
            )
            CanvasPresentationHost(canvas, canvasPair?.incomingClip) { clip, standby ->
                CanvasArtworkPlayer(
                    canvas = clip,
                    isPlaying = isPlaying,
                    contentMode = CanvasContentMode.CROP,
                    rightFade = if (blended) LANDSCAPE_ART_FADE_FRACTION else 0f,
                    pausedForTransition = pausedForTransition || (standby && canvasPair?.started != true) ||
                        (!standby && freezeCanvas),
                    presentationAlpha = {
                        if (standby) 1f
                        else if (hideCanvas) hiddenCanvasAlpha()
                        else if (clip.source != CanvasSource.APPLE) 1f
                        else if (transitionStillVisible()) 0f
                        else if (artLoaded) transitionAlpha() else 1f
                    },
                    captureStill = !standby && !hideCanvas && clip.source == CanvasSource.APPLE && captureStill,
                    onStillCaptured = { image, position ->
                        if (!standby && clip.source == CanvasSource.APPLE) onStillCaptured(image, position)
                    },
                    onResumed = { if (!standby && clip.source == CanvasSource.APPLE) onClipResumed() },
                    onRenderedChanged = {
                        if (standby) canvasPair?.reportIncoming(it) else {
                            onCanvasRenderedChange(it)
                            canvasPair?.reportOutgoing(it)
                        }
                    },
                    revealInstantly = standby,
                    nowPlaying = true,
                    organicReveal = if (standby) canvasPair?.standbyReveal(!pausedForTransition) else null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val incoming = autoMixFrames?.incoming
            if (incoming != null && canvasPair?.liveOutgoing == true && !canvasPair.liveIncoming) {
                AutoMixIncomingStill(incoming, canvasPair::reveal, canvasPair.generation)
            }
        }
        overlay()
    }
}

/**
 * The landscape player's right column in its main state: where the session
 * came from, the credits, the current line, the scrubber, the transport and
 * the volume bar — the portrait half-player, less the row the left column
 * already has.
 *
 * Centred in the column rather than pinned to its foot: there is no artwork
 * above it here to hand the spare height to.
 */
@Composable
internal fun LandscapeMainPane(
    compact: Boolean,
    credits: @Composable () -> Unit,
    inlineLyrics: @Composable () -> Unit,
    scrubber: @Composable () -> Unit,
    transport: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        credits()
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.CenterStart,
        ) {
            inlineLyrics()
        }
        Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
        scrubber()
        Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
        transport()
    }
}

/**
 * Title, artist, like and the three-dot menu, for the landscape player.
 *
 * Marquee rather than a plain ellipsis, matching the portrait player: a tablet
 * is wider, not infinitely wide, and a long title truncated on the one surface
 * with room to scroll it would be the odd one out.
 */
@Composable
internal fun LandscapeCredits(
    song: Song,
    infoTransition: SongInfoTransition,
    signedIn: Boolean,
    likeStatus: LikeStatus,
    /** The menu glyph is briefly the undo arrow after a quality upgrade. */
    showRevertCue: Boolean,
    onToggleLike: () -> Unit,
    onOpenMenu: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    /** Null browse id for anyone but the lead credit — see [NowPlayingScreen]. */
    onOpenArtist: (browseId: String?, name: String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    iconSize: androidx.compose.ui.unit.Dp = 19.dp,
    onOpenCast: (() -> Unit)? = null,
    castConnected: Boolean = false,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        SlidingSongInfo(
            song = song,
            transition = infoTransition,
            modifier = Modifier.weight(1f).additiveChrome(LocalPlayerChrome.current),
        ) { infoSong ->
            val song = infoSong
            Column {
                var titleOverflowing by remember { mutableStateOf(false) }
                val artistColor = chromeWhite(0.55f)
                MarqueeText(
                    text = song.title,
                    style = if (compact) {
                        MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    } else {
                        MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    },
                    color = Color.White,
                    onOverflowChange = { titleOverflowing = it },
                    leading = if (song.isExplicit == true) {
                        { ExplicitBadge(artistColor) }
                    } else {
                        null
                    },
                    modifier = Modifier.opensPage(song.albumId, onOpenAlbum),
                )
                Spacer(Modifier.height(2.dp))
                ArtistCreditsMarquee(
                    text = song.artist,
                    credits = remember(song.artist, song.artists, song.artistId) {
                        artistCredits(song.artist, song.artists, song.artistId)
                    },
                    style = if (compact) {
                        MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.W500)
                    } else {
                        MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.W500)
                    },
                    color = artistColor,
                    startDelayMillis = if (titleOverflowing) MARQUEE_ARTIST_STAGGER_MS else 0L,
                    onOpenArtist = onOpenArtist,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onOpenCast != null) {
                CircleGlyph(
                    icon = if (castConnected) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                    contentDescription = stringResource(Res.string.cast),
                    onClick = onOpenCast,
                    active = castConnected,
                    haptic = Haptic.Tap,
                    showDisc = false,
                    iconSize = iconSize - 2.dp,
                )
                Spacer(Modifier.width(6.dp))
            }
            if (signedIn || song.usesDeviceLikes(signedIn)) {
                val liked = likeStatus == LikeStatus.LIKE
                CircleGlyph(
                    icon = if (liked) BitChordIcons.StarFilled else BitChordIcons.Star,
                    contentDescription = stringResource(
                        if (liked) Res.string.remove_from_liked else Res.string.like,
                    ),
                    onClick = onToggleLike,
                    active = liked,
                    haptic = if (liked) Haptic.ToggleOff else Haptic.ToggleOn,
                    showDisc = false,
                    iconSize = iconSize,
                )
                Spacer(Modifier.width(6.dp))
            }
            CircleGlyph(
                icon = if (showRevertCue) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.MoreHoriz,
                contentDescription = stringResource(Res.string.more),
                onClick = onOpenMenu,
                modifier = Modifier.menuAnchor(),
                showDisc = false,
                iconSize = iconSize,
            )
        }
    }
}

/**
 * The landscape player's right column with the lyrics open: the sheet, and
 * under it the romanize / source / translate bar.
 *
 * The bar is where the portrait player's status line and its two floating
 * toggles went. There the line sits over the scrubber and the toggles float
 * over the foot of the words; here there is no scrubber beside the lyrics, and
 * the bar gives all three a place of their own that costs the sheet no lines.
 */
@Composable
internal fun LandscapeLyricsPane(
    hasLyrics: Boolean,
    /** Shown in place of the sheet while there are no lines to draw. */
    placeholder: String,
    status: String,
    onStatusClick: () -> Unit,
    /** Whether lines are being picked, which is what the bar stands in for. */
    picking: Boolean = false,
    /** The pick bar itself, drawn in place of the row below. */
    pickBar: @Composable () -> Unit = {},
    romanizationToggle: @Composable () -> Unit,
    translationToggle: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    panel: @Composable (Modifier) -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (hasLyrics) {
                panel(Modifier.fillMaxSize())
            } else {
                // Held at a fixed line rather than through
                // [LyricsUnavailableLine] or [LyricsLoadingLine]: those fade
                // out after a few seconds, which here would leave the whole
                // column blank for as long as the track keeps playing.
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.6f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        // While a pick is open the row below gives way to the bar: the two
        // toggles in it would redraw the very lines the pick is indexing, and
        // the status line is the one thing the bar's own Cancel and Share sit
        // where.
        if (picking) {
            Box(Modifier.fillMaxWidth()) { pickBar() }
        } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Slots either side, two buttons wide whether or not the toggles are
            // drawn, so the status line stays centred as lyrics arrive. Karaoke, on
            // the right, is there with lyrics or without: it splits the audio itself.
            Box(Modifier.height(34.dp).widthIn(min = LYRICS_TOGGLE_SLOT), contentAlignment = Alignment.CenterStart) {
                if (hasLyrics) romanizationToggle()
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (status.isNotBlank()) {
                    LyricsStatusWithChange(
                        status = status,
                        onStatusClick = onStatusClick,
                    )
                }
            }
            Box(Modifier.height(34.dp).widthIn(min = LYRICS_TOGGLE_SLOT), contentAlignment = Alignment.CenterEnd) {
                translationToggle()
            }
        }
        }
    }
}

/** Two 34dp lyrics toggles and the gap between them: romanization and translation on the left. */
private val LYRICS_TOGGLE_SLOT = 76.dp

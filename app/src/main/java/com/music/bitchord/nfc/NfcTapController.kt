package com.music.bitchord.nfc

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.cardemulation.CardEmulation
import android.nfc.tech.IsoDep
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.compose.ui.geometry.Rect
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.DetailPage
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UiState
import com.music.bitchord.ui.player.NfcPlayerRevealBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

enum class NfcWarpPhase { IDLE, CONTACT, BURST }

enum class NfcRoleOverride { AUTO, SEND, RECEIVE }

data class IncomingTapEvent(
    val payload: TapSharePayload,
    val isExchange: Boolean = false,
)

data class NfcWarpState(
    val phase: NfcWarpPhase = NfcWarpPhase.IDLE,
    val burstId: Long = 0L,
    val startedAtMs: Long = 0L,
    val isSender: Boolean = false,
    val isExchange: Boolean = false,
    val outgoingIsDetailShare: Boolean = false,
    val isDetailShare: Boolean = false,
    val artworkUrl: String = "",
    val peerArtworkUrl: String = "",
    val trackTitle: String = "",
    val accentColor: Int = 0xFFA855F7.toInt(),
    val secondaryColor: Int = 0xFF38BDF8.toInt(),
    val peerAccentColor: Int = 0xFFFFFFFF.toInt(),
    val peerSecondaryColor: Int = 0xFFA855F7.toInt(),
    val bannerTitle: String? = null,
    val bannerSubtitle: String? = null,
    val showLeaveSync: Boolean = false,
)

data class NfcUiState(
    val supported: Boolean = false,
    val enabled: Boolean = false,
    val effectiveSending: Boolean = false,
    val roleOverride: NfcRoleOverride = NfcRoleOverride.AUTO,
    val statusDetail: String = "",
)

object NfcTapController {
    private const val TAG = "SentinelNfcTap"
    private const val DEFAULT_ACCENT = 0xFFA855F7.toInt()
    private const val DEFAULT_SECONDARY = 0xFF38BDF8.toInt()
    const val RECEIVER_IMPACT_MS = 2_120L
    const val RECEIVER_MEET_REQUEST_MS = 1_660L
    const val EXCHANGE_IMPACT_MS = 2_850L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val burstCounter = AtomicLong(0L)
    private val isoExchangeInFlight = AtomicBoolean(false)

    private val _warp = MutableStateFlow(NfcWarpState())
    val warp: StateFlow<NfcWarpState> = _warp.asStateFlow()

    private val _playerSheetActive = MutableStateFlow(false)
    val playerSheetActive: StateFlow<Boolean> = _playerSheetActive.asStateFlow()

    private val _miniPlayerImpact = MutableStateFlow(0L)
    val miniPlayerImpact: StateFlow<Long> = _miniPlayerImpact.asStateFlow()

    private val _miniPlayerApproachGlow = MutableStateFlow(0f)
    val miniPlayerApproachGlow: StateFlow<Float> = _miniPlayerApproachGlow.asStateFlow()

    private val _miniPlayerBounds = MutableStateFlow<Rect?>(null)
    val miniPlayerBounds: StateFlow<Rect?> = _miniPlayerBounds.asStateFlow()

    private val _outgoingMiniArtUrl = MutableStateFlow<String?>(null)
    val outgoingMiniArtUrl: StateFlow<String?> = _outgoingMiniArtUrl.asStateFlow()

    private val _pendingMiniRevealVideoId = MutableStateFlow<String?>(null)
    val pendingMiniRevealVideoId: StateFlow<String?> = _pendingMiniRevealVideoId.asStateFlow()

    private val _holdMiniPlayerSpawn = MutableStateFlow(false)
    val holdMiniPlayerSpawn: StateFlow<Boolean> = _holdMiniPlayerSpawn.asStateFlow()

    private val _heldPreviousSong = MutableStateFlow<Song?>(null)
    val heldPreviousSong: StateFlow<Song?> = _heldPreviousSong.asStateFlow()

    @Volatile
    var lastImpactAtMs: Long = 0L
        private set

    @Volatile
    var lastTapReceivedElapsedMs: Long = 0L
        private set

    @Volatile
    private var dualRolePausedUntilMs: Long = 0L

    @Volatile
    private var activityActive: Boolean = false

    private var activityRef: WeakReference<Activity>? = null
    private var dualRoleJob: Job? = null

    fun pauseDualRoleBriefly(durationMs: Long = 3_800L) {
        dualRolePausedUntilMs = SystemClock.elapsedRealtime() + durationMs
    }

    fun setPlayerSheetActive(active: Boolean) {
        _playerSheetActive.value = active
    }

    fun updateMiniPlayerBounds(bounds: Rect?) {
        _miniPlayerBounds.value = bounds
    }

    fun setMiniPlayerApproachGlow(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        if (_miniPlayerApproachGlow.value != clamped) {
            _miniPlayerApproachGlow.value = clamped
        }
    }

    fun notifyMiniPlayerImpact(context: Context? = null) {
        lastImpactAtMs = System.currentTimeMillis()
        val oldArt = _outgoingMiniArtUrl.value
        _holdMiniPlayerSpawn.value = false
        _heldPreviousSong.value = null
        _miniPlayerApproachGlow.value = 0f
        if (context != null) playImpactHaptic(context)
        if (_playerSheetActive.value && !oldArt.isNullOrBlank()) {
            NfcPlayerRevealBridge.trigger(oldArt)
        }
        _miniPlayerImpact.value = System.nanoTime()
        revealClearJob?.cancel()
        revealClearJob = scope.launch {
            delay(1_450L)
            _outgoingMiniArtUrl.value = null
            _pendingMiniRevealVideoId.value = null
        }
    }

    fun clearMiniRevealHold() {
        _holdMiniPlayerSpawn.value = false
        _heldPreviousSong.value = null
        _miniPlayerApproachGlow.value = 0f
        _outgoingMiniArtUrl.value = null
        _pendingMiniRevealVideoId.value = null
    }

    private val _ui = MutableStateFlow(NfcUiState())
    val ui: StateFlow<NfcUiState> = _ui.asStateFlow()

    private val _incoming = MutableStateFlow<IncomingTapEvent?>(null)
    val incoming: StateFlow<IncomingTapEvent?> = _incoming.asStateFlow()

    @Volatile
    private var currentSong: Song? = null

    @Volatile
    private var currentPositionMs: () -> Long = { 0L }

    @Volatile
    private var lastKnownPositionMs: Long = 0L

    @Volatile
    private var lastKnownPositionAtMs: Long = 0L

    @Volatile
    private var currentPlaying: Boolean = false

    @Volatile
    private var currentDetail: DetailPage? = null

    @Volatile
    private var accentColor: Int = DEFAULT_ACCENT

    @Volatile
    private var secondaryColor: Int = DEFAULT_SECONDARY

    @Volatile
    private var lastArtForPalette: String = ""

    @Volatile
    private var lastBurstAtMs: Long = 0L

    private var clearJob: Job? = null
    private var revealClearJob: Job? = null
    private var paletteJob: Job? = null
    private var readerEnabled: Boolean = false
    private var preferredServiceSet: Boolean = false

    fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? Activity
    }

    fun updateContext(
        context: Context,
        song: Song?,
        isPlaying: Boolean,
        positionProvider: () -> Long,
        detail: DetailPage?,
        playerOpen: Boolean = _playerSheetActive.value,
    ) {
        currentSong = song
        currentPlaying = isPlaying
        currentPositionMs = positionProvider
        if (Looper.myLooper() == Looper.getMainLooper()) {
            lastKnownPositionMs = runCatching { positionProvider() }.getOrDefault(lastKnownPositionMs)
            lastKnownPositionAtMs = SystemClock.elapsedRealtime()
        }
        currentDetail = detail
        _playerSheetActive.value = playerOpen
        val activeArt = if (!playerOpen && detail != null) {
            detail.thumbnailUrl ?: (detail.songs as? UiState.Success)?.data?.firstOrNull()?.thumbnailUrl
                ?: song?.thumbnailUrl.orEmpty()
        } else {
            song?.thumbnailUrl ?: detail?.thumbnailUrl.orEmpty()
        }
        if (activeArt.isNotBlank() && activeArt != lastArtForPalette) {
            lastArtForPalette = activeArt
            extractAccent(context.applicationContext, activeArt)
        }
        refreshUiStatus(context)
    }

    fun setRoleOverride(context: Context, override: NfcRoleOverride) {
        _ui.update { it.copy(roleOverride = override) }
        refreshUiStatus(context)
    }

    private fun isSharingDetailNow(): Boolean {
        if (_playerSheetActive.value) return false
        val detail = currentDetail ?: return false
        val id = detail.browseId
        if (id == "local:all" || id == "local:downloads" || id == "local:smb" || id == "local:webdav") {
            return false
        }
        return true
    }

    fun isSendingMode(): Boolean = when (_ui.value.roleOverride) {
        NfcRoleOverride.SEND -> true
        NfcRoleOverride.RECEIVE -> false
        NfcRoleOverride.AUTO -> when {
            ListenTogether.state.value.inParty -> true
            isSharingDetailNow() -> true
            else -> currentPlaying
        }
    }

    fun syncReaderMode(activity: Activity, active: Boolean, force: Boolean = false) {
        activityActive = active
        if (active) {
            activityRef = WeakReference(activity)
        } else {
            dualRoleJob?.cancel()
            dualRoleJob = null
            activityRef = null
        }
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull()
        refreshUiStatus(activity)
        if (adapter == null) return
        val cardEmulation = runCatching { CardEmulation.getInstance(adapter) }.getOrNull()
        val hceComponent = ComponentName(activity, SentinelNfcHceService::class.java)
        if (!active || !adapter.isEnabled) {
            dualRoleJob?.cancel()
            dualRoleJob = null
            if (readerEnabled || force) {
                runCatching { adapter.disableReaderMode(activity) }
                readerEnabled = false
            }
            if (preferredServiceSet || force) {
                runCatching { cardEmulation?.unsetPreferredService(activity) }
                preferredServiceSet = false
            }
            return
        }
        if (isoExchangeInFlight.get()) return
        val sending = isSendingMode()
        val override = _ui.value.roleOverride
        if (sending && override == NfcRoleOverride.AUTO) {
            if (!isoExchangeInFlight.get() && SystemClock.elapsedRealtime() >= dualRolePausedUntilMs) {
                applyHceMode(activity, adapter, cardEmulation, hceComponent, force)
            }
            ensureDualRoleLoop()
            val label = when {
                ListenTogether.state.value.inParty -> "NFC Ready • Sharing Party (or Exchange)"
                isSharingDetailNow() -> "NFC Ready • Sharing ${currentDetail?.title?.take(20).orEmpty()} (or Exchange)"
                else -> "NFC Ready • Share or Two-Way Exchange"
            }
            _ui.update { it.copy(statusDetail = label) }
        } else if (sending) {
            dualRoleJob?.cancel()
            dualRoleJob = null
            applyHceMode(activity, adapter, cardEmulation, hceComponent, force)
            _ui.update { it.copy(statusDetail = "HCE Sender locked • Touch receiving phone") }
        } else {
            dualRoleJob?.cancel()
            dualRoleJob = null
            applyReaderMode(activity, adapter, cardEmulation, force)
            _ui.update { it.copy(statusDetail = "Reader active • Touch sharing phone") }
        }
    }

    private fun applyHceMode(
        activity: Activity,
        adapter: NfcAdapter,
        cardEmulation: CardEmulation?,
        hceComponent: ComponentName,
        force: Boolean,
    ) {
        if (readerEnabled || force) {
            runCatching { adapter.disableReaderMode(activity) }
            readerEnabled = false
        }
        if (!preferredServiceSet || force) {
            val ok = runCatching { cardEmulation?.setPreferredService(activity, hceComponent) == true }
                .getOrDefault(false)
            preferredServiceSet = ok
        }
    }

    private fun applyReaderMode(
        activity: Activity,
        adapter: NfcAdapter,
        cardEmulation: CardEmulation?,
        force: Boolean,
    ) {
        if (preferredServiceSet || force) {
            runCatching { cardEmulation?.unsetPreferredService(activity) }
            preferredServiceSet = false
        }
        if (!readerEnabled || force) {
            val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
                NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
            val extras = Bundle().apply {
                putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250)
            }
            val result = runCatching {
                adapter.enableReaderMode(
                    activity,
                    { tag -> handleDiscoveredTag(activity.applicationContext, tag) },
                    flags,
                    extras,
                )
            }
            readerEnabled = result.isSuccess
            if (result.isFailure) {
                Log.w(TAG, "enableReaderMode failed: ${result.exceptionOrNull()?.message}")
            }
        }
    }

    private fun ensureDualRoleLoop() {
        if (dualRoleJob?.isActive == true) return
        dualRoleJob = scope.launch(Dispatchers.Main) {
            while (isActive && activityActive && _ui.value.roleOverride == NfcRoleOverride.AUTO && isSendingMode()) {
                val hceHoldMs = Random.nextLong(520L, 860L)
                delay(hceHoldMs)
                if (!isActive || !activityActive || _ui.value.roleOverride != NfcRoleOverride.AUTO || !isSendingMode()) break
                if (isoExchangeInFlight.get() || SystemClock.elapsedRealtime() < dualRolePausedUntilMs) {
                    delay(180L)
                    continue
                }
                val act = activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed } ?: break
                val adapter = runCatching { NfcAdapter.getDefaultAdapter(act) }.getOrNull() ?: break
                if (!adapter.isEnabled) break
                val ce = runCatching { CardEmulation.getInstance(adapter) }.getOrNull()
                val hceComp = ComponentName(act, SentinelNfcHceService::class.java)

                applyReaderMode(act, adapter, ce, force = true)
                val pollMs = Random.nextLong(260L, 380L)
                delay(pollMs)

                while (isActive && (isoExchangeInFlight.get() || SystemClock.elapsedRealtime() < dualRolePausedUntilMs)) {
                    delay(120L)
                }
                if (!isActive || !activityActive || _ui.value.roleOverride != NfcRoleOverride.AUTO || !isSendingMode()) break
                val actAfter = activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed } ?: break
                applyHceMode(actAfter, adapter, ce, hceComp, force = true)
            }
        }
    }

    private fun readCurrentPositionSync(): Long {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            val pos = runCatching { currentPositionMs() }.getOrDefault(lastKnownPositionMs)
            lastKnownPositionMs = pos
            lastKnownPositionAtMs = SystemClock.elapsedRealtime()
            return pos
        }
        val elapsed = if (currentPlaying && lastKnownPositionAtMs > 0L) {
            (SystemClock.elapsedRealtime() - lastKnownPositionAtMs).coerceIn(0L, 60_000L)
        } else 0L
        return (lastKnownPositionMs + elapsed).coerceAtLeast(0L)
    }

    private suspend fun readCurrentPositionSuspend(): Long {
        val pos = withTimeoutOrNull(350L) {
            withContext(Dispatchers.Main.immediate) {
                runCatching { currentPositionMs() }.getOrNull()
            }
        }
        if (pos != null) {
            lastKnownPositionMs = pos
            lastKnownPositionAtMs = SystemClock.elapsedRealtime()
            return pos
        }
        return readCurrentPositionSync()
    }

    fun prepareOutgoingPayload(
        context: Context,
        resolvedPosMs: Long? = null,
        includeTrackLanHost: Boolean = true,
    ): TapSharePayload {
        val song = currentSong
        val detail = currentDetail
        val party = ListenTogether.state.value
        val sender = deviceDisplayName(context)
        val accentHex = toHex(accentColor)
        val secondaryHex = toHex(secondaryColor)
        val safePosMs = (resolvedPosMs ?: readCurrentPositionSync()).coerceAtLeast(0L)
        if (party.inParty && !party.code.isNullOrBlank()) {
            return TapSharePayload(
                mode = TapSharePayload.MODE_PARTY,
                videoId = song?.videoId.orEmpty(),
                title = song?.title.orEmpty(),
                artist = song?.artist.orEmpty(),
                artworkUrl = song?.thumbnailUrl.orEmpty(),
                posMs = safePosMs,
                playing = currentPlaying,
                sentAtMs = System.currentTimeMillis(),
                partyCode = party.code.orEmpty(),
                partyServer = ListenTogether.activePartyServerBase().orEmpty(),
                senderName = sender,
                accentHex = accentHex,
                secondaryHex = secondaryHex,
            )
        }
        if (isSharingDetailNow() && detail != null) {
            val id = detail.browseId
            val songs = (detail.songs as? UiState.Success)?.data.orEmpty()
            val art = detail.thumbnailUrl ?: songs.firstOrNull()?.thumbnailUrl.orEmpty()
            val isPersonalOrPrivateOnly = id.startsWith("local:playlist:") ||
                id.startsWith("local:offline:") ||
                id.startsWith("local:group:") ||
                id == "VLLM" ||
                id == "LM"
            val canAttachLanSongs = songs.isNotEmpty() &&
                (isPersonalOrPrivateOnly || detail.type == BrowseType.PLAYLIST || detail.type == BrowseType.ALBUM || id.startsWith("VL"))
            val playlistUrl = if (canAttachLanSongs) {
                NfcTapSync.publishSharedPlaylist(
                    title = detail.title,
                    subtitle = detail.subtitle,
                    artworkUrl = art.ifBlank { null },
                    songs = songs,
                ).orEmpty()
            } else {
                ""
            }
            return TapSharePayload(
                mode = TapSharePayload.MODE_DETAIL,
                browseId = id,
                browseTitle = detail.title,
                browseSubtitle = detail.subtitle,
                browseType = if (isPersonalOrPrivateOnly) "SHARED_PLAYLIST" else detail.type.name,
                artworkUrl = art,
                lanSyncUrl = playlistUrl,
                sentAtMs = System.currentTimeMillis(),
                senderName = sender,
                accentHex = accentHex,
                secondaryHex = secondaryHex,
            )
        }
        if (song != null) {
            val syncUrl = if (includeTrackLanHost) NfcTapSync.ensureHostSyncUrl().orEmpty() else ""
            return TapSharePayload(
                mode = TapSharePayload.MODE_TRACK,
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                artworkUrl = song.thumbnailUrl.orEmpty(),
                posMs = safePosMs,
                playing = currentPlaying,
                sentAtMs = System.currentTimeMillis(),
                lanSyncUrl = syncUrl,
                senderName = sender,
                accentHex = accentHex,
                secondaryHex = secondaryHex,
            )
        }
        return TapSharePayload(
            mode = TapSharePayload.MODE_TRACK,
            senderName = sender,
            accentHex = accentHex,
            secondaryHex = secondaryHex,
        )
    }

    fun onSenderContact(context: Context) {
        pauseDualRoleBriefly()
        playContactHaptic(context)
        _warp.update {
            it.copy(
                phase = NfcWarpPhase.CONTACT,
                accentColor = accentColor,
                secondaryColor = secondaryColor,
            )
        }
    }

    fun onSenderBurst(context: Context, receiverName: String) {
        val now = System.currentTimeMillis()
        if (now - lastBurstAtMs < 600L) return
        lastBurstAtMs = now
        pauseDualRoleBriefly(3_500L)
        val sharingDetail = isSharingDetailNow()
        val detail = currentDetail
        val detailSongs = (detail?.songs as? UiState.Success)?.data.orEmpty()
        val songTitle = if (sharingDetail) {
            detail?.title?.takeIf { it.isNotBlank() } ?: "Shared Page"
        } else {
            currentSong?.title?.takeIf { it.isNotBlank() }
                ?: detail?.title?.takeIf { it.isNotBlank() }
                ?: "Now Playing"
        }
        val art = if (sharingDetail) {
            detail?.thumbnailUrl ?: detailSongs.firstOrNull()?.thumbnailUrl.orEmpty()
        } else {
            currentSong?.thumbnailUrl ?: detail?.thumbnailUrl.orEmpty()
        }
        if (!sharingDetail && NfcTapSync.session.value.active && NfcTapSync.session.value.isHost) {
            NfcTapSync.ensureHostSyncUrl(receiverName)
        }
        triggerBurst(
            context = context,
            isSender = true,
            isExchange = false,
            outgoingIsDetailShare = sharingDetail,
            isDetailShare = sharingDetail,
            artworkUrl = art,
            peerArtworkUrl = "",
            trackTitle = songTitle,
            accent = accentColor,
            secondary = secondaryColor,
            peerAccent = accentColor,
            peerSecondary = secondaryColor,
            title = "Shared with $receiverName",
            subtitle = songTitle,
            showLeave = !sharingDetail && NfcTapSync.session.value.active,
        )
    }

    fun onExchangeBurst(
        context: Context,
        myOutgoing: TapSharePayload,
        peerIncoming: TapSharePayload,
    ) {
        val now = System.currentTimeMillis()
        if (now - lastBurstAtMs < 900L) return
        lastBurstAtMs = now
        lastTapReceivedElapsedMs = SystemClock.elapsedRealtime()
        pauseDualRoleBriefly(4_500L)
        val outgoingIsDetail = myOutgoing.mode == TapSharePayload.MODE_DETAIL
        val incomingIsDetail = peerIncoming.mode == TapSharePayload.MODE_DETAIL
        val peer = peerIncoming.senderName.ifBlank { "Nearby phone" }
        val peerSub = peerIncoming.title.ifBlank { peerIncoming.browseTitle.ifBlank { "Exchanged" } }
        val peerAcc = parseHexColor(peerIncoming.accentHex, DEFAULT_ACCENT)
        val peerSec = parseHexColor(peerIncoming.secondaryHex, DEFAULT_SECONDARY)
        val myArt = myOutgoing.artworkUrl.ifBlank {
            currentSong?.thumbnailUrl ?: currentDetail?.thumbnailUrl.orEmpty()
        }
        if (peerIncoming.artworkUrl.isNotBlank()) {
            runCatching {
                val prewarm = ImageRequest.Builder(context.applicationContext)
                    .data(peerIncoming.artworkUrl)
                    .build()
                SingletonImageLoader.get(context.applicationContext).enqueue(prewarm)
            }
        }
        if (!incomingIsDetail && peerIncoming.videoId.isNotBlank()) {
            val prev = currentSong
            _heldPreviousSong.value = prev
            _outgoingMiniArtUrl.value = prev?.thumbnailUrl
            _pendingMiniRevealVideoId.value = peerIncoming.videoId
            _holdMiniPlayerSpawn.value = (prev == null)
        } else {
            clearMiniRevealHold()
        }
        triggerBurst(
            context = context,
            isSender = false,
            isExchange = true,
            outgoingIsDetailShare = outgoingIsDetail,
            isDetailShare = incomingIsDetail,
            artworkUrl = myArt,
            peerArtworkUrl = peerIncoming.artworkUrl,
            trackTitle = peerSub,
            accent = accentColor,
            secondary = secondaryColor,
            peerAccent = peerAcc,
            peerSecondary = peerSec,
            title = "Exchanged with $peer",
            subtitle = peerSub,
            showLeave = false,
        )
        _incoming.value = IncomingTapEvent(payload = peerIncoming, isExchange = true)
    }

    private fun activeSharePriority(): Int = when (_ui.value.roleOverride) {
        NfcRoleOverride.RECEIVE -> 0
        NfcRoleOverride.SEND -> when {
            ListenTogether.state.value.inParty -> 3
            isSharingDetailNow() -> 2
            else -> 1
        }
        NfcRoleOverride.AUTO -> when {
            ListenTogether.state.value.inParty -> 3
            isSharingDetailNow() -> 2
            currentPlaying -> 1
            else -> 0
        }
    }

    private fun payloadPriority(payload: TapSharePayload): Int = when (payload.mode) {
        TapSharePayload.MODE_PARTY -> if (payload.partyCode.isNotBlank()) 3 else 0
        TapSharePayload.MODE_DETAIL -> if (payload.browseId.isNotBlank() || payload.lanSyncUrl.isNotBlank()) 2 else 0
        TapSharePayload.MODE_TRACK -> if (payload.videoId.isNotBlank()) 1 else 0
        else -> 0
    }

    fun onOneWayReceived(context: Context, peerPayload: TapSharePayload) {
        val now = System.currentTimeMillis()
        if (now - lastBurstAtMs < 600L) return
        lastBurstAtMs = now
        lastTapReceivedElapsedMs = SystemClock.elapsedRealtime()
        pauseDualRoleBriefly(3_800L)
        val isDetail = peerPayload.mode == TapSharePayload.MODE_DETAIL
        val peer = peerPayload.senderName.ifBlank { "Nearby phone" }
        val sub = peerPayload.title.ifBlank { peerPayload.browseTitle.ifBlank { "Synced playback" } }
        val incomingAccent = parseHexColor(peerPayload.accentHex, DEFAULT_ACCENT)
        val incomingSecondary = parseHexColor(peerPayload.secondaryHex, DEFAULT_SECONDARY)
        if (!isDetail && peerPayload.videoId.isNotBlank()) {
            val prev = currentSong
            _heldPreviousSong.value = prev
            _outgoingMiniArtUrl.value = prev?.thumbnailUrl
            _pendingMiniRevealVideoId.value = peerPayload.videoId
            _holdMiniPlayerSpawn.value = (prev == null)
        } else {
            clearMiniRevealHold()
        }
        triggerBurst(
            context = context,
            isSender = false,
            isExchange = false,
            outgoingIsDetailShare = false,
            isDetailShare = isDetail,
            artworkUrl = peerPayload.artworkUrl,
            peerArtworkUrl = peerPayload.artworkUrl,
            trackTitle = sub,
            accent = incomingAccent,
            secondary = incomingSecondary,
            peerAccent = incomingAccent,
            peerSecondary = incomingSecondary,
            title = "Synced with $peer",
            subtitle = sub,
            showLeave = !isDetail && peerPayload.lanSyncUrl.isNotBlank(),
        )
        _incoming.value = IncomingTapEvent(payload = peerPayload, isExchange = false)
    }

    fun onSenderDeactivated() {
        if (_warp.value.phase == NfcWarpPhase.CONTACT) {
            _warp.update { it.copy(phase = NfcWarpPhase.IDLE) }
        }
    }

    fun triggerPreviewWarp(context: Context, asSender: Boolean = isSendingMode()) {
        val sharingDetail = isSharingDetailNow()
        val art = if (sharingDetail) {
            currentDetail?.thumbnailUrl ?: currentSong?.thumbnailUrl.orEmpty()
        } else {
            currentSong?.thumbnailUrl ?: currentDetail?.thumbnailUrl.orEmpty()
        }
        val title = if (sharingDetail) {
            currentDetail?.title?.takeIf { it.isNotBlank() } ?: "Shared Page"
        } else {
            currentSong?.title?.takeIf { it.isNotBlank() } ?: "Now Playing"
        }
        triggerBurst(
            context = context,
            isSender = asSender,
            isExchange = false,
            outgoingIsDetailShare = sharingDetail,
            isDetailShare = sharingDetail,
            artworkUrl = art,
            peerArtworkUrl = art,
            trackTitle = title,
            accent = accentColor,
            secondary = secondaryColor,
            peerAccent = secondaryColor,
            peerSecondary = accentColor,
            title = if (asSender) "Sending to Nearby Phone" else "Synced with Nearby Phone",
            subtitle = title,
            showLeave = NfcTapSync.session.value.active,
        )
    }

    fun consumeIncoming() {
        _incoming.value = null
    }

    fun dismissBanner() {
        _warp.update { it.copy(bannerTitle = null, bannerSubtitle = null, showLeaveSync = false) }
    }

    private fun handleDiscoveredTag(context: Context, tag: Tag) {
        val now = System.currentTimeMillis()
        if (now - lastBurstAtMs < 3_400L || SystemClock.elapsedRealtime() < dualRolePausedUntilMs) return
        val iso = IsoDep.get(tag)
        if (iso == null) {
            Log.i(TAG, "NFC tag has no IsoDep: ${tag.techList.joinToString()}")
            _ui.update { it.copy(statusDetail = "Non-Sentinel tag (${tag.techList.firstOrNull()?.substringAfterLast('.') ?: "unknown"})") }
            return
        }
        if (!isoExchangeInFlight.compareAndSet(false, true)) return
        pauseDualRoleBriefly(4_200L)
        scope.launch {
            try {
                iso.connect()
                iso.timeout = 3_000
                val selectResp = iso.transceive(NfcTapProtocol.SELECT_APDU)
                if (!NfcTapProtocol.statusOk(selectResp)) {
                    val sw = selectResp.takeLast(2).joinToString("") { "%02X".format(it) }
                    Log.i(TAG, "SELECT AID rejected: SW=$sw")
                    _ui.update { it.copy(statusDetail = "Other phone not sharing yet (SW $sw)") }
                    return@launch
                }
                playContactHaptic(context)
                _warp.update {
                    it.copy(
                        phase = NfcWarpPhase.CONTACT,
                        accentColor = accentColor,
                        secondaryColor = secondaryColor,
                    )
                }
                val out = ByteArrayOutputStream()
                for (chunk in 0 until 20) {
                    val resp = iso.transceive(NfcTapProtocol.getPayloadApdu(chunk))
                    if (NfcTapProtocol.statusOk(resp)) {
                        out.write(NfcTapProtocol.stripSw(resp))
                        break
                    } else if (NfcTapProtocol.statusMore(resp)) {
                        out.write(NfcTapProtocol.stripSw(resp))
                    } else {
                        return@launch
                    }
                }
                val peerPayload = TapSharePayload.fromJsonBytes(out.toByteArray()) ?: return@launch

                val myPriority = if (_ui.value.roleOverride == NfcRoleOverride.AUTO) activeSharePriority() else 0
                val peerPriority = payloadPriority(peerPayload)
                val pushOneWayToPeer = myPriority > peerPriority && myPriority > 0
                val shouldExchange = myPriority == peerPriority && (myPriority == 1 || myPriority == 2)
                if (pushOneWayToPeer || shouldExchange) {
                    val myPosMs = readCurrentPositionSuspend()
                    val myPayload = prepareOutgoingPayload(
                        context = context,
                        resolvedPosMs = myPosMs,
                        includeTrackLanHost = pushOneWayToPeer,
                    )
                    val myBytes = myPayload.toJsonBytes()
                    val maxChunk = runCatching { (iso.maxTransceiveLength - 8).coerceIn(64, NfcTapProtocol.CHUNK_SIZE) }
                        .getOrDefault(NfcTapProtocol.CHUNK_SIZE)
                    var pushedOk = true
                    var offset = 0
                    var idx = 0
                    while (offset < myBytes.size || idx == 0) {
                        val end = minOf(offset + maxChunk, myBytes.size)
                        val slice = if (offset < end) myBytes.copyOfRange(offset, end) else ByteArray(0)
                        val hasMore = end < myBytes.size
                        val apdu = if (pushOneWayToPeer) {
                            NfcTapProtocol.pushOneWayApdu(idx, hasMore, slice)
                        } else {
                            NfcTapProtocol.putPeerPayloadApdu(idx, hasMore, slice)
                        }
                        val resp = iso.transceive(apdu)
                        if (!NfcTapProtocol.statusOk(resp)) {
                            pushedOk = false
                            break
                        }
                        offset = end
                        idx++
                        if (!hasMore) break
                    }
                    if (pushedOk) {
                        if (pushOneWayToPeer) {
                            onSenderBurst(context, peerPayload.senderName.ifBlank { "Nearby phone" })
                        } else {
                            onExchangeBurst(
                                context = context,
                                myOutgoing = myPayload,
                                peerIncoming = peerPayload,
                            )
                        }
                        return@launch
                    }
                }

                val ackResp = iso.transceive(NfcTapProtocol.ackBurstApdu(deviceDisplayName(context)))
                if (!NfcTapProtocol.statusOk(ackResp)) {
                    Log.w(TAG, "ACK_BURST non-OK")
                }
                onOneWayReceived(context, peerPayload)
            } catch (e: Throwable) {
                Log.w(TAG, "NFC tag exchange ended: ${e.javaClass.simpleName}: ${e.message}")
                if (_warp.value.phase == NfcWarpPhase.CONTACT) {
                    _warp.update { it.copy(phase = NfcWarpPhase.IDLE) }
                }
            } finally {
                runCatching { iso.close() }
                isoExchangeInFlight.set(false)
            }
        }
    }

    private fun triggerBurst(
        context: Context,
        isSender: Boolean,
        isExchange: Boolean,
        outgoingIsDetailShare: Boolean,
        isDetailShare: Boolean,
        artworkUrl: String,
        peerArtworkUrl: String,
        trackTitle: String,
        accent: Int,
        secondary: Int,
        peerAccent: Int,
        peerSecondary: Int,
        title: String,
        subtitle: String,
        showLeave: Boolean,
    ) {
        playThreeStageHaptic(context, isSender, isExchange)
        val id = burstCounter.incrementAndGet()
        _warp.value = NfcWarpState(
            phase = NfcWarpPhase.BURST,
            burstId = id,
            startedAtMs = System.currentTimeMillis(),
            isSender = isSender,
            isExchange = isExchange,
            outgoingIsDetailShare = outgoingIsDetailShare,
            isDetailShare = isDetailShare,
            artworkUrl = artworkUrl,
            peerArtworkUrl = peerArtworkUrl,
            trackTitle = trackTitle,
            accentColor = accent,
            secondaryColor = secondary,
            peerAccentColor = peerAccent,
            peerSecondaryColor = peerSecondary,
            bannerTitle = title,
            bannerSubtitle = subtitle,
            showLeaveSync = showLeave,
        )
        clearJob?.cancel()
        clearJob = scope.launch {
            val clearDelay = when {
                isExchange -> 3_550L
                isSender -> 2_350L
                else -> 2_900L
            }
            delay(clearDelay)
            _holdMiniPlayerSpawn.value = false
            _heldPreviousSong.value = null
            _miniPlayerApproachGlow.value = 0f
            _warp.update { state ->
                if (state.burstId == id) NfcWarpState() else state
            }
        }
    }

    private fun refreshUiStatus(context: Context) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull()
        _ui.update {
            it.copy(
                supported = adapter != null,
                enabled = adapter?.isEnabled == true,
                effectiveSending = isSendingMode(),
            )
        }
    }

    private fun extractAccent(context: Context, url: String) {
        paletteJob?.cancel()
        paletteJob = scope.launch {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(url)
                    .size(96, 96)
                    .allowHardware(false)
                    .build()
                val bmp = (SingletonImageLoader.get(context).execute(req) as? SuccessResult)
                    ?.image?.toBitmap() ?: return@runCatching
                val palette = Palette.from(bmp).maximumColorCount(16).generate()
                accentColor = palette.vibrantSwatch?.rgb
                    ?: palette.lightVibrantSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
                    ?: DEFAULT_ACCENT
                secondaryColor = palette.lightVibrantSwatch?.rgb
                    ?: palette.mutedSwatch?.rgb
                    ?: palette.darkVibrantSwatch?.rgb
                    ?: DEFAULT_SECONDARY
            }
        }
    }

    private fun playContactHaptic(context: Context) {
        val vib = vibratorOf(context) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f, 0)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.7f, 45)
                    .compose()
                vib.vibrate(effect)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(24L, 110))
            }
        }
    }

    private fun playImpactHaptic(context: Context) {
        val vib = vibratorOf(context) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.95f, 0)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.55f, 65)
                    .compose()
                vib.vibrate(effect)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(40L, 210))
            }
        }
    }

    private fun playThreeStageHaptic(context: Context, isSender: Boolean, isExchange: Boolean) {
        val vib = vibratorOf(context) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val builder = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f, 0)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.72f, 120)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.85f, 220)
                when {
                    isExchange -> {
                        builder
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.88f, 520)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.50f, 190)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.65f, 170)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.80f, 160)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.92f, 220)
                    }
                    isSender -> {
                        builder.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.95f, 520)
                    }
                    else -> {
                        builder.addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.90f, 1_050)
                    }
                }
                vib.vibrate(builder.compose())
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.85f, 0)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 140)
                    .compose()
                vib.vibrate(effect)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(55L, 220))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibratorOf(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun deviceDisplayName(context: Context): String {
        val custom = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.trim()
        return custom?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty().ifBlank { "Android" }
    }

    fun parseBrowseType(raw: String): BrowseType =
        runCatching { BrowseType.valueOf(raw) }.getOrDefault(BrowseType.OTHER)

    private fun toHex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    private fun parseHexColor(hex: String, fallback: Int): Int =
        runCatching { AndroidColor.parseColor(hex) }.getOrDefault(fallback)
}

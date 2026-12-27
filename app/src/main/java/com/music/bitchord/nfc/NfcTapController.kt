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
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong

enum class NfcWarpPhase { IDLE, CONTACT, BURST }

enum class NfcRoleOverride { AUTO, SEND, RECEIVE }

data class NfcWarpState(
    val phase: NfcWarpPhase = NfcWarpPhase.IDLE,
    val burstId: Long = 0L,
    val isSender: Boolean = false,
    val artworkUrl: String = "",
    val trackTitle: String = "",
    val accentColor: Int = 0xFFFFFFFF.toInt(),
    val secondaryColor: Int = 0xFFFFFFFF.toInt(),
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val burstCounter = AtomicLong(0L)

    private val _warp = MutableStateFlow(NfcWarpState())
    val warp: StateFlow<NfcWarpState> = _warp.asStateFlow()

    private val _playerSheetActive = MutableStateFlow(false)
    val playerSheetActive: StateFlow<Boolean> = _playerSheetActive.asStateFlow()

    private val _miniPlayerImpact = MutableStateFlow(0L)
    val miniPlayerImpact: StateFlow<Long> = _miniPlayerImpact.asStateFlow()

    fun setPlayerSheetActive(active: Boolean) {
        _playerSheetActive.value = active
    }

    fun notifyMiniPlayerImpact() {
        _miniPlayerImpact.value = System.nanoTime()
    }

    private val _ui = MutableStateFlow(NfcUiState())
    val ui: StateFlow<NfcUiState> = _ui.asStateFlow()

    private val _incoming = MutableStateFlow<TapSharePayload?>(null)
    val incoming: StateFlow<TapSharePayload?> = _incoming.asStateFlow()

    @Volatile
    private var currentSong: Song? = null

    @Volatile
    private var currentPositionMs: () -> Long = { 0L }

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
    ) {
        currentSong = song
        currentPlaying = isPlaying
        currentPositionMs = positionProvider
        currentDetail = detail
        val art = song?.thumbnailUrl ?: detail?.thumbnailUrl.orEmpty()
        if (art.isNotBlank() && art != lastArtForPalette) {
            lastArtForPalette = art
            extractAccent(context.applicationContext, art)
        }
        refreshUiStatus(context)
    }

    fun setRoleOverride(context: Context, override: NfcRoleOverride) {
        _ui.update { it.copy(roleOverride = override) }
        refreshUiStatus(context)
    }

    fun isSendingMode(): Boolean = when (_ui.value.roleOverride) {
        NfcRoleOverride.SEND -> true
        NfcRoleOverride.RECEIVE -> false
        NfcRoleOverride.AUTO -> currentPlaying || (currentDetail != null && currentSong == null)
    }

    fun syncReaderMode(activity: Activity, active: Boolean, force: Boolean = false) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull()
        refreshUiStatus(activity)
        if (adapter == null) return
        val cardEmulation = runCatching { CardEmulation.getInstance(adapter) }.getOrNull()
        val hceComponent = ComponentName(activity, SentinelNfcHceService::class.java)
        if (!active || !adapter.isEnabled) {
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
        val sending = isSendingMode()
        if (sending) {
            if (readerEnabled || force) {
                runCatching { adapter.disableReaderMode(activity) }
                readerEnabled = false
            }
            if (!preferredServiceSet || force) {
                val ok = runCatching { cardEmulation?.setPreferredService(activity, hceComponent) == true }
                    .getOrDefault(false)
                preferredServiceSet = ok
                Log.i(TAG, "HCE preferred service active=$ok")
            }
            _ui.update { it.copy(statusDetail = "HCE Sender ready • Touch receiving phone") }
        } else {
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
                    val err = result.exceptionOrNull()?.message ?: "Reader error"
                    Log.w(TAG, "enableReaderMode failed: $err")
                    _ui.update { it.copy(statusDetail = "Reader error: $err") }
                } else {
                    Log.i(TAG, "NFC Reader mode enabled (A/B/F/V)")
                    _ui.update { it.copy(statusDetail = "Reader active • Touch playing phone") }
                }
            }
        }
    }

    fun prepareOutgoingPayload(context: Context): TapSharePayload {
        val song = currentSong
        val detail = currentDetail
        val party = ListenTogether.state.value
        val sender = deviceDisplayName(context)
        val accentHex = toHex(accentColor)
        val secondaryHex = toHex(secondaryColor)
        if (party.inParty && !party.code.isNullOrBlank()) {
            return TapSharePayload(
                mode = TapSharePayload.MODE_PARTY,
                videoId = song?.videoId.orEmpty(),
                title = song?.title.orEmpty(),
                artist = song?.artist.orEmpty(),
                artworkUrl = song?.thumbnailUrl.orEmpty(),
                posMs = currentPositionMs(),
                playing = currentPlaying,
                sentAtMs = System.currentTimeMillis(),
                partyCode = party.code.orEmpty(),
                partyServer = ListenTogether.activePartyServerBase().orEmpty(),
                senderName = sender,
                accentHex = accentHex,
                secondaryHex = secondaryHex,
            )
        }
        if (song != null && (currentPlaying || detail == null)) {
            val syncUrl = NfcTapSync.ensureHostSyncUrl().orEmpty()
            return TapSharePayload(
                mode = TapSharePayload.MODE_TRACK,
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                artworkUrl = song.thumbnailUrl.orEmpty(),
                posMs = currentPositionMs(),
                playing = currentPlaying,
                sentAtMs = System.currentTimeMillis(),
                lanSyncUrl = syncUrl,
                senderName = sender,
                accentHex = accentHex,
                secondaryHex = secondaryHex,
            )
        }
        if (detail != null) {
            return TapSharePayload(
                mode = TapSharePayload.MODE_DETAIL,
                browseId = detail.browseId,
                browseTitle = detail.title,
                browseSubtitle = detail.subtitle,
                browseType = detail.type.name,
                artworkUrl = detail.thumbnailUrl.orEmpty(),
                sentAtMs = System.currentTimeMillis(),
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
        val songTitle = currentSong?.title?.takeIf { it.isNotBlank() }
            ?: currentDetail?.title?.takeIf { it.isNotBlank() }
            ?: "Now Playing"
        val art = currentSong?.thumbnailUrl ?: currentDetail?.thumbnailUrl.orEmpty()
        if (NfcTapSync.session.value.active && NfcTapSync.session.value.isHost) {
            NfcTapSync.ensureHostSyncUrl(receiverName)
        }
        triggerBurst(
            context = context,
            isSender = true,
            artworkUrl = art,
            trackTitle = songTitle,
            title = "Shared with $receiverName",
            subtitle = songTitle,
            showLeave = NfcTapSync.session.value.active,
        )
    }

    fun onSenderDeactivated() {
        if (_warp.value.phase == NfcWarpPhase.CONTACT) {
            _warp.update { it.copy(phase = NfcWarpPhase.IDLE) }
        }
    }

    fun triggerPreviewWarp(context: Context, asSender: Boolean = isSendingMode()) {
        val art = currentSong?.thumbnailUrl ?: currentDetail?.thumbnailUrl.orEmpty()
        val title = currentSong?.title?.takeIf { it.isNotBlank() } ?: "Now Playing"
        triggerBurst(
            context = context,
            isSender = asSender,
            artworkUrl = art,
            trackTitle = title,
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
        if (now - lastBurstAtMs < 1_200L) return
        val iso = IsoDep.get(tag)
        if (iso == null) {
            Log.i(TAG, "NFC tag has no IsoDep: ${tag.techList.joinToString()}")
            _ui.update { it.copy(statusDetail = "Non-Sentinel tag (${tag.techList.firstOrNull()?.substringAfterLast('.') ?: "unknown"})") }
            return
        }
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
                for (chunk in 0 until 16) {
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
                val payload = TapSharePayload.fromJsonBytes(out.toByteArray()) ?: return@launch
                val ackResp = iso.transceive(NfcTapProtocol.ackBurstApdu(deviceDisplayName(context)))
                if (!NfcTapProtocol.statusOk(ackResp)) {
                    Log.w(TAG, "ACK_BURST non-OK")
                }
                lastBurstAtMs = System.currentTimeMillis()
                val peer = payload.senderName.ifBlank { "Nearby phone" }
                val sub = payload.title.ifBlank { payload.browseTitle.ifBlank { "Synced playback" } }
                triggerBurst(
                    context = context,
                    isSender = false,
                    artworkUrl = payload.artworkUrl,
                    trackTitle = sub,
                    title = "Synced with $peer",
                    subtitle = sub,
                    showLeave = payload.lanSyncUrl.isNotBlank(),
                )
                _incoming.value = payload
            } catch (e: Throwable) {
                Log.i(TAG, "NFC tag exchange ended: ${e.message}")
                if (_warp.value.phase == NfcWarpPhase.CONTACT) {
                    _warp.update { it.copy(phase = NfcWarpPhase.IDLE) }
                }
            } finally {
                runCatching { iso.close() }
            }
        }
    }

    private fun triggerBurst(
        context: Context,
        isSender: Boolean,
        artworkUrl: String,
        trackTitle: String,
        title: String,
        subtitle: String,
        showLeave: Boolean,
    ) {
        playThreeStageHaptic(context, isSender)
        val id = burstCounter.incrementAndGet()
        _warp.value = NfcWarpState(
            phase = NfcWarpPhase.BURST,
            burstId = id,
            isSender = isSender,
            artworkUrl = artworkUrl,
            trackTitle = trackTitle,
            bannerTitle = title,
            bannerSubtitle = subtitle,
            showLeaveSync = showLeave,
        )
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(2_200L)
            _warp.update { state ->
                if (state.burstId == id) state.copy(phase = NfcWarpPhase.IDLE) else state
            }
            delay(3_200L)
            _warp.update { state ->
                if (state.burstId == id && !NfcTapSync.session.value.active) {
                    state.copy(bannerTitle = null, bannerSubtitle = null, showLeaveSync = false)
                } else state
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

    private fun playThreeStageHaptic(context: Context, isSender: Boolean) {
        val vib = vibratorOf(context) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val builder = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f, 0)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.72f, 110)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.85f, 150)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 180)
                if (!isSender) {
                    builder.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.92f, 520)
                }
                vib.vibrate(builder.compose())
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.85f, 0)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 120)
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

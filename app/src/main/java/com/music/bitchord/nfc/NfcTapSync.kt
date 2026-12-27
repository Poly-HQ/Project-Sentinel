package com.music.bitchord.nfc

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.toSong
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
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
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

data class TapSyncSession(
    val active: Boolean = false,
    val isHost: Boolean = false,
    val peerName: String = "",
    val connectedPeers: Int = 0,
    val syncUrl: String? = null,
)

data class RemoteTapSyncState(
    val videoId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val playing: Boolean,
    val anchorPosMs: Long,
    val anchorHostElapsedMs: Long,
    val hostLatencyMs: Long,
    val receivedAtLocalElapsedMs: Long,
) {
    fun expectedPosMs(hostNowElapsedMs: Long, guestLatencyMs: Long = 0L): Long {
        val base = if (playing) {
            (anchorPosMs + (hostNowElapsedMs - anchorHostElapsedMs)).coerceAtLeast(0L)
        } else {
            anchorPosMs.coerceAtLeast(0L)
        }
        val latencyDelta = (guestLatencyMs - hostLatencyMs).coerceIn(-120L, 120L)
        return (base + latencyDelta).coerceAtLeast(0L)
    }
}

data class MeetInstruction(
    val videoId: String,
    val meetPosMs: Long,
    val meetAtHostElapsedMs: Long,
    val hostLatencyMs: Long,
    val playing: Boolean,
)

data class SharedPlaylistPayload(
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val songs: List<Song>,
)

private data class ClockSample(
    val rttMs: Long,
    val offsetMs: Long,
)

object NfcTapSync {
    private const val TAG = "SentinelNfcSync"
    private const val DEFAULT_PORT = 8766
    private const val TICK_MS = 550L
    private const val DEFAULT_MEET_LEAD_MS = 440L
    private const val FAST_DRIFT_POLL_MS = 180L
    private const val STEADY_DRIFT_POLL_MS = 320L
    private const val DRIFT_LOCK_DEADBAND_MS = 12L
    private const val DRIFT_NUDGE_THRESHOLD_MS = 18L
    private const val DRIFT_HARD_SEEK_MS = 240L
    private const val DRIFT_SEEK_COOLDOWN_MS = 2_400L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hostSessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private val pongSamples = AtomicInteger(0)
    private val clockLock = Any()
    private val clockSamples = ArrayDeque<ClockSample>()

    private val _session = MutableStateFlow(TapSyncSession())
    val session: StateFlow<TapSyncSession> = _session.asStateFlow()

    private val _remoteState = MutableStateFlow<RemoteTapSyncState?>(null)
    val remoteState: StateFlow<RemoteTapSyncState?> = _remoteState.asStateFlow()

    @Volatile
    private var playerProvider: (() -> ExoPlayer?)? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var sharedPlaylistJson: String? = null

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var hostTickJob: Job? = null
    private var guestSocket: WebSocket? = null
    private var guestPingJob: Job? = null
    private var guestDriftJob: Job? = null

    @Volatile
    private var guestOpenDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingMeetDeferred: CompletableDeferred<MeetInstruction?>? = null

    @Volatile
    private var clockOffsetMs: Long = 0L

    @Volatile
    private var clockCalibrated: Boolean = false

    @Volatile
    private var lastAppliedSpeed: Float = 1.0f

    fun attach(context: Context? = null, playerProvider: () -> ExoPlayer?) {
        if (context != null) appContext = context.applicationContext
        this.playerProvider = playerProvider
    }

    fun detach() {
        playerProvider = null
    }

    fun hostNowMs(): Long = SystemClock.elapsedRealtime() + clockOffsetMs

    fun isClockCalibrated(): Boolean = clockCalibrated

    fun outputLatencyMs(context: Context? = appContext): Long {
        val ctx = context ?: return 0L
        return runCatching {
            val am = ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return@runCatching 0L
            val method = AudioManager::class.java.getMethod("getOutputLatency", Int::class.javaPrimitiveType)
            val ms = (method.invoke(am, AudioManager.STREAM_MUSIC) as? Int)?.toLong() ?: 0L
            ms.coerceIn(0L, 350L)
        }.getOrDefault(0L)
    }

    fun ensureHostSyncUrl(peerName: String = ""): String? {
        val current = _session.value
        if (current.active && current.isHost && !current.syncUrl.isNullOrBlank()) {
            if (peerName.isNotBlank()) _session.update { it.copy(peerName = peerName) }
            return current.syncUrl
        }
        val ip = findLanIp() ?: return null
        disconnectGuest()
        val started = runCatching { bindServer(DEFAULT_PORT) }
            .recoverCatching { bindServer(0) }
            .getOrNull() ?: return null
        val port = runCatching {
            kotlinx.coroutines.runBlocking { started.engine.resolvedConnectors().firstOrNull()?.port }
        }.getOrNull() ?: DEFAULT_PORT
        val url = "ws://$ip:$port/tap"
        server = started
        _session.value = TapSyncSession(
            active = true,
            isHost = true,
            peerName = peerName,
            connectedPeers = hostSessions.size,
            syncUrl = url,
        )
        startHostTicker()
        Log.i(TAG, "LAN Tap-Sync host listening at $url")
        return url
    }

    fun publishSharedPlaylist(
        title: String,
        subtitle: String,
        artworkUrl: String?,
        songs: List<Song>,
    ): String? {
        val arr = JSONArray()
        for (s in songs.take(400)) {
            if (s.videoId.isBlank()) continue
            arr.put(
                JSONObject()
                    .put("v", s.videoId)
                    .put("t", s.title)
                    .put("a", s.artist)
                    .put("art", s.thumbnailUrl.orEmpty())
                    .put("d", s.durationText.orEmpty())
                    .put("aid", s.artistId.orEmpty())
                    .put("alid", s.albumId.orEmpty())
                    .put("aln", s.albumName.orEmpty())
                    .put("iv", s.isVideo),
            )
        }
        sharedPlaylistJson = JSONObject()
            .put("title", title)
            .put("subtitle", subtitle)
            .put("art", artworkUrl.orEmpty())
            .put("songs", arr)
            .toString()
        val wsUrl = ensureHostSyncUrl() ?: return null
        return wsUrl.replaceFirst("ws://", "http://").replaceFirst("/tap", "/playlist")
    }

    suspend fun fetchSharedPlaylist(context: Context, httpUrl: String): SharedPlaylistPayload? =
        withContext(Dispatchers.IO) {
            if (httpUrl.isBlank()) return@withContext null
            runCatching {
                val wifiNet = findWifiNetwork(context)
                val client = OkHttpClient.Builder().apply {
                    if (wifiNet != null) socketFactory(wifiNet.socketFactory)
                    connectTimeout(3_000, TimeUnit.MILLISECONDS)
                    readTimeout(5_000, TimeUnit.MILLISECONDS)
                }.build()
                val req = Request.Builder().url(httpUrl).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body?.string().orEmpty()
                    val obj = JSONObject(body)
                    val title = obj.optString("title", "Shared Playlist").ifBlank { "Shared Playlist" }
                    val subtitle = obj.optString("subtitle", "")
                    val art = obj.optString("art").ifBlank { null }
                    val arr = obj.optJSONArray("songs") ?: JSONArray()
                    val songs = ArrayList<Song>(arr.length())
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val vid = s.optString("v")
                        if (vid.isBlank()) continue
                        songs.add(
                            Song(
                                videoId = vid,
                                title = s.optString("t"),
                                artist = s.optString("a"),
                                thumbnailUrl = s.optString("art").ifBlank { null },
                                durationText = s.optString("d").ifBlank { null },
                                artistId = s.optString("aid").ifBlank { null },
                                albumId = s.optString("alid").ifBlank { null },
                                albumName = s.optString("aln").ifBlank { null },
                                isVideo = s.optBoolean("iv", false),
                            ),
                        )
                    }
                    SharedPlaylistPayload(title, subtitle, art, songs)
                }
            }.getOrNull()
        }

    fun connectAsGuest(context: Context, wsUrl: String, hostName: String) {
        if (wsUrl.isBlank()) return
        appContext = context.applicationContext
        stopHost()
        disconnectGuest()
        synchronized(clockLock) { clockSamples.clear() }
        clockOffsetMs = 0L
        clockCalibrated = false
        pongSamples.set(0)
        val openDef = CompletableDeferred<Boolean>()
        guestOpenDeferred = openDef
        _session.value = TapSyncSession(
            active = true,
            isHost = false,
            peerName = hostName,
            connectedPeers = 1,
            syncUrl = wsUrl,
        )
        val wifiNet = findWifiNetwork(context)
        val client = OkHttpClient.Builder().apply {
            if (wifiNet != null) socketFactory(wifiNet.socketFactory)
            connectTimeout(3_000, TimeUnit.MILLISECONDS)
            readTimeout(0, TimeUnit.MILLISECONDS)
            pingInterval(10, TimeUnit.SECONDS)
        }.build()
        val req = Request.Builder().url(wsUrl).build()
        guestSocket = client.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    Log.i(TAG, "Connected to LAN Tap-Sync host $wsUrl")
                    openDef.complete(true)
                    guestPingJob?.cancel()
                    guestPingJob = scope.launch {
                        repeat(9) {
                            sendPing(webSocket)
                            delay(28L)
                        }
                        while (isActive && _session.value.active && !_session.value.isHost) {
                            delay(3_500L)
                            sendPing(webSocket)
                        }
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                    when (json.optString("t")) {
                        "pong" -> {
                            val sent = json.optLong("c", 0L)
                            val srv = json.optLong("s", 0L)
                            val now = SystemClock.elapsedRealtime()
                            val rtt = (now - sent).coerceAtLeast(0L)
                            if (rtt <= 350L) {
                                val offset = srv - (sent + rtt / 2L)
                                synchronized(clockLock) {
                                    clockSamples.addLast(ClockSample(rtt, offset))
                                    while (clockSamples.size > 18) clockSamples.removeFirst()
                                    val best = clockSamples.sortedBy { it.rttMs }.take(3)
                                    clockOffsetMs = best.sumOf { it.offsetMs } / best.size
                                }
                                if (pongSamples.incrementAndGet() >= 3) {
                                    clockCalibrated = true
                                }
                            }
                        }
                        "meet" -> {
                            val instruction = MeetInstruction(
                                videoId = json.optString("vid"),
                                meetPosMs = json.optLong("meetPos", 0L).coerceAtLeast(0L),
                                meetAtHostElapsedMs = json.optLong("meetAt", hostNowMs()),
                                hostLatencyMs = json.optLong("lat", 0L),
                                playing = json.optBoolean("pl", true),
                            )
                            pendingMeetDeferred?.complete(instruction)
                        }
                        "sync" -> {
                            val vid = json.optString("vid")
                            if (vid.isBlank()) return
                            val playing = json.optBoolean("pl", false)
                            val pos = json.optLong("pos", 0L).coerceAtLeast(0L)
                            val hostTs = json.optLong("ts", hostNowMs())
                            val hostLat = json.optLong("lat", 0L)
                            _remoteState.value = RemoteTapSyncState(
                                videoId = vid,
                                title = json.optString("ti"),
                                artist = json.optString("ar"),
                                artworkUrl = json.optString("art"),
                                playing = playing,
                                anchorPosMs = pos,
                                anchorHostElapsedMs = hostTs,
                                hostLatencyMs = hostLat,
                                receivedAtLocalElapsedMs = SystemClock.elapsedRealtime(),
                            )
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.i(TAG, "Guest WS failure: ${t.message}")
                    openDef.complete(false)
                    pendingMeetDeferred?.complete(null)
                    if (_session.value.active && !_session.value.isHost) {
                        disconnectGuest()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    openDef.complete(false)
                    pendingMeetDeferred?.complete(null)
                    if (_session.value.active && !_session.value.isHost) {
                        disconnectGuest()
                    }
                }
            },
        )
    }

    suspend fun requestMeet(videoId: String, desiredLeadMs: Long = DEFAULT_MEET_LEAD_MS): MeetInstruction? {
        val openDef = guestOpenDeferred ?: return null
        val opened = withTimeoutOrNull(2_000L) { openDef.await() } ?: false
        if (!opened) return null
        val ws = guestSocket ?: return null
        var waitClock = 0
        while (!clockCalibrated && waitClock < 28) {
            delay(30L)
            waitClock++
        }
        val meetDef = CompletableDeferred<MeetInstruction?>()
        pendingMeetDeferred = meetDef
        val req = JSONObject()
            .put("t", "ready")
            .put("vid", videoId)
            .put("lead", desiredLeadMs.coerceIn(240L, 750L))
            .toString()
        val sent = runCatching { ws.send(req) }.getOrDefault(false)
        if (!sent) return null
        return withTimeoutOrNull(1_600L) { meetDef.await() }
    }

    suspend fun lockAndPlayMeet(
        videoId: String,
        earliestMeetRequestElapsedMs: Long = 0L,
        targetPlayElapsedMs: Long = 0L,
        alwaysPlayOnTransfer: Boolean = true,
    ): Boolean {
        guestDriftJob?.cancel()
        guestDriftJob = null
        resetPlaybackSpeed()
        var readyWaited = 0
        while (readyWaited < 240) {
            val ready = withContext(Dispatchers.Main.immediate) {
                val exo = playerProvider?.invoke()
                exo != null &&
                    exo.currentMediaItem?.mediaId == videoId &&
                    exo.playbackState == Player.STATE_READY
            }
            if (ready) break
            delay(30L)
            readyWaited++
        }
        withContext(Dispatchers.Main.immediate) {
            playerProvider?.invoke()?.let { exo ->
                if (exo.playWhenReady) exo.pause()
                exo.setPlaybackSpeed(1.0f)
                lastAppliedSpeed = 1.0f
            }
        }
        if (earliestMeetRequestElapsedMs > 0L) {
            val animWait = earliestMeetRequestElapsedMs - SystemClock.elapsedRealtime()
            if (animWait > 10L) delay(animWait.coerceAtMost(2_400L))
        }
        val leadMs = if (targetPlayElapsedMs > 0L) {
            (targetPlayElapsedMs - SystemClock.elapsedRealtime()).coerceIn(300L, 650L)
        } else {
            DEFAULT_MEET_LEAD_MS
        }
        val meet = requestMeet(videoId, leadMs) ?: return false
        if (meet.videoId.isNotBlank() && meet.videoId != videoId) return false
        val guestLat = outputLatencyMs()
        val latencyDelta = (guestLat - meet.hostLatencyMs).coerceIn(-120L, 120L)
        val initialSeek = (meet.meetPosMs + latencyDelta).coerceAtLeast(0L)
        withContext(Dispatchers.Main.immediate) {
            playerProvider?.invoke()?.let { exo ->
                exo.pause()
                exo.seekTo(initialSeek)
            }
        }
        var seekReady = 0
        while (seekReady < 90) {
            val ready = withContext(Dispatchers.Main.immediate) {
                playerProvider?.invoke()?.playbackState == Player.STATE_READY
            }
            if (ready) break
            delay(8L)
            seekReady++
        }
        val shouldPlay = meet.playing || alwaysPlayOnTransfer
        if (!shouldPlay) {
            withContext(Dispatchers.Main.immediate) {
                playerProvider?.invoke()?.pause()
            }
            return true
        }
        val remaining = meet.meetAtHostElapsedMs - hostNowMs()
        Log.i(
            TAG,
            "meet pos=${meet.meetPosMs} seek=$initialSeek rem=${remaining}ms offset=${clockOffsetMs} gLat=$guestLat hLat=${meet.hostLatencyMs}",
        )
        if (remaining > 12L) {
            delay((remaining - 6L).coerceAtMost(950L))
            while (hostNowMs() < meet.meetAtHostElapsedMs) {
                delay(2L)
            }
        } else if (remaining < -35L) {
            val catchupPos = (initialSeek + (-remaining)).coerceAtLeast(0L)
            withContext(Dispatchers.Main.immediate) {
                playerProvider?.invoke()?.seekTo(catchupPos)
            }
        }
        withContext(Dispatchers.Main.immediate) {
            playerProvider?.invoke()?.let { exo ->
                if (exo.currentMediaItem?.mediaId == videoId) {
                    exo.setPlaybackSpeed(1.0f)
                    lastAppliedSpeed = 1.0f
                    exo.play()
                }
            }
        }
        if (meet.playing) {
            startGuestDriftLoop(videoId, guestLat)
        }
        return true
    }

    private fun startGuestDriftLoop(videoId: String, guestLatencyMs: Long) {
        guestDriftJob?.cancel()
        guestDriftJob = scope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            delay(240L)
            var smoothedDrift = 0.0
            var initialized = false
            var hardStrikes = 0
            var seekCooldownUntil = 0L
            while (isActive && _session.value.active && !_session.value.isHost) {
                val remote = _remoteState.value
                if (remote != null && !remote.playing) {
                    resetPlaybackSpeed()
                    disconnectGuest()
                    return@launch
                }
                if (clockCalibrated && remote != null && remote.videoId == videoId) {
                    withContext(Dispatchers.Main.immediate) {
                        val exo = playerProvider?.invoke() ?: return@withContext
                        if (exo.currentMediaItem?.mediaId != videoId ||
                            exo.playbackState != Player.STATE_READY ||
                            !exo.isPlaying
                        ) {
                            if (lastAppliedSpeed != 1.0f) {
                                exo.setPlaybackSpeed(1.0f)
                                lastAppliedSpeed = 1.0f
                            }
                            initialized = false
                            hardStrikes = 0
                            return@withContext
                        }
                        val targetPos = remote.expectedPosMs(hostNowMs(), guestLatencyMs)
                        val rawDrift = (exo.currentPosition - targetPos).toDouble()
                        smoothedDrift = if (!initialized) {
                            initialized = true
                            rawDrift
                        } else {
                            smoothedDrift * 0.45 + rawDrift * 0.55
                        }
                        val absDrift = abs(smoothedDrift)
                        val now = SystemClock.elapsedRealtime()
                        val inWarmup = (now - startedAt) < 3_500L
                        Log.i(TAG, "drift raw=${rawDrift.toLong()}ms smooth=${smoothedDrift.toLong()}ms spd=$lastAppliedSpeed")
                        when {
                            absDrift > DRIFT_HARD_SEEK_MS -> {
                                if (now >= seekCooldownUntil && ++hardStrikes >= 2) {
                                    exo.setPlaybackSpeed(1.0f)
                                    lastAppliedSpeed = 1.0f
                                    exo.seekTo(targetPos.coerceAtLeast(0L))
                                    seekCooldownUntil = now + DRIFT_SEEK_COOLDOWN_MS
                                    hardStrikes = 0
                                    initialized = false
                                }
                            }
                            absDrift > DRIFT_NUDGE_THRESHOLD_MS -> {
                                hardStrikes = 0
                                val minSpd = if (inWarmup) 0.93f else 0.96f
                                val maxSpd = if (inWarmup) 1.07f else 1.04f
                                val gain = if (inWarmup) 1400.0 else 2200.0
                                val desired = (1.0 - smoothedDrift / gain).toFloat().coerceIn(minSpd, maxSpd)
                                if (abs(desired - lastAppliedSpeed) >= 0.004f) {
                                    exo.setPlaybackSpeed(desired)
                                    lastAppliedSpeed = desired
                                }
                            }
                            absDrift <= DRIFT_LOCK_DEADBAND_MS -> {
                                hardStrikes = 0
                                if (lastAppliedSpeed != 1.0f) {
                                    exo.setPlaybackSpeed(1.0f)
                                    lastAppliedSpeed = 1.0f
                                }
                            }
                        }
                    }
                }
                val poll = if ((SystemClock.elapsedRealtime() - startedAt) < 6_500L) {
                    FAST_DRIFT_POLL_MS
                } else {
                    STEADY_DRIFT_POLL_MS
                }
                delay(poll)
            }
            resetPlaybackSpeed()
        }
    }

    fun resetPlaybackSpeed() {
        scope.launch(Dispatchers.Main.immediate) {
            playerProvider?.invoke()?.let { exo ->
                if (lastAppliedSpeed != 1.0f || exo.playbackParameters.speed != 1.0f) {
                    exo.setPlaybackSpeed(1.0f)
                    lastAppliedSpeed = 1.0f
                }
            }
        }
    }

    fun disconnect() {
        stopHost()
        disconnectGuest()
    }

    private fun sendPing(ws: WebSocket) {
        val msg = JSONObject()
            .put("t", "ping")
            .put("c", SystemClock.elapsedRealtime())
            .toString()
        runCatching { ws.send(msg) }
    }

    private fun stopHost() {
        hostTickJob?.cancel()
        hostTickJob = null
        val oldServer = server
        server = null
        val oldSessions = hostSessions.toList()
        hostSessions.clear()
        if (_session.value.isHost) {
            _session.value = TapSyncSession()
        }
        scope.launch {
            for (s in oldSessions) {
                runCatching { s.close(CloseReason(CloseReason.Codes.NORMAL, "stopped")) }
            }
            runCatching { oldServer?.stop(300, 1000) }
        }
    }

    private fun disconnectGuest() {
        guestPingJob?.cancel()
        guestPingJob = null
        guestDriftJob?.cancel()
        guestDriftJob = null
        resetPlaybackSpeed()
        guestOpenDeferred?.complete(false)
        guestOpenDeferred = null
        pendingMeetDeferred?.complete(null)
        pendingMeetDeferred = null
        clockCalibrated = false
        runCatching { guestSocket?.close(1000, "done") }
        guestSocket = null
        _remoteState.value = null
        if (!_session.value.isHost) {
            _session.value = TapSyncSession()
        }
    }

    private fun bindServer(port: Int) = embeddedServer(CIO, port = port, host = "0.0.0.0") {
        install(WebSockets) {
            pingPeriod = 15.seconds
            timeout = 45.seconds
        }
        routing {
            get("/playlist") {
                val payload = sharedPlaylistJson
                if (payload.isNullOrBlank()) {
                    call.respondText("{}", ContentType.Application.Json, HttpStatusCode.NotFound)
                } else {
                    call.respondText(payload, ContentType.Application.Json, HttpStatusCode.OK)
                }
            }
            webSocket("/tap") {
                hostSessions.add(this)
                _session.update { it.copy(connectedPeers = hostSessions.size) }
                runCatching {
                    buildHostSyncJson()?.let { send(Frame.Text(it)) }
                    for (frame in incoming) {
                        if (frame is Frame.Text) {
                            val json = runCatching { JSONObject(frame.readText()) }.getOrNull()
                            when (json?.optString("t")) {
                                "ping" -> {
                                    val pong = JSONObject()
                                        .put("t", "pong")
                                        .put("c", json.optLong("c", 0L))
                                        .put("s", SystemClock.elapsedRealtime())
                                        .toString()
                                    send(Frame.Text(pong))
                                }
                                "ready" -> {
                                    val reqLead = json.optLong("lead", DEFAULT_MEET_LEAD_MS)
                                    buildHostMeetJson(reqLead)?.let { send(Frame.Text(it)) }
                                }
                            }
                        } else if (frame is Frame.Close) break
                    }
                }
                hostSessions.remove(this)
                _session.update { it.copy(connectedPeers = hostSessions.size) }
            }
        }
    }.start(wait = false)

    private fun startHostTicker() {
        if (hostTickJob?.isActive == true) return
        hostTickJob = scope.launch {
            while (isActive && _session.value.active && _session.value.isHost) {
                if (hostSessions.isNotEmpty()) {
                    val payload = buildHostSyncJson()
                    if (payload != null) {
                        for (s in hostSessions) {
                            val ok = runCatching { s.send(Frame.Text(payload)) }.isSuccess
                            if (!ok) {
                                hostSessions.remove(s)
                                _session.update { it.copy(connectedPeers = hostSessions.size) }
                            }
                        }
                    }
                }
                delay(TICK_MS)
            }
        }
    }

    private suspend fun buildHostMeetJson(leadMs: Long): String? = withContext(Dispatchers.Main.immediate) {
        val p = playerProvider?.invoke() ?: return@withContext null
        val item = p.currentMediaItem ?: return@withContext null
        val song = item.toSong()
        val now = SystemClock.elapsedRealtime()
        val playing = p.isPlaying
        val pos = p.currentPosition.coerceAtLeast(0L)
        val safeLead = leadMs.coerceIn(220L, 850L)
        val meetPos = if (playing) pos + safeLead else pos
        JSONObject()
            .put("t", "meet")
            .put("vid", song.videoId)
            .put("meetPos", meetPos)
            .put("meetAt", now + safeLead)
            .put("lat", outputLatencyMs())
            .put("pl", playing)
            .toString()
    }

    private suspend fun buildHostSyncJson(): String? = withContext(Dispatchers.Main.immediate) {
        val p = playerProvider?.invoke() ?: return@withContext null
        val item = p.currentMediaItem ?: return@withContext null
        val song = item.toSong()
        JSONObject()
            .put("t", "sync")
            .put("vid", song.videoId)
            .put("ti", song.title)
            .put("ar", song.artist)
            .put("art", song.thumbnailUrl.orEmpty())
            .put("pl", p.isPlaying)
            .put("pos", p.currentPosition.coerceAtLeast(0L))
            .put("ts", SystemClock.elapsedRealtime())
            .put("lat", outputLatencyMs())
            .toString()
    }

    private fun findWifiNetwork(context: Context): Network? {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        return runCatching {
            cm.allNetworks.firstOrNull { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrNull()
    }

    private fun findLanIp(): String? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val ordered = ifaces
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { iface ->
                val name = iface.name.lowercase()
                when {
                    name.startsWith("wlan") -> 0
                    name.startsWith("ap") -> 1
                    name.startsWith("eth") -> 2
                    name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun") -> 4
                    else -> 3
                }
            }
        for (iface in ordered) {
            val addr = iface.inetAddresses.toList()
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
            if (!addr.isNullOrBlank()) return@runCatching addr
        }
        null
    }.getOrNull()
}

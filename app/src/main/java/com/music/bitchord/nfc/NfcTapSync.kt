package com.music.bitchord.nfc

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.playback.toSong
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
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
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
    val livePosMs: Long,
)

data class MeetInstruction(
    val videoId: String,
    val meetPosMs: Long,
    val meetAtServerMs: Long,
    val playing: Boolean,
)

object NfcTapSync {
    private const val TAG = "SentinelNfcSync"
    private const val DEFAULT_PORT = 8766
    private const val TICK_MS = 850L
    private const val MEET_LEAD_MS = 420L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hostSessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private val pongSamples = AtomicInteger(0)

    private val _session = MutableStateFlow(TapSyncSession())
    val session: StateFlow<TapSyncSession> = _session.asStateFlow()

    private val _remoteState = MutableStateFlow<RemoteTapSyncState?>(null)
    val remoteState: StateFlow<RemoteTapSyncState?> = _remoteState.asStateFlow()

    @Volatile
    private var playerProvider: (() -> ExoPlayer?)? = null

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var hostTickJob: Job? = null
    private var guestSocket: WebSocket? = null
    private var guestPingJob: Job? = null

    @Volatile
    private var guestOpenDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingMeetDeferred: CompletableDeferred<MeetInstruction?>? = null

    @Volatile
    private var clockOffsetMs: Long = 0L

    @Volatile
    private var bestRttMs: Long = Long.MAX_VALUE

    fun attach(playerProvider: () -> ExoPlayer?) {
        this.playerProvider = playerProvider
    }

    fun detach() {
        playerProvider = null
    }

    fun serverNowMs(): Long = System.currentTimeMillis() + clockOffsetMs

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

    fun connectAsGuest(context: Context, wsUrl: String, hostName: String) {
        if (wsUrl.isBlank()) return
        stopHost()
        disconnectGuest()
        clockOffsetMs = 0L
        bestRttMs = Long.MAX_VALUE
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
            connectTimeout(3000, TimeUnit.MILLISECONDS)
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
                        repeat(5) {
                            sendPing(webSocket)
                            delay(90L)
                        }
                        while (isActive && _session.value.active && !_session.value.isHost) {
                            delay(4_500L)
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
                            val now = System.currentTimeMillis()
                            val rtt = (now - sent).coerceAtLeast(0L)
                            if (rtt <= bestRttMs + 15L) {
                                bestRttMs = minOf(bestRttMs, rtt)
                                clockOffsetMs = srv - (sent + rtt / 2L)
                            }
                            pongSamples.incrementAndGet()
                        }
                        "meet" -> {
                            val instruction = MeetInstruction(
                                videoId = json.optString("vid"),
                                meetPosMs = json.optLong("meetPos", 0L).coerceAtLeast(0L),
                                meetAtServerMs = json.optLong("meetAt", serverNowMs()),
                                playing = json.optBoolean("pl", true),
                            )
                            pendingMeetDeferred?.complete(instruction)
                        }
                        "sync" -> {
                            val vid = json.optString("vid")
                            if (vid.isBlank()) return
                            val playing = json.optBoolean("pl", false)
                            val pos = json.optLong("pos", 0L)
                            val srvTs = json.optLong("ts", System.currentTimeMillis())
                            val serverNow = System.currentTimeMillis() + clockOffsetMs
                            val livePos = if (playing) (pos + (serverNow - srvTs)).coerceAtLeast(0L) else pos
                            _remoteState.value = RemoteTapSyncState(
                                videoId = vid,
                                title = json.optString("ti"),
                                artist = json.optString("ar"),
                                artworkUrl = json.optString("art"),
                                playing = playing,
                                livePosMs = livePos,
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

    suspend fun requestMeet(videoId: String): MeetInstruction? {
        val openDef = guestOpenDeferred ?: return null
        val opened = withTimeoutOrNull(2_000L) { openDef.await() } ?: false
        if (!opened) return null
        val ws = guestSocket ?: return null
        var waitClock = 0
        while (pongSamples.get() < 2 && waitClock < 12) {
            delay(45L)
            waitClock++
        }
        val meetDef = CompletableDeferred<MeetInstruction?>()
        pendingMeetDeferred = meetDef
        val req = JSONObject()
            .put("t", "ready")
            .put("vid", videoId)
            .toString()
        val sent = runCatching { ws.send(req) }.getOrDefault(false)
        if (!sent) return null
        return withTimeoutOrNull(1_600L) { meetDef.await() }
    }

    fun disconnect() {
        stopHost()
        disconnectGuest()
    }

    private fun sendPing(ws: WebSocket) {
        val msg = JSONObject()
            .put("t", "ping")
            .put("c", System.currentTimeMillis())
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
        guestOpenDeferred?.complete(false)
        guestOpenDeferred = null
        pendingMeetDeferred?.complete(null)
        pendingMeetDeferred = null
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
                                        .put("s", System.currentTimeMillis())
                                        .toString()
                                    send(Frame.Text(pong))
                                }
                                "ready" -> {
                                    buildHostMeetJson(MEET_LEAD_MS)?.let { send(Frame.Text(it)) }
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
        val now = System.currentTimeMillis()
        val playing = p.isPlaying
        val pos = p.currentPosition.coerceAtLeast(0L)
        val safeLead = leadMs.coerceIn(180L, 900L)
        val meetPos = if (playing) pos + safeLead else pos
        JSONObject()
            .put("t", "meet")
            .put("vid", song.videoId)
            .put("meetPos", meetPos)
            .put("meetAt", now + safeLead)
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
            .put("ts", System.currentTimeMillis())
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

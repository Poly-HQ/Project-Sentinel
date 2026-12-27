package com.music.bitchord.playback.cast

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.bitchord.data.Http
import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.canvas.SpotifyCanvas
import com.music.bitchord.data.canvas.SpotifyPublicCanvas
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.toSong
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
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
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

data class TvCastState(
    val active: Boolean = false,
    val url: String? = null,
    val port: Int = 0,
    val tvAudioMode: Boolean = false,
    val connectedClients: Int = 0,
    val discovering: Boolean = false,
    val launchingTvId: String? = null,
    val connectedTvName: String? = null,
    val discoveredTvs: List<DiscoveredTv> = emptyList(),
    val statusMessage: String? = null,
    val error: String? = null,
)

object TvKaraokeServer {
    private const val TAG = "SentinelTvCast"
    private const val DEFAULT_PORT = 8765
    private const val SYNC_INTERVAL_MS = 900L
    private const val MAX_CANVAS_BYTES = 14 * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions = CopyOnWriteArraySet<DefaultWebSocketServerSession>()
    private val canvasRevCounter = AtomicInteger(0)

    private val _state = MutableStateFlow(TvCastState())
    val state: StateFlow<TvCastState> = _state.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var playerProvider: (() -> ExoPlayer?)? = null

    @Volatile
    private var spareProvider: (() -> ExoPlayer?)? = null

    @Volatile
    private var resolveStream: (suspend (MediaItem) -> CastStream?)? = null

    @Volatile
    private var cancelCrossfade: (() -> Unit)? = null

    @Volatile
    private var onSilenceHaptics: (() -> Unit)? = null

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var syncJob: Job? = null
    private var enrichJob: Job? = null

    @Volatile
    private var currentTrackId: String = ""

    @Volatile
    private var currentArtworkUrl: String = ""

    private val DEFAULT_PALETTE = listOf("#5c3dff", "#1e2a78", "#3b185f", "#0d1326")

    @Volatile
    private var latestStateJson: String = emptyStateJson()

    @Volatile
    private var latestSyncJson: String = emptySyncJson()

    @Volatile
    private var cachedCanvasUrl: String = ""

    @Volatile
    private var cachedCanvasRemoteUrl: String? = null

    @Volatile
    private var cachedCanvasMp4: ByteArray? = null

    @Volatile
    private var cachedPalette: List<String> = DEFAULT_PALETTE

    @Volatile
    private var cachedLyrics: List<LyricLine> = emptyList()

    fun attach(
        context: Context,
        playerProvider: () -> ExoPlayer?,
        spareProvider: (() -> ExoPlayer?)? = null,
        resolveStream: suspend (MediaItem) -> CastStream?,
        cancelCrossfade: (() -> Unit)? = null,
        onSilenceHaptics: (() -> Unit)? = null,
    ) {
        this.appContext = context.applicationContext
        this.playerProvider = playerProvider
        this.spareProvider = spareProvider
        this.resolveStream = resolveStream
        this.cancelCrossfade = cancelCrossfade
        this.onSilenceHaptics = onSilenceHaptics
        if (_state.value.active) {
            ensureSyncLoop()
            applyPhoneVolume(_state.value.tvAudioMode)
        }
    }

    fun detach() {
        applyPhoneVolume(muted = false)
        playerProvider = null
        spareProvider = null
        resolveStream = null
        cancelCrossfade = null
        onSilenceHaptics = null
    }

    suspend fun start(): Result<String> = withContext(Dispatchers.IO) {
        val current = _state.value
        if (current.active && !current.url.isNullOrBlank()) {
            return@withContext Result.success(current.url)
        }
        val ip = findLanIp()
            ?: return@withContext Result.failure(IllegalStateException("Connect to Wi-Fi to start TV Karaoke"))
        val started = runCatching { bindServer(DEFAULT_PORT) }
            .recoverCatching { bindServer(0) }
            .getOrElse { err ->
                _state.update { it.copy(error = err.message ?: "Failed to start local server") }
                return@withContext Result.failure(err)
            }
        val boundPort = started.engine.resolvedConnectors().firstOrNull()?.port ?: DEFAULT_PORT
        val url = "http://$ip:$boundPort"
        server = started
        _state.update {
            it.copy(
                active = true,
                url = url,
                port = boundPort,
                statusMessage = "Ready on $url",
                error = null,
            )
        }
        runCatching { onSilenceHaptics?.invoke() }
        applyPhoneVolume(_state.value.tvAudioMode)
        ensureSyncLoop()
        Result.success(url)
    }

    fun stop() {
        syncJob?.cancel()
        syncJob = null
        enrichJob?.cancel()
        enrichJob = null
        applyPhoneVolume(muted = false)
        val existingServer = server
        server = null
        val oldSessions = sessions.toList()
        sessions.clear()
        currentTrackId = ""
        currentArtworkUrl = ""
        cachedCanvasUrl = ""
        cachedCanvasRemoteUrl = null
        cachedCanvasMp4 = null
        cachedLyrics = emptyList()
        cachedPalette = DEFAULT_PALETTE
        _state.update {
            it.copy(
                active = false,
                url = null,
                port = 0,
                tvAudioMode = false,
                connectedClients = 0,
                connectedTvName = null,
                launchingTvId = null,
                statusMessage = null,
                error = null,
            )
        }
        scope.launch {
            for (s in oldSessions) {
                runCatching { s.close(CloseReason(CloseReason.Codes.NORMAL, "stopped")) }
            }
            runCatching { existingServer?.stop(500, 1500) }
        }
    }

    fun setTvAudioMode(enabled: Boolean) {
        _state.update { it.copy(tvAudioMode = enabled) }
        if (_state.value.active) {
            if (enabled) {
                runOnMain {
                    runCatching { cancelCrossfade?.invoke() }
                    runCatching { onSilenceHaptics?.invoke() }
                }
            }
            applyPhoneVolume(muted = enabled)
            scope.launch {
                refreshAndBroadcast(forceState = true)
            }
        }
    }

    fun scanTvs(context: Context) {
        if (_state.value.discovering) return
        _state.update { it.copy(discovering = true, error = null) }
        scope.launch {
            val found = runCatching { SamsungTvDiscovery.scanLanTvs(context) }.getOrDefault(emptyList())
            _state.update {
                it.copy(
                    discovering = false,
                    discoveredTvs = found,
                    statusMessage = if (found.isEmpty()) "No Smart TVs replied to scan. You can still scan the QR code." else it.statusMessage,
                )
            }
        }
    }

    fun launchOnTv(context: Context, tv: DiscoveredTv) {
        scope.launch {
            _state.update { it.copy(launchingTvId = tv.id, error = null, statusMessage = "Opening on ${tv.name}…") }
            val url = start().getOrElse { err ->
                _state.update { it.copy(launchingTvId = null, error = err.message) }
                return@launch
            }
            val result = SamsungTvDiscovery.launchUrlOnSamsungTv(context, tv, url)
            result.onSuccess { msg ->
                _state.update {
                    it.copy(
                        launchingTvId = null,
                        connectedTvName = tv.name,
                        statusMessage = msg,
                        error = null,
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        launchingTvId = null,
                        error = err.message ?: "Could not launch on ${tv.name}",
                        statusMessage = null,
                    )
                }
            }
        }
    }

    private fun bindServer(port: Int) = embeddedServer(CIO, port = port, host = "0.0.0.0") {
        install(WebSockets) {
            pingPeriod = 15.seconds
            timeout = 45.seconds
        }
        routing {
            get("/") {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respondText(TvKaraokeWebPage.HTML, ContentType.Text.Html)
            }
            get("/health") {
                call.respondText("""{"ok":true}""", ContentType.Application.Json)
            }
            get("/art") {
                serveArtwork(call)
            }
            get("/canvas") {
                serveCanvas(call)
            }
            get("/audio") {
                serveAudio(call)
            }
            webSocket("/ws") {
                sessions.add(this)
                _state.update { it.copy(connectedClients = sessions.size) }
                runCatching {
                    send(Frame.Text(latestStateJson))
                    send(Frame.Text(latestSyncJson))
                    for (frame in incoming) {
                        if (frame is Frame.Close) break
                    }
                }
                sessions.remove(this)
                _state.update { it.copy(connectedClients = sessions.size) }
            }
        }
    }.start(wait = false)

    private fun ensureSyncLoop() {
        if (syncJob?.isActive == true) return
        syncJob = scope.launch {
            while (isActive && _state.value.active) {
                refreshAndBroadcast(forceState = false)
                delay(SYNC_INTERVAL_MS)
            }
        }
    }

    private suspend fun refreshAndBroadcast(forceState: Boolean) {
        val snap = readPlayerSnapshot()
        if (snap == null) {
            if (forceState || currentTrackId.isNotEmpty()) {
                currentTrackId = ""
                currentArtworkUrl = ""
                cachedCanvasUrl = ""
                cachedCanvasRemoteUrl = null
                cachedCanvasMp4 = null
                latestStateJson = emptyStateJson()
                latestSyncJson = emptySyncJson()
                broadcast(latestStateJson)
            }
            return
        }
        val itemChanged = snap.trackId != currentTrackId
        val artChanged = !itemChanged && snap.artworkUrl != currentArtworkUrl && snap.artworkUrl.isNotBlank()
        if (itemChanged) {
            currentTrackId = snap.trackId
            currentArtworkUrl = snap.artworkUrl
            cachedCanvasUrl = ""
            cachedCanvasRemoteUrl = null
            cachedCanvasMp4 = null
            cachedLyrics = emptyList()
            cachedPalette = DEFAULT_PALETTE
            enrichTrack(snap)
        } else if (artChanged) {
            currentArtworkUrl = snap.artworkUrl
        }
        val stateJson = buildStateJson(snap)
        val syncJson = buildSyncJson(snap)
        latestStateJson = stateJson
        latestSyncJson = syncJson
        if (forceState || itemChanged || artChanged) {
            broadcast(stateJson)
        }
        broadcast(syncJson)
    }

    private fun enrichTrack(snap: PlayerSnapshot) {
        enrichJob?.cancel()
        val targetId = snap.trackId
        enrichJob = scope.launch {
            val ctx = appContext
            val song = snap.mediaItem.toSong()
            val paletteJob = launch {
                val art = snap.artworkUrl
                if (ctx != null && art.isNotBlank()) {
                    val extracted = extractPalette(ctx, art)
                    if (currentTrackId == targetId && extracted != null) {
                        cachedPalette = extracted
                        latestStateJson = buildStateJson(readPlayerSnapshot() ?: snap)
                        broadcast(latestStateJson)
                    }
                }
            }
            val canvasJob = launch {
                val resolved = resolveTvCanvas(song)
                if (currentTrackId == targetId && resolved != null) {
                    cachedCanvasMp4 = resolved.bytes
                    cachedCanvasRemoteUrl = resolved.remoteMp4Url
                    val rev = canvasRevCounter.incrementAndGet()
                    cachedCanvasUrl = "/canvas?id=${Uri.encode(targetId)}&v=$rev"
                    latestStateJson = buildStateJson(readPlayerSnapshot() ?: snap)
                    broadcast(latestStateJson)
                }
            }
            val lyricsJob = launch {
                val result = runCatching {
                    LyricsRepository.recent(song.videoId)?.let { pending -> runCatching { pending.await() }.getOrNull() }
                        ?: LyricsRepository.lyrics(
                            videoId = song.videoId,
                            title = song.title,
                            artist = song.artist,
                            durationMs = snap.durationMs,
                            album = song.albumName,
                            sources = AppSettings.lyricsSources.value,
                            order = AppSettings.lyricsSourceOrder.value,
                            prioritizeSyllableSync = AppSettings.prioritizeSyllableSync.value,
                        )
                }.getOrNull()
                if (currentTrackId == targetId && result != null && result.lines.isNotEmpty()) {
                    cachedLyrics = result.lines
                    latestStateJson = buildStateJson(readPlayerSnapshot() ?: snap)
                    broadcast(latestStateJson)
                }
            }
            paletteJob.join()
            canvasJob.join()
            lyricsJob.join()
        }
    }

    private data class ResolvedTvCanvas(
        val bytes: ByteArray? = null,
        val remoteMp4Url: String? = null,
    )

    private suspend fun resolveTvCanvas(song: com.music.bitchord.data.model.Song): ResolvedTvCanvas? =
        withContext(Dispatchers.IO) {
            val primary = runCatching { CanvasRepository.canvasFor(song) }.getOrNull()
            val candidates = listOfNotNull(primary?.url, primary?.fallbackUrl)
            val directMp4 = candidates.firstOrNull { isDirectMp4(it) }
            if (directMp4 != null) {
                Log.i(TAG, "TV canvas direct MP4: $directMp4")
                return@withContext ResolvedTvCanvas(remoteMp4Url = directMp4)
            }
            val hlsUrl = candidates.firstOrNull { it.contains(".m3u8", ignoreCase = true) }
            if (hlsUrl != null) {
                val mp4Bytes = runCatching { resolveHlsToMp4Bytes(hlsUrl) }.getOrNull()
                if (mp4Bytes != null && mp4Bytes.size > 4096) {
                    Log.i(TAG, "TV canvas HLS->fMP4 ready (${mp4Bytes.size} bytes)")
                    return@withContext ResolvedTvCanvas(bytes = mp4Bytes)
                }
            }
            if (!AppSettings.disableSpotifyCanvas.value && song.title.isNotBlank() && song.artist.isNotBlank()) {
                val spotifyFallback = runCatching {
                    SpotifyPublicCanvas.search(song.title, song.artist, song.albumName)
                        ?: SpotifyCanvas.search(song.title, song.artist, song.albumName)
                }.getOrNull()
                val spMp4 = listOfNotNull(spotifyFallback?.url, spotifyFallback?.fallbackUrl)
                    .firstOrNull { isDirectMp4(it) }
                if (spMp4 != null) {
                    Log.i(TAG, "TV canvas Spotify MP4 fallback: $spMp4")
                    return@withContext ResolvedTvCanvas(remoteMp4Url = spMp4)
                }
            }
            null
        }

    private fun isDirectMp4(url: String): Boolean {
        val clean = url.substringBefore('?').lowercase()
        return clean.endsWith(".mp4") || clean.endsWith(".m4v") || clean.endsWith(".webm")
    }

    private fun resolveHlsToMp4Bytes(masterUrl: String): ByteArray? {
        val masterBody = fetchText(masterUrl) ?: return null
        val mediaPlaylistUrl = if (masterBody.contains("#EXT-X-STREAM-INF")) {
            pickH264Variant(masterUrl, masterBody) ?: return null
        } else {
            masterUrl
        }
        val mediaBody = if (mediaPlaylistUrl == masterUrl) masterBody else (fetchText(mediaPlaylistUrl) ?: return null)
        val out = ByteArrayOutputStream()
        val lines = mediaBody.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        var initAdded = false
        var pendingRange: Pair<Long, Long>? = null
        var lastOffset = 0L
        var segmentCount = 0

        for (line in lines) {
            if (line.startsWith("#EXT-X-MAP:")) {
                val mapUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1) ?: continue
                val mapRange = Regex("""BYTERANGE="([^"]+)"""").find(line)?.groupValues?.getOrNull(1)
                val resolvedMap = resolveRelativeUrl(mediaPlaylistUrl, mapUri)
                val rangeHeader = mapRange?.let { parseHlsByteRange(it, 0L) }?.let { (start, len) ->
                    lastOffset = start + len
                    "bytes=$start-${start + len - 1}"
                }
                val initBytes = fetchBytes(resolvedMap, rangeHeader) ?: return null
                out.write(initBytes)
                initAdded = true
            } else if (line.startsWith("#EXT-X-BYTERANGE:")) {
                val spec = line.removePrefix("#EXT-X-BYTERANGE:").trim()
                val parsed = parseHlsByteRange(spec, lastOffset)
                if (parsed != null) {
                    pendingRange = parsed
                    lastOffset = parsed.first + parsed.second
                }
            } else if (!line.startsWith("#")) {
                val lower = line.substringBefore('?').lowercase()
                if (!initAdded && lower.endsWith(".ts")) return null
                val segUrl = resolveRelativeUrl(mediaPlaylistUrl, line)
                val rangeHeader = pendingRange?.let { (start, len) -> "bytes=$start-${start + len - 1}" }
                pendingRange = null
                val segBytes = fetchBytes(segUrl, rangeHeader) ?: return null
                if (out.size() + segBytes.size > MAX_CANVAS_BYTES) break
                out.write(segBytes)
                segmentCount++
                if (segmentCount >= 8) break
            }
        }
        return if (initAdded && segmentCount > 0) out.toByteArray() else null
    }

    private fun pickH264Variant(masterUrl: String, masterBody: String): String? {
        data class Variant(val url: String, val bandwidth: Long, val isAvc: Boolean)
        val variants = mutableListOf<Variant>()
        val lines = masterBody.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val bw = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val codecs = Regex("""CODECS="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty().lowercase()
                val isAvc = codecs.contains("avc1") || (!codecs.contains("hvc1") && !codecs.contains("hev1"))
                val nextUri = lines.getOrNull(i + 1)?.takeIf { !it.startsWith("#") }
                if (nextUri != null) {
                    variants.add(Variant(resolveRelativeUrl(masterUrl, nextUri), bw, isAvc))
                }
                i += 2
            } else {
                i++
            }
        }
        val preferred = variants.filter { it.isAvc }.maxByOrNull { it.bandwidth }
            ?: variants.maxByOrNull { it.bandwidth }
        return preferred?.url
    }

    private fun parseHlsByteRange(spec: String, fallbackOffset: Long): Pair<Long, Long>? {
        val parts = spec.split('@')
        val len = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val start = parts.getOrNull(1)?.toLongOrNull() ?: fallbackOffset
        if (len <= 0L || start < 0L) return null
        return start to len
    }

    private fun resolveRelativeUrl(base: String, relative: String): String =
        runCatching { URI(base).resolve(relative).toString() }.getOrDefault(relative)

    private fun fetchText(url: String): String? = runCatching {
        val req = Request.Builder().url(url).build()
        Http.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            resp.body?.string()
        }
    }.getOrNull()

    private fun fetchBytes(url: String, rangeHeader: String? = null): ByteArray? = runCatching {
        val builder = Request.Builder().url(url)
        if (!rangeHeader.isNullOrBlank()) builder.header("Range", rangeHeader)
        Http.client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) return@runCatching null
            resp.body?.bytes()
        }
    }.getOrNull()

    private suspend fun extractPalette(context: Context, artworkUrl: String): List<String>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .size(96, 96)
                    .allowHardware(false)
                    .build()
                val bitmap = (SingletonImageLoader.get(context).execute(req) as? SuccessResult)
                    ?.image?.toBitmap() ?: return@runCatching null
                val palette = Palette.from(bitmap).maximumColorCount(16).generate()
                val vibrant = palette.vibrantSwatch?.rgb ?: palette.lightVibrantSwatch?.rgb ?: palette.dominantSwatch?.rgb ?: 0xFF5C3DFF.toInt()
                val darkVibrant = palette.darkVibrantSwatch?.rgb ?: darken(vibrant, 0.48f)
                val muted = palette.mutedSwatch?.rgb ?: palette.darkMutedSwatch?.rgb ?: darken(vibrant, 0.34f)
                val deep = palette.darkMutedSwatch?.rgb ?: darken(darkVibrant, 0.38f)
                listOf(toHex(vibrant), toHex(darkVibrant), toHex(muted), toHex(deep))
            }.getOrNull()
        }

    private fun darken(color: Int, factor: Float): Int {
        val r = (((color shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((color shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((color and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun toHex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    private suspend fun readPlayerSnapshot(): PlayerSnapshot? = withContext(Dispatchers.Main.immediate) {
        val p = playerProvider?.invoke() ?: return@withContext null
        if (_state.value.active && _state.value.tvAudioMode) {
            runCatching { if (p.volume != 0f) p.volume = 0f }
            runCatching { spareProvider?.invoke()?.let { sp -> if (sp.volume != 0f) sp.volume = 0f } }
        }
        val item = p.currentMediaItem ?: return@withContext null
        val song = item.toSong()
        PlayerSnapshot(
            mediaItem = item,
            trackId = item.mediaId.ifBlank { "${song.title}|${song.artist}" },
            title = song.title,
            artist = song.artist,
            artworkUrl = song.thumbnailUrl.orEmpty(),
            isExplicit = song.isExplicit == true,
            qualityBadge = currentQualityBadge(),
            playing = p.isPlaying,
            positionMs = p.currentPosition.coerceAtLeast(0L),
            durationMs = p.duration.takeIf { it > 0L } ?: 0L,
        )
    }

    private fun currentQualityBadge(): String {
        val stats = NerdStats.current.value
        val spatial = AppSettings.spatialAudio.value
        return when {
            stats?.isLossless == true -> if (stats.isHiRes) "hires" else "lossless"
            stats?.isDolbyAtmos == true || spatial -> "dolby"
            stats?.isHiQuality == true -> "hq"
            else -> ""
        }
    }

    private fun applyPhoneVolume(muted: Boolean) {
        val volume = if (muted) 0f else 1f
        runOnMain {
            runCatching { playerProvider?.invoke()?.volume = volume }
            runCatching { spareProvider?.invoke()?.volume = volume }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            scope.launch(Dispatchers.Main.immediate) { block() }
        }
    }

    private suspend fun broadcast(text: String) {
        if (sessions.isEmpty()) return
        for (session in sessions) {
            val sent = runCatching { session.send(Frame.Text(text)) }.isSuccess
            if (!sent) {
                sessions.remove(session)
                _state.update { it.copy(connectedClients = sessions.size) }
            }
        }
    }

    private suspend fun serveArtwork(call: ApplicationCall) {
        val art = currentArtworkUrl
        if (art.isBlank()) {
            call.respond(HttpStatusCode.NotFound)
            return
        }
        call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
        call.response.header(HttpHeaders.CacheControl, "no-cache")
        if (art.startsWith("http://", ignoreCase = true) || art.startsWith("https://", ignoreCase = true)) {
            val req = Request.Builder().url(art).build()
            val executed = runCatching { Http.client.newCall(req).execute() }.getOrNull()
            if (executed != null && executed.isSuccessful) {
                executed.use { resp ->
                    val ct = resp.header("Content-Type")?.let { runCatching { ContentType.parse(it) }.getOrNull() }
                        ?: ContentType.Image.JPEG
                    call.respondOutputStream(contentType = ct, status = HttpStatusCode.OK) {
                        resp.body?.byteStream()?.copyTo(this)
                    }
                }
                return
            }
            executed?.close()
        }
        val ctx = appContext ?: run {
            call.respond(HttpStatusCode.NotFound)
            return
        }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(ctx)
                    .data(art)
                    .size(1024, 1024)
                    .allowHardware(false)
                    .build()
                (SingletonImageLoader.get(ctx).execute(req) as? SuccessResult)?.image?.toBitmap()
            }.getOrNull()
        } ?: run {
            call.respond(HttpStatusCode.NotFound)
            return
        }
        call.respondOutputStream(contentType = ContentType.Image.JPEG, status = HttpStatusCode.OK) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, this)
        }
    }

    private suspend fun serveCanvas(call: ApplicationCall) {
        val range = call.request.headers[HttpHeaders.Range]
        val memBytes = cachedCanvasMp4
        if (memBytes != null) {
            val total = memBytes.size.toLong()
            val (start, end, partial) = parseRange(range, total)
            val length = (end - start + 1).coerceAtLeast(0L)
            call.response.header(HttpHeaders.AcceptRanges, "bytes")
            call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (partial) {
                call.response.header(HttpHeaders.ContentRange, "bytes $start-$end/$total")
            }
            call.response.header(HttpHeaders.ContentLength, length.toString())
            call.respondOutputStream(
                contentType = ContentType.Video.MP4,
                status = if (partial) HttpStatusCode.PartialContent else HttpStatusCode.OK,
            ) {
                write(memBytes, start.toInt(), length.toInt())
                flush()
            }
            return
        }
        val remoteUrl = cachedCanvasRemoteUrl
        if (!remoteUrl.isNullOrBlank()) {
            relayRemoteStream(call, remoteUrl, "video/mp4", range)
            return
        }
        call.respond(HttpStatusCode.NotFound)
    }

    private suspend fun serveAudio(call: ApplicationCall) {
        val snap = readPlayerSnapshot()
        if (snap == null) {
            call.respond(HttpStatusCode.NotFound)
            return
        }
        val range = call.request.headers[HttpHeaders.Range]
        val localUri = snap.mediaItem.localConfiguration?.uri
        val resolver = resolveStream
        val remote = if (resolver != null) {
            runCatching { resolver(snap.mediaItem) }.getOrNull()
        } else null

        if (remote != null) {
            relayRemoteStream(call, remote.url, remote.mimeType, range)
            return
        }
        if (localUri != null && (localUri.scheme == "file" || localUri.scheme == "content")) {
            relayLocalAudio(call, localUri, range)
            return
        }
        call.respond(HttpStatusCode.NotFound)
    }

    private suspend fun relayRemoteStream(
        call: ApplicationCall,
        url: String,
        fallbackMime: String,
        range: String?,
    ) {
        val reqBuilder = Request.Builder().url(url)
        if (!range.isNullOrBlank()) reqBuilder.header("Range", range)
        val resp = runCatching { Http.client.newCall(reqBuilder.build()).execute() }.getOrNull()
        if (resp == null || (!resp.isSuccessful && resp.code != 206)) {
            resp?.close()
            call.respond(HttpStatusCode.BadGateway)
            return
        }
        resp.use { r ->
            val status = HttpStatusCode.fromValue(r.code)
            val ct = r.header("Content-Type")?.let { runCatching { ContentType.parse(it) }.getOrNull() }
                ?: runCatching { ContentType.parse(fallbackMime) }.getOrNull()
                ?: ContentType.Audio.MPEG
            call.response.header(HttpHeaders.AcceptRanges, "bytes")
            call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
            call.response.header(HttpHeaders.CacheControl, "no-store")
            r.header("Content-Range")?.let { call.response.header(HttpHeaders.ContentRange, it) }
            r.header("Content-Length")?.let { call.response.header(HttpHeaders.ContentLength, it) }
            call.respondOutputStream(contentType = ct, status = status) {
                r.body?.byteStream()?.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        write(buffer, 0, read)
                    }
                    flush()
                }
            }
        }
    }

    private suspend fun relayLocalAudio(call: ApplicationCall, uri: Uri, range: String?) {
        val ctx = appContext ?: run {
            call.respond(HttpStatusCode.NotFound)
            return
        }
        call.response.header(HttpHeaders.AcceptRanges, "bytes")
        call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
        call.response.header(HttpHeaders.CacheControl, "no-store")
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File) ?: run {
                call.respond(HttpStatusCode.NotFound)
                return
            }
            if (!file.exists()) {
                call.respond(HttpStatusCode.NotFound)
                return
            }
            val total = file.length()
            val (start, end, partial) = parseRange(range, total)
            val length = (end - start + 1).coerceAtLeast(0L)
            if (partial) {
                call.response.header(HttpHeaders.ContentRange, "bytes $start-$end/$total")
            }
            call.response.header(HttpHeaders.ContentLength, length.toString())
            val mime = CastPlayback.mimeTypeOf(file.toUri())
            val ct = runCatching { ContentType.parse(mime) }.getOrNull() ?: ContentType.Audio.MPEG
            call.respondOutputStream(
                contentType = ct,
                status = if (partial) HttpStatusCode.PartialContent else HttpStatusCode.OK,
            ) {
                FileInputStream(file).use { input ->
                    if (start > 0L) input.skip(start)
                    var remaining = length
                    val buffer = ByteArray(16 * 1024)
                    while (remaining > 0L) {
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        write(buffer, 0, read)
                        remaining -= read
                    }
                    flush()
                }
            }
            return
        }
        val stream = runCatching { ctx.contentResolver.openInputStream(uri) }.getOrNull() ?: run {
            call.respond(HttpStatusCode.NotFound)
            return
        }
        val mime = ctx.contentResolver.getType(uri) ?: "audio/mpeg"
        val ct = runCatching { ContentType.parse(mime) }.getOrNull() ?: ContentType.Audio.MPEG
        call.respondOutputStream(contentType = ct, status = HttpStatusCode.OK) {
            stream.use { it.copyTo(this) }
        }
    }

    private fun parseRange(header: String?, total: Long): Triple<Long, Long, Boolean> {
        if (header.isNullOrBlank() || !header.startsWith("bytes=") || total <= 0L) {
            return Triple(0L, (total - 1).coerceAtLeast(0L), false)
        }
        val spec = header.removePrefix("bytes=").substringBefore(',').trim()
        val parts = spec.split('-', limit = 2)
        val start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val end = parts.getOrNull(1)?.toLongOrNull() ?: (total - 1)
        val safeStart = start.coerceIn(0L, (total - 1).coerceAtLeast(0L))
        val safeEnd = end.coerceIn(safeStart, (total - 1).coerceAtLeast(0L))
        return Triple(safeStart, safeEnd, true)
    }

    private fun buildStateJson(snap: PlayerSnapshot): String {
        val lyricsArr = JSONArray()
        for (line in cachedLyrics) {
            val obj = JSONObject()
                .put("timeMs", line.timeMs)
                .put("text", line.text)
                .put("align", if (line.alignment.name.equals("End", ignoreCase = true)) "end" else "start")
            line.background?.text?.takeIf { it.isNotBlank() }?.let { obj.put("bg", it) }
            if (line.words.isNotEmpty()) {
                val wordsArr = JSONArray()
                for (word in line.words) {
                    wordsArr.put(
                        JSONObject()
                            .put("s", word.startMs)
                            .put("e", word.endMs)
                            .put("t", word.text),
                    )
                }
                obj.put("words", wordsArr)
            }
            lyricsArr.put(obj)
        }
        val paletteArr = JSONArray()
        cachedPalette.forEach { paletteArr.put(it) }
        val artPath = if (snap.artworkUrl.isNotBlank()) {
            "/art?id=${Uri.encode(snap.trackId)}&h=${snap.artworkUrl.hashCode()}"
        } else ""
        return JSONObject()
            .put("type", "state")
            .put("trackId", snap.trackId)
            .put("title", snap.title)
            .put("artist", snap.artist)
            .put("isExplicit", snap.isExplicit)
            .put("qualityBadge", snap.qualityBadge)
            .put("durationMs", snap.durationMs)
            .put("artworkUrl", artPath)
            .put("canvasUrl", cachedCanvasUrl)
            .put("palette", paletteArr)
            .put("lyrics", lyricsArr)
            .put("lyricsOffsetMs", AppSettings.lyricsOffsetMs.value)
            .put("audioMode", if (_state.value.tvAudioMode) "tv" else "display")
            .put("playing", snap.playing)
            .put("posMs", snap.positionMs)
            .toString()
    }

    private fun buildSyncJson(snap: PlayerSnapshot): String = JSONObject()
        .put("type", "sync")
        .put("trackId", snap.trackId)
        .put("playing", snap.playing)
        .put("posMs", snap.positionMs)
        .put("durationMs", snap.durationMs)
        .put("qualityBadge", snap.qualityBadge)
        .put("lyricsOffsetMs", AppSettings.lyricsOffsetMs.value)
        .put("audioMode", if (_state.value.tvAudioMode) "tv" else "display")
        .toString()

    private fun emptyStateJson(): String = JSONObject()
        .put("type", "state")
        .put("trackId", "")
        .put("title", "")
        .put("artist", "")
        .put("isExplicit", false)
        .put("qualityBadge", "")
        .put("durationMs", 0)
        .put("artworkUrl", "")
        .put("canvasUrl", "")
        .put("palette", JSONArray(DEFAULT_PALETTE))
        .put("lyrics", JSONArray())
        .put("audioMode", "display")
        .put("playing", false)
        .put("posMs", 0)
        .toString()

    private fun emptySyncJson(): String = JSONObject()
        .put("type", "sync")
        .put("trackId", "")
        .put("playing", false)
        .put("posMs", 0)
        .put("durationMs", 0)
        .put("qualityBadge", "")
        .put("audioMode", "display")
        .toString()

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

    private data class PlayerSnapshot(
        val mediaItem: MediaItem,
        val trackId: String,
        val title: String,
        val artist: String,
        val artworkUrl: String,
        val isExplicit: Boolean,
        val qualityBadge: String,
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
    )
}

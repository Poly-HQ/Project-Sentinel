package com.music.bitchord.playback

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.music.bitchord.data.Http
import com.music.bitchord.data.canvas.CanvasArtwork
import com.music.bitchord.data.canvas.CanvasRepository
import com.music.bitchord.data.canvas.CanvasSource
import com.music.bitchord.data.lyrics.LyricAlignment
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricSyllable
import com.music.bitchord.data.lyrics.LyricWord
import com.music.bitchord.data.lyrics.LyricsRepository
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.CARD_ART_PX
import com.music.bitchord.data.model.ROW_ART_PX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Request
import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

object SongBundleCache {

    private const val DIR_NAME = "song_bundles"
    private const val META_FILE = "meta.json"
    private const val THUMB_FILE = "thumb.jpg"
    private const val LYRICS_FILE = "lyrics.json"
    private const val CANVAS_FILE = "canvas.json"
    private const val MAX_BUNDLES = 500

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val warming = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var appContext: Context? = null
    @Volatile private var rootDir: File? = null

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        rootDir = File(app.noBackupFilesDir, DIR_NAME).apply { mkdirs() }
        scope.launch { pruneIfNeeded() }
    }

    private fun dirFor(videoId: String, create: Boolean = false): File? {
        val root = rootDir ?: return null
        if (videoId.isBlank()) return null
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(videoId.toByteArray(Charsets.UTF_8))
        return File(root, encoded).also { if (create) it.mkdirs() }
    }

    fun localThumbUri(videoId: String): String? {
        val file = dirFor(videoId)?.let { File(it, THUMB_FILE) } ?: return null
        return if (file.exists() && file.length() > 0L) file.toURI().toString() else null
    }

    fun readMeta(videoId: String): Song? = runCatching {
        val file = dirFor(videoId)?.let { File(it, META_FILE) } ?: return null
        if (!file.exists()) return null
        val obj = json.parseToJsonElement(file.readText()).jsonObject
        val id = obj["videoId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: videoId
        val artists = obj["artists"]?.jsonArray?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            ArtistRef(name = name, browseId = o["browseId"]?.jsonPrimitive?.contentOrNull)
        }.orEmpty()
        Song(
            videoId = id,
            title = obj["title"]?.jsonPrimitive?.contentOrNull ?: id,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            thumbnailUrl = obj["thumbnailUrl"]?.jsonPrimitive?.contentOrNull ?: localThumbUri(id),
            durationText = obj["durationText"]?.jsonPrimitive?.contentOrNull,
            artistId = obj["artistId"]?.jsonPrimitive?.contentOrNull,
            artists = artists,
            albumId = obj["albumId"]?.jsonPrimitive?.contentOrNull,
            albumName = obj["albumName"]?.jsonPrimitive?.contentOrNull,
            isVideo = obj["isVideo"]?.jsonPrimitive?.booleanOrNull ?: false,
            isExplicit = obj["isExplicit"]?.jsonPrimitive?.booleanOrNull,
        )
    }.getOrNull()

    fun writeMeta(song: Song) {
        if (song.videoId.isBlank()) return
        runCatching {
            val dir = dirFor(song.videoId, create = true) ?: return
            val obj = buildJsonObject {
                put("videoId", song.videoId)
                put("title", song.title)
                put("artist", song.artist)
                song.thumbnailUrl?.let { put("thumbnailUrl", it) }
                song.durationText?.let { put("durationText", it) }
                song.artistId?.let { put("artistId", it) }
                song.albumId?.let { put("albumId", it) }
                song.albumName?.let { put("albumName", it) }
                put("isVideo", song.isVideo)
                song.isExplicit?.let { put("isExplicit", it) }
                if (song.artists.isNotEmpty()) {
                    put("artists", buildJsonArray {
                        song.artists.forEach { ref ->
                            add(buildJsonObject {
                                put("name", ref.name)
                                ref.browseId?.let { put("browseId", it) }
                            })
                        }
                    })
                }
            }
            File(dir, META_FILE).writeText(obj.toString())
        }
    }

    fun readCanvas(videoId: String): CanvasArtwork? = runCatching {
        val file = dirFor(videoId)?.let { File(it, CANVAS_FILE) } ?: return null
        if (!file.exists()) return null
        val obj = json.parseToJsonElement(file.readText()).jsonObject
        val url = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val source = obj["source"]?.jsonPrimitive?.contentOrNull
            ?.let { runCatching { CanvasSource.valueOf(it) }.getOrNull() }
            ?: CanvasSource.OTHER
        CanvasArtwork(
            url = url,
            fallbackUrl = obj["fallbackUrl"]?.jsonPrimitive?.contentOrNull,
            title = obj["title"]?.jsonPrimitive?.contentOrNull,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull,
            album = obj["album"]?.jsonPrimitive?.contentOrNull,
            source = source,
            portraitUrl = obj["portraitUrl"]?.jsonPrimitive?.contentOrNull,
        )
    }.getOrNull()

    fun writeCanvas(videoId: String, artwork: CanvasArtwork) {
        if (videoId.isBlank() || artwork.url.isBlank()) return
        runCatching {
            val dir = dirFor(videoId, create = true) ?: return
            val obj = buildJsonObject {
                put("url", artwork.url)
                artwork.fallbackUrl?.let { put("fallbackUrl", it) }
                artwork.portraitUrl?.let { put("portraitUrl", it) }
                artwork.title?.let { put("title", it) }
                artwork.artist?.let { put("artist", it) }
                artwork.album?.let { put("album", it) }
                put("source", artwork.source.name)
            }
            File(dir, CANVAS_FILE).writeText(obj.toString())
        }
    }

    fun readLyrics(videoId: String): LyricsRepository.Result? = runCatching {
        val file = dirFor(videoId)?.let { File(it, LYRICS_FILE) } ?: return null
        if (!file.exists()) return null
        val obj = json.parseToJsonElement(file.readText()).jsonObject
        val source = obj["source"]?.jsonPrimitive?.contentOrNull
            ?.let { runCatching { LyricsSource.valueOf(it) }.getOrNull() }
            ?: return null
        val lines = obj["lines"]?.jsonArray?.mapNotNull { decodeLine(it as? JsonObject) }.orEmpty()
        if (lines.isEmpty()) return null
        LyricsRepository.Result(source = source, lines = lines)
    }.getOrNull()

    fun writeLyrics(videoId: String, result: LyricsRepository.Result) {
        if (videoId.isBlank() || result.lines.isEmpty()) return
        runCatching {
            val dir = dirFor(videoId, create = true) ?: return
            val obj = buildJsonObject {
                put("source", result.source.name)
                put("lines", buildJsonArray {
                    result.lines.forEach { add(encodeLine(it)) }
                })
            }
            File(dir, LYRICS_FILE).writeText(obj.toString())
        }
    }

    fun warmForCachedSong(song: Song) {
        val id = song.videoId
        if (id.isBlank() || !warming.add(id)) return
        scope.launch {
            try {
                writeMeta(song)
                val ctx = appContext
                val thumbUrl = song.thumbnailUrl?.takeIf { it.isNotBlank() && it.startsWith("http") }
                if (thumbUrl != null) {
                    val thumbFile = dirFor(id, create = true)?.let { File(it, THUMB_FILE) }
                    if (thumbFile != null && (!thumbFile.exists() || thumbFile.length() == 0L)) {
                        runCatching {
                            val artUrl = thumbUrl.artworkAt(CARD_ART_PX) ?: thumbUrl
                            val req = Request.Builder().url(artUrl).build()
                            Http.client.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    resp.body?.bytes()?.takeIf { it.isNotEmpty() }?.let { bytes ->
                                        thumbFile.writeBytes(bytes)
                                    }
                                }
                            }
                        }
                    }
                    if (ctx != null) {
                        val loader = SingletonImageLoader.get(ctx)
                        runCatching {
                            loader.execute(
                                ImageRequest.Builder(ctx)
                                    .data(thumbUrl.artworkAt(ROW_ART_PX))
                                    .size(ROW_ART_PX)
                                    .build(),
                            )
                        }
                        runCatching {
                            loader.execute(
                                ImageRequest.Builder(ctx)
                                    .data(thumbUrl.artworkAt(CARD_ART_PX))
                                    .size(CARD_ART_PX)
                                    .build(),
                            )
                        }
                    }
                }
                if (AppSettings.syncedLyrics.value &&
                    song.title.isNotBlank() &&
                    dirFor(id)?.let { File(it, LYRICS_FILE).exists() } != true
                ) {
                    val sources = AppSettings.lyricsSources.value
                    if (sources.isNotEmpty()) {
                        runCatching {
                            LyricsRepository.lyrics(
                                videoId = id,
                                title = song.title,
                                artist = song.artist,
                                durationMs = song.durationMillis(),
                                album = song.albumName,
                                sources = sources,
                                order = AppSettings.lyricsSourceOrder.value,
                                prioritizeSyllableSync = AppSettings.prioritizeSyllableSync.value,
                            )?.let { writeLyrics(id, it) }
                        }
                    }
                }
                if (AppSettings.animatedCanvas.value &&
                    dirFor(id)?.let { File(it, CANVAS_FILE).exists() } != true
                ) {
                    runCatching { CanvasRepository.canvasFor(song) }
                }
            } finally {
                warming.remove(id)
            }
        }
    }

    fun remove(videoId: String) {
        warming.remove(videoId)
        runCatching { dirFor(videoId)?.deleteRecursively() }
    }

    fun clear() {
        warming.clear()
        runCatching {
            rootDir?.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    private fun pruneIfNeeded() {
        runCatching {
            val dirs = rootDir?.listFiles()?.filter { it.isDirectory } ?: return
            if (dirs.size <= MAX_BUNDLES) return
            dirs.sortedBy { it.lastModified() }
                .take(dirs.size - MAX_BUNDLES)
                .forEach { it.deleteRecursively() }
        }
    }

    private fun encodeLine(line: LyricLine): JsonObject = buildJsonObject {
        put("t", line.timeMs)
        put("x", line.text)
        line.sungUntilMs?.let { put("u", it) }
        if (line.alignment == LyricAlignment.End) put("a", 1)
        if (line.words.isNotEmpty()) {
            put("w", buildJsonArray {
                line.words.forEach { word ->
                    add(buildJsonObject {
                        put("s", word.startMs)
                        put("e", word.endMs)
                        put("x", word.text)
                        if (word.syllables.isNotEmpty()) {
                            put("y", buildJsonArray {
                                word.syllables.forEach { syl ->
                                    add(buildJsonObject {
                                        put("s", syl.startMs)
                                        put("e", syl.endMs)
                                        put("a", syl.startChar)
                                        put("b", syl.endChar)
                                    })
                                }
                            })
                        }
                    })
                }
            })
        }
        line.background?.let { put("b", encodeLine(it)) }
    }

    private fun decodeLine(obj: JsonObject?): LyricLine? {
        if (obj == null) return null
        val timeMs = obj["t"]?.jsonPrimitive?.longOrNull ?: return null
        val text = obj["x"]?.jsonPrimitive?.contentOrNull ?: ""
        val sungUntilMs = obj["u"]?.jsonPrimitive?.longOrNull
        val alignment = if (obj["a"]?.jsonPrimitive?.intOrNull == 1) LyricAlignment.End else LyricAlignment.Start
        val words = obj["w"]?.jsonArray?.mapNotNull { el ->
            val w = el as? JsonObject ?: return@mapNotNull null
            val ws = w["s"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val we = w["e"]?.jsonPrimitive?.longOrNull ?: ws
            val wt = w["x"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val syls = (w["y"] as? JsonArray)?.mapNotNull { se ->
                val s = se as? JsonObject ?: return@mapNotNull null
                val ss = s["s"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val sea = s["e"]?.jsonPrimitive?.longOrNull ?: ss
                val sa = s["a"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val sb = s["b"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                LyricSyllable(ss, sea, sa, sb)
            }.orEmpty()
            LyricWord(ws, we, wt, syls)
        }.orEmpty()
        val bg = decodeLine(obj["b"] as? JsonObject)
        return LyricLine(
            timeMs = timeMs,
            text = text,
            words = words,
            sungUntilMs = sungUntilMs,
            background = bg,
            alignment = alignment,
        )
    }
}

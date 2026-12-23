package com.music.bitchord.data

import com.music.bitchord.data.lyrics.Genius
import com.music.bitchord.data.model.BrowseItem
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.data.spotify.SpotifyImportTrack
import com.music.bitchord.data.spotify.SpotifyImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

object SearchLinkResolver {

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client by lazy {
        Http.client.newBuilder()
            .followRedirects(true)
            .followSslRedirects(true)
            .callTimeout(6, TimeUnit.SECONDS)
            .connectTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private val SPOTIFY_ID = Regex("""[A-Za-z0-9]{22}""")
    private val YOUTUBE_VIDEO_ID = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val LYRICS_PREFIX = Regex("""^(?:lyrics?|lyric)\s*[:\-]\s*""", RegexOption.IGNORE_CASE)
    private val KNOWN_BARE_HOSTS = Regex(
        """^(?:open\.spotify\.com|play\.spotify\.com|spotify\.link|spoti\.fi|music\.youtube\.com|(?:www\.|m\.)?youtube\.com|youtu\.be|music\.apple\.com|(?:www\.|m\.)?soundcloud\.com|(?:www\.)?deezer\.com|(?:www\.|listen\.)?tidal\.com)/.+""",
        RegexOption.IGNORE_CASE,
    )
    private val TITLE_SUFFIX_CLEANUP = Regex(
        """\s*(?:\|\s*Spotify|-\s*song and lyrics by.*|-\s*YouTube(?:\s+Music)?|\s+on\s+Apple\s+Music|\|\s*SoundCloud|\|\s*Deezer|\|\s*TIDAL)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    fun isLink(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        return lower.startsWith("https://") ||
            lower.startsWith("http://") ||
            lower.startsWith("spotify:") ||
            KNOWN_BARE_HOSTS.matches(trimmed)
    }

    fun isExplicitLyricsQuery(input: String): Boolean {
        val trimmed = input.trim()
        if (LYRICS_PREFIX.containsMatchIn(trimmed)) return true
        return trimmed.length >= 8 && trimmed.startsWith("\"") && trimmed.endsWith("\"")
    }

    fun stripLyricsQuerySyntax(input: String): String =
        input.trim()
            .replace(LYRICS_PREFIX, "")
            .trim()
            .removePrefix("\"")
            .removeSuffix("\"")
            .trim()

    fun looksLikeLyricsPhrase(input: String): Boolean {
        val trimmed = input.trim()
        if (isLink(trimmed)) return false
        if (isExplicitLyricsQuery(trimmed)) return true
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.size >= 4 && trimmed.length >= 16
    }

    suspend fun resolve(rawInput: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        parseSpotifyUri(trimmed)?.let { (kind, id) ->
            return@withContext resolveSpotifyEntity(kind, id)
        }

        val normalizedUrl = if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val uri = runCatching { URI(normalizedUrl) }.getOrNull() ?: return@withContext emptyList()
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()

        val finalUri = if (host == "spotify.link" || host == "spoti.fi" || host == "link.tospotify.com") {
            followRedirect(normalizedUrl) ?: uri
        } else {
            uri
        }
        val finalHost = finalUri.host?.lowercase(Locale.ROOT).orEmpty()

        when {
            isYouTubeHost(finalHost) -> resolveYouTubeUri(finalUri)
            isSpotifyHost(finalHost) -> resolveSpotifyUri(finalUri)
            else -> resolveGenericMusicUrl(finalUri.toString())
        }
    }

    suspend fun searchByLyrics(rawQuery: String, limit: Int = 6): List<SearchResult> = coroutineScope {
        val clean = stripLyricsQuerySyntax(rawQuery)
        if (clean.length < 3) return@coroutineScope emptyList()

        val geniusDeferred = async(Dispatchers.IO) {
            withTimeoutOrNull(2_800L) {
                Genius.searchByLyrics(clean, limit = limit)
            }.orEmpty()
        }
        val ytDeferred = async(Dispatchers.IO) {
            withTimeoutOrNull(3_000L) {
                YtMusicRepository.search("$clean lyrics", SearchFilter.SONGS).getOrDefault(emptyList())
            }.orEmpty()
        }

        val geniusHits = geniusDeferred.await()
        val matchedSongs = geniusHits.take(5).map { hit ->
            async(Dispatchers.IO) {
                withTimeoutOrNull(2_400L) {
                    val searchText = listOf(hit.title, hit.artist).filter { it.isNotBlank() }.joinToString(" ")
                    val candidates = YtMusicRepository.search(searchText, SearchFilter.SONGS)
                        .getOrNull()
                        ?.filterIsInstance<SearchResult.Track>()
                        ?.map { it.song }
                        .orEmpty()
                    TrackMatcher.best(
                        candidates,
                        TrackMatcher.Target(title = hit.title, artist = hit.artist),
                    ) ?: candidates.firstOrNull()
                }
            }
        }.awaitAll().filterNotNull()

        val ytRows = ytDeferred.await()
        val seen = HashSet<String>()
        buildList {
            matchedSongs.forEachIndexed { index, song ->
                if (seen.add("v:${song.videoId}")) {
                    add(if (index == 0) SearchResult.TopTrack(song) else SearchResult.Track(song))
                }
            }
            ytRows.forEach { row ->
                val key = when (row) {
                    is SearchResult.TopTrack -> "v:${row.song.videoId}"
                    is SearchResult.TopBrowse -> "b:${row.item.browseId}"
                    is SearchResult.Track -> "v:${row.song.videoId}"
                    is SearchResult.Browse -> "b:${row.item.browseId}"
                }
                if (seen.add(key)) {
                    add(if (row is SearchResult.TopTrack && isNotEmpty()) SearchResult.Track(row.song) else row)
                }
            }
        }
    }

    private fun isYouTubeHost(host: String): Boolean =
        host == "youtu.be" ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com")

    private fun isSpotifyHost(host: String): Boolean =
        host == "spotify.com" || host.endsWith(".spotify.com")

    private fun parseSpotifyUri(input: String): Pair<String, String>? {
        if (!input.startsWith("spotify:", ignoreCase = true)) return null
        val parts = input.split(":")
        if (parts.size < 3) return null
        val kind = parts[1].lowercase(Locale.ROOT)
        val id = parts[2].substringBefore("?").substringBefore("/")
        if (kind !in setOf("track", "album", "artist", "playlist") || !SPOTIFY_ID.matches(id)) return null
        return kind to id
    }

    private fun followRedirect(url: String): URI? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            URI(response.request.url.toString())
        }
    }.getOrNull()

    private suspend fun resolveYouTubeUri(uri: URI): List<SearchResult> {
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val queryParams = parseQueryParams(uri.rawQuery)

        val videoId = when {
            host == "youtu.be" -> segments.firstOrNull()
            !queryParams["v"].isNullOrBlank() -> queryParams["v"]
            segments.size >= 2 && segments[0] in setOf("shorts", "embed", "live", "v") -> segments[1]
            else -> null
        }?.takeIf { YOUTUBE_VIDEO_ID.matches(it) }

        if (videoId != null) {
            return resolveYouTubeVideo(videoId)
        }

        val listId = queryParams["list"]?.takeIf { it.isNotBlank() }
        if (listId != null) {
            val browseId = if (listId.startsWith("VL") || listId.startsWith("MPRE") || listId.startsWith("OLAK")) {
                listId
            } else {
                "VL$listId"
            }
            return resolveYouTubeBrowse(browseId, BrowseType.PLAYLIST)
        }

        if (segments.size >= 2 && segments[0] == "browse") {
            val browseId = segments[1]
            val type = when {
                browseId.startsWith("UC") -> BrowseType.ARTIST
                browseId.startsWith("MPRE") -> BrowseType.ALBUM
                else -> BrowseType.PLAYLIST
            }
            return resolveYouTubeBrowse(browseId, type)
        }

        if (segments.size >= 2 && segments[0] == "channel") {
            return resolveYouTubeBrowse(segments[1], BrowseType.ARTIST)
        }

        val handle = segments.firstOrNull { it.startsWith("@") }?.removePrefix("@")
        if (!handle.isNullOrBlank()) {
            return YtMusicRepository.search(handle, SearchFilter.ALL).getOrDefault(emptyList())
        }

        return resolveGenericMusicUrl(uri.toString())
    }

    private suspend fun resolveYouTubeVideo(videoId: String): List<SearchResult> {
        val linked = YtMusicRepository.trackLinks(videoId).getOrNull()
        if (linked != null) {
            val extras = YtMusicRepository.search(
                listOf(linked.title, linked.artist).filter { it.isNotBlank() }.joinToString(" "),
                SearchFilter.SONGS,
            ).getOrDefault(emptyList())
                .filterIsInstance<SearchResult.Track>()
                .filter { it.song.videoId != linked.videoId }
                .take(8)
            return listOf(SearchResult.TopTrack(linked)) + extras
        }

        val oembedTitle = fetchYouTubeOEmbed(videoId)
        if (oembedTitle != null) {
            val (title, author) = oembedTitle
            val directSong = Song(
                videoId = videoId,
                title = title,
                artist = author,
                thumbnailUrl = "https://img.youtube.com/vi/$videoId/hqdefault.jpg",
            )
            val searchRows = YtMusicRepository.search("$title $author".trim(), SearchFilter.SONGS)
                .getOrDefault(emptyList())
                .filterIsInstance<SearchResult.Track>()
                .filter { it.song.videoId != videoId }
                .take(8)
            return listOf(SearchResult.TopTrack(directSong)) + searchRows
        }

        return YtMusicRepository.search(videoId, SearchFilter.ALL).getOrDefault(emptyList())
    }

    private suspend fun resolveYouTubeBrowse(browseId: String, fallbackType: BrowseType): List<SearchResult> {
        val page = YtMusicRepository.browseSongs(browseId).getOrNull()
        if (page != null) {
            val header = page.header
            val browseItem = BrowseItem(
                browseId = browseId,
                title = header?.title?.takeIf { it.isNotBlank() } ?: page.songs.firstOrNull()?.albumName ?: browseId,
                subtitle = header?.subtitle.orEmpty(),
                thumbnailUrl = header?.thumbnailUrl ?: page.songs.firstOrNull()?.thumbnailUrl,
                type = fallbackType,
                isVerified = fallbackType == BrowseType.ARTIST,
            )
            return listOf(SearchResult.Browse(browseItem)) + page.songs.map { SearchResult.Track(it) }
        }
        return emptyList()
    }

    private suspend fun resolveSpotifyUri(uri: URI): List<SearchResult> {
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val supported = setOf("track", "album", "artist", "playlist")
        val kindIndex = segments.indexOfFirst { it.lowercase(Locale.ROOT) in supported }
        if (kindIndex == -1 || kindIndex + 1 >= segments.size) {
            return resolveGenericMusicUrl(uri.toString())
        }
        val kind = segments[kindIndex].lowercase(Locale.ROOT)
        val id = segments[kindIndex + 1].substringBefore("?")
        if (!SPOTIFY_ID.matches(id)) return resolveGenericMusicUrl(uri.toString())
        return resolveSpotifyEntity(kind, id)
    }

    private suspend fun resolveSpotifyEntity(kind: String, id: String): List<SearchResult> {
        if (kind == "playlist") {
            val (_, tracks) = runCatching { SpotifyImporter.fetchPlaylistTracks(id) }.getOrNull()
                ?: return emptyList()
            val (songs, _) = SpotifyImporter.resolveToSongs(tracks.take(15)) { _, _ -> }
            return songs.mapIndexed { index, song ->
                if (index == 0) SearchResult.TopTrack(song) else SearchResult.Track(song)
            }
        }

        val meta = fetchSpotifyEmbedMeta(kind, id) ?: fetchSpotifyOEmbed(kind, id) ?: return emptyList()
        val query = listOf(meta.title, meta.artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return emptyList()

        return when (kind) {
            "track" -> {
                val results = YtMusicRepository.search(query, SearchFilter.SONGS).getOrDefault(emptyList())
                val candidates = results.filterIsInstance<SearchResult.Track>().map { it.song }
                val best = TrackMatcher.best(
                    candidates,
                    TrackMatcher.Target(title = meta.title, artist = meta.artist),
                ) ?: candidates.firstOrNull()
                if (best != null) {
                    listOf(SearchResult.TopTrack(best)) +
                        candidates.filter { it.videoId != best.videoId }.map { SearchResult.Track(it) }
                } else {
                    results
                }
            }
            "album" -> coroutineScope {
                val albumSearch = async(Dispatchers.IO) {
                    YtMusicRepository.search(query, SearchFilter.ALBUMS).getOrDefault(emptyList())
                }
                val trackSearch = async(Dispatchers.IO) {
                    if (meta.tracks.isNotEmpty()) {
                        SpotifyImporter.resolveToSongs(meta.tracks.take(12)) { _, _ -> }.first
                            .map { SearchResult.Track(it) }
                    } else {
                        YtMusicRepository.search(query, SearchFilter.SONGS).getOrDefault(emptyList())
                    }
                }
                val seen = HashSet<String>()
                (albumSearch.await().take(3) + trackSearch.await()).filter { row ->
                    val key = when (row) {
                        is SearchResult.TopTrack -> "v:${row.song.videoId}"
                        is SearchResult.TopBrowse -> "b:${row.item.browseId}"
                        is SearchResult.Track -> "v:${row.song.videoId}"
                        is SearchResult.Browse -> "b:${row.item.browseId}"
                    }
                    seen.add(key)
                }
            }
            "artist" -> YtMusicRepository.search(meta.title, SearchFilter.ALL).getOrDefault(emptyList())
            else -> YtMusicRepository.search(query, SearchFilter.ALL).getOrDefault(emptyList())
        }
    }

    private data class SpotifyMeta(
        val title: String,
        val artist: String,
        val tracks: List<SpotifyImportTrack> = emptyList(),
    )

    private fun fetchSpotifyEmbedMeta(kind: String, id: String): SpotifyMeta? = runCatching {
        val request = Request.Builder()
            .url("https://open.spotify.com/embed/$kind/$id")
            .header("User-Agent", USER_AGENT)
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            response.body?.string().orEmpty()
        }
        val scriptMatch = Regex(
            """<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(html) ?: return@runCatching null
        val root = json.parseToJsonElement(scriptMatch.groupValues[1]).jsonObject
        val props = root["props"]?.jsonObject?.get("pageProps")?.jsonObject
        val entity = props?.get("state")?.jsonObject?.get("data")?.jsonObject?.get("entity")?.jsonObject
            ?: props?.get("entity")?.jsonObject
            ?: return@runCatching null
        val title = entity["name"]?.jsonPrimitive?.content
            ?: entity["title"]?.jsonPrimitive?.content
            ?: return@runCatching null
        val artist = entity["artists"]?.jsonArray?.mapNotNull {
            it.jsonObject["name"]?.jsonPrimitive?.content
        }?.joinToString(", ")
            ?: entity["subtitle"]?.jsonPrimitive?.content
            ?: ""
        val tracks = entity["trackList"]?.jsonArray.orEmpty().mapNotNull { el ->
            val obj = el.jsonObject
            val t = obj["title"]?.jsonPrimitive?.content ?: obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val a = obj["subtitle"]?.jsonPrimitive?.content ?: artist
            SpotifyImportTrack(t.trim(), a.trim())
        }
        SpotifyMeta(title = title.trim(), artist = artist.trim(), tracks = tracks)
    }.getOrNull()

    private fun fetchSpotifyOEmbed(kind: String, id: String): SpotifyMeta? = runCatching {
        val encoded = URLEncoder.encode("https://open.spotify.com/$kind/$id", "UTF-8")
        val request = Request.Builder()
            .url("https://open.spotify.com/oembed?url=$encoded")
            .header("User-Agent", USER_AGENT)
            .build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            response.body?.string().orEmpty()
        }
        val obj = json.parseToJsonElement(body).jsonObject
        val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (title.isBlank()) return@runCatching null
        val artist = obj["author_name"]?.jsonPrimitive?.content?.trim().orEmpty()
        SpotifyMeta(title = title, artist = artist)
    }.getOrNull()

    private fun fetchYouTubeOEmbed(videoId: String): Pair<String, String>? = runCatching {
        val encoded = URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")
        val request = Request.Builder()
            .url("https://www.youtube.com/oembed?url=$encoded&format=json")
            .header("User-Agent", USER_AGENT)
            .build()
        val body = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            response.body?.string().orEmpty()
        }
        val obj = json.parseToJsonElement(body).jsonObject
        val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (title.isBlank()) return@runCatching null
        val author = obj["author_name"]?.jsonPrimitive?.content?.trim().orEmpty()
            .removeSuffix(" - Topic")
            .trim()
        title to author
    }.getOrNull()

    private suspend fun resolveGenericMusicUrl(url: String): List<SearchResult> {
        val extractedQuery = runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            val html = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                response.body?.string()?.take(65_536).orEmpty()
            }
            if (html.isBlank()) return@runCatching null
            val doc = Jsoup.parse(html)
            val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
            val pageTitle = doc.title().trim()
            val rawTitle = ogTitle.ifBlank { pageTitle }
            val cleaned = rawTitle.replace(TITLE_SUFFIX_CLEANUP, "").trim()
            val artist = doc.selectFirst("meta[name=music:musician_description]")?.attr("content")?.trim()
                ?: doc.selectFirst("meta[property=music:musician]")?.attr("content")?.trim()
                ?: ""
            val cleanArtist = if (artist.startsWith("http")) "" else artist
            listOf(cleaned, cleanArtist).filter { it.isNotBlank() }.joinToString(" ").trim()
        }.getOrNull()
        if (extractedQuery.isNullOrBlank()) return emptyList()
        return YtMusicRepository.search(extractedQuery, SearchFilter.ALL).getOrDefault(emptyList())
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val key = pair.substring(0, eq)
            val value = runCatching {
                URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            }.getOrDefault(pair.substring(eq + 1))
            key to value
        }.toMap()
    }
}

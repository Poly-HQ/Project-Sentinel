package com.music.bitchord.data.canvas

import com.music.bitchord.data.settings.AppSettings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl

object SpotifyPublicCanvas {

    private const val PATHFINDER_URL = "https://api-partner.spotify.com/pathfinder/v1/query"
    private const val PATHFINDER_SEARCH_HASH =
        "bc1ca2fcd0ba1013a0fc88e6cc4f190af501851e3dafd3e1ef85840297694428"
    private const val CANVAS_DOWNLOADER_URL = "https://www.canvasdownloader.com/canvas"
    private val CANVAS_MP4_REGEX = Regex("""https://canvaz\.scdn\.co/[^"'\s<]+\.cnvs\.mp4""")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private data class TrackHit(val id: String, val title: String, val artist: String, val album: String?)

    suspend fun search(title: String, artist: String, album: String?): CanvasArtwork? {
        if (AppSettings.disableSpotifyCanvas.value) return null
        val (token, clientId) = SpotifyToken.anonymousToken() ?: return null
        val clientToken = SpotifyToken.anonymousClientToken(clientId) ?: return null
        val primaryArtist = splitArtists(artist).firstOrNull() ?: artist
        val query = listOfNotNull(title, primaryArtist).joinToString(" ")
        val hits = searchTracks(query, token, clientToken)
        val wantTitle = title.normalizeForMatch()
        val match = hits.firstOrNull { hit ->
            val hitTitle = hit.title.normalizeForMatch()
            val titleOk = hitTitle == wantTitle || hitTitle.contains(wantTitle) || wantTitle.contains(hitTitle)
            val artistOk = splitArtists(hit.artist).any { it == primaryArtist.normalizeForMatch() }
            titleOk && artistOk
        } ?: return null
        val mp4Url = fetchCanvasMp4(match.id) ?: return null
        return CanvasArtwork(
            url = mp4Url,
            title = match.title,
            artist = match.artist,
            album = match.album ?: album,
            source = CanvasSource.SPOTIFY,
        )
    }

    suspend fun searchAlbum(album: String, artist: String): CanvasArtwork? {
        if (AppSettings.disableSpotifyCanvas.value) return null
        val (token, clientId) = SpotifyToken.anonymousToken() ?: return null
        val clientToken = SpotifyToken.anonymousClientToken(clientId) ?: return null
        val primaryArtist = splitArtists(artist).firstOrNull() ?: artist
        val hits = searchTracks("$album $primaryArtist", token, clientToken)
        val wantAlbum = album.normalizeForMatch()
        val match = hits.firstOrNull { hit ->
            val hitAlbum = hit.album?.normalizeForMatch().orEmpty()
            val albumOk = hitAlbum.isNotBlank() && (hitAlbum == wantAlbum || hitAlbum.contains(wantAlbum))
            val artistOk = splitArtists(hit.artist).any { it == primaryArtist.normalizeForMatch() }
            albumOk && artistOk
        } ?: return null
        val mp4Url = fetchCanvasMp4(match.id) ?: return null
        return CanvasArtwork(
            url = mp4Url,
            title = match.album ?: album,
            artist = match.artist,
            album = match.album ?: album,
            source = CanvasSource.SPOTIFY,
        )
    }

    private fun searchTracks(query: String, token: String, clientToken: String): List<TrackHit> {
        val variables = buildJsonObject {
            put("searchTerm", query)
            put("offset", 0)
            put("limit", 5)
            put("numberOfTopResults", 5)
            put("includeAudiobooks", false)
            put("includePreReleases", false)
        }.toString()
        val extensions = buildJsonObject {
            putJsonObject("persistedQuery") {
                put("version", 1)
                put("sha256Hash", PATHFINDER_SEARCH_HASH)
            }
        }.toString()
        val url = PATHFINDER_URL.toHttpUrl().newBuilder()
            .addQueryParameter("operationName", "searchTracks")
            .addQueryParameter("variables", variables)
            .addQueryParameter("extensions", extensions)
            .build()
            .toString()
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "Client-Token" to clientToken,
            "App-platform" to "WebPlayer",
            "Accept" to "application/json",
            "User-Agent" to CANVAS_UA,
        )
        val body = canvasGet(url, headers) ?: return emptyList()
        val items = runCatching {
            json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                ?.get("searchV2")?.jsonObject
                ?.get("tracksV2")?.jsonObject
                ?.get("items")?.jsonArray
        }.getOrNull() ?: return emptyList()
        return items.mapNotNull { entry ->
            val data = (entry as? JsonObject)
                ?.get("item")?.jsonObject
                ?.get("data")?.jsonObject
                ?: return@mapNotNull null
            val id = data["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val name = data["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val artists = data["artists"]?.jsonObject
                ?.get("items")?.jsonArray
                ?.mapNotNull { it.jsonObject["profile"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull }
                ?.joinToString(", ")
                .orEmpty()
            val albumName = data["albumOfTrack"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
            TrackHit(id = id, title = name, artist = artists, album = albumName)
        }
    }

    private fun fetchCanvasMp4(trackId: String): String? {
        val url = CANVAS_DOWNLOADER_URL.toHttpUrl().newBuilder()
            .addQueryParameter("link", "https://open.spotify.com/track/$trackId")
            .build()
            .toString()
        val html = canvasGet(url, mapOf("User-Agent" to CANVAS_UA)) ?: return null
        return CANVAS_MP4_REGEX.find(html)?.value
    }
}

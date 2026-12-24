package com.music.bitchord.data.canvas

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl

object AppleMusicWebCanvas {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mvodRegex = Regex("""https://mvod\.itunes\.apple\.com/[^"'\\<\s]+\.m3u8""")
    private val ambientTagRegex = Regex("""<amp-ambient-video[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val appleAlbumLinkRegex = Regex("""href="(https://music\.apple\.com/[a-z]{2}/album/([^/"?]+)/\d+)"""", RegexOption.IGNORE_CASE)
    private val editionSuffixRegex = Regex("""\b(?:deluxe|remastered|expanded|explicit|single|ep|anniversary|edition|version)\b""", RegexOption.IGNORE_CASE)

    fun search(title: String, artist: String, album: String?): CanvasArtwork? {
        val primaryArtist = splitArtists(artist).firstOrNull() ?: artist
        val coreTitle = title.stripTitleNoiseForMatch()
        val terms = buildList {
            if (!album.isNullOrBlank()) add("$primaryArtist $title $album")
            add("$primaryArtist $coreTitle")
        }.distinct()
        for (term in terms) {
            searchItunes(term, title, artist)?.let { return it }
        }
        return searchAppleMusicHtml(terms.first(), album?.takeIf { it.isNotBlank() } ?: coreTitle, artist, title)
    }

    private fun searchItunes(term: String, title: String, artist: String): CanvasArtwork? {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "8")
            .addQueryParameter("country", "us")
            .build()
            .toString()
        val body = canvasGet(url, mapOf("User-Agent" to CANVAS_UA)) ?: return null
        val results = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArray }
            .getOrNull() ?: return null
        val checkedAlbums = HashSet<String>()
        for (item in results) {
            val obj = item as? JsonObject ?: continue
            val hitTitle = obj["trackName"]?.jsonPrimitive?.contentOrNull ?: continue
            val hitArtist = obj["artistName"]?.jsonPrimitive?.contentOrNull ?: continue
            val hitAlbum = obj["collectionName"]?.jsonPrimitive?.contentOrNull
            val albumUrl = obj["collectionViewUrl"]?.jsonPrimitive?.contentOrNull?.substringBefore('?') ?: continue
            if (!checkedAlbums.add(albumUrl)) continue
            if (!titlesMatch(hitTitle, title) || !artistsMatch(hitArtist, artist)) continue
            extractFromAlbumPage(albumUrl, hitTitle, hitArtist, hitAlbum)?.let { return it }
            if (checkedAlbums.size >= 3) break
        }
        return null
    }

    fun searchAlbum(album: String, artist: String): CanvasArtwork? {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", "$artist $album")
            .addQueryParameter("entity", "album")
            .addQueryParameter("limit", "6")
            .addQueryParameter("country", "us")
            .build()
            .toString()
        val body = canvasGet(url, mapOf("User-Agent" to CANVAS_UA)) ?: return null
        val results = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArray }
            .getOrNull() ?: return null
        val wantAlbum = album.normalizeForMatch()
        val primaryArtist = splitArtists(artist).firstOrNull() ?: return null
        for (item in results) {
            val obj = item as? JsonObject ?: continue
            val hitAlbum = obj["collectionName"]?.jsonPrimitive?.contentOrNull ?: continue
            val hitArtist = obj["artistName"]?.jsonPrimitive?.contentOrNull ?: continue
            val albumUrl = obj["collectionViewUrl"]?.jsonPrimitive?.contentOrNull?.substringBefore('?') ?: continue
            if (hitAlbum.normalizeForMatch() != wantAlbum && !hitAlbum.normalizeForMatch().contains(wantAlbum)) continue
            if (splitArtists(hitArtist).none { it == primaryArtist }) continue
            extractFromAlbumPage(albumUrl, hitAlbum, hitArtist, hitAlbum)?.let { return it }
            break
        }
        return searchAppleMusicHtml("$artist $album", album, artist, album)
    }

    private fun searchAppleMusicHtml(
        term: String,
        wantAlbum: String,
        artist: String,
        title: String,
    ): CanvasArtwork? {
        val url = "https://music.apple.com/us/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .build()
            .toString()
        val html = canvasGet(
            url,
            mapOf(
                "User-Agent" to CANVAS_UA,
                "Accept-Language" to "en-US,en;q=0.9",
            ),
        ) ?: return null
        val targetBase = wantAlbum.replace(editionSuffixRegex, " ").normalizeForMatch()
        if (targetBase.isBlank()) return null
        var editionFallback: String? = null
        var exactMatch: String? = null
        for (match in appleAlbumLinkRegex.findAll(html)) {
            val foundUrl = match.groupValues[1]
            val slug = runCatching { java.net.URLDecoder.decode(match.groupValues[2], "UTF-8") }
                .getOrDefault(match.groupValues[2])
                .replace('-', ' ')
            val slugNorm = slug.normalizeForMatch()
            val slugBase = slug.replace(editionSuffixRegex, " ").normalizeForMatch()
            if (slugNorm == targetBase || slugBase == targetBase) {
                exactMatch = foundUrl
                break
            }
            if (editionFallback == null && (slugNorm.contains(targetBase) || targetBase.contains(slugBase))) {
                editionFallback = foundUrl
            }
        }
        val albumUrl = exactMatch ?: editionFallback ?: return null
        return extractFromAlbumPage(albumUrl, title, artist, wantAlbum)
    }

    private fun extractFromAlbumPage(
        albumUrl: String,
        title: String,
        artist: String,
        album: String?,
    ): CanvasArtwork? {
        val html = canvasGet(albumUrl, mapOf("User-Agent" to CANVAS_UA))
        if (html != null) {
            extractFromSerializedJson(html, title, artist, album)?.let { return it }
            val ambientUrl = ambientTagRegex.find(html)?.groupValues?.getOrNull(1)
            if (!ambientUrl.isNullOrBlank()) {
                return CanvasArtwork(
                    url = ambientUrl,
                    title = title,
                    artist = artist,
                    album = album,
                    source = CanvasSource.APPLE,
                )
            }
            val mvod = mvodRegex.find(html)?.value
            if (!mvod.isNullOrBlank()) {
                return CanvasArtwork(
                    url = mvod,
                    title = title,
                    artist = artist,
                    album = album,
                    source = CanvasSource.APPLE,
                )
            }
        }
        return M8tecAppleCanvas.fetchByAppleUrl(albumUrl, title = title, artist = artist, album = album)
    }

    private fun extractFromSerializedJson(
        html: String,
        title: String,
        artist: String,
        album: String?,
    ): CanvasArtwork? {
        val marker = html.indexOf("id=\"serialized-server-data\"")
        if (marker < 0) return null
        val start = html.indexOf('>', marker) + 1
        val end = html.indexOf("</script>", start)
        if (start <= 0 || end < 0) return null
        val root = runCatching { json.parseToJsonElement(html.substring(start, end)) }.getOrNull() ?: return null
        val videoObj = findEditorialVideo(root) ?: return null
        val square = videoUrlFor(videoObj, "motionDetailSquare")
            ?: videoUrlFor(videoObj, "motionSquareVideo1x1")
            ?: videoUrlFor(videoObj, "motionDetailRaw")
        val tall = videoUrlFor(videoObj, "motionDetailTall")
            ?: videoUrlFor(videoObj, "motionTallVideo3x4")
        val primary = square ?: tall ?: return null
        val fallback = if (primary == square) tall else square
        return CanvasArtwork(
            url = primary,
            fallbackUrl = fallback,
            title = title,
            artist = artist,
            album = album,
            source = CanvasSource.APPLE,
            portraitUrl = tall,
        )
    }

    private fun findEditorialVideo(element: JsonElement): JsonObject? {
        when (element) {
            is JsonObject -> {
                val direct = element["editorialVideo"] as? JsonObject
                if (direct != null && (direct.containsKey("motionDetailSquare") ||
                        direct.containsKey("motionSquareVideo1x1") ||
                        direct.containsKey("motionDetailTall") ||
                        direct.containsKey("motionTallVideo3x4"))
                ) {
                    return direct
                }
                for ((_, value) in element) {
                    findEditorialVideo(value)?.let { return it }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findEditorialVideo(item)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    private fun videoUrlFor(editorial: JsonObject, key: String): String? =
        (editorial[key] as? JsonObject)?.get("video")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}

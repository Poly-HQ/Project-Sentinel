package com.music.bitchord.data.canvas

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl

object BoiduArtworkCanvas {

    private const val ENDPOINT = "https://artwork.boidu.dev/"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun search(title: String, artist: String, album: String?): CanvasArtwork? {
        val builder = ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("s", title)
            .addQueryParameter("a", artist)
        if (!album.isNullOrBlank()) {
            builder.addQueryParameter("al", album)
        }
        return fetch(builder.build().toString(), fallbackTitle = title, fallbackArtist = artist, fallbackAlbum = album)
    }

    fun searchAlbum(album: String, artist: String): CanvasArtwork? {
        val url = ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("al", album)
            .addQueryParameter("a", artist)
            .build()
            .toString()
        return fetch(url, fallbackTitle = album, fallbackArtist = artist, fallbackAlbum = album)
    }

    private fun fetch(
        url: String,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackAlbum: String?,
    ): CanvasArtwork? {
        val body = canvasGet(url, mapOf("User-Agent" to CANVAS_UA)) ?: return null
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val square = obj["videoUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: obj["animated"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val tall = obj["videoUrlVertical"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: obj["animatedVertical"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val primary = square ?: tall ?: return null
        val fallback = if (primary == square) tall else square
        return CanvasArtwork(
            url = primary,
            fallbackUrl = fallback,
            title = obj["name"]?.jsonPrimitive?.contentOrNull ?: fallbackTitle,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: fallbackArtist,
            album = obj["album"]?.jsonPrimitive?.contentOrNull ?: fallbackAlbum,
            source = CanvasSource.APPLE,
            portraitUrl = tall,
        )
    }
}

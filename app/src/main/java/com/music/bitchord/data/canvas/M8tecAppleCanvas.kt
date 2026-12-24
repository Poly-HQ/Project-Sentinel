package com.music.bitchord.data.canvas

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl

object M8tecAppleCanvas {

    private const val BASE_URL = "https://artwork.m8tec.top/api/v1/artwork"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun search(title: String, artist: String, album: String?): CanvasArtwork? {
        val primaryArtist = splitArtists(artist).firstOrNull()?.takeIf { it.isNotBlank() } ?: artist
        val targetAlbum = album?.takeIf { it.isNotBlank() } ?: title
        val url = "$BASE_URL/search".toHttpUrl().newBuilder()
            .addQueryParameter("artist", primaryArtist)
            .addQueryParameter("album", targetAlbum)
            .addQueryParameter("title", title)
            .build()
            .toString()
        return fetch(url, fallbackTitle = null, fallbackArtist = artist, fallbackAlbum = targetAlbum)
    }

    fun searchAlbum(album: String, artist: String): CanvasArtwork? {
        val primaryArtist = splitArtists(artist).firstOrNull()?.takeIf { it.isNotBlank() } ?: artist
        val url = "$BASE_URL/search".toHttpUrl().newBuilder()
            .addQueryParameter("artist", primaryArtist)
            .addQueryParameter("album", album)
            .build()
            .toString()
        return fetch(url, fallbackTitle = null, fallbackArtist = artist, fallbackAlbum = album)
    }

    fun fetchByAppleUrl(
        appleMusicUrl: String,
        title: String?,
        artist: String?,
        album: String?,
    ): CanvasArtwork? {
        val url = "$BASE_URL/url".toHttpUrl().newBuilder()
            .addQueryParameter("url", appleMusicUrl)
            .build()
            .toString()
        return fetch(url, fallbackTitle = title, fallbackArtist = artist, fallbackAlbum = album)
    }

    private fun fetch(
        url: String,
        fallbackTitle: String?,
        fallbackArtist: String?,
        fallbackAlbum: String?,
    ): CanvasArtwork? {
        val body = canvasGet(url, mapOf("User-Agent" to CANVAS_UA)) ?: return null
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val square = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "NONE" }
        val tall = obj["url_tall"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "NONE" }
        val primary = square ?: tall ?: return null
        val fallback = if (primary == square) tall else square
        return CanvasArtwork(
            url = primary,
            fallbackUrl = fallback,
            title = fallbackTitle,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackArtist,
            album = obj["album"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackAlbum,
            source = CanvasSource.APPLE,
            portraitUrl = tall,
        )
    }
}

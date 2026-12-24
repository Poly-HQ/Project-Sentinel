package com.music.bitchord.data.canvas

import java.text.Normalizer
import java.util.Locale

/**
 * Which provider a clip came from — read in one place, by
 * [CanvasArtworkPlayer][com.music.bitchord.ui.player.CanvasArtworkPlayer]'s
 * caller, to decide whether the backdrop should keep re-tinting itself off
 * the clip as it loops rather than settling on its first frame. See that
 * call site for why Spotify's Canvas gets the periodic re-tint and the other
 * three don't.
 */
enum class CanvasSource { SPOTIFY, APPLE, OTHER }

/**
 * A looping video that stands in for a track's cover art — what Spotify calls
 * a Canvas and Apple calls motion artwork.
 *
 * [url] is what the player mounts; [fallbackUrl] is tried once if that errors,
 * which is how the Apple provider hands over a second rendition of the same
 * clip when the preferred one won't decode. The three metadata fields are not
 * decoration: providers search by free text and will happily return the wrong
 * album's clip, so [matches] re-checks the answer against what's playing.
 */
data class CanvasArtwork(
    val url: String,
    val fallbackUrl: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val source: CanvasSource = CanvasSource.OTHER,
    /**
     * The same clip framed 3:4, when the provider has one. Only the phone
     * player takes it (it runs the clip under the whole screen); everywhere
     * else keeps the square [url].
     */
    val portraitUrl: String? = null,
) {
    /**
     * Whether this clip really belongs to the track we asked about.
     *
     * Title and artists must match exactly once punctuation, case and accents
     * are stripped — a near miss here is a different song by the same artist,
     * which is the one failure mode users notice. The album is only held to
     * that standard when both sides know it: BitChord resolves a track's album
     * asynchronously after the player opens, and a track queued from search
     * may never get one, so requiring it outright would mean no canvas at all
     * for most of a session.
     */
    fun matches(wantTitle: String, wantArtist: String, wantAlbum: String?): Boolean {
        val titleOk = title == null || wantTitle.isBlank() || titlesMatch(title, wantTitle)
        val artistOk = artist == null || wantArtist.isBlank() || artistsMatch(artist, wantArtist)
        val albumOk = album.isNullOrBlank() || wantAlbum.isNullOrBlank() || albumsMatch(album, wantAlbum, wantTitle)
        return titleOk && artistOk && albumOk
    }
}

private val TITLE_NOISE_REGEX = Regex(
    """\((?:feat|ft|featuring|with|from|official|lyrical|video|audio|deluxe|expanded|explicit|clean|bonus|cinematic|remastered|anniversary|edition|version)[^)]*\)|\[(?:feat|ft|featuring|with|from|official|deluxe|explicit|clean|bonus|remastered)[^\]]*\]|(?:\s*[-–—]\s*(?:single|ep|deluxe(?:\s+edition)?|explicit|clean|remastered(?:\s+\d{4})?))$""",
    RegexOption.IGNORE_CASE,
)

private val TOPIC_SUFFIX_REGEX = Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE)

private val IGNORED_ARTISTS = setOf("various artists", "soundtrack")

fun String.stripTitleNoiseForMatch(): String {
    var current = this
    repeat(3) {
        val next = current.replace(TITLE_NOISE_REGEX, " ").replace(Regex("\\s+"), " ").trim()
        if (next == current) return@repeat
        current = next
    }
    return current.ifBlank { this }
}

fun String.coreTitleForMatch(): String =
    stripTitleNoiseForMatch().normalizeForMatch().ifBlank { normalizeForMatch() }

fun String.compactForMatch(): String =
    coreTitleForMatch().replace(" ", "")

fun titlesMatch(got: String, want: String): Boolean {
    val gotFull = got.normalizeForMatch()
    val wantFull = want.normalizeForMatch()
    if (gotFull.isBlank() || wantFull.isBlank()) return true
    if (gotFull == wantFull) return true
    val gotCore = got.coreTitleForMatch()
    val wantCore = want.coreTitleForMatch()
    if (gotCore == wantCore) return true
    val gotCompact = gotCore.replace(" ", "")
    val wantCompact = wantCore.replace(" ", "")
    return wantCompact.length >= 4 && gotCompact == wantCompact
}

fun artistsMatch(got: String, want: String): Boolean {
    val gotArtists = splitArtists(got.replace(TOPIC_SUFFIX_REGEX, "")).filter { it !in IGNORED_ARTISTS }
    val wantArtists = splitArtists(want.replace(TOPIC_SUFFIX_REGEX, "")).filter { it !in IGNORED_ARTISTS }
    if (wantArtists.isEmpty() || gotArtists.isEmpty()) return false
    if (wantArtists.all { w -> gotArtists.any { it == w } }) return true
    if (gotArtists.any { it == wantArtists.first() }) return true
    if (wantArtists.any { it == gotArtists.first() }) return true
    val wantPrimary = wantArtists.first().replace(" ", "")
    val gotPrimary = gotArtists.first().replace(" ", "")
    return wantPrimary.length >= 4 && wantPrimary == gotPrimary
}

fun albumsMatch(got: String, want: String, wantTitle: String): Boolean {
    val gotCore = got.coreTitleForMatch()
    val wantCore = want.coreTitleForMatch()
    if (gotCore.isBlank() || wantCore.isBlank()) return true
    if (gotCore == wantCore) return true
    val gotCompact = gotCore.replace(" ", "")
    val wantCompact = wantCore.replace(" ", "")
    if (gotCompact == wantCompact) return true
    if (gotCore.contains(wantCore) || wantCore.contains(gotCore)) return true
    if (wantTitle.isNotBlank()) {
        val titleCore = wantTitle.coreTitleForMatch()
        val titleCompact = titleCore.replace(" ", "")
        if (gotCore == titleCore || wantCore == titleCore || gotCompact == titleCompact || wantCompact == titleCompact) {
            return true
        }
    }
    return false
}

/**
 * Case, accents and punctuation all differ between YouTube Music, Apple and
 * Tidal for the same release — "Beyoncé - CRAZY IN LOVE (feat. JAY-Z)" against
 * "Beyonce Crazy in Love feat Jay Z". Fold all three away before comparing.
 */
fun String.normalizeForMatch(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

/**
 * One credit string into its individual artists. Every service picks its own
 * separator — commas, ampersands, "feat.", a bare "x" between collaborators —
 * so comparing the joined strings would fail on formatting alone.
 */
fun splitArtists(raw: String): List<String> =
    raw.split(ARTIST_SEPARATORS)
        .map { it.normalizeForMatch() }
        .filter { it.isNotBlank() }

private val ARTIST_SEPARATORS = Regex(
    "(?:\\s*,\\s*|\\s*&\\s*|\\s+×\\s+|\\s+x\\s+|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b|\\bwith\\b)",
    RegexOption.IGNORE_CASE,
)

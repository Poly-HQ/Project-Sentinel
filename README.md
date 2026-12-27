<div align="center">

<br/>

<img src="assets/sentinel-banner.gif" alt="Project Sentinel Banner" width="800" />

<br/><br/>

<img src="Logo.png" alt="Project Sentinel app icon" width="160" />

# Project Sentinel

### Android Music Client — Forked from BitChord

<br/>

[![Release](https://img.shields.io/github/v/release/Poly-HQ/Project-Sentinel?style=for-the-badge&color=a855f7&labelColor=0d1117)](https://github.com/Poly-HQ/Project-Sentinel/releases/latest)
[![License](https://img.shields.io/github/license/Poly-HQ/Project-Sentinel?style=for-the-badge&labelColor=0d1117)](LICENSE)
[![Upstream](https://img.shields.io/badge/Upstream-BitChord-a855f7?style=for-the-badge&labelColor=0d1117)](https://github.com/kushagrasinghx/BitChord)

<br/>

</div>

> [!IMPORTANT]
> **Project Sentinel** is an independent fork of [BitChord](https://github.com/kushagrasinghx/BitChord) maintained by **Poly-HQ** for our own Android build and purposes. It is not affiliated with, endorsed by, or connected to YouTube, Google, or the upstream BitChord maintainers.

---

## Android Modules & Compatibility

| Module | Application ID | Dev ID | SDK Support |
| :--- | :--- | :--- | :--- |
| Phone / Tablet (`:app`) | `dev.polyhq.sentinel` | `dev.polyhq.sentinel.dev` | `minSdk 26` (Android 8.0+) · `targetSdk 36` · `compileSdk 37` |
| Android TV (`:tv`) | `dev.polyhq.sentinel.tv` | `dev.polyhq.sentinel.tv.dev` | `minSdk 26` · `targetSdk 36` · `compileSdk 37` |
| Wear OS (`:wearos`) | `dev.polyhq.sentinel` | `dev.polyhq.sentinel.dev` | `minSdk 30` · `targetSdk 36` · `compileSdk 36` |

Release builds ship signed **Full** (SF Pro + Automix/Karaoke ONNX) and **Lite** (SF Pro, no ONNX) `arm64-v8a` APKs with the native Rust DSP library (`libsentinel_dsp.so`), with optional all-ABI (`armeabi-v7a`, `arm64-v8a`, `x86_64`, universal), Android TV, and Wear OS builds via GitHub Actions.

---

## Changes from Upstream BitChord

### Branding & Distribution
- Rebranded display name, Gradle root project, and APK update prefix to **Project Sentinel** (`Sentinel-` / `ProjectSentinelTV-`) across phone, TV, Wear OS, and shared UI string resources (43 locales).
- Changed Android `applicationId` to `dev.polyhq.sentinel` (and `.tv` / `.dev` variants) so Project Sentinel installs side-by-side with BitChord.
- Linked `AppUpdateChecker` to `Poly-HQ/Project-Sentinel` with GitHub Releases API + `/releases/latest` web fallback, foreground re-checks, and a manual **Settings → Updates → Software Update** entry.
- Updated `DiscordRPC`, `LastFM`, `ArtistFacts`, and HTTP `User-Agent` identifiers to `Project Sentinel`.
- Preserved Kotlin package namespace (`com.music.bitchord`), JNI symbols, and all upstream license/copyright headers unchanged.

### Player, Ambient Backdrop & Home UI
- **Apple Music-style Animated Ambient Backdrop**: Added AGSL `RuntimeShader` swirl and multi-layer color-block animated backdrop driven by live artwork colors.
- **Redesigned Landscape Player**: Blended artwork on the left, enlarged title/artist and inline 3-line synced lyrics on the right, tighter transport controls, Cast action beside the title, and blurred full-bleed music video background.
- **Full-Bleed Music Video & Portrait Spacing**: Blended music video seamlessly into the player backdrop like artwork and tightened vertical spacing across title, scrubber, transport controls, and action icons.
- **Mini Player Aura**: Added a localized, animated multi-color ambient glow extracted from the active thumbnail.
- **Streamlined Home Header**: Replaced the wordmark and Wrapped/Replay button with a compact top row featuring a borderless circular user avatar on the left and a scrollable pill category bar starting with `All`.

### Animated Artwork, Caching & Rust Haptics
- **Multi-Provider Animated Artwork**: Added `M8tecAppleCanvas`, `AppleMusicWebCanvas`, `BoiduArtworkCanvas` (HLS-first), and cookie-less `SpotifyPublicCanvas` (Pathfinder + TOTP auth) alongside `AppleMusicCanvas`, `CommunityCanvas`, and `SpotifyCanvas`.
- **Smarter Track Matching & Reliability**: Relaxed `CanvasArtwork` title/artist/album matching to handle `(feat. ...)`, `[From ...]`, `- Single`, `- Topic`, `"Various Artists"`, spacing differences, and single-vs-album editions; fixed Apple Music storefront mismatches, added multi-hit Spotify Canvas lookups, and tuned provider timeouts (`9s`).
- **Full Song Bundle Caching (`SongBundleCache`)**: Persists track metadata, thumbnails (with Coil cache warming), synced lyrics, and animated canvas URLs alongside cached audio.
- **Adaptive Music Haptics (Rust DSP)**: Built a native Rust DSP engine (`libsentinel_dsp.so`) with real-time adaptive haptics that calibrate sensitivity and cooldowns between normal tracks and bass-heavy dance tracks, plus refined UI and scrubber haptics.

---

## Features (Inherited from BitChord)

- YouTube Music search, browse, and playback with Hi-Res lossless (FLAC/ALAC) module source fallback.
- Gapless playback with crossfade (0–12s), Automix (beta), skip silence, and playback speed control.
- Word-synced lyrics from multiple providers and animated album artwork.
- Offline downloads with embedded metadata and local library integration.
- Bit-perfect USB exclusive DAC output, system equalizer integration, and stats for nerds.
- Google sign-in, Spotify playlist integration, Discord Rich Presence, Last.fm / ListenBrainz scrobbling.
- HTTP/HTTPS/SOCKS5 proxy support and pluggable module sources.
- Material 3 dynamic artwork-driven theming across Android, Android TV, and Wear OS.

---

## Licensing & Attribution

All original copyright notices, license files, and source headers are preserved verbatim.

| Component / Path | License | Notes |
| :--- | :--- | :--- |
| Main project ([LICENSE](LICENSE)) | **GPL-3.0** | Strong copyleft; modified distributions must include Corresponding Source under GPL-3.0 |
| Automix / smart playback (`shared/.../playback/smart/*.kt`, `native/analyzer/*.{cpp,h}`) | **AGPL-3.0-or-later** | Combined with GPL-3.0 under AGPLv3 §13; remains governed by AGPL-3.0 |
| Bit-perfect USB / Mornye adaptations ([native/third_party/README.md](native/third_party/README.md)) | **LGPL-3.0-only** | Preserves Mornye copyright (`zarzet`) and license headers |
| `libusb` 1.0.27 & DST decoder ([NOTICE.md](app/src/main/cpp/dsd/dst/NOTICE.md)) | **LGPL-2.1-or-later** | Built as separate shared libraries (`libbitchord_usb.so`, `libbitchord_dst.so`) |
| `signalsmith-stretch` 1.3.2 & `signalsmith-linear` 0.6.6 | **MIT** | Copied verbatim under `native/third_party/` |
| Google `Oboe` 1.11.0, `gradlew`, `gradlew.bat` | **Apache-2.0** | Permissive |
| Vazirmatn font ([licenses/Vazirmatn-OFL.txt](licenses/Vazirmatn-OFL.txt)) | **SIL OFL 1.1** | Free to bundle/embed; cannot be sold standalone |

### Upstream Credits
- Original project: [BitChord](https://github.com/kushagrasinghx/BitChord) by [Kushagra Singh](https://github.com/kushagrasinghx) and contributors.
- Additional documentation: [ADDITIONAL.md](ADDITIONAL.md), [backend/README.md](backend/README.md), [docs/LYRICS_TRANSLATION.md](docs/LYRICS_TRANSLATION.md).

---

## Disclaimer

Project Sentinel is an independent third-party audio player and client. It does not host, upload, or store copyrighted music files. Users are responsible for complying with local copyright laws and third-party platform Terms of Service.

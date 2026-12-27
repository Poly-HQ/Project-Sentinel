<div align="center">

<br/>

<img src="assets/sentinel-banner.gif" alt="Project Sentinel Banner" width="800" />

<br/><br/>

<img src="Logo.png" alt="Project Sentinel app icon" width="160" />

# Project Sentinel

### The Best Android Music Player — Built for Audiophiles, Engineers & Friends

<br/>

[![Release](https://img.shields.io/github/v/release/Poly-HQ/Project-Sentinel?style=for-the-badge&color=a855f7&labelColor=0d1117)](https://github.com/Poly-HQ/Project-Sentinel/releases/latest)
[![License](https://img.shields.io/github/license/Poly-HQ/Project-Sentinel?style=for-the-badge&labelColor=0d1117)](LICENSE)
[![Android](https://img.shields.io/badge/Android-13%E2%80%9316-3ddc84?style=for-the-badge&logo=android&logoColor=white&labelColor=0d1117)](https://github.com/Poly-HQ/Project-Sentinel/releases/latest)
[![Upstream](https://img.shields.io/badge/Upstream-BitChord-a855f7?style=for-the-badge&labelColor=0d1117)](https://github.com/kushagrasinghx/BitChord)

<br/>

**English** &nbsp;|&nbsp; [ภาษาไทย (Thai Docs)](docs/README.th.md)

<br/>

</div>

> [!CAUTION]
> **Educational & Research Purpose Only — Legal Disclaimer**
>
> **Project Sentinel** is an independent, non-commercial fork of [BitChord](https://github.com/kushagrasinghx/BitChord) maintained by **Poly-HQ** strictly for **educational, personal research, and software engineering study**.
> - This project is **not affiliated with, endorsed by, sponsored by, or connected to Google LLC, YouTube, YouTube Music, Spotify, Apple Inc., Samsung, or the upstream BitChord maintainers**.
> - All third-party trademarks, service names, and logos belong to their respective owners.
> - **Poly-HQ and its contributors assume zero liability and do not accept any legal responsibility** for how this software is used, redistributed, or modified. If you are a rights holder with a concern, please open an issue or contact the repository owner directly.

---

## ✨ What It Does (Quick Overview)

- **NFC Tap-to-Share**: Touch two Android phones together to hand off a song, artist, album, or playlist—complete with an iOS NameDrop/AirDrop-inspired AGSL black-hole & water-lens ripple animation and beat-locked LAN audio sync.
- **Apple Music-Style Player & Lyrics**: Synchronized word/line lyrics, animated artwork & Spotify/Apple Music Canvas loops, dynamic ambient shaders, and immersive fullscreen/landscape modes.
- **AutoMix & Precision Audio**: Beat-matched crossfades, 64-bit / high-precision DSP pipeline, USB DAC direct volume support, and organic mottled AGSL cover reveals.
- **TV Karaoke Cast**: Stream a full-screen karaoke display (with synced lyrics, animated artwork, and ambient WebGL shader) to any TV browser over local Wi-Fi—no Chromecast required.
- **Liquid Glass (`PrismalGlass`)**: Optional real-time refractive glassmorphism UI powered by Android RuntimeShaders.

---

## 📲 How to Install

1. Go to the [**Latest Release**](https://github.com/Poly-HQ/Project-Sentinel/releases/latest).
2. Download the APK for your device (`arm64-v8a`):
   - **`Sentinel-prod-arm64-v8a-release.apk`** — Full build (all visual effects, Canvas, AutoMix, NFC Tap-to-Share, TV Karaoke).
   - **`Sentinel-lite-prod-arm64-v8a-release.apk`** — Lighter build for lower-RAM devices.
3. Open the downloaded `.apk` on your Android phone and allow **"Install unknown apps"** if prompted.
4. *(Optional for NFC Tap-to-Share)*: Enable **NFC** on both phones and connect both to the **same Wi-Fi network** for sub-25ms beat-locked playback.

---

<br/>

# 🔬 Deep Dive for Nerds (Architecture & Internals)

Everything below documents the low-level engineering, shaders, network protocols, and audio pipelines inside **Project Sentinel**.

---

## 1. NFC Tap-to-Share & Beat-Locked LAN Sync

Sentinel implements a custom **ISO-DEP Host Card Emulation (HCE)** + **Ktor CIO WebSocket** synchronization stack (`com.music.bitchord.nfc`):

### 1.1 HCE APDU Handshake (`SentinelNfcHceService` & `NfcTapProtocol`)
- **Custom AID**: `F0 53 45 4E 54 49 4E 45 4C 01` (`"SENTINEL\x01"`).
- **Sender Role**: Uses `CardEmulation.setPreferredService(activity, SentinelNfcHceService)` so the playing/sharing phone acts as an HCE card even while the full player, landscape player, or artist/album/playlist page is open.
- **Receiver Role**: Uses `NfcAdapter.enableReaderMode` with `FLAG_READER_NFC_A | FLAG_READER_NFC_B | FLAG_READER_NFC_F | FLAG_READER_NFC_V | FLAG_READER_SKIP_NDEF_CHECK | FLAG_READER_NO_PLATFORM_SOUNDS`.
- **Chunked Payload Transfer**:
  - `SELECT_APDU` (`00 A4 04 00 0A <AID> 00`) establishes the link and triggers contact haptics.
  - `GET_PAYLOAD` (`80 01 <chunk> 00`) streams UTF-8 JSON (`TapSharePayload`) in APDU chunks (`61 00` more / `90 00` done) containing `videoId`, `title`, `artist`, `artworkUrl`, `posMs`, `lanSyncUrl`, `browseId`, `browseType`, or `partyCode`.
  - `ACK_BURST` (`80 02 ...`) sends the receiver's device name back to the sender so both phones fire their synchronized 3-stage burst animations.
- **Local Playlist Sharing**: When sharing a device-local playlist (`local:playlist:*`), the sender publishes the track list over an ephemeral LAN HTTP endpoint (`/playlist` on Ktor CIO), and the receiver fetches and saves it into `LocalPlaylistStore`.

### 1.2 Monotonic Clock Calibration & Drift-Locked Playback (`NfcTapSync`)
- **No Wall-Clock Drift**: All timestamps use `SystemClock.elapsedRealtime()` instead of `System.currentTimeMillis()` so NTP/carrier time adjustments never break sync.
- **RTT-Filtered Clock Offset**: On WebSocket connect (`/tap`), the guest sends 7 rapid `ping` frames (35ms apart), keeps the **3 lowest-RTT samples** (`<= 350ms`), and computes:
  $$\text{clockOffsetMs} = \text{serverElapsed} - \left(\text{clientSent} + \frac{\text{RTT}}{2}\right)$$
- **Paused Prepare + Meet Point**:
  1. Receiver calls `MediaController.prepareSongsPaused()` to load the track paused at the sender's position and waits for `Player.STATE_READY`.
  2. Receiver sends `{"t":"ready","vid":"..."}` to the host.
  3. Host responds with `{"t":"meet","meetPos": pos + 480ms, "meetAt": hostNow + 480ms}`.
  4. Receiver seeks while paused, waits until `hostNowMs() >= meetAtHostElapsedMs`, and calls `play()` on the exact beat.
- **Continuous Speed-Nudging Loop**:
  - Polls every `220ms` with EMA smoothing (`0.52 * prev + 0.48 * raw`).
  - **Deadband (`<= 15ms`)**: Locks speed to `1.00x`.
  - **Soft Lock (`24ms – 220ms`)**: Smoothly nudges ExoPlayer playback speed between `0.95x` and `1.05x` (`1.0 - smoothedDrift / 2200.0`)—inaudible pitch-preserving phase lock.
  - **Hard Seek (`> 220ms` twice in a row)**: Performs a single `seekTo(targetPos)` with a `2.2s` cooldown.

---

## 2. NameDrop / iOS 17 AirDrop AGSL Shader (`NfcGlowWarpOverlay.kt`)

Built for **Android 13–16 `RuntimeShader` (AGSL)** at 60–120fps:

- **`NAMEDROP_AIRDROP_SHADER`**:
  - **Top Black-Hole Pinch**: Ports `pow(1.0 - uv.y, 5.0)` inward horizontal/vertical UV warp + 13-tap energy-preserving `diskBlur` + pure-white top-edge & corner gather.
  - **Water-Lens Ripple**: Ports `cyrilzakka/NameDrop`'s refractive wave (`scaleDiff = 1.0 - pow(abs(diff * 7.2), 0.78)`) with radial UV magnification and self-luminous edge boost (`col += col * rippleBoost`).
- **`EDGE_BLUR_CARD_SHADER`**:
  - Uses a rounded-rectangle signed distance field (`sdRoundRect`) so the flying app-window card (`~128dp × 232dp`) keeps its **center artwork razor-sharp** while feathering and blurring **only the outer outline**.
- **MiniPlayer Impact & Liquid Glass Reflection**:
  - On receiver impact, `MiniPlayer` fires a damped jelly-spring (`scaleX = 1.095f`, `scaleY = 0.85f`, `dampingRatio = 0.34f`), illuminates its border/aura, feeds the white impact glow into `rememberPrismalCanvasSource` when Liquid Glass is enabled, and transitions the thumbnail using `androidAutoMixIncomingReveal`.

---

## 3. Audio Engine, AutoMix & DSP

- **Precision Audio Sink (`PrecisionAudioSink`)**: Custom `AudioSink` wrapper tracking exact hardware latency, karaoke processor delay (`dspChain.karaoke.latencyUs`), and dual-deck loop-mix splicing.
- **Dual-Deck AutoMix (`CrossfadeController` & `PlaybackService`)**: Runs two `ExoPlayer` instances (`player` / `spare`) for beat-aligned transitions, paired with `LiveAutoMixMask` and `OutgoingStillRevealMask` (multi-octave value-noise AGSL reveal).
- **Direct USB DAC Support**: Intercepts hardware volume keys (`DacVolumeKeys`) when direct USB audio bypasses Android's mixer.

---

## 4. TV Karaoke Cast (`TvKaraokeServer` & `TvKaraokeWebPage`)

- **Zero-App TV Display**: Runs a local Ktor HTTP + WebSocket server bound to the Wi-Fi interface (bypassing VPN/Tailscale), with SSDP + `/24` port `8001` discovery for Samsung Tizen TVs.
- **WebGL 1.0 Ambient & AMLL Lyrics**: Renders an Apple Music-style ambient shader, full-height edge-blended artwork, `/canvas` HLS-to-fMP4 proxy, and spring-scrolled word/line lyrics directly in the TV's browser.

---

## 5. Tech Stack

- **Language & UI**: Kotlin, Jetpack Compose, Material 3, Android 16 AGSL (`RuntimeShader`), `PrismalGlass`
- **Media**: AndroidX Media3 (`ExoPlayer`, `MediaSession`), custom `PrecisionAudioSink`
- **Networking**: Ktor CIO (Embedded Server + WebSockets), OkHttp, Coil 3
- **Metadata & Visuals**: Multi-provider Artwork, Apple Music / Spotify Canvas, Synchronized Lyrics

---

<div align="center">

Made with ❤️ by **Poly-HQ** ([@itzrealx2sad](https://github.com/itzrealx2sad))

</div>

# Project Sentinel — Completed Roadmap & Architecture

> **Status**: All planned items implemented (SF Pro Display fonts kept built in by default per user preference).

## 1. Completed Items

- [x] **Phase A — Signed `prodRelease` & CI Caching**:
  - Generated persistent RSA-4096 keystore `sentinel-release.jks` (stored locally outside git at `/root/Poly-HQ/.keys/`, uploaded as GitHub Actions secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
  - Upgraded `android.yml` to `gradle/actions/setup-gradle@v4` + `--build-cache` + `setup-java@v5`.
  - Added `paths-ignore: ['**.md', 'docs/**']` on `check.yml` so doc updates don't waste CI builds.
- [x] **Phase B — Wear OS Unbundled & Renamed**:
  - Renamed `BitChordWear.apk` / `.sha256` → `SentinelWear.apk` / `.sha256` in `app/build.gradle.kts` and `WatchInstaller.kt`.
  - CI phone builds default to `-Pbitchord.bundleWear=false` (**−2.4 MB**).
  - `WatchInstaller.kt` supports reading a downloaded `filesDir/wear/SentinelWear.apk` + `.sha256` when not bundled in `assets/`.
- [x] **Phase C — Safe Lite vs Full Release APKs (`-Psentinel.includeOnnx=false`)**:
  - `Sentinel-lite-prod-arm64-v8a-release.apk` (**~32 MB**): excludes `libonnxruntime.so` (**−13.6 MB**), keeps **SF Pro Display fonts built in**, zero Android 14–16 SELinux `dlopen` crash risk. `BeatTracker`, `VocalTracker`, and `StemSeparator` already handle missing ONNX gracefully via `runCatching`.
  - `Sentinel-prod-arm64-v8a-release.apk` (**~46 MB**): full build with **SF Pro Display fonts** + ONNX Automix & Karaoke engine built in.
  - Both share the exact same `applicationId` (`dev.polyhq.sentinel`) and signing key (`sentinel-release.jks`), so switching between Lite and Full preserves all data.
- [x] **Phase D — Fonts (Changed by Request)**:
  - **Kept SF Pro Display fonts (`~7.9 MB`) built in by default** for crisp typography across the entire app.
- [x] **Section 6 — Apple-Style Music Haptics**:
  - Added pure-Kotlin `MusicHapticsEngine` (`MusicHapticsProcessor.kt`), wired cleanly as a read-only observer inside `DspChain.kt` / `PlaybackService.kt` (**0 KB** native bloat, **no `RECORD_AUDIO` permission**).
  - Low-pass bass/kick (`~115 Hz`) + mid-band snare onset (`~900 Hz`) with adaptive rolling threshold, `92ms` cooldown, and off-audio-thread dispatch (`USAGE_MEDIA` on API 33+, `PRIMITIVE_THUD` / `LOW_TICK` / `TICK` tuned for Xiaomi 15T Pro X-axis LRA).
  - Added Settings toggles right below Spatial Audio: **Music Haptics** (off by default), **Intensity** (`Subtle` / `Normal` / `Strong`), and **Mode** (`Bass Only` / `Full Rhythm`).
- [x] **Section 7 — Faster Song Loading**:
  - R8 shrinking verified (`100 MB` → `46.0 MiB` full / `~32 MB` lite).
  - Tuned `StreamResolver.kt`: lowered `HEDGE_DELAY_MS` (`1500ms` → `900ms`) and `PROBE_TIMEOUT_SECONDS` (`6s` → `4s`) so slow YouTube clients hedge earlier and dead links fail faster.
- [x] **Section 8 — Honest Shimmer Quality Badges**:
  - Real `NerdStats.isDolbyAtmos` streams show shimmering **`Dolby Atmos`** (`ic_dolby_atmos`).
  - Real `NerdStats.isLossless` streams show shimmering **`Lossless`** / **`Hi-Res Lossless`** (`ic_lossless`).
  - In-app `SpatialAudioProcessor` toggle shows shimmering **`Spatial Audio`** (separate label, never mislabeled as Dolby Atmos).
- [x] **Previous UI / Branding / Media Polish**:
  - Full Poly branding & transparent mark, `CoilBitmapLoader` for Dynamic Island/notification thumbnails (Poly mini icon), Spotify-style bottom nav bar, blurred directional tab slide transition, 4-tier LRA haptic engine, rounded-square `MiniPlayer` swipe carousel, NowPlaying cleanup (no volume bar, no lyrics language/translate buttons), onboarding name step removed.

## 2. Architecture Decision: Rust
- Kept Media3 + existing C/C++ native audio core (`libffmpegJNI.so`, `Oboe`, `libbitchord_usb.so`, `libbitchord_dst.so`) because ~90% of song load time is network/YouTube extraction, not decoding CPU. Reserve Rust for optional self-hosted SG party/resolver backend services.

# Project Sentinel — Modular Slim-APK & On-Demand Components Plan

> **Status**: In progress — Phase A (R8 test build via `devBenchmark`) first  
> **Architecture note**: Keep Media3 + existing C/C++ native core (`libffmpegJNI.so`, `Oboe`, `libbitchord_usb.so`, `libbitchord_dst.so`). Rewriting the player in Rust wouldn't speed up network/YouTube extraction latency; reserve Rust for optional SG server-side services (party/sync or resolver API).  
> **Target**: Keep the base `arm64-v8a` release APK **~14–18 MB** by shipping only essential playback/UI code and downloading heavy optional components on demand when the user enables them.

---

## 1. Current Baseline (Measured from `Sentinel-dev-arm64-v8a-debug.apk`)

| Component | Current (`devDebug`) | Expected (`prodRelease` w/ R8) | Strategy |
| :--- | :---: | :---: | :--- |
| DEX bytecode (`*.dex`) | 62.5 MB | ~6–10 MB | **Keep** (R8 + `isShrinkResources = true` handles this automatically) |
| `libonnxruntime.so` | 13.6 MB | 13.6 MB | **Move to On-Demand** (Automix + Karaoke only) |
| `res/font/sf_pro_display_*.otf` (5 weights) | 7.9 MB | 7.9 MB | **Move to On-Demand** (fallback to Android system font) |
| Other `res/` + `resources.arsc` | 10.4 MB | ~4–6 MB | **Keep** (optionally prune unused densities/locales later) |
| `libffmpegJNI.so` + `libconscrypt_jni.so` | 4.2 MB | 4.2 MB | **Keep** (core audio decoding & modern TLS) |
| `assets/wear/BitChordWear.apk` | 2.4 MB | 2.4 MB | **Move to On-Demand** + rename to `SentinelWear.apk` |
| **Total (`arm64-v8a`)** | **~100 MB** | **~32–36 MB** → **~14–18 MB** | **~82–85% smaller than `devDebug`, ~50% smaller than default `prodRelease`** |

*(Note: Automix's beat/vocal ML models [31 MB] and Karaoke's stem separator [52 MB] are **already** downloaded on demand by `AutomixModels.kt` into `filesDir` with SHA-256 verification.)*

---

## 2. Architecture: Essential Core vs. On-Demand Packs

### Always Built-In (Essential Core)
- YouTube Music browsing, search, streaming, gapless playback & crossfade
- Offline downloads, local library, Material 3 UI, lyrics, artwork theming
- Google sign-in, Spotify playlists, Discord RPC, Last.fm / ListenBrainz, proxies
- Core native decoders & TLS (`libffmpegJNI.so`, `libconscrypt_jni.so`, `libbitchord_usb.so`, `libbitchord_dst.so`)
- Lightweight R8-shrunk DEX + Android system font default

### On-Demand Downloadable Packs (Hosted on GitHub Releases / CDN)
All optional packs reuse the same proven pattern already in `AutomixModels.kt`:
1. Download only when user enables the feature (never at first launch).
2. Store under `context.filesDir/sentinel_packs/<pack>/` so app updates never wipe them.
3. Verify exact **byte size + SHA-256** before activating.
4. Graceful fallback when missing (no crashes, clear inline download progress in Settings).
5. Allow users to **delete downloaded packs** inside Settings → Storage to reclaim space.

---

## 3. Detailed Module Plans

### Phase A — R8 Test Build & Release CI Optimization (Step 1 — In Progress)
- Build **`devBenchmark`** (`isMinifyEnabled = true`, `isShrinkResources = true`, debug-signed, side-by-side `.benchmark` package) via GitHub Actions first — lets us measure real **R8 APK size** and **real-world startup / song-load speed** on Xiaomi 15T Pro with zero keystore setup.
- Follow up with persistent `sentinel-release.jks` keystore and GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) for signed `prodRelease` updates that install in place.
- `android.yml` already upgraded to `gradle/actions/setup-gradle@v4` + `--build-cache` + `setup-java@v5`.

**Expected result**: `100 MB` → **`~32–36 MB`** (`arm64-v8a`), faster Compose runtime.

---

### Phase B — On-Demand Wear OS Companion APK (**−2.4 MB**)
- In `app/build.gradle.kts` (`BundleWearApk` task, lines 563 & 574):
  - Rename `BitChordWear.apk` / `BitChordWear.sha256` → `SentinelWear.apk` / `SentinelWear.sha256`.
  - Default CI phone builds to `-Pbitchord.bundleWear=false` so the watch APK is no longer embedded in every phone APK.
- Upload `SentinelWear.apk` + `SentinelWear.sha256` as release assets alongside the phone APKs.
- In Settings → **Sentinel for Wear OS**:
  - If the APK is not bundled/cached locally, show a **Download Watch App (2.4 MB)** button.
  - Fetch from GitHub Releases (or CDN mirror), verify `SentinelWear.sha256`, cache in `filesDir/wear/`, then continue the existing Wearable Data Layer install flow.

**Expected result**: **`~30–33 MB`** (`arm64-v8a`).

---

### Phase C — On-Demand ONNX Runtime for Automix & Karaoke (**−13.6 MB**)
**Current state**:
- `app/build.gradle.kts:456`: `implementation(files("libs/onnxruntime-android-1.28.0-automix.aar"))` bundles both the Java/Kotlin API classes (`ai.onnxruntime.*`) AND the native `libonnxruntime.so` for every ABI.
- `BeatTracker.kt`, `VocalTracker.kt`, and `StemSeparator.kt` call `OrtEnvironment` / `OrtSession`.

**Proposed design**:
1. Split the AAR so the app only compiles the tiny Java/Kotlin `onnxruntime` API bindings (or stub/wrapper interface) and **excludes `libonnxruntime.so`** from `app/build.gradle.kts` (`packaging.jniLibs.excludes += "**/libonnxruntime.so"`).
2. Publish ABI-specific `libonnxruntime-<abi>.so` (plus `.sha256`) assets to GitHub Releases / CDN (`arm64-v8a`, `armeabi-v7a`, `x86_64`).
3. Create a small runtime loader (`OnnxRuntimePack.kt`):
   - Checks `Build.SUPPORTED_ABIS` and downloads only the single matching `.so` into `context.filesDir/sentinel_packs/onnx/libonnxruntime.so`.
   - Verifies size + SHA-256 and marks `chmod 444` (read-only) for Android 14+ W^X safety.
   - Calls `System.load(file.absolutePath)` before the first `OrtEnvironment.getEnvironment()` call.
   - *(Android 14+ note)* Verify `System.load` behavior on target Android API 34–36 devices (some OEMs/SELinux policies restrict loading `.so` from writable app data; fallback option is shipping a separate **Flavor** `slim` vs `full` APK if `System.load` is restricted on any target ROM).
4. Update `AutomixModels.kt` / Settings UI so enabling Automix or Karaoke downloads **Runtime (13.6 MB) + Model** in one seamless progress bar.
5. Fallback when not installed: Automix falls back to standard crossfade (existing behavior); Karaoke shows **"Download Karaoke Pack"** prompt.

**Expected result**: **`~16–19 MB`** (`arm64-v8a`).

---

### Phase D — On-Demand Font Pack (**−7.9 MB**, Optional)
- Keep Android system default font (`Roboto` / device font) in the base APK.
- Move the 5 `sf_pro_display_*.otf` weights (~7.9 MB) into a single downloadable archive (`sentinel-fonts-sfpro.zip`) hosted on GitHub Releases / CDN.
- Add Settings → Appearance → **Download SF Pro Font Pack (7.9 MB)** toggle; verify SHA-256, extract into `filesDir/sentinel_packs/fonts/`, load via `Typeface.createFromFile(...)` in Compose theme.
- Default behavior when absent: cleanly uses system font with zero layout breakage.

**Expected result**: **`~14–16 MB`** (`arm64-v8a`) if combined with Phases A–C.

---

### Phase E — Storage & Settings UX (Single Unified Manager)
Add a clean **Optional Downloads** section in Settings showing:
- Installed / Not installed state + exact MB size
- One-tap **Download** (with progress bar & cancel) and **Remove** (frees space immediately)
- Wi-Fi only toggle for pack downloads
- Direct items:
  - **Automix & Karaoke Engine** (`~13.6 MB` runtime + optional beat/vocal/stem models)
  - **Wear OS Companion App** (`~2.4 MB`)
  - **SF Pro Display Fonts** (`~7.9 MB`)

---

## 4. Alternative / Fallback Option: Two Release Flavors
If Android 14–16 SELinux restricts `System.load()` from `filesDir` for `libonnxruntime.so`, use a clean dual-APK build matrix instead:
- **`Sentinel-lite-arm64-v8a.apk`** (**~14–18 MB**): No ONNX runtime, no embedded Wear APK, system fonts.
- **`Sentinel-full-arm64-v8a.apk`** (**~32–36 MB**): Everything built in (Automix, Karaoke, Wear OS, SF Pro fonts).

Both share the same `applicationId` and signing key, so users can switch between `lite` and `full` anytime without losing data.

---

## 5. Verification Checklist (When Implementing Later)
- [ ] Verify `prodRelease` APK size per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `universal`).
- [ ] Test installing `lite` / slim APK cleanly on a physical Android 14+ phone (no `UnsatisfiedLinkError` on launch).
- [ ] Test enabling Automix when runtime is missing → downloads, verifies SHA-256, activates without restart (or prompts cleanly).
- [ ] Test removing a downloaded pack → storage reclaimed, app still launches and plays music normally.
- [ ] Confirm `SentinelWear.apk` rename in `BundleWearApk` and `SelfUpdate`.
- [ ] Keep all third-party licenses/notices intact (`LICENSE`, `licenses/`, `native/third_party/`, `NOTICE.md`).

---

## 6. Apple-Style Music Haptics (Planned — No Implementation Yet)

Real-time song-synced haptic feedback driven directly from decoded PCM audio via a tiny passthrough Media3 `AudioProcessor` — **0 KB** native bloat, **no `RECORD_AUDIO` permission**, works on YouTube Music, lossless FLAC, local files, and offline downloads.

### Architecture
- **`MusicHapticsProcessor : BaseAudioProcessor()`** plugged into `PlaybackService.kt` alongside `spatialAudioProcessorA` / `spatialAudioProcessorB` (lines 2227–2235).
- **Bass / Kick detector**: 2-pole low-pass IIR (`20–120 Hz`) + rolling energy onset flux → fires `PRIMITIVE_THUD` / `PRIMITIVE_LOW_TICK` scaled dynamically (`0.25f..0.95f`) by hit energy.
- **Snare / Transient detector**: mid-band onset flux (`200–2500 Hz`) → fires crisp `PRIMITIVE_TICK` (`0.20f..0.70f`).
- **Adaptive threshold + cooldown (`~85–110ms`)**: keeps loud drops punchy instead of turning into a muddy buzz, while quiet verses still breathe.
- **Off-audio-thread dispatch**: dedicated `HandlerThread` calling `Vibrator.vibrate(effect, USAGE_MEDIA)` on API 33+ (tuned for flagship X-axis LRAs like Xiaomi 15T Pro; falls back gracefully on older motors).

### Settings & Safety
- Off by default (saves battery when unused).
- Intensity selector (`Subtle` / `Normal` / `Strong`).
- Mode selector (`Bass Only` / `Full Rhythm`).
- Auto-pauses when playback pauses, screen locks (optional), or Bit-Perfect USB DAC output is active.

---

## 7. Faster Song Loading Roadmap (Planned — No Implementation Yet)

Findings from inspecting `AudioCache.kt`, `StreamResolver`, and `PlaybackService.kt`:

1. **Test on R8-shrunk builds (`devBenchmark` / `prodRelease`) first**
   - Debug builds run Kotlin, InnerTubeX, and YouTube JS player extraction unoptimized/interpreted, making first-byte stream resolution noticeably slower (**~2–4× slower** than R8).
2. **Remember working InnerTube client & fast-fail refused clients**
   - Avoid retrying a refused player client on every track (which falls through to slow NewPipe extraction each time — see `AudioCache.kt:183`).
   - Persist the fastest working client per session with a short backoff for failed clients. *(Note: `StreamResolver.kt` already intercepts and short-circuits NewPipe's slow `/youtubei/v1/next` endpoint.)*
3. **Parallel source racing (hedged requests)**
   - When multiple sources are enabled, start the fallback stream lookup after a short hedge delay (`~400–600ms`) instead of waiting for source #1 to fully fail/timeout.
4. **Earlier pre-warming / prefetch**
   - Currently `PlaybackService.kt:1280` only calls `prefetchAround(exoPlayer)` when `isPlaying == true`.
   - Trigger `prefetchDirect` for the next track / top visible queue item as soon as a queue is prepared so URL resolution runs before the tap.
5. **Initial ExoPlayer buffer check**
   - Verified `START_PLAYBACK_MS` in `PlaybackService.kt:12020` is **already `500ms`** (`RESUME_PLAYBACK_MS = 2_000ms`), so ExoPlayer startup buffering is not the bottleneck — focus on URL resolution & `probe()` latency instead.
6. **Persistent HTTP/2 & QUIC connection reuse**
   - Pre-connect/keep-alive TLS sessions to YouTube media CDN (`*.googlevideo.com`) to save 150–300ms TLS handshake on cold song switches.

---

## 8. Live Status Summary & Next Items

### Completed
- [x] **R8 `devBenchmark` CI & size measurement**: `100 MB` (`devDebug`) → **`46.0 MiB`** (`Sentinel-r8-v4.apk`, −54%)
- [x] **`android.yml` cache upgrade**: `gradle/actions/setup-gradle@v4` + `--build-cache` + `setup-java@v5`
- [x] **Wear OS unbundled in CI & renamed**: `-Pbitchord.bundleWear=false`, `BitChordWear.apk` → `SentinelWear.apk`
- [x] **UI & Media fixes (`b9ccd143`)**: `CoilBitmapLoader` for Dynamic Island/notification thumbnails, rounded-square `MiniPlayer` with continuous left/right swipe carousel, removed volume bar & lyrics language/translate controls, shimmer quality badges

### Still Planned (Not Done Yet)
- [ ] **Phase A (finish)**: Create `sentinel-release.jks` + GitHub Actions secrets for signed `prodRelease`
- [ ] **Phase B (finish)**: On-demand Wear OS APK download button inside Settings → Wear OS
- [ ] **Phase C**: On-demand `libonnxruntime.so` (**−13.6 MB** → ~32 MB)
- [ ] **Phase D**: On-demand SF Pro font pack (**−7.92 MB** → ~24 MB)
- [ ] **Phase E**: Unified Optional Downloads manager in Settings
- [ ] **Section 6**: Apple-style Music Haptics (`MusicHapticsProcessor`)
- [ ] **Section 7**: Faster song loading (working InnerTube client cache + earlier prefetch)
- [ ] **Section 8 (Badge honesty)**: Split shimmering badge labels so real `NerdStats.isDolbyAtmos` streams show **`Dolby Atmos`** (`ic_dolby_atmos`) while the in-app `SpatialAudioProcessor` toggle shows **`Spatial Audio`** (separate label, never mislabeled as Dolby Atmos)

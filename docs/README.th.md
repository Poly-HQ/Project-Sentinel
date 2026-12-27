<div align="center">

<br/>

<img src="../assets/sentinel-banner.gif" alt="Project Sentinel Banner" width="800" />

<br/><br/>

<img src="../Logo.png" alt="Project Sentinel app icon" width="160" />

# Project Sentinel

### แอปฟังเพลง Android ที่ดีที่สุด — สร้างมาเพื่อสาย Audiophile, วิศวกร และเพื่อน

<br/>

[![Release](https://img.shields.io/github/v/release/Poly-HQ/Project-Sentinel?style=for-the-badge&color=a855f7&labelColor=0d1117)](https://github.com/Poly-HQ/Project-Sentinel/releases/latest)
[![License](https://img.shields.io/github/license/Poly-HQ/Project-Sentinel?style=for-the-badge&labelColor=0d1117)](../LICENSE)
[![Android](https://img.shields.io/badge/Android-13%E2%80%9316-3ddc84?style=for-the-badge&logo=android&logoColor=white&labelColor=0d1117)](https://github.com/Poly-HQ/Project-Sentinel/releases/latest)
[![Upstream](https://img.shields.io/badge/Upstream-BitChord-a855f7?style=for-the-badge&labelColor=0d1117)](https://github.com/kushagrasinghx/BitChord)

<br/>

[English](../README.md) &nbsp;|&nbsp; **ภาษาไทย (Thai Docs)**

<br/>

</div>

> [!CAUTION]
> **เพื่อการศึกษาและวิจัยเท่านั้น — ข้อจำกัดความรับผิดชอบทางกฎหมาย (Legal Disclaimer)**
>
> **Project Sentinel** เป็นโปรเจกต์แยก (Fork) อิสระที่ไม่แสวงหาผลกำไรจาก [BitChord](https://github.com/kushagrasinghx/BitChord) พัฒนาและดูแลโดย **Poly-HQ** เพื่อ **การศึกษา การวิจัยส่วนบุคคล และการเรียนรู้ด้านวิศวกรรมซอฟต์แวร์เท่านั้น**
> - โปรเจกต์นี้ **ไม่มีส่วนเกี่ยวข้อง ไม่ได้รับการรับรอง ไม่ได้รับการสนับสนุน และไม่เชื่อมโยงกับ Google LLC, YouTube, YouTube Music, Spotify, Apple Inc., Samsung หรือผู้พัฒนา BitChord ต้นฉบับแต่อย่างใด**
> - เครื่องหมายการค้า ชื่อบริการ และโลโก้ของบุคคลที่สามทั้งหมดเป็นทรัพย์สินของเจ้าของสิทธิ์นั้นๆ
> - **Poly-HQ และผู้ร่วมพัฒนาไม่รับผิดชอบทางกฎหมายใดๆ ทั้งสิ้น** ต่อการนำซอฟต์แวร์นี้ไปใช้งาน เผยแพร่ หรือดัดแปลง หากผู้ถือสิทธิ์มีข้อกังวลใดๆ สามารถเปิด Issue หรือติดต่อเจ้าของ Repository ได้โดยตรง

---

## ✨ ฟีเจอร์หลัก (สรุปเข้าใจง่าย)

- **NFC Tap-to-Share**: แตะโทรศัพท์ Android สองเครื่องเข้าด้วยกันเพื่อส่งเพลง ศิลปิน อัลบั้ม หรือเพลย์ลิสต์ พร้อมแอนิเมชัน AGSL สไตล์ Apple NameDrop/AirDrop และซิงค์เสียงผ่าน Wi-Fi ให้ตรงจังหวะเป๊ะ
- **หน้าเล่นเพลงและเนื้อร้องสไตล์ Apple Music**: เนื้อร้องซิงค์ตามคำ/บรรทัด, ปกเคลื่อนไหว (Spotify/Apple Music Canvas), พื้นหลัง Ambient Shader, และโหมดเต็มจอ/แนวนอน
- **AutoMix & ระบบเสียงความละเอียดสูง**: มิกซ์ข้ามเพลงตรงจังหวะ (Crossfade), ระบบประมวลผลเสียงความแม่นยำสูง, รองรับ USB DAC และเอฟเฟกต์เปลี่ยนปกแบบออร์แกนิก
- **TV Karaoke Cast**: ส่งหน้าคาราโอเกะเต็มจอ (พร้อมเนื้อร้อง ปกเคลื่อนไหว และพื้นหลัง WebGL) ขึ้นเบราว์เซอร์ของทีวีผ่าน Wi-Fi ในบ้าน ไม่ต้องง้อ Chromecast
- **Liquid Glass (`PrismalGlass`)**: เอฟเฟกต์กระจกหักเหแสงแบบเรียลไทม์ด้วย Android RuntimeShader (เปิด/ปิดได้)

---

## 📲 วิธีติดตั้ง

1. เข้าไปที่หน้า [**Latest Release**](https://github.com/Poly-HQ/Project-Sentinel/releases/latest)
2. ดาวน์โหลดไฟล์ APK สำหรับเครื่องของคุณ (`arm64-v8a`):
   - **`Sentinel-prod-arm64-v8a-release.apk`** — เวอร์ชันเต็ม (ครบทุกฟีเจอร์: เอฟเฟกต์, Canvas, AutoMix, NFC Tap-to-Share, TV Karaoke)
   - **`Sentinel-lite-prod-arm64-v8a-release.apk`** — เวอร์ชันเบาสำหรับเครื่องที่ RAM น้อย
3. เปิดไฟล์ `.apk` ที่โหลดมาบนมือถือ Android แล้วกดอนุญาต **"ติดตั้งแอปที่ไม่รู้จัก"** หากระบบถาม
4. *(สำหรับใช้ NFC Tap-to-Share)*: เปิด **NFC** ทั้งสองเครื่อง และเชื่อมต่อ **Wi-Fi วงเดียวกัน** เพื่อให้เสียงซิงค์ตรงกันระดับเสี้ยววินาที

---

<br/>

# 🔬 เจาะลึกสำหรับสาย Nerd (สถาปัตยกรรมและระบบภายใน)

ส่วนนี้สรุปรายละเอียดเชิงลึกของโค้ด Shader โปรโตคอลเครือข่าย และระบบเสียงภายใน **Project Sentinel**

---

## 1. ระบบ NFC Tap-to-Share & Beat-Locked LAN Sync

Sentinel ใช้ระบบ **ISO-DEP Host Card Emulation (HCE)** ร่วมกับ **Ktor CIO WebSocket** (`com.music.bitchord.nfc`):

### 1.1 การจับมือผ่าน HCE APDU (`SentinelNfcHceService` & `NfcTapProtocol`)
- **Custom AID**: `F0 53 45 4E 54 49 4E 45 4C 01` (`"SENTINEL\x01"`)
- **ฝั่งส่ง (Sender)**: เรียก `CardEmulation.setPreferredService(activity, SentinelNfcHceService)` เพื่อให้เครื่องที่กำลังเล่นเพลงหรือเปิดหน้าศิลปิน/อัลบั้ม/เพลย์ลิสต์ทำงานเป็น HCE Card ได้ตลอด
- **ฝั่งรับ (Receiver)**: ใช้ `NfcAdapter.enableReaderMode` (`NFC_A | NFC_B | NFC_F | NFC_V | SKIP_NDEF_CHECK | NO_PLATFORM_SOUNDS`)
- **การส่งข้อมูลแบบแบ่ง Chunk**:
  - `SELECT_APDU` (`00 A4 04 00 0A <AID> 00`) เชื่อมต่อและสั่งสั่น Haptic ตอนแตะ
  - `GET_PAYLOAD` (`80 01 <chunk> 00`) ส่ง JSON (`TapSharePayload`) ทีละก้อน (`61 00` ยังมีต่อ / `90 00` จบ) พร้อมข้อมูล `videoId`, `posMs`, `lanSyncUrl`, `browseId`, `browseType`, `partyCode`
  - `ACK_BURST` (`80 02 ...`) ส่งชื่อเครื่องฝั่งรับกลับไปให้ฝั่งส่ง เพื่อเริ่มแอนิเมชัน 3 จังหวะพร้อมกันทั้งสองเครื่อง
- **แชร์เพลย์ลิสต์ในเครื่อง**: หากแชร์ `local:playlist:*` ฝั่งส่งจะเปิด HTTP Endpoint ชั่วคราว (`/playlist`) บน LAN ให้ฝั่งรับดึงรายการเพลงไปบันทึกลง `LocalPlaylistStore`

### 1.2 การซิงค์นาฬิกาและล็อกจังหวะ (`NfcTapSync`)
- **ใช้ Monotonic Clock**: ใช้ `SystemClock.elapsedRealtime()` แทน `System.currentTimeMillis()` เพื่อไม่ให้การปรับเวลาอัตโนมัติของเครือข่ายมาทำให้จังหวะเพี้ยน
- **คำนวณ Offset ด้วยค่า RTT ที่ดีที่สุด**: ฝั่งรับยิง `ping` 7 ครั้งรวด (ห่างกัน 35ms) คัดเอา **3 ค่าที่ RTT ต่ำที่สุด** (`<= 350ms`) มาเฉลี่ยหาค่าต่างของนาฬิการะหว่างสองเครื่อง
- **โหลดแบบหยุดรอแล้วมาเจอกัน (Paused Prepare + Meet Point)**:
  1. ฝั่งรับเรียก `MediaController.prepareSongsPaused()` เพื่อโหลดเพลงค้างไว้ที่ตำแหน่งของฝั่งส่งจนกว่าจะขึ้น `Player.STATE_READY`
  2. ฝั่งรับส่ง `{"t":"ready"}` ไปถามฝั่งส่ง
  3. ฝั่งส่งตอบกลับด้วย `meetPos = pos + 480ms` และ `meetAt = hostNow + 480ms`
  4. ฝั่งรับ `seekTo(meetPos)` ขณะหยุดชั่วคราว รอจนถึงเวลา `meetAt` แล้วค่อยสั่ง `play()` พร้อมกัน
- **ลูปปรับความเร็วอัตโนมัติ (Drift Lock)**:
  - เช็กความต่างทุก `220ms` พร้อมฟิลเตอร์ EMA (`0.52 * prev + 0.48 * raw`)
  - **Deadband (`<= 15ms`)**: ล็อกความเร็วที่ `1.00x`
  - **Soft Lock (`24ms – 220ms`)**: ปรับความเร็ว ExoPlayer เบาๆ ระหว่าง `0.95x – 1.05x` โดยไม่เปลี่ยน Pitch เพื่อให้เสียงค่อยๆ ไหลมาตรงกันแบบเนียนๆ
  - **Hard Seek (`> 220ms` ติดกัน 2 รอบ)**: สั่ง `seekTo` ใหม่พร้อมคูลดาวน์ `2.2s`

---

## 2. NameDrop / iOS 17 AirDrop AGSL Shader (`NfcGlowWarpOverlay.kt`)

เขียนด้วย **Android 13–16 `RuntimeShader` (AGSL)** ที่ 60–120fps:

- **`NAMEDROP_AIRDROP_SHADER`**:
  - **Black-Hole Pinch ด้านบน**: ใช้ `pow(1.0 - uv.y, 5.0)` บีบภาพเข้าหาจุดบนสุด + `diskBlur` 13 จุด + แสงสีขาวที่ขอบบนและมุมซ้าย/ขวา
  - **Water-Lens Ripple**: พอร์ตสมการคลื่นหักเหแสงจาก `cyrilzakka/NameDrop` (`scaleDiff = 1.0 - pow(abs(diff * 7.2), 0.78)`) พร้อมขยายแสงเฉพาะขอบคลื่น
- **`EDGE_BLUR_CARD_SHADER`**:
  - ใช้ `sdRoundRect` (Signed Distance Field) เพื่อเบลอและเฟด **เฉพาะขอบนอก** ของการ์ดหน้าต่างเพลง (`~128dp × 232dp`) โดยที่ภาพปกตรงกลางยังคงคมชัด
- **MiniPlayer Impact & Liquid Glass**:
  - ตอนการ์ดตกกระทบ `MiniPlayer` จะเด้งแบบเจลลี่ (`scaleX = 1.095f`, `scaleY = 0.85f`), สว่างวาบที่ขอบ, ส่งแสงเข้าไปสะท้อนใน `PrismalGlass` (ถ้าเปิดไว้), และเปลี่ยนปกด้วย `androidAutoMixIncomingReveal`

---

## 3. ระบบเสียง, AutoMix & DSP

- **`PrecisionAudioSink`**: ครอบ `AudioSink` เพื่อติดตามความหน่วงของฮาร์ดแวร์, ดีเลย์ของ Karaoke DSP และจุดตัดต่อของ Dual-Deck Loop Mix
- **Dual-Deck AutoMix (`CrossfadeController` & `PlaybackService`)**: ใช้ `ExoPlayer` สองตัว (`player` / `spare`) สลับกันมิกซ์เพลงตรงจังหวะ พร้อม AGSL Mask (`LiveAutoMixMask`, `OutgoingStillRevealMask`)
- **รองรับ USB DAC โดยตรง**: ดักจับปุ่มปรับเสียง (`DacVolumeKeys`) เมื่อต่อ DAC ตรงผ่าน USB

---

## 4. TV Karaoke Cast (`TvKaraokeServer` & `TvKaraokeWebPage`)

- **ไม่ต้องลงแอปบนทีวี**: เปิด Ktor HTTP + WebSocket Server บน Wi-Fi (ข้าม VPN/Tailscale) พร้อมระบบค้นหา Samsung Tizen TV ผ่าน SSDP และสแกนพอร์ต `8001`
- **WebGL 1.0 Ambient & AMLL Lyrics**: แสดงพื้นหลัง Ambient, ปกเต็มจอ, พร็อกซีวิดีโอ `/canvas` (HLS เป็น fMP4) และเนื้อร้องสไตล์ Apple Music บนเบราว์เซอร์ทีวี

---

<div align="center">

สร้างด้วย ❤️ โดย **Poly-HQ** ([@itzrealx2sad](https://github.com/itzrealx2sad))

</div>

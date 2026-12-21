# VLC Pro — Android Video Player

A fast, modern, privacy-first video player for Android. **100% offline, zero ads,
zero third-party runtime libraries** — built entirely on Android's native media
framework, which is why the whole APK is only **~196 KB** and plays video with
hardware acceleration (minimal CPU/battery use).

![minSdk 21](https://img.shields.io/badge/minSdk-21-green) ![targetSdk 34](https://img.shields.io/badge/targetSdk-34-blue) ![APK size](https://img.shields.io/badge/APK-196%20KB-brightgreen)

---

## 📦 Install

1. Copy `dist/VLC-Pro-v1.0.1.apk` to your Android phone (USB, cloud drive, etc.).
2. On the phone, open the APK file (a file manager works).
   Android will ask you to allow installs from that source → **Allow**.
3. Tap **Install**. Done — the app appears as **VLC Pro** in your launcher.

> The APK is signed (v1 + v2 + v3 signature schemes) with the debug key in
> `keys/debug.keystore`, so it installs and updates normally on any device
> running **Android 5.0 (API 21)** or newer.

### Uninstall

Long-press the **VLC Pro** icon → **App info** → **Uninstall**.
(Or: Settings → Apps → VLC Pro → Uninstall.) Uninstalling removes the app and
its settings/resume data; your video files are never touched.

### Open with

The player registers itself for **every `video/*` MIME type** (and file/content
URIs without a MIME type), so you can share any video from any file manager or
gallery to *VLC Pro*, or pick it as the default player.

---

## ✨ Features

### Library
- **Videos / Folders / Continue** tabs, list **or** grid layout
- Async hardware-accelerated **thumbnails** with a small memory cache
- Sort by date, name, size, duration (ascending/descending) + live **search**
- **Continue watching** with per-file resume positions and progress bars
- Long-press actions: *Play, Details, Share, Open with…, Delete* (Android 11+
  uses the system trash request — no scary permissions)
- Details sheet with resolution, bitrate, codec, path (via `MediaMetadataRetriever`)

### Player
- **Hardware-decoded** playback via `MediaPlayer` (low resource usage)
- **Gestures**: swipe left = brightness · swipe right = volume ·
  horizontal swipe = seek with scrub preview · double-tap left/right = ±10/15/30 s ·
  tap = show/hide controls — all sensitivity-adjustable
- **Lock mode**, auto-hiding modern controller, seek bar with time bubble
- **Aspect modes**: fit (letterbox) / crop-to-fill
- **Playback speed** 0.25× – 4× (Android 6+)
- **Audio track** selection (multi-language files)
- **Picture-in-Picture** (Android 7+)
- **Sleep timer** (15/30/45/60/90 min or end-of-video)
- **Resume** automatically, ask, or off — per file
- **Background playback** with a media notification
  (play/pause · previous · next · close)
- Headset/audio-focus handling (pauses on call, ducks on transient loss)
- Keyboard / D-pad / media-key support

### Subtitles
- Sidecar **`.srt` · `.vtt` · `.ass` · `.ssa`** files next to your video
  (auto-detected, multiple files selectable)
- Sync adjust (±500 ms steps), size, color, background, top/bottom position
- Encoding: auto-detect (UTF-8/UTF-16/GBK/1251…) or manual override

### Audio quality
- **Volume boost** up to +15 dB (`LoudnessEnhancer`)
- **Equalizer** with the device's presets (Normal, Rock, Jazz, Pop…)
- **Bass boost** and **Virtualizer** (when the device supports them)
- All effects attach to the playback session and release cleanly

### Settings & extras
- Themes: **Dark · AMOLED black · Light**, 7 accent colors
- Decoder info screen (every HW/SW codec on the device via `MediaCodecList`)
- Double-tap interval, gesture sensitivity, max-volume limiter,
  keep-screen-on, orientation lock, auto-next…

---

## 🎞 Format support

Playback uses the device's native media framework — the same engine behind the
system gallery — so **anything your phone decodes natively plays here**:

| Containers | Codecs (video) | Codecs (audio) |
|---|---|---|
| MP4, MKV, WebM, AVI, MOV, 3GP/3G2, TS/MTS, MPG/MPEG, FLV, M4V… | H.264, H.265/HEVC, VP8, VP9, AV1*, MPEG-2/4, DivX/XviD* | AAC, MP3, FLAC, Opus, Vorbis, AC-3, E-AC-3, PCM, AMR… |

\* depending on device hardware. The **Decoder info** screen in Settings lists
exactly what your phone supports. Files with an exotic codec show a friendly
error with **Retry** instead of crashing.

---

## 🛠 Building from source

The build is fully offline-capable: tools come from npm + GitHub, not from
Google's SDK servers.

```bash
# prerequisites: node/npm, git, a Java runtime (JAVA_HOME set)
./scripts/fetch-tools.sh   # aapt2, javac, d8, apksigner, android.jar, keystore
./build.sh                 # res -> R.java -> javac -> d8 -> merge -> sign
# result: dist/VLC-Pro-v1.0.1.apk
```

Pipeline: `aapt2 compile/link` → `javac (OpenJDK 8, bootclasspath android.jar)`
→ `d8 (R8)` → dex merged into APK → `apksigner` (v1+v2+v3).

### Project layout

```
app/AndroidManifest.xml     manifest (activities, service, permissions, intent-filters)
app/res/                    layouts, vector icons, themes, strings, PNG launcher icons
app/src/com/vlcpro/player/  Java sources (no AndroidX, no external libraries)
  MainActivity.java         library (videos/folders/continue, search, sort, delete)
  PlayerActivity.java       player UI, gestures, menus, PiP, sleep timer
  SettingsActivity.java     full settings screen
  DecodersActivity.java     device codec list
  service/PlaybackService.java   MediaPlayer owner + background playback + notification
  player/SubtitleEngine.java     SRT/VTT/ASS parsing + overlay rendering
  audiofx/AudioEffects.java     EQ / boost / bass / virtualizer
scripts/fetch-tools.sh      offline toolchain bootstrap
build.sh                    the6-step build pipeline
keys/debug.keystore         signing key (same key = upgradable installs)
dist/VLC-Pro-v1.0.1.apk     ready-to-install build
```

## 🔒 Privacy

No INTERNET permission. No analytics, no ads, no telemetry. The app only reads
your local video files and stores resume positions/preferences in private
SharedPreferences.

## License

Built with Android framework APIs (Apache-2.0). Build tools used: aapt2 (AOSP),
Eclipse/javac, R8/D8 (Google, Apache-2.0), apksigner (AOSP) — none are linked
into the APK.

<div align="center">

# PrismWall

**A modern Android live wallpaper & rotation engine for images, animated GIF/WebP, and videos — built for stability, low power draw, and foldable dual-screen devices.**

English | [简体中文](README.zh-CN.md) | [日本語](README.ja.md)

![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-4285F4?logo=jetpackcompose&logoColor=white)
![Media3](https://img.shields.io/badge/Video-Media3%20ExoPlayer-FF6F00)
![OpenGL ES](https://img.shields.io/badge/Renderer-OpenGL%20ES%202.0-5586A4)
[![License: MITNC-1.1](https://img.shields.io/badge/License-MITNC--1.1-blue)](LICENSE)

</div>

---

## Overview

**PrismWall** is a clean, modern alternative to classic Android wallpaper rotators (such as *Wallpaper Changer*), rebuilt from the ground up with **Kotlin**, **Jetpack Compose (Material 3)**, **Room**, **DataStore**, **OpenGL ES 2.0**, and **AndroidX Media3 (ExoPlayer)**.

Static images, animated GIF/WebP, and hardware-decoded videos share a single unified GPU rendering pipeline — allowing seamless mixed-media albums, real-time visual grading, non-destructive dual-screen cropping, and zero-flicker rotation without leaving live wallpaper mode.

---

## Features

### Mixed-Media Albums & Library Sync
- **Unified Media Support**: Mix static images (`JPEG`, `PNG`, `WebP`, `HEIC`, `AVIF`), animated images (`GIF`, animated `WebP`), and Android-decodable videos (`MP4/H.264/HEVC/AV1`, `WebM`, `MKV`, `MOV`, `3GP`) inside the same album.
- **Native System Photo Picker**: Pick multiple photos and videos directly via Android's `PickMultipleVisualMedia` gallery picker (with automatic `ACTION_PICK` fallback on older devices).
- **Folder Auto-Sync (SAF)**: Link local folders via Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`), with one-tap manual rescan and scheduled periodic background rescanning (`WorkManager`) reporting exact `+added / -removed` diffs.
- **Share to Album**: Share single or multiple photos/videos from any app directly into a PrismWall album, with automatic local persistence fallback for non-persistable temporary URIs and orphan cleanup on deletion.
- **Non-Destructive Management**: Renaming or deleting albums/items inside PrismWall never modifies or deletes original user files on device storage.

### Foldable & Dual-Screen First (Cover & Inner Screens)
- **Per-Item & Per-Album Screen Targeting**: Set any wallpaper or album to **All screens**, **Cover only**, or **Inner only**.
- **Independent Rotation State**: When single-screen restrictions exist, cover and inner screens maintain independent wallpaper slots and rotate without cross-contamination; when unrestricted, both screens stay effortlessly in sync.
- **Non-Destructive Dual-Screen GPU Framing**: Define separate aspect-locked crop boxes (e.g., `9:21` cover and `10:11` unfolded inner) for **both images and videos** without duplicating files or re-encoding video. Folding or unfolding switches the GPU UV crop region (`uCropRect`) instantaneously with zero video reload.
- **Adaptive Material 3 UI**: Automatically switches between `NavigationBar` on compact/cover screens and `NavigationRail` on expanded/unfolded screens (`>= 600dp`), supporting Android 12+ Dynamic Color and full English / Simplified Chinese localization.

### Unified OpenGL ES 2.0 + Media3 Video Engine
- **Zero-Copy Hardware Video Pipeline**: Media3 `ExoPlayer` renders hardware-decoded frames directly into `SurfaceTexture` (`GL_TEXTURE_EXTERNAL_OES`) through the same shader pipeline used for `GL_TEXTURE_2D` images.
- **Display & Real-Time GPU Visual Controls** (apply equally to images, GIFs, and videos):
  - **Scaling Modes**: Fill (center crop), Fit (letterbox), **Fit with live Ambient Blur**, Stretch, and Original center.
  - **Home Screen Parallax** scrolling and **Smooth Crossfade Transitions** (`0–1500 ms`).
  - **Real-Time Grading**: Darken overlay (for icon legibility), Brightness, Saturation, Hue rotation, and Blur — with live preview in Settings.
- **Flexible Video Controls** (global defaults + per-video overrides):
  - **Segment Trimming** via Media3 `ClippingConfiguration` (no re-encoding).
  - **Playback Speed** (`0.25x – 2.0x`).
  - **Mute / Volume** (never steals audio focus from music, podcasts, or calls).
  - **Loop Behavior**: Loop continuously or **auto-advance to next wallpaper after N loops**.
  - **Material You `WallpaperColors`**: Extracts dynamic theme colors from both images and video keyframes.

### Triggers, Conditional Rules & System Integrations
- **Rotation Triggers**: Scheduled interval (minutes / hours / days), on lock screen unlock (`ACTION_USER_PRESENT`), on home screen double-tap, manual previous/next with history stack, smart least-played anti-repeat random order or sequential order, pause/resume, and optional static lock screen wallpaper sync.
- **Priority-Ordered Rules**: Automatically switch target albums by **Time schedule** (day-of-week masks & overnight ranges), **Location geofence** (GPS coordinates + radius), **Screen posture** (folded cover vs unfolded main), and **System dark/light theme**.
- **System Entry Points**:
  - Configurable **Home Screen Widget** (Next, Previous, Pause/Resume, Next Album, Switch to Specific Album, Open Current File, Open App).
  - **Quick Settings Tile** (`TileService`).
  - **App Shortcuts** (`Next wallpaper`, `Pause / Resume`, pinned shortcuts).
  - **Static Wallpaper Export** (apply current image or video keyframe statically to Home / Lock / Both).

---

## Battery & Stability Design

PrismWall is engineered to minimize battery draw and prevent OS/OEM process kills:

- **Static images draw at 0 fps when idle**: Event-driven OpenGL rendering draws only on transitions, parallax swipes, or settings changes.
- **Zero audio DSP wakeups when muted**: When muted, `DefaultTrackSelector` disables `C.TRACK_TYPE_AUDIO` and subtitle tracks completely instead of decoding audio at `volume = 0`.
- **Zero work while hidden or screen-off**:
  - Animated GIF/WebP loops stop immediately when invisible (`0 Hz` background CPU wakeups).
  - Rotation events triggered while hidden defer bitmap decoding and `ExoPlayer` startup until `onVisibilityChanged(true)`.
  - Videos pause immediately on `onVisibilityChanged(false)` / `ACTION_SCREEN_OFF`, and after 30 seconds hidden (or under memory pressure) release `ExoPlayer` and hardware `MediaCodec` buffers completely, resuming seamlessly from the saved timestamp when returning home.
  - Battery Saver mode freezes motion automatically via `ACTION_POWER_SAVE_MODE_CHANGED`.
- **No Doze alarm abuse**: Relies on Doze-respecting `WorkManager` + exact-sleep visibility timer + unlock catch-up, with zero persistent wake locks or AlarmManager Doze wakeups.
- **Crash & Reboot Resilience**: Post-crossfade previous textures shrink to `1×1` immediately; `onTrimMemory` clears UI thumbnail caches once backgrounded; all GL callbacks are exception-guarded; credential-encrypted storage is never touched during Direct Boot so Android does not reset the live wallpaper after reboot.

---

## External Automation API

Control PrismWall from **Samsung Modes & Routines**, **Tasker**, **MacroDroid**, or **ADB** via broadcast intents targeted at `com.prismwall.app/.integration.WallpaperActionReceiver`:

| Action | Extras | Description |
| :--- | :--- | :--- |
| `com.prismwall.app.action.NEXT` | — | Switch to next wallpaper |
| `com.prismwall.app.action.PREVIOUS` | — | Switch to previous wallpaper from history |
| `com.prismwall.app.action.PAUSE_RESUME` | — | Toggle rotation pause state |
| `com.prismwall.app.action.NEXT_ALBUM` | — | Cycle to next album |
| `com.prismwall.app.action.SWITCH_ALBUM` | `album_name` (String) or `album_id` (Long) | Switch to a specific album |

Example via ADB:

```bash
adb shell am broadcast \
  -a com.prismwall.app.action.SWITCH_ALBUM \
  --es album_name "Favorites" \
  -n com.prismwall.app/.integration.WallpaperActionReceiver
```

---

## Architecture

```text
app/src/main/java/com/prismwall/app/
├── domain/
│   ├── model/         # AppSettings, NormalizedCropRect, ScreenTarget, enums
│   └── engine/        # RotationCoordinator, RuleEvaluator, WallpaperSelector, RotationScheduler
├── data/
│   ├── local/         # Room entities, DAOs, PrismWallDatabase (with migrations)
│   ├── prefs/         # Jetpack DataStore SettingsRepository
│   ├── media/         # MediaInspector, FolderScanner (SAF), MediaBitmapLoader
│   └── repository/    # WallpaperRepository
├── engine/            # PrismWallpaperService, WallpaperGlRenderer (EGL14/GLES2), StaticWallpaperApplier
├── integration/       # Widget, QS Tile, Shortcuts, ShareReceiveActivity, BroadcastReceiver, Workers
└── ui/                # Material 3 Compose screens, ViewModel, adaptive Navigation, Coil video/GIF loader
```

---

## Building from Source

### Requirements
- **JDK 17**
- **Android SDK 35** (`platforms;android-35`, `build-tools;35.0.0`)

### Build & Test Commands

**macOS / Linux:**
```bash
export ANDROID_HOME=~/Android/Sdk
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

**Windows (PowerShell):**
```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

Generated APKs:
- Debug: `app/build/outputs/apk/debug/app-debug.apk`
- Release (R8 minified): `app/build/outputs/apk/release/app-release.apk`

---

## Permissions

| Permission | Purpose |
| :--- | :--- |
| `SET_WALLPAPER` | Apply live or static wallpapers |
| `RECEIVE_BOOT_COMPLETED` | Restore rotation and folder-sync schedules after reboot |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` / `READ_MEDIA_VISUAL_USER_SELECTED` | Optional media access for device gallery compatibility |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` / `ACCESS_BACKGROUND_LOCATION` | Optional — requested only if you create a location-based album rule |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional settings shortcut to prevent OEM deep-sleep restrictions |

---

## License

This project is licensed under the **MIT + No Capture License (MITNC-1.1)** (`SPDX-License-Identifier: LicenseRef-MITNC-1.1`, Source-Available). See [LICENSE](LICENSE) for the full text.

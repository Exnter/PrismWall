<div align="center">

# PrismWall

**面向现代 Android 与折叠屏设备的多格式动态壁纸轮换引擎 — 原生支持图片、动图与视频壁纸，兼顾高稳定性与低功耗。**

[English](README.md) | 简体中文 | [日本語](README.ja.md)

![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-4285F4?logo=jetpackcompose&logoColor=white)
![Media3](https://img.shields.io/badge/Video-Media3%20ExoPlayer-FF6F00)
![OpenGL ES](https://img.shields.io/badge/Renderer-OpenGL%20ES%202.0-5586A4)
[![License: MITNC-1.1](https://img.shields.io/badge/License-MITNC--1.1-blue)](LICENSE)

</div>

---

## 项目简介

**PrismWall** 是一款受经典应用 *Wallpaper Changer* 启发、采用现代 Android 技术栈从零构建的壁纸轮换与动态壁纸应用，基于 **Kotlin**、**Jetpack Compose (Material 3)**、**Room**、**DataStore**、**OpenGL ES 2.0** 与 **AndroidX Media3 (ExoPlayer)** 开发。

静态图片、动图（GIF / 动态 WebP）与硬件解码视频共享同一条 GPU 着色器渲染管线：支持在同一相册中自由混排图片与视频，无需退出动态壁纸即可完成平滑轮换、实时画质调色以及内外屏独立无损裁剪。

---

## 核心功能

### 混合媒体相册与文件夹同步
- **全格式混排**：支持静态图片（`JPEG`、`PNG`、`WebP`、`HEIC`、`AVIF`）、动图（`GIF`、动态 `WebP`）及系统可解码视频格式（`MP4/H.264/HEVC/AV1`、`WebM`、`MKV`、`MOV`、`3GP`）放入同一相册轮换。
- **拉起原生系统相册选择器**：通过 Android 原生 `PickMultipleVisualMedia` 一次性多选照片与视频（旧系统自动回退至 `ACTION_PICK` 图库选择）。
- **文件夹自动同步（SAF）**：通过存储访问框架关联本地文件夹，支持手动扫描与 `WorkManager` 定时自动扫描，精准汇报新增与移除数量。
- **系统分享直接导入**：在相册、浏览器或聊天软件中点击“分享”即可将单张或多张图片/视频直接添加到指定相册；遇到临时非持久化 URI 时自动落盘保底，移除项目时自动回收孤立缓存。
- **无损管理**：在应用内重命名或删除相册/壁纸条目，绝不修改或删除设备上的原始文件。

### 折叠屏与双屏深度适配（外屏 / 内屏）
- **单张与相册级屏幕指定**：每张壁纸和每个相册均可一键指定为 **`全部屏幕`**、**`仅外屏`** 或 **`仅内屏`**。
- **内外屏独立轮换**：存在单屏限定时，外屏与内屏各自维护当前壁纸与轮换状态，互不串屏；未设置单屏限定时，内外屏自动保持同步。
- **内外屏独立无损 GPU 裁剪（图片与视频通用）**：无需生成副本文件、无需视频重编码，可为同一张图片或视频分别框选外屏比例与内屏比例的显示区域；折叠或展开屏幕时由 OpenGL ES 实时切换采样区域（`uCropRect`），视频播放不中断、不重载。
- **自适应 Material 3 界面**：自动适配 Android 12+ 动态取色，宽屏展开时切换为侧边 `NavigationRail`，窄屏/外屏使用底部 `NavigationBar`，内置简体中文与英文界面。

### 统一 OpenGL ES 2.0 + Media3 视频引擎
- **零拷贝硬解管线**：Media3 `ExoPlayer` 硬解视频帧直接输出至 `SurfaceTexture`（`GL_TEXTURE_EXTERNAL_OES`），与静态图共用同一套着色器。
- **图片与视频统一的实时 GPU 视觉调节**：
  - **画面适配方式**：填充（居中裁剪）、适应（完整显示）、**适应并模糊填充背景（`FIT_BLUR`）**、拉伸填满、原始居中。
  - **桌面滑动视差滚动** 与 **可调时长淡入淡出过渡**（`0–1500 ms`）。
  - **实时调色**：壁纸变暗遮罩（提升图标可读性）、亮度、饱和度、色相偏移与背景模糊，设置页提供实时预览。
- **灵活的视频参数（全局默认 + 单视频独立覆盖）**：
  - **起止时间片段裁剪**（基于 Media3 `ClippingConfiguration`，免重编码）。
  - **倍速播放**（`0.25x – 2.0x`）。
  - **静音 / 音量调节**（不抢占音乐、播客或通话音频焦点）。
  - **播放完成行为**：持续循环，或**循环指定次数后自动切换下一张壁纸**。
  - **Material You 取色**：自动提取图片与视频关键帧色彩通知系统更新主题色。

### 轮换触发、条件规则与系统集成
- **多样触发方式**：定时轮换（分/时/天）、解锁锁屏切换（`ACTION_USER_PRESENT`）、主屏幕双击切换、防连续重复的均衡随机/顺序轮换、上一张历史回退、暂停/恢复、可选同步更新静态锁屏壁纸。
- **优先级条件规则**：支持按 **时间段**（工作日/周末/自定义及跨午夜时段）、**地理位置围栏**（GPS 坐标 + 半径）、**折叠屏形态**（外屏/内屏）以及 **系统深浅色模式** 自动切换目标相册。
- **丰富快捷入口**：
  - **可自定义桌面小组件**（下一张、上一张、暂停/恢复、下一个相册、切换指定相册、打开当前文件、打开应用）。
  - **下拉快捷设置磁贴（Quick Settings Tile）**。
  - **应用快捷方式（App Shortcuts）** 与 **静态壁纸应用**（主屏 / 锁屏 / 双屏）。

---

## 功耗与保活稳定性设计

PrismWall 针对日常续航与 OEM 后台限制做了专项优化：

- **静态壁纸静置时 0 fps 渲染**：OpenGL 引擎完全事件驱动，仅在切换过渡、滑动视差或调整参数时重绘。
- **静音视频彻底关闭音频解码**：静音时通过 `DefaultTrackSelector` 直接禁用 `C.TRACK_TYPE_AUDIO` 与字幕轨，避免音频解码器与 DSP 空转。
- **隐藏与息屏零后台负载**：
  - 动图（GIF/WebP）在不可见或息屏时立即停止解码与协程（`0 Hz` 唤醒）。
  - 息屏或应用内触发轮换时延迟到亮屏回到桌面再解码，不后台启解码器。
  - 切入其他应用或息屏时视频立即暂停；隐藏满 30 秒（或内存吃紧）后自动记录进度并彻底释放 `ExoPlayer` 与硬件 MediaCodec 缓冲，回到桌面秒级续播。
  - 监听系统省电模式自动定格动态画面。
- **尊重 Doze 休眠机制**：不持有常驻唤醒锁、不使用打断 Doze 的 `AlarmManager` 定时唤醒，结合 `WorkManager`、可见态精确等待与解锁补检实现准确切换。
- **防崩溃与防重启重置**：过渡结束立即将旧纹理收缩为 `1×1` 释放显存；`onTrimMemory` 主动清理相册缩略图缓存；GL 线程全量异常隔离；不在未解锁的 Direct Boot 阶段访问加密数据库，防止重启后动态壁纸被系统重置。

---

## 外部自动化广播接口

可通过 **三星“模式与日常程序”**、**Tasker**、**MacroDroid** 或 **ADB** 向 `com.prismwall.app/.integration.WallpaperActionReceiver` 发送以下广播：

| Action | 附加参数（Extras） | 说明 |
| :--- | :--- | :--- |
| `com.prismwall.app.action.NEXT` | — | 切换到下一张壁纸 |
| `com.prismwall.app.action.PREVIOUS` | — | 切换到上一张历史壁纸 |
| `com.prismwall.app.action.PAUSE_RESUME` | — | 暂停 / 恢复轮换 |
| `com.prismwall.app.action.NEXT_ALBUM` | — | 切换到下一个相册 |
| `com.prismwall.app.action.SWITCH_ALBUM` | `album_name`（String）或 `album_id`（Long） | 切换到指定相册 |

ADB 触发示例：

```bash
adb shell am broadcast \
  -a com.prismwall.app.action.SWITCH_ALBUM \
  --es album_name "精选" \
  -n com.prismwall.app/.integration.WallpaperActionReceiver
```

---

## 项目结构

```text
app/src/main/java/com/prismwall/app/
├── domain/
│   ├── model/         # AppSettings、NormalizedCropRect、ScreenTarget 与领域枚举
│   └── engine/        # RotationCoordinator、RuleEvaluator、WallpaperSelector、RotationScheduler
├── data/
│   ├── local/         # Room 实体、DAO 与 PrismWallDatabase（含平滑迁移）
│   ├── prefs/         # Jetpack DataStore 设置仓库
│   ├── media/         # MediaInspector、FolderScanner（SAF）、MediaBitmapLoader
│   └── repository/    # WallpaperRepository
├── engine/            # PrismWallpaperService、WallpaperGlRenderer（EGL14/GLES2）、StaticWallpaperApplier
├── integration/       # 桌面小组件、快捷开关、快捷方式、分享接收器、自动化广播、WorkManager
└── ui/                # Material 3 Compose 页面、ViewModel、自适应导航、Coil 视频/动图加载
```

---

## 本地构建与测试

### 环境要求
- **JDK 17**
- **Android SDK 35**（`platforms;android-35`、`build-tools;35.0.0`）

### 构建命令

**macOS / Linux：**
```bash
export ANDROID_HOME=~/Android/Sdk
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

**Windows（PowerShell）：**
```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

产物输出路径：
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`
- Release APK（已启用 R8 压缩）：`app/build/outputs/apk/release/app-release.apk`

---

## 权限说明

| 权限 | 用途 |
| :--- | :--- |
| `SET_WALLPAPER` | 应用动态壁纸或静态壁纸 |
| `RECEIVE_BOOT_COMPLETED` | 开机解锁后恢复定时轮换与文件夹自动扫描任务 |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` / `READ_MEDIA_VISUAL_USER_SELECTED` | 可选，兼容读取设备图库媒体元数据 |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` / `ACCESS_BACKGROUND_LOCATION` | 可选，仅在创建“地理位置规则”时申请 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 可选，提供一键跳转关闭厂商后台深度休眠限制的入口 |

---

## 许可协议

本项目采用 **MIT + No Capture License (MITNC-1.1)**（`SPDX-License-Identifier: LicenseRef-MITNC-1.1`，源码可用协议）。完整条款请参阅 [LICENSE](LICENSE)。

<div align="center">

# PrismWall

**静止画・アニメーション GIF/WebP・動画に対応したモダンな Android ライブ壁紙ローテーションアプリ。高い安定性・省電力設計・折りたたみ端末のデュアルスクリーンに最適化。**

[English](README.md) | [简体中文](README.zh-CN.md) | 日本語

![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-4285F4?logo=jetpackcompose&logoColor=white)
![Media3](https://img.shields.io/badge/Video-Media3%20ExoPlayer-FF6F00)
![OpenGL ES](https://img.shields.io/badge/Renderer-OpenGL%20ES%202.0-5586A4)
[![License: MITNC-1.1](https://img.shields.io/badge/License-MITNC--1.1-blue)](LICENSE)

</div>

---

## 概要

**PrismWall** は、定番の壁紙自動切替アプリ *Wallpaper Changer* の柔軟な機能を踏襲しつつ、**Kotlin**・**Jetpack Compose (Material 3)**・**Room**・**DataStore**・**OpenGL ES 2.0**・**AndroidX Media3 (ExoPlayer)** でゼロから再構築したモダンなライブ壁紙エンジンです。

静止画、GIF / アニメーション WebP、ハードウェアデコードされた動画を単一の GPU シェーダーパイプラインで統一描画することで、画像と動画の混在アルバム、リアルタイム色調補正、非破壊のデュアルスクリーン別トリミング、ちらつきのないスムーズな切替を実現します。

---

## 主な機能

### 混在メディアアルバムとフォルダ同期
- **マルチフォーマット対応**：静止画（`JPEG` / `PNG` / `WebP` / `HEIC` / `AVIF`）、アニメーション画像（`GIF` / アニメーション `WebP`）、Android で再生可能な動画（`MP4 (H.264/HEVC/AV1)` / `WebM` / `MKV` / `MOV` / `3GP`）を同じアルバム内で混在ローテーションできます。
- **Android 標準フォトピッカー採用**：`PickMultipleVisualMedia` によりシステム標準のギャラリーピッカーから写真・動画をまとめて複数選択可能（古い環境では `ACTION_PICK` へ自動フォールバック）。
- **ローカルフォルダ自動同期（SAF）**：Storage Access Framework でフォルダを紐付け、手動再スキャンおよび `WorkManager` による定期自動スキャン（追加・削除件数の差分反映）に対応。
- **共有メニューから直接追加**：ギャラリーやブラウザ等から単一／複数の写真・動画を PrismWall のアルバムへ直接インポート可能。永続化できない一時 URI は自動でアプリ内部へ退避コピーし、削除時に不要キャッシュを自動回収します。
- **元ファイルを変更しない安全な管理**：アプリ内でのアルバム・項目削除やリネームによって端末上のオリジナルファイルが削除・変更されることはありません。

### 折りたたみスマホ・デュアルスクリーン最適化
- **壁紙単体・アルバム単位の表示画面指定**：各壁紙およびアルバムごとに **全画面**・**カバー画面のみ**・**メイン画面のみ** をワンタップで指定可能。
- **カバー画面とメイン画面の独立ローテーション**：片側画面限定の項目・アルバム・ルールが設定されている場合、カバー画面とメイン画面それぞれで独立した壁紙状態を保持して切り替えます。
- **画像・動画共通の非破壊デュアルスクリーントリミング**：コピー画像の生成や動画の再エンコードを行わず、カバー画面用・メイン画面用それぞれの表示範囲（アスペクト比固定）を個別保存。開閉時は OpenGL ES の UV 領域（`uCropRect`）を即座に切り替えるため、動画再生が途切れません。
- **レスポンシブ Material 3 UI**：画面幅に応じて `NavigationBar`（カバー／縦画面）と `NavigationRail`（展開／ワイド画面）を自動切替。Android 12+ のダイナミックカラーにも対応しています。

### 統合 OpenGL ES 2.0 + Media3 動画エンジン
- **ゼロコピー・ハードウェア動画描画**：Media3 `ExoPlayer` のデコード出力を `SurfaceTexture`（`GL_TEXTURE_EXTERNAL_OES`）経由で GPU へ直接渡し、静止画（`GL_TEXTURE_2D`）と同じシェーダーで処理。
- **静止画・動画共通のリアルタイム画質調整**：
  - **スケーリングモード**：画面いっぱいに拡大（Fill）、全体表示（Fit）、**背景ぼかし付きフィット（`FIT_BLUR`）**、引き伸ばし（Stretch）、等倍中央（Original）。
  - **ホーム画面パララックス（視差スクロール）** と **クロスフェード切替**（`0–1500 ms`）。
  - **GPU カラーグレーディング**：暗さオーバーレイ（アイコン視認性向上）、明るさ、彩度、色相、ぼかしを設定画面のライブプレビュー付きで調整可能。
- **柔軟な動画設定（グローバル設定＋動画ごとの個別上書き）**：
  - **再生区間のトリミング**（Media3 `ClippingConfiguration` により無劣化・即時反映）。
  - **再生速度調整**（`0.25x – 2.0x`）。
  - **ミュート／音量設定**（音楽・動画・通話のオーディオフォーカスを奪いません）。
  - **ループ終了時の動作**：無限ループ、または **指定回数ループ後に次の壁紙へ自動切替**。
  - **Material You 動的カラー抽出**：静止画だけでなく動画キーフレームからも `WallpaperColors` を通知。

### 切替トリガー・条件ルール・システム連携
- **切替トリガー**：一定間隔（分／時間／日）、ロック解除時（`ACTION_USER_PRESENT`）、ホーム画面ダブルタップ、履歴対応の「前へ／次へ」、直前重複を防ぐ均等ランダム順／順番再生、一時停止・再開、ロック画面の静的壁紙同期（オプション）。
- **優先度付き自動切替ルール**：**時間帯**（曜日指定・深夜跨ぎ対応）、**位置情報ジオフェンス**（GPS 座標＋半径）、**画面状態**（折りたたみ／展開）、**システムテーマ**（ダーク／ライト）に応じて自動でアルバムを切り替え。
- **豊富なシステム統合**：
  - カスタマイズ可能な **ホーム画面ウィジェット**（次の壁紙／前の壁紙／一時停止・再開／次のアルバム／指定アルバム切替／現在のファイルを開く／アプリを開く）。
  - **クイック設定タイル（QS Tile）**。
  - **アプリショートカット** および **静的壁紙適用**（ホーム／ロック／両方）。

---

## 省電力・プロセス安定性設計

日常利用でのバッテリー消費とバックグラウンド強制終了（プロセス殺し）を抑える設計を採用しています：

- **静止画表示時はアイドル時 0 fps**：イベント駆動の OpenGL 描画により、トランジションやスクロール時以外は GPU を一切消費しません。
- **ミュート動画の音声デコード完全停止**：ミュート時は `DefaultTrackSelector` で `C.TRACK_TYPE_AUDIO` および字幕トラック自体を無効化し、音声 DSP の不要な稼働を防ぎます。
- **非表示・画面消灯時のゼロ負荷設計**：
  - GIF / WebP のアニメーションループは非表示・消灯時に即座停止（バックグラウンド起床 `0 Hz`）。
  - 非表示中に切替タイミングが来た場合はデコードを遅延し、ホーム画面復帰時（`onVisibilityChanged(true)`）に即時反映。
  - 他アプリ遷移や画面消灯（`ACTION_SCREEN_OFF`）で即一時停止し、非表示が 30 秒続く（またはメモリ逼迫時）と再生位置を保存して `ExoPlayer` とハードウェア `MediaCodec` バッファを完全解放。復帰時に元の位置から素早く再開します。
  - バッテリーセーバー有効時は `ACTION_POWER_SAVE_MODE_CHANGED` を受けて自動で動画を静止画表示に切り替え。
- **Doze に配慮したスケジューリング**：常時 WakeLock や Doze を強制解除する `AlarmManager` を使わず、`WorkManager`＋表示中のみの精密待機＋ロック解除時チェックで確実に切り替え。
- **クラッシュ・再起動耐性**：クロスフェード完了直後に旧テクスチャを `1×1` に縮小して VRAM を解放；`onTrimMemory` で UI サムネイルキャッシュを破棄；GL スレッドの例外を完全ガード；未ロック状態（Direct Boot）での暗号化ストレージ参照を避け、再起動後の壁紙リセットを防止します。

---

## 外部オートメーション連携（ブロードキャスト API）

**Samsung Modes & Routines**、**Tasker**、**MacroDroid**、**ADB** などから `com.prismwall.app/.integration.WallpaperActionReceiver` 宛てにブロードキャストインテントを送信して操作できます：

| Action | Extras | 動作 |
| :--- | :--- | :--- |
| `com.prismwall.app.action.NEXT` | — | 次の壁紙へ切替 |
| `com.prismwall.app.action.PREVIOUS` | — | 履歴から前の壁紙へ戻る |
| `com.prismwall.app.action.PAUSE_RESUME` | — | ローテーションの一時停止／再開 |
| `com.prismwall.app.action.NEXT_ALBUM` | — | 次のアルバムへ切替 |
| `com.prismwall.app.action.SWITCH_ALBUM` | `album_name` (String) または `album_id` (Long) | 指定したアルバムへ切替 |

ADB 実行例：

```bash
adb shell am broadcast \
  -a com.prismwall.app.action.SWITCH_ALBUM \
  --es album_name "Favorites" \
  -n com.prismwall.app/.integration.WallpaperActionReceiver
```

---

## アーキテクチャ構成

```text
app/src/main/java/com/prismwall/app/
├── domain/
│   ├── model/         # AppSettings, NormalizedCropRect, ScreenTarget, 各種列挙型
│   └── engine/        # RotationCoordinator, RuleEvaluator, WallpaperSelector, RotationScheduler
├── data/
│   ├── local/         # Room エンティティ, DAO, PrismWallDatabase (マイグレーション含む)
│   ├── prefs/         # Jetpack DataStore SettingsRepository
│   ├── media/         # MediaInspector, FolderScanner (SAF), MediaBitmapLoader
│   └── repository/    # WallpaperRepository
├── engine/            # PrismWallpaperService, WallpaperGlRenderer (EGL14/GLES2), StaticWallpaperApplier
├── integration/       # ウィジェット, QS タイル, ショートカット, 共有レシーバー, ブロードキャスト, Workers
└── ui/                # Material 3 Compose 画面群, ViewModel, アダプティブナビゲーション, Coil ローダー
```

---

## ビルドとテスト

### 必要環境
- **JDK 17**
- **Android SDK 35**（`platforms;android-35`, `build-tools;35.0.0`）

### ビルド手順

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

出力 APK：
- Debug: `app/build/outputs/apk/debug/app-debug.apk`
- Release（R8 最適化済み）: `app/build/outputs/apk/release/app-release.apk`

---

## 権限一覧

| 権限 | 用途 |
| :--- | :--- |
| `SET_WALLPAPER` | ライブ壁紙および静的壁紙の設定 |
| `RECEIVE_BOOT_COMPLETED` | 端末再起動後に定期ローテーションとフォルダ同期を再登録 |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` / `READ_MEDIA_VISUAL_USER_SELECTED` | 任意：ギャラリーメディア参照の互換性確保 |
| `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` / `ACCESS_BACKGROUND_LOCATION` | 任意：位置情報ルールを作成する場合のみ要求 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 任意：端末メーカー独自のバックグラウンド制限を解除するための設定ショートカット |

---

## ライセンス

本プロジェクトは **MIT + No Capture License (MITNC-1.1)**（`SPDX-License-Identifier: LicenseRef-MITNC-1.1`、ソースアベイラブルライセンス）の下で公開されています。全文は [LICENSE](LICENSE) を参照してください。

# Mozu for Android

[![Android](https://img.shields.io/badge/Android-9.0%2B%20(API%2028)-3DDC84?logo=android&logoColor=white)](#動作要件)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-blue)](#動作要件)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](#技術スタック)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2F%20Material%203-4285F4)](#技術スタック)

Android 端末単体・オフラインで動作する音声入力（ASR）と音声合成（TTS）の基盤アプリです（PC 版 `mozu` の Android 版）。  
単体アプリとして使えるだけでなく、Android OS の標準フレームワーク（IME / 音声認識 / テキスト読み上げ / テキスト選択メニュー）へ組み込むことで、どのアプリからでも自分の端末上で音声入出力を利用できます。

---

## 主な機能

### 1. どこでも音声入力キーボード（`InputMethodService`）
- 任意のアプリの入力欄からキーボード切替 1 タップで起動し、ローカルモデルで文字起こしして直接入力します。
- 無音検出（VAD）による文の自動区切り・自動確定に対応（無音時間は 0.5〜2.5 秒で調整可能）。
- 録音開始と同時に裏で ASR モデルをウォームアップし、初回待ち時間を抑えます。
- `⌫` 長押しによる連続削除、`⌨` タップで直前のキーボードへ復帰（長押しで IME 一覧）、Material 3 / Dynamic Color に対応。

### 2. OS 標準の音声認識差し替え（`RecognitionService` / `ACTION_RECOGNIZE_SPEECH`）
- Android の標準音声認識プロバイダとして Mozu を登録できます。
- Android 13（API 33）以降の連続音声認識（`EXTRA_SEGMENTED_SESSION`）と単発認識の両方に対応。
- オプションで **OpenAI 互換 Audio Transcriptions API**（`POST /v1/audio/transcriptions`）へのリモート送信にも対応しており、「ローカル」「リモート優先（失敗時ローカルへフォールバック）」「リモートのみ」を切り替えられます。PC 版 `mozu` や whisper.cpp、OpenAI / Groq 互換サーバーに接続可能です。

### 3. OS 標準のテキスト読み上げ差し替え（`TextToSpeechService`）
- Android の「テキスト読み上げの出力」に **Mozu** を設定することで、端末全体で `Irodori-TTS v5-Small` を利用できます。
- 話し方の指示（`instructions`）、話速（0.7x〜1.5x）、デコーダー切替（`fast-24k` / `w384-48k` / `w768-48k`）に対応。
- アプリ内からマイク録音または WAV ファイルを選んで音声プロファイル（`.voice.gguf`）を作成・リネーム・削除できるボイスクローン機能を備えています。

### 4. 選択テキストのワンタップ読み上げ（`ACTION_PROCESS_TEXT`）
- ブラウザやメモアプリなどで文字を範囲選択し、コンテキストメニューの「**Mozuで読み上げ**」からボトムシートで即座に読み上げられます。

### 5. メモリ管理（`EngineManager`）
- ASR・TTS ともに初回利用時にオンデマンドで読み込み、最終利用から一定時間（既定 5 分、1 / 3 / 5 / 10 分または無効に変更可）経過すると自動で解放します。
- `Application.onTrimMemory()` によるメモリ圧迫通知時にも未使用エンジンを解放します。

---

## 動作要件

- **OS**: Android 9.0（API 28）以上
- **CPU アーキテクチャ**: `arm64-v8a`
- **ストレージ**: 配置する ASR / TTS モデル分の空き容量（目安: 1〜2 GB 程度）
- **権限**: `RECORD_AUDIO`（音声入力・ボイスクローン録音）、`INTERNET`（ローカル TTS サーバー `127.0.0.1` および任意のリモート ASR 利用時）

---

## セットアップ

### 1. ビルドとインストール

ビルドには **JDK 21** と **Android SDK（API 36）** が必要です。

```bash
# Debug APK のビルド
./gradlew assembleDebug

# ユニットテストの実行
./gradlew testDebugUnitTest
```

Windows PowerShell では付属のヘルパースクリプトも利用できます。

```powershell
# ビルド
.\scripts\dev.ps1 -Action build

# USB 接続または指定した ADB 端末へビルド・インストール・起動
.\scripts\dev.ps1 -Action run
.\scripts\dev.ps1 -Action run -Device <serial-or-ip:port>
```

> `MOZU_ADB_DEVICE` 環境変数を設定しておくと `-Device` の指定を省略できます。

### 2. モデルファイルの配置

現在、モデルファイルは APK に同梱されていません。端末のアプリ専用外部ストレージへ手動で配置してください（リモート ASR のみを使う場合、ASR モデルの配置は不要です）。

- **ASR モデル配置先**
  ```text
  /sdcard/Android/data/dev.mozu.android/files/models/asr/
  ├─ cohere-encoder.int8.onnx
  ├─ cohere-decoder.int8.onnx
  └─ tokens.txt
  ```
- **TTS モデル配置先**
  ```text
  /sdcard/Android/data/dev.mozu.android/files/models/tts/
  ├─ pdd2-q8_0.gguf                  # 本体モデル（任意の .gguf）
  ├─ voices/
  │  └─ *.voice.gguf                 # 音声プロファイル（任意・アプリ内生成可）
  └─ cache/
     └─ Aratako--Semantic-DACVAE-Japanese-32dim-Fast-Decoder/
        └─ 33e334342605e2ae3374aea0a0da0b47a51da34c9f883fe07278762a8584db35/
           └─ fast-24k.gguf          # fast-24k デコーダーを使う場合
  ```

### 3. Android OS 連携の設定

アプリ内の **設定 → システム連携（権限・OS 連携設定）** から以下を有効化できます。

1. **マイク権限**の許可
2. **Mozu 音声キーボード**の有効化（画面キーボード設定）
3. **システムの読み上げ（TTS）**で優先エンジンに Mozu を選択
4. **OS の音声認識サービス**で Mozu を選択（任意）

---

## 技術スタック・プロジェクト構成

- **言語 / UI**: Kotlin 2.2, Jetpack Compose, Material 3（Dynamic Color 対応）
- **ASR 推論**: `sherpa-onnx`（Cohere Transcribe 2.0 Nano / INT8 ONNX）
- **TTS 推論**: `libirodori_cpu.so`（ローカル HTTP サーバー経由で PCM16 音声合成）
- **最小 / ターゲット SDK**: minSdk 28 / compileSdk & targetSdk 36

```text
app/src/main/java/dev/mozu/android/
├─ MozuApp.kt                    # Application / onTrimMemory
├─ MainActivity.kt               # ホーム / ボイス / 設定の 3 タブ構成
├─ data/
│  └─ MozuPrefs.kt               # SharedPreferences 設定ストア（AsrMode / TtsDecoder）
├─ engine/
│  ├─ EngineManager.kt           # ライフサイクル・アイドル自動解放・ローカル/リモート切替
│  ├─ AsrEngine.kt               # sherpa-onnx ローカル ASR 推論
│  ├─ RemoteAsrClient.kt         # OpenAI 互換 Audio Transcriptions API クライアント
│  ├─ TtsEngine.kt               # Irodori CPU プロセス管理・合成・ボイス管理
│  ├─ AudioPlayback.kt           # AudioTrack (MODE_STREAM) PCM16 再生
│  ├─ AudioRecorder.kt           # AudioRecord 生成ファクトリ
│  ├─ VoiceActivityDetector.kt   # プリロール付き VAD ステートマシン
│  └─ WavEncoder.kt              # PCM16 WAV エンコード・RMS 計算
├─ service/
│  ├─ VoiceImeService.kt         # 音声入力キーボード (InputMethodService)
│  ├─ ImeUi.kt                   # IME パレット・波形カスタムビュー
│  ├─ MozuRecognitionService.kt  # OS 標準音声認識 (RecognitionService)
│  ├─ RecognizeSpeechActivity.kt # ACTION_RECOGNIZE_SPEECH モーダルシート
│  ├─ MozuTtsService.kt          # OS 標準テキスト読み上げ (TextToSpeechService)
│  ├─ CheckVoiceDataActivity.kt  # TTS 音声データ確認
│  ├─ GetSampleTextActivity.kt   # TTS サンプルテキスト提供
│  └─ ReadTextActivity.kt        # ACTION_PROCESS_TEXT 読み上げシート
└─ ui/
   ├─ MozuTheme.kt               # Material 3 テーマ（Color / Typography / Shapes / Spacing）
   ├─ Components.kt              # 共通 M3 コンポーネント・波形ビジュアライザ
   ├─ HomeScreen.kt              # ボイスパッド（音声入力・編集・読み上げ）
   ├─ VoicesScreen.kt            # ボイス一覧・試聴・スタイル・話速設定
   ├─ SettingsScreen.kt          # ASR / TTS / メモリ / OS 連携 / 外観設定
   └─ VoiceCloneDialog.kt        # マイク録音・WAV からのボイス作成ダイアログ
```

---

## 現在の制約・今後の予定

- **モデル配布**: アプリ内からのモデルダウンロード機能（SHA-256 検証・レジューム・削除 UI）は未実装のため、現在は手動配置が必要です。
- **リリースビルド**: 公開向けのリリース署名設定および同梱ネイティブライブラリ・モデルのライセンス整理は今後対応予定です。

---

## ライセンス

リポジトリ公開にあわせてライセンスファイル（`LICENSE`）を追加予定です。利用する音声認識・音声合成モデルおよびネイティブライブラリ（`sherpa-onnx`、`irodori-cpu` 等）については、それぞれの配布元ライセンスに従ってください。

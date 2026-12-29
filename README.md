# Mozu for Android

[![Android](https://img.shields.io/badge/Android-9.0%2B%20(API%2028)-3DDC84?logo=android&logoColor=white)](#動作要件)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-blue)](#動作要件)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white)](#技術スタック)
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
- オプションで **OpenAI 互換 Audio Transcriptions API**（`POST /v1/audio/transcriptions`）へのリモート送信にも対応しており、「端末内」「サーバー優先（つながらないときは端末内で処理）」「サーバーのみ」を切り替えられます。PC 版 `mozu` や whisper.cpp、OpenAI / Groq 互換サーバーに接続可能です。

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
- **ストレージ**: 配置する ASR / TTS モデル分の空き容量（目安: 1〜3 GB 程度）
- **権限**: `RECORD_AUDIO`（音声入力・ボイスクローン録音）、`INTERNET`（モデルのダウンロード、ローカル TTS サーバー `127.0.0.1`、任意のリモート ASR）

---

## セットアップ

### 1. ビルドとインストール

ビルドには **JDK 21** と **Android SDK（API 37.2）** が必要です。

```bash
# Debug APK のビルド
./gradlew assembleDebug

# ユニットテストの実行
./gradlew testDebugUnitTest
```

Windows PowerShell では付属のスクリプトも利用できます。

```powershell
.\scripts\dev.ps1 -Action run      # ビルド → インストール → 起動
.\scripts\dev.ps1 -Action check    # テスト + ktlint + lint + release ビルド（実機不要）
```

> 端末が複数ある場合は、`-Device <serial-or-ip:port>` か環境変数 `MOZU_ADB_DEVICE` で指定します。

### 2. モデルのダウンロード

アプリの **設定 → モデル** からダウンロードします。リモート ASR だけを使う場合、音声認識モデルは不要です。

| 用途 | モデル | サイズ | 入手方法 |
|---|---|---|---|
| 音声認識 | [hkomi-transcribe-nano-ja](https://huggingface.co/hKomi/hkomi-transcribe-nano-ja) INT8 | 0.63 GB | 変換版の公開準備中。現在は手動配置 |
| 音声合成 | [Irodori-TTS v5 Small PDD 2-step](https://huggingface.co/dena-ai/Irodori-TTS-v5-Small-PDD-2step) Q8_0 | 1.76 GB | アプリ内 |

<details>
<summary>手動で配置する場合</summary>

ADB などで、アプリ専用の外部ストレージへ置きます。日本語用の音声認識モデルは `scripts/export-asr-model.ps1` で作れます。

```text
/sdcard/Android/data/dev.mozu.android/files/models/
├─ asr/                             # hkomi-transcribe-nano-ja
│  ├─ cohere-encoder.int8.onnx
│  ├─ cohere-decoder.int8.onnx
│  └─ tokens.txt
└─ tts/
   ├─ pdd2-q8_0.gguf                # 任意の Irodori-TTS v5 の .gguf
   ├─ voices/*.voice.gguf           # 声のプロファイル（アプリ内で作成可）
   └─ cache/                        # 任意: `irodori-cpu pull fast-24k` で作った fast-24k デコーダー
      └─ Aratako--Semantic-DACVAE-Japanese-32dim-Fast-Decoder/
         └─ 33e334342605e2ae3374aea0a0da0b47a51da34c9f883fe07278762a8584db35/
            └─ fast-24k.gguf
```

`fast-24k` がない場合は、モデル内蔵の `w384-48k` デコーダーを使います。
</details>

### モデルの追加

対応モデルは [`model_catalog.json`](app/src/main/assets/model_catalog.json) で定義しています。同じ形式のモデルなら追記だけで増やせます。新しい形式に対応するには、`AsrBackend` または `TtsBackend` を実装します。

### 3. Android OS 連携の設定

アプリ内の **設定 → ほかのアプリで使う** から以下を有効化できます。

1. **マイク権限**の許可
2. **Mozu 音声キーボード**の有効化（画面キーボード設定）
3. **システムの読み上げ（TTS）**で優先エンジンに Mozu を選択
4. **OS の音声認識サービス**で Mozu を選択（任意）

---

## 技術スタック・プロジェクト構成

- **言語 / UI**: Kotlin 2.5, Jetpack Compose, Material 3（Dynamic Color 対応）
- **ASR 推論**: `sherpa-onnx`（Cohere Transcribe 2.0 Nano 系 / INT8 ONNX）
- **TTS 推論**: `libirodori_cpu.so`（ローカル HTTP サーバー経由で PCM16 音声合成）
- **最小 / ターゲット SDK**: minSdk 28 / compileSdk 37.2 / targetSdk 36

構成と設計は [docs/architecture.md](docs/architecture.md)、画面のデザインは [docs/design.md](docs/design.md) にあります。

---

## プライバシー

標準の設定では、音声と文章を端末の外へ送信しません。リモート ASR を選んだ場合だけ、指定したサーバーへ音声を送信します。詳しくは [PRIVACY.md](PRIVACY.md) をご覧ください。


---

## ライセンス

[MIT](LICENSE-MIT) または [Apache-2.0](LICENSE-APACHE) のデュアルライセンスです。

同梱ソフトウェアとモデルには、それぞれのライセンスが適用されます。[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) をご覧ください。リリース手順は [docs/release.md](docs/release.md) にあります。

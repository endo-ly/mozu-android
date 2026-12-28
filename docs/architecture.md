# アーキテクチャ

Google の[推奨アプリアーキテクチャ](https://developer.android.com/topic/architecture)に沿い、状態は上から下へ、イベントは下から上へ流します。

## 構成

ソースは `app/src/main/java/dev/mozu/android/` にあります。

| 場所 | 役割 |
|---|---|
| `AppContainer.kt` | 共有オブジェクトを作り、各所へ渡す |
| `ui/` | 画面。機能ごとに画面と `ViewModel` を同じ場所に置く |
| `ui/components/`、`ui/theme/`、`ui/navigation/` | 共通部品、デザインの定義、画面遷移 |
| `ui/speech/` | 録音から文字起こしまで（`Dictation`）と、合成から再生まで（`Speaker`） |
| `ui/sheet/`、`ui/keyboard/` | ほかのアプリに重ねるシート、音声入力キーボードの見た目 |
| `service/` | OS から呼ばれるサービス（キーボード、音声認識、読み上げ） |
| `engine/` | モデルの読み込みと自動解放、端末内とサーバーの切り替え |
| `asr/`、`tts/` | 音声認識と音声合成 |
| `audio/` | 録音、再生、無音検出、WAV |
| `model/` | 対応モデルの一覧、配置、ダウンロード |
| `settings/`、`system/` | 設定の保存、OS 連携の状態 |

## 基本ルール

- 必要なオブジェクトはコンストラクタで受け取る。`AppContainer` を参照するのは、画面の入口と OS から呼ばれる入口だけにする。
- `ViewModel` は画面状態を `uiState` という 1 つの `StateFlow` で公開する。録音中の音量だけは、変化が速いので別に公開する。
- `ViewModel` に `Context` を持たせない。文言は `UiText` で渡し、画面側で文字列にする。
- 単発のイベントを送らず、結果を画面状態に反映する。
- 子の部品には値とコールバックだけを渡す。
- 設定に保存する文字入力には `rememberSavedTextFieldState` を使う。保存した値を入力欄へ書き戻さない。

| 状態 | 保持する方法 |
|---|---|
| 開閉、選択、入力途中の値など、見た目だけに関わる | `rememberSaveable`、`rememberTextFieldState` |
| データ取得や処理を伴う | `ViewModel` |
| アプリを終了しても残す | `AppSettings` |

## 画面遷移

[Navigation 3](https://developer.android.com/guide/navigation/navigation-3) を使い、タブごとに履歴を持ちます。画面を追加するには、`ui/App.kt` に遷移先（`NavKey`）を定義し、`entryProvider` に画面との対応を書きます。画面には `Navigator` ではなくコールバックを渡します。

## モデル形式の追加

同じ形式のモデルは、`assets/model_catalog.json` への追記だけで増やせます。新しい形式では `AsrBackend` か `TtsBackend` を実装し、`AsrBackends` か `TtsBackends` に登録します。

## 一般的な構成と違う点

| 違い | 理由 |
|---|---|
| 設定を DataStore ではなく SharedPreferences に保存する | キーボードや読み上げサービスが設定を同期的に読むため |
| Activity が複数ある | ほかのアプリや OS から呼ばれる入口が必要なため |
| キーボードだけ Compose を使わない | `InputMethodService` には Compose が必要とするライフサイクルがないため |
| `targetSdk` が最新ではない | 37 では、LAN 内のサーバーへの接続がローカルネットワークの権限の影響を受ける可能性があるため |

## テスト

- 画面と `ViewModel` のテストは Robolectric で動かします。実機は使いません。
- 本物のモデルの代わりに、`TestEnvironment` と `FakeTtsBackend` を使います。
- 実際の音声の認識と合成は、自動テストの対象外です。

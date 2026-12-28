# リリース手順

`v*` タグを push すると、GitHub Actions が署名済み APK と SHA-256 を添えた**下書き**の GitHub Release を作ります。公開は、内容を確認してから手動で行います。

## 初回だけ行う準備

1. 署名鍵を作ります。

   ```bash
   keytool -genkeypair -v -keystore mozu-release.jks -storetype PKCS12 -alias mozu -keyalg RSA -keysize 4096 -validity 10000
   ```

   鍵とパスワードを失うと、配布済みのアプリを更新できなくなります。リポジトリの外に置き、別の場所にもバックアップしてください。

2. GitHub の **Settings → Secrets and variables → Actions** に登録します。

   | Secret | 値 |
   |---|---|
   | `MOZU_KEYSTORE_BASE64` | `mozu-release.jks` を Base64 にした文字列 |
   | `MOZU_KEYSTORE_PASSWORD` | 鍵ストアのパスワード |
   | `MOZU_KEY_ALIAS` | `mozu` |
   | `MOZU_KEY_PASSWORD` | 鍵のパスワード（PKCS12 では鍵ストアと同じ） |

3. 日本語用の ASR モデルを公開します。

   1. `scripts/export-asr-model.ps1` を実行し、`cache/asr-export/dist` を作ります。
   2. `dist` の中身を Hugging Face のモデルリポジトリへアップロードします。
   3. `app/src/main/assets/model_catalog.json` の `hkomi-transcribe-nano-ja-int8` の各ファイルに、コミットハッシュで固定した `url` を追加します。

   `url` を追加するまで、アプリには「配布の準備中です」と表示され、新しい利用者は端末内の音声認識を使えません。

## リリースごとの手順

1. `app/build.gradle.kts` の `versionCode` を 1 増やし、`versionName` を更新します。
2. コミットして、`versionName` と同じ `v0.1.0` 形式のタグを push します。
3. 下書きの APK を実機に入れ、モデルの取得、音声入力、読み上げを確認します。
4. GitHub Release を公開します。

## 手元で署名する場合

Git 管理外の `keystore.properties` をリポジトリ直下に置き、`./gradlew assembleRelease` を実行します。

```properties
storeFile=C:/path/to/mozu-release.jks
storePassword=...
keyAlias=mozu
keyPassword=...
```

デバッグ版とは署名が違うため、上書きインストールはできません。デバッグ版をアンインストールすると、端末内のモデルと作成した声も消えます。

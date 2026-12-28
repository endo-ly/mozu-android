# 第三者のソフトウェアとモデル

Mozu for Android 自体は、[MIT](LICENSE-MIT) または [Apache-2.0](LICENSE-APACHE) のどちらかを選んで利用できます。

## APK に含まれるソフトウェア

全文は [`licenses.txt`](app/src/main/assets/licenses.txt) にあり、アプリの **設定 → このアプリについて → ライセンス** からも読めます。

| ソフトウェア | ライセンス |
|---|---|
| [irodori-cpu](https://github.com/nyosegawa/irodori-cpu) | Apache-2.0 |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | Apache-2.0 |
| kaldi-hmm-gmm / kaldi-decoder / kaldi-native-fbank / kaldi-native-io / kaldifst / simple-sentencepiece / OpenFst | Apache-2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | MIT（依存ライブラリは個別の条件） |
| Eigen | MPL-2.0 ほか |
| KISS FFT | BSD-3-Clause |
| utf8proc / JSON for Modern C++ | MIT（utf8proc のデータは Unicode の条件） |
| AndroidX / Jetpack Compose / Kotlin | Apache-2.0 |

同梱ネイティブライブラリの版とビルド方法は [docs/native-libraries.md](docs/native-libraries.md) にあります。

## モデル

モデルは APK に含まれず、アプリの利用者が別途ダウンロードします。

| モデル | ライセンス |
|---|---|
| [hkomi-transcribe-nano-ja](https://huggingface.co/hKomi/hkomi-transcribe-nano-ja)（Cohere Transcribe 2.0 Nano の派生） | Apache-2.0 |
| [Irodori-TTS v5 Small PDD 2-step](https://huggingface.co/dena-ai/Irodori-TTS-v5-Small-PDD-2step) | MIT |
| [Semantic-DACVAE Fast Decoder](https://huggingface.co/Aratako/Semantic-DACVAE-Japanese-32dim-Fast-Decoder)（任意） | MIT |


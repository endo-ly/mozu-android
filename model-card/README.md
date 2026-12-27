---
license: apache-2.0
language:
- ja
base_model: hKomi/hkomi-transcribe-nano-ja
base_model_relation: quantized
pipeline_tag: automatic-speech-recognition
library_name: sherpa-onnx
tags:
- onnx
- int8
- sherpa-onnx
---

# hkomi-transcribe-nano-ja (sherpa-onnx, INT8)

[hKomi/hkomi-transcribe-nano-ja](https://huggingface.co/hKomi/hkomi-transcribe-nano-ja) を [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) で使えるように変換した、非公式の INT8 ONNX 版です。[Mozu for Android](https://github.com/endo-ly/mozu-android) で使っています。

## 元のモデルからの変更点

- 元の `model.safetensors`（リビジョン `ed9e2fcc8c9ec0cfd32cc0174496df58870a7f6d`）を、エンコーダーとデコーダーの ONNX に分けて書き出しました。
- `sherpa-onnx` コミット `e08581f0079f56b6579d33e36ee4bc92c78fce8f` の `scripts/cohere_transcribe/v2/export_onnx.py --quantize` で INT8 に動的量子化しました。
- 単語の時刻推定に使う部分は含みません。追加の学習はしていません。

## 使い方

`sherpa-onnx` は、Cohere Transcribe 2.0 Nano に対応した版（上のコミット以降）が必要です。

```bash
sherpa-onnx-offline \
  --tokens=tokens.txt \
  --cohere-transcribe-encoder=cohere-encoder.int8.onnx \
  --cohere-transcribe-decoder=cohere-decoder.int8.onnx \
  --cohere-transcribe-language=ja \
  input.wav
```

日本語専用です。1 回に渡す音声は 35 秒以下にしてください。

## ライセンス

Apache License 2.0 です。元モデルの [LICENSE](LICENSE)、[NOTICE](NOTICE)、[THIRD_PARTY_ATTRIBUTIONS.md](THIRD_PARTY_ATTRIBUTIONS.md) を同梱しています。hKomi および Cohere による公認・提携はありません。

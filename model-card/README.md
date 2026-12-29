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
- fp16
- sherpa-onnx
- cohere-transcribe
- speech-recognition
- japanese
---

# hkomi-transcribe-nano-ja (sherpa-onnx, INT8)

An unofficial [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) ONNX conversion of [hKomi/hkomi-transcribe-nano-ja](https://huggingface.co/hKomi/hkomi-transcribe-nano-ja) (Japanese fine-tune of Cohere Transcribe 2.0 Nano), packaged for offline mobile inference in [Mozu for Android](https://github.com/endo-ly/mozu-android).

## Files

| File | Description | Size |
|---|---|---:|
| `cohere-encoder.int8.onnx` | Quantized encoder | 499.5 MB |
| `cohere-decoder.int8.onnx` | Quantized decoder | 128.6 MB |
| `tokens.txt` | Vocabulary table for `sherpa-onnx` | 223.8 KB |

## Conversion Details

- **Base model revision**: [`ed9e2fcc8c9ec0cfd32cc0174496df58870a7f6d`](https://huggingface.co/hKomi/hkomi-transcribe-nano-ja/tree/ed9e2fcc8c9ec0cfd32cc0174496df58870a7f6d)
- **Export & INT8 quantization**: Exported and dynamically quantized (`QInt8`, per-channel, `MatMul`-only with accuracy-sensitive projections excluded) using `scripts/cohere_transcribe/v2/export_onnx.py --quantize` from `k2-fsa/sherpa-onnx` commit [`e08581f0079f56b6579d33e36ee4bc92c78fce8f`](https://github.com/k2-fsa/sherpa-onnx/tree/e08581f0079f56b6579d33e36ee4bc92c78fce8f).
- **FP16 weight packing**: Remaining large unquantized FP32 weight tensors (`MatMul`, `Conv`, and token embeddings; 2D+ and >= 64 KB) are stored as FP16 and cast back to FP32 at load time, reducing total disk/download size from ~955 MB to ~628 MB while keeping FP32 computation precision.
- **No additional training**: Weights are not retrained or fine-tuned. Word-level timestamp heads are not included.

## Usage

Requires a version of `sherpa-onnx` that supports Cohere Transcribe 2.0 Nano (commit `e08581f0079f56b6579d33e36ee4bc92c78fce8f` or later).

```bash
sherpa-onnx-offline \
  --tokens=tokens.txt \
  --cohere-transcribe-encoder=cohere-encoder.int8.onnx \
  --cohere-transcribe-decoder=cohere-decoder.int8.onnx \
  --cohere-transcribe-language=ja \
  input.wav
```

- **Language**: Japanese (`ja`) only.
- **Audio length**: Up to 35 seconds per utterance.

## License & Attribution

Released under the **Apache License 2.0**, following the base model. The original [LICENSE](LICENSE), [NOTICE](NOTICE), and [THIRD_PARTY_ATTRIBUTIONS.md](THIRD_PARTY_ATTRIBUTIONS.md) files are included in this repository.

This is an independent community conversion and is not affiliated with or endorsed by hKomi or Cohere.

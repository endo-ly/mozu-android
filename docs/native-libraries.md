# 同梱ネイティブライブラリ

どちらも `arm64-v8a` 用です。Android NDK `30.0.16248370` でビルドしました。

| ファイル | SHA-256 |
|---|---|
| `app/libs/sherpa-onnx.aar` | `9f674f9f5c5b7f3e2dc072d64ee952ae455599b20695693e279d9b5349285987` |
| `app/src/main/jniLibs/arm64-v8a/libirodori_cpu.so` | `42a3e8c70af3ce906e36b266314a2a2ea586eab2278986f6745b2c50f8e7393a` |

## sherpa-onnx.aar

公式の v2.0.4 の AAR を元に、`jni/arm64-v8a` の次の 2 つだけを差し替えています。v2.0.4 は Cohere Transcribe 2.0 Nano のデコードに対応していないためです。対応済みの公式版が出たら、そのまま置き換えられます。

- `libsherpa-onnx-jni.so`: [k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) の `e08581f0079f56b6579d33e36ee4bc92c78fce8f` からビルド
- `libonnxruntime.so`: [csukuangfj/onnxruntime-libs](https://github.com/csukuangfj/onnxruntime-libs/releases/tag/v1.32.0) の `onnxruntime-android-1.32.0.zip`

```bash
export SHERPA_ONNXRUNTIME_LIB_DIR=/path/to/onnxruntime-android-1.32.0/jni/arm64-v8a
export SHERPA_ONNXRUNTIME_INCLUDE_DIR=/path/to/onnxruntime-android-1.32.0/headers

cmake -S sherpa-onnx -B build-sherpa -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-21 \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
  -DSHERPA_ONNX_ENABLE_JNI=ON -DSHERPA_ONNX_ENABLE_C_API=OFF \
  -DSHERPA_ONNX_ENABLE_TTS=OFF -DSHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF \
  -DSHERPA_ONNX_ENABLE_BINARY=OFF -DSHERPA_ONNX_ENABLE_PYTHON=OFF \
  -DSHERPA_ONNX_ENABLE_TESTS=OFF -DSHERPA_ONNX_ENABLE_CHECK=OFF \
  -DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF -DSHERPA_ONNX_LINK_LIBSTDCPP_STATICALLY=OFF
cmake --build build-sherpa
llvm-strip build-sherpa/lib/libsherpa-onnx-jni.so
```

AAR を展開して 2 ファイルを置き換え、`jar cfM sherpa-onnx.aar .` で固め直します。

## libirodori_cpu.so

[nyosegawa/irodori-cpu](https://github.com/nyosegawa/irodori-cpu) の `a267361ba28a1818af61fbda2ac97ae3b61b7707` からビルドした実行ファイルです。アプリから起動できるよう、ライブラリの名前で同梱しています。

```bash
cmake -S irodori-cpu -B build-irodori -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 \
  -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
cmake --build build-irodori --target irodori-cpu
llvm-strip build-irodori/irodori-cpu -o libirodori_cpu.so
```

<#
.SYNOPSIS
  hKomi/hkomi-transcribe-nano-ja を sherpa-onnx 用の INT8 ONNX に変換し、配布用フォルダを作る。
.DESCRIPTION
  アップロードは行わない。必要なもの: git, uv
#>
[CmdletBinding()]
param(
    [string]$WorkDir = (Join-Path (Split-Path -Parent $PSScriptRoot) "cache\asr-export")
)

$ErrorActionPreference = "Stop"

$ModelRepo = "hKomi/hkomi-transcribe-nano-ja"
$ModelRevision = "ed9e2fcc8c9ec0cfd32cc0174496df58870a7f6d"
$SherpaCommit = "e08581f0079f56b6579d33e36ee4bc92c78fce8f"
$ExportDir = "scripts/cohere_transcribe/v2"

$SherpaDir = Join-Path $WorkDir "sherpa-onnx"
$ModelDir = Join-Path $WorkDir "hf-model"
$OnnxDir = Join-Path $WorkDir "onnx"
$DistDir = Join-Path $WorkDir "dist"
New-Item -ItemType Directory -Force -Path $WorkDir, $OnnxDir, $DistDir | Out-Null

function Invoke-Checked([scriptblock]$Command) {
    & $Command
    if ($LASTEXITCODE -ne 0) { throw "Command failed (exit $LASTEXITCODE): $Command" }
}

if (-not (Test-Path (Join-Path $SherpaDir ".git"))) {
    Invoke-Checked { git init -q $SherpaDir }
    Invoke-Checked { git -C $SherpaDir remote add origin https://github.com/k2-fsa/sherpa-onnx.git }
    Invoke-Checked { git -C $SherpaDir sparse-checkout set $ExportDir }
}
Invoke-Checked { git -C $SherpaDir fetch -q --depth 1 --filter=blob:none origin $SherpaCommit }
Invoke-Checked { git -C $SherpaDir checkout -q $SherpaCommit }

$uvArgs = @("run", "--no-project", "--python", "3.12")
foreach ($p in "torch", "transformers>=5.27.0", "onnx", "onnxruntime", "soundfile", "huggingface_hub", "protobuf") {
    $uvArgs += @("--with", $p)
}

$env:HF_HUB_DISABLE_TELEMETRY = "1"
$download = "import sys; from huggingface_hub import snapshot_download; snapshot_download(sys.argv[1], revision=sys.argv[2], local_dir=sys.argv[3])"
Invoke-Checked { uv @uvArgs python -c $download $ModelRepo $ModelRevision $ModelDir }
Invoke-Checked { uv @uvArgs python (Join-Path $SherpaDir "$ExportDir/export_onnx.py") --model-dir $ModelDir --output-dir $OnnxDir --quantize }

$compressFp16 = @'
import sys
from collections import defaultdict
import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

TARGET_OPS = {"MatMul", "Conv", "Gather"}
MIN_BYTES = 65536

for path in sys.argv[1:]:
    model = onnx.load(path)
    graph = model.graph
    consumers = defaultdict(set)
    for node in graph.node:
        for inp in node.input:
            consumers[inp].add(node.op_type)

    cast_nodes = []
    converted = 0
    for init in graph.initializer:
        if init.data_type != TensorProto.FLOAT:
            continue
        ops = consumers.get(init.name, set())
        if not ops or not ops.issubset(TARGET_OPS):
            continue
        arr = numpy_helper.to_array(init)
        if arr.nbytes < MIN_BYTES or arr.ndim < 2:
            continue
        if float(np.max(np.abs(arr))) > 65000.0:
            continue

        orig_name = init.name
        fp16_name = orig_name + "__fp16"
        init.CopyFrom(numpy_helper.from_array(arr.astype(np.float16), name=fp16_name))
        cast_nodes.append(
            helper.make_node(
                "Cast",
                inputs=[fp16_name],
                outputs=[orig_name],
                name=f"Cast_fp16_to_fp32_{converted}",
                to=TensorProto.FLOAT,
            )
        )
        converted += 1

    existing = list(graph.node)
    del graph.node[:]
    graph.node.extend(cast_nodes)
    graph.node.extend(existing)
    onnx.save(model, path)
    print(f"FP16-packed {converted} FP32 weight tensor(s): {path}")
'@
Invoke-Checked {
    $compressFp16 | uv @uvArgs python - `
        (Join-Path $OnnxDir "cohere-encoder.int8.onnx") `
        (Join-Path $OnnxDir "cohere-decoder.int8.onnx")
}

foreach ($f in "cohere-encoder.int8.onnx", "cohere-decoder.int8.onnx", "tokens.txt") {
    Copy-Item (Join-Path $OnnxDir $f) $DistDir -Force
}
foreach ($f in "LICENSE", "NOTICE", "THIRD_PARTY_ATTRIBUTIONS.md") {
    Copy-Item (Join-Path $ModelDir $f) $DistDir -Force
}
Copy-Item (Join-Path (Split-Path -Parent $PSScriptRoot) "model-card\README.md") $DistDir -Force

Get-ChildItem $DistDir -File | ForEach-Object {
    [pscustomobject]@{
        Name   = $_.Name
        Size   = $_.Length
        Sha256 = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    }
} | Format-Table -AutoSize | Out-String -Width 160 | Write-Host
Write-Host "Ready: $DistDir" -ForegroundColor Green

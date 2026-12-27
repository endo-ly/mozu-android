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

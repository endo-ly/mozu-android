<#
.SYNOPSIS
  cache\asr-export\dist を Hugging Face のモデルリポジトリへアップロードする。
.DESCRIPTION
  未ログインの場合はトークン入力を求める（環境変数 HF_TOKEN があればそのまま使う）。
  必要なもの: uv
#>
[CmdletBinding()]
param(
    [string]$RepoId = "endo-ly/hkomi-transcribe-nano-ja-sherpa-onnx-int8",
    [string]$DistDir = (Join-Path (Split-Path -Parent $PSScriptRoot) "cache\asr-export\dist"),
    [switch]$Private
)

$ErrorActionPreference = "Stop"

$required = @(
    "cohere-encoder.int8.onnx",
    "cohere-decoder.int8.onnx",
    "tokens.txt",
    "README.md",
    "LICENSE",
    "NOTICE",
    "THIRD_PARTY_ATTRIBUTIONS.md"
)
foreach ($f in $required) {
    if (-not (Test-Path (Join-Path $DistDir $f))) {
        throw "配布ファイルが不足しています: $(Join-Path $DistDir $f)`n先に .\scripts\export-asr-model.ps1 を実行してください。"
    }
}

$env:HF_HUB_DISABLE_TELEMETRY = "1"

$uploadPy = @'
import sys
from huggingface_hub import HfApi, login

repo_id, dist_dir, private_flag = sys.argv[1], sys.argv[2], sys.argv[3] == "1"
api = HfApi()
try:
    user = api.whoami()
    print(f"Logged in as: {user.get('name', 'unknown')}")
except Exception:
    print("Hugging Face の Write トークンを入力してください:")
    login()
    api = HfApi()

url = api.create_repo(
    repo_id=repo_id,
    repo_type="model",
    private=private_flag,
    exist_ok=True,
)
print(f"Repo ready: {url}")

commit = api.upload_folder(
    folder_path=dist_dir,
    repo_id=repo_id,
    repo_type="model",
    commit_message="Upload hkomi-transcribe-nano-ja sherpa-onnx INT8 model (FP16-packed weights)",
)
oid = commit.oid
print(f"\nUploaded! Commit: {oid}")
print(f"Repo URL: https://huggingface.co/{repo_id}")
print("\nmodel_catalog.json 用 URL:")
for name in ("cohere-encoder.int8.onnx", "cohere-decoder.int8.onnx", "tokens.txt"):
    print(f"  {name}: https://huggingface.co/{repo_id}/resolve/{oid}/{name}")
'@

$privateArg = if ($Private) { "1" } else { "0" }
$uploadPy | & uv run --no-project --python 3.12 --with huggingface_hub python - $RepoId $DistDir $privateArg
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

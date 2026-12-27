[CmdletBinding()]
param(
    [ValidateSet("build", "install", "launch", "run", "verify", "wake", "log", "uninstall")]
    [string]$Action = "run",
    [string]$Device = $env:MOZU_ADB_DEVICE,
    [string]$Package = "dev.mozu.android",
    [string]$Activity = ".MainActivity"
)

$ErrorActionPreference = "Stop"

$ProjectRoot = Split-Path -Parent $PSScriptRoot
$SdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$env:ANDROID_HOME = $SdkRoot
$Adb = Join-Path $SdkRoot "platform-tools\adb.exe"
$Apk = Join-Path $ProjectRoot "app\build\outputs\apk\debug\app-debug.apk"
$VerifyDir = Join-Path $ProjectRoot "build\verify"

function Get-AdbArgs {
    if ($Device) { return @("-s", $Device) }
    return @()
}

function Connect-Device {
    if ($Device -and $Device -match ":") {
        & $Adb connect $Device | Out-Null
    }
    $adbArgs = Get-AdbArgs
    $state = (& $Adb @adbArgs get-state 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or $state -ne "device") {
        $target = if ($Device) { $Device } else { "(default USB/ADB device)" }
        throw "ADB device '$target' is not ready: $state (Pass -Device <serial|ip:port> or set MOZU_ADB_DEVICE)"
    }
}

function Wake-Device {
    $adbArgs = Get-AdbArgs
    & $Adb @adbArgs shell input keyevent KEYCODE_WAKEUP | Out-Null
    Start-Sleep -Milliseconds 300
    & $Adb @adbArgs shell wm dismiss-keyguard | Out-Null
    Start-Sleep -Milliseconds 300
}

function Invoke-Build {
    Push-Location $ProjectRoot
    try {
        & .\gradlew.bat assembleDebug
        if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit $LASTEXITCODE)" }
    } finally {
        Pop-Location
    }
    if (-not (Test-Path $Apk)) { throw "APK not found: $Apk" }
    Write-Host "Built APK: $Apk" -ForegroundColor Green
}

function Invoke-Install {
    Connect-Device
    Wake-Device
    $adbArgs = Get-AdbArgs
    $prevRec = (& $Adb @adbArgs shell settings get secure voice_recognition_service 2>$null | Out-String).Trim()
    $target = if ($Device) { $Device } else { "default device" }
    Write-Host "Installing $Package to $target..." -ForegroundColor Cyan
    & $Adb @adbArgs install -r $Apk | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "adb install failed (exit $LASTEXITCODE)" }
    if ($prevRec -like "$Package/*") {
        & $Adb @adbArgs shell settings put secure voice_recognition_service $prevRec | Out-Null
    }
}

function Invoke-Launch {
    Connect-Device
    Wake-Device
    $adbArgs = Get-AdbArgs
    & $Adb @adbArgs shell am start -W -n "$Package/$Activity" | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "am start failed (exit $LASTEXITCODE)" }
}

function Invoke-Verify {
    Connect-Device
    Wake-Device
    $adbArgs = Get-AdbArgs
    New-Item -ItemType Directory -Force -Path $VerifyDir | Out-Null
    $pngPath = Join-Path $VerifyDir "screen.png"
    $xmlPath = Join-Path $VerifyDir "ui.xml"

    & $Adb @adbArgs shell screencap -p /sdcard/verify_screen.png
    & $Adb @adbArgs pull /sdcard/verify_screen.png $pngPath | Out-Null
    & $Adb @adbArgs shell rm -f /sdcard/verify_screen.png

    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $Adb @adbArgs shell uiautomator dump /sdcard/verify_ui.xml 2>$null | Out-Null
    $ErrorActionPreference = $prevPref
    & $Adb @adbArgs pull /sdcard/verify_ui.xml $xmlPath | Out-Null
    & $Adb @adbArgs shell rm -f /sdcard/verify_ui.xml

    if (-not (Test-Path $pngPath)) { throw "Failed to capture screenshot" }
    Write-Host "Screenshot: $pngPath" -ForegroundColor Green
    if (Test-Path $xmlPath) { Write-Host "UI Dump:    $xmlPath" -ForegroundColor Green }

    Write-Host "=== Recent AndroidRuntime / App Errors ===" -ForegroundColor Cyan
    $errors = & $Adb @adbArgs logcat -d -t 80 AndroidRuntime:E "$Package`:V" *:S
    if ($errors) { $errors | Out-Host } else { Write-Host "(none)" }
}

switch ($Action) {
    "build"     { Invoke-Build }
    "install"   { Invoke-Install }
    "launch"    { Invoke-Launch }
    "run"       { Invoke-Build; Invoke-Install; Invoke-Launch }
    "verify"    { Invoke-Verify }
    "wake"      { Connect-Device; Wake-Device; Write-Host "Device awake & unlocked." -ForegroundColor Green }
    "log"       { Connect-Device; $adbArgs = Get-AdbArgs; & $Adb @adbArgs logcat -d -t 100 | Select-String -Pattern $Package, "Mozu", "AndroidRuntime", "FATAL" }
    "uninstall" { Connect-Device; $adbArgs = Get-AdbArgs; & $Adb @adbArgs uninstall $Package | Out-Host }
}

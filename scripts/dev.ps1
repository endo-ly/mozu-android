<#
.SYNOPSIS
Checks the app, and runs it on a device.

.PARAMETER Device
Serial from "adb devices", or "host:port" for wireless ADB.
Can be omitted when MOZU_ADB_DEVICE is set, or when exactly one device is connected.

.EXAMPLE
.\scripts\dev.ps1 -Action run -Device 192.168.0.10:5555
#>
[CmdletBinding()]
param(
    [ValidateSet("check", "run", "verify", "log")]
    [string]$Action = "run",
    [string]$Device = $env:MOZU_ADB_DEVICE
)

$ErrorActionPreference = "Stop"

$Package = "dev.mozu.android"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
$SdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$Adb = "$SdkRoot\platform-tools\adb.exe"

function Invoke-Gradle([string[]]$Tasks) {
    & "$ProjectRoot\gradlew.bat" -p $ProjectRoot @Tasks
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed (exit $LASTEXITCODE)" }
}

# Without -s, adb itself picks the only device, or fails when there are none or several.
function Invoke-Adb([string[]]$Arguments) {
    # Windows PowerShell turns redirected stderr into a terminating error under "Stop".
    $ErrorActionPreference = "Continue"
    $target = if ($Device) { @("-s", $Device) } else { @() }
    $output = (& $Adb @target @Arguments 2>&1 | ForEach-Object { "$_" }) -join "`n"
    if ($LASTEXITCODE -ne 0) { throw "adb $($Arguments -join ' ') failed: $output" }
    $output
}

function Connect-Device {
    if ($Device -like "*:*") { & $Adb connect $Device | Out-Host }
    Invoke-Adb @("shell", "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard") | Out-Null
    # The display can take several seconds to turn on over wireless ADB.
    foreach ($attempt in 1..10) {
        if ((Invoke-Adb @("shell", "dumpsys display")) -match "mState=ON") { return }
        Start-Sleep -Seconds 1
    }
    throw "The display did not turn on"
}

function Show-Log([string]$Level) {
    $appPid = Invoke-Adb @("shell", "pidof -s $Package || true")
    if ($appPid) {
        Invoke-Adb @("logcat", "-d", "-t", "200", "--pid=$appPid", "*:$Level") | Out-Host
    } else {
        Write-Host "$Package is not running. Latest crashes of all apps:" -ForegroundColor Yellow
        Invoke-Adb @("logcat", "-d", "-t", "60", "-b", "crash") | Out-Host
    }
}

function Invoke-Run {
    Invoke-Gradle @("assembleDebug")
    Connect-Device
    Write-Host "Installing. Approve the installation on the device if asked." -ForegroundColor Cyan
    # Some devices reset the default speech recognizer whenever its app is updated.
    $recognizer = (Invoke-Adb @("shell", "settings get secure voice_recognition_service")).Trim()
    Invoke-Adb @("install", "-r", "$ProjectRoot\app\build\outputs\apk\debug\app-debug.apk") | Out-Host
    if ($recognizer -like "$Package/*") {
        Invoke-Adb @("shell", "settings put secure voice_recognition_service $recognizer") | Out-Null
    }
    $result = Invoke-Adb @("shell", "am start -W -n $Package/.MainActivity")
    $result | Out-Host
    # am can report an error and still exit 0.
    if ($result -notmatch "(?m)^Status: ok") { throw "Launch failed" }
}

function Invoke-Verify {
    $screenshot = "$ProjectRoot\build\verify\screen.png"
    # Never let a previous screenshot pass as this run's result.
    Remove-Item $screenshot -ErrorAction Ignore
    New-Item -ItemType Directory -Force (Split-Path $screenshot) | Out-Null

    Connect-Device
    Show-Log "E"
    $activities = Invoke-Adb @("shell", "dumpsys activity activities")
    if ($activities -notmatch "ResumedActivity.* $([regex]::Escape($Package))/") {
        throw "$Package is not on screen"
    }
    Invoke-Adb @("shell", "screencap -p /sdcard/verify_screen.png") | Out-Null
    Invoke-Adb @("pull", "/sdcard/verify_screen.png", $screenshot) | Out-Null
    Invoke-Adb @("shell", "rm /sdcard/verify_screen.png") | Out-Null
    Write-Host "Screenshot: $screenshot" -ForegroundColor Green
}

switch ($Action) {
    "check"  { Invoke-Gradle @("testDebugUnitTest", "ktlintCheck", "lintDebug", "assembleRelease") }
    "run"    { Invoke-Run }
    "verify" { Invoke-Verify }
    "log"    { Connect-Device; Show-Log "V" }
}

#Requires -Version 5.1
<#
.SYNOPSIS
  Captures a PNG screenshot from the connected device into build/device-screens.
  Optional orientation / night mode are applied only for the capture and the user's settings are restored.
#>
param(
    [string]$Name = 'screen',
    [ValidateSet('', 'landscape', 'portrait')][string]$Rotate = '',
    [switch]$Dark,
    [switch]$Light
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$outDir = Join-Path $RepoRoot 'build/device-screens'
New-Item -ItemType Directory -Force $outDir | Out-Null

# The device's natural orientation decides which user_rotation value means portrait or landscape.
function Get-RotationFor([string]$orientation) {
    $size = [regex]::Match("$(adb shell wm size)", 'Physical size:\s*(\d+)x(\d+)')
    $naturalIsPortrait = [int]$size.Groups[1].Value -lt [int]$size.Groups[2].Value
    if (($orientation -eq 'portrait') -eq $naturalIsPortrait) { return 0 } else { return 1 }
}

$originalAutoRotate = "$(adb shell settings get system accelerometer_rotation)".Trim()
$originalRotation = "$(adb shell settings get system user_rotation)".Trim()
$originalNight = "$(adb shell cmd uimode night)".Trim() -replace '^Night mode:\s*', ''

try {
    if ($Dark) { adb shell cmd uimode night yes | Out-Null; Start-Sleep -Seconds 2 }
    if ($Light) { adb shell cmd uimode night no | Out-Null; Start-Sleep -Seconds 2 }
    if ($Rotate) {
        adb shell settings put system accelerometer_rotation 0
        adb shell settings put system user_rotation (Get-RotationFor $Rotate)
        Start-Sleep -Seconds 2
    }

    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $file = Join-Path $outDir "$stamp-$Name.png"
    $remote = '/sdcard/tratto-screen.png'
    adb shell screencap -p $remote
    adb pull $remote $file | Out-Null
    adb shell rm $remote
    if (-not (Test-Path $file)) { throw 'Screenshot non riuscito.' }
    Write-Host $file
}
finally {
    if ($Rotate) {
        if ($originalRotation -match '^\d+$') { adb shell settings put system user_rotation $originalRotation }
        if ($originalAutoRotate -match '^\d+$') { adb shell settings put system accelerometer_rotation $originalAutoRotate }
    }
    if (($Dark -or $Light) -and $originalNight -in 'yes', 'no', 'auto') {
        adb shell cmd uimode night $originalNight | Out-Null
    }
}

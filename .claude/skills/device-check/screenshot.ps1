#Requires -Version 5.1
<#
.SYNOPSIS
  Captures a PNG screenshot from the connected device into build/device-screens.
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

if ($Dark) { adb shell cmd uimode night yes | Out-Null; Start-Sleep -Seconds 2 }
if ($Light) { adb shell cmd uimode night no | Out-Null; Start-Sleep -Seconds 2 }

if ($Rotate) {
    $rotation = if ($Rotate -eq 'portrait') { 0 } else { 1 }
    adb shell settings put system accelerometer_rotation 0
    adb shell settings put system user_rotation $rotation
    Start-Sleep -Seconds 2
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$file = Join-Path $outDir "$stamp-$Name.png"
$remote = '/sdcard/tratto-screen.png'
adb shell screencap -p $remote
adb pull $remote $file | Out-Null
adb shell rm $remote

if ($Rotate) { adb shell settings put system accelerometer_rotation 1 }

if (-not (Test-Path $file)) { throw 'Screenshot non riuscito.' }
Write-Host $file

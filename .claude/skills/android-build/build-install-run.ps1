#Requires -Version 5.1
<#
.SYNOPSIS
  Builds, installs and launches Tratto on the connected device, then collects filtered logcat.
  Messages are ASCII-only so Windows PowerShell 5.1 prints them correctly.
#>
param(
    [switch]$SkipBuild,
    [switch]$NoInstall,
    [int]$LogSeconds = 8
)

$ErrorActionPreference = 'Stop'
$Package = 'it.tratto.notes'
$Activity = "$Package/.MainActivity"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')

function Assert-SingleDevice {
    $devices = @(adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '^\S+\s+(device|unauthorized|offline)$' })
    if ($env:ANDROID_SERIAL) { $devices = @($devices | Where-Object { $_ -match "^$([regex]::Escape($env:ANDROID_SERIAL))\s" }) }
    if ($devices.Count -eq 0) { throw 'Nessun dispositivo collegato (adb devices vuoto).' }
    if ($devices.Count -gt 1) { throw "Piu' dispositivi collegati: $($devices -join '; '). Imposta ANDROID_SERIAL." }
    if ($devices[0] -match 'unauthorized') { throw 'Dispositivo non autorizzato: accetta il popup di debug USB sul tablet.' }
    if ($devices[0] -match 'offline') { throw 'Dispositivo offline: ricollega il cavo o esegui adb kill-server.' }
    Write-Host "Device: $($devices[0])"
}

Push-Location $RepoRoot
try {
    Assert-SingleDevice

    if (-not $SkipBuild -and -not $NoInstall) {
        Write-Host '== Build (assembleDebug)'
        & ./gradlew assembleDebug --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Build fallita: vedi output Gradle sopra.' }
    }

    if (-not $NoInstall) {
        $apk = 'app/build/outputs/apk/debug/app-debug.apk'
        if (-not (Test-Path $apk)) { throw "APK non trovato: $apk" }
        Write-Host '== Install'
        adb install -r $apk
        if ($LASTEXITCODE -ne 0) { throw 'Installazione fallita.' }
    }

    Write-Host '== Launch'
    adb logcat -c
    adb shell am start -W -n $Activity | Write-Host
    Start-Sleep -Seconds $LogSeconds

    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $logDir = Join-Path $RepoRoot 'build/device-logs'
    New-Item -ItemType Directory -Force $logDir | Out-Null

    $appPid = "$(adb shell pidof $Package)".Trim()
    if ($appPid) {
        Write-Host "App in esecuzione, PID $appPid"
        adb logcat -d --pid=$appPid | Out-File -Encoding utf8 (Join-Path $logDir "$stamp-app.txt")
    } else {
        Write-Host 'ATTENZIONE: app non in esecuzione dopo il lancio (crash?).'
    }
    adb logcat -d -b crash | Out-File -Encoding utf8 (Join-Path $logDir "$stamp-crash.txt")
    adb logcat -d '*:E' | Out-File -Encoding utf8 (Join-Path $logDir "$stamp-errors.txt")

    Write-Host "== Errori (salvati in $logDir)"
    $patterns = 'FATAL|AndroidRuntime|Exception|' + [regex]::Escape($Package)
    Get-Content (Join-Path $logDir "$stamp-crash.txt"), (Join-Path $logDir "$stamp-errors.txt") |
        Where-Object { $_ -match $patterns } |
        Select-Object -First 80
}
finally {
    Pop-Location
}

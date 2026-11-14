#Requires -Version 5.1
<#
.SYNOPSIS
  Resets or reads gfxinfo for Tratto and keeps a history in docs/perf/gfxinfo-history.json.
  Messages are ASCII-only so Windows PowerShell 5.1 prints them correctly.
#>
param(
    [switch]$Reset,
    [string]$Label = 'unlabeled'
)

$ErrorActionPreference = 'Stop'
$Package = 'it.tratto.notes'
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$historyFile = Join-Path $RepoRoot 'docs/perf/gfxinfo-history.json'

if ($Reset) {
    adb shell dumpsys gfxinfo $Package reset | Out-Null
    Write-Host 'gfxinfo azzerato. Esegui la sessione di scrittura, poi rilancia senza -Reset.'
    return
}

$raw = (adb shell dumpsys gfxinfo $Package) -join "`n"

function Get-Number([string]$pattern) {
    $m = [regex]::Match($raw, $pattern)
    if ($m.Success) { return [double]$m.Groups[1].Value } else { return $null }
}

function Get-Commit {
    $ErrorActionPreference = 'Continue'
    $commit = git -C $RepoRoot rev-parse --short HEAD 2>$null
    if ($LASTEXITCODE -eq 0) { return "$commit".Trim() } else { return $null }
}

$entry = [ordered]@{
    date             = (Get-Date).ToString('s')
    label            = $Label
    commit           = Get-Commit
    totalFrames      = Get-Number 'Total frames rendered:\s*(\d+)'
    jankyFrames      = Get-Number 'Janky frames:\s*(\d+)'
    jankyPercent     = Get-Number 'Janky frames:\s*\d+\s*\(([\d.]+)%\)'
    p50Ms            = Get-Number '50th percentile:\s*(\d+)ms'
    p90Ms            = Get-Number '90th percentile:\s*(\d+)ms'
    p95Ms            = Get-Number '95th percentile:\s*(\d+)ms'
    p99Ms            = Get-Number '99th percentile:\s*(\d+)ms'
    slowUiThread     = Get-Number 'Number Slow UI thread:\s*(\d+)'
    slowBitmapUpload = Get-Number 'Number Slow bitmap uploads:\s*(\d+)'
    slowDrawCommands = Get-Number 'Number Slow issue draw commands:\s*(\d+)'
    missedDeadline   = Get-Number 'Number Frame deadline missed:\s*(\d+)'
}

if ($null -eq $entry.totalFrames) { throw "Output gfxinfo non riconosciuto. L'app e' in esecuzione?" }

# Assign first, then wrap: in Windows PowerShell 5.1 ConvertFrom-Json does not unroll arrays in a pipeline.
$history = @()
if (Test-Path $historyFile) {
    $parsed = Get-Content $historyFile -Raw | ConvertFrom-Json
    $history = @($parsed)
}
$previous = $history | Select-Object -Last 1

New-Item -ItemType Directory -Force (Split-Path $historyFile) | Out-Null
$history += [pscustomobject]$entry
ConvertTo-Json -InputObject @($history) -Depth 4 | Set-Content -Encoding utf8 $historyFile

Write-Host ("{0,-18} {1,12} {2,12}" -f 'metric', 'current', 'previous')
foreach ($key in $entry.Keys | Where-Object { $_ -notin 'date', 'label', 'commit' }) {
    $prev = if ($previous) { $previous.$key } else { '-' }
    Write-Host ("{0,-18} {1,12} {2,12}" -f $key, $entry[$key], $prev)
}

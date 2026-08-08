$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Resolve-Path (Join-Path $scriptDir "..\..\..")
$exePath = Join-Path $scriptDir "bin\mediamtx.exe"
$configPath = Join-Path $scriptDir "mediamtx.dep.yml"

if (!(Test-Path $exePath)) {
    throw "MediaMTX binary not found at $exePath. Download it into services/media/mediamtx/bin first."
}

Set-Location $repoRoot
& $exePath $configPath

$ErrorActionPreference = "Stop"

$paths = Invoke-RestMethod -Uri "http://127.0.0.1:9997/v3/paths/list"

if ($paths.itemCount -eq 0) {
    Write-Output "No MediaMTX paths configured."
    exit 0
}

$paths.items | Select-Object `
    name,
    ready,
    online,
    inboundBytes,
    outboundBytes,
    @{ Name = "tracks"; Expression = { ($_.tracks2 | ForEach-Object { $_.codec }) -join "," } }

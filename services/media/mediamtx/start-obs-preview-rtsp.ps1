$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..\..")
$ffmpegCandidates = @(
  (Join-Path $repoRoot "tools\ffmpeg\bin\ffmpeg.exe"),
  (Join-Path $env:LOCALAPPDATA "Microsoft\WinGet\Packages\Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-9.0-full_build\bin\ffmpeg.exe"),
  "ffmpeg.exe"
)

$ffmpeg = $null
foreach ($candidate in $ffmpegCandidates) {
  $command = Get-Command $candidate -ErrorAction SilentlyContinue
  if ($command) {
    $ffmpeg = $command.Source
    break
  }
}

if (-not $ffmpeg) {
  Write-Error "No encontre ffmpeg. Instala ffmpeg o coloca ffmpeg.exe en tools\ffmpeg\bin\ffmpeg.exe."
}

$deviceName = $env:OBS_PREVIEW_DEVICE
if (-not $deviceName) {
  $deviceName = "OBS Virtual Camera"
}

$rtspUrl = $env:OBS_PREVIEW_RTSP_URL
if (-not $rtspUrl) {
  $rtspUrl = "rtsp://127.0.0.1:8554/obs-preview"
}

Write-Host "Publicando preview OBS a $rtspUrl desde '$deviceName'"

& $ffmpeg `
  -hide_banner `
  -loglevel info `
  -f dshow `
  -rtbufsize 64M `
  -i "video=$deviceName" `
  -an `
  -vf "scale=640:360,fps=15,format=yuv420p" `
  -c:v libx264 `
  -preset ultrafast `
  -tune zerolatency `
  -profile:v baseline `
  -fflags nobuffer `
  -flags low_delay `
  -b:v 650k `
  -maxrate 650k `
  -bufsize 160k `
  -g 8 `
  -keyint_min 8 `
  -sc_threshold 0 `
  -bf 0 `
  -muxdelay 0 `
  -muxpreload 0 `
  -f rtsp `
  -rtsp_transport tcp `
  $rtspUrl

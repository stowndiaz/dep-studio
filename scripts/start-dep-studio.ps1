param(
  [string] $IpAddress = "",
  [int] $PanelPort = 3000,
  [switch] $InstallAndroid,
  [switch] $NoObs,
  [switch] $NoMedia,
  [switch] $NoPanel,
  [switch] $StartPreviewBridge
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Resolve-Path (Join-Path $scriptDir "..")
$studioDir = Join-Path $repoRoot "apps\studio"
$studioConfigPath = Join-Path $studioDir "config.local.json"
$studioExampleConfigPath = Join-Path $studioDir "config.local.example.json"
$mediaScript = Join-Path $repoRoot "services\media\mediamtx\start-mediamtx.ps1"
$previewBridgeScript = Join-Path $repoRoot "services\media\mediamtx\start-obs-preview-rtsp.ps1"
$sessionFile = Join-Path $repoRoot "DEP-STUDIO-SESSION.txt"
$sessionQrFile = Join-Path $repoRoot "DEP-STUDIO-QR.html"
$sessionQrPublicFile = Join-Path $studioDir "frontend\public\qr.html"
$obsWebSocketConfigPath = Join-Path $env:APPDATA "obs-studio\plugin_config\obs-websocket\config.json"

function Write-Step($message) {
  Write-Host ""
  Write-Host "== $message ==" -ForegroundColor Cyan
}

function Get-LanIp {
  if ($IpAddress) {
    return $IpAddress
  }

  $configs = Get-NetIPConfiguration |
    Where-Object {
      $_.IPv4Address -and
      $_.IPv4DefaultGateway -and
      $_.NetAdapter.Status -eq "Up" -and
      $_.InterfaceAlias -notmatch "Loopback|vEthernet|VirtualBox|VMware|Tailscale|ZeroTier|Bluetooth"
    }

  foreach ($config in $configs) {
    foreach ($address in $config.IPv4Address) {
      $ip = $address.IPAddress
      if ($ip -and $ip -notmatch "^127\." -and $ip -notmatch "^169\.254\.") {
        return $ip
      }
    }
  }

  $fallback = Get-NetIPAddress -AddressFamily IPv4 |
    Where-Object {
      $_.IPAddress -notmatch "^127\." -and
      $_.IPAddress -notmatch "^169\.254\." -and
      $_.InterfaceAlias -notmatch "Loopback|vEthernet|VirtualBox|VMware|Tailscale|ZeroTier|Bluetooth"
    } |
    Select-Object -First 1

  if ($fallback) {
    return $fallback.IPAddress
  }

  throw "No LAN IPv4 address was found. Connect this PC to the production router first."
}

function Test-TcpListen($port) {
  return [bool](Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue)
}

function Test-UdpListen($port) {
  return [bool](Get-NetUDPEndpoint -LocalPort $port -ErrorAction SilentlyContinue)
}

function Wait-ForTcp($port, $name, $seconds = 20) {
  for ($i = 0; $i -lt $seconds; $i++) {
    if (Test-TcpListen $port) {
      Write-Host "$name listening on TCP $port" -ForegroundColor Green
      return
    }
    Start-Sleep -Seconds 1
  }
  Write-Warning "$name did not start listening on TCP $port within $seconds seconds."
}

function Open-Browser($url, $label) {
  try {
    Start-Process $url
    Write-Host "$label opened: $url" -ForegroundColor Green
  } catch {
    Write-Warning "Could not open $label automatically: $($_.Exception.Message)"
  }
}

function Read-JsonFile($path) {
  if (Test-Path $path) {
    return Get-Content -Raw -LiteralPath $path -Encoding UTF8 | ConvertFrom-Json
  }
  return $null
}

function Write-Utf8NoBom($path, $content) {
  $encoding = New-Object System.Text.UTF8Encoding($false)
  [System.IO.File]::WriteAllText($path, $content, $encoding)
}

function New-RandomPassword($length = 18) {
  $chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
  $bytes = New-Object byte[] $length
  [System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
  return -join ($bytes | ForEach-Object { $chars[$_ % $chars.Length] })
}

function Ensure-ObsWebSocketConfig {
  $config = Read-JsonFile $obsWebSocketConfigPath
  $obsAlreadyRunning = [bool](Get-Process -Name "obs64" -ErrorAction SilentlyContinue)

  if (-not $config) {
    $config = [pscustomobject]@{
      alerts_enabled = $false
      auth_required = $true
      first_load = $false
      server_enabled = $true
      server_password = New-RandomPassword
      server_port = 4455
    }
  }

  if (-not ($config.PSObject.Properties.Name -contains "server_port") -or -not $config.server_port) {
    $config | Add-Member -NotePropertyName server_port -NotePropertyValue 4455 -Force
  }
  if (-not ($config.PSObject.Properties.Name -contains "auth_required")) {
    $config | Add-Member -NotePropertyName auth_required -NotePropertyValue $true -Force
  }
  if (-not ($config.PSObject.Properties.Name -contains "server_password") -or -not $config.server_password) {
    $config | Add-Member -NotePropertyName server_password -NotePropertyValue (New-RandomPassword) -Force
    $config.auth_required = $true
  }

  $changed = $false
  if ($config.server_enabled -ne $true) {
    $config | Add-Member -NotePropertyName server_enabled -NotePropertyValue $true -Force
    $changed = $true
  }
  if ([int]$config.server_port -ne 4455) {
    $config.server_port = 4455
    $changed = $true
  }

  $configDir = Split-Path -Parent $obsWebSocketConfigPath
  if (-not (Test-Path $configDir)) {
    New-Item -ItemType Directory -Path $configDir | Out-Null
    $changed = $true
  }

  if ($changed -or -not (Test-Path $obsWebSocketConfigPath)) {
    Write-Utf8NoBom $obsWebSocketConfigPath ($config | ConvertTo-Json -Depth 8)
    Write-Host "OBS WebSocket config ready: $obsWebSocketConfigPath"
    if ($obsAlreadyRunning) {
      Write-Warning "OBS is already running. If WebSocket was disabled or on another port, restart OBS once."
    }
  }

  return [pscustomobject]@{
    Port = [int]$config.server_port
    Password = if ($config.auth_required) { [string]$config.server_password } else { "" }
    AuthRequired = [bool]$config.auth_required
    Enabled = [bool]$config.server_enabled
  }
}

function Save-StudioConfig($lanIp, $obsWebSocket) {
  $config = Read-JsonFile $studioConfigPath
  if (-not $config) {
    $config = Read-JsonFile $studioExampleConfigPath
  }
  if (-not $config) {
    $config = [pscustomobject]@{}
  }

  $config | Add-Member -NotePropertyName port -NotePropertyValue $PanelPort -Force
  $config | Add-Member -NotePropertyName obsUrl -NotePropertyValue "ws://127.0.0.1:$($obsWebSocket.Port)" -Force
  $config | Add-Member -NotePropertyName obsPassword -NotePropertyValue $obsWebSocket.Password -Force
  if (-not ($config.PSObject.Properties.Name -contains "replaySourceName")) {
    $config | Add-Member -NotePropertyName replaySourceName -NotePropertyValue "Repeticion Instantanea" -Force
  }
  if (-not ($config.PSObject.Properties.Name -contains "hiddenSceneNames")) {
    $config | Add-Member -NotePropertyName hiddenSceneNames -NotePropertyValue @("Repeticion") -Force
  }

  Write-Utf8NoBom $studioConfigPath ($config | ConvertTo-Json -Depth 12)
  Write-Host "Studio config ready: $studioConfigPath"
}

function Find-ObsExe {
  $candidates = @(
    "C:\Program Files\obs-studio\bin\64bit\obs64.exe",
    "C:\Program Files (x86)\obs-studio\bin\64bit\obs64.exe"
  )

  foreach ($candidate in $candidates) {
    if (Test-Path $candidate) {
      return $candidate
    }
  }

  $command = Get-Command "obs64.exe" -ErrorAction SilentlyContinue
  if ($command) {
    return $command.Source
  }

  return $null
}

function Find-JavaHome {
  if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    return $env:JAVA_HOME
  }

  $androidStudioJbr = "C:\Program Files\Android\Android Studio\jbr"
  if (Test-Path (Join-Path $androidStudioJbr "bin\java.exe")) {
    return $androidStudioJbr
  }

  return $null
}

function Install-AndroidApp($lanIp) {
  $adb = Get-Command "adb.exe" -ErrorAction SilentlyContinue
  if (-not $adb) {
    Write-Warning "adb.exe was not found. Skipping Android install."
    return
  }

  $devices = & $adb.Source devices | Select-String -Pattern "`tdevice$"
  if (-not $devices) {
    Write-Warning "No authorized USB debugging device found. Skipping Android install."
    return
  }

  $javaHome = Find-JavaHome
  if (-not $javaHome) {
    Write-Warning "JAVA_HOME/java was not found. Skipping Android build/install."
    return
  }

  Write-Step "Building Android app for host $lanIp"
  $env:JAVA_HOME = $javaHome
  $env:Path = "$javaHome\bin;$env:Path"
  Push-Location $repoRoot
  try {
    & ".\gradlew.bat" ":apps:dep-camera-android:app:assembleDebug" "-PdepStudioHost=$lanIp"
    if ($LASTEXITCODE -ne 0) {
      throw "Gradle build failed with code $LASTEXITCODE."
    }

    $apk = Join-Path $repoRoot "apps\dep-camera-android\app\build\outputs\apk\debug\app-debug.apk"
    & $adb.Source install -r $apk
    if ($LASTEXITCODE -ne 0) {
      throw "adb install failed with code $LASTEXITCODE."
    }

    Write-Host "Android app installed for $lanIp" -ForegroundColor Green
  } finally {
    Pop-Location
  }
}

$lanIp = Get-LanIp
$panelUrl = "http://${lanIp}:$PanelPort/panel.html"
$midiUrl = "http://${lanIp}:$PanelPort/config.html"
$obsBrowserUrl = "http://${lanIp}:$PanelPort/obs.html"
$qrUrl = "http://${lanIp}:$PanelPort/qr.html"
$cameraSrtPublishUrl = "srt://${lanIp}:8890?streamid=publish:dep-camera-1&latency=50000"
$obsSrtReadUrl = "srt://${lanIp}:8890?streamid=read:dep-camera-1&transtype=live&latency=50000&rcvlatency=50000&peerlatency=50000&tlpktdrop=1&linger=0"
$obsRtspReadUrl = "rtsp://${lanIp}:8554/dep-camera-1"
$webrtcPreviewUrl = "http://${lanIp}:8889/dep-camera-1"
$qrPayloadObject = [ordered]@{
  type = "dep-studio-session"
  host = $lanIp
  panelPort = $PanelPort
  srtPort = 8890
  rtspPort = 8554
}
$qrPayload = $qrPayloadObject | ConvertTo-Json -Compress

Write-Step "DEP Studio session"
Write-Host "LAN IP: $lanIp" -ForegroundColor Green
Write-Step "Checking OBS WebSocket"
$obsWebSocket = Ensure-ObsWebSocketConfig
Write-Host "OBS WebSocket target: ws://127.0.0.1:$($obsWebSocket.Port)" -ForegroundColor Green
Write-Host "OBS WebSocket auth: $(if ($obsWebSocket.AuthRequired) { "enabled" } else { "disabled" })" -ForegroundColor Green
if (Test-TcpListen $obsWebSocket.Port) {
  Write-Host "OBS WebSocket listening on TCP $($obsWebSocket.Port)" -ForegroundColor Green
} else {
  Write-Host "OBS WebSocket is not listening yet. OBS will be launched below." -ForegroundColor Yellow
}
Save-StudioConfig $lanIp $obsWebSocket

if (-not $NoMedia) {
  Write-Step "Starting MediaMTX"
  if ((Test-UdpListen 8890) -and (Test-TcpListen 8554)) {
    Write-Host "MediaMTX already appears to be running." -ForegroundColor Green
  } else {
    if (-not (Test-Path $mediaScript)) {
      throw "MediaMTX start script not found: $mediaScript"
    }
    Start-Process -FilePath "powershell.exe" -ArgumentList "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $mediaScript -WorkingDirectory $repoRoot -WindowStyle Hidden
    Start-Sleep -Seconds 2
  }
  if (Test-UdpListen 8890) {
    Write-Host "MediaMTX listening on UDP/SRT 8890" -ForegroundColor Green
  } else {
    Write-Warning "MediaMTX is not listening on UDP 8890 yet."
  }
  Wait-ForTcp 8554 "MediaMTX RTSP" 10
}

if (-not $NoPanel) {
  Write-Step "Starting DEP Studio panel"
  if (Test-TcpListen $PanelPort) {
    Write-Host "Panel already appears to be running on $PanelPort." -ForegroundColor Green
  } else {
    $panelScript = Join-Path $studioDir "scripts\start-studio-panel.ps1"
    Start-Process -FilePath "powershell.exe" -ArgumentList "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $panelScript -WorkingDirectory $studioDir -WindowStyle Hidden
    Wait-ForTcp $PanelPort "DEP Studio panel" 25
  }
  Open-Browser $panelUrl "Panel"
}

if (-not $NoObs) {
  Write-Step "Starting OBS"
  if (Get-Process -Name "obs64" -ErrorAction SilentlyContinue) {
    Write-Host "OBS is already running." -ForegroundColor Green
  } else {
    $obsExe = Find-ObsExe
    if ($obsExe) {
      Start-Process -FilePath $obsExe -WorkingDirectory (Split-Path -Parent $obsExe)
      Write-Host "OBS launched: $obsExe" -ForegroundColor Green
    } else {
      Write-Warning "OBS was not found. Open it manually or install OBS Studio."
    }
  }
}

if ($StartPreviewBridge) {
  Write-Step "Starting OBS preview bridge"
  Start-Process -FilePath "powershell.exe" -ArgumentList "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $previewBridgeScript -WorkingDirectory $repoRoot -WindowStyle Hidden
}

if ($InstallAndroid) {
  Install-AndroidApp $lanIp
}

Write-Step "Writing QR"
$qrScript = Join-Path $studioDir "scripts\write-session-qr.mjs"
if (Test-Path $qrScript) {
  Push-Location $studioDir
  try {
    node $qrScript $qrPayload $sessionQrPublicFile $lanIp $panelUrl
    if ($LASTEXITCODE -eq 0) {
      Copy-Item -LiteralPath $sessionQrPublicFile -Destination $sessionQrFile -Force
      Write-Host "Session QR ready: $sessionQrFile" -ForegroundColor Green
      Write-Host "Panel QR URL: $qrUrl" -ForegroundColor Green
      if (-not $NoPanel) {
        Open-Browser $qrUrl "QR"
      } else {
        Open-Browser $sessionQrFile "QR"
      }
    } else {
      Write-Warning "Could not generate the session QR."
    }
  } finally {
    Pop-Location
  }
} else {
  Write-Warning "QR script not found: $qrScript"
}

$sessionText = @"
DEP Studio session
Generated: $(Get-Date -Format "yyyy-MM-dd HH:mm:ss")

LAN IP:
$lanIp

Open panel:
$panelUrl

MIDI config:
$midiUrl

OBS browser source:
$obsBrowserUrl

Android publish target:
$cameraSrtPublishUrl

OBS Media Source - SRT preferred:
$obsSrtReadUrl

OBS Media Source - RTSP fallback:
$obsRtspReadUrl

Browser/WebRTC preview:
$webrtcPreviewUrl

QR setup page:
$qrUrl

QR local file:
$sessionQrFile

Tips:
- Keep this PC and phones connected to the production router.
- If the LAN IP changes, run DEP-STUDIO.bat and scan DEP-STUDIO-QR.html from the Android app.
- If OBS shows black, refresh the Media Source or switch it to the RTSP fallback URL above.
- If phones cannot publish, allow mediamtx.exe through Windows Firewall for Private networks.
"@

Write-Utf8NoBom $sessionFile $sessionText
try {
  Set-Clipboard -Value $panelUrl
} catch {
}

Write-Step "Ready"
Write-Host $sessionText
Write-Host "Session file: $sessionFile" -ForegroundColor Green
Write-Host "Session QR: $sessionQrFile" -ForegroundColor Green
Write-Host "Session QR URL: $qrUrl" -ForegroundColor Green
Write-Host "Panel URL copied to clipboard: $panelUrl" -ForegroundColor Green

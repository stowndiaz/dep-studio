# DEP Studio

DEP Studio is a local-first production toolkit for live sports broadcasting, starting with lucha libre. The first mission is DEP Camera: an Android camera app that uses phone camera hardware over LAN for low-cost, high-quality production workflows.

## Vision

The target setup uses Android phones as cameras, a Wi-Fi 5/6 router or access point, this production PC, MediaMTX, OBS, and local control channels.

| Part | Technology |
| --- | --- |
| Android app | Kotlin |
| Android UI | Jetpack Compose |
| Camera | CameraX + Camera2 |
| Encoding | MediaCodec |
| Video | H.264 first, H.265 later |
| Transport | SRT |
| Media server | MediaMTX |
| App to PC control | WebSocket |
| DEP backend | Node.js + TypeScript |
| HTTP server | Express |
| WebSocket | ws |
| OBS | obs-websocket-js |
| MIDI | easymidi |
| Web panel | Vanilla HTML/CSS/JS first |
| Config storage | JSON first, SQLite later |
| LAN discovery | mDNS / Bonjour later |

## Current Mission

The Android camera pipeline is functional over LAN with MediaMTX and OBS. The next slice adds a local DEP Studio web panel:

1. Control OBS scenes from a browser on this PC or another LAN device.
2. Keep panel and optional OBS browser source synchronized over WebSocket.
3. Map MIDI pads to OBS actions.
4. Keep mobile camera video on the Android SRT path, not WebRTC.

See `docs/studio-web-panel.md` for the web panel and `docs/lan-media-flow.md` for the video path.

## Repository Layout

```text
dep-studio/
├── apps/
│   ├── studio/
│   ├── dep-camera-android/
│   └── remote/
├── services/
│   ├── media/
│   ├── websocket/
│   └── discovery/
├── packages/
│   ├── protocol/
│   ├── obs/
│   └── common/
├── config/
├── docs/
└── README.md
```

## Android

Run the Android app with:

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :apps:dep-camera-android:app:assembleDebug
```

## DEP Studio Web Panel

Run the local web panel with:

```powershell
cd apps/studio
npm install
npm run dev
```

Default URLs:

- Panel: `http://localhost:3000/panel.html`
- MIDI config: `http://localhost:3000/config.html`
- Optional OBS browser source: `http://localhost:3000/obs.html`

## Event Launcher

For arena setup, run this from the repo root:

```powershell
.\DEP-STUDIO.bat
```

It detects the current LAN IP, starts MediaMTX, starts the web panel, opens OBS, writes `DEP-STUDIO-SESSION.txt`, and copies the panel URL to the clipboard.
It also writes `DEP-STUDIO-QR.html`; open that page on the production PC and scan it from DEP Camera with the `QR` button to configure phones for the current LAN without USB.

USB reinstall is only needed for app updates. If an Android phone is connected with USB debugging, rebuild and reinstall with:

```powershell
.\DEP-STUDIO.bat -InstallAndroid
```

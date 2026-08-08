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

Build a functional Android app first:

1. Show a stable camera preview.
2. Select camera and quality profile.
3. Encode H.264 with MediaCodec.
4. Send the stream over SRT to MediaMTX.
5. Feed MediaMTX into OBS.

The first checkpoint in this repo is step 1: CameraX preview in `apps/dep-camera-android`.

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

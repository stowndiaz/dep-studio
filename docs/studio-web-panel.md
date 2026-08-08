# DEP Studio Web Panel

The first DEP Studio panel slice lives in `apps/studio`. It is intentionally local-first and LAN-first:

- Express serves the vanilla web panel.
- `ws` keeps panel, OBS source, and server state synchronized.
- `obs-websocket-js` controls OBS scenes and replay hotkeys.
- `easymidi` listens to a MIDI controller and maps pads to OBS actions.
- WebRTC camera pages are not included; phone cameras stay in the Android SRT pipeline.

## Install

```powershell
cd apps/studio
npm install
npm run build
```

## Run

Development mode:

```powershell
cd apps/studio
npm run dev
```

Compiled mode:

```powershell
cd apps/studio
npm run build
npm start
```

Windows helper:

```powershell
cd apps/studio
npm run launch
```

The default URLs are:

- Panel: `http://localhost:3000/panel.html`
- MIDI config: `http://localhost:3000/config.html`
- Optional OBS browser source: `http://localhost:3000/obs.html`

From another device on the same LAN, use this PC IP:

```text
http://192.168.31.180:3000/panel.html
```

## OBS

OBS Studio 28+ includes obs-websocket.

1. Open `Tools > WebSocket Server Settings`.
2. Enable the WebSocket server.
3. Use port `4455`.
4. If authentication is enabled, copy `apps/studio/config.local.example.json` to `apps/studio/config.local.json` and set `obsPassword`.

The server reads scenes directly from OBS. Scenes listed in `hiddenSceneNames` are hidden from the normal scene selector.

## Program Preview Back To Android

The Studio mode Android preview expects a small RTSP program feed from MediaMTX:

```text
rtsp://192.168.31.180:8554/obs-preview
```

Start OBS Virtual Camera, then publish it to MediaMTX with:

```powershell
services\media\mediamtx\start-obs-preview-rtsp.ps1
```

The script uses `OBS Virtual Camera`, scales it to `640x360`, encodes H.264, and publishes:

```text
rtsp://127.0.0.1:8554/obs-preview
```

If OBS exposes a different virtual-camera name, set it first:

```powershell
$env:OBS_PREVIEW_DEVICE='OBS Virtual Camera'
services\media\mediamtx\start-obs-preview-rtsp.ps1
```

Replay uses this OBS hotkey:

```text
ReplaySource.Replay
```

with this context:

```text
Repeticion Instantanea
```

## MIDI

The default controller name is:

```text
SMC-PAD Pocket
```

Default mappings:

- Channel `9`, note `40`: `🎥 Camara Ring`
- Channel `9`, note `42`: `📷 Camara Fija`
- Channel `9`, note `43`: replay hotkey

Open `http://localhost:3000/config.html` to monitor incoming MIDI events, map pads, clear mappings, and enable or pause MIDI control. Saved mappings are written to `apps/studio/config.local.json`.

If no MIDI device is connected, the server still runs and the panel remains usable for OBS control.

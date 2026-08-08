# MediaMTX for DEP Studio

This folder contains the local media router configuration for DEP Studio.

## Local Addresses

Production PC detected during setup:

```text
192.168.31.180
```

Default ports:

| Protocol | Port | Use |
| --- | ---: | --- |
| SRT | 8890 | Android camera publishes here |
| RTSP | 8554 | OBS reads from here |
| WebRTC | 8889 | Browser preview |
| WebRTC ICE UDP | 8189 | Browser preview media |
| API | 9997 | Local MediaMTX status |
| Metrics | 9998 | Local metrics |

## Start

```powershell
.\services\media\mediamtx\start-mediamtx.ps1
```

## Status

```powershell
.\services\media\mediamtx\status-mediamtx.ps1
```

## Planned DEP Camera publish URL

```text
srt://192.168.31.180:8890?streamid=publish:dep-camera-1&latency=50000
```

## OBS read URLs

For lowest LAN latency, use SRT directly in an OBS Media Source.
FFmpeg/OBS SRT latency values are expressed in microseconds.

```text
srt://192.168.31.180:8890?streamid=read:dep-camera-1&transtype=live&latency=50000&rcvlatency=50000&peerlatency=50000&tlpktdrop=1&linger=0
```

If the image breaks, step up to the safer 80 ms or 120 ms variants:

```text
srt://192.168.31.180:8890?streamid=read:dep-camera-1&transtype=live&latency=80000&rcvlatency=80000&peerlatency=80000&tlpktdrop=1&linger=0
srt://192.168.31.180:8890?streamid=read:dep-camera-1&transtype=live&latency=120000&rcvlatency=120000&peerlatency=120000&tlpktdrop=1&linger=0
```

RTSP is the compatibility fallback:

```text
rtsp://192.168.31.180:8554/dep-camera-1
```

In OBS, keep network buffering as low as possible while the image remains stable. In FFmpeg options, try:

```text
fflags=nobuffer flags=low_delay probesize=32 analyzeduration=0
```

## Browser Preview

Use this before OBS to confirm MediaMTX is receiving and serving the camera:

```text
http://192.168.31.180:8889/dep-camera-1
```

This uses WebRTC and should have much lower latency than the OBS Media Source.

## Notes

The MediaMTX executable and runtime folders are ignored by Git:

- `bin/`
- `logs/`
- `recordings/`

If Android cannot publish from the same LAN, allow `mediamtx.exe` through Windows Firewall or open UDP `8890`, TCP `8554`, TCP `8889`, and UDP `8189` for private networks.

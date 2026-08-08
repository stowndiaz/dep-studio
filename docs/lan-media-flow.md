# LAN Media Flow

DEP Camera will publish H.264 over SRT to MediaMTX on the production PC. OBS will read the stream from MediaMTX over RTSP.

```text
Android DEP Camera
  H.264 + SRT
  srt://192.168.31.180:8890?streamid=publish:dep-camera-1&latency=50000
        |
        v
MediaMTX on production PC
        |
        | SRT read preferred / RTSP fallback
        v
OBS
  srt://192.168.31.180:8890?streamid=read:dep-camera-1&transtype=live&latency=50000&rcvlatency=50000&peerlatency=50000&tlpktdrop=1&linger=0
  rtsp://192.168.31.180:8554/dep-camera-1
```

## First Milestone

1. Start MediaMTX on the production PC.
2. Add SRT output to DEP Camera.
3. Publish `dep-camera-1` from Android.
4. Confirm MediaMTX sees the path.
5. Add the SRT read URL in OBS. If the OBS build does not read SRT, use the RTSP fallback.

## LAN Checklist

- Phone and PC must be on the same LAN.
- Prefer Ethernet for the production PC.
- Prefer a dedicated Wi-Fi 5/6 access point for phones.
- Open Windows Firewall for MediaMTX if Android cannot connect.
- Start with H.264 before H.265.

## Current PC Server

MediaMTX is configured in:

```text
services/media/mediamtx/mediamtx.dep.yml
```

It is currently set up for:

- SRT ingest on UDP `8890`.
- RTSP read on TCP `8554`.
- Local API on `127.0.0.1:9997`.
- Local metrics on `127.0.0.1:9998`.
- Lower MediaMTX outgoing queue size for LAN latency.

## OBS Latency Notes

- Prefer OBS Media Source with the SRT read URL.
- OBS/FFmpeg SRT latency values are microseconds: `50000` means 50 ms.
- Start with 50 ms on a clean LAN, then use 80 ms or 120 ms if the image glitches.
- Try FFmpeg options: `fflags=nobuffer flags=low_delay probesize=32 analyzeduration=0`.
- If using RTSP, reduce network buffering as much as possible.
- Use the app's `1080p30` profile first; move to `720p60` or `1080p60` only after confirming the phone sustains the profile.

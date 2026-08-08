# OBS Low Latency Setup

Use an OBS Media Source for each DEP Camera stream.

## Camera 1 SRT URL

Start with the 50 ms LAN profile:

```text
srt://192.168.31.180:8890?streamid=read:dep-camera-1&transtype=live&latency=50000&rcvlatency=50000&peerlatency=50000&tlpktdrop=1&linger=0
```

If the image glitches or drops frames, move up one step:

```text
srt://192.168.31.180:8890?streamid=read:dep-camera-1&transtype=live&latency=80000&rcvlatency=80000&peerlatency=80000&tlpktdrop=1&linger=0
```

Stable fallback:

```text
srt://192.168.31.180:8890?streamid=read:dep-camera-1&transtype=live&latency=120000&rcvlatency=120000&peerlatency=120000&tlpktdrop=1&linger=0
```

## OBS Media Source Settings

- Local file: off.
- Restart playback when source becomes active: on.
- Input: use the SRT URL.
- Input format: `mpegts`.
- Network buffering: as low as OBS allows while stable.
- Transform the scene item to a fixed `1920x1080` bounds box so OBS layout does not move when DEP Camera switches between 1080p and 720p.
- FFmpeg options:

```text
fflags=nobuffer flags=low_delay probesize=32768 analyzeduration=0
```

## Notes

- FFmpeg/OBS SRT latency values are microseconds, so `50000` means 50 ms.
- Lower latency can show packet loss sooner. For a four-hour show, prefer the lowest value that stays clean for several minutes.
- Keep the phone on `1080p30` first. It is the best balance of quality, thermal load, and stability.
- Use `720p30 Eco` for lower phone heat and bandwidth. It keeps the same MediaMTX path and OBS URL.
- `720p60` and `1080p60` require Camera2 high-speed mode on the current phone; the normal Camera2 session reports only up to 30 FPS, so DEP Camera marks those profiles unavailable for now.

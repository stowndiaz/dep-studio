# Android SRT Plan

DEP Camera already generates local H.264 with `MediaCodec`. To publish to MediaMTX over SRT, the next layer must packetize encoded H.264 into a transport MediaMTX can demux.

## Target URLs

Publish from Android:

```text
srt://192.168.31.180:8890?streamid=publish:dep-camera-1&latency=50
```

Read from OBS:

```text
rtsp://192.168.31.180:8554/dep-camera-1
```

## Important Detail

MediaMTX supports SRT publishing, and common clients publish H.264 to SRT as MPEG-TS packets. Our current Android encoder produces raw H.264 output buffers, so the LAN publishing layer needs:

1. H.264 access units from `MediaCodec`.
2. SPS/PPS handling from codec config buffers.
3. MPEG-TS muxing.
4. SRT socket publishing to MediaMTX.

## Candidate Implementations

### Controlled Pipeline

Use our existing CameraX + `MediaCodec` pipeline, add:

- MPEG-TS muxer for H.264.
- Android SRT binding, likely `srtdroid` or a small JNI wrapper around Haivision SRT.

This keeps maximum control over camera profiles and future tuning.

### Library Pipeline

Use RootEncoder for SRT streaming. It already supports Android hardware encoding and SRT publishing, but it may push us toward its camera pipeline instead of our CameraX-first pipeline.

## Recommendation

Keep the current CameraX pipeline for now and add a small SRT/MPEG-TS layer. If that gets too slow or fragile, compare against RootEncoder with a thin prototype.

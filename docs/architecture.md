# DEP Studio Architecture

## Local Network Model

```text
                         LOCAL NETWORK
                  Router / Access Point
                           |
          +----------------+----------------+
          |                |                |
      ANDROID        PRODUCTION PC     OTHER MOBILES
    DEP Camera        DEP Studio        DEP Remote
          |                |                |
          | SRT            | WebSocket      | WebSocket
          v                v                v
                    +---------------+
                    |  DEP Studio   |
                    |               |
                    |  Node.js      |
                    |  Express      |
                    |  WebSocket    |
                    |  OBS control  |
                    |  MIDI         |
                    +-------+-------+
                            |
                 manages / supervises
                            |
               +------------+------------+
               |                         |
               v                         v
         +-----------+              +---------+
         | MediaMTX  |              |   OBS   |
         +-----+-----+              +----+----+
               |                         ^
               | SRT / RTSP              |
               +-------------------------+
```

## First Technical Slice

The first useful product slice is intentionally small:

1. DEP Camera opens the Android camera using CameraX.
2. The phone shows a reliable landscape preview.
3. The app keeps the screen awake during capture.
4. Later, the preview pipeline becomes the source for MediaCodec H.264 encoding.
5. Encoded frames are sent over SRT to MediaMTX.
6. OBS consumes MediaMTX as a local production source.

## Deferred

These are important, but not first:

- OBS scene control from mobile devices.
- MIDI control.
- Web control panel.
- mDNS discovery.
- SQLite persistence.

const previewVideo = document.querySelector("#studioPreviewVideo");
const previewCanvas = document.querySelector("#studioPreviewCanvas");
const previewCanvasContext = previewCanvas.getContext("2d", { willReadFrequently: true });
const previewStatus = document.querySelector("#studioPreviewStatus");

const ROOM_ID = "obs-preview";
const rtcConfig = { iceServers: [{ urls: "stun:stun.l.google.com:19302" }] };

let socket = null;
let peer = null;
let videoStatsTimer = null;
let canvasFrame = null;

connect();

window.addEventListener("beforeunload", () => {
  send("webrtc-leave", { roomId: ROOM_ID });
  closePeer();
});

function connect() {
  const protocol = location.protocol === "https:" ? "wss" : "ws";
  socket = new WebSocket(`${protocol}://${location.host}`);

  socket.addEventListener("open", () => {
    setStatus("Esperando");
    send("webrtc-join", { roomId: ROOM_ID, role: "receiver" });
  });
  socket.addEventListener("message", (event) => {
    handleSocketMessage(JSON.parse(event.data));
  });
  socket.addEventListener("close", () => {
    closePeer();
    setStatus("Reconectando");
    setTimeout(connect, 1000);
  });
}

function handleSocketMessage(message) {
  if (message.type === "webrtc-peer-joined" && message.payload.role === "sender") {
    setStatus("Conectando");
  }

  if (message.type === "webrtc-peer-left" && message.payload.role === "sender") {
    closePeer();
    setStatus("Esperando");
  }

  if (message.type === "webrtc-signal") {
    if (!peer) setStatus("Negociando");
    handleSignal(message.payload.signal);
  }
}

async function handleSignal(signal) {
  if (!signal) return;
  if (!peer) createPeer();

  if (signal.description) {
    await peer.setRemoteDescription(signal.description);
    if (signal.description.type === "offer") {
      const answer = await peer.createAnswer();
      await peer.setLocalDescription(answer);
      sendSignal({ description: peer.localDescription });
    }
  }

  if (signal.candidate) {
    await peer.addIceCandidate(signal.candidate).catch(() => {});
  }
}

function createPeer() {
  peer = new RTCPeerConnection(rtcConfig);
  peer.addEventListener("icecandidate", (event) => {
    if (event.candidate) sendSignal({ candidate: event.candidate });
  });
  peer.addEventListener("track", (event) => {
    const [stream] = event.streams;
    if (previewVideo.srcObject !== stream) {
      previewVideo.srcObject = stream;
      previewVideo.play().catch(() => {});
      startVideoStats();
      startCanvasPreview();
    }
    event.track.addEventListener("unmute", () => setStatus("Recibiendo"));
    event.track.addEventListener("mute", () => setStatus("Track mute"));
  });
  peer.addEventListener("connectionstatechange", () => {
    if (peer.connectionState === "connecting") setStatus("Conectando");
    if (peer.connectionState === "connected") setStatus("Conectado");
    if (peer.connectionState === "failed" || peer.connectionState === "disconnected") {
      setStatus("Sin senal");
    }
  });
}

function closePeer() {
  if (peer) {
    peer.close();
    peer = null;
  }
  previewVideo.srcObject = null;
  stopVideoStats();
  stopCanvasPreview();
}

function sendSignal(signal) {
  send("webrtc-signal", { roomId: ROOM_ID, signal });
}

function send(type, payload = {}) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  socket.send(JSON.stringify({ type, payload }));
}

function setStatus(label) {
  previewStatus.textContent = label;
}

function startVideoStats() {
  stopVideoStats();
  videoStatsTimer = setInterval(() => {
    const width = previewVideo.videoWidth || 0;
    const height = previewVideo.videoHeight || 0;
    const state = previewVideo.readyState;
    if (width > 0 && height > 0 && state >= HTMLMediaElement.HAVE_CURRENT_DATA) {
      setStatus(`${width}x${height} luma:${sampleLuma()}`);
      return;
    }
    setStatus(`Video ${width}x${height} r${state}`);
  }, 800);
}

function stopVideoStats() {
  if (!videoStatsTimer) return;
  clearInterval(videoStatsTimer);
  videoStatsTimer = null;
}

function startCanvasPreview() {
  stopCanvasPreview();

  function draw() {
    const width = previewVideo.videoWidth || 640;
    const height = previewVideo.videoHeight || 360;
    if (previewCanvas.width !== width || previewCanvas.height !== height) {
      previewCanvas.width = width;
      previewCanvas.height = height;
    }

    if (previewVideo.readyState >= HTMLMediaElement.HAVE_CURRENT_DATA) {
      previewCanvasContext.drawImage(previewVideo, 0, 0, width, height);
    }

    canvasFrame = requestAnimationFrame(draw);
  }

  draw();
}

function stopCanvasPreview() {
  if (canvasFrame) {
    cancelAnimationFrame(canvasFrame);
    canvasFrame = null;
  }
  previewCanvasContext.clearRect(0, 0, previewCanvas.width, previewCanvas.height);
}

function sampleLuma() {
  if (!previewCanvas.width || !previewCanvas.height) return 0;

  const sampleWidth = Math.min(32, previewCanvas.width);
  const sampleHeight = Math.min(18, previewCanvas.height);
  const image = previewCanvasContext.getImageData(0, 0, sampleWidth, sampleHeight).data;
  let total = 0;

  for (let index = 0; index < image.length; index += 4) {
    total += image[index] + image[index + 1] + image[index + 2];
  }

  return Math.round(total / (image.length / 4) / 3);
}

const previewLocalVideo = document.querySelector("#previewLocalVideo");
const previewDeviceSelect = document.querySelector("#previewDeviceSelect");
const startPreviewSenderButton = document.querySelector("#startPreviewSender");
const stopPreviewSenderButton = document.querySelector("#stopPreviewSender");
const previewSenderStatus = document.querySelector("#previewSenderStatus");

const ROOM_ID = "obs-preview";
const PREVIEW_PROFILE = { width: 640, height: 360, frameRate: 30, bitrate: 700_000 };
const rtcConfig = { iceServers: [{ urls: "stun:stun.l.google.com:19302" }] };

let socket = null;
let peer = null;
let previewStream = null;
let receiverReady = false;

startPreviewSenderButton.addEventListener("click", startPreviewSender);
stopPreviewSenderButton.addEventListener("click", stopPreviewSender);
previewDeviceSelect.addEventListener("change", () => {
  if (previewStream) restartPreviewSender();
});
window.addEventListener("beforeunload", () => {
  send("webrtc-leave", { roomId: ROOM_ID });
  stopPreviewSender();
});

connect();
loadPreviewDevices();
setPreviewSenderStatus("Esperando telefono");

function connect() {
  const protocol = location.protocol === "https:" ? "wss" : "ws";
  socket = new WebSocket(`${protocol}://${location.host}`);

  socket.addEventListener("open", () => {
    send("webrtc-join", { roomId: ROOM_ID, role: "sender" });
  });
  socket.addEventListener("message", (event) => {
    handleSocketMessage(JSON.parse(event.data));
  });
  socket.addEventListener("close", () => {
    receiverReady = false;
    setPreviewSenderStatus("Reconectando");
    setTimeout(connect, 1000);
  });
}

async function loadPreviewDevices() {
  if (!navigator.mediaDevices?.enumerateDevices) {
    setPreviewSenderStatus("Sin mediaDevices");
    return;
  }

  let devices = await navigator.mediaDevices.enumerateDevices();
  if (devices.every((device) => !device.label)) {
    try {
      const permissionStream = await navigator.mediaDevices.getUserMedia({ video: true, audio: false });
      permissionStream.getTracks().forEach((track) => track.stop());
      devices = await navigator.mediaDevices.enumerateDevices();
    } catch (_error) {
      setPreviewSenderStatus("Permiso de camara requerido");
    }
  }

  const videoDevices = devices.filter((device) => device.kind === "videoinput");
  previewDeviceSelect.innerHTML = "";
  videoDevices.forEach((device, index) => {
    const option = document.createElement("option");
    option.value = device.deviceId;
    option.textContent = device.label || `Camara ${index + 1}`;
    previewDeviceSelect.appendChild(option);
  });

  const obsDevice = videoDevices.find((device) => /obs|virtual/i.test(device.label));
  if (obsDevice) previewDeviceSelect.value = obsDevice.deviceId;
  if (!videoDevices.length) setPreviewSenderStatus("No encontre fuentes de video");
}

async function startPreviewSender() {
  if (previewStream) return;

  try {
    const deviceId = previewDeviceSelect.value;
    previewStream = await navigator.mediaDevices.getUserMedia({
      video: {
        deviceId: deviceId ? { exact: deviceId } : undefined,
        width: { ideal: PREVIEW_PROFILE.width },
        height: { ideal: PREVIEW_PROFILE.height },
        aspectRatio: { ideal: 16 / 9 },
        frameRate: { ideal: PREVIEW_PROFILE.frameRate, max: PREVIEW_PROFILE.frameRate }
      },
      audio: false
    });

    previewLocalVideo.srcObject = previewStream;
    await previewLocalVideo.play().catch(() => {});
    updatePreviewDeviceLabel();
    previewLocalVideo.addEventListener("loadeddata", updatePreviewDeviceLabel, { once: true });
    await ensurePeerAndOffer();
  } catch (error) {
    setPreviewSenderStatus(getPreviewErrorMessage(error));
    stopPreviewSender();
  }
}

async function restartPreviewSender() {
  stopPreviewSender();
  await startPreviewSender();
}

function stopPreviewSender() {
  closePeer();
  if (previewStream) {
    previewStream.getTracks().forEach((track) => track.stop());
    previewStream = null;
  }
  previewLocalVideo.srcObject = null;
  setPreviewSenderStatus("Preview detenido");
}

function handleSocketMessage(message) {
  if (message.type === "webrtc-peer-status") {
    receiverReady = Boolean(message.payload.receiver);
    ensurePeerAndOffer();
  }

  if (message.type === "webrtc-peer-joined" && message.payload.role === "receiver") {
    receiverReady = true;
    setPreviewSenderStatus(previewStream ? "Enviando preview" : "Telefono conectado");
    ensurePeerAndOffer(true);
  }

  if (message.type === "webrtc-peer-left" && message.payload.role === "receiver") {
    receiverReady = false;
    closePeer();
    setPreviewSenderStatus(previewStream ? "Esperando telefono" : "Preview listo");
  }

  if (message.type === "webrtc-signal") {
    handleSignal(message.payload.signal);
  }
}

async function ensurePeerAndOffer(forceNew = false) {
  if (!previewStream || !receiverReady || !socket || socket.readyState !== WebSocket.OPEN) return;
  if (forceNew) closePeer();
  if (!peer) createPeer();

  const offer = await peer.createOffer();
  await peer.setLocalDescription(offer);
  sendSignal({ description: peer.localDescription });
}

function createPeer() {
  peer = new RTCPeerConnection(rtcConfig);
  peer.addEventListener("icecandidate", (event) => {
    if (event.candidate) sendSignal({ candidate: event.candidate });
  });
  peer.addEventListener("connectionstatechange", () => {
    if (peer.connectionState === "connected") setPreviewSenderStatus("Enviando preview");
    if (peer.connectionState === "failed") {
      closePeer();
      ensurePeerAndOffer(true);
    }
  });

  previewStream.getTracks().forEach((track) => {
    const sender = peer.addTrack(track, previewStream);
    tunePreviewSender(sender);
  });
}

function tunePreviewSender(sender) {
  const parameters = sender.getParameters();
  parameters.encodings = parameters.encodings?.length ? parameters.encodings : [{}];
  parameters.encodings[0].maxBitrate = PREVIEW_PROFILE.bitrate;
  parameters.encodings[0].maxFramerate = PREVIEW_PROFILE.frameRate;
  sender.setParameters(parameters).catch(() => {});
}

async function handleSignal(signal) {
  if (!signal) return;
  if (!peer && previewStream && receiverReady) createPeer();
  if (!peer) return;

  if (signal.description) {
    await peer.setRemoteDescription(signal.description);
  }

  if (signal.candidate) {
    await peer.addIceCandidate(signal.candidate).catch(() => {});
  }
}

function closePeer() {
  if (!peer) return;
  peer.close();
  peer = null;
}

function sendSignal(signal) {
  send("webrtc-signal", { roomId: ROOM_ID, signal });
}

function send(type, payload = {}) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  socket.send(JSON.stringify({ type, payload }));
}

function setPreviewSenderStatus(label) {
  previewSenderStatus.textContent = label;
  startPreviewSenderButton.disabled = Boolean(previewStream);
  stopPreviewSenderButton.disabled = !previewStream;
}

function updatePreviewDeviceLabel() {
  const track = previewStream?.getVideoTracks()[0];
  if (!track) return;

  const settings = track.getSettings();
  const label = track.label || "Fuente de video";
  const width = settings.width || PREVIEW_PROFILE.width;
  const height = settings.height || PREVIEW_PROFILE.height;
  const frameRate = Math.round(settings.frameRate || PREVIEW_PROFILE.frameRate);
  previewSenderStatus.textContent = `${label}: ${width}x${height} ${frameRate}fps`;
}

function getPreviewErrorMessage(error) {
  if (error?.name === "NotReadableError") {
    return "No pude leer OBS Virtual Camera. Revisa que este iniciada.";
  }

  if (error?.name === "NotAllowedError") {
    return "Permiso de camara denegado.";
  }

  if (error?.name === "NotFoundError") {
    return "No encontre camara virtual.";
  }

  return error?.message || "No pude iniciar preview.";
}

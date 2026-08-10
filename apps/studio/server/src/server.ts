import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import express from "express";
import * as easymidi from "easymidi";
import OBSWebSocket from "obs-websocket-js";
import { WebSocket, WebSocketServer } from "ws";

type ObsAction =
  | { type: "set-obs-scene"; sceneName: string }
  | { type: "trigger-replay" };

type WebRtcRole = "sender" | "receiver";

type SignalSocket = WebSocket & {
  webrtcRoomId?: string | null;
  webrtcRole?: WebRtcRole | null;
};

type MidiEvent = {
  type: string;
  channel?: number;
  note?: number;
  velocity?: number;
  controller?: number;
  value?: number;
  number?: number;
  bytes?: number[];
  mapped?: boolean;
  at: number;
};

type LocalConfig = {
  port?: number;
  obsUrl?: string;
  obsPassword?: string;
  replaySourceName?: string;
  hiddenSceneNames?: string[];
  midiInputName?: string;
  midiOutputName?: string;
  midiControlEnabled?: boolean;
  midiActionCooldownMs?: number;
  midiAllowedChannel?: number;
  midiAllowedNotes?: number[];
  midiMappings?: Record<string, ObsAction>;
};

type AppState = {
  lowerThird: { title: string; subtitle: string; visible: boolean } | null;
  streamScreen: { visible: boolean; mode: "start" | "end"; message: string };
  graphic: { text: string; color: string; token: number } | null;
  audioCue: { name: string; token: number } | null;
  obs: {
    connected: boolean;
    url: string;
    currentScene: string | null;
    scenes: string[];
    replaySourceName: string;
    error: string | null;
  };
  midi: {
    connected: boolean;
    inputName: string;
    outputName: string;
    availableInputs: string[];
    availableOutputs: string[];
    mappings: Record<string, ObsAction>;
    controlEnabled: boolean;
    actionCooldownMs: number;
    allowedChannel: number;
    allowedNotes: number[];
    lastEvent: MidiEvent | null;
    recentEvents: MidiEvent[];
    error: string | null;
  };
  updatedAt: number;
};

const appDir = process.cwd();
const publicDir = path.join(appDir, "frontend", "public");
const configPath = path.join(appDir, "config.local.json");
const localConfig = readLocalConfig();

const PORT = Number(process.env.PORT || localConfig.port || 3000);
const HOST = process.env.HOST || "0.0.0.0";
const OBS_WS_URL = process.env.OBS_WS_URL || localConfig.obsUrl || "ws://127.0.0.1:4455";
const OBS_WS_PASSWORD = process.env.OBS_WS_PASSWORD || localConfig.obsPassword || "";
const REPLAY_SOURCE_NAME =
  process.env.REPLAY_SOURCE_NAME || localConfig.replaySourceName || "Repeticion Instantanea";
const HIDDEN_SCENE_NAMES = localConfig.hiddenSceneNames || ["🔁 Repeticion"];
const MIDI_INPUT_NAME = process.env.MIDI_INPUT_NAME || localConfig.midiInputName || "SMC-PAD Pocket";
const MIDI_OUTPUT_NAME = process.env.MIDI_OUTPUT_NAME || localConfig.midiOutputName || "SMC-PAD Pocket";
const MIDI_ACTION_COOLDOWN_MS = Number(
  process.env.MIDI_ACTION_COOLDOWN_MS || localConfig.midiActionCooldownMs || 1500
);
const MIDI_ALLOWED_CHANNEL = Number(process.env.MIDI_ALLOWED_CHANNEL || localConfig.midiAllowedChannel || 9);
const MIDI_ALLOWED_NOTES =
  localConfig.midiAllowedNotes || [36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51];

let midiMappings: Record<string, ObsAction> = localConfig.midiMappings || {
  "9:40": { type: "set-obs-scene", sceneName: "🎥 Camara Ring" },
  "9:42": { type: "set-obs-scene", sceneName: "📷 Camara Fija" },
  "9:43": { type: "trigger-replay" }
};

const defaultScenes = ["🎥 Camara Ring", "📷 Camara Fija", "🖼️ Camara Doble", "❤️ Camara Comentaristas", "🎤 Entrevista"];
const app = express();
const server = app.listen(PORT, HOST, () => {
  console.log(`DEP Studio panel listo en http://localhost:${PORT}/panel.html`);
  console.log(`Fuente OBS opcional: http://localhost:${PORT}/obs.html`);
  const lanUrls = getLocalUrls(PORT);
  if (lanUrls.length > 0) {
    console.log("Panel LAN:");
    lanUrls.forEach((url) => console.log(`  ${url}/panel.html`));
  }
});

app.use(express.json({ limit: "64kb" }));
app.get("/api/state", (_req, res) => {
  res.json({ ok: true, state: currentState });
});
app.post("/api/command", async (req, res) => {
  const type = String(req.body?.type || "");
  const payload = (req.body?.payload || {}) as Record<string, unknown>;

  if (!type) {
    res.status(400).json({ ok: false, error: "Missing command type." });
    return;
  }

  try {
    await handleMessage(type, payload, null);
    res.json({ ok: true, state: currentState });
  } catch (error) {
    res.status(500).json({ ok: false, error: getErrorMessage(error) });
  }
});
app.use(
  express.static(publicDir, {
    setHeaders: (res) => {
      res.setHeader("Cache-Control", "no-store");
    }
  })
);
app.get("/", (_req, res) => res.redirect("/panel.html"));

const wss = new WebSocketServer({ server });
const clients = new Set<SignalSocket>();
const obs = new OBSWebSocket();
let obsConnecting = false;
let obsReconnectTimer: NodeJS.Timeout | null = null;
let midiInput: easymidi.Input | null = null;
const midiLastTriggerByKey = new Map<string, number>();
const webrtcRooms = new Map<string, { sender: SignalSocket | null; receiver: SignalSocket | null }>();

const currentState: AppState = {
  lowerThird: null,
  streamScreen: {
    visible: false,
    mode: "start",
    message: "Estamos por iniciar"
  },
  graphic: null,
  audioCue: null,
  obs: {
    connected: false,
    url: OBS_WS_URL,
    currentScene: null,
    scenes: defaultScenes,
    replaySourceName: REPLAY_SOURCE_NAME,
    error: null
  },
  midi: {
    connected: false,
    inputName: MIDI_INPUT_NAME,
    outputName: MIDI_OUTPUT_NAME,
    availableInputs: [],
    availableOutputs: [],
    mappings: midiMappings,
    controlEnabled: Boolean(localConfig.midiControlEnabled),
    actionCooldownMs: MIDI_ACTION_COOLDOWN_MS,
    allowedChannel: MIDI_ALLOWED_CHANNEL,
    allowedNotes: MIDI_ALLOWED_NOTES,
    lastEvent: null,
    recentEvents: [],
    error: null
  },
  updatedAt: Date.now()
};

connectObs();
connectMidi();

obs.on("CurrentProgramSceneChanged", (event) => {
  currentState.obs.currentScene = event.sceneName;
  currentState.obs.error = null;
  touchAndBroadcast();
});

obs.on("ConnectionClosed", () => {
  currentState.obs.connected = false;
  currentState.obs.error = "OBS WebSocket desconectado.";
  touchAndBroadcast();
  scheduleObsReconnect();
});

wss.on("connection", (socket: SignalSocket) => {
  clients.add(socket);
  send(socket, { type: "state", payload: currentState });

  socket.on("message", (raw) => {
    let message: { type?: string; payload?: Record<string, unknown> };
    try {
      message = JSON.parse(raw.toString());
    } catch (_error) {
      send(socket, { type: "error", payload: "Mensaje JSON invalido." });
      return;
    }

    if (!message.type) {
      send(socket, { type: "error", payload: "Mensaje sin tipo." });
      return;
    }

    handleMessage(message.type, message.payload || {}, socket).catch((error) => {
      send(socket, { type: "error", payload: getErrorMessage(error) });
    });
  });

  socket.on("close", () => {
    clients.delete(socket);
    leaveWebrtcRoom(socket);
  });
});

async function handleMessage(type: string, payload: Record<string, unknown>, socket: SignalSocket | null) {
  if (type === "webrtc-join" && socket) {
    joinWebrtcRoom(socket, payload);
    return;
  }

  if (type === "webrtc-leave" && socket) {
    leaveWebrtcRoom(socket);
    return;
  }

  if (type === "webrtc-signal" && socket) {
    relayWebrtcSignal(socket, payload);
    return;
  }

  if (type === "show-lower-third") {
    currentState.lowerThird = {
      title: String(payload.title || "").slice(0, 80),
      subtitle: String(payload.subtitle || "").slice(0, 120),
      visible: true
    };
  }

  if (type === "hide-lower-third") {
    currentState.lowerThird = { ...(currentState.lowerThird || { title: "", subtitle: "" }), visible: false };
  }

  if (type === "show-stream-screen") {
    const mode = payload.mode === "end" ? "end" : "start";
    currentState.streamScreen = {
      visible: true,
      mode,
      message: String(payload.message || (mode === "end" ? "Gracias por ver" : "Estamos por iniciar")).slice(0, 90)
    };
  }

  if (type === "hide-stream-screen") {
    currentState.streamScreen = { ...currentState.streamScreen, visible: false };
  }

  if (type === "flash") {
    currentState.graphic = {
      text: String(payload.text || "EN VIVO").slice(0, 80),
      color: String(payload.color || "#00ff66"),
      token: Date.now()
    };
  }

  if (type === "audio-cue") {
    currentState.audioCue = {
      name: String(payload.name || "cue").slice(0, 40),
      token: Date.now()
    };
  }

  if (type === "set-obs-scene") {
    await setObsScene(String(payload.sceneName || ""), socket);
    return;
  }

  if (type === "trigger-replay") {
    await triggerReplay(socket);
    return;
  }

  if (type === "obs-reconnect") {
    await reconnectObs();
    return;
  }

  if (type === "midi-reconnect") {
    connectMidi();
    return;
  }

  if (type === "set-midi-mapping") {
    setMidiMapping(payload, socket);
    return;
  }

  if (type === "clear-midi-mapping") {
    clearMidiMapping(payload, socket);
    return;
  }

  if (type === "set-midi-control-enabled") {
    currentState.midi.controlEnabled = Boolean(payload.enabled);
    saveLocalConfig({ midiControlEnabled: currentState.midi.controlEnabled, midiMappings });
  }

  touchAndBroadcast();
}

function joinWebrtcRoom(socket: SignalSocket, payload: Record<string, unknown>) {
  const role: WebRtcRole = payload.role === "receiver" ? "receiver" : "sender";
  const roomId = String(payload.roomId || "obs-preview").slice(0, 80);
  leaveWebrtcRoom(socket);

  if (!webrtcRooms.has(roomId)) {
    webrtcRooms.set(roomId, { sender: null, receiver: null });
  }

  const room = webrtcRooms.get(roomId)!;
  if (room[role] && room[role] !== socket) {
    send(room[role], { type: "webrtc-replaced", payload: { roomId, role } });
    room[role]?.close();
  }

  room[role] = socket;
  socket.webrtcRoomId = roomId;
  socket.webrtcRole = role;

  send(socket, {
    type: "webrtc-peer-status",
    payload: {
      roomId,
      role,
      sender: Boolean(room.sender),
      receiver: Boolean(room.receiver)
    }
  });
  notifyWebrtcPeer(socket, { type: "webrtc-peer-joined", payload: { roomId, role } });
}

function leaveWebrtcRoom(socket: SignalSocket) {
  const roomId = socket.webrtcRoomId;
  const role = socket.webrtcRole;
  if (!roomId || !role) return;

  const room = webrtcRooms.get(roomId);
  if (room && room[role] === socket) {
    room[role] = null;
    notifyWebrtcPeer(socket, { type: "webrtc-peer-left", payload: { roomId, role } });
    if (!room.sender && !room.receiver) {
      webrtcRooms.delete(roomId);
    }
  }

  socket.webrtcRoomId = null;
  socket.webrtcRole = null;
}

function relayWebrtcSignal(socket: SignalSocket, payload: Record<string, unknown>) {
  notifyWebrtcPeer(socket, {
    type: "webrtc-signal",
    payload: {
      from: socket.webrtcRole,
      signal: payload.signal
    }
  });
}

function notifyWebrtcPeer(socket: SignalSocket, message: unknown) {
  const room = socket.webrtcRoomId ? webrtcRooms.get(socket.webrtcRoomId) : null;
  if (!room || !socket.webrtcRole) return;

  const targetRole = socket.webrtcRole === "sender" ? "receiver" : "sender";
  send(room[targetRole], message);
}

async function reconnectObs() {
  try {
    await obs.disconnect();
  } catch (_error) {
    // OBS may already be disconnected.
  }
  currentState.obs.connected = false;
  await connectObs();
}

async function connectObs() {
  if (obsConnecting || currentState.obs.connected) return;
  obsConnecting = true;
  currentState.obs.error = null;
  touchAndBroadcast();

  try {
    await obs.connect(OBS_WS_URL, OBS_WS_PASSWORD);
    currentState.obs.connected = true;
    currentState.obs.error = null;
    await refreshObsScenes();
  } catch (error) {
    currentState.obs.connected = false;
    currentState.obs.error = getErrorMessage(error);
    if (!currentState.obs.error.toLowerCase().includes("authentication failed")) {
      scheduleObsReconnect();
    }
  } finally {
    obsConnecting = false;
    touchAndBroadcast();
  }
}

function scheduleObsReconnect() {
  if (obsReconnectTimer) return;
  obsReconnectTimer = setTimeout(() => {
    obsReconnectTimer = null;
    connectObs();
  }, 3000);
}

async function refreshObsScenes() {
  const [sceneList, currentScene] = await Promise.all([
    obs.call("GetSceneList"),
    obs.call("GetCurrentProgramScene")
  ]);

  currentState.obs.scenes = sceneList.scenes
    .map((scene) => String(scene.sceneName || ""))
    .filter(Boolean)
    .filter((sceneName) => !HIDDEN_SCENE_NAMES.includes(sceneName));
  currentState.obs.currentScene = String(currentScene.currentProgramSceneName || "");
}

async function setObsScene(sceneName: string, socket: WebSocket | null) {
  if (!sceneName) {
    send(socket, { type: "error", payload: "Escena invalida." });
    return;
  }

  if (!currentState.obs.connected) {
    await connectObs();
  }

  if (!currentState.obs.connected) {
    send(socket, { type: "error", payload: currentState.obs.error || "OBS no esta conectado." });
    return;
  }

  try {
    await obs.call("SetCurrentProgramScene", { sceneName });
    currentState.obs.currentScene = sceneName;
    currentState.obs.error = null;
  } catch (error) {
    currentState.obs.error = getErrorMessage(error);
    send(socket, { type: "error", payload: currentState.obs.error });
  }

  touchAndBroadcast();
}

async function triggerReplay(socket: WebSocket | null) {
  if (!currentState.obs.connected) {
    await connectObs();
  }

  if (!currentState.obs.connected) {
    send(socket, { type: "error", payload: currentState.obs.error || "OBS no esta conectado." });
    return;
  }

  try {
    await obs.call("TriggerHotkeyByName", {
      hotkeyName: "ReplaySource.Replay",
      contextName: REPLAY_SOURCE_NAME
    });
    currentState.obs.error = null;
  } catch (error) {
    currentState.obs.error = getErrorMessage(error);
    send(socket, { type: "error", payload: currentState.obs.error });
  }

  touchAndBroadcast();
}

function connectMidi() {
  currentState.midi.availableInputs = easymidi.getInputs();
  currentState.midi.availableOutputs = easymidi.getOutputs();

  if (midiInput) {
    midiInput.close();
    midiInput = null;
  }

  const inputName = findMidiName(currentState.midi.availableInputs, MIDI_INPUT_NAME);
  if (!inputName) {
    currentState.midi.connected = false;
    currentState.midi.error = `No encontre entrada MIDI para ${MIDI_INPUT_NAME}.`;
    touchAndBroadcast();
    return;
  }

  try {
    midiInput = new easymidi.Input(inputName);
    currentState.midi.connected = true;
    currentState.midi.inputName = inputName;
    currentState.midi.outputName = findMidiName(currentState.midi.availableOutputs, MIDI_OUTPUT_NAME) || MIDI_OUTPUT_NAME;
    currentState.midi.error = null;

    midiInput.on("noteon", (message) => {
      if (!message.velocity || message.velocity <= 0) return;
      handleMidiNote(message).catch((error) => {
        currentState.midi.error = getErrorMessage(error);
        touchAndBroadcast();
      });
    });
    midiInput.on("noteoff", (message) => recordMidiEvent("noteoff", message));
    midiInput.on("cc", (message) => recordMidiEvent("cc", message));
    midiInput.on("program", (message) => recordMidiEvent("program", message));
    midiInput.on("sysex", (message) => recordMidiEvent("sysex", message));
  } catch (error) {
    currentState.midi.connected = false;
    currentState.midi.error = getErrorMessage(error);
  }

  touchAndBroadcast();
}

function findMidiName(names: string[], expected: string) {
  return names.find((name) => name === expected) || names.find((name) => name.includes(expected));
}

async function handleMidiNote(message: easymidi.MidiMessage) {
  const channel = Number(message.channel);
  const note = Number(message.note);
  const key = `${channel}:${note}`;
  const mapping = midiMappings[key] || midiMappings[String(note)];
  const now = Date.now();

  recordMidiEvent("noteon", { ...message, mapped: Boolean(mapping), at: now });

  if (channel !== MIDI_ALLOWED_CHANNEL || !MIDI_ALLOWED_NOTES.includes(note)) return;
  if (!mapping || !currentState.midi.controlEnabled) return;

  const lastAt = midiLastTriggerByKey.get(key) || 0;
  if (now - lastAt < MIDI_ACTION_COOLDOWN_MS) return;
  midiLastTriggerByKey.set(key, now);

  if (mapping.type === "set-obs-scene") {
    await setObsScene(mapping.sceneName, null);
  }

  if (mapping.type === "trigger-replay") {
    await triggerReplay(null);
  }
}

function recordMidiEvent(type: string, message: easymidi.MidiMessage & { mapped?: boolean; at?: number }) {
  const event: MidiEvent = {
    type,
    channel: message.channel,
    note: message.note,
    velocity: message.velocity,
    controller: message.controller,
    value: message.value,
    number: message.number,
    bytes: message.bytes,
    mapped: Boolean(message.mapped),
    at: message.at || Date.now()
  };

  currentState.midi.lastEvent = event;
  currentState.midi.recentEvents = [
    event,
    ...currentState.midi.recentEvents.filter((item) => midiEventKey(item) !== midiEventKey(event))
  ].slice(0, 12);
  touchAndBroadcast();
}

function midiEventKey(event: MidiEvent) {
  if (event.type === "sysex") return `${event.type}:${(event.bytes || []).join("-")}`;
  return `${event.type}:${event.channel}:${event.note}:${event.controller}:${event.number}`;
}

function setMidiMapping(payload: Record<string, unknown>, socket: WebSocket | null) {
  const channel = Number(payload.channel);
  const note = Number(payload.note);
  const actionType = String(payload.actionType || "");

  if (!Number.isFinite(channel) || !Number.isFinite(note)) {
    send(socket, { type: "error", payload: "Selecciona primero un pad MIDI." });
    return;
  }

  const key = `${channel}:${note}`;
  if (actionType === "set-obs-scene") {
    const sceneName = String(payload.sceneName || "");
    if (!sceneName) {
      send(socket, { type: "error", payload: "Selecciona una escena." });
      return;
    }
    midiMappings[key] = { type: "set-obs-scene", sceneName };
  } else if (actionType === "trigger-replay") {
    midiMappings[key] = { type: "trigger-replay" };
  } else {
    send(socket, { type: "error", payload: "Accion MIDI invalida." });
    return;
  }

  currentState.midi.mappings = midiMappings;
  saveLocalConfig({ midiMappings });
  touchAndBroadcast();
}

function clearMidiMapping(payload: Record<string, unknown>, socket: WebSocket | null) {
  const channel = Number(payload.channel);
  const note = Number(payload.note);

  if (!Number.isFinite(channel) || !Number.isFinite(note)) {
    send(socket, { type: "error", payload: "Selecciona primero un pad MIDI." });
    return;
  }

  delete midiMappings[`${channel}:${note}`];
  delete midiMappings[String(note)];
  currentState.midi.mappings = midiMappings;
  saveLocalConfig({ midiMappings });
  touchAndBroadcast();
}

function touchAndBroadcast() {
  currentState.updatedAt = Date.now();
  broadcast({ type: "state", payload: currentState });
}

function broadcast(message: unknown) {
  const encoded = JSON.stringify(message);
  for (const socket of clients) {
    if (socket.readyState === WebSocket.OPEN) {
      socket.send(encoded);
    }
  }
}

function send(socket: WebSocket | null, message: unknown) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  socket.send(JSON.stringify(message));
}

function getLocalUrls(port: number) {
  return Object.values(os.networkInterfaces())
    .flat()
    .filter((item): item is os.NetworkInterfaceInfo => Boolean(item))
    .filter((item) => item.family === "IPv4" && !item.internal)
    .map((item) => `http://${item.address}:${port}`);
}

function getErrorMessage(error: unknown) {
  if (error instanceof Error) return error.message;
  return String(error || "Error desconocido.");
}

function readLocalConfig(): LocalConfig {
  if (!fs.existsSync(configPath)) return {};

  try {
    return JSON.parse(fs.readFileSync(configPath, "utf8").replace(/^\uFEFF/, "")) as LocalConfig;
  } catch (error) {
    console.warn(`No se pudo leer config.local.json: ${getErrorMessage(error)}`);
    return {};
  }
}

function saveLocalConfig(updates: LocalConfig) {
  const nextConfig: LocalConfig = {
    ...localConfig,
    port: PORT,
    obsUrl: OBS_WS_URL,
    obsPassword: OBS_WS_PASSWORD,
    replaySourceName: REPLAY_SOURCE_NAME,
    hiddenSceneNames: HIDDEN_SCENE_NAMES,
    midiInputName: MIDI_INPUT_NAME,
    midiOutputName: MIDI_OUTPUT_NAME,
    midiActionCooldownMs: MIDI_ACTION_COOLDOWN_MS,
    midiAllowedChannel: MIDI_ALLOWED_CHANNEL,
    midiAllowedNotes: MIDI_ALLOWED_NOTES,
    midiControlEnabled: currentState.midi.controlEnabled,
    midiMappings,
    ...updates
  };

  fs.writeFileSync(configPath, `${JSON.stringify(nextConfig, null, 2)}\n`, "utf8");
}

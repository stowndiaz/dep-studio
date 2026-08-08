const statusEl = document.querySelector("#status");
const obsStatusEl = document.querySelector("#obsStatus");
const midiStatusEl = document.querySelector("#midiStatus");
const midiInputEl = document.querySelector("#midiInput");
const midiLastNoteEl = document.querySelector("#midiLastNote");
const midiLastMetaEl = document.querySelector("#midiLastMeta");
const midiActionEl = document.querySelector("#midiAction");
const midiSceneEl = document.querySelector("#midiScene");
const midiSceneLabelEl = document.querySelector("#midiSceneLabel");
const midiEventsEl = document.querySelector("#midiEvents");
const midiControlToggleEl = document.querySelector("#midiControlToggle");
const errorTextEl = document.querySelector("#errorText");

let selectedMidiEvent = null;
let midiControlEnabled = false;
let socket;

connect();

document.querySelector("#saveMidiMapping").addEventListener("click", () => {
  if (!selectedMidiEvent) return;
  send("set-midi-mapping", {
    channel: selectedMidiEvent.channel,
    note: selectedMidiEvent.note,
    actionType: midiActionEl.value,
    sceneName: midiSceneEl.value
  });
});

document.querySelector("#clearMidiMapping").addEventListener("click", () => {
  if (!selectedMidiEvent) return;
  send("clear-midi-mapping", {
    channel: selectedMidiEvent.channel,
    note: selectedMidiEvent.note
  });
});

document.querySelector("#midiControlToggle").addEventListener("click", () => {
  send("set-midi-control-enabled", { enabled: !midiControlEnabled });
});

document.querySelector("#midiReconnect").addEventListener("click", () => send("midi-reconnect"));
midiActionEl.addEventListener("change", () => {
  midiSceneLabelEl.classList.toggle("hidden", midiActionEl.value !== "set-obs-scene");
});

function connect() {
  const protocol = location.protocol === "https:" ? "wss" : "ws";
  socket = new WebSocket(`${protocol}://${location.host}`);

  socket.addEventListener("open", () => setStatus(true));
  socket.addEventListener("message", (event) => {
    const message = JSON.parse(event.data);
    if (message.type === "state") renderState(message.payload);
    if (message.type === "error") showError(message.payload);
  });
  socket.addEventListener("close", () => {
    setStatus(false);
    setTimeout(connect, 1000);
  });
}

function send(type, payload = {}) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  socket.send(JSON.stringify({ type, payload }));
}

function renderState(state) {
  const obs = state.obs || {};
  const midi = state.midi || {};

  obsStatusEl.textContent = obs.connected ? "OBS ON" : "OBS OFF";
  obsStatusEl.classList.toggle("status-on", Boolean(obs.connected));
  obsStatusEl.classList.toggle("status-off", !obs.connected);
  renderMidiSceneOptions(obs.scenes || []);
  renderMidi(midi);
}

function setStatus(connected) {
  statusEl.textContent = connected ? "PANEL ON" : "PANEL OFF";
  statusEl.classList.toggle("status-on", connected);
  statusEl.classList.toggle("status-off", !connected);
}

function renderMidi(midi) {
  const connected = Boolean(midi.connected);
  midiStatusEl.textContent = connected ? "MIDI ON" : "MIDI OFF";
  midiStatusEl.classList.toggle("status-on", connected);
  midiStatusEl.classList.toggle("status-off", !connected);
  midiControlEnabled = Boolean(midi.controlEnabled);
  midiControlToggleEl.textContent = midiControlEnabled ? "Pausar" : "Activar";
  midiControlToggleEl.classList.toggle("primary", midiControlEnabled);
  midiInputEl.textContent = midi.inputName ? `Entrada: ${midi.inputName}` : "Sin entrada";

  if (midi.lastEvent) {
    selectedMidiEvent = midi.lastEvent;
    midiLastNoteEl.textContent = formatEventTitle(midi.lastEvent);
    midiLastMetaEl.textContent = formatEventMeta(midi.lastEvent);
    applyMappingToForm(getMapping(midi.lastEvent, midi.mappings || {}));
  }

  renderMidiEvents(midi.recentEvents || [], midi.mappings || {});
}

function renderMidiSceneOptions(scenes) {
  const previous = midiSceneEl.dataset.scenes || "";
  const next = JSON.stringify(scenes);
  if (previous === next) return;

  midiSceneEl.innerHTML = "";
  scenes.forEach((sceneName) => {
    const option = document.createElement("option");
    option.value = sceneName;
    option.textContent = sceneName;
    midiSceneEl.appendChild(option);
  });
  midiSceneEl.dataset.scenes = next;
}

function renderMidiEvents(events, mappings) {
  midiEventsEl.innerHTML = "";
  events.forEach((event) => {
    const mapping = getMapping(event, mappings);
    const button = document.createElement("button");
    button.type = "button";
    button.className = "midi-event";
    button.textContent = mapping
      ? `${formatEventTitle(event)} -> ${formatMapping(mapping)}`
      : `${formatEventTitle(event)} / ${formatEventMeta(event)}`;
    button.addEventListener("click", () => {
      selectedMidiEvent = event;
      midiLastNoteEl.textContent = formatEventTitle(event);
      midiLastMetaEl.textContent = formatEventMeta(event);
      applyMappingToForm(mapping);
    });
    midiEventsEl.appendChild(button);
  });
}

function getMapping(event, mappings) {
  return mappings[`${event.channel}:${event.note}`] || mappings[String(event.note)];
}

function formatMapping(mapping) {
  if (mapping.type === "set-obs-scene") return mapping.sceneName;
  if (mapping.type === "trigger-replay") return "Lanzar repeticion";
  return "Accion";
}

function applyMappingToForm(mapping) {
  if (!mapping) return;
  midiActionEl.value = mapping.type;
  if (mapping.sceneName) midiSceneEl.value = mapping.sceneName;
  midiSceneLabelEl.classList.toggle("hidden", midiActionEl.value !== "set-obs-scene");
}

function formatEventTitle(event) {
  if (event.type === "sysex") return "SysEx";
  if (event.note !== undefined) return `Nota ${event.note}`;
  if (event.controller !== undefined) return `CC ${event.controller}`;
  if (event.number !== undefined) return `Programa ${event.number}`;
  return event.type || "MIDI";
}

function formatEventMeta(event) {
  if (event.type === "sysex") return bytesToHex(event.bytes || []);
  if (event.note !== undefined) return `Canal ${event.channel} / Vel ${event.velocity}`;
  if (event.controller !== undefined) return `Canal ${event.channel} / Valor ${event.value}`;
  return `Canal ${event.channel}`;
}

function bytesToHex(bytes) {
  return bytes.map((byte) => byte.toString(16).padStart(2, "0").toUpperCase()).join(" ");
}

function showError(message) {
  errorTextEl.textContent = message;
  errorTextEl.classList.remove("hidden");
}

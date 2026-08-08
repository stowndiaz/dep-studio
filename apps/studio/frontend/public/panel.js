const statusEl = document.querySelector("#status");
const titleEl = document.querySelector("#title");
const subtitleEl = document.querySelector("#subtitle");
const flashTextEl = document.querySelector("#flashText");
const obsStatusEl = document.querySelector("#obsStatus");
const midiStatusEl = document.querySelector("#midiStatus");
const currentSceneEl = document.querySelector("#currentScene");
const obsErrorEl = document.querySelector("#obsError");
const sceneButtonsEl = document.querySelector("#sceneButtons");
const swatches = Array.from(document.querySelectorAll(".swatch"));

let selectedColor = "#00ff66";
let socket;
let scenesSignature = "";

connect();

document.querySelector("#showLower").addEventListener("click", () => {
  send("show-lower-third", {
    title: titleEl.value,
    subtitle: subtitleEl.value
  });
});

document.querySelector("#hideLower").addEventListener("click", () => send("hide-lower-third"));
document.querySelector("#obsReconnect").addEventListener("click", () => send("obs-reconnect"));
document.querySelector("#triggerReplay").addEventListener("click", () => send("trigger-replay"));
document.querySelector("#showStartScreen").addEventListener("click", () => {
  send("show-stream-screen", { mode: "start", message: "Estamos por iniciar" });
});
document.querySelector("#showEndScreen").addEventListener("click", () => {
  send("show-stream-screen", { mode: "end", message: "Gracias por ver" });
});
document.querySelector("#hideStreamScreen").addEventListener("click", () => send("hide-stream-screen"));
document.querySelector("#flash").addEventListener("click", () => {
  send("flash", {
    text: flashTextEl.value,
    color: selectedColor
  });
});

document.querySelectorAll("[data-cue]").forEach((button) => {
  button.addEventListener("click", () => send("audio-cue", { name: button.dataset.cue }));
});

swatches.forEach((button) => {
  button.addEventListener("click", () => {
    selectedColor = button.dataset.color;
    swatches.forEach((item) => item.classList.toggle("active", item === button));
  });
});

function connect() {
  const protocol = location.protocol === "https:" ? "wss" : "ws";
  socket = new WebSocket(`${protocol}://${location.host}`);

  socket.addEventListener("open", () => setPanelStatus(true));
  socket.addEventListener("message", (event) => {
    const message = JSON.parse(event.data);
    if (message.type === "state") renderState(message.payload);
    if (message.type === "error") showObsError(message.payload);
  });
  socket.addEventListener("close", () => {
    setPanelStatus(false);
    setTimeout(connect, 1000);
  });
}

function send(type, payload = {}) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  socket.send(JSON.stringify({ type, payload }));
}

function setPanelStatus(connected) {
  statusEl.textContent = connected ? "PANEL ON" : "PANEL OFF";
  statusEl.classList.toggle("status-on", connected);
  statusEl.classList.toggle("status-off", !connected);
}

function renderState(state) {
  renderObs(state.obs || {});
  renderMidi(state.midi || {});
}

function renderObs(obs) {
  const connected = Boolean(obs.connected);
  obsStatusEl.textContent = connected ? "OBS ON" : "OBS OFF";
  obsStatusEl.classList.toggle("status-on", connected);
  obsStatusEl.classList.toggle("status-off", !connected);
  currentSceneEl.textContent = obs.currentScene ? `Actual: ${obs.currentScene}` : "Sin escena detectada";
  renderSceneButtons(obs.scenes || [], obs.currentScene);

  if (obs.error) {
    showObsError(obs.error);
  } else {
    obsErrorEl.classList.add("hidden");
    obsErrorEl.textContent = "";
  }
}

function renderSceneButtons(scenes, currentScene) {
  const signature = JSON.stringify(scenes);
  if (signature !== scenesSignature) {
    sceneButtonsEl.innerHTML = "";
    scenes.forEach((sceneName) => {
      const button = document.createElement("button");
      button.type = "button";
      button.className = "scene-button";
      button.dataset.sceneName = sceneName;
      button.textContent = sceneName;
      button.addEventListener("click", () => send("set-obs-scene", { sceneName }));
      sceneButtonsEl.appendChild(button);
    });
    scenesSignature = signature;
  }

  Array.from(sceneButtonsEl.children).forEach((button) => {
    button.classList.toggle("active", button.dataset.sceneName === currentScene);
  });
}

function showObsError(message) {
  obsErrorEl.textContent = message;
  obsErrorEl.classList.remove("hidden");
}

function renderMidi(midi) {
  const connected = Boolean(midi.connected);
  midiStatusEl.textContent = connected ? "MIDI ON" : "MIDI OFF";
  midiStatusEl.classList.toggle("status-on", connected);
  midiStatusEl.classList.toggle("status-off", !connected);
}

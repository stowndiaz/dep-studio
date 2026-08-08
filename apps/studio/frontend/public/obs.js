const lowerThird = document.querySelector("#lowerThird");
const lowerTitle = document.querySelector("#lowerTitle");
const lowerSubtitle = document.querySelector("#lowerSubtitle");
const flashLayer = document.querySelector("#flashLayer");
const audioToast = document.querySelector("#audioToast");
const streamScreen = document.querySelector("#streamScreen");
const streamBackdropText = document.querySelector("#streamBackdropText");
const streamScreenLabel = document.querySelector("#streamScreenLabel");

let lastFlashToken = null;
let lastAudioToken = null;
let socket;

connect();

function connect() {
  const protocol = location.protocol === "https:" ? "wss" : "ws";
  socket = new WebSocket(`${protocol}://${location.host}`);

  socket.addEventListener("message", (event) => {
    const message = JSON.parse(event.data);
    if (message.type === "state") render(message.payload);
  });

  socket.addEventListener("close", () => {
    setTimeout(connect, 1000);
  });
}

function render(state) {
  const lower = state.lowerThird;
  if (lower) {
    lowerTitle.textContent = lower.title || "";
    lowerSubtitle.textContent = lower.subtitle || "";
    lowerThird.classList.toggle("visible", Boolean(lower.visible));
  }

  const screen = state.streamScreen;
  const screenVisible = Boolean(screen && screen.visible);
  if (screen) {
    const mode = screen.mode === "end" ? "end" : "start";
    streamBackdropText.textContent = mode === "end" ? "NOS VEMOS" : "INICIANDO";
    streamScreenLabel.textContent = screen.message || "DEP STUDIO";
    streamScreen.dataset.mode = mode;
  }
  streamScreen.classList.toggle("visible", screenVisible);
  streamScreen.setAttribute("aria-hidden", String(!screenVisible));

  if (state.graphic && state.graphic.token !== lastFlashToken) {
    lastFlashToken = state.graphic.token;
    runFlash(state.graphic.text, state.graphic.color);
  }

  if (state.audioCue && state.audioCue.token !== lastAudioToken) {
    lastAudioToken = state.audioCue.token;
    showAudioCue(state.audioCue.name);
    playCue();
  }
}

function runFlash(text, color) {
  flashLayer.textContent = text;
  flashLayer.style.setProperty("--flash-color", color || "#00ff66");
  flashLayer.classList.remove("run");
  void flashLayer.offsetWidth;
  flashLayer.classList.add("run");
}

function showAudioCue(name) {
  audioToast.textContent = name.toUpperCase();
  audioToast.classList.remove("visible");
  void audioToast.offsetWidth;
  audioToast.classList.add("visible");
}

function playCue() {
  const audioContext = new AudioContext();
  const oscillator = audioContext.createOscillator();
  const gain = audioContext.createGain();

  oscillator.type = "square";
  oscillator.frequency.setValueAtTime(880, audioContext.currentTime);
  oscillator.frequency.exponentialRampToValueAtTime(220, audioContext.currentTime + 0.22);
  gain.gain.setValueAtTime(0.0001, audioContext.currentTime);
  gain.gain.exponentialRampToValueAtTime(0.14, audioContext.currentTime + 0.02);
  gain.gain.exponentialRampToValueAtTime(0.0001, audioContext.currentTime + 0.28);

  oscillator.connect(gain);
  gain.connect(audioContext.destination);
  oscillator.start();
  oscillator.stop(audioContext.currentTime + 0.3);
}

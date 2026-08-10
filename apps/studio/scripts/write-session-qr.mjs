import fs from "node:fs";
import path from "node:path";
import QRCode from "qrcode";

const [payload, outputPath, lanIp, panelUrl] = process.argv.slice(2);

if (!payload || !outputPath) {
  console.error("Usage: node write-session-qr.mjs <payload> <outputPath> [lanIp] [panelUrl]");
  process.exit(1);
}

const svg = await QRCode.toString(payload, {
  type: "svg",
  errorCorrectionLevel: "M",
  margin: 2,
  width: 440,
  color: {
    dark: "#070808",
    light: "#f5f7f2"
  }
});

function escapeHtml(value) {
  return String(value || "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

const safePanelUrl = escapeHtml(panelUrl);
const safeLanIp = escapeHtml(lanIp);

const html = `<!doctype html>
<html lang="es">
  <head>
    <meta charset="utf-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1" />
    <title>DEP Studio QR</title>
    <style>
      body {
        margin: 0;
        min-height: 100vh;
        display: grid;
        place-items: center;
        background: #070808;
        color: #f5f7f2;
        font-family: "Segoe UI", sans-serif;
      }
      main {
        width: min(92vw, 620px);
        display: grid;
        gap: 18px;
        justify-items: center;
        text-align: center;
      }
      .qr {
        border-radius: 24px;
        padding: 24px;
        background: #f5f7f2;
        box-shadow: 0 28px 80px rgba(0, 0, 0, 0.45);
      }
      h1 {
        margin: 0;
        font-size: clamp(2.2rem, 8vw, 4.8rem);
        line-height: 0.95;
      }
      p {
        margin: 0;
        color: #97a19a;
        font-weight: 700;
      }
      code {
        color: #00ff66;
        font-size: 1.05rem;
        overflow-wrap: anywhere;
      }
    </style>
  </head>
  <body>
    <main>
      <h1>DEP Studio</h1>
      <div class="qr">${svg}</div>
      <p>Escanea este QR desde la app DEP Camera.</p>
      <code>${safePanelUrl}</code>
      <p>IP LAN: ${safeLanIp}</p>
    </main>
  </body>
</html>`;

fs.mkdirSync(path.dirname(outputPath), { recursive: true });
fs.writeFileSync(outputPath, html, "utf8");

import Foundation

enum DashboardHTML {
    static func render(token: String) -> String {
        let escapedToken = token.replacingOccurrences(of: "\"", with: "")
        return """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>LumenDesk — Live Screen Control</title>
<style>
  :root {
    --bg: #171b24;
    --panel: rgba(255, 255, 255, 0.045);
    --border: rgba(137, 201, 248, 0.16);
    --text: #ffffff;
    --muted: rgba(232, 240, 252, 0.62);
    --cyan: #21d8f7;
    --blue: #1894f5;
    --indigo: #3861e8;
    --sky: #89c9f8;
    --danger: #ff453a;
    --ok: #30d158;
    --warn: #ffd60a;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "Segoe UI", system-ui, sans-serif;
    background: radial-gradient(circle at 20% 0%, #16243d 0%, var(--bg) 52%), var(--bg);
    color: var(--text);
    min-height: 100vh;
    display: flex;
    flex-direction: column;
  }
  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 13px 22px;
    border-bottom: 1px solid var(--border);
    background: rgba(16, 22, 34, 0.68);
    backdrop-filter: blur(26px) saturate(180%);
    position: sticky;
    top: 0;
    z-index: 10;
  }
  .brand { display: flex; align-items: center; gap: 11px; }
  .orb {
    width: 10px; height: 10px; border-radius: 50%;
    background: rgba(255,255,255,0.3); transition: all 0.25s ease;
  }
  .orb.active { background: var(--blue); }
  .orb.paused { background: var(--danger); }
  h1 { font-size: 15px; font-weight: 600; letter-spacing: -0.1px; }
  .subtitle { font-size: 12px; color: var(--muted); }
  .header-actions { display: flex; align-items: center; gap: 8px; }
  button {
    border: 1px solid var(--border);
    background: rgba(255, 255, 255, 0.08);
    backdrop-filter: blur(18px);
    color: var(--text);
    padding: 7px 14px;
    border-radius: 999px;
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
    transition: all 0.16s ease;
  }
  button:hover { background: rgba(255, 255, 255, 0.14); border-color: rgba(255, 255, 255, 0.28); }
  button.primary { background: rgba(10, 132, 255, 0.85); border-color: rgba(255, 255, 255, 0.28); color: #fff; }
  button.danger { background: rgba(255, 69, 58, 0.20); border-color: rgba(255, 69, 58, 0.45); color: #ffd4d1; }
  button.danger:hover { background: rgba(255, 69, 58, 0.34); }
  main {
    flex: 1;
    display: grid;
    grid-template-columns: 1fr 330px;
    gap: 16px;
    padding: 16px;
    max-width: 1680px;
    width: 100%;
    margin: 0 auto;
  }
  .stage-card {
    background: var(--panel);
    backdrop-filter: blur(26px) saturate(160%);
    border: 1px solid var(--border);
    border-radius: 22px;
    padding: 12px;
    display: flex;
    flex-direction: column;
    gap: 10px;
    transition: border-color 0.25s ease;
  }
  .stage-card.glow-on {
    border-color: rgba(77, 163, 255, 0.72);
  }
  .stage-bar { display: flex; align-items: center; justify-content: space-between; font-size: 12px; color: var(--muted); padding: 0 4px; }
  .viewport {
    position: relative;
    background: #02050c;
    border-radius: 10px;
    overflow: hidden;
    display: flex;
    align-items: center;
    justify-content: center;
    min-height: 420px;
    border: 1px solid rgba(56, 189, 248, 0.14);
  }
  .viewport img { width: 100%; height: auto; display: block; cursor: crosshair; user-select: none; }
  .perm-banner {
    display: none; position: absolute; inset: 0;
    background: rgba(4, 8, 18, 0.92);
    flex-direction: column; align-items: center; justify-content: center;
    text-align: center; padding: 28px; gap: 12px;
  }
  .perm-banner.show { display: flex; }
  .sidebar { display: flex; flex-direction: column; gap: 14px; }
  .card {
    background: var(--panel); border: 1px solid var(--border);
    border-radius: 14px; padding: 14px;
    display: flex; flex-direction: column; gap: 10px;
  }
  .card h2 { font-size: 11px; text-transform: uppercase; letter-spacing: 0.9px; color: var(--cyan); }
  .pill-row { display: flex; flex-wrap: wrap; gap: 6px; }
  .badge {
    font-size: 11px; padding: 4px 8px; border-radius: 999px;
    border: 1px solid var(--border); background: rgba(255,255,255,0.04);
  }
  .badge.ok { border-color: rgba(48, 209, 88, 0.5); color: #8ff0a4; }
  .badge.miss { border-color: rgba(255, 214, 10, 0.5); color: #ffe57f; }
  .toggle-row { display: flex; align-items: center; justify-content: space-between; font-size: 12px; }
  input[type="range"] { width: 130px; accent-color: var(--cyan); }
  .type-box { display: flex; gap: 6px; }
  .type-box input {
    flex: 1; background: rgba(3, 8, 18, 0.9); border: 1px solid var(--border);
    border-radius: 8px; padding: 7px 9px; color: var(--text); font-size: 12px;
  }
  .log {
    max-height: 250px; overflow-y: auto; display: flex; flex-direction: column; gap: 6px;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 11px;
  }
  .log-item {
    padding: 6px 8px; background: rgba(255, 255, 255, 0.03);
    border-left: 2px solid var(--blue); border-radius: 4px;
    line-height: 1.35; word-break: break-word;
  }
  .log-time { color: var(--muted); font-size: 10px; }
  @media (max-width: 1040px) { main { grid-template-columns: 1fr; } }
</style>
</head>
<body>
<header>
  <div class="brand">
    <svg width="24" height="24" viewBox="0 0 256 256" fill="none"><defs><linearGradient id="ldG" x1="36" y1="214" x2="224" y2="32" gradientUnits="userSpaceOnUse"><stop offset="0%" stop-color="#3861E8"/><stop offset="52%" stop-color="#1894F5"/><stop offset="100%" stop-color="#21D8F7"/></linearGradient></defs><path d="M150 58 L78 58 C55 58 42 71 42 94 L42 174 C42 197 55 210 78 210 L170 210 C193 210 206 197 206 174 L206 112 L190 126 L190 172 C190 186 183 193 168 193 L80 193 C65 193 58 186 58 172 L58 96 C58 82 65 75 80 75 L138 75 Z" fill="url(#ldG)"/><path d="M200 14 C203 44 210 51 240 54 C210 57 203 64 200 94 C197 64 190 57 160 54 C190 51 197 44 200 14 Z" fill="url(#ldG)"/></svg>
    <div id="orb" class="orb" style="display:none;"></div>
    <div>
      <h1>Lumen<span style="color:#89c9f8">Desk</span></h1>
      <div id="statusText" class="subtitle">Connecting to local engine…</div>
    </div>
  </div>
  <div class="header-actions">
    <button id="glowBtn" onclick="toggleGlow()">Blue Aura: Auto</button>
    <button id="pauseBtn" class="danger" onclick="togglePause()">Emergency Stop</button>
  </div>
</header>
<main>
  <section id="stageCard" class="stage-card">
    <div class="stage-bar">
      <span id="coordInfo">Cursor: (—, —)</span>
      <span>Click preview to click · Kill switch: ⌃⌥⌘⎋</span>
    </div>
    <div class="viewport">
      <img id="liveImg" alt="Live screen stream" />
      <div id="permBanner" class="perm-banner">
        <h3>Screen Recording Permission Needed</h3>
        <p style="font-size:13px; color:var(--muted); max-width:440px;">
          Grant <strong>Screen Recording</strong> and <strong>Accessibility</strong> to <code>LumenDesk.app</code> in System Settings → Privacy &amp; Security so live vision and mouse/keyboard control can run.
        </p>
        <button class="primary" onclick="requestPerms()">Open Permission Prompts</button>
      </div>
    </div>
  </section>

  <aside class="sidebar">
    <div class="card">
      <h2>Permissions &amp; Active App</h2>
      <div class="pill-row">
        <span id="permAX" class="badge">Accessibility: ?</span>
        <span id="permSR" class="badge">Screen Recording: ?</span>
      </div>
      <div style="font-size:12px; color:var(--muted);" id="displayInfo">Displays: —</div>
      <div style="font-size:12px; color:var(--muted);" id="frontApp">Frontmost: —</div>
    </div>

    <div class="card">
      <h2>Blue Aura Controls</h2>
      <div class="toggle-row"><label>Status Pill Badge</label><input id="badgeChk" type="checkbox" checked onchange="updateOverlay()" /></div>
      <div class="toggle-row"><label>Blue Cursor Trail</label><input id="trailChk" type="checkbox" checked onchange="updateOverlay()" /></div>
      <div class="toggle-row"><label>Click Ripples</label><input id="rippleChk" type="checkbox" checked onchange="updateOverlay()" /></div>
      <div class="toggle-row"><label>Glow Intensity</label><input id="intensityRange" type="range" min="0.2" max="1.4" step="0.05" value="1.0" onchange="updateOverlay()" /></div>
      <button onclick="openAppPrompt()">Open App…</button>
    </div>

    <div class="card">
      <h2>Quick Input Test</h2>
      <div class="type-box">
        <input id="typeInput" type="text" placeholder="Type text into active window…" />
        <button class="primary" onclick="sendType()">Type</button>
      </div>
    </div>

    <div class="card" style="flex:1;">
      <h2>Action Log</h2>
      <div id="logBox" class="log"></div>
    </div>
  </aside>
</main>
<script>
const TOKEN = "\(escapedToken)";
const img = document.getElementById("liveImg");
let latestState = null;

img.src = `/stream.mjpg?token=${encodeURIComponent(TOKEN)}&fps=4`;

async function api(path, body = null) {
  const opts = { method: body ? "POST" : "GET", headers: { "Authorization": `Bearer ${TOKEN}` } };
  if (body) { opts.headers["Content-Type"] = "application/json"; opts.body = JSON.stringify(body); }
  const r = await fetch(path, opts);
  return await r.json();
}

async function poll() {
  try {
    const s = await api("/api/status");
    latestState = s;
    document.getElementById("orb").className = "orb" + (s.paused ? " paused" : (s.glowActive ? " active" : ""));
    document.getElementById("stageCard").className = "stage-card" + (s.glowActive ? " glow-on" : "");
    document.getElementById("statusText").textContent = `${s.mode.toUpperCase()} · ${s.statusText}`;
    document.getElementById("coordInfo").textContent = `Cursor: (${s.cursor.x}, ${s.cursor.y}) · Display: ${s.mainDisplay.width}×${s.mainDisplay.height}`;
    document.getElementById("glowBtn").textContent = s.manualGlow ? "Blue Aura: On" : "Blue Aura: Auto";
    document.getElementById("pauseBtn").textContent = s.paused ? "Resume Control" : "Emergency Stop";

    const ax = document.getElementById("permAX");
    ax.textContent = `Accessibility: ${s.permissions.accessibility ? "OK" : "Needed"}`;
    ax.className = "badge " + (s.permissions.accessibility ? "ok" : "miss");

    const sr = document.getElementById("permSR");
    sr.textContent = `Screen Recording: ${s.permissions.screenRecording ? "OK" : "Needed"}`;
    sr.className = "badge " + (s.permissions.screenRecording ? "ok" : "miss");

    document.getElementById("permBanner").className = "perm-banner" + (s.permissions.screenRecording ? "" : " show");
    document.getElementById("displayInfo").textContent = `Displays: ${s.displays.length} connected · ${s.mainDisplay.width}×${s.mainDisplay.height} pt`;
    document.getElementById("frontApp").textContent = `Frontmost: ${(s.frontmostApp && s.frontmostApp.name) || "—"}`;
    document.getElementById("badgeChk").checked = s.showBadge;
    document.getElementById("trailChk").checked = s.showTrail;
    document.getElementById("rippleChk").checked = s.showRipples;

    document.getElementById("logBox").innerHTML = (s.recentActions || []).slice().reverse().map(a =>
      `<div class="log-item"><div class="log-time">${a.timestamp.slice(11,19)} · ${a.action}</div>${escapeHtml(a.detail)}</div>`
    ).join("");
  } catch (e) {
    document.getElementById("statusText").textContent = "Disconnected";
  }
}

function escapeHtml(str) {
  return String(str).replace(/[&<>"']/g, m => ({ "&":"&amp;", "<":"&lt;", ">":"&gt;", '"':"&quot;", "'":"&#39;" }[m]));
}

async function toggleGlow() {
  await api("/api/glow", { on: !(latestState && latestState.manualGlow) });
  poll();
}

async function togglePause() {
  await api(latestState && latestState.paused ? "/api/resume" : "/api/pause", {});
  poll();
}

async function updateOverlay() {
  await api("/api/glow", {
    badge: document.getElementById("badgeChk").checked,
    trail: document.getElementById("trailChk").checked,
    ripples: document.getElementById("rippleChk").checked,
    intensity: parseFloat(document.getElementById("intensityRange").value)
  });
}

async function requestPerms() {
  await api("/api/permissions/request", { target: "both" });
  setTimeout(poll, 1200);
}

async function sendType() {
  const inp = document.getElementById("typeInput");
  if (!inp.value) return;
  await api("/api/type", { text: inp.value });
  inp.value = "";
  poll();
}

async function openAppPrompt() {
  const name = prompt("App name to open:", "Journal");
  if (name) { await api("/api/open_app", { name }); poll(); }
}

img.addEventListener("click", async (e) => {
  const rect = img.getBoundingClientRect();
  const nx = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
  const ny = Math.max(0, Math.min(1, (e.clientY - rect.top) / rect.height));
  await api("/api/click", { nx, ny, button: "left", clicks: 1 });
  poll();
});

poll();
setInterval(poll, 700);
</script>
</body>
</html>
"""
    }
}

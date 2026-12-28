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
<title>AuraPilot — Live Screen Control</title>
<style>
  :root {
    --bg: #040812;
    --panel: rgba(10, 18, 35, 0.86);
    --border: rgba(56, 189, 248, 0.22);
    --text: #eaf3ff;
    --muted: #8aa3c7;
    --cyan: #00d9ff;
    --blue: #0a84ff;
    --danger: #ff453a;
    --ok: #30d158;
    --warn: #ffd60a;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", system-ui, sans-serif;
    background: radial-gradient(circle at top, #0a1b3d 0%, var(--bg) 56%);
    color: var(--text);
    min-height: 100vh;
    display: flex;
    flex-direction: column;
  }
  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 14px 22px;
    border-bottom: 1px solid var(--border);
    background: rgba(5, 10, 22, 0.86);
    backdrop-filter: blur(18px);
    position: sticky;
    top: 0;
    z-index: 10;
  }
  .brand { display: flex; align-items: center; gap: 12px; }
  .orb {
    width: 12px; height: 12px; border-radius: 50%;
    background: #475569; transition: all 0.25s ease;
  }
  .orb.active { background: var(--cyan); box-shadow: 0 0 12px var(--cyan), 0 0 24px var(--blue); }
  .orb.paused { background: var(--danger); box-shadow: 0 0 12px var(--danger); }
  h1 { font-size: 15px; font-weight: 700; letter-spacing: 0.25px; }
  .subtitle { font-size: 12px; color: var(--muted); }
  .header-actions { display: flex; align-items: center; gap: 10px; }
  button {
    border: 1px solid var(--border);
    background: rgba(14, 28, 56, 0.9);
    color: var(--text);
    padding: 7px 13px;
    border-radius: 8px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
    transition: all 0.16s ease;
  }
  button:hover { border-color: var(--cyan); background: rgba(10, 132, 255, 0.22); }
  button.primary { background: linear-gradient(135deg, #00aeff, #2563eb); border-color: #38bdf8; }
  button.danger { background: rgba(255, 69, 58, 0.18); border-color: rgba(255, 69, 58, 0.55); color: #ffb4ae; }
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
    border: 1px solid var(--border);
    border-radius: 16px;
    padding: 12px;
    display: flex;
    flex-direction: column;
    gap: 10px;
    transition: box-shadow 0.3s ease, border-color 0.3s ease;
  }
  .stage-card.glow-on {
    border-color: rgba(0, 217, 255, 0.92);
    box-shadow: 0 0 0 1px rgba(0, 217, 255, 0.65), 0 0 32px rgba(10, 132, 255, 0.48), inset 0 0 26px rgba(0, 217, 255, 0.18);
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
    <div id="orb" class="orb"></div>
    <div>
      <h1>AuraPilot</h1>
      <div id="statusText" class="subtitle">Connecting to local daemon…</div>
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
          Grant <strong>Screen Recording</strong> and <strong>Accessibility</strong> to <code>AuraPilot.app</code> in System Settings → Privacy &amp; Security so live vision and mouse/keyboard control can run.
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

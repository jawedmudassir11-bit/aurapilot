const SITE_LABELS = {
  "gemini.google.com": "Gemini",
  "aistudio.google.com": "AI Studio",
  "chatgpt.com": "ChatGPT",
  "chat.openai.com": "OpenAI",
  "claude.ai": "Claude",
  "grok.com": "Grok",
  "x.com": "X Grok",
  "chat.deepseek.com": "DeepSeek",
  "www.perplexity.ai": "Perplexity"
};

function send(msg) {
  return new Promise((resolve) => chrome.runtime.sendMessage(msg, (r) => resolve(r || { ok: false })));
}

let currentCfg = null;
let promptText = "";
let glowOn = false;

async function refresh() {
  const cfgRes = await send({ type: "GET_CONFIG" });
  if (cfgRes.ok) {
    currentCfg = cfgRes.config;
    promptText = cfgRes.prompt || "";
    document.getElementById("portInput").value = currentCfg.port || 47921;
    if (currentCfg.token) document.getElementById("tokenInput").value = currentCfg.token;
    document.getElementById("autoRunChk").checked = !!currentCfg.autoRun;
    document.getElementById("autoSendChk").checked = !!currentCfg.autoSendResult;
    document.getElementById("showDockChk").checked = currentCfg.showDock !== false;
    document.getElementById("visionModeSelect").value = currentCfg.visionMode || "browser_watch";
    document.getElementById("watchLiveChk").checked = !!currentCfg.watchLive;
    const thr = Number(currentCfg.watchThreshold || 8);
    document.getElementById("watchThrRange").value = thr;
    document.getElementById("watchThrVal").textContent = thr;
    renderChips();
    renderLog();
  }

  const pasteBtn = document.getElementById("pasteConnectBtn");
  const h = await send({ type: "HEALTH" });
  const orb = document.getElementById("orb");
  const txt = document.getElementById("connText");
  if (h.ok && h.status?.ok) {
    orb.className = h.status.paused ? "orb err" : "orb ok";
    glowOn = !!h.status.glowActive;
    txt.textContent = h.status.paused
      ? "PAUSED — click Resume to continue"
      : `Connected · AuraPilot ${h.status.version} · ${h.status.mode}`;
    const stopBtn = document.getElementById("stopBtn");
    stopBtn.dataset.paused = h.status.paused ? "1" : "0";
    stopBtn.textContent = h.status.paused ? "Resume" : "Stop";
    stopBtn.className = h.status.paused ? "primary" : "danger";
    pasteBtn.style.display = "none";
  } else if (h.ok && h.health?.ok) {
    orb.className = "orb err";
    txt.textContent = h.hasToken ? "Invalid token — re-paste & Save" : "Daemon online — paste token to pair";
    pasteBtn.style.display = "block";
  } else {
    orb.className = "orb err";
    txt.textContent = "Offline — launch AuraPilot.app";
    pasteBtn.style.display = "none";
  }
}

document.getElementById("pasteConnectBtn").onclick = async () => {
  try {
    const clip = (await navigator.clipboard.readText()).trim();
    if (!clip || clip.length < 24) {
      document.getElementById("connText").textContent = "Clipboard has no token — run pbcopy command";
      return;
    }
    document.getElementById("tokenInput").value = clip;
    await send({
      type: "SAVE_CONFIG",
      payload: { port: Number(document.getElementById("portInput").value) || 47921, token: clip }
    });
    refresh();
  } catch (_) {
    document.getElementById("tokenInput").focus();
    document.getElementById("connText").textContent = "Press Cmd+V in Token box & click Save";
  }
};

function renderChips() {
  const box = document.getElementById("siteChips");
  box.innerHTML = "";
  for (const [host, label] of Object.entries(SITE_LABELS)) {
    const on = currentCfg.enabledSites?.[host] !== false;
    const chip = document.createElement("span");
    chip.className = "chip" + (on ? " on" : "");
    chip.textContent = (on ? "✓ " : "") + label;
    chip.onclick = async () => {
      await send({ type: "SAVE_CONFIG", payload: { enabledSites: { [host]: !on } } });
      refresh();
    };
    box.appendChild(chip);
  }
}

function renderLog() {
  const box = document.getElementById("logList");
  const items = currentCfg?.actionLog || [];
  if (!items.length) {
    box.innerHTML = '<div class="hint">No actions executed yet.</div>';
    return;
  }
  box.innerHTML = items.slice(0, 12).map((a) =>
    `<div class="log-item ${a.ok ? "" : "err"}">${a.ts} · ${a.tool} ${a.ok ? `(${a.latencyMs}ms)` : ""} — ${escapeHtml(String(a.summary || ""))}</div>`
  ).join("");
}

function escapeHtml(s) {
  return s.replace(/[&<>"']/g, (c) => ({ "&":"&amp;", "<":"&lt;", ">":"&gt;", '"':"&quot;", "'":"&#39;" }[c]));
}

async function runReflex() {
  const inp = document.getElementById("reflexInput");
  const out = document.getElementById("reflexOut");
  const cmd = inp.value.trim();
  if (!cmd) return;
  inp.value = "";
  const res = await send({ type: "EXECUTE", command: { tool: "reflex", command: cmd } });
  out.textContent = res.ok
    ? `✓ ${res.result?.detail || "Done"} (${res.latencyMs}ms)`
    : `✗ ${res.error}`;
  refresh();
}

document.getElementById("reflexBtn").onclick = runReflex;
document.getElementById("reflexInput").addEventListener("keydown", (e) => {
  if (e.key === "Enter") runReflex();
});

document.getElementById("saveConnBtn").onclick = async () => {
  await send({
    type: "SAVE_CONFIG",
    payload: {
      port: Number(document.getElementById("portInput").value) || 47921,
      token: document.getElementById("tokenInput").value.trim()
    }
  });
  refresh();
};

document.getElementById("autoRunChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { autoRun: e.target.checked } });
document.getElementById("autoSendChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { autoSendResult: e.target.checked } });
document.getElementById("showDockChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { showDock: e.target.checked } });
document.getElementById("watchLiveChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { watchLive: e.target.checked } });
document.getElementById("watchThrRange").oninput = (e) => {
  document.getElementById("watchThrVal").textContent = e.target.value;
};
document.getElementById("watchThrRange").onchange = (e) => {
  send({ type: "SAVE_CONFIG", payload: { watchThreshold: Number(e.target.value) } });
};

const MODE_INFO = {
  gemini_live: { hint: "Opened AuraPilot Live — true real-time Gemini Live 1 video + voice + tool calling!", extPage: "live.html" },
  browser_watch: { hint: "Browser AI Watch Live active — click Watch on Gemini/ChatGPT/Claude/Grok/DeepSeek.", cmd: "" },
  aistudio_live: { hint: "Opened Google AI Studio Live + started <10ms Voice Reflex Mic!", url: "https://aistudio.google.com/live", mic: true },
  reflex: { hint: "Copied command: python3 vision_hub/vision_hub.py --mode reflex", cmd: "python3 aurapilot/vision_hub/vision_hub.py --mode reflex" },
  gemini: { hint: "Copied command (set GEMINI_API_KEY) — Gemini REST live loop!", cmd: "python3 aurapilot/vision_hub/vision_hub.py --mode gemini --goal \"\"" },
  groq: { hint: "Copied command (set GROQ_API_KEY) — Groq ultra-fast loop!", cmd: "python3 aurapilot/vision_hub/vision_hub.py --mode groq --goal \"\"" },
  openrouter: { hint: "Copied command (set OPENROUTER_API_KEY) — multi-model switcher!", cmd: "python3 aurapilot/vision_hub/vision_hub.py --mode openrouter --goal \"\"" },
  ollama: { hint: "Copied command — 100% offline Ollama vision (no key)!", cmd: "python3 aurapilot/vision_hub/vision_hub.py --mode ollama --goal \"\"" },
  lmstudio: { hint: "Copied command — 100% offline LM Studio vision (no key)!", cmd: "python3 aurapilot/vision_hub/vision_hub.py --mode lmstudio --goal \"\"" },
  hybrid: { hint: "Copied command — Hybrid auto-router (reflex → Ollama → cloud)!", cmd: "python3 aurapilot/vision_hub/vision_hub.py --mode hybrid --goal \"\"" }
};

document.getElementById("launchModeBtn").onclick = async () => {
  const mode = document.getElementById("visionModeSelect").value;
  await send({ type: "SAVE_CONFIG", payload: { visionMode: mode, watchLive: mode === "browser_watch" } });
  const info = MODE_INFO[mode] || {};
  document.getElementById("modeHint").textContent = info.hint || "Mode updated";
  if (info.extPage) chrome.tabs.create({ url: chrome.runtime.getURL(info.extPage) });
  if (info.url) chrome.tabs.create({ url: info.url });
  if (info.mic) await send({ type: "EXECUTE", command: { tool: "voice_listen", on: true } });
  if (info.cmd) await navigator.clipboard.writeText(info.cmd).catch(() => {});
  refresh();
};

document.getElementById("openLiveStreamBtn").onclick = () => {
  chrome.tabs.create({ url: chrome.runtime.getURL("live.html") });
};

document.getElementById("openAiStudioBtn").onclick = async () => {
  await send({ type: "EXECUTE", command: { tool: "voice_listen", on: true } });
  chrome.tabs.create({ url: "https://aistudio.google.com/live" });
  document.getElementById("modeHint").textContent = "AI Studio Live opened + Voice Reflex Mic ON!";
};

let micOn = false;
document.getElementById("voiceMicBtn").onclick = async () => {
  micOn = !micOn;
  await send({ type: "EXECUTE", command: { tool: "voice_listen", on: micOn } });
  document.getElementById("voiceMicBtn").textContent = micOn ? "Mic: ON" : "Toggle Voice Mic";
};

document.getElementById("copyPromptBtn").onclick = async () => {
  await navigator.clipboard.writeText(promptText);
  document.getElementById("copyPromptBtn").textContent = "Copied!";
  setTimeout(() => (document.getElementById("copyPromptBtn").textContent = "Copy Tool Prompt"), 1400);
};

document.getElementById("glowToggleBtn").onclick = async () => {
  await send({ type: "EXECUTE", command: { tool: "glow", on: !glowOn } });
  refresh();
};

document.getElementById("copyMcpBtn").onclick = async () => {
  const snippet = JSON.stringify({
    mcpServers: {
      aurapilot: {
        command: "/usr/bin/python3",
        args: ["<path-to-aurapilot>/mcp/aurapilot_mcp.py"]
      }
    }
  }, null, 2);
  await navigator.clipboard.writeText(snippet);
  document.getElementById("copyMcpBtn").textContent = "Copied!";
  setTimeout(() => (document.getElementById("copyMcpBtn").textContent = "Copy MCP JSON"), 1400);
};

document.getElementById("openHudBtn").onclick = () => {
  if (!currentCfg?.token) return;
  const port = currentCfg.port || 47921;
  chrome.tabs.create({ url: `http://127.0.0.1:${port}/live?token=${encodeURIComponent(currentCfg.token)}` });
};

document.getElementById("openStudioBtn").onclick = async () => {
  await send({ type: "EXECUTE", command: { tool: "config", openStudio: true } });
  refresh();
};

document.getElementById("clearLogBtn").onclick = async () => {
  await send({ type: "CLEAR_LOG" });
  refresh();
};

let popupLiveOn = true;
let popupLiveTimer = null;
let popupBlobUrl = null;
let popupFpsSamples = [];
let displaysPopulated = false;

async function populateDisplays(status) {
  if (displaysPopulated || !status?.displays?.length) return;
  displaysPopulated = true;
  const sel = document.getElementById("displaySelect");
  sel.innerHTML = status.displays.map((d, i) =>
    `<option value="${d.id}">${d.isMain ? "Main" : `Ext ${i}`} ${d.width}×${d.height}</option>`
  ).join("");
  if (currentCfg?.selectedDisplayId) sel.value = String(currentCfg.selectedDisplayId);
}

document.getElementById("displaySelect").onchange = async (e) => {
  await send({ type: "SAVE_CONFIG", payload: { selectedDisplayId: e.target.value ? Number(e.target.value) : null } });
};

// Direct binary fetch of /frame.jpg inside popup (zero JSON, zero base64, silky 10+ FPS!)
async function pullPopupFrame() {
  if (!popupLiveOn) return;
  const img = document.getElementById("livePreview");
  const emptyEl = document.getElementById("liveEmpty");
  const badge = document.getElementById("liveBadge");
  const t0 = performance.now();

  try {
    if (!currentCfg?.token) {
      emptyEl.style.display = "block";
      img.style.display = "none";
      emptyEl.textContent = "Paste your token below to start Live Preview.";
      badge.textContent = "No token";
      return;
    }
    const port = Number(currentCfg.port) || 47921;
    const did = document.getElementById("displaySelect").value;
    const qs = `/frame.jpg?maxWidth=640&quality=0.58&includeOverlay=true${did ? `&displayId=${did}` : ""}`;
    const res = await fetch(`http://127.0.0.1:${port}${qs}`, {
      headers: { Authorization: `Bearer ${currentCfg.token.trim()}` },
      cache: "no-store"
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const blob = await res.blob();
    const nextUrl = URL.createObjectURL(blob);
    const pre = new Image();
    pre.onload = () => {
      if (popupBlobUrl) URL.revokeObjectURL(popupBlobUrl);
      popupBlobUrl = nextUrl;
      img.src = nextUrl;
      img.style.display = "block";
      emptyEl.style.display = "none";
      const now = performance.now();
      popupFpsSamples.push(now);
      popupFpsSamples = popupFpsSamples.filter((t) => now - t < 2000);
      const fps = (popupFpsSamples.length / 2.0).toFixed(1);
      const ms = Math.round(now - t0);
      badge.textContent = `${fps} fps · ${Math.round(blob.size / 1024)} KB · ${ms}ms`;
    };
    pre.onerror = () => URL.revokeObjectURL(nextUrl);
    pre.src = nextUrl;
  } catch (err) {
    emptyEl.style.display = "block";
    emptyEl.textContent = `Feed error: ${String(err.message || err)}`;
    badge.textContent = "Retrying…";
  } finally {
    if (popupLiveOn) {
      popupLiveTimer = setTimeout(pullPopupFrame, 90);
    }
  }
}

document.getElementById("pauseLiveBtn").onclick = (e) => {
  popupLiveOn = !popupLiveOn;
  e.target.textContent = popupLiveOn ? "Pause Feed" : "Resume Feed";
  if (popupLiveTimer) { clearTimeout(popupLiveTimer); popupLiveTimer = null; }
  if (popupLiveOn) pullPopupFrame();
};

const liveImg = document.getElementById("livePreview");
liveImg.onclick = (e) => {
  const r = liveImg.getBoundingClientRect();
  send({ type: "EXECUTE", command: { tool: "click", nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), button: "left", clicks: 1 } });
};
liveImg.ondblclick = (e) => {
  const r = liveImg.getBoundingClientRect();
  send({ type: "EXECUTE", command: { tool: "click", nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), button: "left", clicks: 2 } });
};
liveImg.oncontextmenu = (e) => {
  e.preventDefault();
  const r = liveImg.getBoundingClientRect();
  send({ type: "EXECUTE", command: { tool: "click", nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), button: "right", clicks: 1 } });
};
liveImg.onwheel = (e) => {
  e.preventDefault();
  send({ type: "EXECUTE", command: { tool: "scroll", dx: Math.round(-e.deltaX), dy: Math.round(-e.deltaY), steps: 2 } });
};

document.getElementById("stopBtn").onclick = async () => {
  const isPaused = document.getElementById("stopBtn").dataset.paused === "1";
  await send({ type: isPaused ? "RESUME" : "EMERGENCY_STOP" });
  refresh();
};

refresh().then(() => {
  send({ type: "HEALTH" }).then((h) => populateDisplays(h.status));
  pullPopupFrame();
});

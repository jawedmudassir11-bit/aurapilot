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
  if (info.url) chrome.tabs.create({ url: info.url });
  if (info.mic) await send({ type: "EXECUTE", command: { tool: "voice_listen", on: true } });
  if (info.cmd) await navigator.clipboard.writeText(info.cmd).catch(() => {});
  refresh();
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
let popupLiveBusy = false;
async function pullPopupFrame() {
  if (!popupLiveOn || popupLiveBusy) return;
  popupLiveBusy = true;
  const res = await send({ type: "LIVE_FRAME", maxWidth: 640, quality: 0.56 });
  popupLiveBusy = false;
  const img = document.getElementById("livePreview");
  const badge = document.getElementById("liveBadge");
  if (res.ok && res.result?.imageBase64) {
    img.src = `data:image/jpeg;base64,${res.result.imageBase64}`;
    badge.textContent = `${res.result.imageWidth}×${res.result.imageHeight} · Δ${res.result.frameDiffPct}% · ${res.latencyMs}ms`;
  } else {
    badge.textContent = res.error ? res.error.slice(0, 32) : "Waiting…";
  }
}

document.getElementById("pauseLiveBtn").onclick = (e) => {
  popupLiveOn = !popupLiveOn;
  e.target.textContent = popupLiveOn ? "Pause Feed" : "Resume Feed";
  if (popupLiveOn) pullPopupFrame();
};

const liveImg = document.getElementById("livePreview");
liveImg.onclick = (e) => {
  const r = liveImg.getBoundingClientRect();
  send({ type: "EXECUTE", command: { tool: "click", nx: (e.clientX - r.left) / r.width, ny: (e.clientY - r.top) / r.height, button: "left", clicks: 1 } });
};
liveImg.oncontextmenu = (e) => {
  e.preventDefault();
  const r = liveImg.getBoundingClientRect();
  send({ type: "EXECUTE", command: { tool: "click", nx: (e.clientX - r.left) / r.width, ny: (e.clientY - r.top) / r.height, button: "right", clicks: 1 } });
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

refresh();
pullPopupFrame();
setInterval(pullPopupFrame, 650);

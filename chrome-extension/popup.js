// AuraPilot Bridge v2.0.0 — Liquid Glass Popup (Zero-API Default + Precision Grid + Macros)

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

function cleanToken(raw) {
  let t = String(raw || "").replace(/[\ufeff\u200b]/g, "").trim().replace(/^["']+|["']+$/g, "").trim();
  if (t.toLowerCase().startsWith("bearer ")) {
    t = t.slice(7).trim().replace(/^["']+|["']+$/g, "").trim();
  }
  return t;
}

function send(msg) {
  return new Promise((resolve) => chrome.runtime.sendMessage(msg, (r) => resolve(r || { ok: false })));
}

let currentCfg = null;
let promptText = "";
let glowOn = false;
let showGrid = true;
let activeDisplayId = null;
let recording = false;
let recordedSteps = [];
let micOn = false;

async function refresh() {
  const cfgRes = await send({ type: "GET_CONFIG" });
  if (cfgRes.ok) {
    currentCfg = cfgRes.config;
    promptText = cfgRes.prompt || "";
    showGrid = currentCfg.precisionGrid !== false;
    document.getElementById("portInput").value = currentCfg.port || 47921;
    if (currentCfg.token) document.getElementById("tokenInput").value = currentCfg.token;
    document.getElementById("autoRunChk").checked = !!currentCfg.autoRun;
    document.getElementById("autoSendChk").checked = !!currentCfg.autoSendResult;
    document.getElementById("showDockChk").checked = currentCfg.showDock !== false;
    document.getElementById("precisionGridChk").checked = showGrid;
    document.getElementById("gridToggleBtn").className = showGrid ? "active-pill" : "";
    document.getElementById("watchLiveChk").checked = !!currentCfg.watchLive;
    const thr = Number(currentCfg.watchThreshold || 8);
    document.getElementById("watchThrRange").value = thr;
    document.getElementById("watchThrVal").textContent = thr;
    renderChips();
    renderMacros();
    renderLog();
  }

  const pasteBtn = document.getElementById("pasteConnectBtn");
  const h = await send({ type: "HEALTH" });
  const orb = document.getElementById("orb");
  const txt = document.getElementById("connText");
  if (h.ok && h.status?.ok) {
    orb.className = h.status.paused ? "orb err" : "orb ok";
    glowOn = !!h.status.glowActive;
    const plat = h.health?.platform || h.status?.platform || "desktop";
    txt.textContent = h.status.paused
      ? "Paused — click Resume"
      : `Connected · ${h.status.version} (${plat}) · ${h.status.mode}`;
    const stopBtn = document.getElementById("stopBtn");
    stopBtn.dataset.paused = h.status.paused ? "1" : "0";
    stopBtn.textContent = h.status.paused ? "Resume" : "Stop";
    stopBtn.className = h.status.paused ? "primary" : "danger";
    pasteBtn.style.display = "none";
    populateDisplays(h.status);
  } else if (h.ok && h.health?.ok) {
    orb.className = "orb err";
    txt.textContent = h.hasToken
      ? `Token rejected on port ${h.port || currentCfg?.port || 47921} — click Copy Token in Studio & re-Save`
      : `Online (port ${h.port || 47921}) — paste your token below to pair`;
    pasteBtn.style.display = "block";
    const det = document.getElementById("connDetails");
    if (det) det.open = true;
  } else {
    orb.className = "orb err";
    txt.textContent = "Offline — launch LumenDesk app (ports 47921–47926)";
    pasteBtn.style.display = "none";
  }
}

document.getElementById("pasteConnectBtn").onclick = async () => {
  try {
    const clip = cleanToken(await navigator.clipboard.readText());
    if (!clip || clip.length < 24) {
      document.getElementById("connText").textContent = "Clipboard doesn't have a valid token yet — click Copy Token first.";
      document.getElementById("tokenInput").focus();
      return;
    }
    document.getElementById("tokenInput").value = clip;
    await send({ type: "SAVE_CONFIG", payload: { port: Number(document.getElementById("portInput").value) || 47921, token: clip } });
    refresh();
  } catch (_) {
    document.getElementById("tokenInput").focus();
  }
};

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({ "&":"&amp;", "<":"&lt;", ">":"&gt;", '"':"&quot;", "'":"&#39;" }[c]));
}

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

function renderMacros() {
  const box = document.getElementById("macroList");
  const list = currentCfg?.macros || [];
  if (!list.length) {
    box.innerHTML = '<div class="hint">Click ● Record, click inside the viewport, then Save for zero-API replay.</div>';
    return;
  }
  box.innerHTML = "";
  for (const m of list.slice(0, 8)) {
    const row = document.createElement("div");
    row.className = "macro-row";
    row.innerHTML = `<span>${escapeHtml(m.name)} <span class="hint">(${m.steps.length})</span></span><div class="row"><button data-run="${m.id}" style="padding:2px 8px;font-size:10px;">Play</button><button data-del="${m.id}" class="subtle" style="padding:2px 6px;">✕</button></div>`;
    row.querySelector("[data-run]").onclick = async () => {
      await send({ type: "RUN_MACRO", id: m.id });
      refresh();
    };
    row.querySelector("[data-del]").onclick = async () => {
      await send({ type: "DELETE_MACRO", id: m.id });
      refresh();
    };
    box.appendChild(row);
  }
}

function renderLog() {
  const box = document.getElementById("logList");
  const items = currentCfg?.actionLog || [];
  if (!items.length) {
    box.innerHTML = '<div class="hint">No actions yet.</div>';
    return;
  }
  box.innerHTML = items.slice(0, 10).map((a) =>
    `<div class="log-item ${a.ok ? "" : "err"}">${a.ts} · ${escapeHtml(a.tool)} ${a.ok ? `(${a.latencyMs}ms)` : ""} — ${escapeHtml(String(a.summary || ""))}</div>`
  ).join("");
}

document.getElementById("recordBtn").onclick = async (e) => {
  if (!recording) {
    recording = true;
    recordedSteps = [];
    e.target.textContent = "■ Save Macro";
    e.target.className = "active-pill";
  } else {
    recording = false;
    e.target.textContent = "● Record";
    e.target.className = "";
    if (recordedSteps.length) {
      const name = prompt(`Name this ${recordedSteps.length}-step local macro:`, `Macro ${(currentCfg?.macros?.length || 0) + 1}`);
      if (name) {
        await send({ type: "SAVE_MACRO", macro: { name, steps: recordedSteps } });
        refresh();
      }
    }
    recordedSteps = [];
  }
};

async function runReflex() {
  const inp = document.getElementById("reflexInput");
  const out = document.getElementById("reflexOut");
  const cmd = inp.value.trim();
  if (!cmd) return;
  inp.value = "";
  const step = { tool: "reflex", command: cmd };
  if (recording) recordedSteps.push(step);
  const res = await send({ type: "EXECUTE", command: step });
  out.textContent = res.ok ? `✓ ${res.result?.detail || "Done"} (${res.latencyMs}ms)` : `✗ ${res.error}`;
  refresh();
}
document.getElementById("reflexBtn").onclick = runReflex;
document.getElementById("reflexInput").addEventListener("keydown", (e) => { if (e.key === "Enter") runReflex(); });

document.getElementById("saveConnBtn").onclick = async () => {
  const tok = cleanToken(document.getElementById("tokenInput").value);
  document.getElementById("tokenInput").value = tok;
  await send({ type: "SAVE_CONFIG", payload: { port: Number(document.getElementById("portInput").value) || 47921, token: tok } });
  refresh();
};

document.getElementById("autoRunChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { autoRun: e.target.checked } });
document.getElementById("autoSendChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { autoSendResult: e.target.checked } });
document.getElementById("showDockChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { showDock: e.target.checked } });
document.getElementById("precisionGridChk").onchange = async (e) => {
  showGrid = e.target.checked;
  document.getElementById("gridToggleBtn").className = showGrid ? "active-pill" : "";
  await send({ type: "SAVE_CONFIG", payload: { precisionGrid: showGrid } });
};
document.getElementById("gridToggleBtn").onclick = async () => {
  showGrid = !showGrid;
  document.getElementById("precisionGridChk").checked = showGrid;
  document.getElementById("gridToggleBtn").className = showGrid ? "active-pill" : "";
  await send({ type: "SAVE_CONFIG", payload: { precisionGrid: showGrid } });
};
document.getElementById("watchLiveChk").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { watchLive: e.target.checked } });
document.getElementById("watchThrRange").oninput = (e) => { document.getElementById("watchThrVal").textContent = e.target.value; };
document.getElementById("watchThrRange").onchange = (e) => send({ type: "SAVE_CONFIG", payload: { watchThreshold: Number(e.target.value) } });

document.getElementById("openAiStudioBtn").onclick = async () => {
  await send({ type: "EXECUTE", command: { tool: "voice_listen", on: true } });
  chrome.tabs.create({ url: "https://aistudio.google.com/live" });
};
document.getElementById("voiceMicBtn").onclick = async (e) => {
  micOn = !micOn;
  await send({ type: "EXECUTE", command: { tool: "voice_listen", on: micOn } });
  e.target.textContent = micOn ? "Mic: ON" : "Voice Mic";
  e.target.className = micOn ? "active-pill" : "";
};
document.getElementById("copyPromptBtn").onclick = async (e) => {
  await navigator.clipboard.writeText(promptText);
  e.target.textContent = "Copied!";
  setTimeout(() => (e.target.textContent = "Prompt"), 1300);
};
document.getElementById("glowToggleBtn").onclick = async () => {
  await send({ type: "EXECUTE", command: { tool: "glow", on: !glowOn } });
  refresh();
};
document.getElementById("copyMcpBtn").onclick = async (e) => {
  const snippet = JSON.stringify({ mcpServers: { lumendesk: { command: "python3", args: ["<path-to-lumendesk>/mcp/lumendesk_mcp.py"] } } }, null, 2);
  await navigator.clipboard.writeText(snippet);
  e.target.textContent = "Copied!";
  setTimeout(() => (e.target.textContent = "Copy MCP JSON"), 1300);
};

// Dynamic version badge + 1-click Copy Token & Setup commands for macOS & Windows
(() => {
  const verEl = document.getElementById("extVer");
  if (verEl && chrome.runtime?.getManifest) {
    verEl.textContent = chrome.runtime.getManifest().version || "6.5.0";
  }
  const cmds = {
    copyMacTokBtn: {
      label: "Copy Mac Token Cmd",
      text: "cat ~/.lumendesk/token | tr -d '\\n' | pbcopy",
      hint: "Copied! Run in Terminal, then click Paste Token & Connect."
    },
    copyWinTokBtn: {
      label: "Copy Win Token Cmd",
      text: "(Get-Content \"$env:USERPROFILE\\.lumendesk\\token\" -Raw).Trim() | Set-Clipboard",
      hint: "Copied! Run in PowerShell, then click Paste Token & Connect."
    },
    copyMacSetupBtn: {
      label: "Copy Mac Setup Cmd",
      text: "curl -fsSL https://raw.githubusercontent.com/jawedmudassir11-bit/aurapilot/main/install.py -o /tmp/ld.py && python3 /tmp/ld.py",
      hint: "Copied! Run in Mac Terminal to install & start LumenDesk."
    },
    copyWinSetupBtn: {
      label: "Copy Win Setup Cmd",
      text: "irm https://raw.githubusercontent.com/jawedmudassir11-bit/aurapilot/main/install.py -OutFile $env:TEMP\\ld.py; python $env:TEMP\\ld.py",
      hint: "Copied! Run in Windows PowerShell to install & start LumenDesk."
    }
  };
  const hintEl = document.getElementById("copyCmdHint");
  for (const [id, info] of Object.entries(cmds)) {
    const btn = document.getElementById(id);
    if (!btn) continue;
    btn.onclick = async () => {
      await navigator.clipboard.writeText(info.text);
      btn.textContent = "Copied ✓";
      if (hintEl) hintEl.textContent = info.hint;
      setTimeout(() => { btn.textContent = info.label; }, 1600);
    };
  }
})();
document.getElementById("testConnBtn").onclick = async () => {
  const out = document.getElementById("diagOut");
  out.textContent = "Testing ports 47921–47926, auth, CORS & display capture…";
  const t0 = performance.now();
  const h = await send({ type: "HEALTH" });
  const ms = Math.round(performance.now() - t0);
  if (!h.ok || !h.health?.ok) {
    out.textContent = `✗ Offline (${ms}ms): launch LumenDesk Mac/Windows app first.`;
    return;
  }
  if (!h.status?.ok) {
    out.textContent = `⚠ Reachable on :${h.port} (${h.health.platform || "desktop"} v${h.health.version}), auth failed — click Copy Token in Studio & re-Save.`;
    return;
  }
  const d = await send({ type: "EXECUTE", command: { tool: "diagnostics" } });
  if (d.ok && d.result?.ok) {
    const r = d.result;
    out.textContent = `✓ v${r.version} · :${r.port} · ${r.displayCount} display(s) · ${r.captureBackend} · ${r.gridMode || "20x20"} · ${ms}ms`;
  } else {
    out.textContent = `✓ Connected v${h.status.version} on :${h.port} · ${h.status.displays?.length || 1} display(s) · ${ms}ms`;
  }
};

document.getElementById("openHudBtn").onclick = () => {
  if (!currentCfg?.token) return;
  chrome.tabs.create({ url: `http://127.0.0.1:${currentCfg.port || 47921}/live?token=${encodeURIComponent(currentCfg.token)}` });
};
document.getElementById("openStudioBtn").onclick = async () => {
  await send({ type: "EXECUTE", command: { tool: "config", openStudio: true } });
};
document.getElementById("openLiveStreamBtn").onclick = () => {
  chrome.tabs.create({ url: chrome.runtime.getURL("live.html") });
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

function populateDisplays(status) {
  if (displaysPopulated || !status?.displays?.length) return;
  displaysPopulated = true;
  const sel = document.getElementById("displaySelect");
  sel.innerHTML = status.displays.map((d, i) =>
    `<option value="${d.id}">${d.isMain ? "Main" : `Ext ${i}`} ${d.width}×${d.height}</option>`
  ).join("");
  if (currentCfg?.selectedDisplayId) sel.value = String(currentCfg.selectedDisplayId);
  activeDisplayId = Number(sel.value) || status.displays[0].id;
}

document.getElementById("displaySelect").onchange = async (e) => {
  activeDisplayId = e.target.value ? Number(e.target.value) : null;
  await send({ type: "SAVE_CONFIG", payload: { selectedDisplayId: activeDisplayId } });
};

async function pullPopupFrame() {
  if (!popupLiveOn) return;
  const img = document.getElementById("livePreview");
  const emptyEl = document.getElementById("liveEmpty");
  const badge = document.getElementById("liveBadge");
  const t0 = performance.now();

  try {
    const tok = cleanToken(currentCfg?.token);
    if (!tok) {
      emptyEl.style.display = "block";
      img.style.display = "none";
      emptyEl.textContent = "Open Local Connection below to pair.";
      badge.textContent = "Not paired";
      return;
    }
    const port = Number(currentCfg.port) || 47921;
    const did = document.getElementById("displaySelect").value;
    const qs = `/frame.jpg?maxWidth=640&quality=0.60&includeOverlay=true&grid=${showGrid ? "1" : "0"}${did ? `&displayId=${did}` : ""}`;
    const res = await fetch(`http://127.0.0.1:${port}${qs}`, {
      headers: { Authorization: `Bearer ${tok}` },
      cache: "no-store"
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const hdrDid = res.headers.get("X-LumenDesk-Display-Id") || res.headers.get("X-AuraPilot-Display-Id");
    const hdrSrc = res.headers.get("X-LumenDesk-Source") || "snap";
    if (hdrDid) activeDisplayId = Number(hdrDid);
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
      badge.textContent = `${hdrSrc === "stream" ? "SCStream" : "Snap"} · ${fps} fps · ${Math.round(blob.size / 1024)} KB · ${Math.round(now - t0)}ms`;
    };
    pre.onerror = () => URL.revokeObjectURL(nextUrl);
    pre.src = nextUrl;
  } catch (err) {
    emptyEl.style.display = "block";
    emptyEl.textContent = `Feed offline: ${String(err.message || err)}`;
    badge.textContent = "Retrying…";
  } finally {
    if (popupLiveOn) popupLiveTimer = setTimeout(pullPopupFrame, document.hidden ? 600 : 28);
  }
}

document.getElementById("pauseLiveBtn").onclick = (e) => {
  popupLiveOn = !popupLiveOn;
  e.target.textContent = popupLiveOn ? "Pause Feed" : "Resume Feed";
  if (popupLiveTimer) { clearTimeout(popupLiveTimer); popupLiveTimer = null; }
  if (popupLiveOn) pullPopupFrame();
};

const liveImg = document.getElementById("livePreview");
function getRenderedRect(img) {
  const r = img.getBoundingClientRect();
  const nw = img.naturalWidth || 0;
  const nh = img.naturalHeight || 0;
  if (!nw || !nh || !r.width || !r.height) return r;
  const boxRatio = r.width / r.height;
  const imgRatio = nw / nh;
  let w = r.width, h = r.height, left = r.left, top = r.top;
  if (imgRatio > boxRatio) {
    h = r.width / imgRatio;
    top = r.top + (r.height - h) / 2;
  } else {
    w = r.height * imgRatio;
    left = r.left + (r.width - w) / 2;
  }
  return { left, top, width: w, height: h };
}
function sendImgClick(e, button, clicks) {
  const r = getRenderedRect(liveImg);
  const nx = Math.max(0, Math.min(1, (e.clientX - r.left) / r.width));
  const ny = Math.max(0, Math.min(1, (e.clientY - r.top) / r.height));
  const cmd = { tool: "click", nx, ny, button, clicks, displayId: activeDisplayId || undefined };
  if (recording) recordedSteps.push(cmd);
  send({ type: "EXECUTE", command: cmd });
}
liveImg.onclick = (e) => sendImgClick(e, "left", 1);
liveImg.ondblclick = (e) => sendImgClick(e, "left", 2);
liveImg.oncontextmenu = (e) => { e.preventDefault(); sendImgClick(e, "right", 1); };
liveImg.onwheel = (e) => {
  e.preventDefault();
  send({ type: "EXECUTE", command: { tool: "scroll", dx: Math.round(-e.deltaX), dy: Math.round(-e.deltaY), steps: 2, displayId: activeDisplayId || undefined } });
};

document.getElementById("bankSafePopupBtn").onclick = async () => {
  const res = await send({ type: "EXECUTE", command: { tool: "bank_safe" } });
  document.getElementById("connText").textContent = res.ok ? "Bank Safe ON — all control & overlays paused!" : "Paused locally — launch app to confirm.";
  refresh();
};

document.getElementById("stopBtn").onclick = async () => {
  const isPaused = document.getElementById("stopBtn").dataset.paused === "1";
  await send({ type: isPaused ? "RESUME" : "EMERGENCY_STOP" });
  refresh();
};

refresh().then(() => pullPopupFrame());

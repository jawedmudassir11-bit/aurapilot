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
    renderChips();
    renderLog();
  }

  const pasteBtn = document.getElementById("pasteConnectBtn");
  const h = await send({ type: "HEALTH" });
  const orb = document.getElementById("orb");
  const txt = document.getElementById("connText");
  if (h.ok && h.status?.ok) {
    orb.className = "orb ok";
    glowOn = !!h.status.glowActive;
    txt.textContent = `Connected · AuraPilot ${h.status.version} · ${h.status.mode}`;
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

document.getElementById("stopBtn").onclick = async () => {
  await send({ type: "EMERGENCY_STOP" });
  refresh();
};

refresh();

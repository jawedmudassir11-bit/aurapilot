// AuraPilot Bridge — Background Service Worker (Manifest V3)
// Sole component holding the AuraPilot local Bearer token and communicating with 127.0.0.1:47921.

const DEFAULT_CONFIG = {
  port: 47921,
  token: "",
  autoRun: false,          // Safety default: Ask-First (1-click Run) until user enables Auto-Run
  autoSendResult: false,   // Optionally paste execution results back into chat box
  showDock: true,
  enabledSites: {
    "gemini.google.com": true,
    "aistudio.google.com": true,
    "chatgpt.com": true,
    "chat.openai.com": true,
    "claude.ai": true,
    "grok.com": true,
    "x.com": true,
    "chat.deepseek.com": true,
    "www.perplexity.ai": true
  },
  actionLog: []
};

const TOOL_SCHEMA_PROMPT = `You are now connected to my Mac via **AuraPilot Bridge**.
Whenever I ask you to see my screen, move my mouse, click, type, play a game, open apps, or control my desktop, respond with one or more fenced \`\`\`aurapilot JSON blocks. Keep them concise and execute immediately.

Format:
\`\`\`aurapilot
{"tool": "reflex", "command": "walk forward"}
\`\`\`

Available tools:
- {"tool":"reflex","command":"<instant action>"}  // <10ms local router! e.g. walk, stop walking, sprint, jump, turn left, turn right, look up, look down, mine, place, click, double click, inventory, escape, copy, paste, undo, save, new tab, close tab, scroll down, scroll up, open Safari, focus Journal, make it day, clear weather, aura on, aura off, purple theme, blue theme, type hello
- {"tool":"screenshot","maxWidth":1280,"quality":0.75}
- {"tool":"status"}
- {"tool":"active_app"}
- {"tool":"apps"}
- {"tool":"windows"}
- {"tool":"move","x":960,"y":540,"duration":0.3}  // or nx,ny (0..1) or imgX,imgY
- {"tool":"click","nx":0.5,"ny":0.5,"button":"left","clicks":1}
- {"tool":"drag","from":{"nx":0.2,"ny":0.5},"to":{"nx":0.8,"ny":0.5},"duration":0.4}
- {"tool":"scroll","dx":0,"dy":-240}
- {"tool":"type","text":"Hello!","delayMs":12}
- {"tool":"key","key":"return","modifiers":[]}  // modifiers: cmd, shift, opt, ctrl
- {"tool":"open_app","name":"FastClient"}
- {"tool":"app_action","action":"focus","target":"Journal"}  // launch, focus, hide, quit, open_url
- {"tool":"game_key_hold","key":"w","durationMs":600}
- {"tool":"game_combo","keys":["w","shift"],"durationMs":500}
- {"tool":"game_mouse_rel","dx":200,"dy":0,"steps":8,"durationMs":120}
- {"tool":"game_rapid_click","count":5,"intervalMs":55}
- {"tool":"game_release_all"}
- {"tool":"speak","text":"Done!"}
- {"tool":"glow","on":true,"themeID":"electric_blue"}
- {"tool":"session","active":true,"durationSeconds":60,"label":"Browser AI Active"}
- {"tool":"pause"} / {"tool":"resume"}

Reply briefly acknowledging you are connected to AuraPilot.`;

async function getConfig() {
  const data = await chrome.storage.local.get("aurapilotConfig");
  return { ...DEFAULT_CONFIG, ...(data.aurapilotConfig || {}) };
}

async function saveConfig(partial) {
  const cur = await getConfig();
  const next = {
    ...cur,
    ...partial,
    enabledSites: { ...cur.enabledSites, ...(partial.enabledSites || {}) }
  };
  await chrome.storage.local.set({ aurapilotConfig: next });
  return next;
}

async function appendLog(entry) {
  const cfg = await getConfig();
  const list = Array.isArray(cfg.actionLog) ? cfg.actionLog.slice(0, 39) : [];
  list.unshift({
    ts: new Date().toISOString().slice(11, 19),
    ...entry
  });
  await saveConfig({ actionLog: list });
}

async function callAuraPilot(method, path, body = null, timeoutMs = 15000) {
  const cfg = await getConfig();
  const base = `http://127.0.0.1:${Number(cfg.port) || 47921}`;
  if (path !== "/health" && !cfg.token) {
    throw new Error("AuraPilot token missing. Open the extension popup and paste ~/.aurapilot/token.");
  }
  const headers = {};
  if (cfg.token) headers["Authorization"] = `Bearer ${cfg.token.trim()}`;
  const opts = { method, headers };
  if (body !== null && method === "POST") {
    headers["Content-Type"] = "application/json";
    opts.body = JSON.stringify(body);
  }
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  opts.signal = ctrl.signal;
  try {
    const res = await fetch(base + path, opts);
    const json = await res.json().catch(() => ({ ok: false, error: `HTTP ${res.status}` }));
    if (!res.ok) {
      throw new Error(json.error || `HTTP ${res.status}`);
    }
    return json;
  } finally {
    clearTimeout(timer);
  }
}

async function dispatchTool(cmdObj) {
  const t0 = performance.now();
  const tool = String(cmdObj.tool || cmdObj.action || "").toLowerCase().trim();
  const args = { ...cmdObj };
  delete args.tool;

  let result;
  switch (tool) {
    case "status": result = await callAuraPilot("GET", "/api/status"); break;
    case "active_app": result = await callAuraPilot("GET", "/api/active_app"); break;
    case "apps": result = await callAuraPilot("GET", "/api/apps"); break;
    case "windows": result = await callAuraPilot("GET", "/api/windows"); break;
    case "clipboard_get": result = await callAuraPilot("GET", "/api/clipboard"); break;
    case "clipboard_set": result = await callAuraPilot("POST", "/api/clipboard", { text: String(args.text || "") }); break;
    case "screenshot": {
      const mw = Number(args.maxWidth || 1024);
      const q = Number(args.quality || 0.72);
      const inc = args.includeOverlay ? "true" : "false";
      result = await callAuraPilot("GET", `/api/screenshot?format=jpeg&maxWidth=${mw}&quality=${q}&includeOverlay=${inc}`);
      break;
    }
    case "reflex": result = await callAuraPilot("POST", "/api/reflex", { command: String(args.command || args.text || "") }); break;
    case "move": result = await callAuraPilot("POST", "/api/move", args); break;
    case "click": result = await callAuraPilot("POST", "/api/click", args); break;
    case "drag": result = await callAuraPilot("POST", "/api/drag", args); break;
    case "scroll": result = await callAuraPilot("POST", "/api/scroll", args); break;
    case "type": result = await callAuraPilot("POST", "/api/type", args); break;
    case "key": result = await callAuraPilot("POST", "/api/key", args); break;
    case "open_app": result = await callAuraPilot("POST", "/api/open_app", { name: String(args.name || args.target || "") }); break;
    case "app_action": result = await callAuraPilot("POST", "/api/app_action", args); break;
    case "game_key_hold": result = await callAuraPilot("POST", "/api/game/key_hold", args); break;
    case "game_key_down": result = await callAuraPilot("POST", "/api/game/key_down", args); break;
    case "game_key_up": result = await callAuraPilot("POST", "/api/game/key_up", args); break;
    case "game_combo": result = await callAuraPilot("POST", "/api/game/combo", args); break;
    case "game_mouse_rel": result = await callAuraPilot("POST", "/api/game/mouse_rel", args); break;
    case "game_rapid_click": result = await callAuraPilot("POST", "/api/game/rapid_click", args); break;
    case "game_sequence": result = await callAuraPilot("POST", "/api/game/sequence", args); break;
    case "game_release_all": result = await callAuraPilot("POST", "/api/game/release_all", {}); break;
    case "speak": result = await callAuraPilot("POST", "/api/voice/speak", args); break;
    case "voice_latest": result = await callAuraPilot("GET", `/api/voice/latest?pop=${args.pop ? "true" : "false"}`); break;
    case "glow": result = await callAuraPilot("POST", "/api/glow", args); break;
    case "session": result = await callAuraPilot("POST", "/api/session", args); break;
    case "config": result = await callAuraPilot("POST", "/api/config", args); break;
    case "pause": result = await callAuraPilot("POST", "/api/pause", {}); break;
    case "resume": result = await callAuraPilot("POST", "/api/resume", {}); break;
    default:
      throw new Error(`Unknown AuraPilot tool: ${tool}`);
  }

  const latencyMs = Math.round((performance.now() - t0) * 10) / 10;
  await appendLog({
    tool,
    summary: tool === "reflex" ? String(args.command || "") : (args.name || args.text || args.key || tool),
    ok: true,
    latencyMs
  });
  return { ok: true, tool, latencyMs, result };
}

chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  (async () => {
    try {
      // Only allow messages from our own extension popup or allowed AI site content scripts
      const isExt = sender.id === chrome.runtime.id;
      if (!isExt) {
        sendResponse({ ok: false, error: "Unauthorized sender" });
        return;
      }

      switch (msg.type) {
        case "GET_CONFIG": {
          const cfg = await getConfig();
          sendResponse({ ok: true, config: cfg, prompt: TOOL_SCHEMA_PROMPT });
          break;
        }
        case "SAVE_CONFIG": {
          const cfg = await saveConfig(msg.payload || {});
          sendResponse({ ok: true, config: cfg });
          break;
        }
        case "HEALTH": {
          const health = await callAuraPilot("GET", "/health");
          let status = null;
          try { status = await callAuraPilot("GET", "/api/status"); } catch (_) {}
          sendResponse({ ok: true, health, status });
          break;
        }
        case "EXECUTE": {
          const out = await dispatchTool(msg.command || {});
          sendResponse(out);
          break;
        }
        case "GET_PROMPT": {
          sendResponse({ ok: true, prompt: TOOL_SCHEMA_PROMPT });
          break;
        }
        case "EMERGENCY_STOP": {
          const out = await dispatchTool({ tool: "pause" });
          sendResponse(out);
          break;
        }
        case "RESUME": {
          const out = await dispatchTool({ tool: "resume" });
          sendResponse(out);
          break;
        }
        default:
          sendResponse({ ok: false, error: `Unknown message type: ${msg.type}` });
      }
    } catch (err) {
      await appendLog({ tool: msg.command?.tool || msg.type, summary: String(err.message || err), ok: false, latencyMs: 0 });
      sendResponse({ ok: false, error: String(err.message || err) });
    }
  })();
  return true;
});

// AuraPilot Bridge v1.6.0 — Background Service Worker (Manifest V3)
// Universal, reliable AI-to-macOS bridge: strict FIFO sequential queue, auto-retry on
// transient loopback errors, dynamic app support, token-safe storage, and Vision Hub routing.

const DEFAULT_CONFIG = {
  port: 47921,
  token: "",
  autoRun: true,
  autoSendResult: true,
  showDock: true,
  visionMode: "browser_watch",
  watchLive: false,
  watchThreshold: 8,
  liveOpen: false,
  liveFPS: 2,
  selectedDisplayId: null,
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

const TOOL_SCHEMA_PROMPT = `You are connected to my Mac via **AuraPilot Bridge**.
Whenever I ask you to see my screen, move my mouse, click, type, play a game, open apps, or control my desktop, respond with one or more fenced \`\`\`aurapilot JSON blocks. Multi-step blocks execute strictly in order.

Example (Open an app & verify visually):
\`\`\`aurapilot
{"tool":"open_app","name":"Notes","waitMs":600}
\`\`\`
\`\`\`aurapilot
{"tool":"screenshot","maxWidth":1280,"quality":0.75}
\`\`\`

Available tools:
- {"tool":"reflex","command":"<instant action>"}  // <10ms local router: walk, stop walking, sprint, jump, turn left, turn right, look up, look down, mine, place, click, double click, inventory, escape, copy, paste, undo, save, new tab, close tab, scroll down, scroll up, open Safari, focus Notes, aura on, aura off, purple theme, blue theme, type hello
- {"tool":"wait","ms":400}
- {"tool":"screenshot","maxWidth":1280,"quality":0.75}
- {"tool":"status"}
- {"tool":"active_app"}
- {"tool":"apps"}
- {"tool":"windows"}
- {"tool":"clipboard_get"} / {"tool":"clipboard_set","text":"..."}
- {"tool":"move","x":960,"y":540,"duration":0.3}  // or nx,ny (0..1) or imgX,imgY
- {"tool":"click","nx":0.5,"ny":0.5,"button":"left","clicks":1}
- {"tool":"drag","from":{"nx":0.2,"ny":0.5},"to":{"nx":0.8,"ny":0.5},"duration":0.4}
- {"tool":"scroll","dx":0,"dy":-240}
- {"tool":"type","text":"Hello!","delayMs":16}
- {"tool":"key","key":"return","modifiers":[]}  // modifiers: cmd, shift, opt, ctrl
- {"tool":"open_app","name":"Safari"}
- {"tool":"app_action","action":"focus","target":"Notes"}  // launch, focus, hide, quit, open_url
- {"tool":"game_key_hold","key":"w","durationMs":600}
- {"tool":"game_combo","keys":["w","shift"],"durationMs":500}
- {"tool":"game_mouse_rel","dx":200,"dy":0,"steps":8,"durationMs":120}
- {"tool":"game_rapid_click","count":5,"intervalMs":55}
- {"tool":"game_sequence","steps":[...]}
- {"tool":"game_release_all"}
- {"tool":"speak","text":"Done!"}
- {"tool":"voice_listen","on":true}
- {"tool":"glow","on":true,"themeID":"electric_blue"}
- {"tool":"session","active":true,"durationSeconds":60,"label":"Browser AI Active"}
- {"tool":"pause"} / {"tool":"resume"}

Reply briefly confirming you are connected to AuraPilot.`;

let queueChain = Promise.resolve();
let pendingCount = 0;

function enqueue(fn) {
  pendingCount += 1;
  const job = queueChain.then(fn, fn).finally(() => {
    pendingCount = Math.max(0, pendingCount - 1);
  });
  queueChain = job.catch(() => {});
  return job;
}

function sleep(ms) {
  return new Promise((r) => setTimeout(r, Math.max(0, Math.min(8000, ms))));
}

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
  list.unshift({ ts: new Date().toISOString().slice(11, 19), ...entry });
  await saveConfig({ actionLog: list });
}

async function callAuraPilot(method, path, body = null, timeoutMs = 15000, retries = 1) {
  const cfg = await getConfig();
  const base = `http://127.0.0.1:${Number(cfg.port) || 47921}`;
  if (path !== "/health" && !cfg.token) {
    throw new Error("Token missing — open AuraPilot Bridge popup, paste ~/.aurapilot/token, and click Save.");
  }
  const headers = {};
  if (cfg.token) headers["Authorization"] = `Bearer ${cfg.token.trim()}`;
  const opts = { method, headers };
  if (body !== null && method === "POST") {
    headers["Content-Type"] = "application/json";
    opts.body = JSON.stringify(body);
  }

  let lastErr;
  for (let attempt = 0; attempt <= retries; attempt++) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), timeoutMs);
    try {
      const res = await fetch(base + path, { ...opts, signal: ctrl.signal });
      const json = await res.json().catch(() => ({ ok: false, error: `HTTP ${res.status}` }));
      if (!res.ok) throw new Error(json.error || `HTTP ${res.status}`);
      return json;
    } catch (err) {
      lastErr = err;
      const msg = String(err?.message || err).toLowerCase();
      // Only retry transient connection/abort glitches, never auth/paused/400 errors
      const retryable = msg.includes("failed to fetch") || msg.includes("networkerror") || msg.includes("aborted");
      if (!retryable || attempt === retries) break;
      await sleep(200);
    } finally {
      clearTimeout(timer);
    }
  }
  throw lastErr;
}

async function dispatchTool(cmdObj, skipLog = false) {
  const t0 = performance.now();
  const tool = String(cmdObj.tool || cmdObj.action || "").toLowerCase().trim();
  const waitMs = Number(cmdObj.waitMs || 0);
  const args = { ...cmdObj };
  delete args.tool;
  delete args.waitMs;

  let result;
  switch (tool) {
    case "wait":
      await sleep(Number(args.ms || 300));
      result = { ok: true, waitedMs: Number(args.ms || 300) };
      break;
    case "status": result = await callAuraPilot("GET", "/api/status"); break;
    case "active_app": result = await callAuraPilot("GET", "/api/active_app"); break;
    case "apps": result = await callAuraPilot("GET", "/api/apps"); break;
    case "windows": result = await callAuraPilot("GET", "/api/windows"); break;
    case "clipboard_get": result = await callAuraPilot("GET", "/api/clipboard"); break;
    case "clipboard_set": result = await callAuraPilot("POST", "/api/clipboard", { text: String(args.text || "") }); break;
    case "screenshot": {
      const mw = Number(args.maxWidth || 960);
      const q = Number(args.quality || 0.68);
      const inc = args.includeOverlay === true ? "true" : "false";
      const did = args.displayId ? `&displayId=${Number(args.displayId)}` : "";
      result = await callAuraPilot("GET", `/api/screenshot?format=jpeg&maxWidth=${mw}&quality=${q}&includeOverlay=${inc}${did}`, null, 9000);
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
    case "voice_listen": result = await callAuraPilot("POST", "/api/voice/listen", { on: args.on !== false }); break;
    case "voice_latest": result = await callAuraPilot("GET", `/api/voice/latest?pop=${args.pop ? "true" : "false"}`); break;
    case "glow": result = await callAuraPilot("POST", "/api/glow", args); break;
    case "session": result = await callAuraPilot("POST", "/api/session", args); break;
    case "config": {
      const openStudio = !!args.openStudio;
      delete args.openStudio;
      const out = {};
      if (Object.keys(args).length) out.config = await callAuraPilot("POST", "/api/config", args);
      if (openStudio) out.studio = await callAuraPilot("POST", "/api/studio", {});
      result = out;
      break;
    }
    case "pause": result = await callAuraPilot("POST", "/api/pause", {}, 8000, 0); break;
    case "resume": result = await callAuraPilot("POST", "/api/resume", {}, 8000, 0); break;
    default:
      throw new Error(`Unknown AuraPilot tool: ${tool}`);
  }

  if (!skipLog) {
    const defaultSettle = (tool === "key" && args.key === "space" && (args.modifiers || []).includes("cmd"))
      ? 350
      : (tool === "open_app" ? 500 : (tool === "type" ? 150 : 80));
    const settle = waitMs > 0 ? waitMs : defaultSettle;
    if (settle > 0 && tool !== "wait" && tool !== "screenshot") await sleep(settle);
  }

  const latencyMs = Math.round((performance.now() - t0) * 10) / 10;
  if (!skipLog) {
    await appendLog({
      tool,
      summary: tool === "reflex" ? String(args.command || "") : (args.name || args.text || args.key || tool),
      ok: true,
      latencyMs
    });
  }
  return { ok: true, tool, latencyMs, result, queueRemaining: pendingCount };
}

chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  (async () => {
    try {
      if (sender.id !== chrome.runtime.id) {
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
        case "CLEAR_LOG": {
          await saveConfig({ actionLog: [] });
          sendResponse({ ok: true });
          break;
        }
        case "HEALTH": {
          const cfg = await getConfig();
          const health = await callAuraPilot("GET", "/health", null, 4000, 0);
          let status = null;
          let authError = null;
          if (cfg.token) {
            try { status = await callAuraPilot("GET", "/api/status", null, 4000, 0); }
            catch (e) { authError = String(e.message || e); }
          }
          sendResponse({ ok: true, health, status, hasToken: !!cfg.token, authError });
          break;
        }
        case "LIVE_FRAME": {
          // Ultra-fast binary /frame.jpg fetch (45ms, ~24KB — no JSON wrapping on AuraPilot side!)
          const cfg = await getConfig();
          const mw = Number(msg.maxWidth || 720);
          const q = Number(msg.quality || 0.60);
          const did = msg.displayId || cfg.selectedDisplayId;
          const inc = msg.includeOverlay === false ? "false" : "true";
          const base = `http://127.0.0.1:${Number(cfg.port) || 47921}`;
          if (!cfg.token) {
            sendResponse({ ok: false, error: "Token missing — open popup and paste ~/.aurapilot/token" });
            break;
          }
          const t0 = performance.now();
          const qs = `/frame.jpg?maxWidth=${mw}&quality=${q}&includeOverlay=${inc}${did ? `&displayId=${Number(did)}` : ""}`;
          const ctrl = new AbortController();
          const timer = setTimeout(() => ctrl.abort(), 5000);
          try {
            const resp = await fetch(base + qs, {
              headers: { Authorization: `Bearer ${cfg.token.trim()}` },
              signal: ctrl.signal
            });
            if (!resp.ok) {
              const errTxt = await resp.text().catch(() => `HTTP ${resp.status}`);
              throw new Error(errTxt.slice(0, 80) || `HTTP ${resp.status}`);
            }
            const buf = await resp.arrayBuffer();
            const bytes = new Uint8Array(buf);
            let bin = "";
            const chunk = 0x8000;
            for (let i = 0; i < bytes.length; i += chunk) {
              bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
            }
            const b64 = btoa(bin);
            const latencyMs = Math.round((performance.now() - t0) * 10) / 10;
            sendResponse({ ok: true, latencyMs, bytes: bytes.length, result: { imageBase64: b64 } });
          } finally {
            clearTimeout(timer);
          }
          break;
        }
        case "EXECUTE": {
          const out = await enqueue(() => dispatchTool(msg.command || {}, false));
          sendResponse(out);
          break;
        }
        case "OPEN_LIVE_STREAM":
          await chrome.tabs.create({ url: chrome.runtime.getURL("live.html") });
          sendResponse({ ok: true });
          break;
        case "GET_PROMPT":
          sendResponse({ ok: true, prompt: TOOL_SCHEMA_PROMPT });
          break;
        case "EMERGENCY_STOP":
          sendResponse(await dispatchTool({ tool: "pause" }, false));
          break;
        case "RESUME":
          sendResponse(await dispatchTool({ tool: "resume" }, false));
          break;
        default:
          sendResponse({ ok: false, error: `Unknown message type: ${msg.type}` });
      }
    } catch (err) {
      if (msg.type !== "LIVE_FRAME") {
        await appendLog({ tool: msg.command?.tool || msg.type, summary: String(err.message || err), ok: false, latencyMs: 0 });
      }
      sendResponse({ ok: false, error: String(err.message || err) });
    }
  })();
  return true;
});

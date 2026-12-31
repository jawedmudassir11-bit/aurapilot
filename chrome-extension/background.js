// LumenDesk Bridge v5.5.0 — Background Service Worker (Zero-API Default + Auto-Port Scan + Windows/macOS Parity)
// Works identically on macOS LumenDesk.app and Windows lumendesk_win.py at 127.0.0.1:47921.
// Features: strict FIFO queue, displayId-locked clicks, 10x10 Precision Grid, 3x Zoom-Verify,
// local Workflow Macro Recorder, auto-retry on transient errors, and zero API key requirement.

const DEFAULT_CONFIG = {
  port: 47921,
  token: "",
  autoRun: true,
  autoSendResult: true,
  showDock: true,
  precisionGrid: true,
  watchLive: false,
  watchThreshold: 8,
  liveFPS: 2,
  selectedDisplayId: null,
  lastDisplayId: null,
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
  macros: [],
  actionLog: []
};

const TOOL_SCHEMA_PROMPT = `You are connected to my desktop via **LumenDesk Bridge 7.1 Dual-Brain** (Direct Minecraft Datapack/RCON + OS Set-of-Mark #IDs + Closed-Loop smart_click + 1,350 real tools across 45 packs!).
Whenever I ask you to see my screen, click accurately, type, scroll, open apps, or run desktop tasks, respond with fenced \`\`\`lumendesk JSON blocks. Multi-step blocks run strictly in order!

PRECISION CLICKING RULES (ALWAYS follow for dead-center accuracy):
1. Screenshots include an **exact 20×20 labeled Precision Graph**: subtle **0.05** minor sub-grid lines, bold **0.1..0.9** divider lines, bright **0.50** center crosshair, and cell centers **A·0.05..J·0.95** / **1·0.05..10·0.95**.
2. Click using **exact normalized coords** (\`"nx":0.452,"ny":0.318\`), **percentage** (\`"gridX":45,"gridY":32\`), or **grid cell** (\`"gridCell":"E3"\`).
3. For small buttons/icons, call \`zoom_crop\` first to receive a **560×560 3× magnified reticle crop** with **0.01/0.02 ruler ticks**, check the crosshair, adjust slightly if needed, then click with \`"verify":true\`!
4. Always preserve the exact \`displayId\` returned in screenshots when clicking across multi-monitor setups.

Example (Grid screenshot → Zoom-verify → Verified Click):
\`\`\`lumendesk
{"tool":"screenshot","grid":true,"maxWidth":1280,"quality":0.72}
\`\`\`
\`\`\`lumendesk
{"tool":"zoom_crop","nx":0.52,"ny":0.48}
\`\`\`
\`\`\`lumendesk
{"tool":"click","nx":0.52,"ny":0.48,"button":"left","clicks":1,"verify":true}
\`\`\`

Available tools:
- {"tool":"reflex","command":"<instant local action>"} // <10ms: copy, paste, undo, redo, save, new tab, close tab, scroll up/down, jump, escape, open Safari, aura on/off, liquid blue theme, type hello
- {"tool":"screenshot","grid":true,"maxWidth":1280,"quality":0.72}
- {"tool":"zoom_crop","nx":0.5,"ny":0.5,"cropFraction":0.22}
- {"tool":"wait","ms":350}
- {"tool":"click","nx":0.5,"ny":0.5,"button":"left","clicks":1} // or gridCell:"E5" or gridX:50,gridY:50
- {"tool":"move","nx":0.5,"ny":0.5,"duration":0.22}
- {"tool":"drag","from":{"nx":0.2,"ny":0.5},"to":{"nx":0.8,"ny":0.5},"duration":0.35}
- {"tool":"scroll","dx":0,"dy":-240}
- {"tool":"type","text":"Hello!","delayMs":14}
- {"tool":"key","key":"return","modifiers":[]} // cmd/ctrl, shift, alt/opt
- {"tool":"open_app","name":"Notes"}
- {"tool":"app_action","action":"focus","target":"Notes"}
- {"tool":"diagnostics"} / {"tool":"status"} / {"tool":"active_app"} / {"tool":"apps"} / {"tool":"windows"}
- {"tool":"clipboard_get"} / {"tool":"clipboard_set","text":"..."}
- {"tool":"game_burst","steps":[{"tool":"key_hold","key":"w","durationMs":120},{"tool":"click","nx":0.5,"ny":0.5}]}
- {"tool":"game_key_hold","key":"w","durationMs":600}
- {"tool":"game_combo","keys":["w","shift"],"durationMs":500}
- {"tool":"game_mouse_rel","dx":200,"dy":0,"steps":8,"durationMs":120}
- {"tool":"game_rapid_click","count":5,"intervalMs":55}
- {"tool":"game_release_all"}
- {"tool":"list_tool_packs"} // 45 modular packs = 1,350 real tools (1,000 System-Level, 100 base, 100 Mac-native, 50 Excel, 30 Minecraft/Gaming, 25 Precision, 25 PowerPoint, 20 Word)!
- {"tool":"mc_list_worlds"} / {"tool":"mc_install_datapack","world":"MyWorld"} / {"tool":"mc_rcon_cmd","command":"time set day"} // instant in-Minecraft integration (<5ms RCON + drop-in 1.20/1.21+ datapack!)
- {"tool":"run_pack_tool","toolName":"xl_build_xlookup","args":{"lookupValue":"A2","lookupArray":"Sheet2!A:A","returnArray":"Sheet2!B:B"}}
- {"tool":"run_workflow","steps":[{"tool":"mc_nether_portal_coord_calc","args":{"x":800,"y":64,"z":-400}},{"tool":"mc_craft_recipe_grid","args":{"item":"diamond pickaxe"}}]} // unlimited chained pipelines!
- {"tool":"bank_safe"} // zero-trace emergency pause
- {"tool":"glow","on":true,"themeID":"liquid_blue"}
- {"tool":"session","active":true,"durationSeconds":60,"label":"AI Active"}
- {"tool":"pause"} / {"tool":"resume"}

Reply briefly confirming LumenDesk 6.0 precision mode is ready.`;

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
  const data = await chrome.storage.local.get(["lumendeskConfig", "aurapilotConfig"]);
  return { ...DEFAULT_CONFIG, ...(data.aurapilotConfig || {}), ...(data.lumendeskConfig || {}) };
}

function cleanToken(raw) {
  let t = String(raw || "").replace(/[\ufeff\u200b]/g, "").trim().replace(/^["']+|["']+$/g, "").trim();
  if (t.toLowerCase().startsWith("bearer ")) {
    t = t.slice(7).trim().replace(/^["']+|["']+$/g, "").trim();
  }
  return t;
}

async function saveConfig(partial) {
  const cur = await getConfig();
  const patch = { ...partial };
  if (typeof patch.token === "string") patch.token = cleanToken(patch.token);
  const next = {
    ...cur,
    ...patch,
    enabledSites: { ...cur.enabledSites, ...(patch.enabledSites || {}) }
  };
  await chrome.storage.local.set({ lumendeskConfig: next, aurapilotConfig: next });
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
  const tok = cleanToken(cfg.token);
  if (path !== "/health" && !tok) {
    throw new Error("Token missing — open LumenDesk popup, paste token, and click Save.");
  }
  const headers = {};
  if (tok) headers["Authorization"] = `Bearer ${tok}`;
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
      const retryable = msg.includes("failed to fetch") || msg.includes("networkerror") || msg.includes("aborted");
      if (!retryable || attempt === retries) break;
      await sleep(180);
    } finally {
      clearTimeout(timer);
    }
  }
  throw lastErr;
}

function withDisplayId(args, cfg) {
  const out = { ...args };
  if (!out.displayId && !out.displayID) {
    const did = cfg.lastDisplayId || cfg.selectedDisplayId;
    if (did) out.displayId = Number(did);
  }
  return out;
}

async function tryRunBrowserPackTool(toolName, args = {}) {
  if (!chrome.tabs) return null;
  switch (toolName) {
    case "list_tabs": {
      const tabs = await chrome.tabs.query({});
      return { ok: true, count: tabs.length, tabs: tabs.slice(0, 60).map((t) => ({ id: t.id, title: t.title, url: t.url, active: t.active, pinned: t.pinned, muted: !!(t.mutedInfo && t.mutedInfo.muted) })) };
    }
    case "focus_tab": {
      const tabId = Number(args.tabId || args.id || 0);
      if (tabId > 0) {
        const t = await chrome.tabs.update(tabId, { active: true });
        if (t && t.windowId) await chrome.windows?.update?.(t.windowId, { focused: true }).catch?.(() => {});
        return { ok: true, focused: tabId };
      }
      const q = String(args.query || "").toLowerCase();
      const tabs = await chrome.tabs.query({});
      const hit = tabs.find((t) => (t.title || "").toLowerCase().includes(q) || (t.url || "").toLowerCase().includes(q));
      if (!hit) return { ok: false, error: "Tab not found" };
      await chrome.tabs.update(hit.id, { active: true });
      return { ok: true, focused: hit.id, title: hit.title };
    }
    case "close_tab": {
      const tabId = Number(args.tabId || args.id || 0);
      if (tabId > 0) { await chrome.tabs.remove(tabId); return { ok: true, closed: tabId }; }
      const [active] = await chrome.tabs.query({ active: true, currentWindow: true });
      if (!active) return { ok: false, error: "No active tab" };
      await chrome.tabs.remove(active.id);
      return { ok: true, closed: active.id };
    }
    case "mute_tab": {
      const [active] = await chrome.tabs.query({ active: true, currentWindow: true });
      const tabId = Number(args.tabId || active?.id || 0);
      if (!tabId) return { ok: false, error: "No tab" };
      const muted = args.muted !== undefined ? !!args.muted : !(active?.mutedInfo?.muted);
      await chrome.tabs.update(tabId, { muted });
      return { ok: true, tabId, muted };
    }
    case "pin_tab": {
      const [active] = await chrome.tabs.query({ active: true, currentWindow: true });
      const tabId = Number(args.tabId || active?.id || 0);
      if (!tabId) return { ok: false, error: "No tab" };
      const pinned = args.pinned !== undefined ? !!args.pinned : !active?.pinned;
      await chrome.tabs.update(tabId, { pinned });
      return { ok: true, tabId, pinned };
    }
    case "group_tabs_by_domain": {
      const tabs = await chrome.tabs.query({ currentWindow: true });
      const groups = {};
      for (const t of tabs) {
        try {
          const host = new URL(t.url || "").hostname || "other";
          (groups[host] ||= []).push(t.title || t.url);
        } catch (_) {}
      }
      return { ok: true, domains: Object.keys(groups).length, groups };
    }
    case "save_tab_session": {
      const tabs = await chrome.tabs.query({ currentWindow: true });
      const session = { name: String(args.name || "Session"), savedAt: new Date().toISOString(), urls: tabs.map((t) => ({ title: t.title, url: t.url })).slice(0, 60) };
      const cur = await chrome.storage.local.get(["ldTabSessions"]);
      const list = Array.isArray(cur.ldTabSessions) ? cur.ldTabSessions : [];
      list.unshift(session);
      await chrome.storage.local.set({ ldTabSessions: list.slice(0, 12) });
      return { ok: true, savedTabs: session.urls.length, totalSessions: Math.min(12, list.length) };
    }
    default:
      return null;
  }
}

async function dispatchTool(cmdObj, skipLog = false) {
  const t0 = performance.now();
  const cfg = await getConfig();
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
    case "diagnostics": result = await callAuraPilot("GET", "/api/diagnostics"); break;
    case "ui_tree": result = await callAuraPilot("GET", "/api/ui_tree"); break;
    case "click_element": result = await callAuraPilot("POST", "/api/click_element", args); break;
    case "window_action": result = await callAuraPilot("POST", "/api/window_action", args); break;
    case "system_info": result = await callAuraPilot("GET", "/api/system_info"); break;
    case "system_volume": result = await callAuraPilot("POST", "/api/system_volume", args); break;
    case "fs_list": result = await callAuraPilot("POST", "/api/fs/list", args); break;
    case "fs_read": result = await callAuraPilot("POST", "/api/fs/read", args); break;
    case "fs_write": result = await callAuraPilot("POST", "/api/fs/write", args); break;
    case "bank_safe": result = await callAuraPilot("POST", "/api/bank_safe", {}, 8000, 0); break;
    case "get_som_marks": result = await callAuraPilot("GET", "/api/som?image=1"); break;
    case "click_mark": result = await callAuraPilot("POST", "/api/click_mark", args); break;
    case "smart_click": result = await callAuraPilot("POST", "/api/smart_click", args); break;
    case "list_tool_packs": result = await callAuraPilot("GET", "/api/packs"); break;
    case "mc_list_worlds": result = await callAuraPilot("GET", "/api/mc/worlds"); break;
    case "mc_install_datapack": result = await callAuraPilot("POST", "/api/mc/install_datapack", { world: String(args.world || "") }); break;
    case "mc_rcon_cmd": result = await callAuraPilot("POST", "/api/mc/command", { command: String(args.command || "") }); break;
    case "run_workflow": result = await callAuraPilot("POST", "/api/packs/workflow", args); break;
    case "run_pack_tool": {
      const targetTool = String(args.toolName || args.name || args.packTool || "").toLowerCase();
      const tArgs = (args.args && typeof args.args === "object") ? args.args : args;
      const tabRes = await tryRunBrowserPackTool(targetTool, tArgs);
      result = tabRes !== null ? tabRes : await callAuraPilot("POST", "/api/packs/run", { tool: targetTool, args: tArgs });
      break;
    }
    case "active_app": result = await callAuraPilot("GET", "/api/active_app"); break;
    case "apps": result = await callAuraPilot("GET", "/api/apps"); break;
    case "windows": result = await callAuraPilot("GET", "/api/windows"); break;
    case "clipboard_get": result = await callAuraPilot("GET", "/api/clipboard"); break;
    case "clipboard_set": result = await callAuraPilot("POST", "/api/clipboard", { text: String(args.text || "") }); break;
    case "screenshot": {
      const mw = Number(args.maxWidth || 1280);
      const q = Number(args.quality || 0.72);
      const inc = args.includeOverlay === true ? "true" : "false";
      const grid = (args.grid !== undefined ? args.grid : cfg.precisionGrid) ? "1" : "0";
      const did = args.displayId || cfg.selectedDisplayId;
      const qs = `/api/screenshot?format=jpeg&maxWidth=${mw}&quality=${q}&includeOverlay=${inc}&grid=${grid}${did ? `&displayId=${Number(did)}` : ""}`;
      result = await callAuraPilot("GET", qs, null, 10000);
      if (result.displayID) await saveConfig({ lastDisplayId: Number(result.displayID) });
      break;
    }
    case "zoom_crop": {
      const payload = withDisplayId(args, cfg);
      result = await callAuraPilot("POST", "/api/zoom_crop", payload, 10000);
      if (result.displayID) await saveConfig({ lastDisplayId: Number(result.displayID) });
      break;
    }
    case "reflex": result = await callAuraPilot("POST", "/api/reflex", { command: String(args.command || args.text || "") }); break;
    case "move": result = await callAuraPilot("POST", "/api/move", withDisplayId(args, cfg)); break;
    case "click": result = await callAuraPilot("POST", "/api/click", withDisplayId(args, cfg)); break;
    case "drag": {
      const payload = {
        ...args,
        from: args.from ? withDisplayId(args.from, cfg) : args.from,
        to: args.to ? withDisplayId(args.to, cfg) : args.to
      };
      result = await callAuraPilot("POST", "/api/drag", payload);
      break;
    }
    case "scroll": result = await callAuraPilot("POST", "/api/scroll", withDisplayId(args, cfg)); break;
    case "type": result = await callAuraPilot("POST", "/api/type", args); break;
    case "key": result = await callAuraPilot("POST", "/api/key", args); break;
    case "open_app": result = await callAuraPilot("POST", "/api/open_app", { name: String(args.name || args.target || "") }); break;
    case "app_action": result = await callAuraPilot("POST", "/api/app_action", args); break;
    case "game_key_hold": result = await callAuraPilot("POST", "/api/game/key_hold", args); break;
    case "game_key_down": result = await callAuraPilot("POST", "/api/game/key_down", args); break;
    case "game_key_up": result = await callAuraPilot("POST", "/api/game/key_up", args); break;
    case "game_combo": result = await callAuraPilot("POST", "/api/game/combo", args); break;
    case "game_mouse_rel": result = await callAuraPilot("POST", "/api/game/mouse_rel", args); break;
    case "game_rapid_click": result = await callAuraPilot("POST", "/api/game/rapid_click", withDisplayId(args, cfg)); break;
    case "game_sequence": result = await callAuraPilot("POST", "/api/game/sequence", args); break;
    case "game_burst": result = await callAuraPilot("POST", "/api/game/burst", args); break;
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
      throw new Error(`Unknown LumenDesk tool: ${tool}`);
  }

  if (!skipLog) {
    const defaultSettle = tool === "open_app" ? 450 : (tool === "type" ? 130 : (tool === "click" ? 90 : 60));
    const settle = waitMs > 0 ? waitMs : defaultSettle;
    if (settle > 0 && tool !== "wait" && tool !== "screenshot" && tool !== "zoom_crop") await sleep(settle);
  }

  const latencyMs = Math.round((performance.now() - t0) * 10) / 10;
  if (!skipLog) {
    await appendLog({
      tool,
      summary: tool === "reflex" ? String(args.command || "") : (args.gridCell || args.name || args.text || args.key || tool),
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
        case "SAVE_MACRO": {
          const cfg = await getConfig();
          const macros = Array.isArray(cfg.macros) ? cfg.macros.slice(0, 29) : [];
          const m = msg.macro;
          if (!m || !m.name || !Array.isArray(m.steps) || !m.steps.length) {
            throw new Error("Macro needs a name and at least 1 step.");
          }
          macros.unshift({ id: Date.now().toString(36), name: String(m.name).slice(0, 40), steps: m.steps });
          await saveConfig({ macros });
          sendResponse({ ok: true, macros });
          break;
        }
        case "DELETE_MACRO": {
          const cfg = await getConfig();
          const macros = (cfg.macros || []).filter((m) => m.id !== msg.id);
          await saveConfig({ macros });
          sendResponse({ ok: true, macros });
          break;
        }
        case "RUN_MACRO": {
          const cfg = await getConfig();
          const macro = (cfg.macros || []).find((m) => m.id === msg.id);
          if (!macro) throw new Error("Macro not found.");
          for (const step of macro.steps) {
            await enqueue(() => dispatchTool(step, false));
          }
          sendResponse({ ok: true, stepsRun: macro.steps.length });
          break;
        }
        case "HEALTH": {
          const cfg = await getConfig();
          const preferredPort = Number(cfg.port) || 47921;
          const ports = [preferredPort, ...[47921, 47922, 47923, 47924, 47925, 47926].filter((p) => p !== preferredPort)];
          let health = null;
          let foundPort = preferredPort;
          let lastErr = null;
          for (const p of ports) {
            const ctrl = new AbortController();
            const timer = setTimeout(() => ctrl.abort(), 1400);
            try {
              const r = await fetch(`http://127.0.0.1:${p}/health`, { signal: ctrl.signal, cache: "no-store" });
              const j = await r.json().catch(() => null);
              if (r.ok && j?.ok && String(j?.name || "").toLowerCase().includes("lumen")) {
                health = j;
                foundPort = p;
                break;
              }
            } catch (e) { lastErr = e; }
            finally { clearTimeout(timer); }
          }
          if (!health) throw (lastErr || new Error("LumenDesk not reachable on ports 47921-47926"));
          if (foundPort !== preferredPort) await saveConfig({ port: foundPort });
          let status = null;
          let authError = null;
          const tok = cleanToken(cfg.token);
          if (tok) {
            try { status = await callAuraPilot("GET", "/api/status", null, 4000, 0); }
            catch (e) { authError = String(e.message || e); }
          }
          sendResponse({ ok: true, health, status, port: foundPort, hasToken: !!tok, authError });
          break;
        }
        case "LIVE_FRAME": {
          const cfg = await getConfig();
          const mw = Number(msg.maxWidth || 720);
          const q = Number(msg.quality || 0.60);
          const did = msg.displayId || cfg.selectedDisplayId;
          const inc = msg.includeOverlay === false ? "false" : "true";
          const grid = msg.grid ? "1" : "0";
          const base = `http://127.0.0.1:${Number(cfg.port) || 47921}`;
          if (!cfg.token) {
            sendResponse({ ok: false, error: "Token missing — open popup and paste token" });
            break;
          }
          const t0 = performance.now();
          const qs = `/frame.jpg?maxWidth=${mw}&quality=${q}&includeOverlay=${inc}&grid=${grid}${did ? `&displayId=${Number(did)}` : ""}`;
          const ctrl = new AbortController();
          const timer = setTimeout(() => ctrl.abort(), 5000);
          try {
          const resp = await fetch(base + qs, {
            headers: { Authorization: `Bearer ${cleanToken(cfg.token)}` },
            signal: ctrl.signal
          });
            if (!resp.ok) {
              const errTxt = await resp.text().catch(() => `HTTP ${resp.status}`);
              throw new Error(errTxt.slice(0, 80) || `HTTP ${resp.status}`);
            }
            const displayId = resp.headers.get("X-LumenDesk-Display-Id") || resp.headers.get("X-AuraPilot-Display-Id");
            const diffPct = Number(resp.headers.get("X-LumenDesk-Diff") || resp.headers.get("X-AuraPilot-Diff") || 0);
            const source = resp.headers.get("X-LumenDesk-Source") || "snap";
            const buf = await resp.arrayBuffer();
            const bytes = new Uint8Array(buf);
            let bin = "";
            const chunk = 0x8000;
            for (let i = 0; i < bytes.length; i += chunk) {
              bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
            }
            const b64 = btoa(bin);
            if (displayId) await saveConfig({ lastDisplayId: Number(displayId) });
            sendResponse({
              ok: true,
              latencyMs: Math.round((performance.now() - t0) * 10) / 10,
              bytes: bytes.length,
              displayId: displayId ? Number(displayId) : null,
              frameDiffPct: diffPct,
              source,
              result: { imageBase64: b64, displayID: displayId ? Number(displayId) : null, frameDiffPct: diffPct, source }
            });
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

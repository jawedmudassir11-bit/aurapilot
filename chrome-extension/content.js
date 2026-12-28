// LumenDesk Bridge v4.2.0 — Liquid Glass Content Script (Zero-API Default + Precision Grid Grounding)
// Works on Gemini, AI Studio, ChatGPT, Claude, Grok, DeepSeek, and Perplexity (macOS & Windows).

(() => {
  const HOST = location.hostname;
  const processed = new WeakSet();
  const pendingTimers = new WeakMap();
  let cfg = { autoRun: true, autoSendResult: true, showDock: true, precisionGrid: true, liveFPS: 2, enabledSites: {} };
  let toolPrompt = "";
  let dockEl = null;
  let livePanelEl = null;
  let liveTimer = null;
  let lastLiveDisplayId = null;
  let batchResults = [];
  let batchFlushTimer = null;
  let lastWatchSentAt = 0;
  let watchTimer = null;
  let watchBusy = false;
  let prevWatchLuma = null;
  let contextDead = false;

  function send(msg) {
    return new Promise((resolve) => {
      try {
        chrome.runtime.sendMessage(msg, (res) => {
          const err = chrome.runtime.lastError;
          if (err) {
            if (err.message?.includes("invalidated")) {
              contextDead = true;
              updateDockStatus("Refresh tab (⌘R)", false, true);
            }
            resolve({ ok: false, error: err.message });
            return;
          }
          resolve(res || { ok: false, error: "No response" });
        });
      } catch (e) {
        if (String(e).includes("invalidated")) {
          contextDead = true;
          updateDockStatus("Refresh tab (⌘R)", false, true);
        }
        resolve({ ok: false, error: String(e).replace(/^Error:\s*/i, "") });
      }
    });
  }

  function findChatInput() {
    const selectors = [
      'textarea#prompt-textarea',
      'div#prompt-textarea[contenteditable]',
      'rich-textarea div[contenteditable="true"]',
      'div.ql-editor[contenteditable="true"]',
      'div[contenteditable="true"][data-testid]',
      'div.ProseMirror[contenteditable="true"]',
      'textarea[placeholder*="Ask"]',
      'textarea[placeholder*="Message"]',
      'textarea'
    ];
    for (const sel of selectors) {
      const el = document.querySelector(sel);
      if (el && el.offsetParent !== null) return el;
    }
    return null;
  }

  function getChatDraftText() {
    const el = findChatInput();
    if (!el) return "";
    return (el.tagName === "TEXTAREA" || el.tagName === "INPUT" ? el.value : el.textContent || "").trim();
  }

  function insertTextIntoChat(text, autoSubmit = false) {
    const input = findChatInput();
    if (!input) {
      navigator.clipboard?.writeText(text).catch(() => {});
      updateDockStatus("Copied — paste in chat", true);
      return false;
    }
    input.focus();
    if (input.tagName === "TEXTAREA" || input.tagName === "INPUT") {
      const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value")?.set;
      if (setter) setter.call(input, text);
      else input.value = text;
      input.dispatchEvent(new Event("input", { bubbles: true }));
    } else {
      document.execCommand("selectAll", false, null);
      document.execCommand("insertText", false, text);
      input.dispatchEvent(new InputEvent("input", { bubbles: true, data: text }));
    }
    if (autoSubmit) {
      setTimeout(() => {
        input.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true }));
      }, 180);
    }
    return true;
  }

  function attachImageToChat(base64Jpeg, fileName = "aurapilot-grid.jpg") {
    const byteStr = atob(base64Jpeg);
    const arr = new Uint8Array(byteStr.length);
    for (let i = 0; i < byteStr.length; i++) arr[i] = byteStr.charCodeAt(i);
    const file = new File([arr], fileName, { type: "image/jpeg" });
    const dt = new DataTransfer();
    dt.items.add(file);

    const fileInput = document.querySelector('input[type="file"]');
    if (fileInput) {
      fileInput.files = dt.files;
      fileInput.dispatchEvent(new Event("change", { bubbles: true }));
      return true;
    }
    const target = findChatInput();
    if (target) {
      target.dispatchEvent(new ClipboardEvent("paste", { clipboardData: dt, bubbles: true, cancelable: true }));
      return true;
    }
    return false;
  }

  function createDock() {
    if (dockEl || !cfg.showDock) return;
    dockEl = document.createElement("div");
    dockEl.id = "aurapilot-dock";
    dockEl.innerHTML = `
      <span class="ap-dot" id="ap-dot"></span>
      <span class="ap-title">Lumen<span style="color:#89c9f8">Desk</span></span>
      <button id="ap-stream" class="ap-auto-on" title="Open LumenDesk Live Stream Console (API Key + Real-Time Video & Voice)">Stream</button>
      <button id="ap-grid" title="Toggle 10x10 Precision Grid on snaps & screenshots">Grid</button>
      <button id="ap-live" title="Toggle Liquid Glass Live Viewport (Alt+L)">Live</button>
      <button id="ap-watch" title="Motion-triggered Watch Live (draft-safe)">Watch</button>
      <button id="ap-tools" title="Paste Zero-API Precision Tool Prompt (Alt+A)">Prompt</button>
      <button id="ap-snap" title="Attach precision grid frame to chat">Snap</button>
      <button id="ap-auto" title="Toggle Auto-Run for AI action blocks">Auto</button>
      <button id="ap-stop" class="ap-stop" title="Emergency Stop">Stop</button>
    `;
    document.body.appendChild(dockEl);

    dockEl.querySelector("#ap-stream").onclick = async () => {
      const r = await send({ type: "OPEN_LIVE_STREAM" });
      if (!r.ok && contextDead) updateDockStatus("Press ⌘R to reload tab", false, true);
    };
    const gridBtn = dockEl.querySelector("#ap-grid");
    const syncGridBtn = () => {
      const on = cfg.precisionGrid !== false;
      gridBtn.textContent = on ? "Grid ON" : "Grid";
      gridBtn.className = on ? "ap-auto-on" : "";
    };
    syncGridBtn();
    gridBtn.onclick = async () => {
      cfg.precisionGrid = !(cfg.precisionGrid !== false);
      await send({ type: "SAVE_CONFIG", payload: { precisionGrid: cfg.precisionGrid } });
      syncGridBtn();
      updateDockStatus(cfg.precisionGrid ? "Precision Grid ON" : "Grid OFF", true);
    };

    dockEl.querySelector("#ap-live").onclick = () => toggleLivePanel();

    const watchBtn = dockEl.querySelector("#ap-watch");
    const syncWatchBtn = () => {
      watchBtn.textContent = cfg.watchLive ? "Watch ON" : "Watch";
      watchBtn.className = cfg.watchLive ? "ap-auto-on" : "";
    };
    syncWatchBtn();
    watchBtn.onclick = async () => {
      cfg.watchLive = !cfg.watchLive;
      await send({ type: "SAVE_CONFIG", payload: { watchLive: cfg.watchLive } });
      syncWatchBtn();
      syncWatchLoop();
      updateDockStatus(cfg.watchLive ? `Watch ON (≥${cfg.watchThreshold || 8}%)` : "Watch OFF", true);
    };

    dockEl.querySelector("#ap-tools").onclick = async () => {
      if (!toolPrompt) {
        const res = await send({ type: "GET_PROMPT" });
        toolPrompt = res.prompt || "";
      }
      if (insertTextIntoChat(toolPrompt, false)) {
        updateDockStatus("Prompt pasted", true);
      }
    };

    dockEl.querySelector("#ap-snap").onclick = async () => {
      updateDockStatus("Capturing…", true);
      const useGrid = cfg.precisionGrid !== false;
      const res = await send({ type: "LIVE_FRAME", maxWidth: 1280, quality: 0.72, grid: useGrid });
      if (!res.ok) {
        updateDockStatus("Snap failed", false, true);
        return;
      }
      if (res.displayId) lastLiveDisplayId = res.displayId;
      const attached = attachImageToChat(res.result.imageBase64, useGrid ? "lumendesk-grid.jpg" : "lumendesk-live.jpg");
      updateDockStatus(attached ? `Snap attached (${res.latencyMs}ms)` : "Snap ready", true);
    };

    const autoBtn = dockEl.querySelector("#ap-auto");
    const syncAutoBtn = () => {
      autoBtn.textContent = cfg.autoRun ? "Auto ON" : "Ask";
      autoBtn.className = cfg.autoRun ? "ap-auto-on" : "";
    };
    syncAutoBtn();
    autoBtn.onclick = async () => {
      cfg.autoRun = !cfg.autoRun;
      await send({ type: "SAVE_CONFIG", payload: { autoRun: cfg.autoRun } });
      syncAutoBtn();
    };

    const stopBtn = dockEl.querySelector("#ap-stop");
    stopBtn.onclick = async () => {
      if (stopBtn.dataset.paused === "1") {
        await send({ type: "RESUME" });
        stopBtn.dataset.paused = "0";
        stopBtn.textContent = "Stop";
        stopBtn.className = "ap-stop";
        updateDockStatus("Resumed", true);
      } else {
        await send({ type: "EMERGENCY_STOP" });
        stopBtn.dataset.paused = "1";
        stopBtn.textContent = "Resume";
        stopBtn.className = "ap-auto-on";
        updateDockStatus("Paused", false, true);
      }
    };

    refreshHealth();
  }

  function toggleLivePanel(forceOpen = null) {
    const shouldOpen = forceOpen !== null ? forceOpen : !livePanelEl;
    if (!shouldOpen) {
      if (liveTimer) { clearTimeout(liveTimer); liveTimer = null; }
      livePanelEl?.remove();
      livePanelEl = null;
      return;
    }
    if (livePanelEl) return;

    livePanelEl = document.createElement("div");
    livePanelEl.id = "aurapilot-live-panel";
    livePanelEl.innerHTML = `
      <div class="ap-lp-header" id="ap-lp-drag">
        <div class="ap-lp-meta"><span>Lumen<span style="color:#89c9f8">Desk</span> Live</span></div>
        <div class="ap-lp-hdr-btns">
          <button id="ap-lp-grid" title="Toggle 10x10 Precision Grid">Grid</button>
          <button id="ap-lp-size" title="Resize (S / M / L)">M</button>
          <button id="ap-lp-send-snap" class="ap-btn-primary" title="Attach frame to AI chat">Snap → AI</button>
          <button id="ap-lp-close" title="Close">✕</button>
        </div>
      </div>
      <div class="ap-lp-screen" id="ap-lp-screen">
        <div class="ap-lp-placeholder" id="ap-lp-empty">Connecting to desktop feed…</div>
        <img id="ap-lp-img" alt="" style="display:none;" />
        <div class="ap-lp-badge" id="ap-lp-badge">Connecting…</div>
      </div>
      <div class="ap-lp-controls">
        <div class="ap-lp-row">
          <input id="ap-lp-type" type="text" placeholder="Type on desktop or run local reflex…" />
          <button id="ap-lp-send-type" class="ap-btn-primary">Type</button>
          <button id="ap-lp-reflex">Reflex</button>
        </div>
        <div class="ap-lp-row">
          <button data-key="escape">Esc</button>
          <button data-key="return">Enter</button>
          <button data-key="space">Space</button>
          <button data-key="tab">Tab</button>
          <button data-key="w">W</button>
          <button data-key="a">A</button>
          <button data-key="s">S</button>
          <button data-key="d">D</button>
        </div>
        <div class="ap-lp-row">
          <select id="ap-lp-display" title="Choose display"><option value="">Main Display</option></select>
          <select id="ap-lp-fps" title="Local Preview Rate (auto-sleeps when hidden)" style="max-width:118px;">
            <option value="16" selected>60fps (SCStream)</option>
            <option value="33">30fps (Smooth)</option>
            <option value="120">8fps (Balanced)</option>
            <option value="500">2fps (Eco)</option>
          </select>
        </div>
        <div class="ap-lp-row">
          <select id="ap-lp-app"><option value="Safari">Safari</option><option value="Notes">Notes</option><option value="Finder">Finder</option></select>
          <button id="ap-lp-open-app">Open</button>
          <button id="ap-lp-glow">Glass Ring</button>
          <button id="ap-lp-stop" class="ap-stop">Stop</button>
        </div>
      </div>
    `;
    document.body.appendChild(livePanelEl);

    const hdr = livePanelEl.querySelector("#ap-lp-drag");
    let dragging = false, ox = 0, oy = 0;
    hdr.onmousedown = (e) => {
      if (e.target.tagName === "BUTTON") return;
      dragging = true;
      const r = livePanelEl.getBoundingClientRect();
      ox = e.clientX - r.left; oy = e.clientY - r.top;
    };
    window.addEventListener("mousemove", (e) => {
      if (!dragging || !livePanelEl) return;
      livePanelEl.style.left = `${Math.max(4, e.clientX - ox)}px`;
      livePanelEl.style.top = `${Math.max(4, e.clientY - oy)}px`;
      livePanelEl.style.right = "auto";
      livePanelEl.style.bottom = "auto";
    });
    window.addEventListener("mouseup", () => { dragging = false; });

    let panelGrid = cfg.precisionGrid !== false;
    const gBtn = livePanelEl.querySelector("#ap-lp-grid");
    gBtn.className = panelGrid ? "ap-btn-primary" : "";
    gBtn.onclick = () => {
      panelGrid = !panelGrid;
      gBtn.className = panelGrid ? "ap-btn-primary" : "";
    };

    livePanelEl.querySelector("#ap-lp-close").onclick = () => toggleLivePanel(false);
    livePanelEl.querySelector("#ap-lp-stop").onclick = () => send({ type: "EMERGENCY_STOP" });
    livePanelEl.querySelector("#ap-lp-glow").onclick = async () => {
      const h = await send({ type: "HEALTH" });
      await send({ type: "EXECUTE", command: { tool: "glow", on: !h.status?.glowActive } });
    };
    livePanelEl.querySelector("#ap-lp-open-app").onclick = () => {
      send({ type: "EXECUTE", command: { tool: "open_app", name: livePanelEl.querySelector("#ap-lp-app").value } });
    };
    livePanelEl.querySelector("#ap-lp-send-snap").onclick = async () => {
      const res = await send({ type: "LIVE_FRAME", maxWidth: 1280, quality: 0.72, grid: panelGrid, displayId: lastLiveDisplayId });
      if (res.ok && res.result?.imageBase64) {
        attachImageToChat(res.result.imageBase64, panelGrid ? "lumendesk-grid.jpg" : "lumendesk-live.jpg");
        updateDockStatus("Frame attached", true);
      }
    };

    const typeInp = livePanelEl.querySelector("#ap-lp-type");
    const doType = () => {
      const v = typeInp.value;
      if (!v) return;
      typeInp.value = "";
      send({ type: "EXECUTE", command: { tool: "type", text: v, delayMs: 12 } });
    };
    livePanelEl.querySelector("#ap-lp-send-type").onclick = doType;
    livePanelEl.querySelector("#ap-lp-reflex").onclick = () => {
      const v = typeInp.value.trim();
      if (!v) return;
      typeInp.value = "";
      send({ type: "EXECUTE", command: { tool: "reflex", command: v } });
    };
    typeInp.onkeydown = (e) => { if (e.key === "Enter") { e.preventDefault(); doType(); } };

    for (const btn of livePanelEl.querySelectorAll("[data-key]")) {
      btn.onclick = () => {
        send({ type: "EXECUTE", command: { tool: "key", key: btn.getAttribute("data-key"), modifiers: [] } });
      };
    }

    const sizes = [{ label: "S", w: 360 }, { label: "M", w: 480 }, { label: "L", w: 680 }];
    let sizeIdx = 1;
    livePanelEl.style.width = `${sizes[sizeIdx].w}px`;
    livePanelEl.querySelector("#ap-lp-size").onclick = (e) => {
      sizeIdx = (sizeIdx + 1) % sizes.length;
      e.target.textContent = sizes[sizeIdx].label;
      if (livePanelEl) livePanelEl.style.width = `${sizes[sizeIdx].w}px`;
    };

    const screenBox = livePanelEl.querySelector("#ap-lp-screen");
    const img = livePanelEl.querySelector("#ap-lp-img");
    const emptyEl = livePanelEl.querySelector("#ap-lp-empty");
    const badge = livePanelEl.querySelector("#ap-lp-badge");
    const showLocalRipple = (e) => {
      const box = screenBox.getBoundingClientRect();
      const dot = document.createElement("div");
      dot.className = "ap-lp-ripple";
      dot.style.left = `${e.clientX - box.left}px`;
      dot.style.top = `${e.clientY - box.top}px`;
      screenBox.appendChild(dot);
      setTimeout(() => dot.remove(), 400);
    };
    let downPt = null;
    img.onmousedown = (e) => {
      if (e.button !== 0) return;
      const r = img.getBoundingClientRect();
      downPt = { nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), x: e.clientX, y: e.clientY };
    };
    img.onmouseup = (e) => {
      if (e.button !== 0 || !downPt) return;
      const r = img.getBoundingClientRect();
      const upNx = Math.max(0, Math.min(1, (e.clientX - r.left) / r.width));
      const upNy = Math.max(0, Math.min(1, (e.clientY - r.top) / r.height));
      const dist = Math.hypot(e.clientX - downPt.x, e.clientY - downPt.y);
      showLocalRipple(e);
      if (dist > 14) {
        send({ type: "EXECUTE", command: { tool: "drag", from: { nx: downPt.nx, ny: downPt.ny, displayId: lastLiveDisplayId }, to: { nx: upNx, ny: upNy, displayId: lastLiveDisplayId }, duration: 0.35 } });
      } else {
        send({ type: "EXECUTE", command: { tool: "click", nx: upNx, ny: upNy, button: "left", clicks: 1, displayId: lastLiveDisplayId } });
      }
      downPt = null;
    };
    img.ondblclick = (e) => {
      const r = img.getBoundingClientRect();
      send({ type: "EXECUTE", command: { tool: "click", nx: (e.clientX - r.left) / r.width, ny: (e.clientY - r.top) / r.height, button: "left", clicks: 2, displayId: lastLiveDisplayId } });
    };
    img.oncontextmenu = (e) => {
      e.preventDefault();
      showLocalRipple(e);
      const r = img.getBoundingClientRect();
      send({ type: "EXECUTE", command: { tool: "click", nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), button: "right", clicks: 1, displayId: lastLiveDisplayId } });
    };
    img.onwheel = (e) => {
      e.preventDefault();
      send({ type: "EXECUTE", command: { tool: "scroll", dx: Math.round(-e.deltaX), dy: Math.round(-e.deltaY), steps: 2, displayId: lastLiveDisplayId } });
    };

    send({ type: "HEALTH" }).then((h) => {
      if (!livePanelEl || !h.status?.displays) return;
      const dsel = livePanelEl.querySelector("#ap-lp-display");
      dsel.innerHTML = h.status.displays.map((d, i) =>
        `<option value="${d.id}">${d.isMain ? "Main" : `Ext ${i}`} · ${d.width}×${d.height}</option>`
      ).join("");
      lastLiveDisplayId = h.status.displays[0].id;
    });
    send({ type: "EXECUTE", command: { tool: "apps" } }).then((res) => {
      if (!livePanelEl || !res.ok || !Array.isArray(res.result?.apps)) return;
      const sel = livePanelEl.querySelector("#ap-lp-app");
      const names = [...new Set([...res.result.apps.map((a) => a.name), "Safari", "Notes", "Finder"])].sort();
      sel.innerHTML = names.map((n) => `<option value="${n.replace(/"/g, "&quot;")}">${n}</option>`).join("");
    });

    let fpsSamples = [];
    let loopStopped = false;
    const origRemove = livePanelEl.remove.bind(livePanelEl);
    livePanelEl.remove = () => { loopStopped = true; origRemove(); };

    const pump = async () => {
      if (loopStopped || !livePanelEl) return;
      if (contextDead) {
        badge.textContent = "Reload tab (⌘R)";
        emptyEl.style.display = "block";
        emptyEl.innerHTML = 'Extension was reloaded.<br/><button id="ap-lp-reload" class="ap-btn-primary" style="margin-top:10px;">Reload Page Now</button>';
        const rb = emptyEl.querySelector("#ap-lp-reload");
        if (rb) rb.onclick = () => location.reload();
        return;
      }
      const did = livePanelEl.querySelector("#ap-lp-display")?.value || undefined;
      const delayMs = document.hidden ? 800 : Number(livePanelEl.querySelector("#ap-lp-fps")?.value || 33);
      const tStart = performance.now();
      const res = await send({ type: "LIVE_FRAME", maxWidth: 720, quality: 0.60, displayId: did, grid: panelGrid });
      if (loopStopped || !livePanelEl) return;

      if (res.ok && res.result?.imageBase64) {
        if (res.displayId) lastLiveDisplayId = res.displayId;
        const src = `data:image/jpeg;base64,${res.result.imageBase64}`;
        const pre = new Image();
        pre.onload = () => {
          if (!livePanelEl) return;
          img.src = src;
          img.style.display = "block";
          img.classList.add("ready");
          emptyEl.style.display = "none";
          const now = performance.now();
          fpsSamples.push(now);
          fpsSamples = fpsSamples.filter((t) => now - t < 2000);
          const srcTag = res.source === "stream" ? "SC" : "SN";
          badge.textContent = `${srcTag} · ${(fpsSamples.length / 2.0).toFixed(1)} fps · D:${lastLiveDisplayId || 1} · ${res.latencyMs}ms`;
        };
        pre.src = src;
      } else {
        badge.textContent = res.error ? res.error.slice(0, 42) : "Waiting…";
        emptyEl.style.display = "block";
        emptyEl.textContent = res.error || "Waiting for LumenDesk…";
      }
      liveTimer = setTimeout(pump, Math.max(8, delayMs - (performance.now() - tStart)));
    };
    pump();
  }

  function updateDockStatus(text, ok = true, isErr = false) {
    if (!dockEl) return;
    const dot = dockEl.querySelector("#ap-dot");
    const title = dockEl.querySelector(".ap-title");
    dot.className = "ap-dot" + (isErr ? " err" : (ok ? " on" : ""));
    title.textContent = `LumenDesk · ${text}`;
    setTimeout(() => {
      if (!contextDead && title && title.textContent === `LumenDesk · ${text}`) {
        title.innerHTML = 'Lumen<span style="color:#89c9f8">Desk</span>';
        refreshHealth();
      }
    }, 3000);
  }

  async function refreshHealth() {
    if (contextDead || !dockEl) return;
    const res = await send({ type: "HEALTH" });
    if (!dockEl) return;
    const dot = dockEl.querySelector("#ap-dot");
    const title = dockEl.querySelector(".ap-title");
    const stopBtn = dockEl.querySelector("#ap-stop");
    if (res.ok && res.status?.ok) {
      if (res.status.paused) {
        dot.className = "ap-dot err";
        title.textContent = "LumenDesk · Paused";
        if (stopBtn) { stopBtn.dataset.paused = "1"; stopBtn.textContent = "Resume"; stopBtn.className = "ap-auto-on"; }
      } else {
        dot.className = "ap-dot on";
        if (stopBtn) { stopBtn.dataset.paused = "0"; stopBtn.textContent = "Stop"; stopBtn.className = "ap-stop"; }
        if (["Paused", "Pair token", "Offline"].some((k) => title.textContent.includes(k))) title.innerHTML = 'Lumen<span style="color:#89c9f8">Desk</span>';
      }
    } else if (res.ok && !res.hasToken) {
      dot.className = "ap-dot err";
      title.textContent = "LumenDesk · Pair token";
    } else {
      dot.className = "ap-dot err";
      title.textContent = contextDead ? "LumenDesk · Reload (⌘R)" : "LumenDesk · Offline";
    }
  }

  function tryParseAuraBlock(el) {
    const cls = (el.className || "").toString().toLowerCase();
    const raw = (el.textContent || "").replace(/[\u200B-\u200D\uFEFF]/g, "").trim();
    if (!raw.startsWith("{") || !raw.endsWith("}")) return null;
    const looksTagged = cls.includes("lumendesk") || cls.includes("aurapilot") ||
      (el.closest("pre")?.previousElementSibling?.textContent || "").toLowerCase().includes("lumendesk") ||
      (el.closest("pre")?.previousElementSibling?.textContent || "").toLowerCase().includes("aurapilot") ||
      (el.parentElement?.parentElement?.textContent || "").toLowerCase().slice(0, 80).includes("lumendesk") ||
      (el.parentElement?.parentElement?.textContent || "").toLowerCase().slice(0, 80).includes("aurapilot") ||
      raw.includes('"tool"');
    if (!looksTagged) return null;
    try {
      const obj = JSON.parse(raw);
      if (obj && typeof obj.tool === "string") return obj;
    } catch (_) {}
    return null;
  }

  function scheduleBatchReply() {
    if (batchFlushTimer) clearTimeout(batchFlushTimer);
    batchFlushTimer = setTimeout(() => {
      batchFlushTimer = null;
      if (!cfg.autoSendResult || !batchResults.length) return;
      const items = batchResults.splice(0, batchResults.length);
      const shot = items.find((i) => i.imageBase64);
      if (shot) attachImageToChat(shot.imageBase64, shot.fileName || "lumendesk-grid.jpg");
      const summary = items.map((i) => {
        const copy = { ...i };
        delete copy.imageBase64; delete copy.fileName;
        return copy;
      });
      insertTextIntoChat(`LumenDesk results: ${JSON.stringify(summary)}`, true);
    }, 380);
  }

  async function runCommandCard(cmdObj, runBtn, card) {
    runBtn.disabled = true;
    runBtn.textContent = "Running…";
    const res = await send({ type: "EXECUTE", command: cmdObj });
    if (res.ok) {
      runBtn.textContent = `✓ ${res.latencyMs}ms`;
      runBtn.className = "ap-done";
      card.querySelector(".ap-action-code").textContent = JSON.stringify(cmdObj);
      updateDockStatus(`${cmdObj.tool} (${res.latencyMs}ms)`, true);

      if (cfg.autoSendResult) {
        const entry = {
          tool: cmdObj.tool,
          ok: true,
          latencyMs: res.latencyMs,
          displayID: res.result?.displayID,
          x: res.result?.x,
          y: res.result?.y,
          detail: res.result?.detail || res.result?.name || "ok"
        };
        if (cmdObj.tool === "screenshot" && res.result?.imageBase64) {
          entry.imageBase64 = res.result.imageBase64;
          entry.fileName = "lumendesk-grid.jpg";
          entry.imageSize = `${res.result.imageWidth}x${res.result.imageHeight}`;
        }
        if (cmdObj.tool === "click" && res.result?.verifyImageBase64) {
          entry.imageBase64 = res.result.verifyImageBase64;
          entry.fileName = "lumendesk-click-verify.jpg";
        }
        if (cmdObj.tool === "zoom_crop" && res.result?.imageBase64) {
          entry.imageBase64 = res.result.imageBase64;
          entry.fileName = "lumendesk-zoom.jpg";
          entry.cropBoundsNx = res.result.cropBoundsNx;
        }
        if (cmdObj.tool === "apps" && Array.isArray(res.result?.apps)) entry.apps = res.result.apps.map((a) => a.name);
        if (cmdObj.tool === "windows" && Array.isArray(res.result?.windows)) entry.windows = res.result.windows.slice(0, 10).map((w) => `${w.ownerName}: ${w.title}`);
        batchResults.push(entry);
        scheduleBatchReply();
      }
    } else {
      runBtn.disabled = false;
      runBtn.textContent = "Retry";
      runBtn.className = "ap-fail";
      const errMsg = String(res.error || "failed").replace(/^Error:\s*/i, "");
      card.querySelector(".ap-action-code").textContent = `Error: ${errMsg}`;
      updateDockStatus(errMsg.toLowerCase().includes("paused") ? "Paused — Resume" : errMsg.slice(0, 24), false, true);
    }
  }

  function attachCard(el, cmdObj, isInitialLoad) {
    processed.add(el);
    const container = el.closest("pre") || el;
    const anchor = container.parentElement?.classList?.contains("code-block") ? container.parentElement : container;
    const card = document.createElement("div");
    card.className = "ap-action-card";
    card.innerHTML = `
      <div class="ap-action-meta">
        <span class="ap-action-label">LumenDesk · ${cmdObj.tool}</span>
        <span class="ap-action-code"></span>
      </div>
      <div class="ap-action-btns">
        <button class="ap-run-btn">${isInitialLoad ? "Replay" : "Run"}</button>
        <button class="ap-skip-btn">Skip</button>
      </div>
    `;
    card.querySelector(".ap-action-code").textContent = JSON.stringify(cmdObj);
    anchor.insertAdjacentElement("afterend", card);
    const runBtn = card.querySelector(".ap-run-btn");
    card.querySelector(".ap-skip-btn").onclick = () => card.remove();
    runBtn.onclick = () => runCommandCard(cmdObj, runBtn, card);
    if (!isInitialLoad && cfg.autoRun) runCommandCard(cmdObj, runBtn, card);
  }

  function scanCodeBlocks(isInitialLoad = false) {
    for (const el of document.querySelectorAll("pre code, pre")) {
      if (el.tagName === "PRE" && el.querySelector("code")) continue;
      if (processed.has(el)) continue;
      const cmdObj = tryParseAuraBlock(el);
      if (!cmdObj) continue;
      if (isInitialLoad) {
        attachCard(el, cmdObj, true);
      } else {
        if (pendingTimers.has(el)) clearTimeout(pendingTimers.get(el));
        pendingTimers.set(el, setTimeout(() => {
          pendingTimers.delete(el);
          if (!processed.has(el)) {
            const finalObj = tryParseAuraBlock(el);
            if (finalObj) attachCard(el, finalObj, false);
          }
        }, 160));
      }
    }
  }

  function computeWatchDiffPct(base64Jpeg) {
    return new Promise((resolve) => {
      const img = new Image();
      img.onload = () => {
        try {
          const w = 32, h = 18;
          const canvas = document.createElement("canvas");
          canvas.width = w; canvas.height = h;
          const ctx = canvas.getContext("2d", { willReadFrequently: true });
          ctx.drawImage(img, 0, 0, w, h);
          const data = ctx.getImageData(0, 0, w, h).data;
          const luma = new Uint8Array(w * h);
          for (let i = 0, p = 0; i < luma.length; i++, p += 4) luma[i] = (data[p] * 77 + data[p + 1] * 150 + data[p + 2] * 29) >> 8;
          if (!prevWatchLuma || prevWatchLuma.length !== luma.length) { prevWatchLuma = luma; resolve(0); return; }
          let sum = 0;
          for (let i = 0; i < luma.length; i++) sum += Math.abs(luma[i] - prevWatchLuma[i]);
          prevWatchLuma = luma;
          resolve(Math.round(((sum / luma.length) / 255) * 1000) / 10);
        } catch (_) { resolve(0); }
      };
      img.onerror = () => resolve(0);
      img.src = `data:image/jpeg;base64,${base64Jpeg}`;
    });
  }

  function syncWatchLoop() {
    if (watchTimer) { clearInterval(watchTimer); watchTimer = null; }
    if (!cfg.watchLive || contextDead) return;
    prevWatchLuma = null;
    watchTimer = setInterval(async () => {
      if (!cfg.watchLive || watchBusy || contextDead) return;
      const now = Date.now();
      if (now - lastWatchSentAt < 6000) return;
      watchBusy = true;
      const useGrid = cfg.precisionGrid !== false;
      const res = await send({ type: "LIVE_FRAME", maxWidth: 1024, quality: 0.65, grid: useGrid });
      watchBusy = false;
      if (!res.ok || !res.result?.imageBase64) return;
      const diff = Number(res.frameDiffPct || 0) || await computeWatchDiffPct(res.result.imageBase64);
      if (diff >= Number(cfg.watchThreshold || 8)) {
        if (getChatDraftText().length > 0) { updateDockStatus(`Motion Δ${diff}% (draft kept)`, true); return; }
        lastWatchSentAt = now;
        attachImageToChat(res.result.imageBase64, useGrid ? "lumendesk-grid.jpg" : "lumendesk-live.jpg");
        insertTextIntoChat(`LumenDesk Watch frame (motion Δ${diff}%, grid=${useGrid ? "10x10 A-J/1-10" : "off"}). What changed or what should we do next?`, false);
        updateDockStatus(`Motion Δ${diff}% queued`, true);
      }
    }, 2200);
  }

  async function init() {
    const res = await send({ type: "GET_CONFIG" });
    if (res.ok) { cfg = res.config; toolPrompt = res.prompt || ""; }
    if (cfg.enabledSites && cfg.enabledSites[HOST] === false) return;
    createDock();
    syncWatchLoop();
    scanCodeBlocks(true);
    let scanTimer = null;
    new MutationObserver(() => {
      if (scanTimer || contextDead) return;
      scanTimer = setTimeout(() => { scanTimer = null; scanCodeBlocks(false); }, 130);
    }).observe(document.body, { childList: true, subtree: true, characterData: true });
    setInterval(refreshHealth, 4500);
  }

  window.addEventListener("keydown", (e) => {
    if (e.altKey && e.key.toLowerCase() === "a") { e.preventDefault(); if (toolPrompt) insertTextIntoChat(toolPrompt, false); }
    if (e.altKey && e.key.toLowerCase() === "l") { e.preventDefault(); toggleLivePanel(); }
  });

  chrome.storage.onChanged.addListener((changes, area) => {
    const nextVal = changes.lumendeskConfig?.newValue || changes.aurapilotConfig?.newValue;
    if (area === "local" && nextVal) {
      cfg = nextVal;
      const g = dockEl?.querySelector("#ap-grid");
      if (g) { g.textContent = cfg.precisionGrid !== false ? "Grid ON" : "Grid"; g.className = cfg.precisionGrid !== false ? "ap-auto-on" : ""; }
      const a = dockEl?.querySelector("#ap-auto");
      if (a) { a.textContent = cfg.autoRun ? "Auto ON" : "Ask"; a.className = cfg.autoRun ? "ap-auto-on" : ""; }
      const w = dockEl?.querySelector("#ap-watch");
      if (w) { w.textContent = cfg.watchLive ? "Watch ON" : "Watch"; w.className = cfg.watchLive ? "ap-auto-on" : ""; }
      syncWatchLoop();
      refreshHealth();
    }
  });

  init();
})();

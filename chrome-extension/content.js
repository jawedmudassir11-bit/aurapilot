// AuraPilot Bridge v1.1.0 — Universal AI Web Content Script
// Fixes: skips auto-running old chat history on page reload, waits for streaming JSON to settle,
// shows clear pairing status on dock, and executes new blocks sequentially via background FIFO queue.

(() => {
  const HOST = location.hostname;
  const processed = new WeakSet();
  const pendingTimers = new WeakMap();
  let cfg = { autoRun: false, autoSendResult: false, showDock: true, enabledSites: {} };
  let toolPrompt = "";
  let dockEl = null;

  function send(msg) {
    return new Promise((resolve) => {
      try {
        chrome.runtime.sendMessage(msg, (res) => resolve(res || { ok: false, error: "No response" }));
      } catch (e) {
        resolve({ ok: false, error: String(e) });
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
      }, 120);
    }
    return true;
  }

  function attachImageToChat(base64Jpeg) {
    const byteStr = atob(base64Jpeg);
    const arr = new Uint8Array(byteStr.length);
    for (let i = 0; i < byteStr.length; i++) arr[i] = byteStr.charCodeAt(i);
    const file = new File([arr], "aurapilot-screen.jpg", { type: "image/jpeg" });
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
      <span class="ap-title">AuraPilot</span>
      <button id="ap-tools" title="Paste AuraPilot tool instructions into chat (Alt+A)">Tools</button>
      <button id="ap-snap" title="Attach live screenshot into chat">Snap</button>
      <button id="ap-auto" title="Auto-execute new AI action blocks">Ask</button>
      <button id="ap-stop" class="ap-stop" title="Emergency Stop (⌃⌥⌘⎋)">Stop</button>
    `;
    document.body.appendChild(dockEl);

    dockEl.querySelector("#ap-tools").onclick = async () => {
      if (!toolPrompt) {
        const res = await send({ type: "GET_PROMPT" });
        toolPrompt = res.prompt || "";
      }
      if (insertTextIntoChat(toolPrompt, false)) {
        updateDockStatus("Tools pasted — hit Send!", true);
      }
    };

    dockEl.querySelector("#ap-snap").onclick = async () => {
      updateDockStatus("Capturing…", true);
      const res = await send({ type: "EXECUTE", command: { tool: "screenshot", maxWidth: 1280, quality: 0.72 } });
      if (!res.ok) {
        updateDockStatus(res.error?.includes("Token") ? "Paste token in popup!" : "Snap failed", false, true);
        return;
      }
      const attached = attachImageToChat(res.result.imageBase64);
      updateDockStatus(attached ? `Snap attached (${res.latencyMs}ms)` : "Snap captured", true);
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

    dockEl.querySelector("#ap-stop").onclick = async () => {
      await send({ type: "EMERGENCY_STOP" });
      updateDockStatus("STOPPED", false, true);
    };

    refreshHealth();
  }

  function updateDockStatus(text, ok = true, isErr = false) {
    if (!dockEl) return;
    const dot = dockEl.querySelector("#ap-dot");
    const title = dockEl.querySelector(".ap-title");
    dot.className = "ap-dot" + (isErr ? " err" : (ok ? " on" : ""));
    title.textContent = `AuraPilot · ${text}`;
    setTimeout(() => {
      if (title && title.textContent === `AuraPilot · ${text}`) {
        title.textContent = "AuraPilot";
        refreshHealth();
      }
    }, 3500);
  }

  async function refreshHealth() {
    const res = await send({ type: "HEALTH" });
    if (!dockEl) return;
    const dot = dockEl.querySelector("#ap-dot");
    const title = dockEl.querySelector(".ap-title");
    if (res.ok && res.status?.ok) {
      dot.className = "ap-dot on";
      if (title.textContent.includes("Paste token") || title.textContent.includes("Offline")) {
        title.textContent = "AuraPilot";
      }
    } else if (res.ok && !res.hasToken) {
      dot.className = "ap-dot err";
      title.textContent = "AuraPilot · Paste token";
    } else {
      dot.className = "ap-dot err";
      title.textContent = "AuraPilot · Offline";
    }
  }

  function tryParseAuraBlock(el) {
    const cls = (el.className || "").toString().toLowerCase();
    const text = (el.textContent || "").trim();
    if (!text.startsWith("{") || !text.endsWith("}")) return null;

    const looksTagged = cls.includes("aurapilot") ||
      (el.closest("pre")?.previousElementSibling?.textContent || "").toLowerCase().includes("aurapilot") ||
      (el.parentElement?.parentElement?.textContent || "").toLowerCase().slice(0, 80).includes("aurapilot") ||
      text.includes('"tool"');
    if (!looksTagged) return null;

    try {
      const obj = JSON.parse(text);
      if (obj && typeof obj.tool === "string") return obj;
    } catch (_) {
      return null;
    }
    return null;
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
      if (cfg.autoSendResult && cmdObj.tool !== "screenshot") {
        const clean = { ok: true, tool: cmdObj.tool, latencyMs: res.latencyMs, detail: res.result?.detail || res.result?.action || "ok" };
        insertTextIntoChat(`AuraPilot result: ${JSON.stringify(clean)}`, true);
      } else if (cfg.autoSendResult && cmdObj.tool === "screenshot" && res.result?.imageBase64) {
        attachImageToChat(res.result.imageBase64);
        insertTextIntoChat(`AuraPilot screenshot (${res.result.imageWidth}x${res.result.imageHeight}, diff ${res.result.frameDiffPct}%)`, true);
      }
    } else {
      runBtn.disabled = false;
      runBtn.textContent = "Retry";
      runBtn.className = "ap-fail";
      card.querySelector(".ap-action-code").textContent = `Error: ${res.error}`;
      updateDockStatus(res.error?.includes("Token") ? "Paste token in popup!" : "Error", false, true);
    }
  }

  function attachCard(el, cmdObj, isInitialLoad) {
    processed.add(el);
    const container = el.closest("pre") || el;
    // Also check if Gemini wrapped <pre> inside a code-block div
    const anchor = container.parentElement?.classList?.contains("code-block") ? container.parentElement : container;

    const card = document.createElement("div");
    card.className = "ap-action-card";
    card.innerHTML = `
      <div class="ap-action-meta">
        <span class="ap-action-label">AuraPilot Action · ${cmdObj.tool}</span>
        <span class="ap-action-code"></span>
      </div>
      <div class="ap-action-btns">
        <button class="ap-run-btn">${isInitialLoad ? "▶ Replay" : "▶ Run"}</button>
        <button class="ap-skip-btn" style="opacity:0.75;">Skip</button>
      </div>
    `;
    card.querySelector(".ap-action-code").textContent = JSON.stringify(cmdObj);
    anchor.insertAdjacentElement("afterend", card);

    const runBtn = card.querySelector(".ap-run-btn");
    const skipBtn = card.querySelector(".ap-skip-btn");
    runBtn.onclick = () => runCommandCard(cmdObj, runBtn, card);
    skipBtn.onclick = () => card.remove();

    // Only auto-execute brand-new AI messages (NEVER replay old chat history on page refresh!)
    if (!isInitialLoad && cfg.autoRun) {
      runCommandCard(cmdObj, runBtn, card);
    }
  }

  function scanCodeBlocks(isInitialLoad = false) {
    const blocks = document.querySelectorAll("pre code, pre");
    for (const el of blocks) {
      if (el.tagName === "PRE" && el.querySelector("code")) continue;
      if (processed.has(el)) continue;

      const cmdObj = tryParseAuraBlock(el);
      if (!cmdObj) continue;

      if (isInitialLoad) {
        attachCard(el, cmdObj, true);
      } else {
        // Wait 180ms for streaming JSON to finish cleanly before creating/running card
        if (pendingTimers.has(el)) clearTimeout(pendingTimers.get(el));
        pendingTimers.set(el, setTimeout(() => {
          pendingTimers.delete(el);
          if (!processed.has(el)) {
            const finalObj = tryParseAuraBlock(el);
            if (finalObj) attachCard(el, finalObj, false);
          }
        }, 180));
      }
    }
  }

  async function init() {
    const res = await send({ type: "GET_CONFIG" });
    if (res.ok) {
      cfg = res.config;
      toolPrompt = res.prompt || "";
    }
    if (cfg.enabledSites && cfg.enabledSites[HOST] === false) return;

    createDock();
    // Mark all pre-existing history blocks as Replay-only so refreshing never re-triggers old actions!
    scanCodeBlocks(true);

    let scanTimer = null;
    const observer = new MutationObserver(() => {
      if (scanTimer) return;
      scanTimer = setTimeout(() => {
        scanTimer = null;
        scanCodeBlocks(false);
      }, 140);
    });
    observer.observe(document.body, { childList: true, subtree: true, characterData: true });
    setInterval(refreshHealth, 4000);
  }

  window.addEventListener("keydown", (e) => {
    if (e.altKey && e.key.toLowerCase() === "a") {
      e.preventDefault();
      if (toolPrompt) insertTextIntoChat(toolPrompt, false);
    }
  });

  // Sync live config changes (e.g. saving token in popup updates dock dot instantly!)
  chrome.storage.onChanged.addListener((changes, area) => {
    if (area === "local" && changes.aurapilotConfig?.newValue) {
      cfg = changes.aurapilotConfig.newValue;
      const autoBtn = dockEl?.querySelector("#ap-auto");
      if (autoBtn) {
        autoBtn.textContent = cfg.autoRun ? "Auto ON" : "Ask";
        autoBtn.className = cfg.autoRun ? "ap-auto-on" : "";
      }
      refreshHealth();
    }
  });

  init();
})();

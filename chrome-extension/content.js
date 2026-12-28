// AuraPilot Bridge — Universal AI Web Content Script
// Supports Gemini, Google AI Studio, ChatGPT, Claude, Grok, DeepSeek, and Perplexity.

(() => {
  const HOST = location.hostname;
  const processed = new WeakSet();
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
      'textarea#prompt-textarea',                 // ChatGPT
      'div#prompt-textarea[contenteditable]',     // ChatGPT new
      'rich-textarea div[contenteditable="true"]', // Gemini
      'div.ql-editor[contenteditable="true"]',    // Gemini alt
      'div[contenteditable="true"][data-testid]', // Claude
      'div.ProseMirror[contenteditable="true"]',  // Claude / generic
      'textarea[placeholder*="Ask"]',             // DeepSeek / Perplexity / Grok
      'textarea[placeholder*="Message"]',         // Generic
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
      updateDockStatus("Copied to clipboard (click chat box)", false);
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
      <button id="ap-tools" title="Inject AuraPilot tool prompt into chat">Tools</button>
      <button id="ap-snap" title="Attach live screenshot to chat">Snap</button>
      <button id="ap-auto" title="Toggle Auto-Run for AI tool blocks">Ask</button>
      <button id="ap-stop" class="ap-stop" title="Emergency Stop (⌃⌥⌘⎋)">Stop</button>
    `;
    document.body.appendChild(dockEl);

    dockEl.querySelector("#ap-tools").onclick = async () => {
      if (!toolPrompt) {
        const res = await send({ type: "GET_PROMPT" });
        toolPrompt = res.prompt || "";
      }
      const ok = insertTextIntoChat(toolPrompt, false);
      if (ok) updateDockStatus("Tools pasted — press Send!", true);
    };

    dockEl.querySelector("#ap-snap").onclick = async () => {
      updateDockStatus("Capturing…", true);
      const res = await send({ type: "EXECUTE", command: { tool: "screenshot", maxWidth: 1024, quality: 0.72 } });
      if (!res.ok) {
        updateDockStatus("Err: " + (res.error || "failed").slice(0, 26), false, true);
        return;
      }
      const attached = attachImageToChat(res.result.imageBase64);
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
      if (title && title.textContent.includes(text)) title.textContent = "AuraPilot";
    }, 3000);
  }

  async function refreshHealth() {
    const res = await send({ type: "HEALTH" });
    if (!dockEl) return;
    const dot = dockEl.querySelector("#ap-dot");
    dot.className = "ap-dot" + (res.ok && res.status?.ok ? " on" : " err");
  }

  function tryParseAuraBlock(el) {
    const cls = (el.className || "").toString().toLowerCase();
    const text = (el.textContent || "").trim();
    if (!text.startsWith("{") || !text.endsWith("}")) return null;

    const looksTagged = cls.includes("aurapilot") ||
      (el.parentElement?.textContent || "").toLowerCase().includes("aurapilot") ||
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
      updateDockStatus("Error", false, true);
    }
  }

  function scanCodeBlocks() {
    const blocks = document.querySelectorAll("pre code, pre");
    for (const el of blocks) {
      if (el.tagName === "PRE" && el.querySelector("code")) continue;
      if (processed.has(el)) continue;

      const cmdObj = tryParseAuraBlock(el);
      if (!cmdObj) continue;

      processed.add(el);
      const container = el.closest("pre") || el;
      const card = document.createElement("div");
      card.className = "ap-action-card";
      card.innerHTML = `
        <div class="ap-action-meta">
          <span class="ap-action-label">AuraPilot Action · ${cmdObj.tool}</span>
          <span class="ap-action-code"></span>
        </div>
        <div class="ap-action-btns">
          <button class="ap-run-btn">▶ Run</button>
          <button class="ap-skip-btn" style="opacity:0.75;">Skip</button>
        </div>
      `;
      card.querySelector(".ap-action-code").textContent = JSON.stringify(cmdObj);
      container.insertAdjacentElement("afterend", card);

      const runBtn = card.querySelector(".ap-run-btn");
      const skipBtn = card.querySelector(".ap-skip-btn");
      runBtn.onclick = () => runCommandCard(cmdObj, runBtn, card);
      skipBtn.onclick = () => card.remove();

      if (cfg.autoRun) {
        runCommandCard(cmdObj, runBtn, card);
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
    scanCodeBlocks();

    let scanTimer = null;
    const observer = new MutationObserver(() => {
      if (scanTimer) return;
      scanTimer = setTimeout(() => {
        scanTimer = null;
        scanCodeBlocks();
      }, 120);
    });
    observer.observe(document.body, { childList: true, subtree: true, characterData: true });
    setInterval(refreshHealth, 8000);
  }

  // Hotkey: Alt+A injects AuraPilot Tool Prompt into the active AI chat
  window.addEventListener("keydown", (e) => {
    if (e.altKey && e.key.toLowerCase() === "a") {
      e.preventDefault();
      if (toolPrompt) insertTextIntoChat(toolPrompt, false);
    }
  });

  init();
})();

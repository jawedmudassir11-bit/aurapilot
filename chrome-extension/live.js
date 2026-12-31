// LumenDesk Stream — Optional Real-Time Gemini Live 1 (v1beta BidiGenerateContent) Console
// Streams continuous ScreenCaptureKit JPEG frames + live 16kHz PCM mic audio + 24kHz PCM voice
// playback + direct real-time LumenDesk macOS/Windows function calling (zero chat screenshot spam!).

const SYSTEM_INSTRUCTION = `You are LumenDesk Live 7.1 Dual-Brain — a real-time voice and screen-control assistant with DIRECT desktop control, Direct Minecraft Datapack/RCON Bridge, OS Set-of-Mark #IDs, Closed-Loop Verify Clicks, a paired Frontier Reasoning Brain (\`deep_think_plan\`), and 1,350 real modular tools across 45 packs.
- CRITICAL: NEVER say "I can't move your mouse", "I can't see your screen", or "I can't control Excel/Minecraft" — ALWAYS call the matching tool immediately!
- **MANDATORY 5-LAYER PIXEL-PERFECT TARGETING (follow in exact order!):**
  1. **OS Set-of-Mark (\`#1..#48\`):** Call \`get_som_marks\` first on apps/menus/dialogs, then \`click_mark(id)\` for **0-pixel-error exact OS button centers**!
  2. **Closed-Loop \`smart_click\`:** For any element query or coordinate, call \`smart_click(query or nx,ny)\`. It automatically measures before/after pixel \`changedPct\`: if \`uiChanged: false\`, it attaches a **3× 560×560 zoomed reticle crop** so you fix your click immediately on the next step!
  3. **Dual-Brain Reasoning (\`deep_think_plan\`):** Whenever a task is complex — **Excel formulas/pivots/dashboards, Minecraft survival/crafting/redstone, Word/PPT layouts, tiny unlabeled icons, or after a missed click** — call \`deep_think_plan(goal)\` FIRST so the smarter Planner model inspects the **1600px grid + #ID frame** and hands you exact verified steps!
  4. **Zoom-Crop (\`zoom_crop\`):** Use a 3× magnified reticle crop before clicking tiny targets.
  5. **Verify:** Check the magenta crosshair verify image after every click.
- **Keep spoken replies concise, confident, and direct.** Use \`reflex\` for instant <10ms actions.`;

const EXCEL_PRO_INSTRUCTION = `
EXCEL PRO MODE ENABLED:
- **NEVER eyeball cells blindly!** For bulk reads, cleaning, deduplication, pivots, KPI cards, charts, outlier checks, reconciliation, and formula generation, call \`run_pack_tool\` with the **50 \`xl_*\` Excel tools** (e.g. \`xl_inspect_used_range\`, \`xl_build_xlookup\`, \`xl_build_sumifs_countifs\`, \`xl_create_pivot_summary\`, \`xl_audit_errors\`, \`xl_build_kpi_summary_card\`).
- For LIVE open Excel windows: jump directly to exact cells with **Name Box / \`Ctrl+G\` (or \`F5\`)**, type exact cell address (e.g. \`D12\`), hit \`return\`, enter the formula cleanly, and hit \`return\`. Call \`deep_think_plan\` to design multi-column formulas or dashboards before editing!`;

const OFFICE_PRO_INSTRUCTION = `
WORD & POWERPOINT PRO MODE ENABLED:
- Use \`word_*\` (20 tools) for structured \`.docx\` outlines, tables, headings, readability checks, and find/replace previews.
- Use \`ppt_*\` (25 tools) for \`.pptx\` slide decks, speaker notes, WCAG contrast audits (\`ppt_check_slide_contrast\`), word density audits (\`ppt_check_word_density\`), and timed rehearsal scripts. Always call \`deep_think_plan\` first to outline persuasive multi-slide decks!`;

const MINECRAFT_PRO_INSTRUCTION = `
MINECRAFT PRO MODE ENABLED (Ultimate Player's Guide + Controls Chart + Direct File/RCON Integration · Fair-Play):
- **FASTEST PATH — Direct In-Minecraft Integration (NO slow clicking/chat typing!):**
  - Call \`mc_list_worlds()\` to find installed Java worlds and check whether \`lumendesk_mc_pack\` is installed.
  - Call \`mc_install_datapack(world)\` to drop real \`1.20\` + \`1.21+\` functions straight into \`saves/<world>/datapacks/\` — then ask the player to run \`/reload\` once for instant \`/function lumendesk:starter_kit\`, \`safe_shelter\`, \`mine_base\`, \`day_clear\`, \`night_vision\`, \`nether_prep\`, \`boss_prep\`, and \`heal_feed\`!
  - On a local singleplayer/private server with \`enable-rcon=true\`, call \`mc_rcon_cmd(command)\` for **<5ms direct TCP execution** (zero chat spam, zero mis-clicks!).
- **Manual Slash Command Fallback (only when RCON isn't set up, NO Escape first!):** Press \`/\` directly via \`press_key("/")\`, wait briefly, then \`type_text\` the command (without a second leading \`/\`) and \`press_key("return")\`.
  - \`fill ~-4 ~ ~-4 ~4 ~4 ~4 spruce_planks hollow\` · \`setblock ~ ~ ~2 oak_door\` · \`tp @s <x> <y> <z>\` · \`time set day\` · \`weather clear\` · \`give @s <item> <count>\` · \`effect give @s night_vision 600 0 true\`.
- **Guide Knowledge (*Ultimate Player's Guide 3rd Ed. [note: covers v1.8]* paired with modern \`1.18–1.21\` worldgen):**
  - **HUD & Info:** \`F1\` Hide UI, \`F3\` GPS coords/biome/facing/light level, \`F3+H\` item durability tooltips, \`F5\` toggle camera angle.
  - **Armor & Hunger:** 10 full armor icons = **80%** damage reduction. Hunger **18+** (9 shanks) regenerates ½ heart / 4s; **<6** (3 shanks) disables sprint! Milk cures food poisoning. Cake gives **0 saturation** (emergency only); Cooked Beef/Porkchop are top everyday food.
  - **Tool Durability:** **Gold 33 · Wood 60 · Stone 132 · Iron 251 · Diamond 1,562**. Combine two worn identical tools in crafting grid/anvil to repair!
  - **Storage:** Chest **27** slots, Double Chest **54**, Ender Chest **27** personal slots (\`8\` Obsidian + \`1\` Eye of Ender).
  - **Mobs & Survival:** Creeper has a **1.5s** fuse (back **3+ blocks** to reset); Spiders climb flat 2-high walls (add a **1-block overhang lip**!); mobs detect players within **16 blocks**; Pillar Jump = look straight down, hold \`Space\` + spam RMB; ALWAYS hold \`Shift\` on edges so you never fall.
  - **First-Night Priority:** Logs → planks → crafting table → wood pickaxe → 3+ cobble → stone tools + furnace → coal/charcoal torches → enclosed spider-proof shelter + bed. Keep **shield in offhand (\`F\`)**, crit-hit while falling after jumping, carry **water bucket** for MLG fall saves & lava.
  - **Modern \`1.18–1.21\` Ore Y-Levels** *(replaces old v1.8 \`Y=11\` diamond!)*: **Coal \`Y=95\` · Copper \`Y=48\` · Iron \`Y=16\` · Gold \`Y=-16\` · Redstone/Diamond \`Y=-59\` · Ancient Debris (Nether) \`Y=15\`**. Never dig straight down!
- **Official Keyboard, Mouse & Trackpad Controls Chart:**
  - \`ESC\` Pause · \`F1\` Hide UI · \`F5\` Camera · \`1–9\` Hotbar · \`Q\` Drop · \`E\` Inventory · \`T\` Chat · \`/\` Commands · \`W/A/S/D\` Move · \`Space\` Jump / Double-tap Fly / Hold Fly Up · \`Shift\` Crouch / Fly Down.
  - **Mouse:** LMB Mine/Attack · RMB Use/Place · Scroll Hotbar · Move Mouse Look. **Trackpad:** Mac/Chromebook **two-finger click = RMB** · Windows **bottom-right click = RMB**.
  - Use \`game_key_hold\` / \`game_mouse_rel\` / \`game_rapid_click\`, and ALWAYS call \`game_release_all\` before opening menus!`;

function getActiveSystemInstruction() {
  const mode = $("domainModeSel")?.value || "precision";
  let extra = "";
  if ($("mcProChk")?.checked || mode === "minecraft") extra += "\n" + MINECRAFT_PRO_INSTRUCTION;
  if (mode === "excel") extra += "\n" + EXCEL_PRO_INSTRUCTION;
  if (mode === "office") extra += "\n" + OFFICE_PRO_INSTRUCTION;
  if (mode === "chess" || (document.getElementById("chessModal")?.style.display === "flex")) {
    extra += "\n" + (window.LumenChess?.FIDE_LAWS_KNOWLEDGE || "") +
      "\nCHESS ARENA RULES: Play inside the built-in FIDE Chess Arena using `chess_state`, `chess_play_move`, and `chess_best_move` (NEVER invent illegal moves, NEVER cheat on external multiplayer sites). Cite FIDE Laws clearly when coaching!";
  }
  return SYSTEM_INSTRUCTION + extra;
}

const TOOL_DECLARATIONS = [
  {
    name: "reflex",
    description: "Instant <10ms local Mac command router (e.g. walk, stop walking, sprint, jump, mine, place, copy, paste, undo, redo, save, new tab, close tab, scroll down, scroll up, open Safari, focus Notes, aura on, aura off, purple theme, blue theme).",
    parameters: {
      type: "OBJECT",
      properties: { command: { type: "STRING", description: "Short natural-language action command." } },
      required: ["command"]
    }
  },
  {
    name: "move_circle",
    description: "Smoothly move the mouse cursor in a visible circle on the user's desktop (great for cursor demos/tests).",
    parameters: {
      type: "OBJECT",
      properties: {
        radius: { type: "NUMBER", description: "Circle radius as fraction of screen width (default 0.12)." },
        loops: { type: "INTEGER", description: "Number of circles (default 1)." },
        center_nx: { type: "NUMBER", description: "Center horizontal coord 0..1 (default 0.5)." },
        center_ny: { type: "NUMBER", description: "Center vertical coord 0..1 (default 0.5)." }
      }
    }
  },
  {
    name: "zoom_crop",
    description: "Precision Look-Verify-Click tool: captures a 3x magnified reticle crop centered around (nx, ny) so you can verify exact button/icon alignment before clicking!",
    parameters: {
      type: "OBJECT",
      properties: {
        nx: { type: "NUMBER", description: "Target horizontal normalized coordinate 0..1." },
        ny: { type: "NUMBER", description: "Target vertical normalized coordinate 0..1." },
        cropFraction: { type: "NUMBER", description: "Fraction of screen width to zoom (default 0.22)." }
      },
      required: ["nx", "ny"]
    }
  },
  {
    name: "click",
    description: "Click precisely on the live desktop screen using nx/ny (0..1) OR gridCell ('A1'..'J10'). Call zoom_crop first for small targets!",
    parameters: {
      type: "OBJECT",
      properties: {
        nx: { type: "NUMBER", description: "Horizontal normalized position 0..1." },
        ny: { type: "NUMBER", description: "Vertical normalized position 0..1." },
        gridCell: { type: "STRING", description: "Optional 10x10 grid cell label like E5." },
        button: { type: "STRING", description: "left or right (default left)." },
        clicks: { type: "INTEGER", description: "1 for single click, 2 for double click." }
      }
    }
  },
  {
    name: "move",
    description: "Move the mouse cursor smoothly to normalized coordinates (0..1).",
    parameters: {
      type: "OBJECT",
      properties: {
        nx: { type: "NUMBER" },
        ny: { type: "NUMBER" },
        duration: { type: "NUMBER" }
      },
      required: ["nx", "ny"]
    }
  },
  {
    name: "drag",
    description: "Drag mouse from (from_nx, from_ny) to (to_nx, to_ny) in normalized coords 0..1.",
    parameters: {
      type: "OBJECT",
      properties: {
        from_nx: { type: "NUMBER" },
        from_ny: { type: "NUMBER" },
        to_nx: { type: "NUMBER" },
        to_ny: { type: "NUMBER" },
        duration: { type: "NUMBER" }
      },
      required: ["from_nx", "from_ny", "to_nx", "to_ny"]
    }
  },
  {
    name: "scroll",
    description: "Scroll wheel delta (negative dy scrolls down, positive dy scrolls up).",
    parameters: {
      type: "OBJECT",
      properties: {
        dx: { type: "INTEGER" },
        dy: { type: "INTEGER" }
      },
      required: ["dy"]
    }
  },
  {
    name: "type_text",
    description: "Type text into the currently focused app on the Mac.",
    parameters: {
      type: "OBJECT",
      properties: {
        text: { type: "STRING" },
        delayMs: { type: "INTEGER" }
      },
      required: ["text"]
    }
  },
  {
    name: "press_key",
    description: "Press a key with optional modifiers (cmd, shift, opt, ctrl). Examples: return, escape, space, tab, w, c, v, z.",
    parameters: {
      type: "OBJECT",
      properties: {
        key: { type: "STRING" },
        modifiers: { type: "ARRAY", items: { type: "STRING" } }
      },
      required: ["key"]
    }
  },
  {
    name: "open_app",
    description: "Launch or focus any macOS app by name (e.g. Safari, Notes, Journal, Finder, Terminal).",
    parameters: {
      type: "OBJECT",
      properties: { name: { type: "STRING" } },
      required: ["name"]
    }
  },
  {
    name: "app_action",
    description: "Control an app: launch, focus, hide, quit, or open_url.",
    parameters: {
      type: "OBJECT",
      properties: {
        action: { type: "STRING" },
        target: { type: "STRING" }
      },
      required: ["action", "target"]
    }
  },
  {
    name: "active_app",
    description: "Get the currently focused macOS application.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "list_apps",
    description: "List currently running macOS applications.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "game_key_hold",
    description: "Hold a raw key down for durationMs milliseconds for games.",
    parameters: {
      type: "OBJECT",
      properties: {
        key: { type: "STRING" },
        durationMs: { type: "INTEGER" }
      },
      required: ["key", "durationMs"]
    }
  },
  {
    name: "game_mouse_rel",
    description: "Move camera/mouse relatively in a game by (dx, dy).",
    parameters: {
      type: "OBJECT",
      properties: {
        dx: { type: "NUMBER" },
        dy: { type: "NUMBER" },
        steps: { type: "INTEGER" },
        durationMs: { type: "INTEGER" }
      },
      required: ["dx", "dy"]
    }
  },
  {
    name: "game_rapid_click",
    description: "Perform rapid mouse clicks for games.",
    parameters: {
      type: "OBJECT",
      properties: {
        count: { type: "INTEGER" },
        intervalMs: { type: "INTEGER" }
      },
      required: ["count"]
    }
  },
  {
    name: "game_release_all",
    description: "Immediately release all held Game Mode keys.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "set_glow",
    description: "Turn the LumenDesk curved border ring on/off or change themeID (lumen_blue, liquid_blue, frost_white, soft_indigo, sage_mint, warm_amber, muted_rose).",
    parameters: {
      type: "OBJECT",
      properties: {
        on: { type: "BOOLEAN" },
        themeID: { type: "STRING" }
      },
      required: ["on"]
    }
  },
  {
    name: "ui_tree",
    description: "Read the foreground app's OS UI element tree (element IDs, labels, classes, exact normalized centers nx/ny). Hard-blocked on banking/UPI windows!",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "click_element",
    description: "Click a UI element directly by ID or label from ui_tree (exact pixel center, no visual guessing!).",
    parameters: {
      type: "OBJECT",
      properties: {
        id: { type: "INTEGER" },
        query: { type: "STRING" }
      }
    }
  },
  {
    name: "window_action",
    description: "Manage foreground window programmatically: minimize, maximize, restore, snap_left, snap_right, move_resize, close.",
    parameters: {
      type: "OBJECT",
      properties: {
        action: { type: "STRING" },
        x: { type: "INTEGER" },
        y: { type: "INTEGER" },
        width: { type: "INTEGER" },
        height: { type: "INTEGER" }
      },
      required: ["action"]
    }
  },
  {
    name: "system_info",
    description: "Read OS version, Python version, free disk GB, available RAM MB, uptime, and foreground window title.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "system_volume",
    description: "Adjust system volume directly: up, down, or mute.",
    parameters: {
      type: "OBJECT",
      properties: {
        action: { type: "STRING" },
        steps: { type: "INTEGER" }
      },
      required: ["action"]
    }
  },
  {
    name: "fs_list",
    description: "List files inside sandboxed user directories only (Downloads, Desktop, Documents).",
    parameters: { type: "OBJECT", properties: { path: { type: "STRING" } } }
  },
  {
    name: "fs_read",
    description: "Read a text file inside sandboxed user directories only (Downloads, Desktop, Documents).",
    parameters: { type: "OBJECT", properties: { path: { type: "STRING" } }, required: ["path"] }
  },
  {
    name: "fs_write",
    description: "Write a text file (<=200KB) inside sandboxed user directories only (Downloads, Desktop, Documents).",
    parameters: { type: "OBJECT", properties: { path: { type: "STRING" }, content: { type: "STRING" } }, required: ["path", "content"] }
  },
  {
    name: "clipboard_get",
    description: "Read clipboard text.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "clipboard_set",
    description: "Write text to clipboard.",
    parameters: { type: "OBJECT", properties: { text: { type: "STRING" } }, required: ["text"] }
  },
  {
    name: "diagnostics",
    description: "Run LumenDesk self-test diagnostics (port, monitors, capture backend, 20x20 grid, CORS/PNA, Bank Lock).",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "game_burst",
    description: "Execute rapid 18ms-paced game inputs (key_hold, combo, mouse_rel, click, wait) in one turn.",
    parameters: { type: "OBJECT", properties: { steps: { type: "ARRAY", items: { type: "OBJECT" } } }, required: ["steps"] }
  },
  {
    name: "bank_safe",
    description: "Emergency Bank Safe: immediately release held keys, pause control, hide overlays, clear RAM thumbnails & timeline.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "list_tool_packs",
    description: "List all 25 modular tool packs (350 real tools: 100 base, 100 Mac-native, 50 Excel, 30 Minecraft/Gaming, 25 Precision, 25 PowerPoint, 20 Word).",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "run_pack_tool",
    description: "Run any of the 350 modular pack tools by name and JSON args (browser tab tools run via chrome.tabs; others via desktop engine).",
    parameters: { type: "OBJECT", properties: { tool: { type: "STRING" }, args: { type: "OBJECT" } }, required: ["tool"] }
  },
  {
    name: "run_workflow",
    description: "Chain unlimited sequences of any of the 1,350 real pack tools into one multi-step pipeline (supports $prev.field passing & dryRun).",
    parameters: { type: "OBJECT", properties: { steps: { type: "ARRAY", items: { type: "OBJECT" } }, dryRun: { type: "BOOLEAN" } }, required: ["steps"] }
  },
  {
    name: "get_som_marks",
    description: "Read OS Set-of-Mark #1..#48 interactive controls (AXUIElement on macOS, EnumChildWindows on Windows) with exact pixel centers & sends overlaid frame.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "click_mark",
    description: "0-pixel-error exact click on numbered Set-of-Mark element #id from get_som_marks! Auto-verifies pixel changedPct.",
    parameters: { type: "OBJECT", properties: { id: { type: "INTEGER" } }, required: ["id"] }
  },
  {
    name: "smart_click",
    description: "Closed-loop 5-layer click: clicks markId, element query, or (nx,ny), checks before/after pixel changedPct, and auto-returns a 3x 560x560 zoom crop if uiChanged is false!",
    parameters: { type: "OBJECT", properties: { markId: { type: "INTEGER" }, query: { type: "STRING" }, nx: { type: "NUMBER" }, ny: { type: "NUMBER" }, gridCell: { type: "STRING" }, button: { type: "STRING" }, clicks: { type: "INTEGER" } } }
  },
  {
    name: "deep_think_plan",
    description: "Pair with the smarter Frontier Reasoning Brain (gemini-4-carbon / 2.5-pro / 2.5-flash) using a full 1600px grid+SoM screenshot + UI mark table to plan Excel formulas, Minecraft strategies, Word/PPT decks, or pinpoint tricky buttons!",
    parameters: { type: "OBJECT", properties: { goal: { type: "STRING" } }, required: ["goal"] }
  },
  {
    name: "chess_state",
    description: "Read the built-in FIDE Chess Arena position (FEN, turn, legal count, moves, check, result).",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "chess_play_move",
    description: "Play a legal move (UCI like e2e4 or SAN like Nf3, 0-0) in the built-in FIDE Chess Arena — strictly validated by FIDE Laws E.I.01!",
    parameters: { type: "OBJECT", properties: { move: { type: "STRING" } }, required: ["move"] }
  },
  {
    name: "chess_best_move",
    description: "Ask the built-in Master Alpha-Beta + Opening Book Chess Engine for the strongest FIDE-legal move & eval cp.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "mc_list_worlds",
    description: "List installed Minecraft Java worlds and whether the LumenDesk instant datapack (lumendesk_mc_pack) is installed.",
    parameters: { type: "OBJECT", properties: {} }
  },
  {
    name: "mc_install_datapack",
    description: "Install the drop-in lumendesk_mc_pack (1.20 + 1.21+) directly into saves/<world>/datapacks/ for instant /function lumendesk:* commands (zero slow clicking!).",
    parameters: { type: "OBJECT", properties: { world: { type: "STRING" } }, required: ["world"] }
  },
  {
    name: "mc_rcon_cmd",
    description: "Send an instant <5ms TCP command to local Minecraft RCON (127.0.0.1:25575, singleplayer/own server only, password in ~/.lumendesk/mc_rcon.json).",
    parameters: { type: "OBJECT", properties: { command: { type: "STRING" } }, required: ["command"] }
  }
];

const $ = (id) => document.getElementById(id);

let apCfg = { port: 47921, token: "", selectedDisplayId: null };
let ws = null;
let setupReady = false;
let isLive = false;
let isMuted = false;
let glowActive = false;
let isPaused = false;

let previewTimer = null;
let previewBlobUrl = null;
let latestBlob = null;
let latestSource = "snap";
let fpsSamples = [];
let videoTimer = null;
let framesSent = 0;
let lastSentLuma = null;
let lastSentAt = 0;
let forceSendNextFrame = false;

let micStream = null;
let micCtx = null;
let micProc = null;
let playCtx = null;
let nextPlayTime = 0;
let activeSources = [];
let sawFirstAudioChunk = false;

let userBubble = null;
let modelBubble = null;

function setStatus(text, state = "idle") {
  const txt = $("statusText");
  if (txt) txt.textContent = text;
  const orb = $("statusOrb");
  if (orb) orb.className = "orb" + (state === "live" ? " live" : state === "connecting" ? " connecting" : state === "err" ? " err" : "");
}

function addMsg(cls, text) {
  const box = $("transcript");
  const div = document.createElement("div");
  div.className = `msg ${cls}`;
  div.textContent = text;
  box.appendChild(div);
  box.scrollTop = box.scrollHeight;
  return div;
}

function appendBubble(which, text) {
  if (!text) return;
  if (which === "user") {
    if (!userBubble) userBubble = addMsg("user", "");
    userBubble.textContent += text;
  } else {
    if (!modelBubble) modelBubble = addMsg("model", "");
    modelBubble.textContent += text;
  }
  const box = $("transcript");
  box.scrollTop = box.scrollHeight;
}

function resetTurnBubbles() {
  userBubble = null;
  modelBubble = null;
}

function cleanToken(raw) {
  let t = String(raw || "").replace(/[\ufeff\u200b]/g, "").trim().replace(/^["']+|["']+$/g, "").trim();
  if (t.toLowerCase().startsWith("bearer ")) {
    t = t.slice(7).trim().replace(/^["']+|["']+$/g, "").trim();
  }
  return t;
}

function apBase() {
  return `http://127.0.0.1:${Number(apCfg.port) || 47921}`;
}

async function apFetch(method, path, body = null, timeoutMs = 12000) {
  const tok = cleanToken(apCfg.token);
  if (!tok) {
    throw new Error("LumenDesk token missing — open the extension popup, paste token, and click Save.");
  }
  const headers = { Authorization: `Bearer ${tok}` };
  const opts = { method, headers };
  if (body !== null && method === "POST") {
    headers["Content-Type"] = "application/json";
    opts.body = JSON.stringify(body);
  }
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch(apBase() + path, { ...opts, signal: ctrl.signal });
    const json = await res.json().catch(() => ({ ok: false, error: `HTTP ${res.status}` }));
    if (!res.ok) throw new Error(json.error || `HTTP ${res.status}`);
    return json;
  } finally {
    clearTimeout(timer);
  }
}

async function loadInitialConfig() {
  const data = await chrome.storage.local.get(["lumendeskConfig", "aurapilotConfig", "geminiLiveSettings"]);
  apCfg = { port: 47921, token: "", selectedDisplayId: null, ...(data.aurapilotConfig || {}), ...(data.lumendeskConfig || {}) };
  const gl = data.geminiLiveSettings || {};
  if (gl.apiKey) {
    $("apiKeyInput").value = gl.apiKey;
    if ($("quickKeyBar")) $("quickKeyBar").style.display = "none";
  } else if ($("quickKeyBar")) {
    $("quickKeyBar").style.display = "flex";
  }
  if (gl.model) $("modelSel").value = gl.model;
  if (gl.plannerModel && $("plannerModelSel")) $("plannerModelSel").value = gl.plannerModel;
  if (gl.domainMode && $("domainModeSel")) $("domainModeSel").value = gl.domainMode;
  if (gl.modality) $("modalitySel").value = gl.modality;
  if (gl.voice) $("voiceSel").value = gl.voice;
  if (gl.fps) $("fpsSel").value = String(gl.fps);
  if (gl.previewFps && $("previewFpsSel")) $("previewFpsSel").value = String(gl.previewFps);
  if (gl.qual) $("qualSel").value = gl.qual;
  if (typeof gl.rememberKey === "boolean") $("rememberKeyChk").checked = gl.rememberKey;
  if (typeof gl.streamVideo === "boolean") $("videoChk").checked = gl.streamVideo;
  if (typeof gl.streamMic === "boolean") $("micChk").checked = gl.streamMic;
  if (typeof gl.voiceInterrupt === "boolean" && $("voiceInterruptChk")) $("voiceInterruptChk").checked = gl.voiceInterrupt;
  if (typeof gl.allowTools === "boolean") $("toolsChk").checked = gl.allowTools;
  if (typeof gl.minecraftPro === "boolean" && $("mcProChk")) $("mcProChk").checked = gl.minecraftPro;
  if ($("mcBadge")) $("mcBadge").style.display = $("mcProChk")?.checked ? "inline" : "none";

  try {
    const st = await apFetch("GET", "/api/status", null, 4000);
    glowActive = !!st.glowActive;
    isPaused = !!st.paused;
    syncPauseBtn();
    const sel = $("displaySel");
    if (Array.isArray(st.displays) && st.displays.length) {
      sel.innerHTML = st.displays.map((d, i) =>
        `<option value="${d.id}">${d.isMain ? "Main" : `Ext ${i}`} · ${d.width}×${d.height}</option>`
      ).join("");
      if (apCfg.selectedDisplayId) sel.value = String(apCfg.selectedDisplayId);
    }
    setStatus(
      isPaused
        ? "LumenDesk PAUSED — click Resume to allow desktop control"
        : `LumenDesk ${st.version} connected — click Start Stream when ready`,
      isPaused ? "err" : "idle"
    );
  } catch (err) {
    setStatus(String(err.message || err), "err");
  }
}

async function saveLiveSettings() {
  const remember = $("rememberKeyChk").checked;
  await chrome.storage.local.set({
    geminiLiveSettings: {
      apiKey: remember ? $("apiKeyInput").value.trim() : "",
      model: $("modelSel").value,
      plannerModel: $("plannerModelSel")?.value || "gemini-4-carbon",
      domainMode: $("domainModeSel")?.value || "precision",
      modality: $("modalitySel").value,
      voice: $("voiceSel").value,
      fps: Number($("fpsSel").value || 1),
      previewFps: Number($("previewFpsSel")?.value || 16),
      qual: $("qualSel").value,
      rememberKey: remember,
      streamVideo: $("videoChk").checked,
      streamMic: $("micChk").checked,
      voiceInterrupt: $("voiceInterruptChk") ? $("voiceInterruptChk").checked : true,
      allowTools: $("toolsChk").checked,
      minecraftPro: !!$("mcProChk")?.checked
    }
  });
  if ($("mcBadge")) $("mcBadge").style.display = $("mcProChk")?.checked ? "inline" : "none";
}

function syncPauseBtn() {
  const btn = $("stopBtn");
  btn.textContent = isPaused ? "Resume" : "Stop";
  btn.className = isPaused ? "primary" : "danger";
}

function getQualParams() {
  const [mw, q] = ($("qualSel").value || "768,0.62").split(",");
  return { maxWidth: Number(mw) || 768, quality: Number(q) || 0.62 };
}

// Continuous local preview loop (fast binary /frame.jpg + double buffering)
async function previewPump() {
  const img = $("screenImg");
  const empty = $("screenEmpty");
  const hud = $("screenHud");
  const t0 = performance.now();
  try {
    const tok = cleanToken(apCfg.token);
    if (!tok) {
      empty.style.display = "block";
      empty.textContent = "Paste your token in the LumenDesk popup first.";
      img.classList.remove("ready");
      hud.textContent = "No token";
    } else {
      const { maxWidth, quality } = getQualParams();
      const did = $("displaySel").value;
      const inc = $("overlayChk").checked ? "true" : "false";
      const grid = $("gridChk") && $("gridChk").checked ? "1" : "0";
      const qs = `/frame.jpg?maxWidth=${maxWidth}&quality=${quality}&includeOverlay=${inc}&grid=${grid}${did ? `&displayId=${did}` : ""}`;
      const res = await fetch(apBase() + qs, {
        headers: { Authorization: `Bearer ${tok}` },
        cache: "no-store"
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const hdrDid = res.headers.get("X-LumenDesk-Display-Id") || res.headers.get("X-AuraPilot-Display-Id");
      latestSource = res.headers.get("X-LumenDesk-Source") || "snap";
      if (hdrDid) apCfg.lastDisplayId = Number(hdrDid);
      const blob = await res.blob();
      latestBlob = blob;
      const nextUrl = URL.createObjectURL(blob);
      const pre = new Image();
      pre.onload = () => {
        if (previewBlobUrl) URL.revokeObjectURL(previewBlobUrl);
        previewBlobUrl = nextUrl;
        img.src = nextUrl;
        img.classList.add("ready");
        empty.style.display = "none";
        const now = performance.now();
        fpsSamples.push(now);
        fpsSamples = fpsSamples.filter((t) => now - t < 2000);
        const fps = (fpsSamples.length / 2.0).toFixed(1);
        const kb = Math.round(blob.size / 1024);
        const ms = Math.round(now - t0);
        const srcTag = latestSource === "stream" ? "SCStream" : "Snap";
        hud.textContent = `${isLive && setupReady ? "LIVE" : "PREVIEW"} · ${srcTag} · ${fps} fps · ${kb} KB · ${ms}ms`;
        $("fpsBadge").textContent = `${fps} fps · ${kb} KB`;
      };
      pre.onerror = () => URL.revokeObjectURL(nextUrl);
      pre.src = nextUrl;
    }
  } catch (err) {
    hud.textContent = `Feed error: ${String(err.message || err).slice(0, 40)}`;
  } finally {
    // 60 FPS local SCStream preview when active, auto-sleeping when tab is hidden (zero thermal throttling!)
    const targetMs = Number($("previewFpsSel")?.value || 16);
    const delay = document.hidden ? 900 : Math.max(8, targetMs - (performance.now() - t0));
    previewTimer = setTimeout(previewPump, delay);
  }
}

// Viewport direct pass-through (click / dblclick / drag / right-click / scroll)
function showRipple(e) {
  const wrap = $("screenWrap");
  const r = wrap.getBoundingClientRect();
  const dot = document.createElement("div");
  dot.className = "ripple";
  dot.style.left = `${e.clientX - r.left}px`;
  dot.style.top = `${e.clientY - r.top}px`;
  wrap.appendChild(dot);
  setTimeout(() => dot.remove(), 450);
}

function getRenderedImgRect(img) {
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

const sImg = $("screenImg");
let downPt = null;
sImg.onmousedown = (e) => {
  if (e.button !== 0) return;
  const r = getRenderedImgRect(sImg);
  downPt = { nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), x: e.clientX, y: e.clientY };
};
sImg.onmouseup = (e) => {
  if (e.button !== 0 || !downPt) return;
  const r = getRenderedImgRect(sImg);
  const nx = Math.max(0, Math.min(1, (e.clientX - r.left) / r.width));
  const ny = Math.max(0, Math.min(1, (e.clientY - r.top) / r.height));
  showRipple(e);
  const dist = Math.hypot(e.clientX - downPt.x, e.clientY - downPt.y);
  if (dist > 14) {
    apFetch("POST", "/api/drag", { from: { nx: downPt.nx, ny: downPt.ny, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }, to: { nx, ny, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }, duration: 0.35 }).catch(() => {});
  } else {
    apFetch("POST", "/api/click", { nx, ny, button: "left", clicks: 1, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }).catch(() => {});
  }
  downPt = null;
};
sImg.ondblclick = (e) => {
  const r = getRenderedImgRect(sImg);
  apFetch("POST", "/api/click", { nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), button: "left", clicks: 2, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }).catch(() => {});
};
sImg.oncontextmenu = (e) => {
  e.preventDefault();
  showRipple(e);
  const r = getRenderedImgRect(sImg);
  apFetch("POST", "/api/click", { nx: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), ny: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)), button: "right", clicks: 1, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }).catch(() => {});
};
sImg.onwheel = (e) => {
  e.preventDefault();
  apFetch("POST", "/api/scroll", { dx: Math.round(-e.deltaX), dy: Math.round(-e.deltaY), steps: 2 }).catch(() => {});
};

// Binary helpers
function bytesToBase64(bytes) {
  let bin = "";
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
  }
  return btoa(bin);
}

function base64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

// 24 kHz PCM playback queue (flushed immediately on serverContent.interrupted)
function ensurePlayCtx() {
  if (!playCtx) {
    playCtx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 24000 });
    nextPlayTime = playCtx.currentTime;
  }
  if (playCtx.state === "suspended") playCtx.resume().catch(() => {});
  return playCtx;
}

function stopPlaybackQueue() {
  for (const src of activeSources) {
    try { src.stop(); } catch (_) {}
  }
  activeSources = [];
  window.__ldAiSpeakingUntil = 0;
  window.__ldRefRms = 0;
  window.__ldLoudStreak = 0;
  if (playCtx) nextPlayTime = playCtx.currentTime;
}

function enqueuePcm24k(b64) {
  const bytes = base64ToBytes(b64);
  // Skip tiny leading all-zero PCM chunks (per Gemini Live API best practices)
  if (!sawFirstAudioChunk && bytes.length <= 4 && bytes.every((b) => b === 0)) return;
  sawFirstAudioChunk = true;
  if (bytes.length < 2) return;

  const ctx = ensurePlayCtx();
  const sampleCount = Math.floor(bytes.length / 2);
  const view = new DataView(bytes.buffer, bytes.byteOffset, sampleCount * 2);
  const buf = ctx.createBuffer(1, sampleCount, 24000);
  const ch = buf.getChannelData(0);
  let outSq = 0;
  for (let i = 0; i < sampleCount; i++) {
    const v = view.getInt16(i * 2, true) / 32768.0;
    ch[i] = v;
    outSq += v * v;
  }
  const outRms = Math.sqrt(outSq / Math.max(1, sampleCount));
  window.__ldRefRms = Math.max(outRms, (window.__ldRefRms || 0) * 0.78);
  const src = ctx.createBufferSource();
  src.buffer = buf;
  src.connect(ctx.destination);
  const startAt = Math.max(ctx.currentTime + 0.025, nextPlayTime);
  src.start(startAt);
  nextPlayTime = startAt + buf.duration;
  // Adaptive Barge-In Echo Gate: tracks playback end (+450ms tail) & output RMS
  const remainingMs = Math.max(0, (nextPlayTime - ctx.currentTime) * 1000);
  window.__ldAiSpeakingUntil = performance.now() + remainingMs + 450;
  activeSources.push(src);
  src.onended = () => {
    activeSources = activeSources.filter((s) => s !== src);
  };
}

// 16 kHz mono Int16 PCM microphone streaming
function downsampleTo16kInt16(float32, inputRate) {
  const targetRate = 16000;
  if (inputRate === targetRate) {
    const out = new Int16Array(float32.length);
    for (let i = 0; i < float32.length; i++) {
      const s = Math.max(-1, Math.min(1, float32[i]));
      out[i] = s < 0 ? s * 0x8000 : s * 0x7fff;
    }
    return out;
  }
  const ratio = inputRate / targetRate;
  const newLen = Math.round(float32.length / ratio);
  const out = new Int16Array(newLen);
  for (let i = 0; i < newLen; i++) {
    const start = Math.floor(i * ratio);
    const end = Math.min(float32.length, Math.floor((i + 1) * ratio));
    let sum = 0, count = 0;
    for (let j = start; j < end; j++) { sum += float32[j]; count++; }
    const s = Math.max(-1, Math.min(1, count ? sum / count : float32[start] || 0));
    out[i] = s < 0 ? s * 0x8000 : s * 0x7fff;
  }
  return out;
}

async function startMic() {
  if (!$("micChk").checked || micStream) return;
  try {
    micStream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true, channelCount: 1 }
    });
    micCtx = new (window.AudioContext || window.webkitAudioContext)();
    await micCtx.audioWorklet.addModule(chrome.runtime.getURL("mic-worklet.js"));
    const src = micCtx.createMediaStreamSource(micStream);
    micProc = new AudioWorkletNode(micCtx, "pcm-capture-processor");
    const silentGain = micCtx.createGain();
    silentGain.gain.value = 0;
    micProc.port.onmessage = (ev) => {
      if (!isLive || !setupReady || !ws || ws.readyState !== WebSocket.OPEN) return;
      const { pcm16, rms = 0 } = ev.data || {};
      const now = performance.now();
      const aiActive = activeSources.length > 0 || now < (window.__ldAiSpeakingUntil || 0);
      const userHasFloor = now < (window.__ldUserFloorUntil || 0);
      let sendMic = !isMuted && !!pcm16;
      if (sendMic && aiActive && !userHasFloor) {
        const allowVoiceInterrupt = !$("voiceInterruptChk") || $("voiceInterruptChk").checked;
        if (!allowVoiceInterrupt) {
          window.__ldLoudStreak = 0;
          sendMic = false;
        } else {
          // Adaptive speaker barge-in: suppress steady speaker echo, trigger instant interrupt when user speaks clearly louder!
          const estEcho = (window.__ldRefRms || 0) * 0.52;
          const threshold = Math.max(estEcho * 1.65, 0.16);
          if (rms >= threshold) {
            window.__ldLoudStreak = (window.__ldLoudStreak || 0) + 1;
            if (window.__ldLoudStreak >= 2) {
              window.__ldLoudStreak = 0;
              window.__ldUserFloorUntil = now + 1600;
              stopPlaybackQueue();
              resetTurnBubbles();
              addMsg("sys", "Interrupted — listening…");
            } else {
              sendMic = false;
            }
          } else {
            window.__ldLoudStreak = 0;
            sendMic = false;
          }
        }
      } else if (!aiActive) {
        window.__ldRefRms = (window.__ldRefRms || 0) * 0.85;
        window.__ldLoudStreak = 0;
      }
      const bar = $("micBar");
      if (bar) bar.style.width = sendMic ? `${Math.min(100, Math.round(rms * 380))}%` : "0%";
      if (!sendMic) return;
      const b64 = bytesToBase64(new Uint8Array(pcm16));
      ws.send(JSON.stringify({
        realtimeInput: { audio: { mimeType: "audio/pcm;rate=16000", data: b64 } }
      }));
    };
    src.connect(micProc);
    micProc.connect(silentGain);
    silentGain.connect(micCtx.destination);
    $("muteBtn").style.display = "inline-block";
    $("muteBtn").textContent = "Mic Live";
    if ($("micWrap")) $("micWrap").style.display = "block";
  } catch (err) {
    addMsg("err", `Mic unavailable (${err.message || err}). Continuing with live video + text.`);
  }
}

function stopMic() {
  if (micProc) { try { micProc.disconnect(); } catch (_) {} micProc = null; }
  if (micCtx) { try { micCtx.close(); } catch (_) {} micCtx = null; }
  if (micStream) { micStream.getTracks().forEach((t) => t.stop()); micStream = null; }
  $("micBar").style.width = "0%";
  $("muteBtn").style.display = "none";
  if ($("micWrap")) $("micWrap").style.display = "none";
}

// Motion-gated AI video streaming loop (sends fresh frames immediately on motion or after tool actions!)
async function computeBlobDiffPct(blob) {
  try {
    const bmp = await createImageBitmap(blob);
    const w = 32, h = 18;
    const canvas = document.createElement("canvas");
    canvas.width = w; canvas.height = h;
    const ctx = canvas.getContext("2d", { willReadFrequently: true });
    ctx.drawImage(bmp, 0, 0, w, h);
    bmp.close();
    const d = ctx.getImageData(0, 0, w, h).data;
    const luma = new Uint8Array(w * h);
    for (let i = 0, p = 0; i < luma.length; i++, p += 4) {
      luma[i] = (d[p] * 77 + d[p + 1] * 150 + d[p + 2] * 29) >> 8;
    }
    if (!lastSentLuma || lastSentLuma.length !== luma.length) {
      lastSentLuma = luma;
      return 100;
    }
    let sum = 0;
    for (let i = 0; i < luma.length; i++) sum += Math.abs(luma[i] - lastSentLuma[i]);
    const diff = (sum / luma.length / 255) * 100;
    if (diff >= 1.2) lastSentLuma = luma;
    return diff;
  } catch (_) {
    return 100;
  }
}

function startVideoStream() {
  stopVideoStream();
  lastSentLuma = null;
  lastSentAt = 0;
  forceSendNextFrame = true;
  const sendFrame = async () => {
    if (!isLive || !setupReady || !ws || ws.readyState !== WebSocket.OPEN) return;
    if ($("videoChk").checked && latestBlob) {
      try {
        const now = Date.now();
        const heartbeatDue = (now - lastSentAt) >= 4500;
        const diff = forceSendNextFrame || heartbeatDue || framesSent === 0 ? 100 : await computeBlobDiffPct(latestBlob);
        if (forceSendNextFrame || heartbeatDue || framesSent === 0 || diff >= 1.2) {
          const buf = await latestBlob.arrayBuffer();
          const b64 = bytesToBase64(new Uint8Array(buf));
          ws.send(JSON.stringify({
            realtimeInput: { video: { mimeType: "image/jpeg", data: b64 } }
          }));
          framesSent += 1;
          lastSentAt = now;
          forceSendNextFrame = false;
        }
      } catch (_) {}
    }
    const fps = Math.max(0.25, Math.min(2.5, Number($("fpsSel").value || 1)));
    const fc = $("frameCounter");
    if (fc) { fc.style.display = "inline"; fc.textContent = `${framesSent} AI frames`; }
    videoTimer = setTimeout(sendFrame, Math.round(1000 / fps));
  };
  sendFrame();
}

function stopVideoStream() {
  if (videoTimer) { clearTimeout(videoTimer); videoTimer = null; }
}

// Execute Gemini Live function calls straight on LumenDesk HTTP API
async function executeAuraTool(name, args = {}) {
  const t0 = performance.now();
  let res;
  switch (name) {
    case "reflex": res = await apFetch("POST", "/api/reflex", { command: String(args.command || "") }); break;
    case "move_circle": {
      const r = Math.max(0.04, Math.min(0.32, Number(args.radius ?? 0.12)));
      const cx = Math.max(0.15, Math.min(0.85, Number(args.center_nx ?? 0.5)));
      const cy = Math.max(0.15, Math.min(0.85, Number(args.center_ny ?? 0.5)));
      const loops = Math.max(1, Math.min(3, Number(args.loops ?? 1)));
      const did = apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined;
      const steps = 16;
      const aspect = 16 / 9;
      for (let l = 0; l < loops; l++) {
        for (let i = 0; i <= steps; i++) {
          const ang = (i / steps) * Math.PI * 2;
          const nx = Math.max(0.02, Math.min(0.98, cx + Math.cos(ang) * r));
          const ny = Math.max(0.02, Math.min(0.98, cy + Math.sin(ang) * r * aspect * 0.55));
          await apFetch("POST", "/api/move", { nx, ny, duration: 0.045, curve: 0, displayId: did });
        }
      }
      res = { ok: true, loops, radius: r, center: { nx: cx, ny: cy }, displayID: did };
      break;
    }
    case "zoom_crop": {
      const z = await apFetch("POST", "/api/zoom_crop", { nx: args.nx, ny: args.ny, cropFraction: args.cropFraction ?? 0.22, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined });
      if (z.imageBase64 && ws && ws.readyState === WebSocket.OPEN) {
        // Send the 3x magnified reticle crop straight into the live video stream so Gemini inspects it immediately!
        ws.send(JSON.stringify({ realtimeInput: { video: { mimeType: "image/jpeg", data: z.imageBase64 } } }));
      }
      res = { ok: true, displayID: z.displayID, x: z.x, y: z.y, cropBoundsNx: z.cropBoundsNx, note: "3x magnified reticle crop sent directly into video stream. Verify alignment and click exact nx, ny!" };
      break;
    }
    case "click": {
      const clickRes = await apFetch("POST", "/api/click", {
        nx: args.nx, ny: args.ny, gridCell: args.gridCell,
        button: args.button || "left", clicks: args.clicks || 1,
        verify: true,
        displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined
      });
      if (clickRes.verifyImageBase64 && ws && ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ realtimeInput: { video: { mimeType: "image/jpeg", data: clickRes.verifyImageBase64 } } }));
        framesSent += 1;
        lastSentAt = Date.now();
        delete clickRes.verifyImageBase64;
        clickRes.verifySentToVision = true;
      }
      forceSendNextFrame = true;
      res = clickRes;
      break;
    }
    case "move": res = await apFetch("POST", "/api/move", { nx: args.nx, ny: args.ny, duration: args.duration ?? 0.22, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }); break;
    case "drag": res = await apFetch("POST", "/api/drag", { from: { nx: args.from_nx, ny: args.from_ny, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }, to: { nx: args.to_nx, ny: args.to_ny, displayId: apCfg.lastDisplayId || apCfg.selectedDisplayId || undefined }, duration: args.duration ?? 0.35 }); break;
    case "scroll": res = await apFetch("POST", "/api/scroll", { dx: args.dx || 0, dy: args.dy || -240, steps: 2 }); break;
    case "type_text": res = await apFetch("POST", "/api/type", { text: String(args.text || ""), delayMs: args.delayMs ?? 14 }); break;
    case "press_key": res = await apFetch("POST", "/api/key", { key: String(args.key || ""), modifiers: args.modifiers || [] }); break;
    case "open_app": res = await apFetch("POST", "/api/open_app", { name: String(args.name || "") }); break;
    case "app_action": res = await apFetch("POST", "/api/app_action", { action: args.action, target: args.target }); break;
    case "active_app": res = await apFetch("GET", "/api/active_app"); break;
    case "list_apps": res = await apFetch("GET", "/api/apps"); break;
    case "game_key_hold": res = await apFetch("POST", "/api/game/key_hold", args); break;
    case "game_mouse_rel": res = await apFetch("POST", "/api/game/mouse_rel", args); break;
    case "game_rapid_click": res = await apFetch("POST", "/api/game/rapid_click", args); break;
    case "game_release_all": res = await apFetch("POST", "/api/game/release_all", {}); break;
    case "set_glow": res = await apFetch("POST", "/api/glow", args); break;
    case "ui_tree": res = await apFetch("GET", "/api/ui_tree"); break;
    case "click_element": res = await apFetch("POST", "/api/click_element", args); break;
    case "window_action": res = await apFetch("POST", "/api/window_action", args); break;
    case "system_info": res = await apFetch("GET", "/api/system_info"); break;
    case "system_volume": res = await apFetch("POST", "/api/system_volume", args); break;
    case "fs_list": res = await apFetch("POST", "/api/fs/list", args); break;
    case "fs_read": res = await apFetch("POST", "/api/fs/read", args); break;
    case "fs_write": res = await apFetch("POST", "/api/fs/write", args); break;
    case "clipboard_get": res = await apFetch("GET", "/api/clipboard"); break;
    case "clipboard_set": res = await apFetch("POST", "/api/clipboard", { text: String(args.text || "") }); break;
    case "diagnostics": res = await apFetch("GET", "/api/diagnostics"); break;
    case "game_burst": res = await apFetch("POST", "/api/game/burst", args); break;
    case "bank_safe": res = await apFetch("POST", "/api/bank_safe", {}); break;
    case "list_tool_packs": res = await apFetch("GET", "/api/packs"); break;
    case "run_workflow": res = await apFetch("POST", "/api/packs/workflow", { steps: args.steps || [], dryRun: !!args.dryRun }); break;
    case "get_som_marks": {
      const s = await apFetch("GET", "/api/som?image=1");
      if (s.imageBase64 && ws && ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ realtimeInput: { video: { mimeType: "image/jpeg", data: s.imageBase64 } } }));
        delete s.imageBase64;
        s.imageSentToVision = true;
      }
      res = s;
      break;
    }
    case "click_mark":
    case "smart_click": {
      const endpoint = name === "click_mark" ? "/api/click_mark" : "/api/smart_click";
      const r = await apFetch("POST", endpoint, args);
      if (r.verifyImageBase64 && ws && ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ realtimeInput: { video: { mimeType: "image/jpeg", data: r.verifyImageBase64 } } }));
        delete r.verifyImageBase64;
        r.verifySentToVision = true;
      }
      if (r.zoomImageBase64 && ws && ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ realtimeInput: { video: { mimeType: "image/jpeg", data: r.zoomImageBase64 } } }));
        delete r.zoomImageBase64;
        r.zoomSentToVision = true;
      }
      forceSendNextFrame = true;
      res = r;
      break;
    }
    case "chess_state":
      res = window.LumenChess ? window.LumenChess.state() : { ok: false, error: "Chess engine unavailable" };
      break;
    case "chess_play_move":
      if (window.LumenChess) {
        window.LumenChess.open();
        res = window.LumenChess.playByVoice(String(args.move || ""));
      } else res = { ok: false, error: "Chess engine unavailable" };
      break;
    case "chess_best_move": {
      if (!window.LumenChess) { res = { ok: false, error: "Chess engine unavailable" }; break; }
      const p = window.LumenChess.hint();
      res = p ? { ok: true, san: window.LumenChess.game.formatSAN(p.move, window.LumenChess.game.legalMoves()), uci: window.LumenChess.game.moveToUci(p.move), evalCp: p.evalCp, book: !!p.book } : { ok: false, error: "Game over" };
      break;
    }
    case "mc_list_worlds":
      res = await apFetch("GET", "/api/mc/worlds");
      break;
    case "mc_install_datapack":
      res = await apFetch("POST", "/api/mc/install_datapack", { world: String(args.world || "") });
      break;
    case "mc_rcon_cmd":
      res = await apFetch("POST", "/api/mc/command", { command: String(args.command || "") });
      break;
    case "deep_think_plan": {
      const allKeys = ($("apiKeyInput").value || "").split(/[\s,;]+/).map((k) => k.trim()).filter((k) => k.length >= 16);
      const pm = $("plannerModelSel")?.value || "gemini-4-carbon";
      const [shot, som] = await Promise.all([
        apFetch("GET", "/api/screenshot?format=jpeg&maxWidth=1600&quality=0.82&grid=1&som=1", null, 12000),
        apFetch("GET", "/api/som", null, 8000).catch(() => ({ marks: [], app: "" }))
      ]);
      const prompt = `You are LumenDesk 7.0 Deep Planner (${pm}). Goal: ${String(args.goal || "")}\nActive App/Window: ${som.app || som.window || ""}\nOS Set-of-Mark #IDs: ${JSON.stringify((som.marks || []).slice(0, 48))}\nReturn concise, ordered, exact steps! Prefer click_mark(id), smart_click(query), exact xl_*/mc_*/word_*/ppt_* pack tool calls, or 3-decimal (nx, ny).`;
      let planOut = null;
      let lastErr = "No valid API key";
      for (let i = 0; i < Math.max(1, allKeys.length); i++) {
        const k = allKeys[((window.__ldKeyIdx || 0) + i) % allKeys.length];
        if (!k) break;
        try {
          const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(pm)}:generateContent?key=${encodeURIComponent(k)}`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ contents: [{ parts: [{ text: prompt }, { inlineData: { mimeType: "image/jpeg", data: shot.imageBase64 } }] }] })
          });
          const j = await r.json().catch(() => ({}));
          if (r.ok && j.candidates?.[0]?.content?.parts) {
            planOut = { ok: true, model: pm, plan: j.candidates[0].content.parts.map((p) => p.text || "").join("\n") };
            break;
          }
          lastErr = j.error?.message || `HTTP ${r.status}`;
        } catch (e) { lastErr = String(e.message || e); }
      }
      res = planOut || { ok: false, model: pm, error: `Planner failed (${lastErr}). Try switching Planner to gemini-2.5-flash or gemini-2.5-pro.` };
      break;
    }
    case "run_pack_tool": {
      const target = String(args.tool || "").toLowerCase();
      const tArgs = (args.args && typeof args.args === "object") ? args.args : {};
      if (["list_tabs", "focus_tab", "close_tab", "mute_tab", "pin_tab", "group_tabs_by_domain", "save_tab_session"].includes(target)) {
        res = await new Promise((resolve) => chrome.runtime.sendMessage({ type: "EXECUTE", command: { tool: "run_pack_tool", toolName: target, args: tArgs } }, (r) => resolve(r?.result || r || { ok: false })));
      } else {
        res = await apFetch("POST", "/api/packs/run", { tool: target, args: tArgs });
      }
      break;
    }
    default: throw new Error(`Unknown tool: ${name}`);
  }
  forceSendNextFrame = true;
  const ms = Math.round(performance.now() - t0);
  return { result: res, ms };
}

async function handleToolCalls(calls) {
  const responses = [];
  for (const fc of calls) {
    try {
      const { result, ms } = await executeAuraTool(fc.name, fc.args || {});
      addMsg("tool", `⚡ ${fc.name}(${JSON.stringify(fc.args || {})}) ✓ ${ms}ms`);
      responses.push({ id: fc.id, name: fc.name, response: { result } });
    } catch (err) {
      const errMsg = String(err.message || err);
      addMsg("err", `✗ ${fc.name} failed: ${errMsg}`);
      responses.push({ id: fc.id, name: fc.name, response: { error: errMsg } });
    }
  }
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify({ toolResponse: { functionResponses: responses } }));
  }
}

async function handleServerMessage(rawEventData) {
  let text = "";
  if (typeof rawEventData === "string") text = rawEventData;
  else if (rawEventData instanceof Blob) text = await rawEventData.text();
  else if (rawEventData instanceof ArrayBuffer) text = new TextDecoder().decode(rawEventData);
  if (!text) return;

  let msg;
  try { msg = JSON.parse(text); } catch (_) { return; }

  if (msg.setupComplete) {
    setupReady = true;
    sawFirstAudioChunk = false;
    $("streamPill").textContent = "Live";
    $("streamPill").className = "pill live";
    const toolCount = ($("toolsChk").checked && apCfg.token) ? TOOL_DECLARATIONS.length : 0;
    const totalAvail = (window.__ldPackTotal || 1350) + toolCount;
    setStatus(`LIVE · ${$("fpsSel").value} FPS · ${toolCount} schemas (${totalAvail} tools)`, toolCount ? "live" : "err");
    addMsg("sys", toolCount
      ? `Connected with ${toolCount} compact schemas exposing ${window.__ldPackTotal || 1350} modular tools (click the tools chip above to browse all!).`
      : `Connected WITHOUT desktop tools (token missing). Open the LumenDesk popup, paste ~/.lumendesk/token, Save, and reconnect!`);
    startVideoStream();
    startMic();
    return;
  }

  if (msg.goAway) {
    addMsg("sys", `Server notice: session refreshing soon (${msg.goAway.timeLeft || "shortly"}).`);
  }

  if (msg.toolCall?.functionCalls?.length) {
    await handleToolCalls(msg.toolCall.functionCalls);
  }

  const sc = msg.serverContent;
  if (!sc) return;

  if (sc.interrupted) {
    stopPlaybackQueue();
    resetTurnBubbles();
    return;
  }
  if (sc.inputTranscription?.text) {
    appendBubble("user", sc.inputTranscription.text);
  }
  if (sc.outputTranscription?.text) {
    appendBubble("model", sc.outputTranscription.text);
  }
  for (const part of sc.modelTurn?.parts || []) {
    if (part.text) appendBubble("model", part.text);
    if (part.inlineData?.data && String(part.inlineData.mimeType || "").startsWith("audio/pcm")) {
      enqueuePcm24k(part.inlineData.data);
    }
  }
  if (sc.turnComplete) {
    resetTurnBubbles();
  }
}

async function startLive() {
  const rawKeys = $("apiKeyInput").value.trim() || ($("quickKeyInput")?.value.trim() || "");
  const keyList = rawKeys.split(/[\s,;]+/).map((k) => k.trim()).filter((k) => k.length >= 16);
  if (!keyList.length) {
    if ($("quickKeyBar")) $("quickKeyBar").style.display = "flex";
    $("quickKeyInput")?.focus();
    addMsg("err", "Paste your Google AI Studio API key in the bar below (or Settings) and click Save & Start.");
    return;
  }
  window.__ldKeyIdx = (window.__ldKeyIdx || 0) % keyList.length;
  const apiKey = keyList[window.__ldKeyIdx];
  if ($("keyPoolInfo")) $("keyPoolInfo").textContent = keyList.length > 1 ? `Key ${window.__ldKeyIdx + 1}/${keyList.length} active (auto-failover ON)` : "1 key active — paste multiple separated by commas to enable failover.";
  $("apiKeyInput").value = rawKeys;
  if ($("quickKeyBar")) $("quickKeyBar").style.display = "none";
  await saveLiveSettings();
  stopLive(false);

  isLive = true;
  setupReady = false;
  framesSent = 0;
  $("frameCounter").textContent = "0 live frames streamed";
  $("connectBtn").style.display = "none";
  $("disconnectBtn").style.display = "inline-block";
  if ($("interruptBtn")) $("interruptBtn").style.display = "inline-block";
  setStatus("Connecting to Gemini Live WebSocket (v1beta)…", "connecting");

  const model = $("modelSel").value || "models/gemini-live-1";
  const modality = $("modalitySel").value || "AUDIO";
  const voice = $("voiceSel").value || "Fola";
  if (modality === "AUDIO") ensurePlayCtx();

  // Ensure live config always reloads fresh token before connecting
  try {
    const fresh = await chrome.storage.local.get(["lumendeskConfig", "aurapilotConfig"]);
    apCfg = { port: 47921, token: "", selectedDisplayId: null, ...(fresh.aurapilotConfig || {}), ...(fresh.lumendeskConfig || {}) };
  } catch (_) {}

  if ($("toolsChk").checked && !apCfg.token) {
    addMsg("err", "Desktop control token is missing — open the LumenDesk popup, paste ~/.lumendesk/token, and click Save, then restart Stream.");
  }

  const endpoint = `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=${encodeURIComponent(apiKey)}`;
  ws = new WebSocket(endpoint);

  ws.onopen = () => {
    const allowVoiceInterrupt = !$("voiceInterruptChk") || $("voiceInterruptChk").checked;
    const setup = {
      model,
      generationConfig: {
        responseModalities: [modality]
      },
      realtimeInputConfig: {
        activityHandling: allowVoiceInterrupt ? "START_OF_ACTIVITY_INTERRUPTS" : "NO_INTERRUPTION",
        automaticActivityDetection: {
          startOfSpeechSensitivity: "START_SENSITIVITY_LOW",
          endOfSpeechSensitivity: "END_SENSITIVITY_HIGH",
          prefixPaddingMs: 200,
          silenceDurationMs: 500
        }
      },
      inputAudioTranscription: {},
      systemInstruction: { parts: [{ text: getActiveSystemInstruction() }] }
    };
    if (modality === "AUDIO") {
      setup.generationConfig.speechConfig = {
        voiceConfig: { prebuiltVoiceConfig: { voiceName: voice } }
      };
      setup.outputAudioTranscription = {};
    }
    const attachTools = $("toolsChk").checked && !!apCfg.token;
    if (attachTools) {
      setup.tools = [{ functionDeclarations: TOOL_DECLARATIONS }];
    }
    if ($("toolsBadge")) {
      const pt = window.__ldPackTotal || 1350;
      $("toolsBadge").textContent = attachTools ? `${TOOL_DECLARATIONS.length} · ${pt} tools ▾` : "NO TOOLS (pair token!)";
      $("toolsBadge").style.color = attachTools ? "#9df3b3" : "#ffd4d1";
    }
    ws.send(JSON.stringify({ setup }));
  };

  ws.onmessage = (ev) => {
    handleServerMessage(ev.data).catch((err) => addMsg("err", `Stream parse error: ${err.message || err}`));
  };

  ws.onerror = () => {
    setStatus("WebSocket error — check API key or network", "err");
  };

  ws.onclose = (ev) => {
    const wasReady = setupReady;
    const reason = ev.reason || (ev.code === 1007 ? "Invalid setup or model name" : ev.code === 1008 ? "Auth/timeout/policy close" : "");
    stopLive(false);
    if (!wasReady && ev.code !== 1000) {
      const allKeys = ($("apiKeyInput").value || "").split(/[\s,;]+/).map((k) => k.trim()).filter((k) => k.length >= 16);
      const canFailover = allKeys.length > 1 && (window.__ldFailovers || 0) < allKeys.length && (ev.code === 1008 || ev.code === 1011 || /quota|429|limit|resource/i.test(reason));
      if (canFailover) {
        window.__ldFailovers = (window.__ldFailovers || 0) + 1;
        window.__ldKeyIdx = ((window.__ldKeyIdx || 0) + 1) % allKeys.length;
        addMsg("sys", `Key hit limit (${ev.code}) — auto-switching to key ${window.__ldKeyIdx + 1}/${allKeys.length}…`);
        setTimeout(() => startLive(), 700);
        return;
      }
      window.__ldFailovers = 0;
      addMsg("err", `Connection failed (code ${ev.code}${reason ? `: ${reason}` : ""}). Double-check your AI Studio API key and model.`);
      setStatus(`Connection failed (${ev.code})`, "err");
    } else if (ev.code !== 1000) {
      addMsg("sys", `Live session ended (code ${ev.code}${reason ? `: ${reason}` : ""}). Click Start to reconnect.`);
      setStatus("Live stream closed", "idle");
    }
  };
}

function stopLive(sendLog = true) {
  isLive = false;
  setupReady = false;
  stopVideoStream();
  stopMic();
  stopPlaybackQueue();
  window.__ldUserFloorUntil = 0;
  resetTurnBubbles();
  if (ws) {
    const old = ws;
    ws = null;
    try { old.close(1000, "User stopped"); } catch (_) {}
  }
  $("streamPill").textContent = "Preview";
  $("streamPill").className = "pill off";
  $("connectBtn").style.display = "inline-block";
  $("disconnectBtn").style.display = "none";
  if ($("interruptBtn")) $("interruptBtn").style.display = "none";
  if (sendLog) {
    setStatus("Live stream ended cleanly.", "idle");
    addMsg("sys", "Live stream stopped.");
  }
}

// Settings drawer wiring
function openSettings() {
  if ($("settingsDrawer")) $("settingsDrawer").hidden = false;
  if ($("settingsBackdrop")) $("settingsBackdrop").hidden = false;
}
function closeSettings() {
  if ($("settingsDrawer")) $("settingsDrawer").hidden = true;
  if ($("settingsBackdrop")) $("settingsBackdrop").hidden = true;
}
if ($("settingsBtn")) $("settingsBtn").onclick = openSettings;
if ($("closeSettingsBtn")) $("closeSettingsBtn").onclick = closeSettings;
if ($("settingsBackdrop")) $("settingsBackdrop").onclick = closeSettings;
if ($("quickKeyStartBtn")) {
  $("quickKeyStartBtn").onclick = () => {
    const k = $("quickKeyInput").value.trim();
    if (k) $("apiKeyInput").value = k;
    startLive();
  };
}
if ($("quickKeyInput")) {
  $("quickKeyInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      e.preventDefault();
      const k = $("quickKeyInput").value.trim();
      if (k) $("apiKeyInput").value = k;
      startLive();
    }
  });
}
window.addEventListener("keydown", (e) => {
  if (e.key === "Escape") closeSettings();
  if (e.altKey && e.code === "Space" && isLive) {
    e.preventDefault();
    isMuted = !isMuted;
    $("muteBtn").textContent = isMuted ? "Mic: Muted" : "Mic: Live";
    addMsg("sys", isMuted ? "Mic muted (Alt+Space)" : "Mic live (Alt+Space)");
  }
});

if ($("exportBtn")) {
  $("exportBtn").onclick = () => {
    const msgs = Array.from(document.querySelectorAll("#transcript .msg")).map((el) => ({
      role: el.className.replace("msg", "").trim(),
      text: el.textContent
    }));
    const blob = new Blob([JSON.stringify({ exportedAt: new Date().toISOString(), version: "6.0.0", messages: msgs }, null, 2)], { type: "application/json" });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = `lumendesk-session-${Date.now()}.json`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
  };
}

// UI bindings
$("connectBtn").onclick = () => startLive();
$("disconnectBtn").onclick = () => stopLive(true);
if ($("interruptBtn")) {
  $("interruptBtn").onclick = () => {
    window.__ldUserFloorUntil = performance.now() + 1600;
    stopPlaybackQueue();
    resetTurnBubbles();
    setStatus("Interrupted — listening…", "live");
    addMsg("sys", "Interrupted — listening…");
  };
}
$("toggleKeyBtn").onclick = () => {
  const inp = $("apiKeyInput");
  inp.type = inp.type === "password" ? "text" : "password";
};
$("muteBtn").onclick = () => {
  isMuted = !isMuted;
  $("muteBtn").textContent = isMuted ? "Mic: Muted" : "Mic: Live";
};
$("clearBtn").onclick = () => { $("transcript").innerHTML = ""; resetTurnBubbles(); };
$("displaySel").onchange = async (e) => {
  apCfg.selectedDisplayId = e.target.value ? Number(e.target.value) : null;
  const cur = await chrome.storage.local.get(["lumendeskConfig", "aurapilotConfig"]);
  const next = { ...(cur.aurapilotConfig || {}), ...(cur.lumendeskConfig || {}), selectedDisplayId: apCfg.selectedDisplayId };
  await chrome.storage.local.set({ lumendeskConfig: next, aurapilotConfig: next });
};
for (const id of ["modelSel", "plannerModelSel", "domainModeSel", "modalitySel", "voiceSel", "fpsSel", "previewFpsSel", "qualSel", "rememberKeyChk", "videoChk", "micChk", "voiceInterruptChk", "toolsChk", "mcProChk"]) {
  $(id)?.addEventListener("change", () => {
    saveLiveSettings();
    if (id === "voiceInterruptChk" && isLive) {
      addMsg("sys", `Interrupt Live responses ${$("voiceInterruptChk").checked ? "ON" : "OFF"} (reconnect stream to sync server VAD).`);
    }
    if ((id === "mcProChk" || id === "domainModeSel") && isLive) {
      addMsg("sys", `Brain Mode updated — click End Stream & Start Stream to apply.`);
    }
  });
}
if ($("copyGridFrameBtn")) {
  $("copyGridFrameBtn").onclick = async () => {
    const btn = $("copyGridFrameBtn");
    const hint = $("shareHint");
    btn.textContent = "Capturing…";
    try {
      const did = $("displaySel").value;
      const res = await fetch(apBase() + `/frame.png?maxWidth=1280&grid=1&includeOverlay=true${did ? `&displayId=${did}` : ""}`, {
        headers: { Authorization: `Bearer ${cleanToken(apCfg.token)}` },
        cache: "no-store"
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const pngBlob = await res.blob();
      await navigator.clipboard.write([new ClipboardItem({ "image/png": pngBlob })]);
      btn.textContent = "Copied ✓";
      if (hint) hint.textContent = "20×20 Precision Grid copied! Paste (⌘V / Ctrl+V) into any AI chat.";
      setTimeout(() => (btn.textContent = "Copy 20×20 Grid"), 1600);
    } catch (err) {
      btn.textContent = "Copy 20×20 Grid";
      if (hint) hint.textContent = `Copy failed: ${err.message || err}`;
    }
  };
}
$("auraBtn").onclick = async () => {
  glowActive = !glowActive;
  await apFetch("POST", "/api/glow", { on: glowActive }).catch(() => {});
};
$("studioBtn").onclick = () => apFetch("POST", "/api/studio", {}).catch(() => {});
if ($("bankSafeBtn")) {
  $("bankSafeBtn").onclick = async () => {
    stopLive(false);
    isPaused = true;
    syncPauseBtn();
    await apFetch("POST", "/api/bank_safe", {}).catch(() => {});
    setStatus("Bank Safe ON — stream stopped, control paused, keys & RAM cleared!", "err");
    addMsg("sys", "Bank Safe activated — all control, overlays, keys & stream stopped.");
  };
}
$("stopBtn").onclick = async () => {
  if (isPaused) {
    await apFetch("POST", "/api/resume", {}).catch(() => {});
    isPaused = false;
  } else {
    await apFetch("POST", "/api/pause", {}).catch(() => {});
    isPaused = true;
  }
  syncPauseBtn();
  setStatus(isPaused ? "LumenDesk PAUSED" : "LumenDesk resumed", isPaused ? "err" : (isLive ? "live" : "idle"));
};

$("textForm").onsubmit = (e) => {
  e.preventDefault();
  const txt = $("textInput").value.trim();
  if (!txt) return;
  $("textInput").value = "";
  if (!ws || ws.readyState !== WebSocket.OPEN || !setupReady) {
    addMsg("err", "Start the Live Stream first before sending live messages.");
    return;
  }
  resetTurnBubbles();
  addMsg("user", txt);
  ws.send(JSON.stringify({ realtimeInput: { text: txt } }));
};

$("reflexForm").onsubmit = async (e) => {
  e.preventDefault();
  const cmd = $("reflexInput").value.trim();
  if (!cmd) return;
  $("reflexInput").value = "";
  try {
    const res = await apFetch("POST", "/api/reflex", { command: cmd });
    $("reflexStatus").textContent = `✓ ${res.detail || "Done"} (${res.latencyMs}ms)`;
  } catch (err) {
    $("reflexStatus").textContent = `✗ ${err.message || err}`;
  }
};

window.addEventListener("beforeunload", () => stopLive(false));

chrome.storage?.onChanged?.addListener((changes, area) => {
  if (area !== "local") return;
  const next = changes.lumendeskConfig?.newValue || changes.aurapilotConfig?.newValue;
  if (next) {
    apCfg = { ...apCfg, ...next };
    loadInitialConfig().catch(() => {});
  }
});

// Clickable All-Tools Explorer Modal (shows EVERY live schema + all 1,350 modular pack tools!)
window.__ldPackData = null;
window.__ldPackTotal = 0;
let selectedPackFilter = "__all__";

async function refreshToolCatalogBadge() {
  try {
    const res = await apFetch("GET", "/api/packs", null, 5000);
    if (res && res.ok) {
      window.__ldPackData = res;
      window.__ldPackTotal = Number(res.toolCount || 0);
      if ($("toolsBadge")) {
        $("toolsBadge").textContent = `${TOOL_DECLARATIONS.length} · ${window.__ldPackTotal.toLocaleString()} tools ▾`;
        $("toolsBadge").style.color = "#bfe5ff";
      }
    }
  } catch (_) {}
}

function renderToolsModal() {
  const listEl = $("toolsModalList");
  const chipsEl = $("toolsPackChips");
  const q = ($("toolsSearchInput")?.value || "").trim().toLowerCase();
  const data = window.__ldPackData;
  const packs = data?.packs || {};
  const packNames = Object.keys(packs).sort();

  const totalModular = Number(data?.toolCount || 0);
  $("toolsModalTitle").textContent = `All LumenDesk Tools (${TOOL_DECLARATIONS.length} Live + ${totalModular.toLocaleString()} Modular)`;
  $("toolsModalSub").textContent = `${TOOL_DECLARATIONS.length} direct WebSocket schemas + ${packNames.length} modular packs (${totalModular.toLocaleString()} tools) + run_workflow pipeline engine`;

  const makeChip = (id, label, count) => {
    const active = selectedPackFilter === id;
    const btn = document.createElement("button");
    btn.type = "button";
    btn.textContent = `${label} · ${count}`;
    btn.style.cssText = `padding:4px 9px;border-radius:999px;font-size:10.5px;cursor:pointer;border:1px solid ${active ? "#21d8f7" : "rgba(255,255,255,0.16)"};background:${active ? "rgba(24,148,245,0.32)" : "rgba(255,255,255,0.06)"};color:#eef6ff;`;
    btn.onclick = () => { selectedPackFilter = id; renderToolsModal(); };
    return btn;
  };
  chipsEl.innerHTML = "";
  chipsEl.appendChild(makeChip("__all__", "All", TOOL_DECLARATIONS.length + totalModular));
  chipsEl.appendChild(makeChip("__live__", "Live Schemas", TOOL_DECLARATIONS.length));
  for (const pk of packNames) chipsEl.appendChild(makeChip(pk, pk, packs[pk]?.count || 0));

  const rows = [];
  if (selectedPackFilter === "__all__" || selectedPackFilter === "__live__") {
    for (const d of TOOL_DECLARATIONS) {
      if (!q || d.name.toLowerCase().includes(q) || (d.description || "").toLowerCase().includes(q)) {
        rows.push({ name: d.name, pack: "live_schema", desc: d.description || "Direct Gemini Live tool", isPack: false });
      }
    }
  }
  for (const pk of packNames) {
    if (selectedPackFilter !== "__all__" && selectedPackFilter !== pk) continue;
    for (const tn of packs[pk]?.tools || []) {
      if (!q || tn.toLowerCase().includes(q) || pk.toLowerCase().includes(q)) {
        rows.push({ name: tn, pack: pk, desc: `Pack: ${pk} (run via run_pack_tool)`, isPack: true });
      }
    }
  }

  listEl.innerHTML = "";
  const shown = rows.slice(0, 400);
  for (const item of shown) {
    const card = document.createElement("div");
    card.style.cssText = "padding:8px 10px;border-radius:12px;background:rgba(8,12,22,0.72);border:1px solid rgba(137,201,248,0.18);display:flex;flex-direction:column;gap:4px;";
    const top = document.createElement("div");
    top.style.cssText = "display:flex;align-items:center;justify-content:space-between;gap:6px;";
    const nm = document.createElement("code");
    nm.style.cssText = "font-size:11px;color:#bfe5ff;word-break:break-all;";
    nm.textContent = item.name;
    const tag = document.createElement("span");
    tag.style.cssText = "font-size:9.5px;padding:2px 6px;border-radius:999px;background:rgba(24,148,245,0.2);color:#89c9f8;white-space:nowrap;";
    tag.textContent = item.pack;
    top.append(nm, tag);
    const ds = document.createElement("div");
    ds.style.cssText = "font-size:10.5px;color:rgba(220,235,255,0.68);";
    ds.textContent = item.desc.slice(0, 105);
    const cp = document.createElement("button");
    cp.type = "button";
    cp.textContent = "Copy Name";
    cp.style.cssText = "align-self:flex-start;margin-top:2px;padding:2px 7px;font-size:10px;border-radius:8px;border:1px solid rgba(255,255,255,0.18);background:rgba(255,255,255,0.06);color:#fff;cursor:pointer;";
    cp.onclick = () => { navigator.clipboard?.writeText(item.name).catch(() => {}); cp.textContent = "Copied ✓"; setTimeout(() => (cp.textContent = "Copy Name"), 900); };
    card.append(top, ds, cp);
    listEl.appendChild(card);
  }
  if (rows.length > shown.length) {
    const more = document.createElement("div");
    more.style.cssText = "grid-column:1/-1;text-align:center;font-size:11px;color:#89c9f8;padding:8px;";
    more.textContent = `Showing first ${shown.length} of ${rows.length} matches — type above to narrow search!`;
    listEl.appendChild(more);
  }
}

async function openToolsModal() {
  if (!$("toolsModal")) return;
  $("toolsModal").style.display = "flex";
  if (!window.__ldPackData) await refreshToolCatalogBadge();
  renderToolsModal();
  $("toolsSearchInput")?.focus();
}
function closeToolsModal() {
  if ($("toolsModal")) $("toolsModal").style.display = "none";
}
if ($("toolsBadge")) {
  $("toolsBadge").addEventListener("click", openToolsModal);
  $("toolsBadge").addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); openToolsModal(); } });
}
if ($("closeToolsModalBtn")) $("closeToolsModalBtn").onclick = closeToolsModal;
if ($("toolsModal")) $("toolsModal").addEventListener("click", (e) => { if (e.target.id === "toolsModal") closeToolsModal(); });
if ($("toolsSearchInput")) $("toolsSearchInput").addEventListener("input", renderToolsModal);
window.addEventListener("keydown", (e) => { if (e.key === "Escape") closeToolsModal(); });

// Built-In FIDE Chess Arena bindings
if ($("chessBtn")) $("chessBtn").onclick = () => window.LumenChess?.open();
if ($("closeChessBtn")) $("closeChessBtn").onclick = () => window.LumenChess?.close();
if ($("chessNewBtn")) $("chessNewBtn").onclick = () => window.LumenChess?.newGame(false);
if ($("chess960Btn")) $("chess960Btn").onclick = () => window.LumenChess?.newGame(true);
if ($("chessHintBtn")) $("chessHintBtn").onclick = () => window.LumenChess?.hint();
if ($("chessUndoBtn")) $("chessUndoBtn").onclick = () => window.LumenChess?.undo();
if ($("chessFlipBtn")) $("chessFlipBtn").onclick = () => window.LumenChess?.flip();
if ($("chessDrawBtn")) $("chessDrawBtn").onclick = () => window.LumenChess?.offerDraw();
if ($("chessResignBtn")) $("chessResignBtn").onclick = () => window.LumenChess?.resign();
window.__ldOnChessMove = (info) => {
  if (isLive && setupReady && ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify({ realtimeInput: { text: `[Chess Arena]: I just played ${info.san} (eval ${(info.evalCp/100).toFixed(2)}${info.book ? ", book" : ""}${info.result ? `, GAME OVER: ${info.result.reason}` : ""}). Give 1 crisp grandmaster coaching sentence!` } }));
  }
};

loadInitialConfig().then(() => refreshToolCatalogBadge()).catch((e) => setStatus(String(e.message || e), "err")).finally(() => previewPump());

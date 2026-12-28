# AuraPilot Bridge — Chrome Extension

Connect **Gemini**, **Google AI Studio**, **ChatGPT**, **Claude**, **Grok**, **DeepSeek**, and **Perplexity** directly to your local **AuraPilot 3.0** engine (`127.0.0.1:47921`) for fast mouse, keyboard, Game Mode, live screen vision, voice, and sub-10ms local reflex execution — no MCP desktop restart required.

## Install (30 seconds)

1. Open `chrome://extensions` (works in Chrome, Brave, Arc, and Edge).
2. Turn **ON** **Developer mode** (top right).
3. Click **Load unpacked** and select this `chrome-extension/` folder.
4. Click the **AuraPilot Bridge** icon in your Chrome toolbar.
5. Copy your local token on macOS:
   ```bash
   cat ~/.aurapilot/token | pbcopy
   ```
   Paste it into **Local Connection** → click **Save**.

## Real-Time Video Streaming vs. Web Chat Attachments

`gemini.google.com`, `chatgpt.com`, `claude.ai`, `grok.com`, and `chat.deepseek.com` web chat inputs **only accept single image attachments per message** — no browser extension can turn a regular web chat box into a live video stream.

For **true real-time continuous screen streaming + 2-way voice + instant tool calling**:
1. Click **Stream** on the floating dock (or **Open Gemini Live 1 Stream** in the popup) to open `live.html`.
2. Paste your free-tier or paid **Google AI Studio API key** (stored locally in `chrome.storage.local` only — your AuraPilot token is already paired automatically).
3. Click **Start Real-Time Live Stream** — AuraPilot streams continuous JPEG frames (`0.5 / 1 / 2 FPS`) over the official **Gemini Live 1 WebSocket (`v1beta BidiGenerateContent`)** alongside optional live mic audio and direct macOS control tool calls.

## How to Use with Any Browser AI Chat

1. Open **Gemini**, **ChatGPT**, **Claude**, **Grok**, **DeepSeek**, **Perplexity**, or **AI Studio**.
2. Click **Tools** on the floating **AuraPilot** glass dock (or press **`Alt + A`**) and hit Send — this teaches the AI your ```` ```aurapilot ```` tool format.
3. Ask the AI anything (e.g., *"open Safari"*, *"take a screenshot"*, *"walk forward and jump"*, *"open Notes and write a quick reminder"*).
4. Every ```` ```aurapilot ```` block renders an inline **▶ Run / Skip** card right below it (or executes automatically when **Auto ON** is toggled).
5. Click **Snap** anytime to attach a live screen capture straight into the AI chat.

## Security Model

- Token lives exclusively inside `chrome.storage.local` in the extension background service worker (never exposed to webpage JavaScript).
- **Ask-First** safety mode is ON by default — toggle **Auto ON** only when you want hands-free execution.
- Global emergency stop works anytime (`Stop` button or **`Control + Option + Command + Escape`**).

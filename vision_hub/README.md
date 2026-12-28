# LumenDesk Vision Hub

Switch freely between **11 modes** across Zero-API local control, browser AI, offline models, and optional cloud APIs:

| Mode | Command / Surface | API Key? | Best For |
| --- | --- | --- | --- |
| **browser_watch** | Chrome dock (`Watch`) | No | Draft-safe motion-triggered frames (10×10 grid) in any free AI chat |
| **aistudio_live** | Popup (`AI Studio Share`) | No | Free Google AI Studio Live Screen Share + local `<10ms` Voice Mic |
| **macros** | Popup (`● Record`) | No | Record desktop clicks/reflexes once, replay locally with zero AI |
| **reflex** | `python3 vision_hub/vision_hub.py --mode reflex` | No | Instant `<10ms` local commands |
| **ollama** | `python3 vision_hub/vision_hub.py --mode ollama --goal "..."` | No | 100% offline local vision |
| **lmstudio** | `python3 vision_hub/vision_hub.py --mode lmstudio --goal "..."` | No | 100% offline local vision |
| **gemini** | `GEMINI_API_KEY=... python3 vision_hub/vision_hub.py --mode gemini --goal "..."` | Opt. key | Fast Gemini REST vision loop |
| **groq** | `GROQ_API_KEY=... python3 vision_hub/vision_hub.py --mode groq --goal "..."` | Opt. key | Ultra-fast Groq vision inference |
| **openrouter** | `OPENROUTER_API_KEY=... python3 vision_hub/vision_hub.py --mode openrouter --goal "..."` | Opt. key | Claude / GPT / Gemini / Qwen / DeepSeek switcher |
| **openai** | `OPENAI_API_KEY=... python3 vision_hub/vision_hub.py --mode openai --goal "..."` | Opt. key | GPT-4o / GPT-4o-mini |
| **gemini_live** | Extension → `API Stream (Opt.)` (`live.html`) | Opt. key | Real-time WebSocket stream + 3× Zoom-Verify tool calling |

# AuraPilot Vision Hub

Switch freely between **8 live vision & control backends** — browser AI, free live screen share, offline local models, ultra-fast cloud APIs, desktop MCP, `<10ms` local reflexes, or automatic hybrid routing:

| Mode | Command | API Key? | Best For |
| --- | --- | --- | --- |
| **reflex** | `python3 vision_hub/vision_hub.py --mode reflex` | No | Instant `<10ms` local voice/keyboard commands |
| **ollama** | `python3 vision_hub/vision_hub.py --mode ollama --goal "..."` | No | 100% private offline vision (Ollama `127.0.0.1:11434`) |
| **lmstudio** | `python3 vision_hub/vision_hub.py --mode lmstudio --goal "..."` | No | 100% private offline vision (LM Studio `127.0.0.1:1234`) |
| **gemini** | `GEMINI_API_KEY=... python3 vision_hub/vision_hub.py --mode gemini --goal "..."` | Free tier | Fast cloud vision + tool loop |
| **groq** | `GROQ_API_KEY=... python3 vision_hub/vision_hub.py --mode groq --goal "..."` | Free tier | Ultra-fast vision inference |
| **openrouter** | `OPENROUTER_API_KEY=... python3 vision_hub/vision_hub.py --mode openrouter --goal "..."` | Key | Switch between Claude, GPT, Gemini, Qwen, DeepSeek |
| **openai** | `OPENAI_API_KEY=... python3 vision_hub/vision_hub.py --mode openai --goal "..."` | Key | GPT-4o / GPT-4o-mini |
| **hybrid** | `python3 vision_hub/vision_hub.py --mode hybrid --goal "..."` | Auto | Tries `<10ms` reflex first, then Ollama → Gemini → Groq → OpenRouter → OpenAI |

List all modes anytime:

```bash
python3 vision_hub/vision_hub.py --list
```

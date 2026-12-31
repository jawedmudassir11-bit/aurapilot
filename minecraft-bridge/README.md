# LumenDesk Minecraft Direct Integration (Zero Slow Clicking!)

Stop making the AI slowly press `/` and eyeball buttons inside Minecraft! Use **one of these 3 official direct integrations** on **your own singleplayer worlds or local server**:

## Option 1 — Instant Drop-In Datapack (Easiest · Works in Singleplayer!)
LumenDesk can install **`lumendesk_mc_pack`** directly into your world's `datapacks/` folder in 1 call (`mc_install_datapack` or `POST /api/mc/install_datapack`):
- **macOS:** `~/Library/Application Support/minecraft/saves/<YourWorld>/datapacks/lumendesk_mc_pack`
- **Windows:** `%APPDATA%\.minecraft\saves\<YourWorld>\datapacks\lumendesk_mc_pack`

Run `/reload` once inside your world (cheats/commands enabled), then enjoy instant commands:
- `/function lumendesk:starter_kit` — stone tools, bed, shield, water bucket, torches, steak
- `/function lumendesk:safe_shelter` — instant 7×7 lit spider-proof cobble shelter with door, table, furnace, chest
- `/function lumendesk:mine_base` — underground staging base with chest, furnace, table, torches
- `/function lumendesk:day_clear` — daytime + clear weather
- `/function lumendesk:night_vision` — 10-minute Night Vision
- `/function lumendesk:nether_prep` — iron pick, shield, flint & steel, gold boots, cobble, fire-res potions
- `/function lumendesk:boss_prep` — diamond sword, bow, arrows, water bucket, golden apples, pearls, slow-falling
- `/function lumendesk:heal_feed` — full health & saturation

## Option 2 — Direct Local RCON (<5ms · Zero Chat Typing!)
For your own local Paper/Spigot/Vanilla/LAN server, set in `server.properties`:
```properties
enable-rcon=true
rcon.port=25575
rcon.password=CHANGE_THIS_TO_YOUR_SECRET
```
Save credentials locally (never commit!): `~/.lumendesk/mc_rcon.json`:
```json
{"host": "127.0.0.1", "port": 25575, "password": "CHANGE_THIS_TO_YOUR_SECRET"}
```
Then **LumenDesk Stream AI** calls `mc_rcon_cmd("fill ~-3 ~ ~-3 ~3 ~3 ~3 stone hollow")` directly over TCP in **<5ms** — zero opening chat, zero mis-clicks!

## Option 3 — Autonomous Bot / Pathfinding (Singleplayer & Permitted Servers Only)
For hands-free mining, farming, and building inside your own world, install a standard client/bot like **Baritone** (Fabric) or **Mineflayer** (`npm i mineflayer`) — strictly for singleplayer/private worlds where allowed.

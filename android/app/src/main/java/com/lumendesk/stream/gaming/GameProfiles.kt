package com.lumendesk.stream.gaming

import android.content.Context
import org.json.JSONObject
import java.util.Locale

data class GameProfile(
    val id: String,
    val title: String,
    val packageHint: String,
    val playbook: String
)

/**
 * Legitimate Pro Game Playbooks & Touch-Profile Calibration (Minecraft, Roblox, Geometry Dash,
 * Candy Crush, Call of Duty Mobile). Zero cheats, zero memory editing, zero anti-cheat circumvention!
 */
object GameProfiles {
    val ALL: List<GameProfile> = listOf(
        GameProfile(
            id = "auto",
            title = "Auto",
            packageHint = "",
            playbook = ""
        ),
        GameProfile(
            id = "minecraft",
            title = "Minecraft",
            packageHint = "mojang.minecraft",
            playbook = """
                GAME PLAYBOOK — MINECRAFT PRO (MOBILE / TOUCH):
                - Use `minecraft_command(command)` to open chat, type verified slash syntax, and tap Send automatically!
                - Exact commands: `/fill ~-4 ~ ~-4 ~4 ~4 ~4 spruce_planks hollow`, `/setblock ~ ~ ~2 oak_door`, `/tp @s <x> <y> <z>`, `/time set day`, `/weather clear`, `/give @s iron_pickaxe 1`, `/give @s torch 64`, `/gamemode survival|creative`.
                - Survival loop: wood → planks → crafting table → stone tools → furnace → torches → enclosed shelter & bed before night; Iron `Y=16`, Diamonds `Y=-59`, never dig straight down; water bucket MLG saves & shield offhand.
                - Use `hold_joystick` (`continueStroke` smooth thumbstick hold!) for steady movement, `multi_touch_move` for move+look, `long_press` for mining, and `rapid_tap` for combat/placing.
            """.trimIndent()
        ),
        GameProfile(
            id = "roblox",
            title = "Roblox",
            packageHint = "roblox.client",
            playbook = """
                GAME PLAYBOOK — ROBLOX PRO:
                - Read game UI menus via `ocr_scan` / `click_ocr_text` since Roblox renders custom canvas buttons invisible to AccessibilityNodeInfo!
                - For obbies/parkour: judge jump edge distance carefully, use `hold_joystick` (left thumbstick zone ~`0.16, 0.72`) paired with calibrated Jump button taps, and adjust camera view smoothly via right-side `swipe`.
                - For simulators/tycoons: prioritize high-multiplier upgrades, rebirth thresholds, and safe AFK-free menu navigation using `rapid_tap` on collect/upgrade pads.
            """.trimIndent()
        ),
        GameProfile(
            id = "geometry_dash",
            title = "Geometry Dash",
            packageHint = "geometry",
            playbook = """
                GAME PLAYBOOK — GEOMETRY DASH (COACHING & PRACTICE):
                - Note honest AI latency (~1s+ cloud round-trip): DO NOT pretend to hit millisecond live spikes autonomously — instead coach rhythm patterns, jump/pad/orb timings, ship/wave gravity transitions, and Practice Mode checkpoint placement!
                - Help navigate level search, practice mode toggles, icon kit, and attempt analysis using `ocr_scan` / `zoom_crop` + crisp `tap`.
            """.trimIndent()
        ),
        GameProfile(
            id = "candy_crush",
            title = "Candy Crush",
            packageHint = "candycrush",
            playbook = """
                GAME PLAYBOOK — CANDY CRUSH PRO (MATCH-3 STRATEGY):
                - ALWAYS inspect the full board carefully (call `deep_think_plan` for hard levels or low move counts!).
                - Move Priority (highest value first):
                  1. **5-in-a-row → Color Bomb** (combine Color Bomb + Striped/Wrapped for board-clearing cascades!)
                  2. **L / T shape → Wrapped Candy** (double-blast blockers & jelly)
                  3. **4-in-a-row → Striped Candy** (aim toward locked rows/columns or ingredients)
                  4. **Bottom-of-board matches** when no special exists (maximizes gravity cascade odds!)
                  5. Always attack **remaining level objective** (jelly/chocolate/ingredients/licorice) before random matches!
                - Use `zoom_crop` on ambiguous tile colors before swapping via `swipe(from_nx, from_ny, to_nx, to_ny, 200)`.
            """.trimIndent()
        ),
        GameProfile(
            id = "cod_mobile",
            title = "COD Mobile",
            packageHint = "activision.callofduty",
            playbook = """
                GAME PLAYBOOK — CALL OF DUTY: MOBILE (LEGITIMATE PRO COACH):
                - Strict fair-play rule: NEVER offer aimbots, auto-fire bots, macro recoil exploits, or ranked multiplayer automation — competitive ToS forbids synthetic input!
                - Act as an elite **live coach & menu assistant**: advise on 3/4-finger claw HUD layout, sensitivity tuning, meta weapon loadouts & Gunsmith attachments, scorestreaks, hardpoint/domination rotations, S&D timings, and Battle Royale zone positioning!
                - Help with settings, loadout screens, and graphics optimization (`Frame Rate: Max`, clean HUD opacity) via normal menu navigation (`ocr_scan` / `click_ocr_text`).
            """.trimIndent()
        )
    )

    fun byId(id: String): GameProfile =
        ALL.firstOrNull { it.id == id.lowercase(Locale.US) } ?: ALL.first()

    fun detectForPackage(pkg: String): GameProfile? {
        val p = pkg.lowercase(Locale.US)
        return ALL.firstOrNull { it.packageHint.isNotEmpty() && p.contains(it.packageHint) }
    }
}

/** Persists per-game calibrated touch button coordinates (joystick, look, jump, action, chat, send). */
class GameCalibrationStore(context: Context) {
    private val prefs = context.getSharedPreferences("lumendesk_game_cal", Context.MODE_PRIVATE)

    fun saveControl(gameId: String, control: String, nx: Float, ny: Float): JSONObject {
        val all = loadAll()
        val g = all.optJSONObject(gameId.lowercase(Locale.US)) ?: JSONObject()
        g.put(
            control.lowercase(Locale.US),
            JSONObject().put("nx", nx.coerceIn(0f, 1f)).put("ny", ny.coerceIn(0f, 1f))
        )
        all.put(gameId.lowercase(Locale.US), g)
        prefs.edit().putString("cal_json", all.toString()).apply()
        return JSONObject().put("ok", true).put("game", gameId).put("control", control).put("nx", nx).put("ny", ny)
    }

    fun getControlsJson(gameId: String): JSONObject {
        val g = loadAll().optJSONObject(gameId.lowercase(Locale.US)) ?: JSONObject()
        return JSONObject().put("ok", true).put("game", gameId).put("controls", g)
    }

    fun getControl(gameId: String, control: String): Pair<Float, Float>? {
        val obj = loadAll().optJSONObject(gameId.lowercase(Locale.US))?.optJSONObject(control.lowercase(Locale.US)) ?: return null
        return obj.optDouble("nx").toFloat() to obj.optDouble("ny").toFloat()
    }

    private fun loadAll(): JSONObject = try {
        JSONObject(prefs.getString("cal_json", "{}").orEmpty())
    } catch (_: Throwable) { JSONObject() }
}

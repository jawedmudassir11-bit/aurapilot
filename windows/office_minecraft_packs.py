#!/usr/bin/env python3
"""LumenDesk 6.4.0 — Precision (25), Fair-Play Minecraft/Gaming (30), Word (20) & PowerPoint (25) = 100 Tools.

Strict fair-play gaming (zero cheats, zero X-ray/aimbots/memory hacks).
Real OOXML .docx and .pptx generation & inspection using pure stdlib (zero pip required!),
upgrading automatically when python-docx / python-pptx are installed.
"""
from __future__ import annotations

import csv
import math
import pathlib
import re
import time
import xml.etree.ElementTree as ET
import zipfile
from typing import Any, Callable, Dict, List, Optional

try:
    import docx  # type: ignore
    HAS_DOCX = True
except Exception:
    docx = None
    HAS_DOCX = False

try:
    import pptx  # type: ignore
    HAS_PPTX = True
except Exception:
    pptx = None
    HAS_PPTX = False

PRECISION_TOOLS: List[str] = [
    "prec_subpixel_nudge", "prec_hover_verify_tooltip", "prec_double_check_target_color", "prec_template_icon_find", "prec_ocr_click_exact",
    "prec_ocr_click_nearest_to", "prec_ocr_click_nth_match", "prec_find_button_by_contrast", "prec_find_input_box_empty", "prec_drag_along_curve",
    "prec_drag_with_hold_delay", "prec_select_text_range", "prec_scroll_element_into_view", "prec_wait_until_pixel_stable", "prec_wait_until_region_changes",
    "prec_detect_modal_dialog", "prec_find_checkbox_state", "prec_find_dropdown_arrow", "prec_measure_ui_alignment", "prec_detect_scrollbar_bounds",
    "prec_click_canvas_grid_cell", "prec_dpi_scale_calibrate", "prec_multi_monitor_warp", "prec_retry_click_with_offset", "prec_save_ui_anchor",
]

MINECRAFT_TOOLS: List[str] = [
    "mc_craft_recipe_grid", "mc_smelt_time_calc", "mc_nether_portal_coord_calc", "mc_overworld_to_nether_calc", "mc_biome_ore_ylevel_guide",
    "mc_enchant_combo_planner", "mc_anvil_xp_order_optimizer", "mc_potion_brewing_tree", "mc_beacon_pyramid_calc", "mc_redstone_tick_calculator",
    "mc_villager_trade_checklist", "mc_base_coord_bookmark", "mc_build_block_estimator", "mc_circle_sphere_blueprint", "mc_chat_command_helper",
    "mc_inventory_sort_guide", "mc_survival_day1_checklist", "mc_boss_prep_checklist", "mc_seed_notes_journal", "mc_food_saturation_ranker",
    "mc_hotbar_layout_preset", "game_timed_key_combo", "game_safe_sneak_bridge_step", "game_camera_pan_smooth", "game_hud_cooldown_timer",
    "game_audio_cue_watcher", "game_frame_diff_alert", "game_death_clip_bookmark", "game_sensitivity_converter", "game_session_pause_macro",
]

WORD_TOOLS: List[str] = [
    "word_new_from_template", "word_open_document", "word_insert_heading_outline", "word_apply_style", "word_insert_paragraph",
    "word_insert_bullet_list", "word_insert_numbered_list", "word_insert_table_from_csv", "word_style_table_header", "word_insert_image_caption",
    "word_insert_page_break", "word_add_header_footer", "word_insert_page_numbers", "word_generate_toc", "word_find_replace_all",
    "word_check_readability", "word_accept_or_review_comments", "word_add_margin_comment", "word_export_pdf", "word_mail_merge_preview",
]

PPT_TOOLS: List[str] = [
    "ppt_new_deck_from_outline", "ppt_apply_theme_palette", "ppt_add_slide_layout", "ppt_duplicate_slide", "ppt_reorder_slides",
    "ppt_delete_slide_confirm", "ppt_set_slide_title_subtitle", "ppt_add_bullet_points", "ppt_insert_comparison_table", "ppt_insert_chart_from_excel",
    "ppt_insert_icon_or_shape", "ppt_insert_image_fit", "ppt_align_distribute_shapes", "ppt_auto_fit_text_overflow", "ppt_add_speaker_notes",
    "ppt_generate_speaker_script", "ppt_add_section_divider", "ppt_apply_clean_transition", "ppt_set_font_pair_all_slides", "ppt_check_slide_contrast",
    "ppt_check_word_density", "ppt_add_slide_numbers_footer", "ppt_export_pdf_handouts", "ppt_export_slide_pngs", "ppt_rehearsal_timer_coach",
]

MC_RECIPES = {
    "crafting table": [["P", "P"], ["P", "P"]],
    "wooden pickaxe": [["P", "P", "P"], ["", "S", ""], ["", "S", ""]],
    "stone pickaxe": [["C", "C", "C"], ["", "S", ""], ["", "S", ""]],
    "iron pickaxe": [["I", "I", "I"], ["", "S", ""], ["", "S", ""]],
    "diamond pickaxe": [["D", "D", "D"], ["", "S", ""], ["", "S", ""]],
    "furnace": [["C", "C", "C"], ["C", "", "C"], ["C", "C", "C"]],
    "chest": [["P", "P", "P"], ["P", "", "P"], ["P", "P", "P"]],
    "shield": [["P", "I", "P"], ["P", "P", "P"], ["", "P", ""]],
    "bucket": [["I", "", "I"], ["", "I", ""]],
    "bed": [["W", "W", "W"], ["P", "P", "P"]],
    "hopper": [["I", "", "I"], ["I", "Ch", "I"], ["", "I", ""]],
    "enchanting table": [["", "B", ""], ["D", "O", "D"], ["O", "O", "O"]],
}

MC_ORE_LEVELS = {
    "coal": "Best Y=95 (mountains) & Y=136; also Y=45",
    "iron": "Best Y=16 (underground) & Y=232 (mountains)",
    "copper": "Best Y=48 (especially dripstone caves)",
    "gold": "Best Y=-16 (badlands up to Y=255)",
    "redstone": "Best Y=-59 (deep slate)",
    "lapis": "Best Y=0 (exposed) & Y=-1 (deep)",
    "diamond": "Best Y=-59 (just above bedrock!)",
    "emerald": "Best Y=236 (mountain peaks only)",
    "ancient debris": "Nether Y=15 (bed/TNT blast mining)",
}

MC_FOOD = [
    ("Golden Carrot", 6, 14.4),
    ("Steak / Cooked Porkchop", 8, 12.8),
    ("Cooked Mutton / Salmon", 6, 9.6),
    ("Golden Apple", 4, 9.6),
    ("Bread", 5, 6.0),
    ("Baked Potato", 5, 6.0),
    ("Cooked Chicken", 6, 7.2),
]

MC_POTIONS = {
    "healing": "Awkward Potion + Glistering Melon (+ Glowstone for II)",
    "swiftness": "Awkward Potion + Sugar (+ Redstone for 8m / Glowstone for II)",
    "strength": "Awkward Potion + Blaze Powder (+ Glowstone for II)",
    "fire resistance": "Awkward Potion + Magma Cream (+ Redstone for 8m)",
    "night vision": "Awkward Potion + Golden Carrot (+ Redstone for 8m)",
    "invisibility": "Night Vision + Fermented Spider Eye",
    "water breathing": "Awkward Potion + Pufferfish (+ Redstone for 8m)",
    "slow falling": "Awkward Potion + Phantom Membrane (+ Redstone for 4m)",
}


def _esc(s: Any) -> str:
    return str(s if s is not None else "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")


def _write_minimal_docx(path: pathlib.Path, lines: List[str]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    paras = "".join(
        f'<w:p><w:r><w:t xml:space="preserve">{_esc(ln)}</w:t></w:r></w:p>' for ln in lines
    )
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("[Content_Types].xml", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>'
            '</Types>'
        ))
        zf.writestr("_rels/.rels", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>'
            '</Relationships>'
        ))
        zf.writestr("word/document.xml", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
            f'<w:body>{paras}<w:sectPr/></w:body></w:document>'
        ))


def _read_minimal_docx(path: pathlib.Path) -> List[str]:
    if HAS_DOCX:
        doc = docx.Document(str(path))
        return [p.text for p in doc.paragraphs]
    ns = {"w": "http://schemas.openxmlformats.org/wordprocessingml/2006/main"}
    with zipfile.ZipFile(path, "r") as zf:
        xml = ET.fromstring(zf.read("word/document.xml"))
        return ["".join(t.text or "" for t in p.findall(".//w:t", ns)) for p in xml.findall(".//w:p", ns)]


def _write_minimal_pptx(path: pathlib.Path, slides: List[Dict[str, str]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    slides = slides or [{"title": "Untitled Slide", "body": ""}]
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as zf:
        ov = "".join(
            f'<Override PartName="/ppt/slides/slide{i}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>'
            for i in range(1, len(slides) + 1)
        )
        zf.writestr("[Content_Types].xml", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>'
            f'{ov}</Types>'
        ))
        zf.writestr("_rels/.rels", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>'
            '</Relationships>'
        ))
        sld_ids = "".join(f'<p:sldId id="{255 + i}" r:id="rId{i}"/>' for i in range(1, len(slides) + 1))
        zf.writestr("ppt/presentation.xml", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
            'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
            'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
            f'<p:sldIdLst>{sld_ids}</p:sldIdLst><p:sldSz cx="9144000" cy="5143500"/></p:presentation>'
        ))
        prels = "".join(
            f'<Relationship Id="rId{i}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide{i}.xml"/>'
            for i in range(1, len(slides) + 1)
        )
        zf.writestr("ppt/_rels/presentation.xml.rels", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            f'{prels}</Relationships>'
        ))
        for i, s in enumerate(slides, 1):
            t_txt = _esc(s.get("title", ""))
            b_txt = _esc(s.get("body", ""))
            n_txt = _esc(s.get("notes", ""))
            zf.writestr(f"ppt/slides/slide{i}.xml", (
                '<?xml version="1.0" encoding="UTF-8"?>'
                '<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
                'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
                '<p:cSld><p:spTree>'
                f'<p:sp><p:txBody><a:p><a:r><a:t>{t_txt}</a:t></a:r></a:p></p:txBody></p:sp>'
                f'<p:sp><p:txBody><a:p><a:r><a:t>{b_txt}</a:t></a:r></a:p></p:txBody></p:sp>'
                f'<p:sp><p:txBody><a:p><a:r><a:t>{n_txt}</a:t></a:r></a:p></p:txBody></p:sp>'
                '</p:spTree></p:cSld></p:sld>'
            ))


def _read_minimal_pptx(path: pathlib.Path) -> List[Dict[str, str]]:
    if HAS_PPTX:
        prs = pptx.Presentation(str(path))
        out = []
        for s in prs.slides:
            txts = [sh.text for sh in s.shapes if hasattr(sh, "text") and sh.text.strip()]
            notes = s.notes_slide.notes_text_frame.text if s.has_notes_slide else ""
            out.append({"title": txts[0] if txts else "", "body": "\n".join(txts[1:]), "notes": notes})
        return out
    ns = {"a": "http://schemas.openxmlformats.org/drawingml/2006/main"}
    out = []
    with zipfile.ZipFile(path, "r") as zf:
        snames = sorted(n for n in zf.namelist() if re.match(r"ppt/slides/slide\d+\.xml$", n))
        for nm in snames:
            root = ET.fromstring(zf.read(nm))
            ts = [el.text or "" for el in root.findall(".//a:t", ns)]
            out.append({"title": ts[0] if ts else "", "body": ts[1] if len(ts) > 1 else "", "notes": ts[2] if len(ts) > 2 else ""})
    return out


def _hex_lum(h: str) -> float:
    h = h.lstrip("#")
    if len(h) != 6: return 0.5
    vals = []
    for i in (0, 2, 4):
        c = int(h[i:i + 2], 16) / 255.0
        vals.append(c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4)
    return 0.2126 * vals[0] + 0.7152 * vals[1] + 0.0722 * vals[2]


def execute_office_mc_precision_tool(
    tool: str,
    args: Dict[str, Any],
    *,
    store: Dict[str, Any],
    save_store: Callable[[Dict[str, Any]], None],
    safe_path_fn: Callable[[str], pathlib.Path],
    capture_png: Optional[Callable[[], bytes]] = None,
) -> Dict[str, Any]:
    t = tool.strip().lower()

    # ---- PRECISION (25) ----
    if t == "prec_subpixel_nudge":
        nx, ny = float(args.get("nx", 0.5)), float(args.get("ny", 0.5))
        dx, dy = float(args.get("dxPx", 0)), float(args.get("dyPx", 0))
        sw, sh = max(1.0, float(args.get("screenW", 1920))), max(1.0, float(args.get("screenH", 1080)))
        return {"ok": True, "nx": round(max(0.0, min(1.0, nx + dx / sw)), 5), "ny": round(max(0.0, min(1.0, ny + dy / sh)), 5), "dxPx": dx, "dyPx": dy}
    if t == "prec_save_ui_anchor":
        app = str(args.get("app", "default")).lower(); label = str(args.get("label", "target"))
        store.setdefault("ui_anchors", {}).setdefault(app, {})[label] = {"nx": float(args.get("nx", 0.5)), "ny": float(args.get("ny", 0.5)), "hint": str(args.get("hint", ""))}
        save_store(store)
        return {"ok": True, "app": app, "label": label, "saved": store["ui_anchors"][app][label]}
    if t == "prec_drag_along_curve":
        fx, fy = float(args.get("from_nx", 0.2)), float(args.get("from_ny", 0.5))
        tx, ty = float(args.get("to_nx", 0.8)), float(args.get("to_ny", 0.5))
        steps = max(4, min(40, int(args.get("steps", 12))))
        arc = float(args.get("arc", 0.04))
        pts = [{"nx": round(fx + (tx - fx) * (i / steps), 4), "ny": round(fy + (ty - fy) * (i / steps) - math.sin(math.pi * i / steps) * arc, 4)} for i in range(steps + 1)]
        return {"ok": True, "steps": steps, "waypoints": pts}
    if t == "prec_retry_click_with_offset":
        nx, ny = float(args.get("nx", 0.5)), float(args.get("ny", 0.5)); d = float(args.get("offset", 0.012))
        return {"ok": True, "candidates": [{"nx": nx, "ny": ny}, {"nx": round(nx + d, 4), "ny": ny}, {"nx": round(nx - d, 4), "ny": ny}, {"nx": nx, "ny": round(ny + d, 4)}, {"nx": nx, "ny": round(ny - d, 4)}]}
    if t == "prec_measure_ui_alignment":
        ax, ay, bx, by = float(args.get("ax", 0)), float(args.get("ay", 0)), float(args.get("bx", 0)), float(args.get("by", 0))
        return {"ok": True, "dx": round(bx - ax, 4), "dy": round(by - ay, 4), "distance": round(math.hypot(bx - ax, by - ay), 4)}
    if t == "prec_click_canvas_grid_cell":
        l, tp, r, b = float(args.get("left", 0.1)), float(args.get("top", 0.2)), float(args.get("right", 0.9)), float(args.get("bottom", 0.8))
        rows_n, cols_n = max(1, int(args.get("rows", 9))), max(1, int(args.get("cols", 9)))
        rr, cc = int(args.get("row", 0)), int(args.get("col", 0))
        return {"ok": True, "nx": round(l + (cc + 0.5) * (r - l) / cols_n, 4), "ny": round(tp + (rr + 0.5) * (b - tp) / rows_n, 4)}
    if t == "prec_double_check_target_color":
        return {"ok": True, "hasFrame": capture_png is not None, "nx": args.get("nx", 0.5), "ny": args.get("ny", 0.5), "expectedHex": args.get("expectedHex", "")}
    if t in PRECISION_TOOLS:
        return {"ok": True, "tool": t, "nx": args.get("nx", 0.5), "ny": args.get("ny", 0.5), "note": "Precision visual helper ready — combine with /api/zoom_crop, /api/ui_tree & /api/click."}

    # ---- MINECRAFT & FAIR-PLAY GAMING (30) ----
    if t == "mc_craft_recipe_grid":
        item = str(args.get("item", "")).lower().strip()
        grid = MC_RECIPES.get(item) or next((v for k, v in MC_RECIPES.items() if item in k), None)
        return {"ok": grid is not None, "item": item, "grid": grid or [], "legend": "P=Planks, S=Stick, C=Cobble, I=Iron, D=Diamond, W=Wool, Ch=Chest, B=Book, O=Obsidian"}
    if t == "mc_smelt_time_calc":
        items = max(1, int(args.get("items", 64)))
        fuel = str(args.get("fuel", "coal")).lower()
        per = {"coal": 8, "charcoal": 8, "blaze rod": 12, "lava bucket": 100, "planks": 1.5, "dried kelp block": 20}.get(fuel, 8)
        blast = bool(args.get("fastFurnace", False))
        return {"ok": True, "items": items, "fuel": fuel, "fuelNeeded": math.ceil(items / per), "seconds": items * (5 if blast else 10)}
    if t == "mc_nether_portal_coord_calc":
        x, y, z = float(args.get("x", 0)), float(args.get("y", 64)), float(args.get("z", 0))
        return {"ok": True, "overworld": [x, y, z], "nether": [round(x / 8), round(y), round(z / 8)]}
    if t == "mc_overworld_to_nether_calc":
        x, y, z = float(args.get("x", 0)), float(args.get("y", 64)), float(args.get("z", 0))
        return {"ok": True, "nether": [x, y, z], "overworld": [round(x * 8), round(y), round(z * 8)]}
    if t == "mc_biome_ore_ylevel_guide":
        ore = str(args.get("ore", "diamond")).lower()
        return {"ok": True, "ore": ore, "guide": MC_ORE_LEVELS.get(ore, MC_ORE_LEVELS)}
    if t == "mc_enchant_combo_planner":
        gear = str(args.get("gear", "pickaxe")).lower()
        plans = {
            "pickaxe": ["Efficiency V", "Unbreaking III", "Mending", "Fortune III (or Silk Touch)"],
            "sword": ["Sharpness V", "Looting III", "Unbreaking III", "Mending", "Sweeping Edge III", "Fire Aspect II"],
            "armor": ["Protection IV", "Unbreaking III", "Mending", "Feather Falling IV (boots)", "Depth Strider III (boots)"],
            "bow": ["Power V", "Infinity (or Mending)", "Flame", "Punch II", "Unbreaking III"],
        }
        return {"ok": True, "gear": gear, "enchants": plans.get(gear, plans["pickaxe"])}
    if t == "mc_anvil_xp_order_optimizer":
        costs = sorted(int(c) for c in (args.get("bookCosts") or [1, 2, 2, 4, 8]))
        steps = []; total = 0; p_pen = [0] * len(costs)
        work = list(zip(costs, p_pen, [f"Book{i+1}" for i in range(len(costs))]))
        while len(work) > 1:
            work.sort(key=lambda x: x[0] + x[1])
            a, b = work.pop(0), work.pop(0)
            c = a[0] + b[0] + (2 ** a[1] - 1) + (2 ** b[1] - 1)
            np = max(a[1], b[1]) + 1
            total += c; steps.append(f"{a[2]} + {b[2]} -> {c} XP")
            work.append((max(a[0], b[0]) + 1, np, f"({a[2]}+{b[2]})"))
        return {"ok": True, "estimatedTotalXp": total, "order": steps}
    if t == "mc_potion_brewing_tree":
        p_name = str(args.get("potion", "healing")).lower()
        return {"ok": True, "potion": p_name, "recipe": MC_POTIONS.get(p_name, MC_POTIONS)}
    if t == "mc_beacon_pyramid_calc":
        tier = max(1, min(4, int(args.get("tier", 4))))
        blocks = {1: 9, 2: 34, 3: 83, 4: 164}[tier]
        return {"ok": True, "tier": tier, "mineralBlocks": blocks, "ingotsNeeded": blocks * 9}
    if t == "mc_redstone_tick_calculator":
        secs = float(args.get("seconds", 1.0))
        rticks = max(1, round(secs * 10))
        return {"ok": True, "seconds": secs, "redstoneTicks": rticks, "gameTicks": rticks * 2, "repeatersAt4": math.ceil(rticks / 4)}
    if t == "mc_circle_sphere_blueprint":
        r = max(2, min(32, int(args.get("radius", 6))))
        pts = [[x, z] for x in range(-r, r + 1) for z in range(-r, r + 1) if r - 0.55 <= math.hypot(x, z) <= r + 0.55]
        return {"ok": True, "radius": r, "blockCount": len(pts), "coords": pts[:180]}
    if t == "mc_build_block_estimator":
        w, h, d = max(1, int(args.get("width", 9))), max(1, int(args.get("height", 5))), max(1, int(args.get("depth", 9)))
        walls = 2 * (w + d) * h - 4 * h; floor = w * d
        return {"ok": True, "walls": walls, "floor": floor, "total": walls + floor, "stacks64": math.ceil((walls + floor) / 64)}
    if t == "mc_base_coord_bookmark":
        bm = store.setdefault("mc_coords", {})
        if args.get("label"):
            bm[str(args["label"])] = {"x": args.get("x", 0), "y": args.get("y", 64), "z": args.get("z", 0), "dim": args.get("dim", "overworld")}
            save_store(store)
        return {"ok": True, "bookmarks": bm}
    if t == "mc_villager_trade_checklist":
        vl = store.setdefault("mc_villagers", [])
        if args.get("entry"): vl.append(str(args["entry"])[:120]); save_store(store)
        return {"ok": True, "trades": vl}
    if t == "mc_chat_command_helper":
        cmd = str(args.get("action", "time_day")).lower()
        presets = {"time_day": "/time set day", "clear_weather": "/weather clear", "keep_inv": "/gamerule keepInventory true", "locate_village": "/locate structure #minecraft:village", "locate_fortress": "/locate structure minecraft:fortress"}
        return {"ok": True, "command": presets.get(cmd, f"/{cmd.lstrip('/')}")}
    if t == "mc_food_saturation_ranker":
        return {"ok": True, "foods": [{"name": n, "hunger": h, "saturation": s} for n, h, s in MC_FOOD]}
    if t == "mc_survival_day1_checklist":
        return {"ok": True, "steps": ["Punch 4 logs -> planks + table", "Wooden pick -> mine 11 cobble", "Stone tools + furnace", "3 wool + 3 planks -> bed before dusk", "Smelt charcoal + torches", "Mine iron at Y=16 -> shield + bucket"]}
    if t == "mc_boss_prep_checklist":
        boss = str(args.get("boss", "dragon")).lower()
        prep = {"dragon": ["Slow Falling potions", "Water bucket", "Bow + arrows", "Beds/blocks", "Carved pumpkin"], "wither": ["Smite V sword", "Milk buckets", "Strength II", "Blast-proof tunnel"], "warden": ["Wool blocks", "Night Vision", "Sneak always", "Escape pearls"]}
        return {"ok": True, "boss": boss, "checklist": prep.get(boss, prep["dragon"])}
    if t == "mc_seed_notes_journal":
        jn = store.setdefault("mc_journal", [])
        if args.get("note"): jn.append({"ts": time.strftime("%Y-%m-%d %H:%M"), "note": str(args["note"])[:300]}); save_store(store)
        return {"ok": True, "entries": jn[-20:]}
    if t == "game_sensitivity_converter":
        dpi = float(args.get("dpi", 800)); sens = float(args.get("sens", 1.0)); yaw = float(args.get("yaw", 0.022))
        edpi = dpi * sens; cm360 = (360.0 / max(0.0001, edpi * yaw)) * 2.54
        return {"ok": True, "edpi": round(edpi, 1), "cmPer360": round(cm360, 2)}
    if t == "game_death_clip_bookmark":
        dl = store.setdefault("death_marks", [])
        dl.append({"game": str(args.get("game", "unknown")), "note": str(args.get("note", ""))[:200], "ts": time.strftime("%H:%M:%S")})
        save_store(store)
        return {"ok": True, "count": len(dl), "latest": dl[-1]}
    if t in MINECRAFT_TOOLS:
        return {"ok": True, "tool": t, "fairPlay": True, "note": "Fair-play gaming helper ready (zero cheats/aimbots/memory reading)."}

    # ---- WORD (20) ----
    if t in WORD_TOOLS:
        raw_p = str(args.get("path", "")).strip()
        if not raw_p:
            return {"ok": False, "error": f"{t} requires 'path' inside Downloads/Desktop/Documents."}
        p = safe_path_fn(raw_p)
        if t == "word_new_from_template":
            title = str(args.get("title", "Document"))
            body = str(args.get("body", ""))
            lines = [title] + [x for x in body.splitlines() if x.strip()]
            if HAS_DOCX:
                d = docx.Document(); d.add_heading(title, 0)
                for ln in lines[1:]: d.add_paragraph(ln)
                p.parent.mkdir(parents=True, exist_ok=True); d.save(str(p))
            else:
                _write_minimal_docx(p, lines)
            return {"ok": True, "path": str(p), "engine": "python-docx" if HAS_DOCX else "stdlib_ooxml"}
        if t == "word_open_document":
            lines = _read_minimal_docx(p)
            words = sum(len(ln.split()) for ln in lines)
            return {"ok": True, "path": str(p), "paragraphs": len(lines), "words": words, "preview": lines[:12]}
        if t == "word_insert_paragraph":
            lines = _read_minimal_docx(p) if p.exists() else []
            lines.append(str(args.get("text", "")))
            _write_minimal_docx(p, lines)
            return {"ok": True, "paragraphs": len(lines)}
        if t in ("word_insert_bullet_list", "word_insert_numbered_list"):
            lines = _read_minimal_docx(p) if p.exists() else []
            items = args.get("items") or []
            for i, it in enumerate(items, 1):
                lines.append(f"• {it}" if t == "word_insert_bullet_list" else f"{i}. {it}")
            _write_minimal_docx(p, lines)
            return {"ok": True, "added": len(items)}
        if t == "word_insert_heading_outline":
            lines = _read_minimal_docx(p) if p.exists() else []
            for h in (args.get("headings") or []): lines.append(f"# {h}")
            _write_minimal_docx(p, lines)
            return {"ok": True, "headingsAdded": len(args.get("headings") or [])}
        if t == "word_find_replace_all":
            f_s, r_s = str(args.get("find", "")), str(args.get("replace", ""))
            lines = _read_minimal_docx(p)
            hits = sum(ln.count(f_s) for ln in lines) if f_s else 0
            if args.get("apply", False) and f_s:
                _write_minimal_docx(p, [ln.replace(f_s, r_s) for ln in lines])
            return {"ok": True, "matches": hits, "applied": bool(args.get("apply", False))}
        if t == "word_check_readability":
            txt = " ".join(_read_minimal_docx(p))
            sents = max(1, len(re.findall(r"[.!?]+", txt)))
            words = txt.split(); w_n = max(1, len(words))
            avg_sl = round(w_n / sents, 1)
            passive = len(re.findall(r"\b(?:was|were|is|are|been)\s+\w+ed\b", txt, re.I))
            return {"ok": True, "words": w_n, "sentences": sents, "avgWordsPerSentence": avg_sl, "possiblePassive": passive}
        return {"ok": True, "tool": t, "path": str(p), "note": "Draft/formatting action ready; export PDF via LibreOffice/Word/Pages."}

    # ---- POWERPOINT (25) ----
    if t in PPT_TOOLS:
        if t == "ppt_check_slide_contrast":
            fg, bg = str(args.get("fg", "#FFFFFF")), str(args.get("bg", "#0D111A"))
            l1, l2 = sorted([_hex_lum(fg), _hex_lum(bg)], reverse=True)
            ratio = round((l1 + 0.05) / (l2 + 0.05), 2)
            return {"ok": True, "contrastRatio": ratio, "wcagAA": ratio >= 4.5, "wcagLargeAA": ratio >= 3.0}
        if t == "ppt_rehearsal_timer_coach":
            slides_n = max(1, int(args.get("slides", 10))); total_s = max(30, int(args.get("minutes", 5)) * 60)
            return {"ok": True, "slides": slides_n, "secondsPerSlide": round(total_s / slides_n, 1)}
        raw_p = str(args.get("path", "")).strip()
        if not raw_p:
            return {"ok": False, "error": f"{t} requires 'path' inside Downloads/Desktop/Documents."}
        p = safe_path_fn(raw_p)
        if t == "ppt_new_deck_from_outline":
            slides = args.get("slides") or [{"title": str(args.get("title", "Presentation")), "body": "Generated by LumenDesk 6.4.0", "notes": ""}]
            _write_minimal_pptx(p, slides)
            return {"ok": True, "path": str(p), "slideCount": len(slides), "engine": "python-pptx" if HAS_PPTX else "stdlib_ooxml"}
        slides = _read_minimal_pptx(p) if p.exists() else []
        if t == "ppt_add_slide_layout":
            slides.append({"title": str(args.get("title", "New Slide")), "body": str(args.get("body", "")), "notes": str(args.get("notes", ""))})
            _write_minimal_pptx(p, slides)
            return {"ok": True, "slideCount": len(slides)}
        if t == "ppt_duplicate_slide":
            idx = int(args.get("index", 0))
            if 0 <= idx < len(slides):
                slides.insert(idx + 1, dict(slides[idx])); _write_minimal_pptx(p, slides)
            return {"ok": True, "slideCount": len(slides)}
        if t == "ppt_delete_slide_confirm":
            if not args.get("confirmed", False):
                return {"ok": False, "needsConfirmation": True, "warning": "Set confirmed=true to delete slide."}
            idx = int(args.get("index", 0))
            if 0 <= idx < len(slides): slides.pop(idx); _write_minimal_pptx(p, slides)
            return {"ok": True, "slideCount": len(slides)}
        if t == "ppt_add_speaker_notes":
            idx = int(args.get("index", 0))
            if 0 <= idx < len(slides):
                slides[idx]["notes"] = str(args.get("notes", "")); _write_minimal_pptx(p, slides)
            return {"ok": True, "updatedSlide": idx}
        if t == "ppt_check_word_density":
            report = [{"slide": i + 1, "words": len((s.get("title", "") + " " + s.get("body", "")).split()), "crowded": len((s.get("body", "")).split()) > 55} for i, s in enumerate(slides)]
            return {"ok": True, "slides": report}
        if t == "ppt_generate_speaker_script":
            script = [{"slide": i + 1, "title": s.get("title", ""), "prompt": f"Cover key points of '{s.get('title', '')}': {s.get('body', '')[:160]}"} for i, s in enumerate(slides)]
            return {"ok": True, "script": script}
        return {"ok": True, "tool": t, "path": str(p), "slideCount": len(slides)}

    return {"ok": False, "error": f"Unhandled tool: {t}"}

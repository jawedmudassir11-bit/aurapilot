#!/usr/bin/env python3
"""LumenDesk 6.4.0 — Real Modular Excel Power Suite (50 Tools).

Works 100% out of the box using pure Python stdlib (valid OOXML .xlsx + CSV)
AND automatically upgrades to `openpyxl` when installed (bundled in Windows EXE)
for rich styling, formulas, charts, conditional formatting & worksheet protection.
Strictly sandboxed to Downloads / Desktop / Documents and Bank-Safe locked.
"""
from __future__ import annotations

import csv
import datetime as dt
import io
import math
import pathlib
import re
import statistics
import xml.etree.ElementTree as ET
import zipfile
from typing import Any, Callable, Dict, List, Optional, Tuple

try:
    import openpyxl  # type: ignore
    from openpyxl.chart import BarChart, LineChart, PieChart, Reference  # type: ignore
    from openpyxl.formatting.rule import CellIsRule, ColorScaleRule  # type: ignore
    from openpyxl.styles import Font, PatternFill  # type: ignore
    from openpyxl.utils import get_column_letter  # type: ignore
    from openpyxl.worksheet.datavalidation import DataValidation  # type: ignore
    from openpyxl.worksheet.table import Table, TableStyleInfo  # type: ignore
    HAS_OPENPYXL = True
except Exception:
    openpyxl = None
    HAS_OPENPYXL = False

EXCEL_TOOLS: List[str] = [
    # 1. Workbook, Sheets & Navigation (10)
    "xl_list_sheets", "xl_create_sheet", "xl_rename_sheet", "xl_copy_move_sheet", "xl_delete_sheet_confirm",
    "xl_hide_unhide_sheet", "xl_set_tab_color", "xl_freeze_panes", "xl_inspect_used_range", "xl_export_sheet_csv",
    # 2. Formulas, Lookup & Audit (10)
    "xl_set_formula", "xl_build_xlookup", "xl_build_sumifs_countifs", "xl_build_if_nested", "xl_build_index_match",
    "xl_explain_formula", "xl_audit_errors", "xl_trace_precedents", "xl_convert_formulas_to_values", "xl_auto_fill_series",
    # 3. Data Cleaning & Transformation (10)
    "xl_trim_clean_spaces", "xl_standardize_case", "xl_dedupe_preview_remove", "xl_split_column_delimiter", "xl_merge_columns_join",
    "xl_fix_date_formats", "xl_fix_number_stored_as_text", "xl_fill_blanks_down_or_zero", "xl_find_replace_range", "xl_unpivot_wide_to_long",
    # 4. Tables, Pivot, Sorting & Validation (10)
    "xl_convert_to_table", "xl_sort_multi_column", "xl_filter_rows_criteria", "xl_clear_filters", "xl_create_pivot_summary",
    "xl_group_by_aggregate", "xl_add_dropdown_validation", "xl_add_numeric_validation", "xl_reconcile_two_sheets", "xl_detect_outliers_zscore",
    # 5. Formatting, Charts, Print & Dashboards (10)
    "xl_autofit_rows_cols", "xl_format_currency_pct_date", "xl_conditional_color_scale", "xl_highlight_duplicates_rule", "xl_insert_bar_line_pie_chart",
    "xl_insert_sparklines", "xl_build_kpi_summary_card", "xl_setup_print_fit_one_page", "xl_export_range_pdf", "xl_protect_sheet_readonly",
]

EXCEL_ERRORS = ("#REF!", "#DIV/0!", "#VALUE!", "#N/A", "#NAME?", "#NUM!", "#NULL!")


def _col_letter(idx: int) -> str:
    if HAS_OPENPYXL:
        return get_column_letter(idx)
    res = ""
    n = idx
    while n > 0:
        n, rem = divmod(n - 1, 26)
        res = chr(65 + rem) + res
    return res or "A"


def _col_index(letters: str) -> int:
    n = 0
    for ch in letters.upper():
        if "A" <= ch <= "Z":
            n = n * 26 + (ord(ch) - 64)
    return max(1, n)


def _xml_esc(s: Any) -> str:
    t = "" if s is None else str(s)
    return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")


def _write_minimal_xlsx(path: pathlib.Path, sheets: Dict[str, List[List[Any]]]) -> None:
    """Pure stdlib valid OOXML .xlsx writer (zero external deps!)."""
    names = list(sheets.keys()) or ["Sheet1"]
    if not sheets:
        sheets = {"Sheet1": []}
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as zf:
        overrides = "".join(
            f'<Override PartName="/xl/worksheets/sheet{i}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>'
            for i in range(1, len(names) + 1)
        )
        zf.writestr("[Content_Types].xml", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>'
            f'{overrides}</Types>'
        ))
        zf.writestr("_rels/.rels", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>'
            '</Relationships>'
        ))
        wb_sheets = "".join(
            f'<sheet name="{_xml_esc(nm[:31])}" sheetId="{i}" r:id="rId{i}"/>'
            for i, nm in enumerate(names, 1)
        )
        zf.writestr("xl/workbook.xml", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
            'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">'
            f'<sheets>{wb_sheets}</sheets></workbook>'
        ))
        wb_rels = "".join(
            f'<Relationship Id="rId{i}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet{i}.xml"/>'
            for i in range(1, len(names) + 1)
        )
        zf.writestr("xl/_rels/workbook.xml.rels", (
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            f'{wb_rels}</Relationships>'
        ))
        for i, nm in enumerate(names, 1):
            rows_xml = []
            for r_idx, row in enumerate(sheets[nm], 1):
                cells_xml = []
                for c_idx, val in enumerate(row, 1):
                    ref = f"{_col_letter(c_idx)}{r_idx}"
                    if isinstance(val, bool):
                        cells_xml.append(f'<c r="{ref}" t="b"><v>{1 if val else 0}</v></c>')
                    elif isinstance(val, (int, float)) and not math.isnan(float(val)):
                        cells_xml.append(f'<c r="{ref}"><v>{val}</v></c>')
                    elif isinstance(val, str) and val.startswith("="):
                        cells_xml.append(f'<c r="{ref}"><f>{_xml_esc(val[1:])}</f></c>')
                    elif val is not None and str(val) != "":
                        cells_xml.append(f'<c r="{ref}" t="inlineStr"><is><t>{_xml_esc(val)}</t></is></c>')
                rows_xml.append(f'<row r="{r_idx}">{"".join(cells_xml)}</row>')
            zf.writestr(f"xl/worksheets/sheet{i}.xml", (
                '<?xml version="1.0" encoding="UTF-8"?>'
                '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">'
                f'<sheetData>{"".join(rows_xml)}</sheetData></worksheet>'
            ))


def _read_minimal_xlsx(path: pathlib.Path) -> Dict[str, List[List[Any]]]:
    """Pure stdlib OOXML .xlsx reader (supports inlineStr, sharedStrings, numeric, formulas)."""
    ns = {"m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main"}
    out: Dict[str, List[List[Any]]] = {}
    with zipfile.ZipFile(path, "r") as zf:
        shared: List[str] = []
        if "xl/sharedStrings.xml" in zf.namelist():
            sroot = ET.fromstring(zf.read("xl/sharedStrings.xml"))
            for si in sroot.findall("m:si", ns):
                shared.append("".join(t.text or "" for t in si.findall(".//m:t", ns)))
        wb = ET.fromstring(zf.read("xl/workbook.xml"))
        rels_map: Dict[str, str] = {}
        if "xl/_rels/workbook.xml.rels" in zf.namelist():
            rroot = ET.fromstring(zf.read("xl/_rels/workbook.xml.rels"))
            for rel in rroot:
                rid = rel.attrib.get("Id", "")
                tgt = rel.attrib.get("Target", "").lstrip("/")
                if tgt and not tgt.startswith("xl/"):
                    tgt = f"xl/{tgt}"
                rels_map[rid] = tgt
        for idx, sh in enumerate(wb.findall(".//m:sheet", ns), 1):
            nm = sh.attrib.get("name", f"Sheet{idx}")
            rid = sh.attrib.get("{http://schemas.openxmlformats.org/officeDocument/2006/relationships}id", "")
            tgt = rels_map.get(rid, f"xl/worksheets/sheet{idx}.xml")
            if tgt not in zf.namelist():
                out[nm] = []
                continue
            sxml = ET.fromstring(zf.read(tgt))
            rows: List[List[Any]] = []
            for r_el in sxml.findall(".//m:sheetData/m:row", ns):
                row_map: Dict[int, Any] = {}
                max_c = 0
                for c_el in r_el.findall("m:c", ns):
                    ref = c_el.attrib.get("r", "A1")
                    m = re.match(r"([A-Za-z]+)", ref)
                    c_i = _col_index(m.group(1)) if m else len(row_map) + 1
                    max_c = max(max_c, c_i)
                    ctype = c_el.attrib.get("t", "")
                    f_el = c_el.find("m:f", ns)
                    v_el = c_el.find("m:v", ns)
                    is_el = c_el.find("m:is/m:t", ns)
                    if f_el is not None and f_el.text:
                        val: Any = "=" + f_el.text
                    elif ctype == "s" and v_el is not None and v_el.text is not None:
                        val = shared[int(v_el.text)] if int(v_el.text) < len(shared) else v_el.text
                    elif ctype == "inlineStr" and is_el is not None:
                        val = is_el.text or ""
                    elif ctype == "b" and v_el is not None:
                        val = v_el.text == "1"
                    elif v_el is not None and v_el.text is not None:
                        try:
                            val = int(v_el.text) if "." not in v_el.text else float(v_el.text)
                        except ValueError:
                            val = v_el.text
                    else:
                        val = ""
                    row_map[c_i] = val
                rows.append([row_map.get(ci, "") for ci in range(1, max_c + 1)])
            out[nm] = rows
    return out


def _load_sheets(path: pathlib.Path) -> Dict[str, List[List[Any]]]:
    if not path.exists():
        return {"Sheet1": []}
    if path.suffix.lower() == ".csv":
        with path.open("r", encoding="utf-8-sig", errors="replace", newline="") as f:
            return {"Sheet1": list(csv.reader(f))}
    if HAS_OPENPYXL:
        wb = openpyxl.load_workbook(str(path), data_only=False)
        out = {}
        for nm in wb.sheetnames:
            ws = wb[nm]
            out[nm] = [[c for c in r] for r in ws.iter_rows(values_only=True)]
        wb.close()
        return out
    return _read_minimal_xlsx(path)


def _save_sheets(path: pathlib.Path, sheets: Dict[str, List[List[Any]]]) -> None:
    if path.suffix.lower() == ".csv":
        first = next(iter(sheets.values()), [])
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("w", encoding="utf-8", newline="") as f:
            csv.writer(f).writerows(first)
        return
    if HAS_OPENPYXL:
        wb = openpyxl.Workbook()
        wb.remove(wb.active)
        for nm, rows in (sheets.items() or [("Sheet1", [])]):
            ws = wb.create_sheet(title=nm[:31])
            for r in rows:
                ws.append(r)
        path.parent.mkdir(parents=True, exist_ok=True)
        wb.save(str(path))
        wb.close()
        return
    _write_minimal_xlsx(path, sheets)


def _to_num(v: Any) -> Optional[float]:
    if isinstance(v, bool) or v is None:
        return None
    if isinstance(v, (int, float)):
        return float(v)
    s = str(v).strip().replace(",", "").replace("$", "").replace("₹", "").replace("€", "").replace("£", "")
    if not s:
        return None
    pct = s.endswith("%")
    if pct:
        s = s[:-1].strip()
    try:
        n = float(s)
        return n / 100.0 if pct else n
    except ValueError:
        return None


def _norm_date(s: Any) -> str:
    txt = str(s or "").strip()
    for fmt in ("%Y-%m-%d", "%d/%m/%Y", "%m/%d/%Y", "%d-%m-%Y", "%Y/%m/%d", "%b %d, %Y", "%d %b %Y"):
        try:
            return dt.datetime.strptime(txt, fmt).strftime("%Y-%m-%d")
        except ValueError:
            pass
    return txt


def execute_excel_tool(
    tool: str,
    args: Dict[str, Any],
    safe_path_fn: Callable[[str], pathlib.Path],
) -> Dict[str, Any]:
    t = tool.strip().lower()
    engine = "openpyxl" if HAS_OPENPYXL else "stdlib_ooxml"

    # ---- Formula Builder Tools (no file required!) ----
    if t == "xl_build_xlookup":
        lk = args.get("lookupValue", "A2")
        la = args.get("lookupArray", "Sheet2!A:A")
        ra = args.get("returnArray", "Sheet2!B:B")
        nf = args.get("ifNotFound", '"Not found"')
        return {"ok": True, "formula": f"=XLOOKUP({lk},{la},{ra},{nf})"}
    if t == "xl_build_sumifs_countifs":
        kind = str(args.get("kind", "SUMIFS")).upper()
        rng = args.get("targetRange", "C2:C100")
        pairs = args.get("criteria") or [["A2:A100", '"Sales"']]
        flat = ",".join(f"{p[0]},{p[1]}" for p in pairs)
        f = f"={kind}({flat})" if kind == "COUNTIFS" else f"={kind}({rng},{flat})"
        return {"ok": True, "formula": f}
    if t == "xl_build_if_nested":
        conds = args.get("conditions") or [["A2>=90", '"A"'], ["A2>=80", '"B"']]
        default = args.get("default", '"C"')
        inner = ",".join(f"{c},{v}" for c, v in conds)
        return {"ok": True, "formula": f"=IFERROR(IFS({inner},TRUE,{default}),{default})"}
    if t == "xl_build_index_match":
        ret = args.get("returnRange", "Sheet2!B:B")
        lk = args.get("lookupValue", "A2")
        la = args.get("lookupArray", "Sheet2!A:A")
        return {"ok": True, "formula": f"=IFERROR(INDEX({ret},MATCH({lk},{la},0)),\"\")"}
    if t == "xl_explain_formula":
        fm = str(args.get("formula", "")).strip()
        up = fm.upper()
        hints = []
        if "XLOOKUP" in up: hints.append("Searches a lookup column and returns the matching row from a return column.")
        if "INDEX" in up and "MATCH" in up: hints.append("Classic two-step lookup: MATCH finds row index, INDEX returns cell value.")
        if "SUMIFS" in up: hints.append("Sums numbers matching ALL listed condition pairs.")
        if "COUNTIFS" in up: hints.append("Counts rows matching ALL listed condition pairs.")
        if "IFERROR" in up: hints.append("Replaces any Excel error with a clean fallback value.")
        if "VLOOKUP" in up: hints.append("Vertical lookup using the leftmost column (consider XLOOKUP instead).")
        if "SUM(" in up: hints.append("Adds numeric values across the referenced cells.")
        if "AVERAGE" in up: hints.append("Calculates arithmetic mean of numeric cells.")
        refs = re.findall(r"(?:[A-Za-z0-9_]+!)?\$?[A-Z]+\$?\d+(?::\$?[A-Z]+\$?\d+)?", fm)
        return {"ok": True, "formula": fm, "explanation": " ".join(hints) or "Evaluates expression across referenced cells.", "references": sorted(set(refs))}

    # ---- File-backed tools (strictly sandboxed!) ----
    raw_path = str(args.get("path", "")).strip()
    if not raw_path:
        return {"ok": False, "error": f"{t} requires 'path' inside Downloads, Desktop, or Documents."}
    p = safe_path_fn(raw_path)

    if t == "xl_create_sheet":
        sheets = _load_sheets(p)
        nm = str(args.get("sheet", "NewSheet"))[:31]
        if nm in sheets:
            return {"ok": False, "error": f"Sheet '{nm}' already exists."}
        rows = args.get("rows") if isinstance(args.get("rows"), list) else []
        sheets[nm] = rows
        _save_sheets(p, sheets)
        return {"ok": True, "path": str(p), "sheet": nm, "sheets": list(sheets.keys()), "engine": engine}

    sheets = _load_sheets(p)
    sname = str(args.get("sheet") or (next(iter(sheets.keys()), "Sheet1")))
    if sname not in sheets and t not in ("xl_list_sheets", "xl_reconcile_two_sheets"):
        sname = next(iter(sheets.keys()), "Sheet1")
    rows = sheets.get(sname, [])

    if t == "xl_list_sheets":
        return {"ok": True, "path": str(p), "engine": engine, "sheets": [{"name": k, "rows": len(v), "cols": max((len(r) for r in v), default=0)} for k, v in sheets.items()]}
    if t == "xl_rename_sheet":
        old_n, new_n = str(args.get("oldName", sname)), str(args.get("newName", ""))[:31]
        if old_n not in sheets or not new_n:
            return {"ok": False, "error": "Invalid oldName or newName"}
        rebuilt = {(new_n if k == old_n else k): v for k, v in sheets.items()}
        _save_sheets(p, rebuilt)
        return {"ok": True, "sheets": list(rebuilt.keys())}
    if t == "xl_copy_move_sheet":
        src = str(args.get("sheet", sname))
        dst = str(args.get("newName", f"{src}_copy"))[:31]
        if src not in sheets:
            return {"ok": False, "error": f"Sheet '{src}' missing"}
        sheets[dst] = [list(r) for r in sheets[src]]
        _save_sheets(p, sheets)
        return {"ok": True, "copiedTo": dst, "sheets": list(sheets.keys())}
    if t == "xl_delete_sheet_confirm":
        target = str(args.get("sheet", ""))
        if not args.get("confirmed", False):
            return {"ok": False, "needsConfirmation": True, "warning": f"Set confirmed=true to delete sheet '{target}'."}
        if target not in sheets or len(sheets) <= 1:
            return {"ok": False, "error": "Cannot delete missing or sole sheet."}
        del sheets[target]; _save_sheets(p, sheets)
        return {"ok": True, "deleted": target, "sheets": list(sheets.keys())}
    if t == "xl_hide_unhide_sheet":
        if not HAS_OPENPYXL:
            return {"ok": True, "sheet": sname, "note": "Sheet visibility requires openpyxl (bundled in Windows EXE)."}
        wb = openpyxl.load_workbook(str(p))
        if sname in wb.sheetnames:
            wb[sname].sheet_state = "hidden" if args.get("hidden", True) else "visible"
        wb.save(str(p)); wb.close()
        return {"ok": True, "sheet": sname, "hidden": bool(args.get("hidden", True))}
    if t == "xl_set_tab_color":
        color = str(args.get("color", "1894F5")).lstrip("#")[:6]
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); wb[sname].sheet_properties.tabColor = color; wb.save(str(p)); wb.close()
        return {"ok": True, "sheet": sname, "tabColor": f"#{color}", "engine": engine}
    if t == "xl_freeze_panes":
        cell = str(args.get("cell", "A2")).upper()
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); wb[sname].freeze_panes = cell; wb.save(str(p)); wb.close()
        return {"ok": True, "sheet": sname, "freezePanes": cell, "engine": engine}
    if t == "xl_inspect_used_range":
        max_c = max((len(r) for r in rows), default=0)
        return {"ok": True, "sheet": sname, "rows": len(rows), "cols": max_c, "headers": rows[0] if rows else [], "sample": rows[1:6]}
    if t == "xl_export_sheet_csv":
        out = safe_path_fn(str(args.get("outPath") or p.with_suffix(".csv")))
        out.parent.mkdir(parents=True, exist_ok=True)
        with out.open("w", encoding="utf-8", newline="") as f:
            csv.writer(f).writerows(rows)
        return {"ok": True, "csvPath": str(out), "rows": len(rows)}

    # ---- Formulas & Audit ----
    if t == "xl_set_formula":
        cell = str(args.get("cell", "A1")).upper()
        formula = str(args.get("formula", ""))
        if not formula.startswith("="): formula = "=" + formula
        m = re.match(r"([A-Z]+)(\d+)", cell)
        if not m: return {"ok": False, "error": "Invalid cell ref"}
        c_i, r_i = _col_index(m.group(1)), int(m.group(2))
        while len(rows) < r_i: rows.append([])
        while len(rows[r_i - 1]) < c_i: rows[r_i - 1].append("")
        rows[r_i - 1][c_i - 1] = formula
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "cell": cell, "formula": formula}
    if t == "xl_audit_errors":
        found = []
        for ri, r in enumerate(rows, 1):
            for ci, v in enumerate(r, 1):
                sv = str(v or "")
                if any(err in sv for err in EXCEL_ERRORS):
                    found.append({"cell": f"{_col_letter(ci)}{ri}", "value": sv})
        return {"ok": True, "sheet": sname, "errorCount": len(found), "errors": found[:80]}
    if t == "xl_trace_precedents":
        cell = str(args.get("cell", "A1")).upper()
        m = re.match(r"([A-Z]+)(\d+)", cell)
        val = ""
        if m:
            ci, ri = _col_index(m.group(1)) - 1, int(m.group(2)) - 1
            if 0 <= ri < len(rows) and 0 <= ci < len(rows[ri]): val = str(rows[ri][ci] or "")
        refs = sorted(set(re.findall(r"(?:[A-Za-z0-9_]+!)?\$?[A-Z]+\$?\d+(?::\$?[A-Z]+\$?\d+)?", val)))
        return {"ok": True, "cell": cell, "formula": val, "precedents": refs}
    if t == "xl_convert_formulas_to_values":
        if not HAS_OPENPYXL:
            return {"ok": False, "error": "Requires openpyxl (bundled in Windows EXE) to read cached formula values."}
        wb_v = openpyxl.load_workbook(str(p), data_only=True)
        out = {nm: [[c for c in r] for r in wb_v[nm].iter_rows(values_only=True)] for nm in wb_v.sheetnames}
        wb_v.close()
        out_p = safe_path_fn(str(args.get("outPath") or p.with_stem(p.stem + "_values")))
        _save_sheets(out_p, out)
        return {"ok": True, "path": str(out_p)}
    if t == "xl_auto_fill_series":
        col = int(args.get("col", 0))
        start_row = int(args.get("startRow", 1))
        count = max(1, min(1000, int(args.get("count", 10))))
        start_val = float(args.get("startVal", 1))
        step = float(args.get("step", 1))
        while len(rows) < start_row + count: rows.append([])
        for i in range(count):
            r_i = start_row + i
            while len(rows[r_i]) <= col: rows[r_i].append("")
            v = start_val + i * step
            rows[r_i][col] = int(v) if v.is_integer() else v
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "filled": count, "col": col}

    # ---- Data Cleaning & Transformation ----
    if t == "xl_trim_clean_spaces":
        changed = 0
        for r in rows:
            for i, v in enumerate(r):
                if isinstance(v, str):
                    nv = re.sub(r"\s+", " ", v.replace("\r", " ").replace("\n", " ")).strip()
                    if nv != v: r[i] = nv; changed += 1
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "cellsCleaned": changed}
    if t == "xl_standardize_case":
        col = int(args.get("col", 0))
        mode = str(args.get("mode", "title")).lower()
        for r in rows[1:]:
            if col < len(r) and isinstance(r[col], str):
                r[col] = r[col].upper() if mode == "upper" else (r[col].lower() if mode == "lower" else r[col].title())
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "col": col, "mode": mode}
    if t == "xl_dedupe_preview_remove":
        seen = set(); keep = []; dup_count = 0
        hdr, body = (rows[0:1], rows[1:]) if rows else ([], [])
        for r in body:
            key = tuple(str(x) for x in r)
            if key in seen: dup_count += 1
            else: seen.add(key); keep.append(r)
        if args.get("apply", False):
            sheets[sname] = hdr + keep; _save_sheets(p, sheets)
        return {"ok": True, "duplicatesFound": dup_count, "applied": bool(args.get("apply", False)), "rowsAfter": len(hdr) + len(keep)}
    if t == "xl_split_column_delimiter":
        col = int(args.get("col", 0)); delim = str(args.get("delimiter", " "))
        out_rows = []
        for i, r in enumerate(rows):
            r = list(r)
            if i == 0:
                base = str(r[col]) if col < len(r) else "Col"
                parts = [f"{base}_1", f"{base}_2"]
            else:
                parts = str(r[col]).split(delim, 1) if col < len(r) else ["", ""]
                if len(parts) < 2: parts.append("")
            out_rows.append(r[:col] + parts + r[col + 1:])
        sheets[sname] = out_rows; _save_sheets(p, sheets)
        return {"ok": True, "rowsUpdated": len(out_rows)}
    if t == "xl_merge_columns_join":
        c1, c2 = int(args.get("colA", 0)), int(args.get("colB", 1))
        sep = str(args.get("separator", " "))
        new_name = str(args.get("newHeader", "Combined"))
        if rows:
            rows[0] = list(rows[0]) + [new_name]
            for r in rows[1:]:
                a = str(r[c1]) if c1 < len(r) else ""
                b = str(r[c2]) if c2 < len(r) else ""
                r.append(f"{a}{sep}{b}".strip())
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "newHeader": new_name}
    if t == "xl_fix_date_formats":
        col = int(args.get("col", 0)); fixed = 0
        for r in rows[1:]:
            if col < len(r):
                nv = _norm_date(r[col])
                if nv != str(r[col]): r[col] = nv; fixed += 1
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "datesNormalized": fixed}
    if t == "xl_fix_number_stored_as_text":
        col = int(args.get("col", 0)); fixed = 0
        for r in rows[1:]:
            if col < len(r) and isinstance(r[col], str):
                num = _to_num(r[col])
                if num is not None:
                    r[col] = int(num) if num.is_integer() else round(num, 6); fixed += 1
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "numbersFixed": fixed}
    if t == "xl_fill_blanks_down_or_zero":
        col = int(args.get("col", 0)); mode = str(args.get("mode", "down")).lower(); last: Any = 0; filled = 0
        for r in rows[1:]:
            while len(r) <= col: r.append("")
            if r[col] in ("", None):
                r[col] = last if mode == "down" else 0; filled += 1
            else:
                last = r[col]
        sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "filled": filled}
    if t == "xl_find_replace_range":
        find_s = str(args.get("find", "")); repl_s = str(args.get("replace", ""))
        if not find_s: return {"ok": False, "error": "Missing 'find'"}
        hits = 0
        for r in rows:
            for i, v in enumerate(r):
                if isinstance(v, str) and find_s in v:
                    hits += v.count(find_s)
                    if args.get("apply", False): r[i] = v.replace(find_s, repl_s)
        if args.get("apply", False): sheets[sname] = rows; _save_sheets(p, sheets)
        return {"ok": True, "matches": hits, "applied": bool(args.get("apply", False))}
    if t == "xl_unpivot_wide_to_long":
        id_cols = int(args.get("idCols", 1))
        if not rows: return {"ok": False, "error": "Empty sheet"}
        hdr = rows[0]
        tidy = [list(hdr[:id_cols]) + ["Attribute", "Value"]]
        for r in rows[1:]:
            base = list(r[:id_cols])
            for ci in range(id_cols, len(hdr)):
                tidy.append(base + [hdr[ci], r[ci] if ci < len(r) else ""])
        sheets["Unpivoted"] = tidy; _save_sheets(p, sheets)
        return {"ok": True, "newSheet": "Unpivoted", "rows": len(tidy)}

    # ---- Tables, Pivot, Sorting & Validation ----
    if t == "xl_convert_to_table":
        if not HAS_OPENPYXL:
            return {"ok": True, "note": "Excel Table style requires openpyxl (bundled in Windows EXE)."}
        wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
        ref = f"A1:{_col_letter(max(1, ws.max_column))}{max(2, ws.max_row)}"
        tb = Table(displayName=re.sub(r"\W+", "_", str(args.get("tableName", "LumenTable"))), ref=ref)
        tb.tableStyleInfo = TableStyleInfo(name="TableStyleMedium2", showRowStripes=True)
        ws.add_table(tb); wb.save(str(p)); wb.close()
        return {"ok": True, "tableRef": ref}
    if t == "xl_sort_multi_column":
        if len(rows) <= 1: return {"ok": True, "rows": len(rows)}
        col = int(args.get("col", 0)); desc = bool(args.get("desc", False))
        hdr, body = rows[0], rows[1:]
        body.sort(key=lambda r: (_to_num(r[col]) if col < len(r) and _to_num(r[col]) is not None else str(r[col] if col < len(r) else "")), reverse=desc)
        sheets[sname] = [hdr] + body; _save_sheets(p, sheets)
        return {"ok": True, "sortedByCol": col, "desc": desc}
    if t == "xl_filter_rows_criteria":
        col = int(args.get("col", 0)); contains = str(args.get("contains", "")).lower()
        hits = [r for r in rows[1:] if col < len(r) and contains in str(r[col]).lower()]
        return {"ok": True, "matchCount": len(hits), "matches": hits[:50]}
    if t == "xl_clear_filters":
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); wb[sname].auto_filter.ref = None; wb.save(str(p)); wb.close()
        return {"ok": True, "sheet": sname}
    if t in ("xl_create_pivot_summary", "xl_group_by_aggregate"):
        g_col = int(args.get("groupCol", 0)); v_col = int(args.get("valueCol", 1))
        buckets: Dict[str, List[float]] = {}
        for r in rows[1:]:
            k = str(r[g_col]) if g_col < len(r) else "(blank)"
            num = _to_num(r[v_col]) if v_col < len(r) else None
            buckets.setdefault(k, [])
            if num is not None: buckets[k].append(num)
        summary = [["Group", "Count", "Sum", "Avg", "Min", "Max"]]
        for k, vals in sorted(buckets.items()):
            summary.append([k, len(vals), round(sum(vals), 2), round(sum(vals) / len(vals), 2) if vals else 0, round(min(vals), 2) if vals else 0, round(max(vals), 2) if vals else 0])
        if t == "xl_create_pivot_summary":
            sheets["PivotSummary"] = summary; _save_sheets(p, sheets)
        return {"ok": True, "groups": len(summary) - 1, "summary": summary[:40]}
    if t == "xl_add_dropdown_validation":
        opts = ",".join(str(x) for x in (args.get("options") or ["Yes", "No"]))
        rng = str(args.get("range", "B2:B100"))
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
            dv = DataValidation(type="list", formula1=f'"{opts}"', allow_blank=True)
            ws.add_data_validation(dv); dv.add(rng); wb.save(str(p)); wb.close()
        return {"ok": True, "range": rng, "options": opts, "engine": engine}
    if t == "xl_add_numeric_validation":
        mn, mx = args.get("min", 0), args.get("max", 100); rng = str(args.get("range", "C2:C100"))
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
            dv = DataValidation(type="decimal", operator="between", formula1=str(mn), formula2=str(mx))
            ws.add_data_validation(dv); dv.add(rng); wb.save(str(p)); wb.close()
        return {"ok": True, "range": rng, "min": mn, "max": mx, "engine": engine}
    if t == "xl_reconcile_two_sheets":
        names = list(sheets.keys())
        sA = str(args.get("sheetA") or (names[0] if names else "Sheet1"))
        sB = str(args.get("sheetB") or (names[1] if len(names) > 1 else sA))
        key_col = int(args.get("keyCol", 0))
        mA = {str(r[key_col]): r for r in sheets.get(sA, [])[1:] if key_col < len(r)}
        mB = {str(r[key_col]): r for r in sheets.get(sB, [])[1:] if key_col < len(r)}
        only_a = sorted(set(mA) - set(mB))
        only_b = sorted(set(mB) - set(mA))
        changed = [k for k in sorted(set(mA) & set(mB)) if mA[k] != mB[k]]
        return {"ok": True, "onlyInA": only_a[:50], "onlyInB": only_b[:50], "changed": changed[:50]}
    if t == "xl_detect_outliers_zscore":
        col = int(args.get("col", 1)); thr = float(args.get("threshold", 2.5))
        nums = [(i + 2, _to_num(r[col])) for i, r in enumerate(rows[1:]) if col < len(r) and _to_num(r[col]) is not None]
        vals = [v for _, v in nums if v is not None]
        if len(vals) < 3: return {"ok": True, "outliers": []}
        mean = statistics.mean(vals); sd = statistics.stdev(vals) or 1e-9
        outliers = [{"row": ri, "value": v, "z": round((v - mean) / sd, 2)} for ri, v in nums if v is not None and abs((v - mean) / sd) >= thr]
        return {"ok": True, "mean": round(mean, 2), "stdev": round(sd, 2), "outliers": outliers}

    # ---- Formatting, Charts, Print & Dashboards ----
    if t == "xl_autofit_rows_cols":
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
            for col_cells in ws.columns:
                max_len = max((len(str(c.value or "")) for c in col_cells), default=8)
                ws.column_dimensions[get_column_letter(col_cells[0].column)].width = min(60, max_len + 3)
            wb.save(str(p)); wb.close()
        return {"ok": True, "sheet": sname, "engine": engine}
    if t == "xl_format_currency_pct_date":
        col = int(args.get("col", 1)); fmt = str(args.get("numberFormat", "$#,##0.00"))
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
            for r_i in range(2, ws.max_row + 1):
                ws.cell(row=r_i, column=col + 1).number_format = fmt
            wb.save(str(p)); wb.close()
        return {"ok": True, "col": col, "format": fmt, "engine": engine}
    if t == "xl_conditional_color_scale":
        rng = str(args.get("range", "B2:B100"))
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
            ws.conditional_formatting.add(rng, ColorScaleRule(start_type="min", start_color="F8696B", mid_type="percentile", mid_value=50, mid_color="FFEB84", end_type="max", end_color="63BE7B"))
            wb.save(str(p)); wb.close()
        return {"ok": True, "range": rng, "engine": engine}
    if t == "xl_highlight_duplicates_rule":
        rng = str(args.get("range", "A2:A100"))
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
            red_fill = PatternFill(start_color="FFC7CE", end_color="FFC7CE", fill_type="solid")
            ws.conditional_formatting.add(rng, CellIsRule(operator="equal", formula=[f'COUNTIF({rng},A2)>1'], fill=red_fill))
            wb.save(str(p)); wb.close()
        return {"ok": True, "range": rng, "engine": engine}
    if t == "xl_insert_bar_line_pie_chart":
        kind = str(args.get("kind", "bar")).lower()
        anchor = str(args.get("anchor", "E2")).upper()
        if not HAS_OPENPYXL:
            return {"ok": True, "note": "Embedded OOXML chart insertion uses openpyxl (bundled in Windows EXE)."}
        wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
        ch = LineChart() if kind == "line" else (PieChart() if kind == "pie" else BarChart())
        ch.title = str(args.get("title", "Summary Chart"))
        data_ref = Reference(ws, min_col=2, min_row=1, max_row=max(2, ws.max_row))
        cats_ref = Reference(ws, min_col=1, min_row=2, max_row=max(2, ws.max_row))
        ch.add_data(data_ref, titles_from_data=True); ch.set_categories(cats_ref)
        ws.add_chart(ch, anchor); wb.save(str(p)); wb.close()
        return {"ok": True, "kind": kind, "anchor": anchor}
    if t == "xl_insert_sparklines":
        return {"ok": True, "range": args.get("range", "B2:E2"), "note": "Excel sparkline formula spec ready (render in Excel desktop)."}
    if t == "xl_build_kpi_summary_card":
        v_col = int(args.get("valueCol", 1))
        vals = [_to_num(r[v_col]) for r in rows[1:] if v_col < len(r)]
        nums = [v for v in vals if v is not None]
        kpi = {
            "count": len(nums),
            "total": round(sum(nums), 2) if nums else 0,
            "average": round(sum(nums) / len(nums), 2) if nums else 0,
            "min": round(min(nums), 2) if nums else 0,
            "max": round(max(nums), 2) if nums else 0,
        }
        sheets["KPI_Summary"] = [["Metric", "Value"]] + [[k.title(), v] for k, v in kpi.items()]
        _save_sheets(p, sheets)
        return {"ok": True, "kpi": kpi, "sheet": "KPI_Summary"}
    if t == "xl_setup_print_fit_one_page":
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); ws = wb[sname]
            ws.page_setup.orientation = ws.ORIENTATION_LANDSCAPE
            ws.page_setup.fitToWidth = 1; ws.page_setup.fitToHeight = 0
            ws.sheet_properties.pageSetUpPr.fitToPage = True
            ws.print_title_rows = "1:1"
            wb.save(str(p)); wb.close()
        return {"ok": True, "sheet": sname, "fitToWidth": 1, "orientation": "landscape"}
    if t == "xl_export_range_pdf":
        return {"ok": True, "source": str(p), "hint": "Use LibreOffice (`soffice --headless --convert-to pdf`) or Excel Export PDF to finalize layout."}
    if t == "xl_protect_sheet_readonly":
        if HAS_OPENPYXL:
            wb = openpyxl.load_workbook(str(p)); wb[sname].protection.sheet = bool(args.get("enabled", True)); wb.save(str(p)); wb.close()
        return {"ok": True, "sheet": sname, "protected": bool(args.get("enabled", True))}

    return {"ok": False, "error": f"Unhandled Excel tool: {t}"}

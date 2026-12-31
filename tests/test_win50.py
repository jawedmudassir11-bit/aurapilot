import sys, pathlib
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "windows"))
import lumendesk_win as win

def test_privacy_shield():
    win.STATE.privacy_enabled = True
    assert win.STATE.is_frontmost_sensitive("1Password - Vault")
    assert win.STATE.is_frontmost_sensitive("PayPal Checkout")
    assert win.STATE.is_banking_title("YONO SBI Login")
    assert win.STATE.is_banking_title("PhonePe UPI")
    assert not win.STATE.is_frontmost_sensitive("Minecraft 1.21")

def test_safety_gate_and_audit():
    win.STATE.safety_gate_enabled = True
    assert win.STATE.check_risk("/api/key", {"text": "rm -rf /tmp"}) is not None
    assert win.STATE.check_risk("/api/click", {"nx": 0.5}) is None
    win.STATE.audit_log.clear()
    win.STATE.timeline.clear()
    win.STATE.record_audit("/api/click", True, "test click")
    assert len(win.STATE.audit_log) == 1
    assert len(win.STATE.timeline) == 1

def test_token_cleaning():
    assert win._clean_token("\ufeff  Bearer \"abc123def456\" \r\n") == "abc123def456"
    assert win._clean_token("'xyz789'") == "xyz789"

def test_live_http_health_and_studio():
    import json, tempfile, threading, urllib.request
    with tempfile.TemporaryDirectory() as td:
        win.MACROS_PATH = pathlib.Path(td) / "macros.json"
        srv = win.ThreadingHTTPServer(("127.0.0.1", 0), win.AuraHandler)
        port = srv.server_address[1]
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        try:
            # Health + CORS header check
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=3) as r:
                body = json.loads(r.read().decode("utf-8"))
                assert body["ok"] is True and body["version"] == "7.2.0"
                assert r.headers.get("Access-Control-Allow-Origin") == "*"
            # OPTIONS preflight (critical for Chrome Extension & HTTPS AI sites!)
            opt_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/status", method="OPTIONS", headers={"Origin": "chrome-extension://abc"})
            with urllib.request.urlopen(opt_req, timeout=3) as r:
                assert r.status == 204
                assert r.headers.get("Access-Control-Allow-Origin") == "chrome-extension://abc"
                assert r.headers.get("Access-Control-Allow-Private-Network") == "true"
            # Bearer token with whitespace/quotes still authenticates cleanly
            auth_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/status", headers={"Authorization": f"Bearer \"{win.TOKEN}\" "})
            with urllib.request.urlopen(auth_req, timeout=3) as r:
                st = json.loads(r.read().decode("utf-8"))
                assert st["ok"] is True and st["version"] == "7.2.0"
            # Set-of-Mark (#ID) endpoint check
            sm_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/som", headers={"Authorization": f"Bearer {win.TOKEN}"})
            with urllib.request.urlopen(sm_req, timeout=3) as r:
                sm = json.loads(r.read().decode("utf-8"))
                assert sm["ok"] is True and "marks" in sm
            # Diagnostics self-test
            d_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/diagnostics", headers={"Authorization": f"Bearer {win.TOKEN}"})
            with urllib.request.urlopen(d_req, timeout=3) as r:
                diag = json.loads(r.read().decode("utf-8"))
                assert diag["ok"] is True and diag["gridMode"] == "20x20" and diag["corsPnaEnabled"] is True and diag["zoomCropSize"] == 560 and diag["bankingLock"] is True and diag["packToolCount"] == 1350 and diag["packCount"] == 45 and diag["workflowEngine"] is True and diag["mcBridge"] is True and diag["localPreviewFps"] == 60
            # Direct Minecraft bridge: status/worlds + datapack install + path-traversal rejection
            mc_st_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/mc/status", headers={"Authorization": f"Bearer {win.TOKEN}"})
            with urllib.request.urlopen(mc_st_req, timeout=3) as r:
                mc_st = json.loads(r.read().decode("utf-8"))
                assert mc_st["ok"] is True and "password" not in mc_st and "hasPassword" in mc_st
            mc_w_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/mc/worlds", headers={"Authorization": f"Bearer {win.TOKEN}"})
            with urllib.request.urlopen(mc_w_req, timeout=3) as r:
                assert json.loads(r.read().decode("utf-8"))["ok"] is True
            mc_bad_req = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/mc/install_datapack",
                data=json.dumps({"world": "../etc"}).encode("utf-8"),
                headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                method="POST",
            )
            try:
                urllib.request.urlopen(mc_bad_req, timeout=3)
                assert False, "Path traversal world name must be rejected"
            except urllib.error.HTTPError as e:
                assert e.code == 400
            # Test mc_rcon.install_datapack directly in isolated fake .minecraft/saves
            import mc_rcon
            with tempfile.TemporaryDirectory() as mctd:
                mc_root = pathlib.Path(mctd)
                wdir = mc_root / "saves" / "TestWorld"
                wdir.mkdir(parents=True)
                (wdir / "level.dat").write_bytes(b"fake")
                wlist = mc_rcon.list_worlds(mc_root)
                assert len(wlist) == 1 and wlist[0]["name"] == "TestWorld" and wlist[0]["hasLumenDeskPack"] is False
                inst = mc_rcon.install_datapack("TestWorld", mc_root)
                assert inst["ok"] is True and "safe_shelter" in inst["functions"]
                dp_root = wdir / "datapacks" / "lumendesk_mc_pack"
                assert (dp_root / "pack.mcmeta").is_file()
                pm = json.loads((dp_root / "pack.mcmeta").read_text(encoding="utf-8"))
                assert pm["pack"]["max_format"] == [121, 0] and "supported_formats" not in pm["pack"]
                assert (dp_root / "data" / "lumendesk" / "function" / "safe_shelter.mcfunction").is_file()
                assert (dp_root / "data" / "lumendesk" / "functions" / "starter_kit.mcfunction").is_file()
                assert mc_rcon.install_datapack("../escape", mc_root)["ok"] is False
                assert mc_rcon.list_worlds(mc_root)[0]["hasLumenDeskPack"] is True
            # 1,350 Real Modular Tools across 45 Packs (+1,000 System-Level Tools!)
            pk_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/packs", headers={"Authorization": f"Bearer {win.TOKEN}"})
            with urllib.request.urlopen(pk_req, timeout=3) as r:
                pk = json.loads(r.read().decode("utf-8"))
                assert pk["ok"] is True and pk["packCount"] == 45 and pk["toolCount"] == 1350
            for tname, targs in [
                ("sys_cpu_count_logical", {}),
                ("sys_storage_free_gb", {}),
                ("sys_clipboard_text_slugify", {"text": "Hello Lumen Desk 6.5"}),
                ("sys_office_data_cagr_calc", {"start": 100, "end": 200, "years": 4}),
                ("sys_game_perf_mc_chunk_from_coord", {"x": 32, "z": -16}),
                ("sys_security_audit_banking_lock_status", {}),
                ("sys_env_paths_safe_env_keys", {}),
                ("craft_recipe_lookup", {"item": "iron pickaxe"}),
                ("word_stats", {"text": "hello world lumen desk"}),
                ("create_note", {"title": "ci", "body": "note ok"}),
                ("xl_build_xlookup", {"lookupValue": "A2", "lookupArray": "Sheet2!A:A", "returnArray": "Sheet2!B:B"}),
                ("mc_nether_portal_coord_calc", {"x": 800, "y": 64, "z": -400}),
                ("mc_anvil_xp_order_optimizer", {"bookCosts": [1, 2, 3, 4]}),
                ("ppt_check_slide_contrast", {"fg": "#FFFFFF", "bg": "#0D111A"}),
                ("prec_subpixel_nudge", {"nx": 0.5, "ny": 0.5, "dxPx": 10, "dyPx": -5}),
            ]:
                pr = urllib.request.Request(
                    f"http://127.0.0.1:{port}/api/packs/run",
                    data=json.dumps({"tool": tname, "args": targs}).encode("utf-8"),
                    headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                    method="POST",
                )
                with urllib.request.urlopen(pr, timeout=3) as r:
                    assert json.loads(r.read().decode("utf-8"))["ok"] is True, tname
            # Composable Pipeline Engine dry-run + live run
            wf_req = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/packs/workflow",
                data=json.dumps({"steps": [{"tool": "mc_nether_portal_coord_calc", "args": {"x": 800, "y": 64, "z": -400}}, {"tool": "mc_craft_recipe_grid", "args": {"item": "diamond pickaxe"}}]}).encode("utf-8"),
                headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                method="POST",
            )
            with urllib.request.urlopen(wf_req, timeout=3) as r:
                wf = json.loads(r.read().decode("utf-8"))
                assert wf["ok"] is True and wf["stepsRun"] == 2
            # Real stdlib OOXML round-trip for Excel, Word & PowerPoint inside sandboxed Downloads!
            dl_dir = pathlib.Path.home() / "Downloads"
            dl_dir.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(dir=str(dl_dir)) as otd:
                xp = str(pathlib.Path(otd) / "ci_test.xlsx")
                dp = str(pathlib.Path(otd) / "ci_test.docx")
                pp = str(pathlib.Path(otd) / "ci_test.pptx")
                for tn, ta in [
                    ("xl_create_sheet", {"path": xp, "sheet": "Sales", "rows": [["Region", "Amt"], ["North", 100], ["North", 50], ["South", 200]]}),
                    ("xl_group_by_aggregate", {"path": xp, "sheet": "Sales", "groupCol": 0, "valueCol": 1}),
                    ("xl_build_kpi_summary_card", {"path": xp, "sheet": "Sales", "valueCol": 1}),
                    ("word_new_from_template", {"path": dp, "title": "CI Report", "body": "Hello world. This was tested cleanly."}),
                    ("word_check_readability", {"path": dp}),
                    ("ppt_new_deck_from_outline", {"path": pp, "slides": [{"title": "Intro", "body": "LumenDesk 6.4", "notes": "Keep crisp"}]}),
                    ("ppt_check_word_density", {"path": pp}),
                ]:
                    pr = urllib.request.Request(
                        f"http://127.0.0.1:{port}/api/packs/run",
                        data=json.dumps({"tool": tn, "args": ta}).encode("utf-8"),
                        headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                        method="POST",
                    )
                    with urllib.request.urlopen(pr, timeout=5) as r:
                        res_o = json.loads(r.read().decode("utf-8"))
                        assert res_o["ok"] is True, f"{tn}: {res_o}"
            # Pack sandbox blocks ~/.ssh
            pk_bad = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/packs/run",
                data=json.dumps({"tool": "fs_search", "args": {"path": "~/.ssh", "query": "id"}}).encode("utf-8"),
                headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                method="POST",
            )
            try:
                urllib.request.urlopen(pk_bad, timeout=3)
                assert False, "Pack fs_search should block ~/.ssh"
            except urllib.error.HTTPError as e:
                assert e.code == 400
            # System info + Persistent Macro save + list + Burst
            si_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/system_info", headers={"Authorization": f"Bearer {win.TOKEN}"})
            with urllib.request.urlopen(si_req, timeout=3) as r:
                assert json.loads(r.read().decode("utf-8"))["ok"] is True
            # Sandboxed FS blocks sensitive dirs
            fs_bad = urllib.request.Request(f"http://127.0.0.1:{port}/api/fs/list", data=json.dumps({"path": "~/.ssh"}).encode("utf-8"), headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"}, method="POST")
            try:
                urllib.request.urlopen(fs_bad, timeout=3)
                assert False, "FS sandbox should block ~/.ssh"
            except urllib.error.HTTPError as e:
                assert e.code == 400
            m_save = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/macros",
                data=json.dumps({"name": "ci_test_macro", "steps": [{"tool": "wait", "ms": 10}]}).encode("utf-8"),
                headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                method="POST"
            )
            with urllib.request.urlopen(m_save, timeout=3) as r:
                assert json.loads(r.read().decode("utf-8"))["ok"] is True
            m_run = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/macros/run",
                data=json.dumps({"name": "ci_test_macro"}).encode("utf-8"),
                headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                method="POST"
            )
            with urllib.request.urlopen(m_run, timeout=3) as r:
                assert json.loads(r.read().decode("utf-8"))["stepsRun"] == 1
            # 18ms Game Burst endpoint
            b_req = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/game/burst",
                data=json.dumps({"steps": [{"tool": "wait", "ms": 5}, {"tool": "wait", "ms": 5}]}).encode("utf-8"),
                headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                method="POST"
            )
            with urllib.request.urlopen(b_req, timeout=3) as r:
                assert json.loads(r.read().decode("utf-8"))["burstSteps"] == 2
            # Bank Safe zero-trace pause MUST pause subsequent control calls & block pack tools
            bs_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/bank_safe", data=b"{}", headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"}, method="POST")
            with urllib.request.urlopen(bs_req, timeout=3) as r:
                bs = json.loads(r.read().decode("utf-8"))
                assert bs["ok"] is True and bs["paused"] is True and bs["bankingLock"] is True
            pk_blk = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/packs/run",
                data=json.dumps({"tool": "word_stats", "args": {"text": "test"}}).encode("utf-8"),
                headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"},
                method="POST",
            )
            try:
                urllib.request.urlopen(pk_blk, timeout=3)
                assert False, "Pack tools should be blocked while Bank Safe paused"
            except urllib.error.HTTPError as e:
                assert e.code in (400, 403)
            # Also verify hard banking lock inside tool_packs directly
            import tool_packs
            assert tool_packs.execute_pack_tool("word_stats", {"text": "test"}, bank_blocked=True).get("blockedBy") == "BANKING_LOCK"
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/studio?token={win.TOKEN}", timeout=3) as r:
                html = r.read().decode("utf-8")
                assert "Lumen" in html and "7.2.0" in html and "copyTok" in html and "rotateTok" in html and "runDiag" in html and "bankSafe" in html and "toggleStream" in html and "60 FPS" in html and "loadPacks" in html and "openToolsModal" in html and "plannerModel" in html and "domainMode" in html and "mcInstallPack" in html and "mcSendRcon" in html and "chessModal" in html
        finally:
            srv.shutdown()
            srv.server_close()

if __name__ == "__main__":
    test_privacy_shield()
    test_safety_gate_and_audit()
    test_token_cleaning()
    test_live_http_health_and_studio()
    print("test_win50 OK")

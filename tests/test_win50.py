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
                assert body["ok"] is True and body["version"] == "6.2.0"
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
                assert st["ok"] is True and st["version"] == "6.2.0"
            # Diagnostics self-test
            d_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/diagnostics", headers={"Authorization": f"Bearer {win.TOKEN}"})
            with urllib.request.urlopen(d_req, timeout=3) as r:
                diag = json.loads(r.read().decode("utf-8"))
                assert diag["ok"] is True and diag["gridMode"] == "20x20" and diag["corsPnaEnabled"] is True and diag["zoomCropSize"] == 560 and diag["bankingLock"] is True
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
            # Bank Safe zero-trace pause MUST pause subsequent control calls
            bs_req = urllib.request.Request(f"http://127.0.0.1:{port}/api/bank_safe", data=b"{}", headers={"Authorization": f"Bearer {win.TOKEN}", "Content-Type": "application/json"}, method="POST")
            with urllib.request.urlopen(bs_req, timeout=3) as r:
                bs = json.loads(r.read().decode("utf-8"))
                assert bs["ok"] is True and bs["paused"] is True and bs["bankingLock"] is True
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/studio?token={win.TOKEN}", timeout=3) as r:
                html = r.read().decode("utf-8")
                assert "Lumen" in html and "6.2.0" in html and "copyTok" in html and "rotateTok" in html and "runDiag" in html and "bankSafe" in html
        finally:
            srv.shutdown()
            srv.server_close()

if __name__ == "__main__":
    test_privacy_shield()
    test_safety_gate_and_audit()
    test_token_cleaning()
    test_live_http_health_and_studio()
    print("test_win50 OK")

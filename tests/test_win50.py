import sys, pathlib
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent / "windows"))
import lumendesk_win as win

def test_privacy_shield():
    win.STATE.privacy_enabled = True
    assert win.STATE.is_frontmost_sensitive("1Password - Vault")
    assert win.STATE.is_frontmost_sensitive("PayPal Checkout")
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

def test_live_http_health_and_studio():
    import json, threading, urllib.request
    srv = win.ThreadingHTTPServer(("127.0.0.1", 0), win.AuraHandler)
    port = srv.server_address[1]
    t = threading.Thread(target=srv.serve_forever, daemon=True)
    t.start()
    try:
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=3) as r:
            body = json.loads(r.read().decode("utf-8"))
            assert body["ok"] is True and body["version"] == "5.3.0"
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/studio?token={win.TOKEN}", timeout=3) as r:
            html = r.read().decode("utf-8")
            assert "Lumen" in html and "5.3.0" in html and "installUpd" in html
    finally:
        srv.shutdown()
        srv.server_close()

if __name__ == "__main__":
    test_privacy_shield()
    test_safety_gate_and_audit()
    test_live_http_health_and_studio()
    print("test_win50 OK")

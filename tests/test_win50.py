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

if __name__ == "__main__":
    test_privacy_shield()
    test_safety_gate_and_audit()
    print("test_win50 OK")

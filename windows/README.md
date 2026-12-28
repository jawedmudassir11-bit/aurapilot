# LumenDesk 4.0 for Windows

Native Windows 10/11 companion engine with **Per-Monitor DPI Awareness V2**, **curved-corner Liquid Blue overlay**, **10×10 Precision Grid Grounding**, **3× Zoom-Verify Crop**, and exact API parity with macOS `LumenDesk.app` (`http://127.0.0.1:47921`).

## One-File Quick Setup
Double-click **`Setup-LumenDesk.bat`** in the repo root (or run `python install.py`), which installs `mss` + `pillow`, starts `lumendesk_win.py`, pairs your token, and opens `chrome://extensions`.

## Manual Start
```powershell
pip install mss pillow
python windows\lumendesk_win.py
```

Emergency Stop anywhere: **`Ctrl + Alt + Shift + Esc`**.

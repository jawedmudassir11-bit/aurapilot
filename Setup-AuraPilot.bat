@echo off
title AuraPilot 4.0 Setup (Windows)
echo ============================================================
echo   AuraPilot 4.0 — One-File Setup for Windows 10 / 11
echo ============================================================
where python >nul 2>nul
if %errorlevel% neq 0 (
  echo Python 3 was not found. Opening python.org download page...
  start https://www.python.org/downloads/
  pause
  exit /b 1
)

if exist "%~dp0install.py" (
  python "%~dp0install.py"
) else (
  echo Downloading AuraPilot universal installer...
  powershell -NoProfile -Command "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/jawedmudassir11-bit/aurapilot/main/install.py' -OutFile '$env:TEMP\aurapilot_install.py'"
  python "%TEMP%\aurapilot_install.py"
)
echo.
pause

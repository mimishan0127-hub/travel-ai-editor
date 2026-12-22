@echo off
title Travel AI Editor - Setup
echo ======================================================
echo   Travel AI Editor - Windows Auto Setup
echo   Installing Python 3.12, FFmpeg, packages, and fonts
echo ======================================================
echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-windows.ps1" -AutoInstallMissing
echo.
echo ======================================================
echo   Setup finished! Now double-click start bat to launch.
echo ======================================================
pause

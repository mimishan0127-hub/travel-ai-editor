@echo off
title Travel AI Editor - Server
echo ============================================
echo   Starting Travel AI Editor (keep window open)
echo   Browser will open at http://127.0.0.1:8765
echo ============================================
cd /d "%~dp0backend"
start "" cmd /c "timeout /t 3 >nul && start http://127.0.0.1:8765"
"%~dp0backend\.venv\Scripts\python.exe" -m uvicorn app.main:app --host 127.0.0.1 --port 8765
pause

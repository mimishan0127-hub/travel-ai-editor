@echo off
chcp 65001 >nul
title Travel AI Editor - 專業旅遊剪輯大腦
echo ============================================
echo   正在啟動 Travel AI Editor（請勿關閉此黑窗）
echo   啟動完成後會自動打開瀏覽器操作畫面...
echo ============================================
cd /d "%~dp0backend"
start "" cmd /c "timeout /t 3 >nul && start http://127.0.0.1:8765"
"%~dp0backend\.venv\Scripts\python.exe" -m uvicorn app.main:app --host 127.0.0.1 --port 8765
pause

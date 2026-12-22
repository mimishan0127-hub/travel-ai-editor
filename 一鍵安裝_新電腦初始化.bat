@echo off
chcp 65001 >nul
title Travel AI Editor - 新電腦一鍵初始化安裝
echo ======================================================
echo   Travel AI Editor - 新電腦一鍵環境安裝（新手友善版）
echo   將自動檢查並安裝 Python 3.12 / FFmpeg 與所需套件
echo   ※ 20 款 Reels 字體已內建於專案中，無須手動安裝字體
echo ======================================================
echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-windows.ps1" -AutoInstallMissing
echo.
echo ======================================================
echo   安裝完成！以後只要點兩下「一鍵啟動_旅剪大腦.bat」即可使用
echo ======================================================
pause

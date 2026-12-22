@echo off
title Travel AI Editor - Pull Latest Updates from GitHub
set "PATH=%PATH%;C:\Program Files\Git\cmd;C:\Program Files\GitHub CLI"
cd /d "%~dp0"
echo ============================================================
echo   Pulling latest Travel AI Editor code from GitHub...
echo ============================================================
echo.
git pull origin main
if exist "%~dp0frontend\package.json" (
    where npm.cmd >nul 2>&1
    if not errorlevel 1 (
        echo.
        echo [Frontend] Updating web UI bundle...
        pushd "%~dp0frontend"
        if not exist "node_modules" call npm.cmd install
        call npm.cmd run build
        popd
    )
)
echo.
echo ============================================================
echo   Update complete! Double-click start bat to launch.
echo ============================================================
pause

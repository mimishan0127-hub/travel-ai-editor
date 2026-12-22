@echo off
title Travel AI Editor - GitHub Private Repo Sync
set "PATH=%PATH%;C:\Program Files\Git\cmd;C:\Program Files\GitHub CLI"
cd /d "%~dp0"
echo ============================================================
echo   Travel AI Editor - GitHub Private Repo Sync
echo   (.env secrets and video files are ignored by .gitignore)
echo ============================================================
echo.
gh auth status >nul 2>&1
if errorlevel 1 (
    echo [Step 1] Logging into GitHub in your browser...
    gh auth login -p https -h github.com -w
    if errorlevel 1 (
        echo [Error] GitHub login failed.
        pause
        exit /b 1
    )
)
git remote get-url origin >nul 2>&1
if errorlevel 1 (
    echo [Step 2] Creating PRIVATE repo travel-ai-editor and pushing...
    gh repo create travel-ai-editor --private --source=. --remote=origin --push
) else (
    echo [Sync] Pushing latest updates to GitHub...
    git add .
    git commit -m "Sync updates from PC" >nul 2>&1
    git push -u origin main
)
echo.
echo Done!
pause

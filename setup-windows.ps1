# Travel AI Editor - Windows 一鍵環境檢查、安裝與換機初始化腳本
# 用法：在專案根目錄執行 .\setup-windows.ps1

param(
    [switch]$AutoInstallMissing
)

Write-Host "=================================================" -ForegroundColor Cyan
Write-Host " Travel AI Editor - Windows 環境檢查與初始化工具 " -ForegroundColor Cyan
Write-Host "=================================================" -ForegroundColor Cyan

$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $projectRoot

function Test-Tool($name, $wingetId) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) {
        Write-Host "[OK] $name 已安裝：$($cmd.Source)" -ForegroundColor Green
        return $true
    }
    Write-Host "[缺少] 找不到 $name" -ForegroundColor Yellow
    if ($AutoInstallMissing) {
        Write-Host " -> 正在透過 winget 安裝 $wingetId ..." -ForegroundColor Cyan
        winget install -e --id $wingetId --accept-package-agreements --accept-source-agreements
        return $true
    } else {
        Write-Host " -> 建議執行：winget install -e --id $wingetId" -ForegroundColor Gray
        return $false
    }
}

$hasPython = Test-Tool "python" "Python.Python.3.12"
$hasFfmpeg = Test-Tool "ffmpeg" "Gyan.FFmpeg"
$hasNode   = Test-Tool "node"   "OpenJS.NodeJS.LTS"

if (-not (Test-Path "$projectRoot\.env")) {
    Copy-Item "$projectRoot\.env.example" "$projectRoot\.env"
    Write-Host "[建立] 已從 .env.example 建立本機 .env 設定檔（請確認 DATA_DIR 磁碟路徑）" -ForegroundColor Green
}

if ($hasPython) {
    $venvPath = "$projectRoot\backend\.venv"
    if (-not (Test-Path $venvPath)) {
        Write-Host "[建立] 正在建立 Python 虛擬環境..." -ForegroundColor Cyan
        python -m venv $venvPath
    }
    Write-Host "[安裝] 正在安裝後端 Python 套件..." -ForegroundColor Cyan
    & "$venvPath\Scripts\pip.exe" install -r "$projectRoot\backend\requirements.txt"
    Write-Host "[字體] 正在檢查並補齊 20 款內建開源 Reels 字體..." -ForegroundColor Cyan
    Push-Location "$projectRoot\backend"
    & "$venvPath\Scripts\python.exe" -c "from app.services.fonts_subtitles import download_portable_fonts; r = download_portable_fonts(); print('Fonts ready:', r['downloaded_count'], 'downloaded,', r['skipped_count'], 'cached')"
    Pop-Location
}

if ($hasNode) {
    Write-Host "[安裝] 正在安裝前端 PWA 套件..." -ForegroundColor Cyan
    Push-Location "$projectRoot\frontend"
    npm.cmd install
    Pop-Location
}

Write-Host ""
Write-Host "初始化檢查完成！啟動方式請參考 README.md 或執行 start-server.ps1。" -ForegroundColor Green

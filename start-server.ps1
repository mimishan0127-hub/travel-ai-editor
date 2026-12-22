# 啟動 Travel AI Editor 伺服器（自動讀取 .env 與 DATA_DIR）
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$venvPython = Join-Path $projectRoot "backend\.venv\Scripts\python.exe"

if (-not (Test-Path $venvPython)) {
    Write-Host "尚未建立虛擬環境，請先執行 .\setup-windows.ps1" -ForegroundColor Red
    exit 1
}

Set-Location (Join-Path $projectRoot "backend")
& $venvPython -m uvicorn app.main:app --host 127.0.0.1 --port 8765

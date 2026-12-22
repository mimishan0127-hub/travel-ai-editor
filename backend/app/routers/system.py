from __future__ import annotations

import base64
import io
import shutil
from pathlib import Path
from typing import Dict

import qrcode
from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel

from ..config import settings
from .. import db
from ..security import (
    create_pairing_code,
    exchange_pairing_code,
    is_localhost_request,
    require_auth,
)
from ..services.editor_brain import EMOTION_PROFILES, THEME_PROFILES
from ..services.ffmpeg_utils import detect_hardware_encoder
from ..services.fonts_subtitles import VOICE_CATALOG, download_portable_fonts, get_font_catalog_with_status
from ..services.lut_generator import LUT_CATALOG, ensure_all_luts_generated
from ..services.renderer import TRANSITION_CATALOG

router = APIRouter(prefix="/api/system", tags=["system"])


class PairExchangeRequest(BaseModel):
    code: str
    device_name: str = "OPPO Find X8"


class SwitchDriveRequest(BaseModel):
    new_data_dir: str


class SetWatchDirRequest(BaseModel):
    watch_import_dir: str


@router.get("/health")
def health() -> Dict[str, object]:
    return {
        "status": "ok",
        "require_auth": settings.require_auth,
        "data_dir": str(settings.data_dir),
    }


@router.get("/catalogs")
def get_catalogs(_user: dict = Depends(require_auth)) -> Dict[str, object]:
    ensure_all_luts_generated()
    return {
        "themes": [
            {"id": k, "label": v["label"], "desc": v["desc"]}
            for k, v in THEME_PROFILES.items()
        ],
        "emotions": [
            {"id": k, "label": v["label"], "tone": v["tone"]}
            for k, v in EMOTION_PROFILES.items()
        ],
        "luts": LUT_CATALOG,
        "transitions": TRANSITION_CATALOG,
        "fonts": get_font_catalog_with_status(),
        "voices": VOICE_CATALOG,
    }


@router.post("/fonts/download")
def download_all_fonts(_user: dict = Depends(require_auth)) -> Dict[str, object]:
    """Download all open-source Reels fonts into portable backend/assets/fonts/."""
    res = download_portable_fonts()
    return {
        "ok": True,
        **res,
        "message": f"已完成字體包下載（新下載 {res['downloaded_count']} 款、已內建 {res['skipped_count']} 款）",
    }


@router.get("/info")
def system_info(_user: dict = Depends(require_auth)) -> Dict[str, object]:
    enc = detect_hardware_encoder()
    proxy_bytes = _dir_size(settings.data_dir / "proxies") + _dir_size(settings.data_dir / "temp")
    render_bytes = _dir_size(settings.data_dir / "renders")
    upload_bytes = _dir_size(settings.data_dir / "uploads") + _dir_size(settings.data_dir / "normalized")

    return {
        "data_dir": str(settings.data_dir),
        "watch_import_dir": str(settings.watch_import_dir) if settings.watch_import_dir else "",
        "drives": settings.list_available_drives(),
        "encoder": enc,
        "gemini_configured": bool(settings.gemini_api_key),
        "allow_link_import": settings.allow_link_import,
        "require_auth": settings.require_auth,
        "storage_mb": {
            "uploads_and_normalized": round(upload_bytes / (1024**2), 2),
            "proxies_and_temp": round(proxy_bytes / (1024**2), 2),
            "renders": round(render_bytes / (1024**2), 2),
        },
        "devices": db.list_auth_devices(),
    }


@router.post("/switch-data-dir")
def switch_data_dir(req: SwitchDriveRequest, request: Request, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    if not is_localhost_request(request):
        raise HTTPException(status_code=403, detail="為確保資安，切換硬碟路徑僅允許在電腦本機操作")
    try:
        new_path = settings.switch_data_dir(req.new_data_dir)
        db.init_db()
        ensure_all_luts_generated()
        return {"ok": True, "data_dir": str(new_path), "message": f"已切換資料硬碟至 {new_path}"}
    except Exception as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@router.post("/set-watch-dir")
def set_watch_dir(req: SetWatchDirRequest, request: Request, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    if not is_localhost_request(request):
        raise HTTPException(status_code=403, detail="為確保資安，設定本機同步資料夾僅允許在電腦本機操作")
    try:
        resolved = settings.set_watch_import_dir(req.watch_import_dir)
        return {
            "ok": True,
            "watch_import_dir": str(resolved) if resolved else "",
            "message": f"已綁定私人同步資料夾：{resolved}" if resolved else "已清除同步資料夾設定",
        }
    except Exception as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@router.post("/cleanup-proxies")
def cleanup_proxies(_user: dict = Depends(require_auth)) -> Dict[str, object]:
    """One-click Proxy & Temp cleanup (preserves 4K originals, timeline.json, and final renders)."""
    freed = 0
    for folder in (settings.data_dir / "proxies", settings.data_dir / "temp"):
        if folder.exists():
            freed += _dir_size(folder)
            shutil.rmtree(folder, ignore_errors=True)
            folder.mkdir(parents=True, exist_ok=True)
    return {
        "ok": True,
        "freed_mb": round(freed / (1024**2), 2),
        "message": "已清理所有代理檔與算圖快取（完整保留 4K 原片、timeline.json 與成片）",
    }


@router.post("/pairing/create")
def generate_qr_pairing(request: Request) -> Dict[str, object]:
    """Only localhost can generate a single-use 5-minute QR pairing code for phone connection."""
    if not is_localhost_request(request):
        raise HTTPException(status_code=403, detail="請在電腦本機產生一次性手機配對 QR Code")
    pair = create_pairing_code(ttl_minutes=5)
    qr = qrcode.make(pair["code"])
    buf = io.BytesIO()
    qr.save(buf, format="PNG")
    qr_b64 = base64.b64encode(buf.getvalue()).decode("ascii")
    return {
        **pair,
        "qr_png_data_url": f"data:image/png;base64,{qr_b64}",
    }


@router.post("/pairing/exchange")
def complete_pairing(req: PairExchangeRequest) -> Dict[str, object]:
    return exchange_pairing_code(req.code, req.device_name)


@router.delete("/devices/{device_id}")
def revoke_device(device_id: str, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    ok = db.revoke_auth_device(device_id)
    if not ok:
        raise HTTPException(status_code=404, detail="找不到裝置")
    return {"ok": True, "message": "已立即撤銷該裝置的存取憑證"}


@router.delete("/preferences")
def clear_preferences(_user: dict = Depends(require_auth)) -> Dict[str, object]:
    db.reset_preferences()
    return {"ok": True, "message": "已重置個人審美記憶權重"}


def _dir_size(path: Path) -> int:
    if not path.exists():
        return 0
    total = 0
    for f in path.rglob("*"):
        if f.is_file():
            try:
                total += f.stat().st_size
            except OSError:
                pass
    return total

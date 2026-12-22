from __future__ import annotations

import mimetypes
from pathlib import Path

from fastapi import APIRouter, Depends, HTTPException
from fastapi.responses import FileResponse

from ..config import settings
from .. import db
from ..security import require_auth, safe_resolve_under, sanitize_filename
from ..services.fonts_subtitles import FONT_CATALOG, get_fonts_dir

router = APIRouter(prefix="/api/media", tags=["media"])


@router.get("/thumb/{select_id}")
def get_select_thumbnail(select_id: str, _user: dict = Depends(require_auth)):
    with db.get_conn() as conn:
        row = conn.execute(
            "SELECT thumb_path FROM selects_clips WHERE id = ?", (select_id,)
        ).fetchone()
    if not row or not row["thumb_path"]:
        raise HTTPException(status_code=404, detail="找不到縮圖")
    p = Path(row["thumb_path"]).resolve()
    safe_resolve_under(settings.data_dir, str(p.relative_to(settings.data_dir.resolve())))
    if not p.exists():
        raise HTTPException(status_code=404, detail="縮圖檔案不存在")
    return FileResponse(str(p), media_type="image/jpeg")


@router.get("/proxy/{asset_id}")
def stream_asset_proxy(asset_id: str, _user: dict = Depends(require_auth)):
    """Stream lightweight 720p proxy MP4 for instant Selects clip preview (supports seeking!)."""
    asset = db.get_asset(asset_id)
    if not asset:
        raise HTTPException(status_code=404, detail="找不到素材")
    raw = asset.get("proxy_path") or asset.get("normalized_path") or asset.get("file_path")
    if not raw:
        raise HTTPException(status_code=404, detail="找不到代理檔")
    p = Path(raw).resolve()
    safe_resolve_under(settings.data_dir, str(p.relative_to(settings.data_dir.resolve())))
    if not p.exists():
        raise HTTPException(status_code=404, detail="影片檔案不存在")
    return FileResponse(str(p), media_type="video/mp4")


@router.get("/asset-thumb/{asset_id}")
def get_asset_thumbnail(asset_id: str, _user: dict = Depends(require_auth)):
    asset = db.get_asset(asset_id)
    if not asset or not asset.get("thumb_path"):
        raise HTTPException(status_code=404, detail="找不到影片縮圖")
    p = Path(asset["thumb_path"]).resolve()
    safe_resolve_under(settings.data_dir, str(p.relative_to(settings.data_dir.resolve())))
    if not p.exists():
        raise HTTPException(status_code=404, detail="縮圖檔案不存在")
    return FileResponse(str(p), media_type="image/jpeg")


@router.get("/render/{project_id}/{quality}/{variant}")
def download_render(
    project_id: str,
    quality: str,
    variant: str,
    _user: dict = Depends(require_auth),
):
    if quality not in {"fast_480p", "preview_1080p", "final_4k"} or variant not in {"final", "clean"}:
        raise HTTPException(status_code=400, detail="無效的輸出規格參數")
    proj_safe = sanitize_filename(project_id)
    target = safe_resolve_under(
        settings.data_dir / "renders", proj_safe, f"{proj_safe}_{quality}_{variant}.mp4"
    )
    if not target.exists():
        raise HTTPException(status_code=404, detail="尚未產出該版本的成片")
    return FileResponse(
        str(target),
        media_type="video/mp4",
        filename=f"{proj_safe}_{quality}_{variant}.mp4",
    )


@router.get("/cover/{project_id}/{ratio}")
def get_cover_image(
    project_id: str,
    ratio: str,
    _user: dict = Depends(require_auth),
):
    if ratio not in {"9x16", "3x4"}:
        raise HTTPException(status_code=400, detail="封面比例僅支援 9x16 或 3x4")
    proj_safe = sanitize_filename(project_id)
    target = safe_resolve_under(
        settings.data_dir / "renders", proj_safe, f"{proj_safe}_cover_{ratio}.jpg"
    )
    if not target.exists():
        raise HTTPException(status_code=404, detail="尚未產生封面圖")
    return FileResponse(str(target), media_type="image/jpeg", filename=f"{proj_safe}_cover_{ratio}.jpg")


@router.get("/audio/{asset_id}")
def stream_audio_asset(asset_id: str, _user: dict = Depends(require_auth)):
    """Stream uploaded project background music for live timeline preview."""
    asset = db.get_asset(asset_id)
    if not asset:
        raise HTTPException(status_code=404, detail="找不到配樂素材")
    raw = asset.get("file_path") or asset.get("normalized_path")
    if not raw:
        raise HTTPException(status_code=404, detail="找不到配樂檔案")
    p = Path(raw).resolve()
    safe_resolve_under(settings.data_dir, str(p.relative_to(settings.data_dir.resolve())))
    if not p.exists():
        raise HTTPException(status_code=404, detail="配樂檔案不存在")
    mime, _ = mimetypes.guess_type(str(p))
    return FileResponse(str(p), media_type=mime or "audio/mpeg")


@router.get("/font/{font_id}")
def get_bundled_font(font_id: str, _user: dict = Depends(require_auth)):
    """Serve bundled portable TTF font so browser live preview matches FFmpeg ASS rendering."""
    entry = next((f for f in FONT_CATALOG if f["id"] == font_id), None)
    if not entry:
        raise HTTPException(status_code=404, detail="找不到字體")
    fname = entry.get("file") or ""
    if not fname:
        raise HTTPException(status_code=404, detail="此字體為系統內建字體，無須下載檔案")
    portable = (get_fonts_dir() / fname).resolve()
    if portable.exists():
        return FileResponse(
            str(portable),
            media_type="font/ttf",
            headers={"Cache-Control": "public, max-age=86400"},
        )
    data_font = (settings.data_dir / "fonts" / fname).resolve()
    if data_font.exists():
        safe_resolve_under(settings.data_dir, str(data_font.relative_to(settings.data_dir.resolve())))
        return FileResponse(
            str(data_font),
            media_type="font/ttf",
            headers={"Cache-Control": "public, max-age=86400"},
        )
    raise HTTPException(status_code=404, detail="尚未下載此字體檔案")

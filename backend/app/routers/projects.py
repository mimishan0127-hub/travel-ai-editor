from __future__ import annotations

import shutil
import uuid
from pathlib import Path
from typing import Dict, List, Optional

import httpx
from fastapi import APIRouter, BackgroundTasks, Depends, File, Form, HTTPException, UploadFile
from pydantic import BaseModel

from ..config import settings
from .. import db
from ..models import CreateProjectRequest
from ..security import require_auth, safe_resolve_under, sanitize_filename, validate_external_import_url
from ..services.ingest import (
    AUDIO_EXTS,
    VIDEO_EXTS,
    assemble_chunks,
    compute_sha256,
    process_ingested_file,
    reanalyze_project_videos,
    save_upload_chunk,
)

router = APIRouter(prefix="/api/projects", tags=["projects"])


class AssembleRequest(BaseModel):
    upload_id: str
    filename: str
    total_chunks: int
    kind: str = "video"


class UpdateSelectRequest(BaseModel):
    must_include: Optional[bool] = None
    excluded: Optional[bool] = None
    color_tag: Optional[str] = None


class ImportLinkRequest(BaseModel):
    url: str
    kind: str = "video"
    filename: str = "imported_clip.mp4"


@router.get("")
def list_projects(_user: dict = Depends(require_auth)) -> List[Dict[str, object]]:
    return db.list_projects()


@router.post("")
def create_project(req: CreateProjectRequest, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    return db.create_project(
        name=req.name.strip(),
        core_emotion=req.core_emotion,
        aspect_ratio=req.aspect_ratio,
        target_duration_sec=req.target_duration_sec,
    )


@router.delete("/{project_id}")
def delete_entire_project(project_id: str, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    """Delete an entire project along with all its uploaded videos, music, proxies, and renders."""
    proj = db.get_project(project_id)
    if not proj:
        raise HTTPException(status_code=404, detail="找不到指定專案")
    db.delete_project(project_id)
    proj_safe = sanitize_filename(project_id)
    for sub in ("uploads", "normalized", "proxies", "music", "renders"):
        folder = safe_resolve_under(settings.data_dir / sub, proj_safe)
        if folder.exists():
            shutil.rmtree(folder, ignore_errors=True)
    cache_dir = safe_resolve_under(settings.data_dir / "temp", f"{proj_safe}_segcache")
    if cache_dir.exists():
        shutil.rmtree(cache_dir, ignore_errors=True)
    return {"ok": True, "deleted_id": project_id, "name": proj["name"]}


@router.get("/{project_id}")
def get_project_detail(project_id: str, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    proj = db.get_project(project_id)
    if not proj:
        raise HTTPException(status_code=404, detail="找不到專案")
    return {
        "project": proj,
        "videos": db.list_assets(project_id, kind="video"),
        "music": db.list_assets(project_id, kind="music"),
        "selects": db.list_selects(project_id),
        "timeline": db.get_timeline(project_id),
        "jobs": db.list_jobs(project_id, limit=60),
    }


@router.delete("/{project_id}/assets/{asset_id}")
def delete_project_asset(
    project_id: str,
    asset_id: str,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    """Delete an uploaded video or music asset from DB and safely remove its local files in DATA_DIR."""
    removed = db.delete_asset(project_id, asset_id)
    if not removed:
        raise HTTPException(status_code=404, detail="找不到指定素材")

    data_root = settings.data_dir.resolve()
    for key in ("file_path", "normalized_path", "proxy_path", "thumb_path"):
        raw = removed.get(key)
        if not raw:
            continue
        p = Path(raw).resolve()
        try:
            p.relative_to(data_root)
            p.unlink(missing_ok=True)
        except ValueError:
            pass
    return {"ok": True, "deleted_id": asset_id, "name": removed.get("original_name", "")}


@router.post("/{project_id}/upload/chunk")
async def upload_chunk(
    project_id: str,
    upload_id: str = Form(...),
    chunk_index: int = Form(...),
    chunk: UploadFile = File(...),
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    """Resumable chunked upload endpoint for large 4K travel videos over mobile networks."""
    if not db.get_project(project_id):
        raise HTTPException(status_code=404, detail="找不到專案")
    data = await chunk.read()
    save_upload_chunk(upload_id, chunk_index, data)
    return {"ok": True, "upload_id": upload_id, "chunk_index": chunk_index, "bytes": len(data)}


def _bg_process_ingest(
    job_id: str,
    project_id: str,
    file_path: Path,
    original_name: str,
    sha256: str,
    kind: str,
) -> None:
    try:
        db.update_job(job_id, status="running", progress=0.15, message=f"正在標準化與分析 {original_name}...")
        asset = process_ingested_file(project_id, file_path, original_name, sha256, kind)
        db.update_job(
            job_id,
            status="completed",
            progress=1.0,
            message=f"已完成入庫與四色精選分析：{original_name}",
            result={"asset_id": asset["id"]},
        )
    except Exception as exc:
        db.update_job(job_id, status="failed", progress=1.0, message=f"入庫失敗：{exc}")


@router.post("/{project_id}/upload/complete")
def complete_chunked_upload(
    project_id: str,
    req: AssembleRequest,
    background_tasks: BackgroundTasks,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    if not db.get_project(project_id):
        raise HTTPException(status_code=404, detail="找不到專案")
    ext = Path(req.filename).suffix.lower()
    kind = "music" if (req.kind == "music" or ext in AUDIO_EXTS) else "video"
    assembled_path, sha256 = assemble_chunks(
        project_id, req.upload_id, req.filename, req.total_chunks, kind
    )
    job = db.create_job(project_id, "ingest", f"排隊處理 {req.filename}")
    background_tasks.add_task(
        _bg_process_ingest, job["id"], project_id, assembled_path, req.filename, sha256, kind
    )
    return {"ok": True, "job": job, "sha256": sha256}


@router.post("/{project_id}/import/watch-dir")
def import_from_watch_dir(
    project_id: str,
    background_tasks: BackgroundTasks,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    """Scan local Google Drive / rclone synced private folder (zero OAuth 7-day expiry issues!)."""
    if not db.get_project(project_id):
        raise HTTPException(status_code=404, detail="找不到專案")
    watch_dir = settings.watch_import_dir
    if not watch_dir or not watch_dir.exists():
        raise HTTPException(
            status_code=400,
            detail="尚未設定或找不到 WATCH_IMPORT_DIR，請先在 .env 指定私人 Google Drive 同步資料夾",
        )

    queued = []
    for p in watch_dir.iterdir():
        if not p.is_file():
            continue
        ext = p.suffix.lower()
        if ext not in VIDEO_EXTS and ext not in AUDIO_EXTS:
            continue
        kind = "music" if ext in AUDIO_EXTS else "video"
        sha = compute_sha256(p)
        if db.find_asset_by_sha256(project_id, sha):
            continue
        job = db.create_job(project_id, "ingest", f"從同步資料夾匯入 {p.name}")
        background_tasks.add_task(_bg_process_ingest, job["id"], project_id, p, p.name, sha, kind)
        queued.append({"file": p.name, "job_id": job["id"]})

    return {"ok": True, "queued_count": len(queued), "items": queued}


@router.post("/{project_id}/import/link")
async def import_from_link(
    project_id: str,
    req: ImportLinkRequest,
    background_tasks: BackgroundTasks,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    """Optional link import with strict SSRF, domain allowlist, and max-size guard."""
    if not db.get_project(project_id):
        raise HTTPException(status_code=404, detail="找不到專案")
    safe_url = validate_external_import_url(req.url)
    max_bytes = settings.max_import_file_mb * 1024 * 1024

    safe_name = sanitize_filename(req.filename)
    subdir = "music" if req.kind == "music" else "uploads"
    dest_dir = safe_resolve_under(settings.data_dir / subdir, sanitize_filename(project_id))
    dest_dir.mkdir(parents=True, exist_ok=True)
    dest_file = safe_resolve_under(dest_dir, f"{uuid.uuid4().hex[:8]}_{safe_name}")

    downloaded = 0
    async with httpx.AsyncClient(follow_redirects=False, timeout=120.0) as client:
        async with client.stream("GET", safe_url) as resp:
            if resp.status_code >= 400:
                raise HTTPException(status_code=400, detail=f"無法下載外部連結（HTTP {resp.status_code}）")
            with dest_file.open("wb") as f:
                async for chunk in resp.aiter_bytes(chunk_size=1024 * 512):
                    downloaded += len(chunk)
                    if downloaded > max_bytes:
                        dest_file.unlink(missing_ok=True)
                        raise HTTPException(status_code=413, detail="超過單檔大小上限，已安全中止下載")
                    f.write(chunk)

    sha = compute_sha256(dest_file)
    job = db.create_job(project_id, "ingest", f"連結匯入 {safe_name}")
    background_tasks.add_task(_bg_process_ingest, job["id"], project_id, dest_file, safe_name, sha, req.kind)
    return {"ok": True, "job": job}


@router.post("/{project_id}/reanalyze")
def reanalyze_project(
    project_id: str,
    background_tasks: BackgroundTasks,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    """Re-run 4-Stage Deep Local Vision (natural shot split, tilt filter, action settle, 3-min cluster, A/B-Roll)."""
    if not db.get_project(project_id):
        raise HTTPException(status_code=404, detail="找不到專案")
    job = db.create_job(project_id, "reanalyze", "正在執行 4 階段深度分析（自然切片/水平偵測/3分鐘場景分群/A-B Roll）...")

    def _bg() -> None:
        try:
            db.update_job(job["id"], status="running", progress=0.05, message="開始 4 階段深度分析...")
            res = reanalyze_project_videos(
                project_id,
                progress_cb=lambda p, m: db.update_job(job["id"], progress=p, message=m),
            )
            db.update_job(
                job["id"],
                status="completed",
                progress=1.0,
                message=f"深度分析完成：{res['videos_analyzed']} 支原片 → {res['clusters']} 個場景群組（精選 {res['kept_backups']} 個備用片段）",
                result=res,
            )
        except Exception as exc:
            db.update_job(job["id"], status="failed", progress=1.0, message=f"深度分析失敗：{exc}")

    background_tasks.add_task(_bg)
    return {"ok": True, "job": job}


@router.patch("/{project_id}/selects/{clip_id}")
def patch_select(
    project_id: str,
    clip_id: str,
    req: UpdateSelectRequest,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    updated = db.update_select_flags(
        clip_id,
        must_include=req.must_include,
        excluded=req.excluded,
        color_tag=req.color_tag,
    )
    if not updated:
        raise HTTPException(status_code=404, detail="找不到指定精選片段")
    return updated

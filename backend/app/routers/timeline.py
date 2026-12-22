from __future__ import annotations

from typing import Dict, List

from fastapi import APIRouter, BackgroundTasks, Depends, HTTPException
from pydantic import BaseModel

from .. import db
from ..models import GenerateTimelineRequest, RenderRequest, TimelineDocument
from ..security import require_auth
from ..services.editor_brain import generate_pro_timeline
from ..services.renderer import generate_best_cover_frames, render_timeline_video

router = APIRouter(prefix="/api/projects/{project_id}", tags=["timeline"])


@router.post("/timeline/generate")
def generate_timeline(
    project_id: str,
    req: GenerateTimelineRequest,
    _user: dict = Depends(require_auth),
) -> TimelineDocument:
    try:
        return generate_pro_timeline(project_id, req)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@router.get("/timeline")
def fetch_timeline(project_id: str, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    tl = db.get_timeline(project_id)
    if not tl:
        raise HTTPException(status_code=404, detail="尚未產生剪輯時間軸")
    return tl


@router.put("/timeline")
def update_timeline(
    project_id: str,
    doc: TimelineDocument,
    _user: dict = Depends(require_auth),
) -> TimelineDocument:
    """Save user's post-edit fine-tuning (locked clips, duration, 20 LUTs, 20 transitions, fonts, subtitles)."""
    if doc.project_id != project_id:
        doc.project_id = project_id
    db.save_timeline(project_id, doc.model_dump())
    return doc


def _bg_render(job_id: str, timeline: TimelineDocument, req: RenderRequest) -> None:
    try:
        db.update_job(job_id, status="running", progress=0.05, message=f"開始準備 {req.fps}fps 算圖管線（位元率品質 {req.bitrate_quality}/100）...")
        result = render_timeline_video(
            timeline,
            quality=req.quality,
            fps=req.fps,
            bitrate_quality=req.bitrate_quality,
            export_clean_feed=req.export_clean_feed,
            progress_cb=lambda p, m: db.update_job(job_id, progress=round(p, 2), message=m),
        )
        db.update_job(
            job_id,
            status="completed",
            progress=1.0,
            message=f"{'4K 正式版' if req.quality == 'final_4k' else '1080p 預覽版'} ({req.fps}fps / 品質{req.bitrate_quality}) 算圖完成！",
            result=result,
        )
    except Exception as exc:
        db.update_job(job_id, status="failed", progress=1.0, message=f"算圖失敗：{exc}")


class PreferenceFeedbackRequest(BaseModel):
    select_id: str
    action: str = "remove"  # 'remove' (-0.025) | 'keep' (+0.025)


@router.post("/feedback")
def record_feedback(
    project_id: str,
    req: PreferenceFeedbackRequest,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    """Gently learn user taste (+/-0.025 per click, clamped +/-0.15) without ever over-penalizing."""
    selects = db.list_selects(project_id)
    sel = next((s for s in selects if s["id"] == req.select_id), None)
    if not sel:
        return {"ok": True, "updated": False}
    keys: List[str] = [f"scale:{sel.get('shot_scale', 'medium')}", f"roll:{sel.get('roll_type', 'B')}"]
    for t in (sel.get("content_tags") or []):
        keys.append(f"tag:{t}")
    delta = -0.025 if req.action == "remove" else 0.025
    db.record_preference_feedback(keys, delta=delta)
    return {"ok": True, "updated": True, "delta": delta, "keys": keys}


@router.post("/render")
def start_render(
    project_id: str,
    req: RenderRequest,
    background_tasks: BackgroundTasks,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    tl_dict = db.get_timeline(project_id)
    if not tl_dict:
        raise HTTPException(status_code=400, detail="請先執行 AI 剪輯大腦產生時間軸")
    tl = TimelineDocument(**tl_dict)
    job = db.create_job(project_id, f"render_{req.quality}", "已排入算圖佇列")
    background_tasks.add_task(_bg_render, job["id"], tl, req)
    return {"ok": True, "job": job}


@router.post("/cover/generate")
def generate_covers(
    project_id: str,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    tl_dict = db.get_timeline(project_id)
    if not tl_dict:
        raise HTTPException(status_code=400, detail="請先產生剪輯時間軸")
    tl = TimelineDocument(**tl_dict)
    res = generate_best_cover_frames(project_id, tl)
    return {"ok": True, **res}


@router.get("/jobs/{job_id}")
def get_job_status(project_id: str, job_id: str, _user: dict = Depends(require_auth)) -> Dict[str, object]:
    job = db.get_job(job_id)
    if not job or job["project_id"] != project_id:
        raise HTTPException(status_code=404, detail="找不到任務")
    return job

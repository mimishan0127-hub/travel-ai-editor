from __future__ import annotations

from pathlib import Path
from typing import Dict, List

from fastapi import APIRouter, BackgroundTasks, Depends, HTTPException
from pydantic import BaseModel

from .. import db
from ..models import GenerateTimelineRequest, RenderRequest, TimelineDocument
from ..security import require_auth
from ..services.editor_brain import generate_pro_timeline
from ..services.music_engine import analyze_music_track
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
    """Save user's post-edit fine-tuning (locked clips, duration, 20 LUTs, 30 transitions, fonts, subtitles)."""
    if doc.project_id != project_id:
        doc.project_id = project_id
    db.save_timeline(project_id, doc.model_dump())
    return doc


@router.post("/timeline/snap-beats")
def snap_timeline_to_music_beats(
    project_id: str,
    _user: dict = Depends(require_auth),
) -> Dict[str, object]:
    """Re-align existing timeline clip cut points to the nearest musical beats/downbeats starting from start_offset_sec."""
    tl_dict = db.get_timeline(project_id)
    if not tl_dict:
        raise HTTPException(status_code=400, detail="尚未產生剪輯時間軸")
    tl = TimelineDocument(**tl_dict)
    if not tl.clips:
        raise HTTPException(status_code=400, detail="時間軸沒有任何鏡頭")
    if not tl.music_plan.asset_id:
        raise HTTPException(status_code=400, detail="請先選擇一首背景配樂再執行重拍對齊")

    m_asset = db.get_asset(tl.music_plan.asset_id)
    if not m_asset or not Path(m_asset["file_path"]).exists():
        raise HTTPException(status_code=404, detail="找不到配樂檔案")

    start_offset = max(0.0, float(tl.music_plan.start_offset_sec or 0.0))
    total_play_dur = sum(max(0.4, (c.out_sec - c.in_sec) / max(0.5, float(c.speed or 1.0))) for c in tl.clips)

    # Analyze full track up to start_offset + total_play_dur + margin so switched songs & offsets are 100% accurate
    analysis = analyze_music_track(
        Path(m_asset["file_path"]),
        target_duration_sec=start_offset + total_play_dur + 6.0,
        music_mode="continuous",
    )
    tl.music_plan.bpm = float(analysis.get("bpm") or tl.music_plan.bpm or 110.0)
    tl.music_plan.track_duration_sec = float(analysis.get("duration_sec") or tl.music_plan.track_duration_sec or 0.0)
    if analysis.get("drop_sec") is not None:
        tl.music_plan.drop_sec = float(analysis["drop_sec"])

    raw_beats = [float(b) - start_offset for b in (analysis.get("beats") or []) if float(b) >= start_offset + 0.3]
    raw_downbeats = [float(b) - start_offset for b in (analysis.get("downbeats") or []) if float(b) >= start_offset + 0.3]
    if not raw_beats:
        raise HTTPException(status_code=400, detail="此配樂區段偵測不到明顯節拍，請調整起始秒數後再試")

    # Cache asset max durations so we never extend out_sec past the real source video end
    asset_dur_cache: Dict[str, float] = {}
    for c in tl.clips:
        if c.asset_id not in asset_dur_cache:
            a = db.get_asset(c.asset_id)
            asset_dur_cache[c.asset_id] = float((a or {}).get("duration_sec") or c.source_duration_sec or c.out_sec)

    cursor = 0.0
    snapped_count = 0
    for clip in tl.clips:
        spd = max(0.5, float(clip.speed or 1.0))
        cur_play_dur = max(0.5, (clip.out_sec - clip.in_sec) / spd)
        ideal_end = cursor + cur_play_dur

        # Prefer snapping to a strong downbeat within ±0.65s; otherwise snap to nearest regular beat within ±0.45s
        cand_db = min(raw_downbeats, key=lambda t: abs(t - ideal_end)) if raw_downbeats else None
        cand_b = min(raw_beats, key=lambda t: abs(t - ideal_end))
        chosen_end = ideal_end
        if cand_db is not None and abs(cand_db - ideal_end) <= 0.65:
            chosen_end = cand_db
        elif abs(cand_b - ideal_end) <= 0.45:
            chosen_end = cand_b

        new_play_dur = chosen_end - cursor
        if new_play_dur >= 1.0:
            new_raw_dur = new_play_dur * spd
            max_src = max(clip.out_sec, asset_dur_cache.get(clip.asset_id, clip.out_sec))
            new_out = round(min(max_src - 0.05, clip.in_sec + new_raw_dur), 2)
            if new_out >= clip.in_sec + 0.8 and abs(new_out - clip.out_sec) >= 0.05:
                clip.out_sec = new_out
                clip.duration_sec = round(clip.out_sec - clip.in_sec, 2)
                snapped_count += 1
        cursor += max(0.5, (clip.out_sec - clip.in_sec) / spd)

    tl.music_plan.beats = [round(b, 3) for b in raw_beats[:400]]
    tl.music_plan.downbeats = [round(b, 3) for b in raw_downbeats[:120]]
    db.save_timeline(project_id, tl.model_dump())
    return {
        "ok": True,
        "snapped_count": snapped_count,
        "bpm": tl.music_plan.bpm,
        "timeline": tl.model_dump(),
    }


def _bg_render(job_id: str, timeline: TimelineDocument, req: RenderRequest) -> None:
    label_map = {
        "fast_480p": "480p 極速試看",
        "preview_1080p": "1080p 預覽版",
        "final_4k": "4K 正式版",
    }
    label = label_map.get(req.quality, req.quality)
    eff_fps = 30 if req.quality == "fast_480p" else req.fps
    try:
        db.update_job(job_id, status="running", progress=0.05, message=f"開始準備 {label}（{eff_fps}fps）...")
        result = render_timeline_video(
            timeline,
            quality=req.quality,
            fps=eff_fps,
            bitrate_quality=req.bitrate_quality,
            export_clean_feed=False if req.quality == "fast_480p" else req.export_clean_feed,
            progress_cb=lambda p, m: db.update_job(job_id, progress=round(p * (0.5 if req.export_dual_aspect and req.quality != "fast_480p" else 1.0), 2), message=m),
        )
        if req.export_dual_aspect and req.quality != "fast_480p":
            alt_ratio = "16:9" if tl.aspect_ratio == "9:16" else "9:16"
            alt_tl = tl.model_copy(update={"aspect_ratio": alt_ratio})
            alt_res = render_timeline_video(
                alt_tl,
                quality=req.quality,
                fps=req.fps,
                bitrate_quality=req.bitrate_quality,
                export_clean_feed=False,
                progress_cb=lambda p, m: db.update_job(job_id, progress=round(0.5 + p * 0.5, 2), message=f"[{alt_ratio} 雙比例] {m}"),
            )
            result["dual_aspect_ratio"] = alt_ratio
            result["dual_final_url"] = alt_res.get("final_url", "")
        db.update_job(
            job_id,
            status="completed",
            progress=1.0,
            message=f"{label} 算圖完成！" + (f"（已同步產出 {result.get('dual_aspect_ratio')} 雙比例版）" if result.get("dual_final_url") else ""),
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

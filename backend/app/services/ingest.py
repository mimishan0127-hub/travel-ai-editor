from __future__ import annotations

import hashlib
import json
import math
import re
import uuid
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import cv2
import numpy as np

from ..config import settings
from .. import db
from ..security import safe_resolve_under, sanitize_filename
from .ffmpeg_utils import normalize_video_and_make_proxy, probe_media

VIDEO_EXTS = {".mp4", ".mov", ".mkv", ".avi", ".webm", ".m4v", ".3gp"}
AUDIO_EXTS = {".mp3", ".wav", ".m4a", ".aac", ".flac", ".ogg"}

_FACE_CASCADE: Optional[cv2.CascadeClassifier] = None


def _get_face_cascade() -> Optional[cv2.CascadeClassifier]:
    global _FACE_CASCADE
    if _FACE_CASCADE is not None:
        return _FACE_CASCADE
    try:
        xml_path = Path(cv2.data.haarcascades) / "haarcascade_frontalface_default.xml"
        if xml_path.exists():
            clf = cv2.CascadeClassifier(str(xml_path))
            if not clf.empty():
                _FACE_CASCADE = clf
    except Exception:
        pass
    return _FACE_CASCADE


def compute_sha256(file_path: Path, chunk_size: int = 1024 * 1024) -> str:
    h = hashlib.sha256()
    with file_path.open("rb") as f:
        while True:
            buf = f.read(chunk_size)
            if not buf:
                break
            h.update(buf)
    return h.hexdigest()


def save_upload_chunk(upload_id: str, chunk_index: int, data: bytes) -> Path:
    safe_uid = sanitize_filename(upload_id)
    chunk_dir = safe_resolve_under(settings.data_dir / "chunks", safe_uid)
    chunk_dir.mkdir(parents=True, exist_ok=True)
    chunk_file = safe_resolve_under(chunk_dir, f"{chunk_index:06d}.part")
    chunk_file.write_bytes(data)
    return chunk_file


def assemble_chunks(
    project_id: str,
    upload_id: str,
    filename: str,
    total_chunks: int,
    kind: str,
) -> Tuple[Path, str]:
    safe_uid = sanitize_filename(upload_id)
    chunk_dir = safe_resolve_under(settings.data_dir / "chunks", safe_uid)
    safe_name = sanitize_filename(filename)
    subdir = "music" if kind == "music" else "uploads"
    proj_dir = safe_resolve_under(settings.data_dir / subdir, sanitize_filename(project_id))
    proj_dir.mkdir(parents=True, exist_ok=True)
    temp_out = safe_resolve_under(proj_dir, f"{uuid.uuid4().hex[:8]}_{safe_name}")

    h = hashlib.sha256()
    with temp_out.open("wb") as out_f:
        for idx in range(total_chunks):
            part = safe_resolve_under(chunk_dir, f"{idx:06d}.part")
            if not part.exists():
                temp_out.unlink(missing_ok=True)
                raise FileNotFoundError(f"缺少分片 #{idx}，請從斷點重傳")
            buf = part.read_bytes()
            h.update(buf)
            out_f.write(buf)

    for p in chunk_dir.glob("*.part"):
        p.unlink(missing_ok=True)
    try:
        chunk_dir.rmdir()
    except OSError:
        pass

    return temp_out, h.hexdigest()


def _compute_hsv_fingerprint(hsv_small: np.ndarray) -> np.ndarray:
    """Compact 48-dim normalized HSV histogram for visual similarity & shot boundary detection."""
    h_hist = cv2.calcHist([hsv_small], [0], None, [24], [0, 180]).flatten()
    s_hist = cv2.calcHist([hsv_small], [1], None, [12], [0, 256]).flatten()
    v_hist = cv2.calcHist([hsv_small], [2], None, [12], [0, 256]).flatten()
    vec = np.concatenate([h_hist, s_hist, v_hist]).astype(np.float32)
    norm = float(np.linalg.norm(vec)) + 1e-6
    return vec / norm


def _estimate_horizon_tilt_deg(edges: np.ndarray) -> float:
    """Estimate dominant horizon / vertical architectural tilt deviation in degrees via HoughLinesP."""
    lines = cv2.HoughLinesP(edges, 1, np.pi / 180.0, threshold=45, minLineLength=48, maxLineGap=10)
    if lines is None or len(lines) < 3:
        return 0.0
    deviations: List[float] = []
    for line in lines[:40]:
        x1, y1, x2, y2 = line[0]
        ang = abs(math.degrees(math.atan2(y2 - y1, x2 - x1)))
        # Deviation from nearest horizontal (0/180) or vertical (90)
        dev_h = min(ang, abs(180.0 - ang))
        dev_v = abs(90.0 - ang)
        dev = min(dev_h, dev_v)
        if dev <= 28.0:
            deviations.append(dev)
    if len(deviations) < 3:
        return 0.0
    return float(np.median(deviations))


def analyze_video_selects_opencv(
    proxy_path: Path,
    asset_id: str,
    project_id: str,
    duration_sec: float,
) -> List[Dict[str, Any]]:
    """
    4-Stage Pro-Editor Local Vision Ingest (Stages 1 & 3 per video):
    - Stage 1A: Natural Shot / Camera-Angle Boundary Detection (supports 5-min long takes with angle changes!)
    - Stage 1B: Unusable Filter (blur, severe shake, horizon/vertical tilt > 12°, pocket/black/blown-out)
    - Stage 1C: Action-Completion Windowing (detects action peak -> steady payoff settle, e.g. Daruma stamp reveal!)
    - Stage 3: Offline Content Scoring + A-Roll / B-Roll classification (face, center subject pop, sky/scenic openness)
    """
    cap = cv2.VideoCapture(str(proxy_path))
    if not cap.isOpened():
        return []

    fps = cap.get(cv2.CAP_PROP_FPS) or 30.0
    total_frames = int(cap.get(cv2.CAP_PROP_FRAME_COUNT) or 0)
    if duration_sec <= 0 and fps > 0:
        duration_sec = total_frames / fps

    step = max(1, int(round(fps / 2.0)))  # 2 samples/sec
    samples: List[Dict[str, Any]] = []
    prev_gray = None
    prev_hist = None
    face_clf = _get_face_cascade()

    frame_idx = 0
    while True:
        ret, frame = cap.read()
        if not ret:
            break
        if frame_idx % step == 0:
            small = cv2.resize(frame, (320, 180))
            gray = cv2.cvtColor(small, cv2.COLOR_BGR2GRAY)
            hsv = cv2.cvtColor(small, cv2.COLOR_BGR2HSV)
            hist_vec = _compute_hsv_fingerprint(hsv)

            # 1. Sharpness & Center Subject Pop (center 50% vs outer border)
            lap = cv2.Laplacian(gray, cv2.CV_64F)
            lap_var = float(lap.var())
            sharpness = min(1.0, lap_var / 220.0)

            h_s, w_s = gray.shape
            center_lap = float(lap[h_s // 4 : 3 * h_s // 4, w_s // 4 : 3 * w_s // 4].var())
            center_pop = min(1.0, (center_lap / (lap_var + 1e-5)) * 0.65)

            # 2. Exposure & Color Richness
            mean_luma = float(np.mean(gray)) / 255.0
            exposure = max(0.0, 1.0 - abs(mean_luma - 0.5) * 2.2)
            sat_mean = float(np.mean(hsv[:, :, 1])) / 255.0

            # 3. Upper-frame openness (sky/scenic) + Lower-frame empty gravel/pavement penalty + Visual clutter check
            top_luma = float(np.mean(gray[: h_s // 3, :])) / 255.0
            top_edges = float(np.mean(cv2.Canny(gray[: h_s // 3, :], 80, 160) > 0))
            scenic_openness = 1.0 if (top_luma > 0.55 and top_edges < 0.08) else 0.0

            # Detect empty grey/beige gravel or pavement dominating bottom 45% (Screenshot #3 pattern!)
            bot_sat = float(np.mean(hsv[int(h_s * 0.55) :, :, 1])) / 255.0
            bot_val = float(np.mean(hsv[int(h_s * 0.55) :, :, 2])) / 255.0
            empty_ground = 1.0 if (bot_sat < 0.14 and 0.35 < bot_val < 0.80 and center_pop < 0.45) else 0.0

            # 4. Edges & Horizon/Vertical Tilt
            edges = cv2.Canny(gray, 80, 180)
            edge_density = float(np.mean(edges > 0))
            # Detect cluttered dry branches/rocks with no clear focal subject (Screenshot #1 pattern!)
            visual_clutter = 1.0 if (edge_density > 0.17 and center_pop < 0.48 and sat_mean < 0.30) else 0.0
            tilt_deg = _estimate_horizon_tilt_deg(edges)

            # 5. Optical flow + Motion Direction (pan_x) + Warm/Cool Color Temp + Shot Boundary
            flow_mag = 0.0
            flow_consistency = 0.0
            pan_x = 0.0
            hist_sim = 1.0
            b_mean = float(np.mean(small[:, :, 0])) / 255.0
            r_mean = float(np.mean(small[:, :, 2])) / 255.0
            color_temp = round(r_mean - b_mean, 4)  # positive = warm/sunset/indoor, negative = cool/blue sky
            if prev_hist is not None:
                hist_sim = float(np.dot(prev_hist, hist_vec))
            if prev_gray is not None:
                flow = cv2.calcOpticalFlowFarneback(
                    prev_gray, gray, None, 0.5, 2, 11, 2, 5, 1.1, 0
                )
                mag, _ = cv2.cartToPolar(flow[..., 0], flow[..., 1])
                flow_mag = float(np.mean(mag))
                vx = float(np.mean(flow[..., 0]))
                vy = float(np.mean(flow[..., 1]))
                pan_x = max(-1.0, min(1.0, vx / 4.0))
                flow_consistency = math.hypot(vx, vy) / (flow_mag + 1e-5)

            stability = max(0.0, min(1.0, 1.0 - (flow_mag / 10.0)))

            # 6. Offline Face Detection (sampled every 2nd sample = 1 fps for speed)
            has_face = 0.0
            if face_clf is not None and (len(samples) % 2 == 0):
                faces = face_clf.detectMultiScale(gray, scaleFactor=1.15, minNeighbors=4, minSize=(22, 22))
                if len(faces) > 0:
                    has_face = 1.0

            # 7. Eye-Trace focus center
            gx = cv2.Sobel(gray, cv2.CV_32F, 1, 0, ksize=3)
            gy = cv2.Sobel(gray, cv2.CV_32F, 0, 1, ksize=3)
            grad = cv2.magnitude(gx, gy) + 1e-5
            total_g = float(np.sum(grad))
            ys, xs = np.mgrid[0:h_s, 0:w_s]
            focus_x = float(np.sum(xs * grad) / total_g) / w_s
            focus_y = float(np.sum(ys * grad) / total_g) / h_s

            quality = 0.38 * sharpness + 0.30 * stability + 0.20 * exposure + 0.12 * sat_mean
            samples.append(
                {
                    "t": frame_idx / fps,
                    "sharpness": sharpness,
                    "center_pop": center_pop,
                    "exposure": exposure,
                    "mean_luma": mean_luma,
                    "stability": stability,
                    "flow_mag": flow_mag,
                    "flow_consistency": flow_consistency,
                    "pan_x": pan_x,
                    "color_temp": color_temp,
                    "hist_sim": hist_sim,
                    "hist_vec": hist_vec,
                    "edge_density": edge_density,
                    "scenic_openness": scenic_openness,
                    "empty_ground": empty_ground,
                    "visual_clutter": visual_clutter,
                    "tilt_deg": tilt_deg,
                    "has_face": has_face,
                    "sat_mean": sat_mean,
                    "quality": quality,
                    "focus_x": focus_x,
                    "focus_y": focus_y,
                }
            )
            prev_gray = gray
            prev_hist = hist_vec
        frame_idx += 1

    cap.release()
    if not samples:
        return []

    # --- STAGE 1A: Natural Shot / Camera-Angle Boundary Detection ---
    usable_start = 0.35 if duration_sec > 3.5 else 0.0
    usable_end = max(usable_start + 1.5, duration_sec - 0.35 if duration_sec > 3.5 else duration_sec)

    boundaries: List[float] = [usable_start]
    for i in range(1, len(samples)):
        t = samples[i]["t"]
        if t <= usable_start + 1.8 or t >= usable_end - 1.5:
            continue
        # Detect real camera angle change (histogram drop) or big camera whip-pan
        if samples[i]["hist_sim"] < 0.78 or (samples[i]["flow_mag"] > 7.5 and samples[i]["hist_sim"] < 0.88):
            if t - boundaries[-1] >= 2.2:
                boundaries.append(t)
    boundaries.append(usable_end)

    # --- STAGE 1B & 1C: Action-Completion Windowing inside each Natural Shot ---
    # For long single-angle shots (> 9s), extract up to 2-3 high-value natural windows (e.g. Action Payoff + Best Steady)
    candidate_windows: List[Tuple[float, float, bool]] = []  # (in_sec, out_sec, ends_with_settle)
    for b_idx in range(len(boundaries) - 1):
        s_t, e_t = boundaries[b_idx], boundaries[b_idx + 1]
        span = e_t - s_t
        if span < 1.4:
            continue

        shot_samples = [s for s in samples if s_t <= s["t"] <= e_t]
        if not shot_samples:
            continue

        if span <= 6.5:
            # Keep the natural shot whole (ending at its natural settle!)
            tail = shot_samples[-3:] if len(shot_samples) >= 3 else shot_samples
            ends_settle = float(np.mean([x["stability"] for x in tail])) >= 0.65
            candidate_windows.append((s_t, e_t, ends_settle))
        else:
            # Long natural shot (e.g., 10s..300s):
            # 1) Check for Action -> Settle Payoff window (motion peaks then holds steady >= 1.2s, e.g. Daruma stamp reveal!)
            flows = [x["flow_mag"] for x in shot_samples]
            found_windows: List[Tuple[float, float, bool]] = []
            for k in range(2, len(shot_samples) - 2):
                # Action peak around k-2..k followed by calm steady settle at k+1..k+2
                peak_f = max(flows[max(0, k - 2) : k + 1])
                settle_stab = float(np.mean([shot_samples[j]["stability"] for j in range(k + 1, min(len(shot_samples), k + 4))]))
                if peak_f > 2.2 and settle_stab >= 0.70:
                    w_end = min(e_t, shot_samples[min(len(shot_samples) - 1, k + 3)]["t"] + 0.5)
                    w_start = max(s_t, w_end - 4.8)
                    if w_end - w_start >= 2.2:
                        if not any(abs(w_start - fw[0]) < 3.0 for fw in found_windows):
                            found_windows.append((w_start, w_end, True))

            # 2) Also check the natural ending payoff of the shot (last 4.5s if steady!)
            tail_samples = [x for x in shot_samples if x["t"] >= e_t - 4.5]
            if tail_samples and float(np.mean([x["stability"] for x in tail_samples[-3:]])) >= 0.65:
                w_start = max(s_t, e_t - 4.8)
                if not any(abs(e_t - fw[1]) < 2.5 for fw in found_windows):
                    found_windows.append((w_start, e_t, True))

            # 3) Always also capture the highest-quality steady 4.2s window in the shot
            best_score = -1.0
            best_pair = (s_t, min(e_t, s_t + 4.2), False)
            for k in range(0, len(shot_samples), 2):
                w_s = shot_samples[k]["t"]
                w_e = min(e_t, w_s + 4.2)
                if w_e - w_s < 2.0:
                    continue
                sub = [x for x in shot_samples if w_s <= x["t"] <= w_e]
                sc = float(np.mean([x["quality"] for x in sub]))
                if sc > best_score:
                    best_score = sc
                    tail_ok = float(np.mean([x["stability"] for x in sub[-2:]])) >= 0.65
                    best_pair = (w_s, w_e, tail_ok)
            if not any(abs(best_pair[0] - fw[0]) < 2.8 for fw in found_windows):
                found_windows.append(best_pair)

            # Cap at 3 diverse non-overlapping windows per single camera-angle shot
            found_windows.sort(key=lambda x: x[0])
            candidate_windows.extend(found_windows[:3])

    # --- STAGE 1B & STAGE 3: Score, Filter Unusable, Classify A-Roll / B-Roll & Content Tags ---
    thumb_dir = settings.data_dir / "proxies" / sanitize_filename(project_id) / "thumbs"
    thumb_dir.mkdir(parents=True, exist_ok=True)
    clips: List[Dict[str, Any]] = []

    for w_start, w_end, ends_settle in candidate_windows:
        dur = round(w_end - w_start, 2)
        if dur < 1.4:
            continue
        seg = [s for s in samples if w_start <= s["t"] <= w_end]
        if not seg:
            continue

        avg_q = float(np.mean([s["quality"] for s in seg]))
        avg_stab = float(np.mean([s["stability"] for s in seg]))
        avg_sharp = float(np.mean([s["sharpness"] for s in seg]))
        avg_luma = float(np.mean([s["mean_luma"] for s in seg]))
        avg_flow = float(np.mean([s["flow_mag"] for s in seg]))
        avg_cons = float(np.mean([s["flow_consistency"] for s in seg]))
        avg_pan_x = float(np.mean([s.get("pan_x", 0.0) for s in seg]))
        avg_color_temp = float(np.mean([s.get("color_temp", 0.0) for s in seg]))
        avg_edge = float(np.mean([s["edge_density"] for s in seg]))
        avg_sat = float(np.mean([s["sat_mean"] for s in seg]))
        avg_pop = float(np.mean([s["center_pop"] for s in seg]))
        avg_open = float(np.mean([s["scenic_openness"] for s in seg]))
        avg_ground = float(np.mean([s.get("empty_ground", 0.0) for s in seg]))
        avg_clutter = float(np.mean([s.get("visual_clutter", 0.0) for s in seg]))
        face_ratio = float(np.mean([s["has_face"] for s in seg]))
        tilt_deg = float(np.median([s["tilt_deg"] for s in seg]))
        fx = float(np.mean([s["focus_x"] for s in seg]))
        fy = float(np.mean([s["focus_y"] for s in seg]))

        # Average HSV fingerprint for Stage 2 visual similarity clustering
        mean_hist = np.mean([s["hist_vec"] for s in seg], axis=0)
        mean_hist = mean_hist / (float(np.linalg.norm(mean_hist)) + 1e-6)

        # Special tag ("瑕疵裡的金子")
        special_tag = None
        if avg_flow > 5.5 and avg_cons > 0.65:
            special_tag = "whip_pan"
        elif avg_sharp < 0.16 and avg_stab > 0.78 and avg_sat > 0.25:
            special_tag = "bokeh"

        # Stage 1B Unusable Filter: blur, severe shake, pocket/blown-out, severe tilt (> 13 deg)
        is_pocket_or_blown = avg_luma < 0.08 or avg_luma > 0.94
        is_severe_tilt = tilt_deg > 13.0
        is_unusable = (
            (avg_sharp < 0.14 or avg_stab < 0.22 or avg_q < 0.30 or is_pocket_or_blown or is_severe_tilt)
            and special_tag is None
        )

        # Stage 3 Offline Content Tags & A-Roll / B-Roll Classification
        tags: List[str] = []
        if face_ratio >= 0.20:
            tags.append("人物互動")
        if ends_settle:
            tags.append("動作成果定格")
        if avg_pop >= 0.55 and avg_sat >= 0.28:
            tags.append("焦點特寫")
        if avg_open >= 0.45 and avg_stab >= 0.60:
            tags.append("呼吸空景")
        if avg_edge >= 0.11 and avg_stab >= 0.55:
            tags.append("建築/大景")
        if not tags:
            tags.append("生活紀實")

        # A-Roll = Hero subject, human/face, or resolved action payoff; B-Roll = Scenic/establishing/breathing/detail
        is_a_roll = (face_ratio >= 0.20) or (ends_settle and avg_pop >= 0.48) or (avg_pop >= 0.62 and avg_q >= 0.65)
        roll_type = "A" if is_a_roll else "B"

        # Highlight Score: rewards faces, payoff settle, center subject pop; penalizes tilt, empty gravel, cluttered branches
        tilt_penalty = max(0.0, (tilt_deg - 7.0) * 0.025)
        ground_penalty = avg_ground * 0.16
        clutter_penalty = avg_clutter * 0.14
        highlight = (
            avg_q * 0.52
            + avg_pop * 0.22
            + (0.14 if ends_settle else 0.0)
            + (0.14 if face_ratio >= 0.20 else 0.0)
            + (0.06 if avg_open >= 0.45 else 0.0)
            - tilt_penalty
            - ground_penalty
            - clutter_penalty
        )
        highlight = round(max(0.0, min(1.0, highlight)), 3)
        if avg_ground >= 0.5:
            tags.append("空地路面")
        if avg_clutter >= 0.5:
            tags.append("雜景過場")

        # 4-Color Coding aligned with A/B-Roll
        if face_ratio >= 0.20:
            color_tag = "yellow"
            shot_scale = "medium"
        elif highlight >= 0.72 and avg_stab >= 0.62:
            color_tag = "red"
            shot_scale = "wide" if avg_edge > 0.11 else "medium"
        elif avg_open >= 0.45 or (avg_edge > 0.11 and avg_stab >= 0.55):
            color_tag = "blue"
            shot_scale = "wide"
        else:
            color_tag = "green"
            shot_scale = "closeup"

        motion_type = "dynamic" if avg_flow > 2.4 else "steady"
        clip_id = str(uuid.uuid4())[:12]
        # Extract thumbnail near the payoff settle (75% into clip) so user sees the result!
        thumb_t = w_start + dur * (0.78 if ends_settle else 0.50)
        clip_thumb = thumb_dir / f"{asset_id}_{clip_id}.jpg"
        _extract_single_frame(proxy_path, thumb_t, clip_thumb)

        tag_str = "・".join(tags[:2])
        tilt_note = f"（傾角 {tilt_deg:.0f}°）" if tilt_deg > 10.0 else ""
        summary = f"[{roll_type}-Roll] {tag_str} · 精彩度 {int(highlight*100)}分{tilt_note}"

        clips.append(
            {
                "id": clip_id,
                "in_sec": round(w_start, 2),
                "out_sec": round(w_end, 2),
                "duration_sec": dur,
                "color_tag": color_tag,
                "shot_scale": shot_scale,
                "motion_type": motion_type,
                "special_tag": special_tag,
                "quality_score": round(avg_q, 3),
                "stability_score": round(avg_stab, 3),
                "sharpness_score": round(avg_sharp, 3),
                "focus_x": round(fx, 3),
                "focus_y": round(fy, 3),
                "summary": summary,
                "thumb_path": str(clip_thumb) if clip_thumb.exists() else None,
                "excluded": is_unusable,
                "must_include": False,
                "roll_type": roll_type,
                "cluster_id": 0,
                "backup_rank": 1,
                "ends_with_settle": ends_settle,
                "tilt_deg": round(tilt_deg, 1),
                "highlight_score": highlight,
                "content_tags": tags,
                "hist_vec": [round(float(x), 4) for x in mean_hist.tolist()],
                "asset_duration_sec": round(duration_sec, 2),
                "pan_x": round(avg_pan_x, 3),
                "color_temp": round(avg_color_temp, 3),
            }
        )

    return clips


def _parse_clip_epoch(sel: Dict[str, Any]) -> Optional[float]:
    name = str(sel.get("original_name") or "")
    m = re.search(r"(20\d{6})[_-]?(\d{6})", name)
    if m:
        try:
            dt = datetime.strptime(f"{m.group(1)}{m.group(2)}", "%Y%m%d%H%M%S")
            return dt.timestamp() + float(sel.get("in_sec", 0.0))
        except ValueError:
            pass
    cap = str(sel.get("captured_at") or "")
    if cap:
        try:
            dt = datetime.fromisoformat(cap.replace("Z", "+00:00"))
            return dt.timestamp() + float(sel.get("in_sec", 0.0))
        except ValueError:
            pass
    return None


def cluster_project_selects(
    project_id: str,
    time_window_sec: float = 180.0,
    sim_threshold: float = 0.86,
    max_backups_per_cluster: int = 3,
) -> Dict[str, int]:
    """
    Stage 2: Same-Scene Clustering (3-minute window + >=86% visual similarity).
    Groups repeated takes of the same spot into 1 Scene Cluster, then ranks & keeps
    the top 2-3 diverse backup selects (preferring 1 A-Roll + 1 B-Roll / distinct scales).
    """
    selects = db.list_selects(project_id)
    if not selects:
        return {"clusters": 0, "kept_backups": 0}

    def sort_key(s: Dict[str, Any]) -> Tuple[float, str]:
        ep = _parse_clip_epoch(s)
        return (ep if ep is not None else 9e12, str(s.get("original_name") or ""))

    ordered = sorted(selects, key=sort_key)
    clusters: List[List[Dict[str, Any]]] = []
    cluster_reps: List[Tuple[Optional[float], np.ndarray]] = []

    for item in ordered:
        ts = _parse_clip_epoch(item)
        vec_raw = item.get("hist_vec") or []
        vec = np.array(vec_raw, dtype=np.float32) if len(vec_raw) == 48 else None

        placed = False
        # Compare against recent clusters within 3-minute window
        for c_idx in range(len(clusters) - 1, -1, -1):
            rep_ts, rep_vec = cluster_reps[c_idx]
            if ts is not None and rep_ts is not None and abs(ts - rep_ts) > time_window_sec:
                break
            sim = float(np.dot(vec, rep_vec)) if (vec is not None and rep_vec is not None) else 0.0
            same_file_close = item["asset_id"] == clusters[c_idx][-1]["asset_id"] and sim >= 0.80
            if sim >= sim_threshold or same_file_close:
                clusters[c_idx].append(item)
                if ts is not None:
                    cluster_reps[c_idx] = (ts, rep_vec)
                placed = True
                break

        if not placed:
            clusters.append([item])
            cluster_reps.append((ts, vec if vec is not None else np.zeros(48, dtype=np.float32)))

    kept_total = 0
    with db.get_conn() as conn:
        for cid, group in enumerate(clusters, start=1):
            # Rank within cluster: prefer usable, high highlight_score, and ensure A-Roll + B-Roll diversity
            usable_g = [g for g in group if not g.get("excluded")]
            if not usable_g:
                usable_g = group

            usable_g.sort(
                key=lambda g: (
                    1 if g.get("must_include") else 0,
                    float(g.get("highlight_score") or g.get("quality_score") or 0.5),
                ),
                reverse=True,
            )

            # Pick top 1, then prefer a complementary roll_type or shot_scale for backup #2 and #3
            ranked_ids: List[str] = []
            if usable_g:
                top1 = usable_g[0]
                ranked_ids.append(top1["id"])
                # Backup #2: complementary roll_type or shot_scale if available
                rest = usable_g[1:]
                comp = [
                    g for g in rest
                    if g.get("roll_type") != top1.get("roll_type") or g.get("shot_scale") != top1.get("shot_scale")
                ]
                for cand in (comp + rest):
                    if cand["id"] not in ranked_ids and len(ranked_ids) < max_backups_per_cluster:
                        ranked_ids.append(cand["id"])

            rank_map = {sid: idx + 1 for idx, sid in enumerate(ranked_ids)}
            kept_total += len(ranked_ids)

            for g in group:
                br = rank_map.get(g["id"], 99)
                conn.execute(
                    "UPDATE selects_clips SET cluster_id = ?, backup_rank = ? WHERE id = ?",
                    (cid, br, g["id"]),
                )

    return {"clusters": len(clusters), "kept_backups": kept_total}


def reanalyze_project_videos(
    project_id: str,
    progress_cb=None,
) -> Dict[str, Any]:
    """Re-run Stages 1-3 deep analysis & Stage 2 clustering on all existing videos with per-video progress."""
    videos = db.list_assets(project_id, kind="video")
    total_v = max(1, len(videos))
    total_selects = 0
    for idx, v in enumerate(videos):
        if progress_cb:
            progress_cb(
                round(0.05 + 0.80 * (idx / total_v), 2),
                f"正在深度分析第 {idx + 1}/{len(videos)} 支影片：{v['original_name']}",
            )
        proxy = Path(v.get("proxy_path") or v.get("normalized_path") or v["file_path"])
        if not proxy.exists():
            continue
        selects = analyze_video_selects_opencv(
            proxy, v["id"], project_id, float(v.get("duration_sec") or 0.0)
        )
        db.replace_selects_for_asset(project_id, v["id"], selects)
        total_selects += len(selects)
        if selects:
            avg_h = round(float(np.mean([c["highlight_score"] for c in selects])), 3)
            with db.get_conn() as conn:
                conn.execute("UPDATE media_assets SET quality_score = ? WHERE id = ?", (avg_h, v["id"]))

    if progress_cb:
        progress_cb(0.90, "正在執行 3 分鐘＋畫面相似度場景分群與備用鏡排序...")
    assign_day_chapters(project_id)
    cluster_info = cluster_project_selects(project_id)
    return {
        "videos_analyzed": len(videos),
        "total_selects": total_selects,
        **cluster_info,
    }


def _extract_single_frame(video_path: Path, t_sec: float, out_jpg: Path) -> None:
    cap = cv2.VideoCapture(str(video_path))
    if not cap.isOpened():
        return
    cap.set(cv2.CAP_PROP_POS_MSEC, t_sec * 1000.0)
    ret, frame = cap.read()
    cap.release()
    if ret and frame is not None:
        h, w = frame.shape[:2]
        scale = 360.0 / max(1, w)
        resized = cv2.resize(frame, (360, max(2, int(h * scale))))
        cv2.imwrite(str(out_jpg), resized, [int(cv2.IMWRITE_JPEG_QUALITY), 82])


def assign_day_chapters(project_id: str) -> None:
    videos = db.list_assets(project_id, kind="video")
    dates: List[str] = []
    parsed_dates: Dict[str, str] = {}
    for v in videos:
        raw_dt = v.get("captured_at") or v.get("created_at") or ""
        day_str = raw_dt[:10] if len(raw_dt) >= 10 else "1970-01-01"
        parsed_dates[v["id"]] = day_str
        if day_str not in dates:
            dates.append(day_str)
    dates.sort()
    date_to_day = {d: i + 1 for i, d in enumerate(dates)}

    with db.get_conn() as conn:
        for v in videos:
            d_idx = date_to_day.get(parsed_dates[v["id"]], 1)
            loc = v.get("location_label")
            if not loc and v.get("gps_lat") is not None and v.get("gps_lon") is not None:
                loc = f"Day {d_idx} · {v['gps_lat']:.3f}, {v['gps_lon']:.3f}"
            conn.execute(
                "UPDATE media_assets SET day_index = ?, location_label = ? WHERE id = ?",
                (d_idx, loc, v["id"]),
            )


def process_ingested_file(
    project_id: str,
    file_path: Path,
    original_name: str,
    sha256: str,
    kind: str,
) -> Dict[str, Any]:
    existing = db.find_asset_by_sha256(project_id, sha256)
    if existing:
        if file_path.resolve() != Path(existing["file_path"]).resolve():
            file_path.unlink(missing_ok=True)
        return existing

    meta = probe_media(file_path)
    asset_id = str(uuid.uuid4())[:12]

    if kind == "music":
        asset = db.upsert_media_asset(
            {
                "id": asset_id,
                "project_id": project_id,
                "kind": "music",
                "original_name": original_name,
                "sha256": sha256,
                "file_path": str(file_path),
                "duration_sec": meta["duration_sec"],
                "status": "ready",
                "meta": meta,
            }
        )
        return asset

    proj_safe = sanitize_filename(project_id)
    norm_dir = safe_resolve_under(settings.data_dir / "normalized", proj_safe)
    proxy_dir = safe_resolve_under(settings.data_dir / "proxies", proj_safe)
    norm_dir.mkdir(parents=True, exist_ok=True)
    proxy_dir.mkdir(parents=True, exist_ok=True)

    norm_path = safe_resolve_under(norm_dir, f"{asset_id}_cfr_bt709.mp4")
    proxy_path = safe_resolve_under(proxy_dir, f"{asset_id}_proxy.mp4")
    thumb_path = safe_resolve_under(proxy_dir, f"{asset_id}_thumb.jpg")

    normalize_video_and_make_proxy(file_path, norm_path, proxy_path, thumb_path, meta)
    selects = analyze_video_selects_opencv(proxy_path, asset_id, project_id, meta["duration_sec"])
    avg_h = round(float(np.mean([c["highlight_score"] for c in selects])), 3) if selects else 0.5

    asset = db.upsert_media_asset(
        {
            "id": asset_id,
            "project_id": project_id,
            "kind": "video",
            "original_name": original_name,
            "sha256": sha256,
            "file_path": str(file_path),
            "normalized_path": str(norm_path),
            "proxy_path": str(proxy_path),
            "thumb_path": str(thumb_path) if thumb_path.exists() else None,
            "duration_sec": meta["duration_sec"],
            "width": meta["width"],
            "height": meta["height"],
            "fps": meta["fps"],
            "is_vfr": meta["is_vfr"],
            "is_hdr": meta["is_hdr"],
            "rotation": meta["rotation"],
            "captured_at": meta["captured_at"],
            "gps_lat": meta["gps_lat"],
            "gps_lon": meta["gps_lon"],
            "quality_score": avg_h,
            "status": "ready",
            "meta": meta,
        }
    )
    db.replace_selects_for_asset(project_id, asset_id, selects)
    assign_day_chapters(project_id)
    cluster_project_selects(project_id)
    return db.get_asset(asset_id) or asset

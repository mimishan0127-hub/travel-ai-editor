from __future__ import annotations

import json
import math
import uuid
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from PIL import Image, ImageDraw

from ..config import settings
from .. import db
from ..models import (
    AudioMixSettings,
    GenerateTimelineRequest,
    MusicPlan,
    TimelineClip,
    TimelineDocument,
)
from .music_engine import analyze_music_track

THEME_PROFILES: Dict[str, Dict[str, Any]] = {
    "travel_vlog": {
        "label": "✈️ 旅遊 Vlog",
        "desc": "大景建立(B) → 沿途細節(B) → 景點亮點體驗(A) → 呼吸空景(B) → 成果/餘韻定格收尾",
        "opening_roll": "B",
        "body_pattern": ["B", "A", "A", "B"],
        "ending_pref": "settle_any",
    },
    "food_explore": {
        "label": "🍜 美食探店",
        "desc": "門面氛圍(B) → 料理動態與特寫(A) → 滿足反應(A) → 環境呼吸(B) → 完整餐點定格收尾",
        "opening_roll": "B",
        "body_pattern": ["A", "A", "B", "A"],
        "ending_pref": "settle_a",
    },
    "attraction_guide": {
        "label": "🏯 景點介紹",
        "desc": "地標遠景(B) → 建築細節(B) → 必做體驗完整過程與成果(A) → 標誌性大景收尾",
        "opening_roll": "B",
        "body_pattern": ["B", "A", "B", "A"],
        "ending_pref": "settle_a",
    },
    "event_record": {
        "label": "🎉 活動紀錄",
        "desc": "場地人潮(B) → 關鍵流程與高光快剪(A) → 笑臉特寫(A) → 合照/圓滿成果定格收尾",
        "opening_roll": "B",
        "body_pattern": ["A", "A", "A", "B"],
        "ending_pref": "settle_a",
    },
    "friends_hangout": {
        "label": "👯 朋友互動",
        "desc": "人物聚會開場(A) → 互動笑聲(A) → 環境美食呼吸(B) → 溫馨高光與道別餘韻收尾",
        "opening_roll": "A",
        "body_pattern": ["A", "A", "B", "A"],
        "ending_pref": "settle_any",
    },
}

EMOTION_PROFILES: Dict[str, Dict[str, Any]] = {
    "warm_healing": {
        "label": "巷弄探店・溫暖治癒",
        "fast_dur": (1.4, 2.2),
        "breath_dur": (3.2, 4.4),
        "fast_burst": 3,
        "default_lut": "japanese_airy",
        "default_font": "jason_handwriting",
        "voice": "zh-TW-HsiaoChenNeural",
        "tone": "溫柔、鬆弛、像對好友分享旅途裡的微小感動",
    },
    "epic_wilderness": {
        "label": "壯麗荒野・史詩震撼",
        "fast_dur": (1.0, 1.8),
        "breath_dur": (3.6, 5.0),
        "fast_burst": 4,
        "default_lut": "nordic_wilderness",
        "default_font": "noto_serif_tc",
        "voice": "zh-TW-YunJheNeural",
        "tone": "沉穩、有電影旁白張力與空間感",
    },
    "fast_explore": {
        "label": "高密度探索・動感旅遊",
        "fast_dur": (0.8, 1.4),
        "breath_dur": (2.6, 3.4),
        "fast_burst": 4,
        "default_lut": "night_market_vivid",
        "default_font": "taipei_sans_tc",
        "voice": "zh-TW-HsiaoYuNeural",
        "tone": "輕快有活力、像旅遊探店達人分享必去亮點",
    },
    "cinematic_memory": {
        "label": "電影感・緩慢餘韻",
        "fast_dur": (1.8, 2.8),
        "breath_dur": (3.8, 5.2),
        "fast_burst": 2,
        "default_lut": "kodak_portra_gold",
        "default_font": "chenyuluoyan",
        "voice": "zh-TW-HsiaoChenNeural",
        "tone": "詩意克制、留白多、像電影獨白",
    },
    "nostalgic_film": {
        "label": "復古底片・懷舊散步",
        "fast_dur": (1.6, 2.4),
        "breath_dur": (3.5, 4.8),
        "fast_burst": 3,
        "default_lut": "retro_90s_brown",
        "default_font": "chenyuluoyan",
        "voice": "zh-TW-HsiaoChenNeural",
        "tone": "帶有膠片記憶溫度與復古散步節奏",
    },
    "joyful_upbeat": {
        "label": "輕快愉悅・陽光活力",
        "fast_dur": (1.0, 1.7),
        "breath_dur": (2.8, 3.6),
        "fast_burst": 4,
        "default_lut": "island_aqua",
        "default_font": "jf_openhuninn",
        "voice": "zh-TW-HsiaoYuNeural",
        "tone": "陽光燦爛、充滿旅遊好心情與律動感",
    },
    "serene_zen": {
        "label": "靜謐禪意・古寺漫遊",
        "fast_dur": (2.2, 3.2),
        "breath_dur": (4.2, 5.8),
        "fast_burst": 2,
        "default_lut": "kyoto_cyan_film",
        "default_font": "noto_serif_tc",
        "voice": "zh-TW-YunJheNeural",
        "tone": "安靜沉澱、適合古寺、庭園、山林與冥想氛圍",
    },
}


def _build_contact_sheet(candidates: List[Dict[str, Any]], out_path: Path) -> Optional[Path]:
    """
    Stage 3 Funnel: Stitch up to 16 candidate Selects thumbnails into a single labeled Contact Sheet.
    Compresses 100+ raw clips into ONE single VLM API call (prevents free-tier rate limits!).
    """
    valid = [c for c in candidates if c.get("thumb_path") and Path(c["thumb_path"]).exists()][:16]
    if not valid:
        return None

    cols = 4
    rows = math.ceil(len(valid) / cols)
    cell_w, cell_h = 320, 200
    sheet = Image.new("RGB", (cols * cell_w, rows * cell_h), (18, 18, 22))
    draw = ImageDraw.Draw(sheet)

    for idx, clip in enumerate(valid):
        r, c = divmod(idx, cols)
        x0, y0 = c * cell_w, r * cell_h
        try:
            im = Image.open(clip["thumb_path"]).convert("RGB")
            im.thumbnail((cell_w - 8, cell_h - 32))
            sheet.paste(im, (x0 + 4, y0 + 26))
        except Exception:
            pass
        label = f"#{idx+1} [{clip['id'][:6]}] {clip['color_tag'].upper()} {clip['in_sec']:.1f}-{clip['out_sec']:.1f}s"
        draw.rectangle([x0, y0, x0 + cell_w, y0 + 24], fill=(28, 30, 38))
        draw.text((x0 + 6, y0 + 6), label, fill=(240, 240, 245))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(str(out_path), quality=85)
    return out_path


def _consult_gemini_director(
    contact_sheet: Optional[Path],
    candidates: List[Dict[str, Any]],
    req: GenerateTimelineRequest,
    project_name: str,
) -> Optional[Dict[str, Any]]:
    """
    Ask Gemini (when API key is set and offline_privacy_mode is False) to act as Lead Editor:
    - Refine 4-color tags (red/blue/green/yellow) & pick best Hook
    - Write concise Taiwanese Mandarin Radio Cut voiceover & opening title
    - Provide per-clip 1-line subtitles (leaving breathing shots blank!)
    """
    if req.offline_privacy_mode or not settings.gemini_api_key or not contact_sheet:
        return None

    try:
        from google import genai

        client = genai.Client(api_key=settings.gemini_api_key)
        profile = EMOTION_PROFILES[req.core_emotion]
        clip_briefs = [
            {
                "index": i + 1,
                "id": c["id"],
                "day": c.get("day_index", 1),
                "duration": c["duration_sec"],
                "initial_tag": c["color_tag"],
                "scale": c["shot_scale"],
            }
            for i, c in enumerate(candidates[:16])
        ]

        prompt = (
            "你是一位頂級專業旅遊短影音剪輯導演。請根據這張「精選帶聯絡圖（Contact Sheet）」與素材資訊，"
            f"為專案「{project_name}」設計一支 {req.target_duration_sec:.0f} 秒、核心情緒為「{profile['label']}（{profile['tone']}）」的旅遊影片。\n"
            "請嚴格遵守專業剪輯思維：\n"
            "1. 選出最震撼或最抓眼球的 1 個片段作為黃金前 3 秒 Hook（hook_clip_id）。\n"
            "2. 重新確認每個編號片段的四色標籤（red=神畫面/高潮, blue=大遠景交待, green=細節動作特寫, yellow=人物情緒）。\n"
            "3. 寫一段自然、不帶 AI 腔、符合台灣口語習慣的繁體中文 Radio Cut 旁白（約 40~90 字），以及一句精簡開場片名（opening_title，8字以內）。\n"
            "4. 為其中 3~5 個關鍵片段寫極簡字幕（每句 8~12 字以內），其餘留空以保留呼吸感。\n"
            f"素材清單：{json.dumps(clip_briefs, ensure_ascii=False)}\n"
            "請只輸出純 JSON，格式如下：\n"
            '{"opening_title":"...","hook_clip_id":"...","voiceover_script":"...",'
            '"clip_updates":[{"id":"...","color_tag":"red|blue|green|yellow","subtitle":"...","location":"..."}],'
            '"director_notes":["..."]}'
        )

        img = Image.open(contact_sheet)
        resp = client.models.generate_content(
            model=settings.gemini_model,
            contents=[prompt, img],
        )
        raw = (resp.text or "").strip()
        if "```" in raw:
            raw = raw.split("```json")[-1].split("```")[0].strip()
        return json.loads(raw)
    except Exception:
        return None


def _extract_timestamp_sec(sel: Dict[str, Any]) -> Optional[float]:
    """Parse capture epoch seconds from DJI/phone filename (20250122_094206) or EXIF captured_at."""
    import re
    from datetime import datetime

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


def _dedup_scene_bursts(clips: List[Dict[str, Any]], burst_window_sec: float = 45.0) -> List[Dict[str, Any]]:
    """
    Professional Editor Rule: Same-Scene Burst Deduplication.
    If multiple takes were filmed within 45 seconds of each other (e.g. 09:42:06, 09:42:20, 09:42:34),
    keep ONLY the single best take (unless explicitly marked must_include).
    """
    if not clips:
        return []
    ordered = sorted(clips, key=_extract_chronological_key)
    deduped: List[Dict[str, Any]] = []
    cur_group: List[Dict[str, Any]] = [ordered[0]]
    cur_ts = _extract_timestamp_sec(ordered[0])

    def pick_best(group: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
        musts = [g for g in group if g.get("must_include")]
        if musts:
            return musts
        best = max(group, key=lambda g: (g.get("quality_score", 0.5), g.get("stability_score", 0.5)))
        return [best]

    for item in ordered[1:]:
        ts = _extract_timestamp_sec(item)
        same_burst = (
            cur_ts is not None
            and ts is not None
            and abs(ts - cur_ts) <= burst_window_sec
        )
        if same_burst:
            cur_group.append(item)
            cur_ts = ts
        else:
            deduped.extend(pick_best(cur_group))
            cur_group = [item]
            cur_ts = ts
    deduped.extend(pick_best(cur_group))
    return deduped


def _extract_chronological_key(sel: Dict[str, Any]) -> str:
    """Extract true chronological timestamp from EXIF or DJI/phone filename (e.g. dji_mimo_20250122_094206)."""
    import re

    name = str(sel.get("original_name") or "")
    m = re.search(r"(20\d{6})[_-]?(\d{6})", name)
    if m:
        return f"{m.group(1)}_{m.group(2)}_{sel.get('in_sec', 0):06.2f}"
    cap = str(sel.get("captured_at") or "")
    if cap:
        return f"{cap}_{sel.get('in_sec', 0):06.2f}"
    return f"99999999_{name}_{sel.get('in_sec', 0):06.2f}"


def _snap_duration_to_beats(desired_sec: float, current_time: float, beat_grid: List[float], bpm: float) -> float:
    """Snap cut end-time to the nearest real musical beat / bar boundary so every cut grooves with the music."""
    beat_len = 60.0 / max(70.0, min(170.0, bpm))
    if beat_grid:
        target_end = current_time + desired_sec
        # Find beat closest to target_end within +/- 0.65s
        valid = [b for b in beat_grid if b > current_time + 0.85]
        if valid:
            nearest = min(valid, key=lambda b: abs(b - target_end))
            if abs(nearest - target_end) <= 0.75:
                return round(max(0.9, nearest - current_time), 2)
    # Fallback: snap cleanly to multiples of 2 beats
    two_beats = beat_len * 2.0
    snapped = max(two_beats, round(desired_sec / two_beats) * two_beats)
    return round(snapped, 2)


def _eye_trace_distance(a: Dict[str, Any], b: Dict[str, Any]) -> float:
    return math.hypot(
        float(a.get("focus_x", 0.5)) - float(b.get("focus_x", 0.5)),
        float(a.get("focus_y", 0.5)) - float(b.get("focus_y", 0.5)),
    )


def generate_pro_timeline(project_id: str, req: GenerateTimelineRequest) -> TimelineDocument:
    """
    Core Pro-Editor Brain:
    1. Respects locked clips from any existing timeline.json (never overwrites manual locks!)
    2. Applies Day-chapter grouping (or single-day incremental cut)
    3. Runs Contact Sheet VLM Director (if enabled) or full Offline Local Brain
    4. Enforces Shot Scale Variation + Eye-Trace continuity + Breathing Room Enforcer
    5. Schedules Hard Cut (75-85%) + J-Cut/L-Cut offsets + Silence Drop alignment
    """
    project = db.get_project(project_id)
    if not project:
        raise ValueError("找不到指定專案")

    all_selects = db.list_selects(project_id)
    if req.day_filter is not None:
        filtered = [s for s in all_selects if s.get("day_index") == req.day_filter]
        if filtered:
            all_selects = filtered

    usable = [s for s in all_selects if not s.get("excluded") or s.get("must_include")]
    if not usable:
        usable = all_selects
    if not usable:
        raise ValueError("專案內尚無可用影片素材，請先上傳旅遊影片")

    profile = EMOTION_PROFILES[req.core_emotion]
    theme = THEME_PROFILES.get(req.content_theme, THEME_PROFILES["travel_vlog"])

    # 1. Music analysis & Music Surgery plan
    music_assets = db.list_assets(project_id, kind="music")
    chosen_music = None
    if req.music_asset_id:
        chosen_music = next((m for m in music_assets if m["id"] == req.music_asset_id), None)
    if not chosen_music and music_assets:
        chosen_music = music_assets[0]

    music_plan = MusicPlan(target_duration_sec=req.target_duration_sec)
    if chosen_music and Path(chosen_music["file_path"]).exists():
        m_analysis = analyze_music_track(
            Path(chosen_music["file_path"]), req.target_duration_sec, music_mode="continuous"
        )
        music_plan = MusicPlan(
            asset_id=chosen_music["id"],
            original_name=chosen_music["original_name"],
            music_mode="continuous",
            bpm=m_analysis["bpm"],
            track_duration_sec=m_analysis.get("duration_sec", 0.0),
            start_offset_sec=0.0,
            fade_in_sec=0.6,
            fade_out_sec=1.6,
            target_duration_sec=req.target_duration_sec,
            drop_sec=m_analysis.get("drop_sec"),
            energy_peaks=m_analysis.get("energy_peaks", []),
            energy_curve=m_analysis.get("energy_curve", []),
            beats=m_analysis.get("beats", []),
            downbeats=m_analysis.get("downbeats", []),
            segments=m_analysis.get("segments", []),
        )

    # 2. Optional Contact Sheet Gemini Director consultation
    ranked = sorted(
        usable,
        key=lambda s: (1 if s.get("must_include") else 0, s.get("quality_score", 0.5)),
        reverse=True,
    )
    sheet_path = settings.data_dir / "temp" / f"{project_id}_contact_sheet.jpg"
    sheet = _build_contact_sheet(ranked[:16], sheet_path)
    ai_dir = _consult_gemini_director(sheet, ranked[:16], req, project["name"])

    subtitle_map: Dict[str, str] = {}
    location_map: Dict[str, str] = {}
    director_notes: List[str] = [
        f"核心情緒鎖定：{profile['label']}",
        f"目標片長：{req.target_duration_sec:.0f} 秒（{req.aspect_ratio}）",
    ]
    if ai_dir:
        director_notes.append("剪輯大腦模式：三層漏斗 Contact Sheet ＋ Gemini 視覺導演精選")
        for upd in ai_dir.get("clip_updates") or []:
            cid = upd.get("id")
            for s in usable:
                if s["id"] == cid:
                    if upd.get("color_tag") in {"red", "blue", "green", "yellow"}:
                        s["color_tag"] = upd["color_tag"]
                    if upd.get("subtitle"):
                        subtitle_map[cid] = str(upd["subtitle"])[:24]
                    if upd.get("location"):
                        location_map[cid] = str(upd["location"])[:20]
        for note in ai_dir.get("director_notes") or []:
            director_notes.append(str(note))
    else:
        director_notes.append("剪輯大腦模式：全本機離線專業規則引擎（四色精選＋景別交錯＋Eye-Trace＋呼吸感）")

    # 3. Preserve manually locked clips from previous timeline
    prev_tl = db.get_timeline(project_id)
    locked_by_pos: Dict[int, TimelineClip] = {}
    locked_select_ids = set()
    if prev_tl and prev_tl.get("clips"):
        for idx, c_dict in enumerate(prev_tl["clips"]):
            if c_dict.get("locked"):
                tc = TimelineClip(**c_dict)
                locked_by_pos[idx] = tc
                locked_select_ids.add(tc.select_id)

    # 4. Stage 2 Cluster-Aware Selection (3-min + visual similarity clusters, each holding 2-3 A/B-Roll backups!)
    # Group usable clips by Stage 2 cluster_id (fallback to asset_id if cluster_id == 0)
    clusters_map: Dict[str, List[Dict[str, Any]]] = {}
    for s in usable:
        if s["id"] in locked_select_ids:
            continue
        # Only consider top 3 ranked backups per cluster (or must_include)
        if not s.get("must_include") and int(s.get("backup_rank") or 1) > 3:
            continue
        ckey = f"c{s['cluster_id']}" if int(s.get("cluster_id") or 0) > 0 else f"a_{s['asset_id']}"
        clusters_map.setdefault(ckey, []).append(s)

    if not clusters_map:
        for s in usable:
            if s["id"] not in locked_select_ids:
                clusters_map.setdefault(f"a_{s['asset_id']}", []).append(s)

    def _cluster_time(group: List[Dict[str, Any]]) -> str:
        return min(_extract_chronological_key(x) for x in group)

    ordered_clusters: List[List[Dict[str, Any]]] = sorted(clusters_map.values(), key=_cluster_time)

    pref_weights = db.get_preference_weights() if req.use_preference_memory else {}

    def _pref_adjusted_score(g: Dict[str, Any]) -> float:
        base = float(g.get("highlight_score") or g.get("quality_score") or 0.5)
        if not pref_weights:
            return base
        adj = 0.0
        for tag in (g.get("content_tags") or []):
            adj += pref_weights.get(f"tag:{tag}", 0.0)
        adj += pref_weights.get(f"scale:{g.get('shot_scale', 'medium')}", 0.0)
        adj += pref_weights.get(f"roll:{g.get('roll_type', 'B')}", 0.0)
        # Strictly clamp total gentle adjustment to [-0.15, +0.15]
        return max(0.0, min(1.0, base + max(-0.15, min(0.15, adj))))

    energy_curve = list(music_plan.energy_curve or [])

    def _music_energy_at(t_sec: float) -> float:
        if not energy_curve:
            return 0.5
        idx = max(0, min(len(energy_curve) - 1, int(round(t_sec))))
        return float(energy_curve[idx])

    def _pick_from_cluster(
        group: List[Dict[str, Any]],
        desired_roll: str,
        prefer_settle: bool = False,
        exclude_asset_id: Optional[str] = None,
        target_music_energy: Optional[float] = None,
        prev_pan_x: float = 0.0,
    ) -> Dict[str, Any]:
        cands = [g for g in group if g["asset_id"] != exclude_asset_id] if exclude_asset_id else group
        if not cands:
            cands = group

        def sc(g: Dict[str, Any]) -> float:
            val = _pref_adjusted_score(g)
            if g.get("must_include"):
                val += 2.0
            if g.get("roll_type") == desired_roll:
                val += 0.35
            if prefer_settle and g.get("ends_with_settle"):
                val += 0.45
            # Audio-Visual Momentum Matching
            if target_music_energy is not None:
                clip_momentum = max(0.0, min(1.0, 1.0 - float(g.get("stability_score") or 0.7)))
                momentum_match = 1.0 - abs(target_music_energy - clip_momentum)
                val += 0.25 * momentum_match
            # Motion Direction Continuity: reward same pan direction, penalize opposite pan collision!
            cur_pan = float(g.get("pan_x") or 0.0)
            if abs(prev_pan_x) > 0.15 and abs(cur_pan) > 0.15:
                val += 0.18 if (prev_pan_x * cur_pan > 0) else -0.18
            return val

        return max(cands, key=sc)

    # 5. Pick Opening Clip (6 opening styles!) & exclude its entire cluster/asset from body!
    opening_roll = theme["opening_roll"]
    if req.hook_style == "chronological":
        first_cluster = ordered_clusters[0]
        hook_clip = _pick_from_cluster(first_cluster, desired_roll=opening_roll)
        body_clusters = ordered_clusters[1:]
    elif req.hook_style == "establishing_wide":
        # Pick the best wide scenic B-Roll from the first 3 clusters to establish location cleanly
        early_cands = [x for g in ordered_clusters[:3] for x in g]
        wide_cands = [x for x in early_cands if x.get("shot_scale") == "wide" or x.get("roll_type") == "B"]
        hook_clip = max(wide_cands or early_cands, key=_pref_adjusted_score)
        body_clusters = [g for g in ordered_clusters if all(x["asset_id"] != hook_clip["asset_id"] for x in g)]
    else:
        all_top = [_pick_from_cluster(g, desired_roll="A", prefer_settle=True) for g in ordered_clusters]
        hook_clip = None
        if ai_dir and ai_dir.get("hook_clip_id"):
            hook_clip = next((s for s in all_top if s["id"] == ai_dir["hook_clip_id"]), None)
        if not hook_clip:
            hook_clip = max(all_top, key=_pref_adjusted_score)
        body_clusters = [g for g in ordered_clusters if all(x["asset_id"] != hook_clip["asset_id"] for x in g)]

    beat_len = 60.0 / max(70.0, min(170.0, music_plan.bpm))
    beat_grid = music_plan.beats
    body_pattern: List[str] = theme["body_pattern"]

    # Pick 1 best clip per cluster matching theme A/B-Roll + Music Energy Momentum + Motion Direction Continuity!
    remaining_scenes: List[Dict[str, Any]] = []
    n_body = max(1, len(body_clusters))
    last_pan_x = float(hook_clip.get("pan_x") or 0.0)
    for c_idx, grp in enumerate(body_clusters):
        is_last = c_idx == len(body_clusters) - 1
        want_roll = "A" if (is_last and theme["ending_pref"] == "settle_a") else body_pattern[c_idx % len(body_pattern)]
        est_t = req.target_duration_sec * ((c_idx + 1) / float(n_body + 1))
        m_energy = _music_energy_at(est_t)
        chosen = _pick_from_cluster(
            grp,
            desired_roll=want_roll,
            prefer_settle=is_last,
            exclude_asset_id=hook_clip["asset_id"],
            target_music_energy=m_energy,
            prev_pan_x=last_pan_x,
        )
        remaining_scenes.append(chosen)
        last_pan_x = float(chosen.get("pan_x") or 0.0)

    # If we have more distinct clusters than needed for target_duration_sec, evenly sample while keeping the LAST payoff scene!
    est_needed = max(4, int(math.ceil(req.target_duration_sec / max(2.4, beat_len * 5.5))))
    if len(remaining_scenes) > est_needed + 2:
        step = len(remaining_scenes) / float(est_needed)
        sampled: List[Dict[str, Any]] = []
        picked = set()
        for k in range(est_needed):
            idx = min(len(remaining_scenes) - 1, int(round(k * step)))
            if idx not in picked:
                sampled.append(remaining_scenes[idx])
                picked.add(idx)
        # Always preserve the final chronological scene & any must_include scenes
        if (len(remaining_scenes) - 1) not in picked:
            sampled.append(remaining_scenes[-1])
            picked.add(len(remaining_scenes) - 1)
        for i, item in enumerate(remaining_scenes):
            if item.get("must_include") and i not in picked:
                sampled.append(item)
        sampled.sort(key=_extract_chronological_key)
        remaining_scenes = sampled

    director_notes.append(
        f"題材公式：{theme['label']}（{theme['desc']}）｜4 階段離線大腦：{len(ordered_clusters)} 個場景群組 ＋ A/B-Roll 分流 ＋ 音樂能量×畫面動量雙曲線對齊 ＋ 結尾定格保護"
    )

    timeline_clips: List[TimelineClip] = []
    used_ids = set(locked_select_ids)
    total_time = 0.0
    fast_counter = 0
    fast_burst = profile["fast_burst"]

    def make_clip(
        sel: Dict[str, Any],
        target_len: float,
        is_hook: bool = False,
        is_breathing: bool = False,
        anchor_to_end: bool = False,
        transition_in: str = "hard_cut",
        j_cut: float = 0.0,
        l_cut: float = 0.0,
        reason: str = "",
    ) -> TimelineClip:
        avail = max(0.8, float(sel["duration_sec"]))
        src_full_dur = float(sel.get("source_duration_sec") or sel.get("asset_duration_sec") or sel["out_sec"])
        # Allow Hero/Ending Payoff shots to expand into the actual source video tail (up to 7.5s) so full action (e.g. lifting Daruma stamp!) completes!
        if anchor_to_end and target_len > avail and src_full_dur > float(sel["in_sec"]) + 1.5:
            out_pt = round(min(src_full_dur - 0.2, max(float(sel["out_sec"]), float(sel["in_sec"]) + target_len)), 2)
            in_pt = round(max(0.2, out_pt - min(target_len, 7.5)), 2)
            clip_dur = round(max(1.0, out_pt - in_pt), 2)
        else:
            clip_dur = min(avail, max(1.0, target_len))
            if anchor_to_end and sel.get("ends_with_settle"):
                out_pt = round(float(sel["out_sec"]), 2)
                in_pt = round(max(float(sel["in_sec"]), out_pt - clip_dur), 2)
                clip_dur = round(out_pt - in_pt, 2)
            else:
                in_pt = round(float(sel["in_sec"]), 2)
                out_pt = round(in_pt + clip_dur, 2)
        loc_title = location_map.get(sel["id"]) or sel.get("location_label") or ""
        # Smart Original Audio Highlight Boost (laughter / conversation / sizzling food) with smooth music ramp-down
        tags_list = sel.get("content_tags") or []
        auto_boost_audio = (
            (is_hook and req.hook_style == "asmr")
            or (req.content_theme in {"friends_hangout", "food_explore", "event_record"} and ("人物互動" in tags_list or "焦點特寫" in tags_list))
        )
        orig_gain = 0.88 if auto_boost_audio else 0.25

        return TimelineClip(
            clip_id=str(uuid.uuid4())[:10],
            select_id=sel["id"],
            asset_id=sel["asset_id"],
            original_name=sel.get("original_name", ""),
            color_tag=sel.get("color_tag", "blue"),
            shot_scale=sel.get("shot_scale", "medium"),
            in_sec=in_pt,
            out_sec=out_pt,
            duration_sec=round(clip_dur, 2),
            speed=1.0,
            transition_in=transition_in,
            transition_duration=0.45 if transition_in != "hard_cut" else 0.0,
            j_cut_sec=j_cut,
            l_cut_sec=l_cut,
            keep_original_audio=True,
            original_audio_gain=orig_gain,
            subtitle_text=subtitle_map.get(sel["id"], "") if not is_breathing else "",
            location_title=loc_title if (is_hook or is_breathing) else "",
            is_breathing_shot=is_breathing,
            is_hook=is_hook,
            roll_type=sel.get("roll_type", "B"),
            cluster_id=int(sel.get("cluster_id") or 0),
            ends_with_settle=bool(sel.get("ends_with_settle")),
            source_duration_sec=float(sel.get("source_duration_sec") or sel.get("asset_duration_sec") or out_pt),
            locked=False,
            reason=reason,
        )

    # Slot 0: Locked clip or Opening/Hook
    if 0 in locked_by_pos:
        timeline_clips.append(locked_by_pos[0])
        total_time += locked_by_pos[0].duration_sec
    else:
        hook_dur = _snap_duration_to_beats(beat_len * 6.0, 0.0, beat_grid, music_plan.bpm)
        open_label = f"自然順敘開場 [{hook_clip.get('roll_type','B')}-Roll]（{theme['label']}）" if req.hook_style == "chronological" else f"黃金開場 Hook（{req.hook_style}）"
        hc = make_clip(
            hook_clip,
            target_len=hook_dur,
            is_hook=(req.hook_style != "chronological"),
            anchor_to_end=bool(hook_clip.get("ends_with_settle")),
            transition_in="hard_cut",
            reason=open_label,
        )
        timeline_clips.append(hc)
        used_ids.add(hook_clip["id"])
        total_time += hc.duration_sec

    prev_sel = hook_clip
    slot_idx = 1

    # Pre-compute Importance-Weighted Duration Allocation:
    # Compress lower-score filler clips (to ~2.0s) so Hero/Highlight & Final Payoff clips get up to 6-7.5s!
    # Also allow +8% flexible target duration so the final payoff (e.g. Daruma reveal) is NEVER cut short!
    flex_budget = req.target_duration_sec * 1.06
    energy_peaks = list(music_plan.energy_peaks or [])
    used_peaks: set = set()
    peak_transitions = ["zoom_in", "smooth_blur", "whip_pan_left"]
    peak_t_idx = 0

    # Walk strictly forward through remaining_scenes (monotonic chronological order + Importance-Weighted Pacing + Energy Peak Transitions!)
    for idx_in_story, best in enumerate(remaining_scenes):
        if total_time >= flex_budget - 0.8:
            break
        if slot_idx in locked_by_pos:
            lc = locked_by_pos[slot_idx]
            timeline_clips.append(lc)
            total_time += lc.duration_sec
            slot_idx += 1

        remaining = flex_budget - total_time
        if remaining < 1.0:
            break

        clips_left = max(1, len(remaining_scenes) - idx_in_story)
        is_final_clip = clips_left == 1
        progress_ratio = total_time / max(1.0, req.target_duration_sec)
        is_intro_act = progress_ratio < 0.20
        is_outro_act = progress_ratio > 0.82 or clips_left <= 2
        h_score = _pref_adjusted_score(best)
        tags_best = best.get("content_tags") or []
        has_action_or_human = ("人物互動" in tags_best) or ("動作成果定格" in tags_best) or bool(best.get("ends_with_settle"))
        is_hero_highlight = h_score >= 0.72 or bool(best.get("must_include")) or has_action_or_human
        is_filler = (not is_hero_highlight) and (not is_final_clip) and (not is_intro_act) and (h_score < 0.62)
        need_breath = is_intro_act or is_outro_act or (best.get("roll_type") == "B" and fast_counter >= fast_burst)

        # Audio-Visual Momentum Coupling + 5 Pacing Density Presets
        cur_m_energy = _music_energy_at(total_time)
        if req.pacing_density == "music_driven":
            energy_pace_factor = 1.35 if cur_m_energy < 0.35 else (0.72 if cur_m_energy > 0.72 else 1.0)
            base_pace = 1.0
        else:
            energy_pace_factor = 1.12 if cur_m_energy < 0.35 else (0.88 if cur_m_energy > 0.75 else 1.0)
            pace_map = {"ultra_slow": 1.48, "relaxed": 1.24, "balanced": 1.0, "dynamic": 0.78}
            base_pace = pace_map.get(req.pacing_density, 1.0)
        pace_mult = base_pace * energy_pace_factor
        avg_needed = remaining / float(clips_left)
        if is_final_clip:
            desired = min(remaining, max(avg_needed, 6.2))
            fast_counter = 0
            reason = f"結尾成果完整定格 [{best.get('roll_type','A')}-Roll]（彈性保留完整動作結果＋黑場同步淡出）"
        elif is_filler:
            desired = min(remaining, max(1.4, beat_len * 3.5 * pace_mult))
            fast_counter += 1
            reason = f"精簡過場節奏鏡 [{best.get('roll_type','B')}-Roll]（主動壓縮時長把時間留給精華段）"
        elif is_hero_highlight:
            desired = min(remaining, max(avg_needed * 1.15, beat_len * 8.0 * pace_mult))
            fast_counter = 0
            reason = f"高光／動作完整鏡 [{best.get('roll_type','A')}-Roll]（精彩度 {int(h_score*100)}分 · 保留完整動作）"
        elif is_outro_act:
            desired = min(remaining, max(avg_needed, beat_len * 8.0 * pace_mult))
            fast_counter = 0
            reason = f"尾奏餘韻長鏡頭 [{best.get('roll_type','B')}-Roll]（慢收尾對齊樂句）"
        elif is_intro_act:
            desired = min(remaining, max(avg_needed, beat_len * 6.0 * pace_mult))
            fast_counter = 0
            reason = f"前奏空間鋪陳 [{best.get('roll_type','B')}-Roll]"
        elif need_breath:
            desired = min(remaining, max(avg_needed, beat_len * 6.0 * pace_mult))
            fast_counter = 0
            reason = f"呼吸空景留白 [{best.get('roll_type','B')}-Roll]（快慢對比）"
        else:
            desired = min(remaining, max(beat_len * 4.0 * pace_mult, avg_needed * 0.92))
            fast_counter += 1
            reason = f"順敘主軸推進 [{best.get('roll_type','A')}-Roll]（場景 #{best.get('cluster_id',0)} · 對拍）"

        snapped_len = _snap_duration_to_beats(desired, total_time, beat_grid, music_plan.bpm)
        snapped_len = min(remaining, snapped_len)

        # Transition style per user control + Color Temperature Flow bridging
        trans = "hard_cut"
        matched_peak = next((pk for pk in energy_peaks if pk not in used_peaks and abs(total_time - pk) <= 2.2), None)
        temp_jump = abs(float(best.get("color_temp") or 0.0) - float(prev_sel.get("color_temp") or 0.0))
        if is_final_clip:
            trans = "cross_dissolve"
        elif req.transition_style == "cinematic_dissolve":
            trans = "cross_dissolve" if (need_breath or idx_in_story % 2 == 0) else "hard_cut"
        elif req.transition_style == "energy_peaks" and matched_peak is not None:
            used_peaks.add(matched_peak)
            trans = peak_transitions[peak_t_idx % len(peak_transitions)]
            peak_t_idx += 1
            reason = f"🎵 音樂能量重拍轉場（{trans} · 對齊 {matched_peak:.1f}s 高峰）｜" + reason
        elif req.transition_style != "hard_cut_focus" and temp_jump >= 0.14:
            trans = "dip_warm"
            reason = "🎨 冷暖色溫自然過渡（dip_warm）｜" + reason
        elif best.get("day_index") != prev_sel.get("day_index"):
            trans = "cross_dissolve"

        tc = make_clip(
            best,
            target_len=snapped_len,
            is_hook=False,
            is_breathing=need_breath,
            anchor_to_end=(is_final_clip or is_hero_highlight or bool(best.get("ends_with_settle"))),
            transition_in=trans,
            j_cut=0.4 if is_intro_act else 0.0,
            l_cut=0.4 if is_outro_act else 0.0,
            reason=reason,
        )
        timeline_clips.append(tc)
        used_ids.add(best["id"])
        total_time += tc.duration_sec
        prev_sel = best
        slot_idx += 1

    # Default Taiwanese Mandarin voiceover script if AI director didn't provide one
    opening_title = req.opening_title.strip() or (
        (ai_dir or {}).get("opening_title") or project["name"]
    )
    vo_script = (ai_dir or {}).get("voiceover_script") or (
        f"離開熟悉的生活節奏，來到{project['name']}。"
        "放慢腳步，把眼前的光影、街角氣味，還有這一刻的微風，全部收進記憶裡。"
    )

    doc = TimelineDocument(
        project_id=project_id,
        project_name=project["name"],
        content_theme=req.content_theme,
        core_emotion=req.core_emotion,
        aspect_ratio=req.aspect_ratio,
        target_duration_sec=req.target_duration_sec,
        hook_style=req.hook_style,
        pacing_density=req.pacing_density,
        transition_style=req.transition_style,
        ken_burns_enabled=req.ken_burns_enabled,
        cinema_bookends_enabled=req.cinema_bookends_enabled,
        auto_color_match_enabled=req.auto_color_match_enabled,
        use_preference_memory=req.use_preference_memory,
        opening_title=opening_title,
        lut_id=req.lut_id or profile["default_lut"],
        lut_intensity=req.lut_intensity,
        subtitle_mode=req.subtitle_mode,
        font_id=req.font_id or profile["default_font"],
        subtitle_scale=req.subtitle_scale,
        subtitle_pos_x_pct=req.subtitle_pos_x_pct,
        subtitle_pos_y_pct=req.subtitle_pos_y_pct,
        text_overlays=req.text_overlays or (prev_tl.get("text_overlays", []) if prev_tl else []),
        voiceover_enabled=req.voiceover_enabled,
        voiceover_voice=req.voiceover_voice or profile["voice"],
        voiceover_script=vo_script,
        offline_privacy_mode=req.offline_privacy_mode,
        music_plan=music_plan,
        audio_mix=AudioMixSettings(
            silence_drop_enabled=True,
            ducking_enabled=True,
            loudness_lufs=-14.0,
            true_peak_db=-1.0,
        ),
        clips=timeline_clips,
        director_notes=director_notes,
    )

    db.save_timeline(project_id, doc.model_dump())
    return doc

from __future__ import annotations

import hashlib
import re
import shutil
from functools import lru_cache
from pathlib import Path
from typing import Callable, Dict, List, Optional, Tuple

from ..config import settings
from .. import db
from ..models import TimelineClip, TimelineDocument
from ..security import safe_resolve_under, sanitize_filename
from .ffmpeg_utils import detect_hardware_encoder, probe_media, run_cmd
from .fonts_subtitles import generate_ass_subtitles, get_fonts_dir, synthesize_voiceover_sync
from .lut_generator import get_lut_path
from .music_engine import render_edited_music

@lru_cache(maxsize=1)
def _filter_complex_script_flag() -> str:
    """FFmpeg 7/8/9 uses '-/filter_complex'; FFmpeg 6.x and older uses '-filter_complex_script'."""
    try:
        res = run_cmd([settings.ffmpeg_bin, "-version"], timeout=10)
        first_line = (res.stdout or "").splitlines()[0] if res.stdout else ""
        m = re.search(r"ffmpeg version (\d+)\.", first_line)
        if m and int(m.group(1)) < 7:
            return "-filter_complex_script"
    except Exception:
        pass
    return "-/filter_complex"


# 50 curated transitions (including 12 Dual-Clip Overlap Blend FFmpeg xfade transitions!)
TRANSITION_CATALOG: List[Dict[str, str]] = [
    # 雙鏡融合 (12)
    {"id": "cross_dissolve", "name": "雙鏡絲滑疊化 (Cross Dissolve)", "category": "雙鏡融合", "xfade": "fade"},
    {"id": "blend_luma", "name": "雙鏡光影溶合 (Luma Blend)", "category": "雙鏡融合", "xfade": "fadegrays"},
    {"id": "blend_whip_left", "name": "雙鏡左甩融合 (Whip Left Blend)", "category": "雙鏡融合", "xfade": "smoothleft"},
    {"id": "blend_whip_right", "name": "雙鏡右甩融合 (Whip Right Blend)", "category": "雙鏡融合", "xfade": "smoothright"},
    {"id": "blend_zoom_in", "name": "雙鏡穿越推近 (Zoom Through In)", "category": "雙鏡融合", "xfade": "zoomin"},
    {"id": "blend_zoom_out", "name": "雙鏡穿越拉遠 (Zoom Through Out)", "category": "雙鏡融合", "xfade": "squeezev"},
    {"id": "blend_dream_blur", "name": "雙鏡夢幻柔焦 (Dream Blur Mix)", "category": "雙鏡融合", "xfade": "hblur"},
    {"id": "blend_light_leak", "name": "雙鏡膠片漏光 (Light Leak Mix)", "category": "雙鏡融合", "xfade": "fadewhite"},
    {"id": "blend_film_burn", "name": "雙鏡暖橘燒片 (Film Burn Mix)", "category": "雙鏡融合", "xfade": "fadegrays"},
    {"id": "blend_prism_split", "name": "雙鏡稜鏡折射 (Prism Split)", "category": "雙鏡融合", "xfade": "squeezeh"},
    {"id": "blend_curtain", "name": "雙鏡電影雙開 (Dual Curtain)", "category": "雙鏡融合", "xfade": "horzopen"},
    {"id": "blend_radial", "name": "雙鏡旋轉光圈 (Radial Mix)", "category": "雙鏡融合", "xfade": "radial"},
    # 電影基礎 (8)
    {"id": "hard_cut", "name": "硬切 (Hard Cut)", "category": "電影基礎", "xfade": ""},
    {"id": "fade_black", "name": "淡入黑場 (Fade to Black)", "category": "電影基礎", "xfade": "fadeblack"},
    {"id": "fade_white", "name": "淡入白場 (Fade to White)", "category": "電影基礎", "xfade": "fadewhite"},
    {"id": "dip_warm", "name": "暖灰疊化 (Dip to Warm)", "category": "電影基礎", "xfade": "fadegrays"},
    {"id": "dissolve", "name": "顆粒溶解 (Dissolve)", "category": "電影基礎", "xfade": "dissolve"},
    {"id": "dip_teal", "name": "青藍暗場過渡 (Dip Teal)", "category": "電影基礎", "xfade": "fadeblack"},
    {"id": "cinema_flash", "name": "電影快門閃白 (Cinema Flash)", "category": "電影基礎", "xfade": "fadewhite"},
    {"id": "soft_vignette_fade", "name": "柔暗角收合 (Soft Vignette)", "category": "電影基礎", "xfade": "circleclose"},
    # 動感運鏡 (12)
    {"id": "whip_pan_left", "name": "左甩鏡 (Whip Pan Left)", "category": "動感運鏡", "xfade": "smoothleft"},
    {"id": "whip_pan_right", "name": "右甩鏡 (Whip Pan Right)", "category": "動感運鏡", "xfade": "smoothright"},
    {"id": "smooth_up", "name": "柔滑上推 (Smooth Up)", "category": "動感運鏡", "xfade": "smoothup"},
    {"id": "smooth_down", "name": "柔滑下推 (Smooth Down)", "category": "動感運鏡", "xfade": "smoothdown"},
    {"id": "slide_left", "name": "左滑切換 (Slide Left)", "category": "動感運鏡", "xfade": "slideleft"},
    {"id": "slide_right", "name": "右滑切換 (Slide Right)", "category": "動感運鏡", "xfade": "slideright"},
    {"id": "slide_up", "name": "上推過渡 (Slide Up)", "category": "動感運鏡", "xfade": "slideup"},
    {"id": "slide_down", "name": "下推過渡 (Slide Down)", "category": "動感運鏡", "xfade": "slidedown"},
    {"id": "zoom_in", "name": "推近縮放 (Zoom In)", "category": "動感運鏡", "xfade": "zoomin"},
    {"id": "zoom_out", "name": "拉遠縮放 (Zoom Out)", "category": "動感運鏡", "xfade": "squeezev"},
    {"id": "squeeze_h", "name": "水平擠壓 (Squeeze H)", "category": "動感運鏡", "xfade": "squeezeh"},
    {"id": "spin_zoom", "name": "旋渦推鏡 (Spin Zoom)", "category": "動感運鏡", "xfade": "radial"},
    # 幾何遮罩 (10)
    {"id": "smooth_rotate", "name": "左上斜切 (Diag TL)", "category": "幾何遮罩", "xfade": "diagtl"},
    {"id": "diag_tr", "name": "右上斜切 (Diag TR)", "category": "幾何遮罩", "xfade": "diagtr"},
    {"id": "wipe_left", "name": "向左擦拭 (Wipe Left)", "category": "幾何遮罩", "xfade": "wipeleft"},
    {"id": "wipe_right", "name": "向右擦拭 (Wipe Right)", "category": "幾何遮罩", "xfade": "wiperight"},
    {"id": "wipe_up", "name": "向上拉簾 (Wipe Up)", "category": "幾何遮罩", "xfade": "wipeup"},
    {"id": "wipe_down", "name": "向下拉簾 (Wipe Down)", "category": "幾何遮罩", "xfade": "wipedown"},
    {"id": "circle_open", "name": "圓形展開 (Circle Open)", "category": "幾何遮罩", "xfade": "circleopen"},
    {"id": "circle_close", "name": "圓形收合 (Circle Close)", "category": "幾何遮罩", "xfade": "circleclose"},
    {"id": "rect_crop", "name": "矩形收展 (Rect Crop)", "category": "幾何遮罩", "xfade": "rectcrop"},
    {"id": "diamond_open", "name": "菱形綻放 (Diamond Open)", "category": "幾何遮罩", "xfade": "diagbl"},
    # 風格光效 (8)
    {"id": "horz_open", "name": "電影雙開門 (Curtain Open)", "category": "風格光效", "xfade": "horzopen"},
    {"id": "radial_scan", "name": "徑向掃描 (Radial)", "category": "風格光效", "xfade": "radial"},
    {"id": "smooth_blur", "name": "柔和模糊 (Smooth Blur)", "category": "風格光效", "xfade": "hblur"},
    {"id": "pixelize", "name": "復古像素 (Pixelize)", "category": "風格光效", "xfade": "pixelize"},
    {"id": "glitch_rgb", "name": "故障色散閃切 (Glitch)", "category": "風格光效", "xfade": "hlslice"},
    {"id": "film_flash", "name": "底片過曝閃光 (Film Flash)", "category": "風格光效", "xfade": "fadewhite"},
    {"id": "halftone_fade", "name": "柔光微粒淡入 (Halftone)", "category": "風格光效", "xfade": "dissolve"},
    {"id": "kaleidoscope", "name": "萬花筒光影 (Kaleidoscope)", "category": "風格光效", "xfade": "vertopen"},
]

XFADE_MAP = {t["id"]: t["xfade"] for t in TRANSITION_CATALOG}


def _escape_ffmpeg_filter_path(p: Path) -> str:
    """Escape Windows path for FFmpeg filter_complex_script (e.g. D\\:/path/file)."""
    s = str(p.resolve()).replace("\\", "/")
    if len(s) >= 2 and s[1] == ":":
        s = s[0] + "\\:" + s[2:]
    return s.replace("'", "\\'")


def _resolve_dimensions(aspect_ratio: str, quality: str) -> Tuple[int, int]:
    if quality == "final_4k":
        return (2160, 3840) if aspect_ratio == "9:16" else (3840, 2160)
    if quality == "fast_480p":
        return (480, 854) if aspect_ratio == "9:16" else (854, 480)
    return (1080, 1920) if aspect_ratio == "9:16" else (1920, 1080)


def _probe_video_stream_duration(file_path: Path) -> float:
    """Return exact VIDEO stream duration (never container/audio duration) to prevent xfade offset freeze."""
    res = run_cmd(
        [
            settings.ffprobe_bin,
            "-v",
            "error",
            "-select_streams",
            "v:0",
            "-show_entries",
            "stream=duration",
            "-of",
            "default=noprint_wrappers=1:nokey=1",
            str(file_path),
        ],
        timeout=20,
    )
    try:
        val = float((res.stdout or "").strip())
        if val > 0.1:
            return val
    except ValueError:
        pass
    meta = probe_media(file_path)
    return max(0.5, float(meta.get("duration_sec") or 1.0))


def _estimate_clip_color_match(src_video: Path, in_sec: float, dur: float) -> Tuple[float, float, float]:
    """
    Gentle Auto Exposure & White-Balance Match before 3D LUT:
    Samples midpoint frame and returns clamped (brightness_shift, red_shift, blue_shift)
    so bright outdoor vs warm indoor shots harmonize naturally without over-correcting.
    """
    try:
        import cv2
        import numpy as np

        cap = cv2.VideoCapture(str(src_video))
        if not cap.isOpened():
            return 0.0, 0.0, 0.0
        cap.set(cv2.CAP_PROP_POS_MSEC, (in_sec + dur * 0.5) * 1000.0)
        ret, frame = cap.read()
        cap.release()
        if not ret or frame is None:
            return 0.0, 0.0, 0.0
        small = cv2.resize(frame, (160, 90)).astype(np.float32) / 255.0
        b_m, g_m, r_m = float(small[:, :, 0].mean()), float(small[:, :, 1].mean()), float(small[:, :, 2].mean())
        luma = 0.2126 * r_m + 0.7152 * g_m + 0.0722 * b_m
        # Nudge gently toward neutral 0.48 luma, clamped to +/-0.055
        b_shift = max(-0.055, min(0.055, (0.48 - luma) * 0.28))
        # Gentle gray-world WB nudge clamped to +/-0.045
        avg_c = (r_m + g_m + b_m) / 3.0
        r_shift = max(-0.045, min(0.045, (avg_c - r_m) * 0.35))
        bl_shift = max(-0.045, min(0.045, (avg_c - b_m) * 0.35))
        return round(b_shift, 3), round(r_shift, 3), round(bl_shift, 3)
    except Exception:
        return 0.0, 0.0, 0.0


def _compute_bitrate_args(quality: str, fps: int, bitrate_quality: int) -> List[str]:
    """Map 0-100 bitrate slider + 480p/1080p/4K + 30/60fps into crisp, predictable FFmpeg bitrate flags."""
    if quality == "fast_480p":
        return ["-b:v", "1400k", "-maxrate", "1800k", "-bufsize", "2800k"]
    q = max(0, min(100, int(bitrate_quality))) / 100.0
    fps_mult = 1.35 if fps >= 60 else 1.0
    if quality == "final_4k":
        mbps = (10.0 + q * 70.0) * fps_mult  # 10..80 Mbps (30fps) / 13.5..108 Mbps (60fps)
    else:
        mbps = (2.5 + q * 21.5) * fps_mult   # 2.5..24 Mbps (30fps) / 3.4..32.4 Mbps (60fps)
    kbps = int(round(mbps * 1000))
    return ["-b:v", f"{kbps}k", "-maxrate", f"{int(kbps * 1.25)}k", "-bufsize", f"{int(kbps * 2)}k"]


def _render_single_segment(
    clip: TimelineClip,
    src_video: Path,
    lut_path: Path,
    lut_intensity: float,
    width: int,
    height: int,
    fps: int,
    bitrate_args: List[str],
    auto_color_match: bool,
    ken_burns: bool,
    cache_dir: Path,
    enc: Dict[str, object],
) -> Path:
    """
    Render & cache an individual clip segment with:
    - Smart center-fill crop to target aspect ratio (9:16 or 16:9)
    - Speed control (0.5x / 0.75x / 1.0x / 1.25x / 1.5x) for smooth slow-motion!
    - Optional gentle Ken Burns 1.00x -> 1.04x push-in on breathing/steady shots
    - Optional gentle Auto Exposure & White-Balance Match
    - 3D LUT with 0..100% intensity blend + subtle vignette
    - Target 30fps or 60fps, Rec.709 (bt709) tags, 48kHz stereo audio
    """
    speed = max(0.5, min(2.0, float(clip.speed or 1.0)))
    if getattr(clip, "speed_ramp", "none") == "hero_slowmo":
        speed = max(0.55, min(0.85, speed * 0.72))
    elif getattr(clip, "speed_ramp", "none") == "whip_in_out":
        speed = max(0.85, min(1.5, speed * 1.15))
    exp = max(-0.5, min(0.5, float(getattr(clip, "exposure", 0.0) or 0.0)))
    con = max(-0.4, min(0.4, float(getattr(clip, "contrast", 0.0) or 0.0)))
    wrm = max(-0.4, min(0.4, float(getattr(clip, "warmth", 0.0) or 0.0)))
    czoom = max(1.0, min(2.2, float(getattr(clip, "crop_zoom", 1.0) or 1.0)))
    cpan_x = max(-0.45, min(0.45, float(getattr(clip, "crop_pan_x", 0.0) or 0.0)))
    cpan_y = max(-0.45, min(0.45, float(getattr(clip, "crop_pan_y", 0.0) or 0.0)))

    key_raw = (
        f"v5_pro|{src_video}|{clip.in_sec}|{clip.out_sec}|{speed:.2f}|{lut_path.name}|{lut_intensity:.2f}|"
        f"{width}x{height}@{fps}|{','.join(bitrate_args)}|{clip.original_audio_gain:.2f}|"
        f"cm={auto_color_match}|kb={ken_burns and clip.is_breathing_shot}|"
        f"ecw={exp:.2f},{con:.2f},{wrm:.2f}|zp={czoom:.2f},{cpan_x:.2f},{cpan_y:.2f}"
    )
    seg_hash = hashlib.sha256(key_raw.encode("utf-8")).hexdigest()[:16]
    out_seg = cache_dir / f"seg_{seg_hash}.mp4"
    if out_seg.exists() and out_seg.stat().st_size > 2000:
        return out_seg

    meta = probe_media(src_video)
    has_audio = meta.get("has_audio", False)

    src_dur = max(0.5, clip.out_sec - clip.in_sec)
    out_dur = round(src_dur / speed, 3)

    # Gentle Auto Exposure & White-Balance Match + Per-Clip Manual Micro-Grading (Exposure/Contrast/Warmth)
    b_shift, r_shift, bl_shift = (0.0, 0.0, 0.0)
    if auto_color_match:
        b_shift, r_shift, bl_shift = _estimate_clip_color_match(src_video, clip.in_sec, src_dur)
    tot_b = max(-0.45, min(0.45, b_shift + exp * 0.45))
    tot_c = max(0.55, min(1.55, (1.02 if auto_color_match else 1.0) + con))
    tot_r = max(-0.35, min(0.35, r_shift + wrm * 0.25))
    tot_bl = max(-0.35, min(0.35, bl_shift - wrm * 0.25))
    if auto_color_match or abs(exp) > 0.01 or abs(con) > 0.01 or abs(wrm) > 0.01:
        match_vf = f"eq=brightness={tot_b:.3f}:contrast={tot_c:.3f},colorbalance=rm={tot_r:.3f}:bm={tot_bl:.3f},"
    else:
        match_vf = ""

    # Per-Clip Zoom & Pan Framing (1.0x -> 2.0x) + Optional Subtle Cinema Slider glide
    if czoom > 1.01:
        sw = int(round(width * czoom))
        sh = int(round(height * czoom))
        fx = max(0.0, min(1.0, 0.5 - cpan_x))
        fy = max(0.0, min(1.0, 0.5 - cpan_y))
        scale_crop = (
            f"scale=w={sw}:h={sh}:force_original_aspect_ratio=increase,"
            f"crop=w={width}:h={height}:x='(iw-ow)*{fx:.3f}':y='(ih-oh)*{fy:.3f}',setsar=1,fps={fps}"
        )
    elif ken_burns and clip.is_breathing_shot:
        scale_crop = (
            f"scale=w={int(width*1.06)}:h={int(height*1.06)}:force_original_aspect_ratio=increase,"
            f"crop=w={width}:h={height}:x='(iw-ow)*min(1,t/{max(0.5, out_dur):.3f})':y='(ih-oh)/2',setsar=1,fps={fps}"
        )
    else:
        scale_crop = f"scale={width}:{height}:force_original_aspect_ratio=increase,crop={width}:{height},setsar=1,fps={fps}"

    pts_expr = f"setpts=(PTS-STARTPTS)/{speed:.3f}" if abs(speed - 1.0) > 0.01 else "setpts=PTS-STARTPTS"
    base_vf = f"[0:v]trim=duration={src_dur:.3f},{pts_expr},{scale_crop},trim=duration={out_dur:.3f},setpts=PTS-STARTPTS,{match_vf}format=rgb24"

    if lut_intensity > 0.02:
        lut_esc = _escape_ffmpeg_filter_path(lut_path)
        a = max(0.0, min(1.0, lut_intensity))
        b = 1.0 - a
        vf_chain = (
            f"{base_vf},split=2[orig][tolut];"
            f"[tolut]lut3d=file='{lut_esc}':interp=tetrahedral[graded];"
            f"[graded][orig]blend=all_expr='A*{a:.3f}+B*{b:.3f}',"
            f"vignette=PI/6,format=yuv420p[vout]"
        )
    else:
        vf_chain = f"{base_vf},vignette=PI/6,format=yuv420p[vout]"

    args = [
        settings.ffmpeg_bin,
        "-y",
        "-ss",
        f"{clip.in_sec:.3f}",
        "-t",
        f"{src_dur + 0.3:.3f}",
        "-i",
        str(src_video),
    ]
    if not has_audio:
        args += ["-f", "lavfi", "-t", f"{out_dur:.3f}", "-i", "anullsrc=r=48000:cl=stereo"]

    script_file = cache_dir / f"seg_{seg_hash}.ffscript"
    audio_gain = clip.original_audio_gain if clip.keep_original_audio else 0.0
    if has_audio:
        tempo_f = f",atempo={speed:.3f}" if abs(speed - 1.0) > 0.01 else ""
        # apad guarantees audio stream is NEVER shorter than video stream (eliminates 'aost#0:1/aac before EOF'!)
        af_chain = (
            f";[0:a]aresample=48000,aformat=channel_layouts=stereo,atrim=duration={src_dur:.3f},"
            f"asetpts=PTS-STARTPTS{tempo_f},apad=whole_dur={out_dur:.3f},atrim=duration={out_dur:.3f},asetpts=PTS-STARTPTS,volume={audio_gain:.3f}[aout]"
        )
    else:
        af_chain = f";[1:a]aresample=48000,aformat=channel_layouts=stereo,apad=whole_dur={out_dur:.3f},atrim=duration={out_dur:.3f},asetpts=PTS-STARTPTS[aout]"

    script_file.write_text(vf_chain + af_chain, encoding="utf-8")

    args += [
        _filter_complex_script_flag(),
        str(script_file),
        "-map",
        "[vout]",
        "-map",
        "[aout]",
        "-c:v",
        str(enc["codec"]),
        *bitrate_args,
        "-r",
        str(fps),
        "-colorspace",
        "bt709",
        "-color_primaries",
        "bt709",
        "-color_trc",
        "bt709",
        "-c:a",
        "aac",
        "-b:a",
        "192k",
        "-ar",
        "48000",
        str(out_seg),
    ]
    if settings.low_spec_mode:
        args[1:1] = ["-threads", "4"]

    res = run_cmd(args, timeout=600)
    if res.returncode != 0:
        raise RuntimeError(f"片段算圖失敗 ({clip.original_name})：{res.stderr[-400:]}")
    return out_seg


def render_timeline_video(
    timeline: TimelineDocument,
    quality: str = "preview_1080p",
    fps: int = 30,
    bitrate_quality: int = 70,
    export_clean_feed: bool = True,
    progress_cb: Optional[Callable[[float, str], None]] = None,
) -> Dict[str, str]:
    """
    Full Pro Render Pipeline:
    1. Segment-cached rendering of each clip (proxy for 1080p preview, normalized 4K master for final_4k)
    2. Stitch clips via -filter_complex_script (supports all 20 transitions, zero Windows cmd-len limit)
    3. 5-layer audio mix: A1 Voiceover (Edge-TTS) + A2 Ambience + A5 Music Surgery (with Ducking & Silence Drop)
    4. Two-pass/single-pass -14 LUFS loudness normalization (-1 dBTP)
    5. Export Clean Feed (no subtitles) + Subtitled Final (Safe-Zone ASS)
    """
    if not timeline.clips:
        raise ValueError("時間軸沒有任何片段，無法算圖")

    def report(p: float, msg: str) -> None:
        if progress_cb:
            progress_cb(p, msg)

    enc = detect_hardware_encoder()
    width, height = _resolve_dimensions(timeline.aspect_ratio, quality)
    bitrate_args = _compute_bitrate_args(quality, fps, bitrate_quality)
    lut_path = get_lut_path(timeline.lut_id)

    proj_safe = sanitize_filename(timeline.project_id)
    render_dir = safe_resolve_under(settings.data_dir / "renders", proj_safe)
    cache_dir = safe_resolve_under(settings.data_dir / "temp", f"{proj_safe}_segcache")
    render_dir.mkdir(parents=True, exist_ok=True)
    cache_dir.mkdir(parents=True, exist_ok=True)

    # 1. Render individual segments
    seg_paths: List[Path] = []
    seg_durs: List[float] = []
    total_clips = len(timeline.clips)

    for idx, clip in enumerate(timeline.clips):
        report(0.08 + 0.42 * (idx / max(1, total_clips)), f"算圖片段 {idx+1}/{total_clips}（{clip.original_name}）")
        asset = db.get_asset(clip.asset_id)
        if not asset:
            raise ValueError(f"找不到素材：{clip.asset_id}")

        # Use normalized 4K master for final_4k; use normalized or proxy for 1080p preview
        if quality == "final_4k":
            src = Path(asset.get("normalized_path") or asset["file_path"])
        else:
            src = Path(asset.get("proxy_path") or asset.get("normalized_path") or asset["file_path"])
        if not src.exists():
            src = Path(asset["file_path"])

        seg_file = _render_single_segment(
            clip,
            src,
            lut_path,
            timeline.lut_intensity,
            width,
            height,
            fps,
            bitrate_args,
            timeline.auto_color_match_enabled,
            timeline.ken_burns_enabled,
            cache_dir,
            enc,
        )
        seg_paths.append(seg_file)
        v_dur = _probe_video_stream_duration(seg_file)
        seg_durs.append(max(0.5, v_dur))

    # 2. Stitch segments with 30 transitions + custom intro/outro bookends via -filter_complex_script
    report(0.55, "正在串接鏡頭與轉場特效...")
    stitched_path = cache_dir / f"stitched_{quality}_{fps}fps.mp4"
    eff_intro = timeline.intro_transition if timeline.intro_transition else ("fade_black" if timeline.cinema_bookends_enabled else "hard_cut")
    eff_outro = timeline.outro_transition if timeline.outro_transition else ("fade_black" if timeline.cinema_bookends_enabled else "hard_cut")
    _stitch_segments_with_transitions(
        seg_paths,
        seg_durs,
        timeline.clips,
        stitched_path,
        cache_dir,
        enc,
        fps,
        bitrate_args,
        timeline.cinema_bookends_enabled,
        fast_preset=(quality == "fast_480p"),
        intro_transition=eff_intro,
        outro_transition=eff_outro,
        width=width,
        height=height,
    )
    stitched_dur = max(1.0, probe_media(stitched_path).get("duration_sec", timeline.target_duration_sec))

    # 3. Prepare A1 (Voiceover) & A5 (Music Surgery)
    report(0.68, "正在執行音樂手術與五層音軌混音（-14 LUFS）...")
    vo_path: Optional[Path] = None
    if timeline.voiceover_enabled and timeline.voiceover_script.strip():
        vo_candidate = cache_dir / "voiceover.mp3"
        vo_path = synthesize_voiceover_sync(
            timeline.voiceover_script, timeline.voiceover_voice, vo_candidate
        )

    music_wav: Optional[Path] = None
    if timeline.music_plan.asset_id:
        m_asset = db.get_asset(timeline.music_plan.asset_id)
        if m_asset and Path(m_asset["file_path"]).exists():
            m_dict = timeline.music_plan.model_dump()
            m_dict["target_duration_sec"] = stitched_dur
            music_wav = render_edited_music(
                Path(m_asset["file_path"]),
                m_dict,
                cache_dir / "music_edited.wav",
                silence_drop_enabled=timeline.audio_mix.silence_drop_enabled,
            )

    # 4. Mix 5-layer audio + -14 LUFS loudnorm -> Clean Feed output
    clean_out = safe_resolve_under(render_dir, f"{timeline.project_id}_{quality}_clean.mp4")
    _mix_audio_and_loudnorm(stitched_path, vo_path, music_wav, timeline, clean_out, cache_dir)

    # 5. Burn Safe-Zone Traditional Chinese ASS subtitles -> Final output
    final_out = safe_resolve_under(render_dir, f"{timeline.project_id}_{quality}_final.mp4")
    ass_file = generate_ass_subtitles(timeline, cache_dir / f"subs_{quality}.ass", width, height)

    if ass_file and ass_file.exists():
        report(0.86, "正在壓製安全區繁體手寫字卡與字幕...")
        ass_esc = _escape_ffmpeg_filter_path(ass_file)
        fonts_dir = get_fonts_dir()
        fonts_esc = _escape_ffmpeg_filter_path(fonts_dir)
        sub_vf = f"ass=filename='{ass_esc}':fontsdir='{fonts_esc}',format=yuv420p"
        # Always use rock-solid libx264 High profile yuv420p for final subtitle master (prevents Intel QSV rainbow corruption & browser freeze!)
        sub_args = [
            settings.ffmpeg_bin,
            "-y",
            "-i",
            str(clean_out),
            "-vf",
            sub_vf,
            "-c:v",
            "libx264",
            "-preset",
            "ultrafast" if quality == "fast_480p" else "veryfast",
            "-profile:v",
            "high",
            "-level",
            "4.1",
            "-pix_fmt",
            "yuv420p",
            "-g",
            str(fps),
            *bitrate_args,
            "-colorspace",
            "bt709",
            "-color_primaries",
            "bt709",
            "-color_trc",
            "bt709",
            "-c:a",
            "copy",
            "-movflags",
            "+faststart",
            str(final_out),
        ]
        if settings.low_spec_mode:
            sub_args[1:1] = ["-threads", "4"]
        s_res = run_cmd(sub_args, timeout=1200)
        if s_res.returncode != 0:
            shutil.copy2(clean_out, final_out)
    else:
        shutil.copy2(clean_out, final_out)

    if not export_clean_feed and clean_out.exists() and clean_out != final_out:
        clean_out.unlink(missing_ok=True)

    report(1.0, "算圖完成！")
    return {
        "quality": quality,
        "final_path": str(final_out),
        "clean_path": str(clean_out) if clean_out.exists() else "",
        "encoder_used": str(enc["mode"]),
        "duration_sec": round(stitched_dur, 2),
    }


def _stitch_segments_with_transitions(
    seg_paths: List[Path],
    seg_durs: List[float],
    clips: List[TimelineClip],
    out_path: Path,
    cache_dir: Path,
    enc: Dict[str, object],
    fps: int = 30,
    bitrate_args: Optional[List[str]] = None,
    cinema_bookends: bool = True,
    fast_preset: bool = False,
    intro_transition: str = "fade_black",
    outro_transition: str = "fade_black",
    width: int = 1080,
    height: int = 1920,
) -> None:
    intro_id = intro_transition if intro_transition else ("fade_black" if cinema_bookends else "hard_cut")
    outro_id = outro_transition if outro_transition else ("fade_black" if cinema_bookends else "hard_cut")
    if len(seg_paths) == 1 and intro_id == "hard_cut" and outro_id == "hard_cut":
        shutil.copy2(seg_paths[0], out_path)
        return

    args = [settings.ffmpeg_bin, "-y"]
    for p in seg_paths:
        args += ["-i", str(p)]

    has_xfade = len(seg_paths) > 1 and any(XFADE_MAP.get(c.transition_in, "") for c in clips[1:])
    filter_lines: List[str] = []

    for i in range(len(seg_paths)):
        filter_lines.append(f"[{i}:v]settb=AVTB,fps={fps},format=yuv420p,setpts=PTS-STARTPTS[vin{i}]")
        filter_lines.append(f"[{i}:a]aresample=48000,aformat=channel_layouts=stereo,asetpts=PTS-STARTPTS[ain{i}]")

    if len(seg_paths) == 1:
        v_out, a_out = "[vin0]", "[ain0]"
        accum_dur = seg_durs[0]
    elif not has_xfade:
        inputs = "".join(f"[vin{i}][ain{i}]" for i in range(len(seg_paths)))
        filter_lines.append(f"{inputs}concat=n={len(seg_paths)}:v=1:a=1[vcat][acat]")
        v_out, a_out = "[vcat]", "[acat]"
        accum_dur = sum(seg_durs)
    else:
        # Group consecutive hard-cut clips into concat chunks first, then apply xfade ONLY at actual transition points!
        # This eliminates the classic FFmpeg xfade offset drift freeze across 15-30+ clips!
        groups: List[Tuple[List[int], str, float]] = []  # (indices, transition_into_this_group, trans_dur)
        cur_indices: List[int] = [0]
        cur_trans = ""
        cur_tdur = 0.0
        for i in range(1, len(seg_paths)):
            xf_name = XFADE_MAP.get(clips[i].transition_in, "")
            if xf_name:
                groups.append((cur_indices, cur_trans, cur_tdur))
                cur_indices = [i]
                cur_trans = xf_name
                cur_tdur = max(0.2, min(1.0, clips[i].transition_duration))
            else:
                cur_indices.append(i)
        groups.append((cur_indices, cur_trans, cur_tdur))

        group_v_labels: List[str] = []
        group_a_labels: List[str] = []
        group_durs: List[float] = []
        for g_idx, (idxs, _, _) in enumerate(groups):
            g_dur = sum(seg_durs[idx] for idx in idxs)
            group_durs.append(g_dur)
            if len(idxs) == 1:
                group_v_labels.append(f"[vin{idxs[0]}]")
                group_a_labels.append(f"[ain{idxs[0]}]")
            else:
                cat_in = "".join(f"[vin{idx}][ain{idx}]" for idx in idxs)
                gv_raw, ga_raw = f"[gv{g_idx}_raw]", f"[ga{g_idx}_raw]"
                gv, ga = f"[gv{g_idx}]", f"[ga{g_idx}]"
                filter_lines.append(f"{cat_in}concat=n={len(idxs)}:v=1:a=1{gv_raw}{ga_raw}")
                filter_lines.append(f"{gv_raw}setpts=PTS-STARTPTS,settb=AVTB,fps={fps}{gv}")
                filter_lines.append(f"{ga_raw}asetpts=PTS-STARTPTS{ga}")
                group_v_labels.append(gv)
                group_a_labels.append(ga)

        cur_v = group_v_labels[0]
        cur_a = group_a_labels[0]
        accum_dur = group_durs[0]
        for g_idx in range(1, len(groups)):
            xf_name = groups[g_idx][1] or "fade"
            t_dur = min(groups[g_idx][2], group_durs[g_idx - 1] * 0.25, group_durs[g_idx] * 0.25)
            t_dur = max(0.15, t_dur)
            offset = max(0.10, accum_dur - t_dur - 0.10)
            next_v, next_a = f"[xv{g_idx}]", f"[xa{g_idx}]"
            filter_lines.append(
                f"{cur_v}{group_v_labels[g_idx]}xfade=transition={xf_name}:duration={t_dur:.3f}:offset={offset:.3f}{next_v}"
            )
            filter_lines.append(
                f"{cur_a}{group_a_labels[g_idx]}acrossfade=d={t_dur:.3f}:c1=tri:c2=tri{next_a}"
            )
            accum_dur = offset + group_durs[g_idx]
            cur_v, cur_a = next_v, next_a
        v_out, a_out = cur_v, cur_a

    est_final_dur = accum_dur if (has_xfade or len(seg_paths) == 1) else sum(seg_durs)

    # Apply Intro Transition (before Clip #1)
    if intro_id and intro_id != "hard_cut":
        if intro_id in {"fade_black", "cross_dissolve", "dip_warm"}:
            filter_lines.append(f"{v_out}fade=t=in:st=0:d=0.55[v_intro]")
            v_out = "[v_intro]"
        elif intro_id == "fade_white":
            filter_lines.append(f"{v_out}fade=t=in:st=0:d=0.55:color=white[v_intro]")
            v_out = "[v_intro]"
        else:
            xf_intro = XFADE_MAP.get(intro_id, "fade")
            if xf_intro:
                in_d = min(0.60, max(0.25, est_final_dur * 0.25))
                filter_lines.append(
                    f"color=c=black:s={width}x{height}:r={fps}:d={in_d + 0.05:.3f},settb=AVTB,format=yuv420p[intro_blk]"
                )
                filter_lines.append(
                    f"[intro_blk]{v_out}xfade=transition={xf_intro}:duration={in_d:.3f}:offset=0.000[v_intro]"
                )
                v_out = "[v_intro]"

    # Apply Outro Transition (after Last Clip)
    if outro_id and outro_id != "hard_cut" and est_final_dur > 0.8:
        if outro_id in {"fade_black", "cross_dissolve", "dip_warm"}:
            fade_out_st = max(0.3, est_final_dur - 1.15)
            filter_lines.append(f"{v_out}fade=t=out:st={fade_out_st:.3f}:d=1.10[v_outro]")
            v_out = "[v_outro]"
        elif outro_id == "fade_white":
            fade_out_st = max(0.3, est_final_dur - 1.15)
            filter_lines.append(f"{v_out}fade=t=out:st={fade_out_st:.3f}:d=1.10:color=white[v_outro]")
            v_out = "[v_outro]"
        else:
            xf_outro = XFADE_MAP.get(outro_id, "fade")
            if xf_outro:
                out_d = min(0.85, max(0.25, est_final_dur * 0.25))
                out_off = max(0.2, est_final_dur - out_d - 0.05)
                filter_lines.append(
                    f"color=c=black:s={width}x{height}:r={fps}:d={out_d + 0.15:.3f},settb=AVTB,format=yuv420p[outro_blk]"
                )
                filter_lines.append(
                    f"{v_out}[outro_blk]xfade=transition={xf_outro}:duration={out_d:.3f}:offset={out_off:.3f}[v_outro]"
                )
                v_out = "[v_outro]"

    script_file = cache_dir / "stitch_graph.ffscript"
    script_file.write_text(";\n".join(filter_lines), encoding="utf-8")

    b_args = bitrate_args or list(enc["extra_args"])  # type: ignore[arg-type]

    def _run_stitch(codec: str, extra: List[str]) -> object:
        cmd = [
            *args,
            _filter_complex_script_flag(),
            str(script_file),
            "-map",
            v_out,
            "-map",
            a_out,
            "-c:v",
            codec,
            *extra,
            "-r",
            str(fps),
            "-pix_fmt",
            "yuv420p",
            "-colorspace",
            "bt709",
            "-color_primaries",
            "bt709",
            "-color_trc",
            "bt709",
            "-c:a",
            "aac",
            "-b:a",
            "192k",
            "-ar",
            "48000",
            str(out_path),
        ]
        if settings.low_spec_mode:
            cmd[1:1] = ["-threads", "4"]
        return run_cmd(cmd, timeout=1200)

    # Always encode final stitched master with clean libx264 High@4.1 yuv420p (eliminates Intel QSV rainbow macroblock corruption in browsers!)
    preset_name = "ultrafast" if fast_preset else "veryfast"
    res = _run_stitch("libx264", ["-preset", preset_name, "-profile:v", "high", "-level", "4.1", "-g", str(fps), *b_args])
    if res.returncode != 0 and has_xfade:
        fb_lines: List[str] = []
        for i in range(len(seg_paths)):
            fb_lines.append(f"[{i}:v]settb=AVTB,fps={fps},format=yuv420p,setpts=PTS-STARTPTS[vin{i}]")
            fb_lines.append(f"[{i}:a]aresample=48000,aformat=channel_layouts=stereo,asetpts=PTS-STARTPTS[ain{i}]")
        inputs = "".join(f"[vin{i}][ain{i}]" for i in range(len(seg_paths)))
        fb_lines.append(f"{inputs}concat=n={len(seg_paths)}:v=1:a=1[vcat][acat]")
        v_fb = "[vcat]"
        if cinema_bookends:
            fo = max(0.6, sum(seg_durs) - 1.25)
            fb_lines.append(f"[vcat]fade=t=in:st=0:d=0.45,fade=t=out:st={fo:.3f}:d=1.20[v_bk]")
            v_fb = "[v_bk]"
        script_file.write_text(";\n".join(fb_lines), encoding="utf-8")
        v_out, a_out = v_fb, "[acat]"
        res = _run_stitch("libx264", ["-preset", preset_name, "-profile:v", "high", "-level", "4.1", "-g", str(fps), *b_args])
    if res.returncode != 0:
        raise RuntimeError(f"轉場串接失敗：{res.stderr[-500:]}")


def _build_smooth_ducking_expr(timeline: TimelineDocument, base_gain: float, duck_gain: float) -> str:
    """
    Build a smooth linear ramp-down (0.6s) and ramp-up (0.8s) volume expression for music (A5)
    whenever a clip has boosted original audio (laughter, speech, cooking sizzle).
    Guarantees ZERO abrupt volume jumps!
    """
    windows: List[Tuple[float, float]] = []
    t = 0.0
    for c in timeline.clips:
        dur = c.duration_sec / max(0.5, float(c.speed or 1.0))
        if c.keep_original_audio and c.original_audio_gain >= 0.65:
            windows.append((max(0.0, t - 0.15), t + dur + 0.15))
        t += dur
    if not windows:
        return f"{base_gain:.3f}"

    # Merge overlapping/adjacent ducking windows
    merged: List[Tuple[float, float]] = [windows[0]]
    for s, e in windows[1:]:
        if s <= merged[-1][1] + 0.8:
            merged[-1] = (merged[-1][0], max(merged[-1][1], e))
        else:
            merged.append((s, e))

    ramp_down = 0.60
    ramp_up = 0.80
    diff = base_gain - duck_gain
    # Multiply smooth window factors (1.0 outside, smoothly ramps to duck_gain/base_gain inside)
    ratio = duck_gain / max(0.01, base_gain)
    drop = 1.0 - ratio
    factors: List[str] = []
    for s, e in merged:
        r0 = max(0.0, s - ramp_down)
        r1 = e + ramp_up
        # Piecewise linear smooth envelope: 1 -> ratio over [r0, s], hold ratio over [s, e], ratio -> 1 over [e, r1]
        expr = (
            f"if(between(t,{r0:.2f},{s:.2f}),1-{drop:.3f}*((t-{r0:.2f})/{max(0.05, s-r0):.2f}),"
            f"if(between(t,{s:.2f},{e:.2f}),{ratio:.3f},"
            f"if(between(t,{e:.2f},{r1:.2f}),{ratio:.3f}+{drop:.3f}*((t-{e:.2f})/{ramp_up:.2f}),1)))"
        )
        factors.append(expr)
    return f"{base_gain:.3f}*({'*'.join(factors)})"


def _mix_audio_and_loudnorm(
    video_in: Path,
    vo_path: Optional[Path],
    music_wav: Optional[Path],
    timeline: TimelineDocument,
    out_mp4: Path,
    cache_dir: Path,
) -> None:
    """5-layer audio mix with smooth gradual ducking (0.6s ramp-down / 0.8s ramp-up), mid-range vocal carve, and -14 LUFS."""
    mix = timeline.audio_mix
    args = [settings.ffmpeg_bin, "-y", "-i", str(video_in)]
    vo_idx = None
    mus_idx = None
    next_idx = 1

    if vo_path and vo_path.exists():
        args += ["-i", str(vo_path)]
        vo_idx = next_idx
        next_idx += 1

    if music_wav and music_wav.exists():
        args += ["-i", str(music_wav)]
        mus_idx = next_idx
        next_idx += 1

    # Raise original audio track when clips have boosted highlights (laughter / cooking / speech)
    has_boosted_orig = any(c.keep_original_audio and c.original_audio_gain >= 0.65 for c in timeline.clips)
    amb_scale = 0.85 if has_boosted_orig else mix.ambience_gain
    lines: List[str] = [f"[0:a]aresample=48000,volume={amb_scale:.3f}[amb]"]
    mix_inputs = ["[amb]"]

    if vo_idx is not None:
        lines.append(
            f"[{vo_idx}:a]aresample=48000,adelay=600|600,volume={mix.voice_gain:.3f},asplit=2[vo_mix][vo_sc]"
        )
        mix_inputs.append("[vo_mix]")

    if mus_idx is not None:
        duck_expr = _build_smooth_ducking_expr(
            timeline,
            base_gain=mix.music_gain,
            duck_gain=max(0.16, mix.music_gain * 0.35),
        )
        if vo_idx is not None and mix.ducking_enabled:
            lines.append(
                f"[{mus_idx}:a]aresample=48000,equalizer=f=1800:t=q:w=1.2:g=-3.5,"
                f"volume='{duck_expr}':eval=frame[mus_eq]"
            )
            # Gentle attack (160ms) & slow smooth release (850ms) so music glides smoothly under voiceover!
            lines.append(
                "[mus_eq][vo_sc]sidechaincompress=threshold=0.03:ratio=4:attack=160:release=850[mus_duck]"
            )
            mix_inputs.append("[mus_duck]")
        else:
            lines.append(f"[{mus_idx}:a]aresample=48000,volume='{duck_expr}':eval=frame[mus_plain]")
            mix_inputs.append("[mus_plain]")

    n = len(mix_inputs)
    if n == 1:
        lines.append(
            f"{mix_inputs[0]}loudnorm=I={mix.loudness_lufs}:TP={mix.true_peak_db}:LRA=11[a_final]"
        )
    else:
        lines.append(
            f"{''.join(mix_inputs)}amix=inputs={n}:duration=first:dropout_transition=2:normalize=0,"
            f"loudnorm=I={mix.loudness_lufs}:TP={mix.true_peak_db}:LRA=11[a_final]"
        )

    script_file = cache_dir / "audio_mix.ffscript"
    script_file.write_text(";\n".join(lines), encoding="utf-8")

    args += [
        _filter_complex_script_flag(),
        str(script_file),
        "-map",
        "0:v",
        "-map",
        "[a_final]",
        "-c:v",
        "copy",
        "-c:a",
        "aac",
        "-b:a",
        "192k",
        "-ar",
        "48000",
        "-shortest",
        "-movflags",
        "+faststart",
        str(out_mp4),
    ]
    res = run_cmd(args, timeout=600)
    if res.returncode != 0:
        raise RuntimeError(f"五層音軌混音與響度校準失敗：{res.stderr[-400:]}")


def generate_best_cover_frames(project_id: str, timeline: TimelineDocument) -> Dict[str, str]:
    """
    Auto Cover Frame Picker:
    Selects the highest-highlight hero clip (preferring red/yellow & ends_with_settle),
    extracts its crispest frame, applies the project's 3D LUT, and exports both:
    - 9:16 Reels cover (1080x1920)
    - 3:4 IG Profile Grid cover (1080x1440)
    """
    selects = db.list_selects(project_id)
    usable = [s for s in selects if not s.get("excluded")]
    if not usable:
        raise ValueError("專案尚無可用素材以產生封面圖")

    best = max(
        usable,
        key=lambda s: (
            1 if s.get("must_include") else 0,
            1 if s.get("color_tag") in {"red", "yellow"} else 0,
            float(s.get("highlight_score") or s.get("quality_score") or 0.5)
            + (0.12 if s.get("ends_with_settle") else 0.0),
        ),
    )
    asset = db.get_asset(best["asset_id"])
    if not asset:
        raise ValueError("找不到封面來源影片")
    src = Path(asset.get("normalized_path") or asset.get("proxy_path") or asset["file_path"])
    if not src.exists():
        src = Path(asset["file_path"])

    sample_t = float(best["in_sec"]) + float(best["duration_sec"]) * (0.78 if best.get("ends_with_settle") else 0.5)
    lut_path = get_lut_path(timeline.lut_id)
    lut_esc = _escape_ffmpeg_filter_path(lut_path)

    proj_safe = sanitize_filename(project_id)
    render_dir = safe_resolve_under(settings.data_dir / "renders", proj_safe)
    render_dir.mkdir(parents=True, exist_ok=True)

    outputs: Dict[str, str] = {"source_clip": str(best.get("original_name", ""))}
    for ratio_key, (cw, ch) in (("9x16", (1080, 1920)), ("3x4", (1080, 1440))):
        out_jpg = safe_resolve_under(render_dir, f"{proj_safe}_cover_{ratio_key}.jpg")
        a = max(0.0, min(1.0, timeline.lut_intensity))
        b = 1.0 - a
        vf = (
            f"scale={cw}:{ch}:force_original_aspect_ratio=increase,crop={cw}:{ch},format=rgb24,"
            f"split=2[orig][tolut];[tolut]lut3d=file='{lut_esc}':interp=tetrahedral[graded];"
            f"[graded][orig]blend=all_expr='A*{a:.3f}+B*{b:.3f}',vignette=PI/7"
        )
        res = run_cmd(
            [
                settings.ffmpeg_bin,
                "-y",
                "-ss",
                f"{sample_t:.2f}",
                "-i",
                str(src),
                "-frames:v",
                "1",
                "-vf",
                vf,
                "-q:v",
                "2",
                str(out_jpg),
            ],
            timeout=60,
        )
        if res.returncode == 0 and out_jpg.exists():
            outputs[ratio_key] = str(out_jpg)
    return outputs

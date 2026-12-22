from __future__ import annotations

import json
import subprocess
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from ..config import settings

_CACHED_ENCODER: Optional[Dict[str, Any]] = None


def run_cmd(args: List[str], timeout: int = 1800) -> subprocess.CompletedProcess:
    """Execute external binary using safe argument array only (never shell=True)."""
    return subprocess.run(
        args,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
        check=False,
    )


def detect_hardware_encoder(force_refresh: bool = False) -> Dict[str, Any]:
    """
    Auto-detect hardware video encoder fallback chain:
    NVENC (NVIDIA) -> QSV (Intel) -> AMF (AMD) -> libx264 (CPU).
    Ensures zero crashes when migrating to a lower-spec PC without GPU.
    """
    global _CACHED_ENCODER
    if _CACHED_ENCODER is not None and not force_refresh:
        return _CACHED_ENCODER

    preferred = settings.video_encoder
    res = run_cmd([settings.ffmpeg_bin, "-hide_banner", "-encoders"], timeout=20)
    enc_text = res.stdout if res.returncode == 0 else ""

    candidates: List[Tuple[str, str, List[str]]] = [
        ("nvenc", "h264_nvenc", ["-preset", "p4", "-cq", "20", "-rc", "vbr"]),
        ("qsv", "h264_qsv", ["-preset", "medium", "-global_quality", "21"]),
        ("amf", "h264_amf", ["-quality", "balanced", "-qp_i", "20", "-qp_p", "22"]),
        ("cpu", "libx264", ["-preset", "veryfast" if settings.low_spec_mode else "medium", "-crf", "20"]),
    ]

    if preferred != "auto":
        candidates = sorted(candidates, key=lambda item: 0 if item[0] == preferred else 1)

    chosen = ("cpu", "libx264", ["-preset", "veryfast" if settings.low_spec_mode else "medium", "-crf", "20"])
    available_modes: List[str] = []

    for mode, codec, extra_args in candidates:
        if codec not in enc_text:
            continue
        if mode == "cpu":
            available_modes.append(mode)
            if chosen[0] == "cpu":
                chosen = (mode, codec, extra_args)
            continue
        # Quick 2-frame hardware smoke test so missing GPU driver gracefully falls back
        test_args = [
            settings.ffmpeg_bin,
            "-hide_banner",
            "-loglevel",
            "error",
            "-f",
            "lavfi",
            "-i",
            "color=c=black:s=256x256:d=0.1",
            "-frames:v",
            "2",
            "-c:v",
            codec,
            "-f",
            "null",
            "-",
        ]
        probe = run_cmd(test_args, timeout=15)
        if probe.returncode == 0:
            available_modes.append(mode)
            if chosen[0] == "cpu":
                chosen = (mode, codec, extra_args)

    _CACHED_ENCODER = {
        "mode": chosen[0],
        "codec": chosen[1],
        "extra_args": chosen[2],
        "available_modes": available_modes or ["cpu"],
        "low_spec_mode": settings.low_spec_mode,
        "ffmpeg_bin": settings.ffmpeg_bin,
    }
    return _CACHED_ENCODER


def probe_media(file_path: Path) -> Dict[str, Any]:
    """Inspect video/audio metadata via ffprobe (VFR, 10-bit HDR, rotation, GPS, capture time)."""
    res = run_cmd(
        [
            settings.ffprobe_bin,
            "-v",
            "quiet",
            "-print_format",
            "json",
            "-show_format",
            "-show_streams",
            str(file_path),
        ],
        timeout=60,
    )
    if res.returncode != 0:
        raise RuntimeError(f"ffprobe 無法讀取媒體檔：{res.stderr[:300]}")

    data = json.loads(res.stdout or "{}")
    fmt = data.get("format", {})
    tags = {k.lower(): v for k, v in (fmt.get("tags") or {}).items()}
    streams = data.get("streams", [])

    video_stream = next((s for s in streams if s.get("codec_type") == "video"), None)
    audio_stream = next((s for s in streams if s.get("codec_type") == "audio"), None)

    duration = float(fmt.get("duration") or 0.0)
    width = int(video_stream.get("width") or 0) if video_stream else 0
    height = int(video_stream.get("height") or 0) if video_stream else 0

    fps = 30.0
    is_vfr = False
    is_hdr = False
    rotation = 0

    if video_stream:
        r_fr = video_stream.get("r_frame_rate", "30/1")
        avg_fr = video_stream.get("avg_frame_rate", "30/1")
        fps = _parse_rate(avg_fr) or _parse_rate(r_fr) or 30.0
        r_val = _parse_rate(r_fr)
        if r_val and abs(r_val - fps) > 0.8:
            is_vfr = True

        color_trc = (video_stream.get("color_transfer") or "").lower()
        pix_fmt = (video_stream.get("pix_fmt") or "").lower()
        if any(k in color_trc for k in ("arib-std-b67", "smpte2084", "hlg", "pq")) or "10le" in pix_fmt:
            is_hdr = True

        # Check rotation in stream tags or side_data_list
        s_tags = {k.lower(): v for k, v in (video_stream.get("tags") or {}).items()}
        if "rotate" in s_tags:
            try:
                rotation = int(float(s_tags["rotate"])) % 360
            except ValueError:
                rotation = 0
        for sd in video_stream.get("side_data_list") or []:
            if "rotation" in sd:
                try:
                    rotation = int(float(sd["rotation"])) % 360
                except ValueError:
                    pass

        if rotation in (90, 270, -90, -270):
            width, height = height, width

    captured_at = tags.get("creation_time")
    gps_lat, gps_lon = _parse_iso6709(tags.get("location") or tags.get("com.apple.quicktime.location.iso6709"))

    return {
        "duration_sec": round(duration, 3),
        "width": width,
        "height": height,
        "fps": round(fps, 3),
        "is_vfr": is_vfr,
        "is_hdr": is_hdr,
        "rotation": rotation,
        "has_audio": audio_stream is not None,
        "captured_at": captured_at,
        "gps_lat": gps_lat,
        "gps_lon": gps_lon,
        "raw_tags": tags,
    }


def _parse_rate(rate_str: str) -> float:
    try:
        if "/" in rate_str:
            num, den = rate_str.split("/", 1)
            d = float(den)
            return float(num) / d if d != 0 else 0.0
        return float(rate_str)
    except Exception:
        return 0.0


def _parse_iso6709(loc: Optional[str]) -> Tuple[Optional[float], Optional[float]]:
    """Parse GPS location tag like '+35.0116+135.7681/'."""
    if not loc:
        return None, None
    import re

    m = re.match(r"([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)", loc.strip())
    if not m:
        return None, None
    try:
        return float(m.group(1)), float(m.group(2))
    except ValueError:
        return None, None


def normalize_video_and_make_proxy(
    src_path: Path,
    normalized_path: Path,
    proxy_path: Path,
    thumb_path: Path,
    meta: Dict[str, Any],
) -> None:
    """
    Phase 1 critical safeguard:
    1. Normalize VFR / HDR (HLG/PQ 10-bit) / rotation metadata into clean CFR Rec.709 (bt709) master.
    2. Build lightweight 720p (or 540p in low_spec_mode) proxy for fast AI analysis & mobile preview.
    3. Extract representative JPEG thumbnail.
    """
    enc = detect_hardware_encoder()
    target_fps = "60" if meta.get("fps", 30.0) >= 50.0 else "30"
    proxy_height = 540 if settings.low_spec_mode else 720

    # Color space conversion for HDR/10-bit -> Rec.709 (bt709)
    color_vf = (
        "zscale=t=linear:npl=100,format=gbrpf32le,"
        "tonemap=tonemap=hable:desat=0,"
        "zscale=p=bt709:t=bt709:m=bt709:r=tv,format=yuv420p"
        if meta.get("is_hdr")
        else "format=yuv420p"
    )

    # 1. Normalized CFR bt709 intermediate (only transcode if VFR/HDR/non-zero rotation; else remux/standardize)
    needs_norm = bool(meta.get("is_vfr") or meta.get("is_hdr") or meta.get("rotation"))
    if needs_norm:
        norm_args = [
            settings.ffmpeg_bin,
            "-y",
            "-i",
            str(src_path),
            "-vf",
            color_vf,
            "-vsync",
            "cfr",
            "-r",
            target_fps,
            "-c:v",
            enc["codec"],
            *enc["extra_args"],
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
            "-movflags",
            "+faststart",
            str(normalized_path),
        ]
        if settings.low_spec_mode:
            norm_args[1:1] = ["-threads", "4"]
        res = run_cmd(norm_args, timeout=1800)
        if res.returncode != 0:
            # Fallback without zscale if build lacks zimg
            fallback_args = [
                settings.ffmpeg_bin,
                "-y",
                "-i",
                str(src_path),
                "-vf",
                "format=yuv420p",
                "-vsync",
                "cfr",
                "-r",
                target_fps,
                "-c:v",
                "libx264",
                "-preset",
                "veryfast",
                "-crf",
                "19",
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
                "-movflags",
                "+faststart",
                str(normalized_path),
            ]
            res2 = run_cmd(fallback_args, timeout=1800)
            if res2.returncode != 0:
                raise RuntimeError(f"影片標準化轉檔失敗：{res2.stderr[-400:]}")
    else:
        # Already clean CFR Rec.709; point normalized_path via lightweight copy
        import shutil

        shutil.copy2(src_path, normalized_path)

    # 2. Lightweight Proxy (720p/540p, 30fps, bt709)
    proxy_vf = f"scale=-2:{proxy_height}:flags=lanczos,format=yuv420p"
    proxy_args = [
        settings.ffmpeg_bin,
        "-y",
        "-i",
        str(normalized_path),
        "-vf",
        proxy_vf,
        "-r",
        "30",
        "-c:v",
        enc["codec"],
        *enc["extra_args"],
        "-c:a",
        "aac",
        "-b:a",
        "128k",
        "-ar",
        "48000",
        "-movflags",
        "+faststart",
        str(proxy_path),
    ]
    if settings.low_spec_mode:
        proxy_args[1:1] = ["-threads", "4"]
    p_res = run_cmd(proxy_args, timeout=900)
    if p_res.returncode != 0:
        raise RuntimeError(f"代理檔 (Proxy) 建立失敗：{p_res.stderr[-400:]}")

    # 3. Thumbnail at ~20% into clip
    seek_sec = max(0.0, min(meta.get("duration_sec", 1.0) * 0.2, 2.0))
    run_cmd(
        [
            settings.ffmpeg_bin,
            "-y",
            "-ss",
            f"{seek_sec:.2f}",
            "-i",
            str(proxy_path),
            "-frames:v",
            "1",
            "-vf",
            "scale=480:-2",
            "-q:v",
            "3",
            str(thumb_path),
        ],
        timeout=30,
    )

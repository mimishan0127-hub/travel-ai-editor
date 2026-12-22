from __future__ import annotations

import math
from pathlib import Path
from typing import Any, Dict, List, Optional

import librosa
import numpy as np
import soundfile as sf


def analyze_music_track(
    audio_path: Path,
    target_duration_sec: float,
    music_mode: str = "continuous",
) -> Dict[str, Any]:
    """
    Analyze BPM, beat/downbeat bars, phrase boundaries, and RMS energy curve.
    - 'continuous' (default): keeps a continuous uninterrupted span from 0.0s so vocal songs are NEVER chopped mid-lyric.
    - 'surgery': bar-aligned Intro -> Drop/Chorus -> Outro splice (best for instrumental tracks).
    """
    y, sr = librosa.load(str(audio_path), sr=22050, mono=True)
    total_dur = float(len(y) / sr)
    if total_dur <= 1.0:
        return {
            "music_mode": music_mode,
            "bpm": 110.0,
            "duration_sec": total_dur,
            "target_duration_sec": target_duration_sec,
            "beats": [],
            "downbeats": [],
            "drop_sec": None,
            "segments": [{"start": 0.0, "end": total_dur, "role": "full"}],
        }

    tempo, beat_frames = librosa.beat.beat_track(y=y, sr=sr)
    bpm = float(np.atleast_1d(tempo)[0])
    while bpm < 70.0 and bpm > 0:
        bpm *= 2.0
    while bpm > 170.0:
        bpm /= 2.0
    if bpm <= 0:
        bpm = 110.0

    beat_times = librosa.frames_to_time(beat_frames, sr=sr).tolist()
    downbeats = beat_times[::4] if len(beat_times) >= 4 else beat_times

    # RMS energy curve (1 sec resolution) to find peak Drop / Chorus region
    hop = 512
    rms = librosa.feature.rms(y=y, hop_length=hop)[0]
    rms_times = librosa.frames_to_time(np.arange(len(rms)), sr=sr, hop_length=hop)

    win = max(1, int(2.0 * sr / hop))
    kernel = np.ones(win) / win
    smooth_rms = np.convolve(rms, kernel, mode="same")
    grad = np.gradient(smooth_rms)

    # Search for peak energy build/drop within the playable window
    limit_sec = min(total_dur, target_duration_sec) if music_mode == "continuous" else total_dur * 0.82
    s_idx = int(len(smooth_rms) * 0.12)
    e_idx = max(s_idx + 1, int(len(smooth_rms) * min(0.85, limit_sec / max(1.0, total_dur))))
    drop_idx = s_idx + int(np.argmax(grad[s_idx:e_idx] * 0.6 + smooth_rms[s_idx:e_idx] * 0.4))
    raw_drop_sec = float(rms_times[min(drop_idx, len(rms_times) - 1)])
    drop_sec = _snap_to_nearest(raw_drop_sec, downbeats) if downbeats else raw_drop_sec

    if music_mode == "continuous" or total_dur <= target_duration_sec + 2.0:
        # Uninterrupted continuous playback: zero awkward vocal jump-cuts!
        segments = [{"start": 0.0, "end": round(min(total_dur, target_duration_sec), 3), "role": "continuous"}]
        planned_drop = round(min(drop_sec, target_duration_sec * 0.55), 3)
    else:
        intro_len = max(4.0, min(target_duration_sec * 0.28, 12.0))
        outro_len = max(3.0, min(target_duration_sec * 0.15, 8.0))
        body_len = max(5.0, target_duration_sec - intro_len - outro_len)

        intro_end = _snap_to_nearest(intro_len, downbeats) if downbeats else intro_len
        intro_end = max(3.0, min(intro_end, total_dur * 0.35))

        body_start = max(intro_end, min(drop_sec, total_dur - body_len - outro_len))
        body_start = _snap_to_nearest(body_start, downbeats) if downbeats else body_start
        body_end = min(total_dur - outro_len, body_start + body_len)

        outro_start = max(body_end, total_dur - outro_len)
        outro_start = _snap_to_nearest(outro_start, downbeats) if downbeats else outro_start

        segments = [
            {"start": 0.0, "end": round(intro_end, 3), "role": "intro"},
            {"start": round(body_start, 3), "end": round(body_end, 3), "role": "drop_chorus"},
            {"start": round(outro_start, 3), "end": round(total_dur, 3), "role": "outro"},
        ]
        planned_drop = round(intro_end, 3)

    # Find top 3 musical energy peak downbeats (separated by >= 10s) for Energy-Synced Transitions!
    energy_peaks: List[float] = []
    if downbeats:
        db_scores: List[tuple] = []
        for db_t in downbeats:
            if db_t < 5.0 or db_t > target_duration_sec - 5.0:
                continue
            r_idx = int(np.argmin(np.abs(rms_times - db_t)))
            sc = float(smooth_rms[r_idx]) * 0.65 + max(0.0, float(grad[r_idx])) * 0.35
            db_scores.append((sc, db_t))
        db_scores.sort(reverse=True)
        for _, t_val in db_scores:
            if all(abs(t_val - existing) >= 10.0 for existing in energy_peaks):
                energy_peaks.append(round(float(t_val), 3))
            if len(energy_peaks) >= 3:
                break
        energy_peaks.sort()

    # Build 1-second normalized [0..1] RMS energy curve for Audio-Visual Momentum Matching
    n_secs = max(1, int(math.ceil(target_duration_sec)))
    energy_curve: List[float] = []
    if len(smooth_rms) > 0:
        rms_min = float(np.percentile(smooth_rms, 5))
        rms_max = float(np.percentile(smooth_rms, 95))
        denom = max(1e-5, rms_max - rms_min)
        for sec in range(n_secs):
            idx = int(np.argmin(np.abs(rms_times - float(sec))))
            val = (float(smooth_rms[idx]) - rms_min) / denom
            energy_curve.append(round(max(0.0, min(1.0, val)), 3))

    return {
        "music_mode": music_mode,
        "bpm": round(bpm, 1),
        "duration_sec": round(total_dur, 2),
        "target_duration_sec": round(target_duration_sec, 2),
        "beats": [round(b, 3) for b in beat_times if b <= target_duration_sec + 2.0][:400],
        "downbeats": [round(d, 3) for d in downbeats if d <= target_duration_sec + 2.0][:120],
        "energy_peaks": energy_peaks,
        "energy_curve": energy_curve,
        "drop_sec": planned_drop,
        "segments": segments,
    }


def _snap_to_nearest(t: float, grid: List[float]) -> float:
    if not grid:
        return t
    return min(grid, key=lambda g: abs(g - t))


def render_edited_music(
    audio_path: Path,
    music_plan: Dict[str, Any],
    out_wav: Path,
    silence_drop_enabled: bool = True,
) -> Path:
    """
    Execute Music Surgery:
    - Stitch bar-aligned Intro -> Drop/Chorus -> Outro with equal-power zero-crossing crossfades
    - Optional 0.55s 'Silence Drop' breath right before the Drop hit for cinematic impact
    - Smooth natural fade-out at end
    """
    y, sr = librosa.load(str(audio_path), sr=48000, mono=False)
    if y.ndim == 1:
        y = np.stack([y, y], axis=0)  # stereo [2, N]

    target_dur = float(music_plan.get("target_duration_sec", 45.0))
    start_offset = max(0.0, float(music_plan.get("start_offset_sec") or 0.0))
    total_audio_sec = float(y.shape[1] / sr)
    is_surgery = music_plan.get("music_mode") == "surgery"

    if not is_surgery:
        # Respect user-chosen music start point (e.g. starting right at the chorus/drop!)
        clamped_start = min(start_offset, max(0.0, total_audio_sec - 2.0))
        segments = [{"start": clamped_start, "end": min(total_audio_sec, clamped_start + target_dur), "role": "continuous"}]
    else:
        segments = music_plan.get("segments") or [{"start": 0.0, "end": target_dur, "role": "full"}]
    xfade_samples = int(0.18 * sr)

    assembled: Optional[np.ndarray] = None
    for seg in segments:
        s_idx = max(0, int(seg["start"] * sr))
        e_idx = min(y.shape[1], int(seg["end"] * sr))
        if e_idx <= s_idx + int(0.3 * sr):
            continue
        piece = y[:, s_idx:e_idx].copy()

        # Snap start near zero-crossing to avoid pops/clicks
        piece = _trim_to_zero_crossing(piece, sr)

        if assembled is None:
            assembled = piece
        else:
            xf = min(xfade_samples, assembled.shape[1] // 4, piece.shape[1] // 4)
            if xf > 16:
                t = np.linspace(0.0, np.pi / 2.0, xf)
                fade_out = np.cos(t)[None, :]
                fade_in = np.sin(t)[None, :]
                overlap = assembled[:, -xf:] * fade_out + piece[:, :xf] * fade_in
                assembled = np.concatenate([assembled[:, :-xf], overlap, piece[:, xf:]], axis=1)
            else:
                assembled = np.concatenate([assembled, piece], axis=1)

    if assembled is None:
        assembled = y[:, : min(y.shape[1], int(target_dur * sr))].copy()

    target_samples = int(target_dur * sr)
    if assembled.shape[1] > target_samples:
        assembled = assembled[:, :target_samples]

    # Silence Drop: only apply in explicit 'surgery' mode (never mute vocal lyrics mid-sentence in continuous mode)
    drop_sec = music_plan.get("drop_sec")
    if is_surgery and silence_drop_enabled and drop_sec and drop_sec > 2.5 and drop_sec * sr < assembled.shape[1] - sr:
        drop_idx = int(drop_sec * sr)
        dip_len = int(0.55 * sr)
        dip_start = max(0, drop_idx - dip_len)
        ramp = int(0.08 * sr)
        env = np.ones(dip_len, dtype=np.float32)
        if dip_len > 2 * ramp:
            env[:ramp] = np.linspace(1.0, 0.06, ramp)
            env[ramp:-ramp] = 0.06
            env[-ramp:] = np.linspace(0.06, 1.0, ramp)
        assembled[:, dip_start : dip_start + len(env)] *= env[None, :]

    # Smooth customizable Intro Fade-In & Outro Fade-Out
    fade_in_sec = max(0.0, min(5.0, float(music_plan.get("fade_in_sec") if music_plan.get("fade_in_sec") is not None else 0.6)))
    fade_out_sec = max(0.0, min(6.0, float(music_plan.get("fade_out_sec") if music_plan.get("fade_out_sec") is not None else 1.6)))
    fade_in_len = min(int(fade_in_sec * sr), assembled.shape[1] // 4)
    if fade_in_len > 16:
        assembled[:, :fade_in_len] *= np.linspace(0.0, 1.0, fade_in_len)[None, :]
    fade_out_len = min(int(fade_out_sec * sr), assembled.shape[1] // 4)
    if fade_out_len > 16:
        assembled[:, -fade_out_len:] *= np.linspace(1.0, 0.0, fade_out_len)[None, :]

    out_wav.parent.mkdir(parents=True, exist_ok=True)
    sf.write(str(out_wav), assembled.T, sr, subtype="PCM_16")
    return out_wav


def _trim_to_zero_crossing(stereo: np.ndarray, sr: int) -> np.ndarray:
    search = min(int(0.02 * sr), stereo.shape[1] - 1)
    if search <= 2:
        return stereo
    mono = stereo[0, :search]
    crossings = np.where(np.diff(np.signbit(mono)))[0]
    if len(crossings) > 0:
        return stereo[:, int(crossings[0]) :]
    return stereo

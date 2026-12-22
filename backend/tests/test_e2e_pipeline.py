"""End-to-end automated verification of Travel AI Editor Phase 1."""
from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from fastapi.testclient import TestClient

from app.config import settings
from app import db
from app.main import app
from app.models import GenerateTimelineRequest
from app.services.editor_brain import generate_pro_timeline
from app.services.ffmpeg_utils import detect_hardware_encoder, probe_media, run_cmd
from app.services.ingest import compute_sha256, process_ingested_file
from app.services.lut_generator import LUT_CATALOG, ensure_all_luts_generated
from app.services.renderer import TRANSITION_CATALOG, render_timeline_video


def _make_synthetic_clip(out_mp4: Path, color: str, freq: int, dur: float = 4.0) -> None:
    res = run_cmd(
        [
            settings.ffmpeg_bin,
            "-y",
            "-f",
            "lavfi",
            "-i",
            f"testsrc2=size=1280x720:rate=30:duration={dur}",
            "-f",
            "lavfi",
            "-i",
            f"sine=frequency={freq}:sample_rate=48000:duration={dur}",
            "-vf",
            f"drawbox=x=20:y=20:w=220:h=80:color={color}@0.7:t=fill",
            "-c:v",
            "libx264",
            "-preset",
            "ultrafast",
            "-pix_fmt",
            "yuv420p",
            "-c:a",
            "aac",
            str(out_mp4),
        ],
        timeout=60,
    )
    assert res.returncode == 0, f"Synthetic clip failed: {res.stderr[-300:]}"


def _make_synthetic_music(out_wav: Path, dur: float = 20.0) -> None:
    res = run_cmd(
        [
            settings.ffmpeg_bin,
            "-y",
            "-f",
            "lavfi",
            "-i",
            f"sine=frequency=220:sample_rate=44100:duration={dur}",
            "-af",
            "tremolo=f=2:d=0.6",
            str(out_wav),
        ],
        timeout=60,
    )
    assert res.returncode == 0, f"Synthetic music failed: {res.stderr[-300:]}"


def run_e2e() -> None:
    print("=== 1. 初始化資料庫與 20 套 3D LUT ===")
    db.init_db()
    luts = ensure_all_luts_generated()
    assert len(luts) == 20 and len(LUT_CATALOG) == 20
    assert len(TRANSITION_CATALOG) == 20
    enc = detect_hardware_encoder()
    print(f"DATA_DIR: {settings.data_dir}")
    print(f"偵測編碼器: {enc['codec']} ({enc['mode']}) | 可用降級鏈: {enc['available_modes']}")

    print("=== 2. 建立測試專案與合成旅遊素材 ===")
    proj = db.create_project("E2E 京都測試專案", "warm_healing", "9:16", 12.0)
    tmp = settings.data_dir / "temp" / "e2e_inputs"
    tmp.mkdir(parents=True, exist_ok=True)

    clips_spec = [
        ("kyoto_temple.mp4", "red", 330),
        ("kyoto_coffee.mp4", "green", 440),
        ("kyoto_river.mp4", "blue", 550),
    ]
    for name, color, freq in clips_spec:
        p = tmp / name
        _make_synthetic_clip(p, color, freq, dur=4.5)
        asset = process_ingested_file(proj["id"], p, name, compute_sha256(p), "video")
        print(f"  入庫完成: {asset['original_name']} | 畫質分={asset['quality_score']}")

    music_p = tmp / "travel_bgm.wav"
    _make_synthetic_music(music_p, dur=18.0)
    m_asset = process_ingested_file(proj["id"], music_p, "travel_bgm.wav", compute_sha256(music_p), "music")
    print(f"  音樂入庫: {m_asset['original_name']} ({m_asset['duration_sec']}s)")

    selects = db.list_selects(proj["id"])
    assert len(selects) >= 3, "應產生至少 3 段四色精選片段"
    print(f"  四色精選片段總數: {len(selects)}")

    print("=== 3. 執行專業剪輯大腦 (Pro-Editor Brain) ===")
    req = GenerateTimelineRequest(
        core_emotion="warm_healing",
        aspect_ratio="9:16",
        target_duration_sec=11.0,
        hook_style="visual",
        opening_title="京都冬日散步",
        lut_id="kodak_portra_gold",
        lut_intensity=0.8,
        subtitle_mode="full",
        font_id="jason_handwriting",
        voiceover_enabled=False,  # 離線環境測試不依賴外部網路 TTS
        offline_privacy_mode=True,
    )
    tl = generate_pro_timeline(proj["id"], req)
    assert len(tl.clips) >= 2
    # Test locked clip preservation across regeneration
    tl.clips[0].locked = True
    locked_id = tl.clips[0].select_id
    db.save_timeline(proj["id"], tl.model_dump())
    tl2 = generate_pro_timeline(proj["id"], req)
    assert tl2.clips[0].select_id == locked_id and tl2.clips[0].locked is True
    print(f"  剪輯大腦成功: {len(tl2.clips)} 鏡頭 | locked 保護驗證通過 | BPM={tl2.music_plan.bpm}")

    print("=== 4. 執行 1080p 算圖（3D LUT + 轉場 + 五層混音 -14 LUFS + 安全區字幕 + 無字備份）===")
    tl2.clips[1].transition_in = "cross_dissolve"
    res = render_timeline_video(tl2, quality="preview_1080p", export_clean_feed=True)
    final_p = Path(res["final_path"])
    clean_p = Path(res["clean_path"])
    assert final_p.exists() and final_p.stat().st_size > 10000
    assert clean_p.exists() and clean_p.stat().st_size > 10000
    fmeta = probe_media(final_p)
    print(f"  成片驗證通過: {final_p.name} ({fmeta['width']}x{fmeta['height']}, {fmeta['duration_sec']}s)")
    print(f"  無字備份通過: {clean_p.name}")

    print("=== 5. 資安驗證：一次性 QR 配對、遠端攔截與短效憑證 ===")
    local_client = TestClient(app, client=("127.0.0.1", 50000))
    remote_client = TestClient(app, client=("100.64.0.5", 50000))

    # Remote device without token must be rejected (401) and cannot create QR pairing (403)
    assert remote_client.get("/api/system/info").status_code == 401
    assert remote_client.post("/api/system/pairing/create").status_code == 403

    # Localhost creates single-use QR pairing code
    pair_resp = local_client.post("/api/system/pairing/create")
    assert pair_resp.status_code == 200
    pair = pair_resp.json()
    assert "code" in pair and pair["qr_png_data_url"].startswith("data:image/png;base64,")

    # Remote phone exchanges one-time code for revocable Bearer token
    ex = remote_client.post("/api/system/pairing/exchange", json={"code": pair["code"], "device_name": "OPPO Find X8"})
    assert ex.status_code == 200
    token = ex.json()["token"]

    # Reuse of one-time code must fail!
    ex_again = remote_client.post("/api/system/pairing/exchange", json={"code": pair["code"], "device_name": "Attacker"})
    assert ex_again.status_code == 401

    # Remote phone with valid token works on protected endpoint
    info = remote_client.get("/api/system/info", headers={"Authorization": f"Bearer {token}"})
    assert info.status_code == 200

    # Revoke device token -> must immediately fail (401)
    dev_id = ex.json()["device_id"]
    rev = local_client.delete(f"/api/system/devices/{dev_id}")
    assert rev.status_code == 200
    info_after = remote_client.get("/api/system/info", headers={"Authorization": f"Bearer {token}"})
    assert info_after.status_code == 401
    print("  資安驗證全數通過（遠端未授權攔截、單次 QR 配對、重放攔截、即時撤銷憑證）！")
    print("=== E2E 全部通過！ ===")


if __name__ == "__main__":
    run_e2e()

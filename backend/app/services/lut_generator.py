from __future__ import annotations

from pathlib import Path
from typing import Dict, List
import numpy as np

from ..config import settings

# 20 curated travel/Reels color grading LUT styles across 4 families
LUT_CATALOG: List[Dict[str, str]] = [
    # 1. 日系／空氣感 (5)
    {"id": "japanese_airy", "name": "日系清新空氣", "category": "日系空氣", "desc": "柔和提亮、微青高光、通透日常感"},
    {"id": "kyoto_cyan_film", "name": "京都微青膠片", "category": "日系空氣", "desc": "低飽和青綠調、古都靜謐氛圍"},
    {"id": "hokkaido_snow", "name": "北海道冷調雪白", "category": "日系空氣", "desc": "乾淨冷白高光、清澈藍灰陰影"},
    {"id": "tokyo_street", "name": "東京街頭高對比", "category": "日系空氣", "desc": "俐落對比、都會藍青暗部"},
    {"id": "island_aqua", "name": "海島透明藍綠", "category": "日系空氣", "desc": "強化海洋蒂芬妮藍綠與陽光感"},
    # 2. 底片／復古 (5)
    {"id": "kodak_portra_gold", "name": "柯達 Portra 暖金", "category": "底片復古", "desc": "自然暖膚色、金色午後光澤"},
    {"id": "fuji_classic_chrome", "name": "富士 Classic Chrome", "category": "底片復古", "desc": "經典紀實低飽和、沉穩層次"},
    {"id": "retro_90s_brown", "name": "懷舊 90s 暖棕", "category": "底片復古", "desc": "溫暖焦糖棕調、微淡黑位復古感"},
    {"id": "old_town_amber", "name": "老城琥珀夕陽", "category": "底片復古", "desc": "濃厚黃昏琥珀橘、歐陸古城氛圍"},
    {"id": "bw_documentary", "name": "黑白紀實高反差", "category": "底片復古", "desc": "經典銀鹽黑白、強烈光影張力"},
    # 3. 電影感 (5)
    {"id": "cinematic_teal_orange", "name": "經典青橙電影", "category": "電影質感", "desc": "陰影微青、高光暖橙的好萊塢大片感"},
    {"id": "nordic_wilderness", "name": "北歐荒野冷冽", "category": "電影質感", "desc": "冷峻深藍灰與墨綠、孤獨史詩感"},
    {"id": "morocco_warm_sand", "name": "摩洛哥沙漠暖砂", "category": "電影質感", "desc": "大地陶土暖砂色、乾燥異國風情"},
    {"id": "cyber_neon_night", "name": "賽博霓虹夜景", "category": "電影質感", "desc": "強化紫紅與青藍霓虹、都會夜遊"},
    {"id": "epic_moody_dark", "name": "低飽和史詩暗調", "category": "電影質感", "desc": "壓低高光、沉鬱深邃的電影氛圍"},
    # 4. 美食／探店 (5)
    {"id": "cafe_warm_roast", "name": "咖啡館暖烘焙", "category": "美食探店", "desc": "焦糖木質暖調、提升咖啡與甜點食慾"},
    {"id": "dessert_cream_soft", "name": "甜點奶油柔光", "category": "美食探店", "desc": "粉嫩奶油柔和曲線、可愛探店風格"},
    {"id": "night_market_vivid", "name": "夜市霓虹鮮活", "category": "美食探店", "desc": "高活力暖色與清晰暗部、台灣夜市感"},
    {"id": "natural_true_color", "name": "自然真實還原", "category": "美食探店", "desc": "忠實還原現場色彩、僅微調通透度"},
    {"id": "clean_bright_white", "name": "通透白平衡提亮", "category": "美食探店", "desc": "明亮乾淨白平衡、萬用日常 Vlog"},
]


def _apply_grade(rgb: np.ndarray, lut_id: str) -> np.ndarray:
    """Apply smooth color math to [N, 3] RGB array in [0, 1] with gentle skin-safe rolloff."""
    r, g, b = rgb[:, 0].copy(), rgb[:, 1].copy(), rgb[:, 2].copy()
    luma = 0.2126 * r + 0.7152 * g + 0.0722 * b

    def s_curve(x: np.ndarray, strength: float) -> np.ndarray:
        return np.clip(x + strength * (x - 0.5) * x * (1.0 - x) * 4.0, 0.0, 1.0)

    def sat(rr: np.ndarray, gg: np.ndarray, bb: np.ndarray, factor: float):
        lum = 0.2126 * rr + 0.7152 * gg + 0.0722 * bb
        return (
            np.clip(lum + (rr - lum) * factor, 0.0, 1.0),
            np.clip(lum + (gg - lum) * factor, 0.0, 1.0),
            np.clip(lum + (bb - lum) * factor, 0.0, 1.0),
        )

    if lut_id == "japanese_airy":
        r = np.clip(r * 0.96 + 0.04, 0, 1)
        g = np.clip(g * 0.98 + 0.045, 0, 1)
        b = np.clip(b * 1.02 + 0.055, 0, 1)
        r, g, b = sat(r, g, b, 0.90)
    elif lut_id == "kyoto_cyan_film":
        r = s_curve(r * 0.94 + 0.02, 0.15)
        g = s_curve(g * 1.01 + 0.02, 0.15)
        b = s_curve(b * 1.04 + 0.03, 0.12)
        r, g, b = sat(r, g, b, 0.82)
    elif lut_id == "hokkaido_snow":
        r = np.clip(r * 0.95 + 0.03, 0, 1)
        g = np.clip(g * 0.99 + 0.035, 0, 1)
        b = np.clip(b * 1.06 + 0.04, 0, 1)
        r, g, b = sat(r, g, b, 0.88)
    elif lut_id == "tokyo_street":
        r, g, b = s_curve(r, 0.42), s_curve(g, 0.42), s_curve(b * 1.05, 0.38)
        r, g, b = sat(r, g, b, 0.92)
    elif lut_id == "island_aqua":
        r = s_curve(r * 1.02, 0.18)
        g = s_curve(g * 1.05, 0.18)
        b = s_curve(b * 1.08, 0.15)
        r, g, b = sat(r, g, b, 1.18)
    elif lut_id == "kodak_portra_gold":
        r = s_curve(r * 1.05 + 0.02, 0.16)
        g = s_curve(g * 1.01 + 0.015, 0.16)
        b = s_curve(b * 0.92 + 0.02, 0.14)
        r, g, b = sat(r, g, b, 1.04)
    elif lut_id == "fuji_classic_chrome":
        r, g, b = s_curve(r * 0.98 + 0.01, 0.28), s_curve(g * 0.99 + 0.015, 0.28), s_curve(b * 0.96 + 0.02, 0.25)
        r, g, b = sat(r, g, b, 0.78)
    elif lut_id == "retro_90s_brown":
        r = np.clip(r * 1.04 + 0.045, 0, 1)
        g = np.clip(g * 0.97 + 0.035, 0, 1)
        b = np.clip(b * 0.85 + 0.04, 0, 1)
        r, g, b = sat(r, g, b, 0.84)
    elif lut_id == "old_town_amber":
        r = s_curve(r * 1.08 + 0.02, 0.22)
        g = s_curve(g * 0.99 + 0.01, 0.22)
        b = s_curve(b * 0.84 + 0.01, 0.20)
        r, g, b = sat(r, g, b, 1.08)
    elif lut_id == "bw_documentary":
        bw = s_curve(luma, 0.45)
        r, g, b = bw, bw, bw
    elif lut_id == "cinematic_teal_orange":
        # Push shadows toward teal, highlights toward warm orange
        shadow = np.clip(1.0 - luma * 1.6, 0.0, 1.0)
        high = np.clip((luma - 0.35) * 1.5, 0.0, 1.0)
        r = s_curve(np.clip(r - 0.06 * shadow + 0.08 * high, 0, 1), 0.30)
        g = s_curve(np.clip(g + 0.02 * shadow + 0.02 * high, 0, 1), 0.28)
        b = s_curve(np.clip(b + 0.09 * shadow - 0.07 * high, 0, 1), 0.30)
        r, g, b = sat(r, g, b, 1.06)
    elif lut_id == "nordic_wilderness":
        r = s_curve(r * 0.90 + 0.01, 0.30)
        g = s_curve(g * 0.98 + 0.015, 0.28)
        b = s_curve(b * 1.07 + 0.025, 0.28)
        r, g, b = sat(r, g, b, 0.72)
    elif lut_id == "morocco_warm_sand":
        r = s_curve(r * 1.07 + 0.02, 0.22)
        g = s_curve(g * 1.00 + 0.01, 0.20)
        b = s_curve(b * 0.86 + 0.01, 0.20)
        r, g, b = sat(r, g, b, 0.95)
    elif lut_id == "cyber_neon_night":
        shadow = np.clip(1.0 - luma * 1.5, 0.0, 1.0)
        r = s_curve(np.clip(r + 0.06 * luma, 0, 1), 0.38)
        g = s_curve(np.clip(g * 0.93 + 0.03 * shadow, 0, 1), 0.36)
        b = s_curve(np.clip(b + 0.10 * shadow + 0.05 * luma, 0, 1), 0.38)
        r, g, b = sat(r, g, b, 1.24)
    elif lut_id == "epic_moody_dark":
        r = s_curve(np.clip(r * 0.88, 0, 1), 0.35)
        g = s_curve(np.clip(g * 0.90, 0, 1), 0.35)
        b = s_curve(np.clip(b * 0.94 + 0.01, 0, 1), 0.35)
        r, g, b = sat(r, g, b, 0.70)
    elif lut_id == "cafe_warm_roast":
        r = s_curve(r * 1.06 + 0.025, 0.18)
        g = s_curve(g * 1.00 + 0.015, 0.18)
        b = s_curve(b * 0.88 + 0.015, 0.16)
        r, g, b = sat(r, g, b, 1.05)
    elif lut_id == "dessert_cream_soft":
        r = np.clip(r * 1.03 + 0.045, 0, 1)
        g = np.clip(g * 1.01 + 0.04, 0, 1)
        b = np.clip(b * 0.98 + 0.045, 0, 1)
        r, g, b = sat(r, g, b, 0.94)
    elif lut_id == "night_market_vivid":
        r = s_curve(r * 1.07 + 0.015, 0.25)
        g = s_curve(g * 1.02 + 0.01, 0.25)
        b = s_curve(b * 0.98 + 0.01, 0.25)
        r, g, b = sat(r, g, b, 1.22)
    elif lut_id == "natural_true_color":
        r, g, b = s_curve(r, 0.10), s_curve(g, 0.10), s_curve(b, 0.10)
        r, g, b = sat(r, g, b, 1.03)
    elif lut_id == "clean_bright_white":
        r = np.clip(r * 1.03 + 0.025, 0, 1)
        g = np.clip(g * 1.03 + 0.025, 0, 1)
        b = np.clip(b * 1.03 + 0.025, 0, 1)
        r, g, b = sat(r, g, b, 1.02)

    return np.stack([np.clip(r, 0.0, 1.0), np.clip(g, 0.0, 1.0), np.clip(b, 0.0, 1.0)], axis=1)


def ensure_all_luts_generated(size: int = 17) -> Dict[str, Path]:
    """Generate all 20 standard .cube 3D LUT files into DATA_DIR/luts if missing."""
    lut_dir = settings.data_dir / "luts"
    lut_dir.mkdir(parents=True, exist_ok=True)
    paths: Dict[str, Path] = {}

    grid = np.linspace(0.0, 1.0, size)
    # .cube order: R fastest, then G, then B
    bb, gg, rr = np.meshgrid(grid, grid, grid, indexing="ij")
    base_rgb = np.stack([rr.ravel(), gg.ravel(), bb.ravel()], axis=1)

    for entry in LUT_CATALOG:
        lut_id = entry["id"]
        out_file = lut_dir / f"{lut_id}.cube"
        paths[lut_id] = out_file
        if out_file.exists():
            continue
        graded = _apply_grade(base_rgb, lut_id)
        lines = [
            f'TITLE "{entry["name"]}"',
            f"LUT_3D_SIZE {size}",
            "DOMAIN_MIN 0.0 0.0 0.0",
            "DOMAIN_MAX 1.0 1.0 1.0",
        ]
        for row in graded:
            lines.append(f"{row[0]:.6f} {row[1]:.6f} {row[2]:.6f}")
        out_file.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return paths


def get_lut_path(lut_id: str) -> Path:
    paths = ensure_all_luts_generated()
    return paths.get(lut_id, paths["natural_true_color"])

from __future__ import annotations

import asyncio
from pathlib import Path
from typing import Dict, List, Optional

import httpx

from ..config import settings
from ..models import TimelineDocument

# Portable bundled fonts live INSIDE the project folder so migrating to another PC NEVER loses them!
PORTABLE_FONTS_DIR = settings.project_root / "backend" / "assets" / "fonts"
PORTABLE_FONTS_DIR.mkdir(parents=True, exist_ok=True)

# 20 curated Reels / Travel / Food open-source fonts across 4 categories (100% free & portable)
FONT_CATALOG: List[Dict[str, str]] = [
    # 1. 手寫文青 (5)
    {
        "id": "jason_handwriting",
        "name": "清松手寫體（文青旅遊手寫）",
        "category": "手寫文青",
        "family": "JasonHandwriting1",
        "file": "JasonHandwriting1-Regular.ttf",
        "url": "https://raw.githubusercontent.com/jasonhandwriting/JasonHandwriting/master/JasonHandwriting1.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "自然溫暖台灣繁體手寫筆觸，治癒系旅遊與探店 Reels 首選",
    },
    {
        "id": "chenyuluoyan",
        "name": "辰宇落雁體（日系鋼筆手寫）",
        "category": "手寫文青",
        "family": "ChenYuluoyan-Thin",
        "file": "ChenYuluoyan-Thin-Monospaced.ttf",
        "url": "https://raw.githubusercontent.com/Chenyu-otf/chenyuluoyan_thin/main/ChenYuluoyan-Thin-Monospaced.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "纖細優雅手寫感，電影回憶與文青散步氛圍首選",
    },
    {
        "id": "lxgw_wenkai",
        "name": "霞鶩文楷 TC（溫潤書卷楷體）",
        "category": "手寫文青",
        "family": "LXGW WenKai TC",
        "file": "LXGWWenKaiTC-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/lxgwwenkaitc/LXGWWenKaiTC-Regular.ttf",
        "fallback": "DFKai-SB",
        "desc": "結合楷體與手寫溫度的超高人氣繁體開源字型",
    },
    {
        "id": "klee_one",
        "name": "Klee One（日系清新手寫體）",
        "category": "手寫文青",
        "family": "Klee One",
        "file": "KleeOne-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/kleeone/KleeOne-Regular.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "日系手帳與京都散步 Vlog 最受歡迎的清新手寫字",
    },
    {
        "id": "chocolate_classical",
        "name": "朱古力古典黑（文藝復古感）",
        "category": "手寫文青",
        "family": "Chocolate Classical Sans",
        "file": "ChocolateClassicalSans-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/chocolateclassicalsans/ChocolateClassicalSans-Regular.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "帶有人文復古氣息的台灣繁體黑體，文青咖啡廳絕配",
    },
    # 2. 電影襯線 (5)
    {
        "id": "noto_serif_tc",
        "name": "思源宋體 TC（質感電影襯線）",
        "category": "電影襯線",
        "family": "Noto Serif TC",
        "file": "NotoSerifTC-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/notoseriftc/NotoSerifTC%5Bwght%5D.ttf",
        "fallback": "PMingLiU",
        "desc": "高級雜誌與電影大片襯線字體，風景與古都巡禮必備",
    },
    {
        "id": "shippori_mincho",
        "name": "Shippori Mincho（京都古都明朝）",
        "category": "電影襯線",
        "family": "Shippori Mincho",
        "file": "ShipporiMincho-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/shipporimincho/ShipporiMincho-Regular.ttf",
        "fallback": "PMingLiU",
        "desc": "優雅日系明朝體，日本旅遊與神社古寺氛圍感滿分",
    },
    {
        "id": "dfkai_sb",
        "name": "標楷體（經典古寺書法感）",
        "category": "電影襯線",
        "family": "DFKai-SB",
        "file": "",
        "url": "",
        "fallback": "DFKai-SB",
        "desc": "經典繁體楷書韻味，免下載即用",
    },
    {
        "id": "cormorant_garamond",
        "name": "Cormorant Garamond（法式電影英標）",
        "category": "電影襯線",
        "family": "Cormorant Garamond",
        "file": "CormorantGaramond-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/cormorantgaramond/CormorantGaramond%5Bwght%5D.ttf",
        "fallback": "Georgia",
        "desc": "高雅法式襯線英文字體，歐洲旅行與片頭英文標題首選",
    },
    {
        "id": "playfair_display",
        "name": "Playfair Display（時尚雜誌英標）",
        "category": "電影襯線",
        "family": "Playfair Display",
        "file": "PlayfairDisplay-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/playfairdisplay/PlayfairDisplay%5Bwght%5D.ttf",
        "fallback": "Georgia",
        "desc": "時尚雜誌封面風襯線字，質感探店片頭最常用",
    },
    # 3. 探店黑圓 (5)
    {
        "id": "jf_openhuninn",
        "name": "粉圓體（台灣人氣探店圓體）",
        "category": "探店黑圓",
        "family": "jf-openhuninn-2.0",
        "file": "jf-openhuninn-2.0.ttf",
        "url": "https://raw.githubusercontent.com/justfont/open-huninn-font/master/font/jf-openhuninn-2.0.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "台灣人氣開源圓體，美食探店與甜點店高可讀性必備",
    },
    {
        "id": "noto_sans_tc",
        "name": "思源黑體 TC（零缺字萬用黑體）",
        "category": "探店黑圓",
        "family": "Noto Sans TC",
        "file": "NotoSansTC-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/notosanstc/NotoSansTC%5Bwght%5D.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "繁體支援最完整、任何螢幕都清晰好讀",
    },
    {
        "id": "zen_maru_gothic",
        "name": "Zen Maru Gothic（日系柔圓體）",
        "category": "探店黑圓",
        "family": "Zen Maru Gothic",
        "file": "ZenMaruGothic-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/zenmarugothic/ZenMaruGothic-Regular.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "日系可愛柔和圓體，咖啡館與日常紀錄超搭",
    },
    {
        "id": "m_plus_rounded",
        "name": "M PLUS Rounded（活潑甜點圓體）",
        "category": "探店黑圓",
        "family": "M PLUS Rounded 1c",
        "file": "MPLUSRounded1c-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/mplusrounded1c/MPLUSRounded1c-Regular.ttf",
        "fallback": "Microsoft JhengHei",
        "desc": "俏皮可愛圓潤筆畫，美食與朋友出遊 Reels 愛用",
    },
    {
        "id": "taipei_sans_tc",
        "name": "台北黑體 / 微軟正黑（俐落攻略）",
        "category": "探店黑圓",
        "family": "Microsoft JhengHei",
        "file": "",
        "url": "",
        "fallback": "Microsoft JhengHei",
        "desc": "俐落現代無襯線，資訊攻略與地點標記最清晰",
    },
    # 4. 旅遊英數／潮流 (5)
    {
        "id": "montserrat",
        "name": "Montserrat（極簡幾何旅遊英標）",
        "category": "旅遊英數",
        "family": "Montserrat",
        "file": "Montserrat-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/montserrat/Montserrat%5Bwght%5D.ttf",
        "fallback": "Segoe UI",
        "desc": "現代極簡無襯線，適合「DAY 01 · OSAKA」地標卡",
    },
    {
        "id": "caveat",
        "name": "Caveat（隨性英文手寫日記）",
        "category": "旅遊英數",
        "family": "Caveat",
        "file": "Caveat-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/caveat/Caveat%5Bwght%5D.ttf",
        "fallback": "Segoe Script",
        "desc": "自然隨性英文手寫筆觸，質感 Vlog 英文點綴",
    },
    {
        "id": "bebas_neue",
        "name": "Bebas Neue（高衝擊海報粗體）",
        "category": "旅遊英數",
        "family": "Bebas Neue",
        "file": "BebasNeue-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/bebasneue/BebasNeue-Regular.ttf",
        "fallback": "Impact",
        "desc": "高張力大片標題字，壯麗風景與快剪 Reels 必用",
    },
    {
        "id": "cinzel",
        "name": "Cinzel（史詩古堡羅馬體）",
        "category": "旅遊英數",
        "family": "Cinzel",
        "file": "Cinzel-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/cinzel/Cinzel%5Bwght%5D.ttf",
        "fallback": "Georgia",
        "desc": "電影史詩標題感，古蹟、教堂與山景大片絕配",
    },
    {
        "id": "pacifico",
        "name": "Pacifico（海島度假復古手寫）",
        "category": "旅遊英數",
        "family": "Pacifico",
        "file": "Pacifico-Regular.ttf",
        "url": "https://raw.githubusercontent.com/google/fonts/main/ofl/pacifico/Pacifico-Regular.ttf",
        "fallback": "Segoe Script",
        "desc": "輕鬆度假感復古英文手寫，海島與夏日旅行必備",
    },
]

VOICE_CATALOG: List[Dict[str, str]] = [
    {"id": "zh-TW-HsiaoChenNeural", "name": "曉臻（台灣女聲・溫暖自然）"},
    {"id": "zh-TW-YunJheNeural", "name": "雲哲（台灣男聲・沉穩電影感）"},
    {"id": "zh-TW-HsiaoYuNeural", "name": "曉雨（台灣女聲・輕快探店）"},
]


def get_fonts_dir() -> Path:
    PORTABLE_FONTS_DIR.mkdir(parents=True, exist_ok=True)
    return PORTABLE_FONTS_DIR


def get_font_catalog_with_status() -> List[Dict[str, object]]:
    fdir = get_fonts_dir()
    out = []
    for entry in FONT_CATALOG:
        fname = entry.get("file") or ""
        installed = (not fname) or (fdir / fname).exists() or (settings.data_dir / "fonts" / fname).exists()
        out.append({**entry, "installed": installed})
    return out


def download_portable_fonts() -> Dict[str, object]:
    """Download open-source Reels fonts directly into backend/assets/fonts/ so migrating PCs keeps all fonts!"""
    fdir = get_fonts_dir()
    downloaded: List[str] = []
    skipped: List[str] = []
    failed: List[str] = []

    with httpx.Client(follow_redirects=True, timeout=30.0) as client:
        for entry in FONT_CATALOG:
            fname = entry.get("file") or ""
            url = entry.get("url") or ""
            if not fname or not url:
                skipped.append(entry["id"])
                continue
            target = fdir / fname
            if target.exists() and target.stat().st_size > 10000:
                skipped.append(entry["id"])
                continue
            try:
                resp = client.get(url)
                if resp.status_code == 200 and len(resp.content) > 10000:
                    target.write_bytes(resp.content)
                    downloaded.append(entry["id"])
                else:
                    failed.append(entry["id"])
            except Exception:
                failed.append(entry["id"])

    return {
        "fonts_dir": str(fdir),
        "downloaded_count": len(downloaded),
        "skipped_count": len(skipped),
        "failed_count": len(failed),
        "downloaded": downloaded,
        "failed": failed,
    }


def _format_ass_time(sec: float) -> str:
    sec = max(0.0, sec)
    h = int(sec // 3600)
    m = int((sec % 3600) // 60)
    s = int(sec % 60)
    cs = int(round((sec - int(sec)) * 100))
    if cs >= 100:
        cs = 99
    return f"{h}:{m:02d}:{s:02d}.{cs:02d}"


def _resolve_font_name(font_id: str) -> str:
    """Use bundled portable font if present, else safe Windows TC fallback (prevents tofu □)."""
    entry = next((f for f in FONT_CATALOG if f["id"] == font_id), FONT_CATALOG[0])
    fname = entry.get("file") or ""
    if not fname:
        return entry["family"]
    if (get_fonts_dir() / fname).exists() or (settings.data_dir / "fonts" / fname).exists():
        return entry["family"]
    return entry["fallback"]


def _hex_to_ass_color(hex_color: str, alpha: str = "00") -> str:
    """Convert #RRGGBB hex string to ASS &HAABBGGRR format."""
    c = (hex_color or "#FFFFFF").strip().lstrip("#")
    if len(c) == 3:
        c = "".join(ch * 2 for ch in c)
    if len(c) != 6:
        return f"&H{alpha}FFFFFF"
    try:
        r, g, b = c[0:2], c[2:4], c[4:6]
        int(c, 16)
        return f"&H{alpha}{b.upper()}{g.upper()}{r.upper()}"
    except ValueError:
        return f"&H{alpha}FFFFFF"


def generate_ass_subtitles(
    timeline: TimelineDocument,
    out_ass: Path,
    width: int,
    height: int,
) -> Optional[Path]:
    """
    Generate Safe-Zone compliant ASS subtitles + Multi-Layer Persistent Reels Text Overlays:
    - Regular clip/voiceover subtitles with X (10%..90%) & Y (5%..85% from bottom) + scale (0.6x..1.8x)
    - Unlimited independent TextOverlayLayers (大標/副標/小標/內文) with per-layer font, size, color,
      background style, X/Y percentage coordinates, alignment, multi-line text, and full_video/opening/custom timing.
    """
    active_overlays = [ov for ov in (timeline.text_overlays or []) if ov.enabled and ov.text.strip()]
    if timeline.subtitle_mode == "off" and not active_overlays:
        return None

    font_name = _resolve_font_name(timeline.font_id)
    is_vertical = height >= width
    scale = max(0.6, min(1.8, float(timeline.subtitle_scale or 1.0)))
    pos_x_pct = max(10.0, min(90.0, float(getattr(timeline, "subtitle_pos_x_pct", 50.0) or 50.0)))
    pos_y_pct = max(5.0, min(85.0, float(timeline.subtitle_pos_y_pct or 26.0)))

    title_size = int(height * (0.036 if is_vertical else 0.055) * scale)
    body_size = int(height * (0.026 if is_vertical else 0.040) * scale)

    # Exact pixel coordinates for regular subtitles (anchor bottom-center \an2)
    sub_x = int(width * (pos_x_pct / 100.0))
    sub_y = int(height * (1.0 - pos_y_pct / 100.0))
    margin_b = int(height * (pos_y_pct / 100.0))
    margin_r = int(width * (0.16 if is_vertical else 0.08))
    margin_l = int(width * 0.08)
    margin_t = int(height * (0.12 if is_vertical else 0.08))

    style_lines: List[str] = [
        f"Style: OpeningTitle,{font_name},{title_size},&H00FFFFFF,&H00FFFFFF,&H88000000,&H55000000,1,0,0,0,100,100,2,0,1,1.6,2.2,5,{margin_l},{margin_r},{margin_t},1",
        f"Style: LocationTag,{font_name},{int(body_size * 0.90)},&H00F2F2F2,&H00FFFFFF,&H99000000,&H44000000,0,0,0,0,100,100,1.5,0,1,1.2,1.6,7,{margin_l},{margin_r},{margin_t},1",
        f"Style: BodySub,{font_name},{body_size},&H00FFFFFF,&H00FFFFFF,&H99000000,&H55000000,0,0,0,0,100,100,1,0,1,1.4,1.8,2,{margin_l},{margin_r},{margin_b},1",
    ]

    # Build a dedicated ASS Style for each active TextOverlayLayer
    role_base_ratio = {
        "title": 0.042 if is_vertical else 0.064,
        "subtitle": 0.024 if is_vertical else 0.038,
        "tag": 0.019 if is_vertical else 0.030,
        "body": 0.023 if is_vertical else 0.035,
    }
    align_map = {"left": 4, "center": 5, "right": 6}

    for idx, ov in enumerate(active_overlays):
        ov_font = _resolve_font_name(ov.font_id)
        base_r = role_base_ratio.get(ov.role, 0.026)
        ov_size = max(14, int(height * base_r * (float(ov.font_size_pct or 100.0) / 100.0)))
        primary_col = _hex_to_ass_color(ov.color, "00")
        bold_flag = 1 if (ov.bold or ov.role == "title") else 0
        spacing = round(float(ov.letter_spacing or 0.0), 1)
        an = align_map.get(ov.align, 5)

        if ov.bg_style == "pill_dark":
            b_style, out_w, shad_w, out_col, back_col = 3, 10.0, 0.0, "&H66000000", "&H66000000"
        elif ov.bg_style == "pill_light":
            b_style, out_w, shad_w, out_col, back_col = 3, 10.0, 0.0, "&H28FFFFFF", "&H28FFFFFF"
        elif ov.bg_style == "outline":
            b_style, out_w, shad_w, out_col, back_col = 1, 2.4, 1.0, "&H22000000", "&H55000000"
        elif ov.bg_style == "none":
            b_style, out_w, shad_w, out_col, back_col = 1, 0.0, 0.0, "&HFF000000", "&HFF000000"
        else:  # shadow (default cinema clean look)
            b_style, out_w, shad_w, out_col, back_col = 1, 1.2, 2.2, "&H88000000", "&H55000000"

        style_lines.append(
            f"Style: Overlay{idx},{ov_font},{ov_size},{primary_col},&H00FFFFFF,{out_col},{back_col},"
            f"{bold_flag},0,0,0,100,100,{spacing},0,{b_style},{out_w},{shad_w},{an},20,20,20,1"
        )

    header = f"""[Script Info]
ScriptType: v4.00+
PlayResX: {width}
PlayResY: {height}
WrapStyle: 2
ScaledBorderAndShadow: yes

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
{chr(10).join(style_lines)}

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
"""
    events: List[str] = []

    cursor = 0.0
    for clip in timeline.clips:
        dur = clip.duration_sec / max(0.5, float(clip.speed or 1.0))
        if timeline.subtitle_mode != "off":
            if clip.location_title.strip():
                loc = _escape_ass(clip.location_title.strip())
                events.append(
                    f"Dialogue: 1,{_format_ass_time(cursor + 0.2)},{_format_ass_time(cursor + min(dur, 3.0))},"
                    f"LocationTag,,0,0,0,,{{\\fad(220,220)}}📍 {loc}"
                )
            if timeline.subtitle_mode == "full" and clip.subtitle_text.strip():
                sub = _wrap_tc_lines(clip.subtitle_text.strip(), max_chars=12 if is_vertical else 22)
                events.append(
                    f"Dialogue: 1,{_format_ass_time(cursor + 0.15)},{_format_ass_time(cursor + max(0.8, dur - 0.15))},"
                    f"BodySub,,0,0,0,,{{\\an2\\pos({sub_x},{sub_y})\\fad(180,180)}}{_escape_ass(sub)}"
                )
        cursor += dur

    total_dur = max(3.5, cursor)

    if timeline.subtitle_mode != "off" and timeline.opening_title.strip():
        t_text = _escape_ass(timeline.opening_title.strip())
        events.append(
            f"Dialogue: 2,{_format_ass_time(0.4)},{_format_ass_time(min(total_dur, 3.0))},OpeningTitle,,0,0,0,,{{\\fad(300,350)}}{t_text}"
        )

    if timeline.subtitle_mode == "full" and not any(c.subtitle_text.strip() for c in timeline.clips):
        script = timeline.voiceover_script.strip()
        if script and total_dur > 3.5:
            sentences = [s.strip() for s in script.replace("。", "。\n").replace("，", "，\n").splitlines() if s.strip()]
            if sentences:
                usable_span = max(3.0, total_dur - 4.0)
                step = usable_span / len(sentences)
                t = 1.2
                for sent in sentences:
                    wrapped = _wrap_tc_lines(sent.rstrip("，。"), max_chars=12 if is_vertical else 22)
                    events.append(
                        f"Dialogue: 1,{_format_ass_time(t)},{_format_ass_time(min(total_dur - 1.5, t + step * 0.9))},"
                        f"BodySub,,0,0,0,,{{\\an2\\pos({sub_x},{sub_y})\\fad(180,180)}}{_escape_ass(wrapped)}"
                    )
                    t += step

    # Emit Multi-Layer Persistent / Timed Reels Text Overlays (supports \n multi-line!)
    for idx, ov in enumerate(active_overlays):
        px = int(width * (max(5.0, min(95.0, float(ov.pos_x_pct))) / 100.0))
        py = int(height * (max(5.0, min(95.0, float(ov.pos_y_pct))) / 100.0))
        an = align_map.get(ov.align, 5)

        if ov.scope == "opening":
            s_t, e_t = 0.25, min(total_dur - 0.1, 3.8)
        elif ov.scope == "custom":
            s_t = max(0.0, min(total_dur - 0.2, float(ov.start_sec or 0.0)))
            e_t = max(s_t + 0.4, min(total_dur, float(ov.end_sec or total_dur)))
        else:  # full_video
            s_t, e_t = 0.2, max(1.0, total_dur - 0.2)

        lines = [_escape_ass(ln) for ln in ov.text.replace("\r\n", "\n").split("\n")]
        ass_text = "\\N".join(lines)
        events.append(
            f"Dialogue: {10 + idx},{_format_ass_time(s_t)},{_format_ass_time(e_t)},"
            f"Overlay{idx},,0,0,0,,{{\\an{an}\\pos({px},{py})\\fad(250,250)}}{ass_text}"
        )

    out_ass.parent.mkdir(parents=True, exist_ok=True)
    out_ass.write_text(header + "\n".join(events) + "\n", encoding="utf-8-sig")
    return out_ass


def _wrap_tc_lines(text: str, max_chars: int = 12) -> str:
    if len(text) <= max_chars:
        return text
    lines = [text[i : i + max_chars] for i in range(0, len(text), max_chars)]
    return "\\N".join(lines[:2])


def _escape_ass(text: str) -> str:
    return text.replace("{", "(").replace("}", ")")


async def synthesize_voiceover_edge_tts(script: str, voice: str, out_mp3: Path) -> Optional[Path]:
    if not script.strip():
        return None
    try:
        import edge_tts

        out_mp3.parent.mkdir(parents=True, exist_ok=True)
        comm = edge_tts.Communicate(script.strip(), voice=voice, rate="-4%")
        await comm.save(str(out_mp3))
        return out_mp3 if out_mp3.exists() and out_mp3.stat().st_size > 1000 else None
    except Exception:
        return None


def synthesize_voiceover_sync(script: str, voice: str, out_mp3: Path) -> Optional[Path]:
    try:
        return asyncio.run(synthesize_voiceover_edge_tts(script, voice, out_mp3))
    except RuntimeError:
        loop = asyncio.new_event_loop()
        try:
            return loop.run_until_complete(synthesize_voiceover_edge_tts(script, voice, out_mp3))
        finally:
            loop.close()

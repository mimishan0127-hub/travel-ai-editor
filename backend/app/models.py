from __future__ import annotations

from typing import List, Literal, Optional
from pydantic import BaseModel, Field

CoreEmotion = Literal[
    "warm_healing",      # 巷弄探店・溫暖治癒
    "epic_wilderness",   # 壯麗荒野・史詩震撼
    "fast_explore",      # 高密度探索・動感旅遊
    "cinematic_memory",  # 電影感・緩慢餘韻
    "nostalgic_film",    # 復古底片・懷舊散步
    "joyful_upbeat",     # 輕快愉悅・陽光活力
    "serene_zen",        # 靜謐禪意・古寺漫遊
]

ContentTheme = Literal[
    "travel_vlog",       # 旅遊 Vlog
    "food_explore",      # 美食探店
    "attraction_guide",  # 景點介紹
    "event_record",      # 活動紀錄
    "friends_hangout",   # 朋友互動
]

AspectRatio = Literal["9:16", "16:9"]
HookStyle = Literal["chronological", "visual", "story", "asmr", "establishing_wide", "montage_teaser"]
PacingDensity = Literal["ultra_slow", "relaxed", "balanced", "dynamic", "music_driven"]
SubtitleMode = Literal["off", "titles_only", "full"]
ColorTag = Literal["red", "blue", "green", "yellow"]
TextRole = Literal["title", "subtitle", "tag", "body"]
TextBgStyle = Literal["shadow", "outline", "pill_dark", "pill_light", "none"]
TextAlign = Literal["left", "center", "right"]
TextScope = Literal["full_video", "opening", "custom"]


class TextOverlayLayer(BaseModel):
    """獨立多層級 Reels 字卡圖層（大標／副標／小標／多行內文），以百分比座標儲存，換電腦與解析度絕不跑版。"""
    id: str
    role: TextRole = "title"
    text: str = ""
    font_id: str = "noto_serif_tc"
    font_size_pct: float = Field(default=100.0, ge=40.0, le=240.0)
    color: str = "#FFFFFF"
    bg_style: TextBgStyle = "shadow"
    pos_x_pct: float = Field(default=50.0, ge=5.0, le=95.0)
    pos_y_pct: float = Field(default=18.0, ge=5.0, le=95.0)
    align: TextAlign = "center"
    scope: TextScope = "full_video"
    start_sec: float = Field(default=0.0, ge=0.0)
    end_sec: float = Field(default=999.0, ge=0.1)
    bold: bool = False
    letter_spacing: float = Field(default=2.0, ge=0.0, le=20.0)
    enabled: bool = True


class TimelineClip(BaseModel):
    clip_id: str
    select_id: str
    asset_id: str
    original_name: str = ""
    color_tag: ColorTag = "blue"
    shot_scale: str = "medium"
    in_sec: float = Field(ge=0.0)
    out_sec: float = Field(gt=0.0)
    duration_sec: float = Field(gt=0.0)
    speed: float = Field(default=1.0, ge=0.5, le=2.5)
    speed_ramp: str = "none"
    exposure: float = Field(default=0.0, ge=-0.6, le=0.6)
    contrast: float = Field(default=0.0, ge=-0.5, le=0.5)
    warmth: float = Field(default=0.0, ge=-0.5, le=0.5)
    crop_zoom: float = Field(default=1.0, ge=1.0, le=2.2)
    crop_pan_x: float = Field(default=0.0, ge=-0.45, le=0.45)
    crop_pan_y: float = Field(default=0.0, ge=-0.45, le=0.45)
    transition_in: str = "hard_cut"
    transition_duration: float = Field(default=0.35, ge=0.0, le=1.5)
    j_cut_sec: float = Field(default=0.0, ge=0.0, le=1.2)
    l_cut_sec: float = Field(default=0.0, ge=0.0, le=1.2)
    keep_original_audio: bool = True
    original_audio_gain: float = Field(default=0.35, ge=0.0, le=1.5)
    subtitle_text: str = ""
    location_title: str = ""
    is_breathing_shot: bool = False
    is_hook: bool = False
    roll_type: Literal["A", "B"] = "B"
    cluster_id: int = 0
    ends_with_settle: bool = False
    source_duration_sec: float = 0.0
    locked: bool = False
    reason: str = ""


class AudioMixSettings(BaseModel):
    voice_gain: float = Field(default=1.0, ge=0.0, le=2.0)         # A1 人聲/口播
    ambience_gain: float = Field(default=0.22, ge=0.0, le=1.0)     # A2 環境底噪
    foley_gain: float = Field(default=0.20, ge=0.0, le=1.0)        # A3 擬音細節
    sfx_gain: float = Field(default=0.18, ge=0.0, le=1.0)          # A4 克制 SFX (低通)
    music_gain: float = Field(default=0.68, ge=0.0, le=1.5)        # A5 配樂
    ducking_enabled: bool = True
    silence_drop_enabled: bool = True
    loudness_lufs: float = -14.0
    true_peak_db: float = -1.0


class MusicPlan(BaseModel):
    asset_id: Optional[str] = None
    original_name: str = ""
    music_mode: Literal["continuous", "surgery"] = "continuous"
    bpm: float = 110.0
    track_duration_sec: float = 0.0
    start_offset_sec: float = Field(default=0.0, ge=0.0)
    fade_in_sec: float = Field(default=0.6, ge=0.0, le=5.0)
    fade_out_sec: float = Field(default=1.6, ge=0.0, le=6.0)
    target_duration_sec: float = 45.0
    drop_sec: Optional[float] = None
    energy_peaks: List[float] = Field(default_factory=list)
    energy_curve: List[float] = Field(default_factory=list)  # 1-sec normalized [0..1] RMS music energy curve
    beats: List[float] = Field(default_factory=list)
    downbeats: List[float] = Field(default_factory=list)
    segments: List[dict] = Field(default_factory=list)


class TimelineDocument(BaseModel):
    """OTIO-compatible declarative IR shared between PC FFmpeg renderer and future OPPO Find X8 mobile renderer."""
    schema_version: str = "1.0-otio-ready"
    project_id: str
    project_name: str
    content_theme: ContentTheme = "travel_vlog"
    core_emotion: CoreEmotion = "warm_healing"
    aspect_ratio: AspectRatio = "9:16"
    target_duration_sec: float = Field(default=45.0, ge=10.0, le=600.0)
    hook_style: HookStyle = "chronological"
    pacing_density: PacingDensity = "balanced"
    transition_style: Literal["hard_cut_focus", "energy_peaks", "cinematic_dissolve"] = "energy_peaks"
    ken_burns_enabled: bool = True
    cinema_bookends_enabled: bool = True
    intro_transition: str = "fade_black"
    outro_transition: str = "fade_black"
    auto_color_match_enabled: bool = True
    j_cut_enabled: bool = True
    speed_ramp_enabled: bool = True
    use_preference_memory: bool = True
    opening_title: str = ""
    lut_id: str = "japanese_airy"
    lut_intensity: float = Field(default=0.75, ge=0.0, le=1.0)
    subtitle_mode: SubtitleMode = "full"
    font_id: str = "jason_handwriting"
    subtitle_scale: float = Field(default=1.0, ge=0.6, le=1.8)
    subtitle_pos_x_pct: float = Field(default=50.0, ge=10.0, le=90.0)
    subtitle_pos_y_pct: float = Field(default=26.0, ge=5.0, le=85.0)
    text_overlays: List[TextOverlayLayer] = Field(default_factory=list)
    voiceover_enabled: bool = True
    voiceover_voice: str = "zh-TW-HsiaoChenNeural"
    voiceover_script: str = ""
    offline_privacy_mode: bool = False
    music_plan: MusicPlan = Field(default_factory=MusicPlan)
    audio_mix: AudioMixSettings = Field(default_factory=AudioMixSettings)
    clips: List[TimelineClip] = Field(default_factory=list)
    director_notes: List[str] = Field(default_factory=list)


class CreateProjectRequest(BaseModel):
    name: str = Field(min_length=1, max_length=100)
    core_emotion: CoreEmotion = "warm_healing"
    aspect_ratio: AspectRatio = "9:16"
    target_duration_sec: float = Field(default=45.0, ge=10.0, le=300.0)


class GenerateTimelineRequest(BaseModel):
    content_theme: ContentTheme = "travel_vlog"
    core_emotion: CoreEmotion = "warm_healing"
    aspect_ratio: AspectRatio = "9:16"
    target_duration_sec: float = Field(default=45.0, ge=10.0, le=600.0)
    hook_style: HookStyle = "chronological"
    pacing_density: PacingDensity = "balanced"
    transition_style: Literal["hard_cut_focus", "energy_peaks", "cinematic_dissolve"] = "energy_peaks"
    ken_burns_enabled: bool = True
    cinema_bookends_enabled: bool = True
    intro_transition: str = "fade_black"
    outro_transition: str = "fade_black"
    auto_color_match_enabled: bool = True
    j_cut_enabled: bool = True
    speed_ramp_enabled: bool = True
    use_preference_memory: bool = True
    opening_title: str = ""
    lut_id: str = "japanese_airy"
    lut_intensity: float = Field(default=0.75, ge=0.0, le=1.0)
    subtitle_mode: SubtitleMode = "full"
    font_id: str = "jason_handwriting"
    subtitle_scale: float = Field(default=1.0, ge=0.6, le=1.8)
    subtitle_pos_x_pct: float = Field(default=50.0, ge=10.0, le=90.0)
    subtitle_pos_y_pct: float = Field(default=26.0, ge=5.0, le=85.0)
    text_overlays: List[TextOverlayLayer] = Field(default_factory=list)
    voiceover_enabled: bool = True
    voiceover_voice: str = "zh-TW-HsiaoChenNeural"
    offline_privacy_mode: bool = False
    music_asset_id: Optional[str] = None
    day_filter: Optional[int] = None  # 每日增量剪輯：指定 Day 1/2/3 或 None 全部


class RenderRequest(BaseModel):
    quality: Literal["fast_480p", "preview_1080p", "final_4k"] = "preview_1080p"
    fps: Literal[30, 60] = 30
    bitrate_quality: int = Field(default=70, ge=0, le=100)  # 0-100 位元率精細微調
    export_clean_feed: bool = True  # 同時輸出無字幕乾淨備份版
    export_dual_aspect: bool = False  # 一鍵同時輸出 9:16 + 16:9 雙比例成片

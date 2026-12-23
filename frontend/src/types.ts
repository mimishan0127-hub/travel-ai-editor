export interface Project {
  id: string;
  name: string;
  core_emotion: string;
  aspect_ratio: '9:16' | '16:9';
  target_duration_sec: number;
  created_at: string;
  updated_at: string;
}

export interface MediaAsset {
  id: string;
  project_id: string;
  kind: 'video' | 'music';
  original_name: string;
  duration_sec: number;
  width: number;
  height: number;
  fps: number;
  is_vfr: number;
  is_hdr: number;
  day_index: number;
  location_label?: string;
  quality_score: number;
  status: string;
}

export interface SelectClip {
  id: string;
  asset_id: string;
  original_name: string;
  day_index: number;
  in_sec: number;
  out_sec: number;
  duration_sec: number;
  color_tag: 'red' | 'blue' | 'green' | 'yellow';
  shot_scale: string;
  motion_type: string;
  special_tag?: string | null;
  quality_score: number;
  summary: string;
  roll_type?: 'A' | 'B';
  cluster_id?: number;
  backup_rank?: number;
  ends_with_settle?: number;
  highlight_score?: number;
  excluded: number;
  must_include: number;
}

export interface TimelineClip {
  clip_id: string;
  select_id: string;
  asset_id: string;
  original_name: string;
  color_tag: 'red' | 'blue' | 'green' | 'yellow';
  shot_scale: string;
  in_sec: number;
  out_sec: number;
  duration_sec: number;
  speed: number;
  speed_ramp?: 'none' | 'whip_in_out' | 'hero_slowmo';
  exposure?: number;
  contrast?: number;
  warmth?: number;
  crop_zoom?: number;
  crop_pan_x?: number;
  crop_pan_y?: number;
  transition_in: string;
  transition_duration: number;
  j_cut_sec: number;
  l_cut_sec: number;
  keep_original_audio: boolean;
  original_audio_gain: number;
  subtitle_text: string;
  location_title: string;
  is_breathing_shot: boolean;
  is_hook: boolean;
  roll_type?: 'A' | 'B';
  cluster_id?: number;
  ends_with_settle?: boolean;
  source_duration_sec?: number;
  locked: boolean;
  reason: string;
}

export interface TextOverlayLayer {
  id: string;
  role: 'title' | 'subtitle' | 'tag' | 'body';
  text: string;
  font_id: string;
  font_size_pct: number;
  color: string;
  bg_style: 'shadow' | 'outline' | 'pill_dark' | 'pill_light' | 'none';
  pos_x_pct: number;
  pos_y_pct: number;
  align: 'left' | 'center' | 'right';
  scope: 'full_video' | 'opening' | 'custom';
  start_sec: number;
  end_sec: number;
  bold: boolean;
  letter_spacing: number;
  enabled: boolean;
}

export interface TimelineDocument {
  schema_version: string;
  project_id: string;
  project_name: string;
  content_theme?: 'travel_vlog' | 'food_explore' | 'attraction_guide' | 'event_record' | 'friends_hangout';
  core_emotion: 'warm_healing' | 'epic_wilderness' | 'fast_explore' | 'cinematic_memory' | 'nostalgic_film' | 'joyful_upbeat' | 'serene_zen';
  aspect_ratio: '9:16' | '16:9';
  target_duration_sec: number;
  hook_style: 'chronological' | 'visual' | 'story' | 'asmr' | 'establishing_wide' | 'montage_teaser';
  pacing_density?: 'ultra_slow' | 'relaxed' | 'balanced' | 'dynamic' | 'music_driven';
  transition_style?: 'hard_cut_focus' | 'energy_peaks' | 'cinematic_dissolve';
  ken_burns_enabled?: boolean;
  cinema_bookends_enabled?: boolean;
  intro_transition?: string;
  outro_transition?: string;
  auto_color_match_enabled?: boolean;
  j_cut_enabled?: boolean;
  speed_ramp_enabled?: boolean;
  use_preference_memory?: boolean;
  opening_title: string;
  lut_id: string;
  lut_intensity: number;
  subtitle_mode: 'off' | 'titles_only' | 'full';
  font_id: string;
  subtitle_scale?: number;
  subtitle_pos_x_pct?: number;
  subtitle_pos_y_pct?: number;
  text_overlays?: TextOverlayLayer[];
  voiceover_enabled: boolean;
  voiceover_voice: string;
  voiceover_script: string;
  offline_privacy_mode: boolean;
  music_plan: {
    asset_id?: string | null;
    original_name: string;
    bpm: number;
    track_duration_sec?: number;
    start_offset_sec?: number;
    fade_in_sec?: number;
    fade_out_sec?: number;
    target_duration_sec: number;
    drop_sec?: number | null;
  };
  audio_mix: {
    voice_gain: number;
    ambience_gain: number;
    foley_gain: number;
    sfx_gain: number;
    music_gain: number;
    ducking_enabled: boolean;
    silence_drop_enabled: boolean;
    loudness_lufs: number;
    true_peak_db: number;
  };
  clips: TimelineClip[];
  director_notes: string[];
}

export interface JobItem {
  id: string;
  project_id: string;
  job_type: string;
  status: 'queued' | 'running' | 'completed' | 'failed';
  progress: number;
  message: string;
  result: Record<string, any>;
}

export interface Catalogs {
  themes: { id: string; label: string; desc: string }[];
  emotions: { id: string; label: string; tone: string }[];
  luts: { id: string; name: string; category: string; desc: string }[];
  transitions: { id: string; name: string; category: string }[];
  fonts: {
    id: string;
    name: string;
    style?: string;
    category?: string;
    family?: string;
    file?: string;
    fallback?: string;
    desc: string;
    installed?: boolean;
  }[];
  voices: { id: string; name: string }[];
}

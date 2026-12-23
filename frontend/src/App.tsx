import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  apiFetch,
  authMediaUrl,
  getHostUrl,
  getSavedToken,
  saveHostUrl,
  saveToken,
  uploadFileChunked,
} from './api';
import ClipTrimModal from './ClipTrimModal';
import LivePreviewMonitor from './LivePreviewMonitor';
import { LUT_CSS_FALLBACK } from './lutShader';
import TextAudioInspector from './TextAudioInspector';
import TimelineFilmstrip from './TimelineFilmstrip';
import { Catalogs, JobItem, MediaAsset, Project, SelectClip, TimelineDocument } from './types';

type TabKey = 'projects' | 'selects' | 'director' | 'system';
type InspectorTab = 'brain' | 'color' | 'audio';

const COLOR_LABELS: Record<string, string> = {
  red: '紅標・神畫面',
  blue: '藍標・大遠景',
  green: '綠標・特寫動作',
  yellow: '黃標・人物情緒',
};

const LUT_SWATCH_GRADIENTS: Record<string, string> = {
  japanese_airy: 'linear-gradient(135deg, #c7e8f3, #f3f7fa)',
  kyoto_cyan_film: 'linear-gradient(135deg, #2d5a5c, #8ab0ab)',
  hokkaido_snow: 'linear-gradient(135deg, #8fb8de, #eef4fb)',
  tokyo_street: 'linear-gradient(135deg, #1b2838, #63829e)',
  island_aqua: 'linear-gradient(135deg, #00b4d8, #90e0ef)',
  kodak_portra_gold: 'linear-gradient(135deg, #c88a4b, #f5d6a1)',
  fuji_classic_chrome: 'linear-gradient(135deg, #4b5563, #9ca3af)',
  retro_90s_brown: 'linear-gradient(135deg, #6b4423, #d4a373)',
  old_town_amber: 'linear-gradient(135deg, #b45309, #fcd34d)',
  bw_documentary: 'linear-gradient(135deg, #111827, #e5e7eb)',
  cinematic_teal_orange: 'linear-gradient(135deg, #0f766e, #f97316)',
  nordic_wilderness: 'linear-gradient(135deg, #1e3a5f, #64748b)',
  morocco_warm_sand: 'linear-gradient(135deg, #9a3412, #fdba74)',
  cyber_neon_night: 'linear-gradient(135deg, #7c3aed, #06b6d4)',
  epic_moody_dark: 'linear-gradient(135deg, #0f172a, #475569)',
  cafe_warm_roast: 'linear-gradient(135deg, #78350f, #fbbf24)',
  dessert_cream_soft: 'linear-gradient(135deg, #f9a8d4, #fef3c7)',
  night_market_vivid: 'linear-gradient(135deg, #e11d48, #f59e0b)',
  natural_true_color: 'linear-gradient(135deg, #3b82f6, #10b981)',
  clean_bright_white: 'linear-gradient(135deg, #94a3b8, #f8fafc)',
};

export default function App() {
  const [tab, setTab] = useState<TabKey>('director');
  const [inspectorTab, setInspectorTab] = useState<InspectorTab>('brain');
  const [selectedClipIdx, setSelectedClipIdx] = useState<number>(0);
  const [trimModalOpen, setTrimModalOpen] = useState<boolean>(false);
  const [showAdvancedDirector, setShowAdvancedDirector] = useState<boolean>(false);
  const isNativeApp =
    typeof window !== 'undefined' &&
    ((window as any).Capacitor?.isNativePlatform?.() || window.location.protocol === 'capacitor:');
  const needsMobileSetup = isNativeApp && !getHostUrl();
  const [showRemotePairing, setShowRemotePairing] = useState<boolean>(needsMobileSetup);
  const [connError, setConnError] = useState<boolean>(false);
  const [audioSection, setAudioSection] = useState<'overlays' | 'subtitles' | 'music' | 'voiceover'>('music');

  const [toast, setToast] = useState('');
  const [catalogs, setCatalogs] = useState<Catalogs | null>(null);
  const [projects, setProjects] = useState<Project[]>([]);
  const [activeProjectId, setActiveProjectId] = useState<string>('');
  const [videos, setVideos] = useState<MediaAsset[]>([]);
  const [musicList, setMusicList] = useState<MediaAsset[]>([]);
  const [selects, setSelects] = useState<SelectClip[]>([]);
  const [timeline, setTimeline] = useState<TimelineDocument | null>(null);
  const [jobs, setJobs] = useState<JobItem[]>([]);

  // Forms
  const [newProjName, setNewProjName] = useState('');
  const [uploadPct, setUploadPct] = useState<number | null>(null);
  const [uploadStatusText, setUploadStatusText] = useState('');
  const [colorFilter, setColorFilter] = useState<string>('all');
  const [selectsDayFilter, setSelectsDayFilter] = useState<string>('all');
  const [highScoreOnly, setHighScoreOnly] = useState<boolean>(false);
  const [selectsSort, setSelectsSort] = useState<'default' | 'score'>('default');
  const [snappingBeats, setSnappingBeats] = useState<boolean>(false);
  const [lutCategory, setLutCategory] = useState<string>('全部');
  const [downloadingFonts, setDownloadingFonts] = useState<boolean>(false);
  const [selectedOverlayId, setSelectedOverlayId] = useState<string>('');

  // Director controls
  const [contentTheme, setContentTheme] = useState<'travel_vlog' | 'food_explore' | 'attraction_guide' | 'event_record' | 'friends_hangout'>('travel_vlog');
  const [emotion, setEmotion] = useState<string>('warm_healing');
  const [aspectRatio, setAspectRatio] = useState<'9:16' | '16:9'>('9:16');
  const [targetSec, setTargetSec] = useState<number>(60);
  const [hookStyle, setHookStyle] = useState<string>('chronological');
  const [pacingDensity, setPacingDensity] = useState<string>('balanced');
  const [confirmDeleteProj, setConfirmDeleteProj] = useState<boolean>(false);
  const [peekClip, setPeekClip] = useState<SelectClip | null>(null);
  const [transitionStyle, setTransitionStyle] = useState<'hard_cut_focus' | 'energy_peaks' | 'cinematic_dissolve'>('energy_peaks');
  const [kenBurns, setKenBurns] = useState<boolean>(true);
  const [cinemaBookends, setCinemaBookends] = useState<boolean>(true);
  const [autoColorMatch, setAutoColorMatch] = useState<boolean>(true);
  const [usePrefMemory, setUsePrefMemory] = useState<boolean>(true);
  const [exportRes, setExportRes] = useState<'preview_1080p' | 'final_4k'>('preview_1080p');
  const [exportFps, setExportFps] = useState<30 | 60>(30);
  const [bitrateQuality, setBitrateQuality] = useState<number>(70);
  const [exportDualAspect, setExportDualAspect] = useState<boolean>(false);
  const [jCutEnabled, setJCutEnabled] = useState<boolean>(true);
  const [speedRampEnabled, setSpeedRampEnabled] = useState<boolean>(true);
  const undoStackRef = useRef<TimelineDocument[]>([]);
  const redoStackRef = useRef<TimelineDocument[]>([]);
  const [undoCount, setUndoCount] = useState<number>(0);
  const [redoCount, setRedoCount] = useState<number>(0);
  const [offlineMode, setOfflineMode] = useState<boolean>(true);
  const [dayFilter, setDayFilter] = useState<string>('all');

  // System & Security
  const [sysInfo, setSysInfo] = useState<any>(null);
  const [qrData, setQrData] = useState<any>(null);
  const [pairCodeInput, setPairCodeInput] = useState('');
  const [hostInput, setHostInput] = useState(getHostUrl());
  const [newDrivePath, setNewDrivePath] = useState('');
  const [watchDirInput, setWatchDirInput] = useState('');
  const [showWatchConfig, setShowWatchConfig] = useState(false);
  const [previewUrl, setPreviewUrl] = useState('');
  const [fastPreviewUrl, setFastPreviewUrl] = useState('');
  const [coverStamp, setCoverStamp] = useState<number>(0);
  const [timelineDirtySinceRender, setTimelineDirtySinceRender] = useState<boolean>(false);
  const saveTimerRef = useRef<number | null>(null);
  const pendingTimelineRef = useRef<TimelineDocument | null>(null);

  const notify = (msg: string) => {
    setToast(msg);
    setTimeout(() => setToast(''), 3400);
  };

  const loadBootstrap = async () => {
    try {
      const [cats, projs] = await Promise.all([
        apiFetch<Catalogs>('/api/system/catalogs'),
        apiFetch<Project[]>('/api/projects'),
      ]);
      setCatalogs(cats);
      setProjects(projs);
      setConnError(false);
      if (projs.length > 0 && !activeProjectId) {
        setActiveProjectId(projs[0].id);
      } else if (projs.length === 0) {
        setTab('projects');
      }
    } catch (e: any) {
      setConnError(true);
      if (isNativeApp) {
        setTab('system');
        setShowRemotePairing(true);
      }
      notify(e.message || '連線失敗，請先於「系統」頁設定電腦主機位址並完成配對');
    }
  };

  const loadProjectDetail = async (pid: string) => {
    if (!pid) return;
    try {
      const data = await apiFetch<any>(`/api/projects/${pid}`);
      setVideos(data.videos || []);
      setMusicList(data.music || []);
      setSelects(data.selects || []);
      setTimeline(data.timeline || null);
      setJobs(data.jobs || []);
      if (data.timeline) {
        if (data.timeline.content_theme) setContentTheme(data.timeline.content_theme);
        setEmotion(data.timeline.core_emotion);
        setAspectRatio(data.timeline.aspect_ratio);
        setTargetSec(data.timeline.target_duration_sec);
        setHookStyle(data.timeline.hook_style);
        if (data.timeline.pacing_density) setPacingDensity(data.timeline.pacing_density);
        if (data.timeline.transition_style) setTransitionStyle(data.timeline.transition_style);
        if (data.timeline.ken_burns_enabled !== undefined) setKenBurns(Boolean(data.timeline.ken_burns_enabled));
        if (data.timeline.cinema_bookends_enabled !== undefined) setCinemaBookends(Boolean(data.timeline.cinema_bookends_enabled));
        if (data.timeline.auto_color_match_enabled !== undefined) setAutoColorMatch(Boolean(data.timeline.auto_color_match_enabled));
        if (data.timeline.use_preference_memory !== undefined) setUsePrefMemory(Boolean(data.timeline.use_preference_memory));
        setOfflineMode(Boolean(data.timeline.offline_privacy_mode));
      }
    } catch (e: any) {
      notify(e.message);
    }
  };

  const loadSystemInfo = async () => {
    try {
      const info = await apiFetch('/api/system/info');
      setSysInfo(info);
      setNewDrivePath(info.data_dir || '');
      setWatchDirInput(info.watch_import_dir || '');
    } catch (e: any) {
      notify(e.message);
    }
  };

  useEffect(() => {
    loadBootstrap();
  }, []);

  useEffect(() => {
    if (activeProjectId) {
      loadProjectDetail(activeProjectId);
      setPreviewUrl('');
      setFastPreviewUrl('');
      setSelectedClipIdx(0);
      setTimelineDirtySinceRender(false);
    }
  }, [activeProjectId]);

  useEffect(() => {
    if (tab === 'system') loadSystemInfo();
  }, [tab]);

  useEffect(() => {
    const running = jobs.some((j) => j.status === 'queued' || j.status === 'running');
    if (!running || !activeProjectId) return;
    const t = setInterval(() => loadProjectDetail(activeProjectId), 2000);
    return () => clearInterval(t);
  }, [jobs, activeProjectId]);

  const handleCreateProject = async () => {
    if (!newProjName.trim()) return;
    try {
      const p = await apiFetch<Project>('/api/projects', {
        method: 'POST',
        body: JSON.stringify({
          name: newProjName.trim(),
          core_emotion: emotion,
          aspect_ratio: aspectRatio,
          target_duration_sec: targetSec,
        }),
      });
      setNewProjName('');
      setProjects([p, ...projects]);
      setActiveProjectId(p.id);
      notify(`已建立專案「${p.name}」`);
    } catch (e: any) {
      notify(e.message);
    }
  };

  const handleFileUpload = async (files: FileList | null, kind: 'video' | 'music') => {
    if (!files || !activeProjectId) return;
    const total = files.length;
    let okCount = 0;
    for (let i = 0; i < total; i++) {
      const f = files[i];
      try {
        setUploadPct(0);
        setUploadStatusText(`正在上傳第 ${i + 1} / ${total} 個檔案：${f.name}`);
        await uploadFileChunked(activeProjectId, f, kind, setUploadPct);
        okCount += 1;
        loadProjectDetail(activeProjectId);
      } catch (e: any) {
        notify(`${f.name} 上傳失敗：${e.message}`);
      }
    }
    setUploadPct(null);
    setUploadStatusText('');
    notify(`已完成上傳 ${okCount}/${total} 個檔案，後端正在逐一標準化與 4 階段分析`);
    loadProjectDetail(activeProjectId);
  };

  const handleDeleteAsset = async (asset: MediaAsset) => {
    if (!activeProjectId) return;
    try {
      await apiFetch(`/api/projects/${activeProjectId}/assets/${asset.id}`, { method: 'DELETE' });
      notify(`已刪除：${asset.original_name}`);
      loadProjectDetail(activeProjectId);
    } catch (e: any) {
      notify(e.message);
    }
  };

  const handleImportWatchDir = async () => {
    if (!activeProjectId) return;
    try {
      const res = await apiFetch(`/api/projects/${activeProjectId}/import/watch-dir`, { method: 'POST' });
      notify(`已從私人同步資料夾匯入 ${res.queued_count} 個檔案`);
      loadProjectDetail(activeProjectId);
    } catch (e: any) {
      setShowWatchConfig(true);
      notify(e.message);
    }
  };

  const handleSaveWatchDir = async () => {
    try {
      const res = await apiFetch('/api/system/set-watch-dir', {
        method: 'POST',
        body: JSON.stringify({ watch_import_dir: watchDirInput }),
      });
      notify(res.message);
      setShowWatchConfig(false);
      loadSystemInfo();
    } catch (e: any) {
      notify(e.message);
    }
  };

  const handleToggleSelect = async (clip: SelectClip, patch: Partial<{ must_include: boolean; excluded: boolean; color_tag: string }>) => {
    try {
      await apiFetch(`/api/projects/${activeProjectId}/selects/${clip.id}`, {
        method: 'PATCH',
        body: JSON.stringify(patch),
      });
      loadProjectDetail(activeProjectId);
    } catch (e: any) {
      notify(e.message);
    }
  };

  const handleRunDirector = async () => {
    if (!activeProjectId) return;
    try {
      const tl = await apiFetch<TimelineDocument>(`/api/projects/${activeProjectId}/timeline/generate`, {
        method: 'POST',
        body: JSON.stringify({
          content_theme: contentTheme,
          core_emotion: emotion,
          aspect_ratio: aspectRatio,
          target_duration_sec: targetSec,
          hook_style: hookStyle,
          pacing_density: pacingDensity,
          transition_style: transitionStyle,
          ken_burns_enabled: kenBurns,
          cinema_bookends_enabled: cinemaBookends,
          auto_color_match_enabled: autoColorMatch,
          j_cut_enabled: jCutEnabled,
          speed_ramp_enabled: speedRampEnabled,
          use_preference_memory: usePrefMemory,
          offline_privacy_mode: offlineMode,
          lut_id: timeline?.lut_id || 'japanese_airy',
          lut_intensity: timeline?.lut_intensity ?? 0.75,
          subtitle_mode: timeline?.subtitle_mode || 'off',
          font_id: timeline?.font_id || 'jason_handwriting',
          voiceover_enabled: timeline?.voiceover_enabled ?? false,
          voiceover_voice: timeline?.voiceover_voice || 'zh-TW-HsiaoChenNeural',
          day_filter: dayFilter === 'all' ? null : Number(dayFilter),
        }),
      });
      setTimeline(tl);
      setSelectedClipIdx(0);
      setTimelineDirtySinceRender(true);
      notify(`AI 專業剪輯大腦完成！共排程 ${tl.clips.length} 顆鏡頭`);
    } catch (e: any) {
      notify(e.message);
    }
  };

  const persistTimelineNow = useCallback(
    async (doc: TimelineDocument) => {
      if (!activeProjectId) return;
      try {
        await apiFetch(`/api/projects/${activeProjectId}/timeline`, {
          method: 'PUT',
          body: JSON.stringify(doc),
        });
      } catch (e: any) {
        notify(e.message);
      }
    },
    [activeProjectId]
  );

  const handleSaveTimeline = useCallback(
    (updated: TimelineDocument, skipUndo = false) => {
      if (!skipUndo && timeline && updated !== timeline) {
        undoStackRef.current.push(timeline);
        if (undoStackRef.current.length > 30) undoStackRef.current.shift();
        redoStackRef.current = [];
        setUndoCount(undoStackRef.current.length);
        setRedoCount(0);
      }
      setTimeline(updated);
      setTimelineDirtySinceRender(true);
      pendingTimelineRef.current = updated;
      if (saveTimerRef.current) {
        window.clearTimeout(saveTimerRef.current);
      }
      saveTimerRef.current = window.setTimeout(() => {
        const toSave = pendingTimelineRef.current;
        pendingTimelineRef.current = null;
        saveTimerRef.current = null;
        if (toSave) {
          persistTimelineNow(toSave);
        }
      }, 240);
    },
    [persistTimelineNow, timeline]
  );

  const handleUndoTimeline = () => {
    if (!timeline || undoStackRef.current.length === 0) return;
    const prev = undoStackRef.current.pop()!;
    redoStackRef.current.push(timeline);
    setUndoCount(undoStackRef.current.length);
    setRedoCount(redoStackRef.current.length);
    handleSaveTimeline(prev, true);
    notify('↩ 已復原上一步');
  };

  const handleRedoTimeline = () => {
    if (!timeline || redoStackRef.current.length === 0) return;
    const next = redoStackRef.current.pop()!;
    undoStackRef.current.push(timeline);
    setUndoCount(undoStackRef.current.length);
    setRedoCount(redoStackRef.current.length);
    handleSaveTimeline(next, true);
    notify('↪ 已重做操作');
  };

  const handleRender = async (quality: 'fast_480p' | 'preview_1080p' | 'final_4k') => {
    if (!activeProjectId || !timeline) return;
    try {
      if (saveTimerRef.current) {
        window.clearTimeout(saveTimerRef.current);
        saveTimerRef.current = null;
      }
      pendingTimelineRef.current = null;
      await persistTimelineNow(timeline);
      await apiFetch(`/api/projects/${activeProjectId}/render`, {
        method: 'POST',
        body: JSON.stringify({
          quality,
          fps: quality === 'fast_480p' ? 30 : exportFps,
          bitrate_quality: bitrateQuality,
          export_clean_feed: quality !== 'fast_480p',
          export_dual_aspect: quality !== 'fast_480p' && exportDualAspect,
        }),
      });
      setTimelineDirtySinceRender(false);
      notify(
        quality === 'fast_480p'
          ? '已啟動 480p 極速全片試看（完成後將自動載入，含完整配樂與轉場）'
          : quality === 'final_4k'
          ? `已啟動 4K 正式版算圖（${exportFps}fps · 位元率 ${bitrateQuality}/100）`
          : `已啟動 1080p 預覽算圖（${exportFps}fps · 位元率 ${bitrateQuality}/100）`
      );
      loadProjectDetail(activeProjectId);
    } catch (e: any) {
      notify(e.message);
    }
  };

  const latestRenderJob = jobs.find((j) => j.job_type.startsWith('render_'));
  const latestAnalyzeJob = jobs.find((j) => j.job_type === 'reanalyze' || j.job_type === 'ingest');
  const latestFastJob = jobs.find((j) => j.job_type === 'render_fast_480p' && j.status === 'completed');
  const latestPreviewJob = jobs.find((j) => j.job_type === 'render_preview_1080p' && j.status === 'completed');
  const latest4kJob = jobs.find((j) => j.job_type === 'render_final_4k' && j.status === 'completed');
  const isRenderingNow = Boolean(latestRenderJob && (latestRenderJob.status === 'queued' || latestRenderJob.status === 'running'));

  const handleDeleteCurrentProject = async () => {
    if (!activeProjectId) return;
    try {
      const res = await apiFetch(`/api/projects/${activeProjectId}`, { method: 'DELETE' });
      const remaining = projects.filter((p) => p.id !== activeProjectId);
      setProjects(remaining);
      setActiveProjectId(remaining[0]?.id || '');
      setVideos([]);
      setMusicList([]);
      setSelects([]);
      setTimeline(null);
      setJobs([]);
      setConfirmDeleteProj(false);
      notify(`已完整刪除專案「${res.name}」與所有上傳素材`);
    } catch (e: any) {
      notify(e.message);
    }
  };

  const handleSnapBeats = async () => {
    if (!activeProjectId || !timeline) return;
    setSnappingBeats(true);
    try {
      if (saveTimerRef.current) {
        window.clearTimeout(saveTimerRef.current);
        saveTimerRef.current = null;
      }
      pendingTimelineRef.current = null;
      await persistTimelineNow(timeline);
      const res = await apiFetch<any>(`/api/projects/${activeProjectId}/timeline/snap-beats`, {
        method: 'POST',
      });
      if (res.timeline) {
        setTimeline(res.timeline);
        setTimelineDirtySinceRender(true);
      }
      notify(`🧲 已將 ${res.snapped_count} 顆鏡頭切點對齊配樂重拍（${res.bpm} BPM）！`);
    } catch (e: any) {
      notify(e.message || '重拍對齊失敗');
    } finally {
      setSnappingBeats(false);
    }
  };

  const uniqueDays = Array.from(new Set(videos.map((v) => v.day_index || 1))).sort((a, b) => a - b);
  const filteredSelects = selects
    .filter((s) => colorFilter === 'all' || s.color_tag === colorFilter)
    .filter((s) => selectsDayFilter === 'all' || String(s.day_index || 1) === selectsDayFilter)
    .filter((s) => !highScoreOnly || (s.highlight_score ?? s.quality_score ?? 0) >= 0.7)
    .slice()
    .sort((a, b) =>
      selectsSort === 'score'
        ? (b.highlight_score ?? b.quality_score ?? 0) - (a.highlight_score ?? a.quality_score ?? 0)
        : 0
    );
  const lutCategories = ['全部', '日系空氣', '底片復古', '電影質感', '美食探店'];

  const safeClipIdx = timeline && timeline.clips.length > 0 ? Math.min(selectedClipIdx, timeline.clips.length - 1) : 0;
  const activeClip = timeline && timeline.clips.length > 0 ? timeline.clips[safeClipIdx] : null;
  const totalTimelineSec = timeline
    ? timeline.clips.reduce((acc, c) => acc + c.duration_sec / (c.speed || 1), 0)
    : 0;

  return (
    <div>
      {/* STUDIO TOP HEADER */}
      <header className="studio-header">
        <div className="brand">
          <div className="brand-icon">✦</div>
          <span>Travel AI Studio</span>
        </div>

        <nav className="desktop-nav">
          <button className={tab === 'projects' ? 'active' : ''} onClick={() => setTab('projects')}>
            <span className="step-num">1</span> 素材匯入
          </button>
          <span className="step-sep">›</span>
          <button className={tab === 'selects' ? 'active' : ''} onClick={() => setTab('selects')}>
            <span className="step-num">2</span> 四色精選 ({selects.length})
          </button>
          <span className="step-sep">›</span>
          <button className={tab === 'director' ? 'active' : ''} onClick={() => setTab('director')}>
            <span className="step-num">3</span> 剪輯輸出
          </button>
        </nav>

        <div className="header-right">
          {projects.length > 0 && (
            <select
              className="project-select-mini"
              value={activeProjectId}
              onChange={(e) => setActiveProjectId(e.target.value)}
            >
              {projects.map((p) => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
          )}
          <button
            className={`gear-btn ${tab === 'system' ? 'active' : ''}`}
            onClick={() => setTab(tab === 'system' ? 'director' : 'system')}
            title="系統、硬碟路徑、字體包與手機配對設定"
          >
            ⚙️
          </button>
        </div>
      </header>

      {toast && <div className="toast">{toast}</div>}

      <main className="studio-shell">
        {(needsMobileSetup || (isNativeApp && connError)) && tab !== 'system' && (
          <div className="card" style={{ borderColor: 'var(--teal)', background: 'rgba(20, 184, 166, 0.10)' }}>
            <div className="row" style={{ justifyContent: 'space-between', gap: 10 }}>
              <div>
                <strong style={{ fontSize: 14 }}>📱 首次使用手機 App，請先連線到你的電腦主機</strong>
                <div className="muted" style={{ marginTop: 3 }}>
                  輸入電腦的 Tailscale 或區網位址（例如 <code>http://100.x.x.x:8765</code>）與一次性配對碼即可開始剪輯。
                </div>
              </div>
              <button
                className="teal-btn"
                onClick={() => {
                  setTab('system');
                  setShowRemotePairing(true);
                }}
              >
                前往設定連線 →
              </button>
            </div>
          </div>
        )}
        {/* ================= TAB 1: PROJECTS & UPLOAD ================= */}
        {tab === 'projects' && (
          <>
            <div className="card">
              <div className="card-header">
                <h3>建立新旅遊專案</h3>
                <span className="badge">個人私有 · 免費高效率</span>
              </div>
                <div className="row">
                  <input
                    style={{ flex: '1 1 240px' }}
                    placeholder="例如：2026 大阪勝尾寺一日慢旅"
                    value={newProjName}
                    onChange={(e) => setNewProjName(e.target.value)}
                  />
                  <button className="teal-btn" onClick={handleCreateProject}>＋ 建立專案</button>
                  {activeProjectId && !confirmDeleteProj && (
                    <button className="danger" onClick={() => setConfirmDeleteProj(true)}>
                      🗑️ 刪除目前專案
                    </button>
                  )}
                  {activeProjectId && confirmDeleteProj && (
                    <>
                      <button className="danger" onClick={handleDeleteCurrentProject}>
                        確認刪除專案與全部素材
                      </button>
                      <button className="secondary" onClick={() => setConfirmDeleteProj(false)}>
                        取消
                      </button>
                    </>
                  )}
                </div>
            </div>

            {activeProjectId && (
              <div className="card">
                <div className="card-header">
                  <h3>匯入 4K 毛片與配樂（分片斷點續傳 ＋ 自動去重）</h3>
                  <span className="muted">
                    影片 {videos.length} 支 · 音樂 {musicList.length} 首 · 精選片段 {selects.length} 段
                  </span>
                </div>
                <div className="row">
                  <label>
                    <input
                      type="file"
                      accept="video/*"
                      multiple
                      style={{ display: 'none' }}
                      onChange={(e) => handleFileUpload(e.target.files, 'video')}
                    />
                    <span style={{ display: 'inline-block', padding: '9px 15px', borderRadius: 10, background: 'linear-gradient(135deg, var(--accent), #3b76f6)', fontWeight: 600, fontSize: 13, cursor: 'pointer' }}>
                      ＋ 上傳旅遊影片
                    </span>
                  </label>
                  <label>
                    <input
                      type="file"
                      accept="audio/*"
                      multiple
                      style={{ display: 'none' }}
                      onChange={(e) => handleFileUpload(e.target.files, 'music')}
                    />
                    <span style={{ display: 'inline-block', padding: '9px 15px', borderRadius: 10, background: 'var(--card-2)', border: '1px solid var(--border)', fontWeight: 600, fontSize: 13, cursor: 'pointer' }}>
                      🎵 上傳配樂音檔
                    </span>
                  </label>
                  <button className="secondary" onClick={handleImportWatchDir}>從私人同步資料夾匯入</button>
                  <button className="secondary" onClick={() => setShowWatchConfig(!showWatchConfig)}>設定同步資料夾</button>
                </div>

                {showWatchConfig && (
                  <div style={{ marginTop: 12, padding: 12, borderRadius: 12, background: 'var(--bg-elev)', border: '1px solid var(--border)' }}>
                    <div className="muted" style={{ marginBottom: 8 }}>
                      貼上 Google Drive 電腦版私人同步資料夾（或本機旅遊資料夾）完整路徑，例如：<code>G:\我的雲端硬碟\大阪旅遊</code>
                    </div>
                    <div className="row">
                      <input
                        style={{ flex: '1 1 260px' }}
                        placeholder="例如：G:\我的雲端硬碟\大阪旅遊"
                        value={watchDirInput}
                        onChange={(e) => setWatchDirInput(e.target.value)}
                      />
                      <button onClick={handleSaveWatchDir}>儲存路徑</button>
                    </div>
                  </div>
                )}

                {uploadPct !== null && (
                  <div style={{ marginTop: 12, padding: 10, borderRadius: 10, background: 'var(--bg-elev)' }}>
                    <div style={{ fontSize: 13 }}>{uploadStatusText}（<strong>{uploadPct}%</strong>）</div>
                    <div className="progress-bar-wrap">
                      <div className="progress-bar-fill" style={{ width: `${uploadPct}%` }} />
                    </div>
                  </div>
                )}
              </div>
            )}

            {activeProjectId && (videos.length > 0 || musicList.length > 0) && (
              <div className="card">
                <div className="card-header">
                  <h3>已上傳素材庫（可視化管理與刪除）</h3>
                  <button className="teal-btn" onClick={() => setTab('director')}>前往剪輯工作台 →</button>
                </div>

                {musicList.length > 0 && (
                  <div style={{ marginBottom: 14 }}>
                    <div className="muted" style={{ marginBottom: 6 }}>配樂音檔（{musicList.length} 首）</div>
                    {musicList.map((m) => (
                      <div
                        key={m.id}
                        className="row"
                        style={{
                          justifyContent: 'space-between',
                          padding: '9px 12px',
                          background: 'var(--bg-elev)',
                          border: '1px solid var(--border)',
                          borderRadius: 10,
                          marginBottom: 6,
                          fontSize: 13,
                        }}
                      >
                        <div>🎵 {m.original_name} <span className="muted">({m.duration_sec}s)</span></div>
                        <button className="danger" style={{ padding: '4px 9px', fontSize: 11 }} onClick={() => handleDeleteAsset(m)}>刪除</button>
                      </div>
                    ))}
                  </div>
                )}

                {videos.length > 0 && (
                  <>
                    <div className="muted" style={{ marginBottom: 8 }}>旅遊影片（共 {videos.length} 支）</div>
                    <div className="media-grid">
                      {videos.map((v) => (
                        <div key={v.id} className="select-card">
                          <img src={authMediaUrl(`/api/media/asset-thumb/${v.id}`)} alt={v.original_name} loading="lazy" />
                          <div className="select-card-body">
                            <div style={{ fontWeight: 600, fontSize: 12, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }} title={v.original_name}>
                              {v.original_name}
                            </div>
                            <div className="muted" style={{ margin: '4px 0' }}>
                              Day {v.day_index} · {v.width}×{v.height} · {v.duration_sec}s
                            </div>
                            <div className="row" style={{ justifyContent: 'space-between', marginTop: 6 }}>
                              <span className="badge">精彩 {Math.round((v.quality_score || 0) * 100)}分</span>
                              <button className="danger" style={{ padding: '3px 8px', fontSize: 11 }} onClick={() => handleDeleteAsset(v)}>刪除</button>
                            </div>
                          </div>
                        </div>
                      ))}
                    </div>
                  </>
                )}
              </div>
            )}

            {jobs.length > 0 && (
              <div className="card">
                <div className="card-header">
                  <h3>背景任務佇列</h3>
                  <span className="muted">
                    處理中 {jobs.filter((j) => j.status === 'running' || j.status === 'queued').length} ｜ 完成 {jobs.filter((j) => j.status === 'completed').length} ｜ 失敗 {jobs.filter((j) => j.status === 'failed').length}
                  </span>
                </div>
                {jobs.slice(0, 10).map((j) => (
                  <div key={j.id} style={{ padding: '7px 0', borderBottom: '1px solid var(--border)', fontSize: 12 }}>
                    <span className="badge" style={{ marginRight: 8 }}>{j.status}</span>
                    {j.message} ({Math.round(j.progress * 100)}%)
                  </div>
                ))}
              </div>
            )}
          </>
        )}

        {/* ================= TAB 2: 4-COLOR SELECTS ================= */}
        {tab === 'selects' && (
          <div className="card">
            <div className="card-header">
              <h3>四色精選帶（A/B-Roll ＋ 3 分鐘場景分群）</h3>
              {activeProjectId && (
                <button
                  className="secondary"
                  style={{ fontSize: 12 }}
                  onClick={async () => {
                    try {
                      await apiFetch(`/api/projects/${activeProjectId}/reanalyze`, { method: 'POST' });
                      notify('已啟動 4 階段深度分析（自然切片/水平線/空地雜景/3分鐘分群/運鏡色溫）');
                      loadProjectDetail(activeProjectId);
                    } catch (e: any) {
                      notify(e.message);
                    }
                  }}
                >
                  ⚡ 重新 4 階段深度分析
                </button>
              )}
            </div>

            {latestAnalyzeJob && (latestAnalyzeJob.status === 'running' || latestAnalyzeJob.status === 'queued') && (
              <div style={{ marginBottom: 12, padding: '10px 12px', borderRadius: 11, background: 'var(--bg-elev)', border: '1px solid var(--teal)', fontSize: 12 }}>
                <div className="row" style={{ justifyContent: 'space-between' }}>
                  <span>⏳ {latestAnalyzeJob.message}</span>
                  <strong>{Math.round(latestAnalyzeJob.progress * 100)}%</strong>
                </div>
                <div className="progress-bar-wrap">
                  <div className="progress-bar-fill" style={{ width: `${Math.round(latestAnalyzeJob.progress * 100)}%` }} />
                </div>
              </div>
            )}

            <div className="row" style={{ marginBottom: 8, gap: 6 }}>
              {['all', 'red', 'blue', 'green', 'yellow'].map((c) => (
                <button key={c} className={`pill ${colorFilter === c ? 'active' : ''}`} onClick={() => setColorFilter(c)}>
                  {c === 'all' ? `全部 (${selects.length})` : COLOR_LABELS[c]}
                </button>
              ))}
            </div>

            <div className="row" style={{ marginBottom: 14, gap: 6, justifyContent: 'space-between' }}>
              <div className="row" style={{ gap: 6 }}>
                <button
                  className={`pill ${highScoreOnly ? 'active' : ''}`}
                  onClick={() => setHighScoreOnly((v) => !v)}
                  title="只顯示精彩度／畫質評分 ≥ 70 分的精華片段"
                >
                  ⭐ 只看高分 (≥70分)
                </button>
                {uniqueDays.length > 0 && (
                  <>
                    <button
                      className={`pill ${selectsDayFilter === 'all' ? 'active' : ''}`}
                      onClick={() => setSelectsDayFilter('all')}
                    >
                      全部天數
                    </button>
                    {uniqueDays.map((d) => (
                      <button
                        key={d}
                        className={`pill ${selectsDayFilter === String(d) ? 'active' : ''}`}
                        onClick={() => setSelectsDayFilter(String(d))}
                      >
                        Day {d}
                      </button>
                    ))}
                  </>
                )}
              </div>
              <div className="row" style={{ gap: 8 }}>
                <span className="muted">顯示 {filteredSelects.length} / {selects.length} 段</span>
                <select
                  style={{ width: 'auto', padding: '4px 10px', fontSize: 12 }}
                  value={selectsSort}
                  onChange={(e) => setSelectsSort(e.target.value as 'default' | 'score')}
                >
                  <option value="default">預設時間順序</option>
                  <option value="score">精彩度由高到低</option>
                </select>
              </div>
            </div>

            {filteredSelects.length === 0 ? (
              <p className="muted">尚無精選片段，請先至「專案與上傳」匯入旅遊影片。</p>
            ) : (
              <div className="media-grid">
                {filteredSelects.map((s) => (
                  <div key={s.id} className="select-card" style={{ opacity: s.excluded ? 0.42 : 1 }}>
                    <div style={{ position: 'relative', cursor: 'pointer' }} onClick={() => setPeekClip(s)}>
                      <img src={authMediaUrl(`/api/media/thumb/${s.id}`)} alt={s.original_name} loading="lazy" />
                      <span
                        style={{
                          position: 'absolute',
                          bottom: 6,
                          right: 6,
                          background: 'rgba(9,11,16,0.82)',
                          color: '#fff',
                          fontSize: 11,
                          fontWeight: 600,
                          padding: '3px 8px',
                          borderRadius: 999,
                        }}
                      >
                        ▶ 偷看
                      </span>
                    </div>
                    <div className="select-card-body">
                      <div className="row" style={{ gap: 5, marginBottom: 4 }}>
                        <span className={`tag-dot tag-${s.color_tag}`} />
                        <strong>{s.in_sec}s–{s.out_sec}s</strong>
                        {s.roll_type && <span className={`badge ${s.roll_type === 'A' ? 'roll-a' : 'roll-b'}`}>{s.roll_type}-Roll</span>}
                        {s.cluster_id ? <span className="muted">#C{s.cluster_id}</span> : null}
                      </div>
                      <div className="muted" style={{ marginBottom: 8 }}>{s.summary}</div>
                      <div className="row">
                        <button
                          className="secondary"
                          style={{ padding: '4px 8px', fontSize: 11, borderColor: s.must_include ? 'var(--yellow)' : undefined }}
                          onClick={() => handleToggleSelect(s, { must_include: !s.must_include, excluded: false })}
                        >
                          {s.must_include ? '★ 必用' : '☆ 必用'}
                        </button>
                        <button
                          className="secondary"
                          style={{ padding: '4px 8px', fontSize: 11 }}
                          onClick={() => handleToggleSelect(s, { excluded: !s.excluded })}
                        >
                          {s.excluded ? '恢復' : '排除'}
                        </button>
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {/* ================= TAB 3: PRO STUDIO WORKBENCH ================= */}
        {tab === 'director' && (
          <>
            <div className="workbench-top">
              {/* LEFT: LIVE WYSIWYG EDIT PREVIEW MONITOR & EXPORT BAR */}
              <div className="card" style={{ marginBottom: 0 }}>
                <LivePreviewMonitor
                  projectId={activeProjectId}
                  timeline={timeline}
                  aspectRatio={aspectRatio}
                  catalogs={catalogs}
                  selectedClipIdx={safeClipIdx}
                  selectedOverlayId={selectedOverlayId}
                  onSelectOverlay={(id) => {
                    setSelectedOverlayId(id);
                    setInspectorTab('audio');
                    setAudioSection('overlays');
                  }}
                  onUpdateTimeline={handleSaveTimeline}
                  latestFastJob={latestFastJob}
                  isRenderingNow={isRenderingNow}
                  fastVideoUrl={fastPreviewUrl}
                  onTriggerFastPreview={() => handleRender('fast_480p')}
                  onLoadFastVideo={() =>
                    setFastPreviewUrl(
                      authMediaUrl(`/api/media/render/${activeProjectId}/fast_480p/final`) +
                        `${authMediaUrl('').includes('?') ? '&' : '?'}t=${Date.now()}`
                    )
                  }
                  timelineDirtySinceRender={timelineDirtySinceRender}
                  preferredStyleView={inspectorTab === 'color' || inspectorTab === 'audio'}
                />

                {/* Live Render Progress */}
                {latestRenderJob && (
                  <div style={{ marginTop: 12, padding: '10px 12px', borderRadius: 11, background: 'var(--bg-elev)', border: `1px solid ${latestRenderJob.status === 'failed' ? '#dc2626' : 'var(--border)'}`, fontSize: 12 }}>
                    <div className="row" style={{ justifyContent: 'space-between' }}>
                      <span>
                        <strong>
                          {latestRenderJob.status === 'running' || latestRenderJob.status === 'queued'
                            ? '⏳ 算圖進行中：'
                            : latestRenderJob.status === 'completed'
                            ? '✅ 算圖完成：'
                            : '❌ 算圖失敗：'}
                        </strong>
                        {latestRenderJob.message}
                      </span>
                      <strong>{Math.round(latestRenderJob.progress * 100)}%</strong>
                    </div>
                    {(latestRenderJob.status === 'running' || latestRenderJob.status === 'queued') && (
                      <div className="progress-bar-wrap">
                        <div className="progress-bar-fill" style={{ width: `${Math.round(latestRenderJob.progress * 100)}%` }} />
                      </div>
                    )}
                  </div>
                )}

                {/* Unified Preview vs Export Action Bar (Res + FPS + Bitrate integrated inline!) */}
                <div className="row" style={{ marginTop: 12, gap: 6 }}>
                  <button className="teal-btn" disabled={!timeline || isRenderingNow} onClick={() => handleRender('fast_480p')}>
                    ⚡ 480p 速看
                  </button>
                  <div className="export-combo">
                    <select
                      value={exportRes}
                      onChange={(e) => setExportRes(e.target.value as 'preview_1080p' | 'final_4k')}
                      aria-label="匯出解析度"
                    >
                      <option value="preview_1080p">1080p</option>
                      <option value="final_4k">4K</option>
                    </select>
                    <select
                      value={exportFps}
                      onChange={(e) => setExportFps(Number(e.target.value) as 30 | 60)}
                      aria-label="輸出幀率"
                    >
                      <option value={30}>30fps</option>
                      <option value={60}>60fps</option>
                    </select>
                    <select
                      value={bitrateQuality}
                      onChange={(e) => setBitrateQuality(Number(e.target.value))}
                      aria-label="位元率品質"
                    >
                      <option value={50}>省空間 (50)</option>
                      <option value={70}>高畫質 (70)</option>
                      <option value={90}>極致 (90)</option>
                    </select>
                    <button
                      disabled={!timeline || isRenderingNow}
                      onClick={() => handleRender(exportRes)}
                    >
                      🎬 匯出成片
                    </button>
                  </div>
                  <button
                    className="secondary"
                    disabled={!timeline}
                    onClick={async () => {
                      try {
                        const res = await apiFetch(`/api/projects/${activeProjectId}/cover/generate`, { method: 'POST' });
                        setCoverStamp(Date.now());
                        notify(`已自動挑選最佳封面（來源：${res.source_clip}）`);
                      } catch (e: any) {
                        notify(e.message);
                      }
                    }}
                  >
                    🖼️ 挑封面
                  </button>
                  <button
                    className={`pill ${exportDualAspect ? 'active' : ''}`}
                    style={{ fontSize: 12 }}
                    onClick={() => setExportDualAspect((v) => !v)}
                    title="匯出成片時自動同步產出 9:16 直式與 16:9 橫式雙版本"
                  >
                    {exportDualAspect ? '✓ 9:16+16:9 雙比例' : '雙比例同出'}
                  </button>
                  {undoCount > 0 && (
                    <button className="secondary" style={{ padding: '6px 9px', fontSize: 12 }} onClick={handleUndoTimeline} title="復原上一步">
                      ↩
                    </button>
                  )}
                  {redoCount > 0 && (
                    <button className="secondary" style={{ padding: '6px 9px', fontSize: 12 }} onClick={handleRedoTimeline} title="重做">
                      ↪
                    </button>
                  )}
                </div>

                {/* Direct Download Links for Completed 1080p / 4K Exports */}
                {(latestPreviewJob || latest4kJob) && (
                  <div className="row" style={{ marginTop: 8, gap: 12, fontSize: 12 }}>
                    {latestPreviewJob && (
                      <>
                        <a href={authMediaUrl(`/api/media/render/${activeProjectId}/preview_1080p/final`)} style={{ color: 'var(--teal)', fontWeight: 600 }}>
                          ⬇ 下載 1080p 成片
                        </a>
                        <a href={authMediaUrl(`/api/media/render/${activeProjectId}/preview_1080p/clean`)} style={{ color: 'var(--muted)' }}>
                          ⬇ 1080p 無字版
                        </a>
                      </>
                    )}
                    {latest4kJob && (
                      <>
                        <a href={authMediaUrl(`/api/media/render/${activeProjectId}/final_4k/final`)} style={{ color: 'var(--teal)', fontWeight: 600 }}>
                          ⬇ 下載 4K 成片
                        </a>
                        <a href={authMediaUrl(`/api/media/render/${activeProjectId}/final_4k/clean`)} style={{ color: 'var(--muted)' }}>
                          ⬇ 4K 無字版
                        </a>
                      </>
                    )}
                  </div>
                )}

                {coverStamp > 0 && (
                  <div className="row" style={{ marginTop: 12, gap: 14, alignItems: 'flex-start' }}>
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                      <div className="muted">Reels 9:16 封面</div>
                      <img
                        src={`${authMediaUrl(`/api/media/cover/${activeProjectId}/9x16`)}${authMediaUrl('').includes('?') ? '&' : '?'}t=${coverStamp}`}
                        alt="9:16 cover"
                        style={{ height: 155, borderRadius: 10, border: '1px solid var(--border)' }}
                      />
                      <a
                        href={authMediaUrl(`/api/media/cover/${activeProjectId}/9x16`)}
                        download={`${activeProjectId}_cover_9x16.jpg`}
                        style={{
                          display: 'inline-block',
                          textAlign: 'center',
                          padding: '6px 10px',
                          borderRadius: 8,
                          background: 'var(--card-2)',
                          border: '1px solid var(--teal)',
                          color: 'var(--teal)',
                          fontSize: 12,
                          fontWeight: 600,
                          textDecoration: 'none',
                        }}
                      >
                        ⬇ 下載 9:16 封面
                      </a>
                    </div>
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                      <div className="muted">IG 3:4 網格封面</div>
                      <img
                        src={`${authMediaUrl(`/api/media/cover/${activeProjectId}/3x4`)}${authMediaUrl('').includes('?') ? '&' : '?'}t=${coverStamp}`}
                        alt="3:4 cover"
                        style={{ height: 155, borderRadius: 10, border: '1px solid var(--border)' }}
                      />
                      <a
                        href={authMediaUrl(`/api/media/cover/${activeProjectId}/3x4`)}
                        download={`${activeProjectId}_cover_3x4.jpg`}
                        style={{
                          display: 'inline-block',
                          textAlign: 'center',
                          padding: '6px 10px',
                          borderRadius: 8,
                          background: 'var(--card-2)',
                          border: '1px solid var(--teal)',
                          color: 'var(--teal)',
                          fontSize: 12,
                          fontWeight: 600,
                          textDecoration: 'none',
                        }}
                      >
                        ⬇ 下載 3:4 封面
                      </a>
                    </div>
                  </div>
                )}
              </div>

              {/* RIGHT: 3-TAB PRO INSPECTOR PANEL */}
              <div className="card" style={{ marginBottom: 0 }}>
                <div className="seg-tabs">
                  <button className={inspectorTab === 'brain' ? 'active' : ''} onClick={() => setInspectorTab('brain')}>🤖 AI 導演</button>
                  <button className={inspectorTab === 'color' ? 'active' : ''} onClick={() => setInspectorTab('color')}>🎨 20 種濾鏡</button>
                  <button className={inspectorTab === 'audio' ? 'active' : ''} onClick={() => setInspectorTab('audio')}>🎵 音樂與字幕</button>
                </div>

                {/* INSPECTOR 1: AI DIRECTOR (Streamlined Core 4 + Collapsible Advanced) */}
                {inspectorTab === 'brain' && (
                  <>
                    <div className="grid-2">
                      <div>
                        <div className="muted">影片題材公式</div>
                        <select value={contentTheme} onChange={(e) => setContentTheme(e.target.value as any)}>
                          {(catalogs?.themes || []).map((th) => (
                            <option key={th.id} value={th.id}>{th.label}</option>
                          ))}
                        </select>
                      </div>
                      <div>
                        <div className="muted">單一核心情緒</div>
                        <select value={emotion} onChange={(e) => setEmotion(e.target.value as any)}>
                          {(catalogs?.emotions || []).map((em) => (
                            <option key={em.id} value={em.id}>{em.label}</option>
                          ))}
                        </select>
                      </div>
                      <div>
                        <div className="muted">畫面比例</div>
                        <select
                          value={aspectRatio}
                          onChange={(e) => {
                            const nextAr = e.target.value as '9:16' | '16:9';
                            setAspectRatio(nextAr);
                            if (timeline) {
                              handleSaveTimeline({ ...timeline, aspect_ratio: nextAr });
                            }
                          }}
                        >
                          <option value="9:16">9:16 直式 Reels</option>
                          <option value="16:9">16:9 橫式電影 Vlog</option>
                        </select>
                      </div>
                      <div>
                        <div className="muted">期望時長（秒）</div>
                        <input type="number" min={10} max={600} value={targetSec} onChange={(e) => setTargetSec(Number(e.target.value))} />
                      </div>
                    </div>

                    <div className="row" style={{ marginTop: 8 }}>
                      {[15, 30, 60, 90, 180].map((s) => (
                        <button key={s} className={`pill ${targetSec === s ? 'active' : ''}`} onClick={() => setTargetSec(s)}>
                          {s >= 60 && s % 60 === 0 ? `${s / 60}分` : `${s}s`}
                        </button>
                      ))}
                      <button
                        className="collapse-trigger"
                        style={{ marginLeft: 'auto' }}
                        onClick={() => setShowAdvancedDirector((v) => !v)}
                      >
                        ⚙️ 進階導演設定{showAdvancedDirector ? ' ▲' : ' ▼'}
                      </button>
                    </div>

                    {showAdvancedDirector && (
                      <div className="collapse-box">
                        <div className="grid-2">
                          <div>
                            <div className="muted">開場敘事方式</div>
                            <select value={hookStyle} onChange={(e) => setHookStyle(e.target.value)}>
                              <option value="chronological">自然順敘開場（不倒敘）</option>
                              <option value="establishing_wide">大遠景開場（先交代地點）</option>
                              <option value="visual">倒敘神畫面開場</option>
                              <option value="montage_teaser">快閃精華預告開場</option>
                              <option value="story">懸念反差字幕開場</option>
                              <option value="asmr">純粹環境音沉浸開場</option>
                            </select>
                          </div>
                          <div>
                            <div className="muted">剪輯節奏密度</div>
                            <select value={pacingDensity} onChange={(e) => setPacingDensity(e.target.value)}>
                              <option value="ultra_slow">極致慢旅（電影長鏡）</option>
                              <option value="relaxed">舒緩呼吸感</option>
                              <option value="balanced">平衡標準（快慢對比）</option>
                              <option value="dynamic">動感快剪</option>
                              <option value="music_driven">純音樂能量驅動（副歌自動加速）</option>
                            </select>
                          </div>
                          <div>
                            <div className="muted">音樂轉場策略</div>
                            <select value={transitionStyle} onChange={(e) => setTransitionStyle(e.target.value as any)}>
                              <option value="energy_peaks">音樂能量重拍轉場</option>
                              <option value="hard_cut_focus">純粹克制硬切</option>
                              <option value="cinematic_dissolve">柔和電影淡化</option>
                            </select>
                          </div>
                          <div>
                            <div className="muted">每日增量剪輯</div>
                            <select value={dayFilter} onChange={(e) => setDayFilter(e.target.value)}>
                              <option value="all">全部旅遊素材</option>
                              {uniqueDays.map((d) => (
                                <option key={d} value={String(d)}>只剪 Day {d} 精華</option>
                              ))}
                            </select>
                          </div>
                        </div>

                        <div className="row" style={{ marginTop: 10, gap: 6 }}>
                          <label className="check-chip">
                            <input
                              type="checkbox"
                              checked={kenBurns}
                              onChange={(e) => {
                                setKenBurns(e.target.checked);
                                if (timeline) handleSaveTimeline({ ...timeline, ken_burns_enabled: e.target.checked });
                              }}
                            />
                            電影微推進
                          </label>
                          <label className="check-chip">
                            <input
                              type="checkbox"
                              checked={cinemaBookends}
                              onChange={(e) => {
                                setCinemaBookends(e.target.checked);
                                if (timeline) handleSaveTimeline({ ...timeline, cinema_bookends_enabled: e.target.checked });
                              }}
                            />
                            片頭尾淡出入
                          </label>
                          <label className="check-chip">
                            <input
                              type="checkbox"
                              checked={autoColorMatch}
                              onChange={(e) => {
                                setAutoColorMatch(e.target.checked);
                                if (timeline) handleSaveTimeline({ ...timeline, auto_color_match_enabled: e.target.checked });
                              }}
                            />
                            跨鏡對色
                          </label>
                          <label className="check-chip"><input type="checkbox" checked={usePrefMemory} onChange={(e) => setUsePrefMemory(e.target.checked)} />審美記憶</label>
                          <label className="check-chip"><input type="checkbox" checked={offlineMode} onChange={(e) => setOfflineMode(e.target.checked)} />純離線</label>
                        </div>
                      </div>
                    )}

                    <button className="teal-btn" style={{ width: '100%', marginTop: 12, padding: '11px 16px' }} onClick={handleRunDirector}>
                      ✨ 啟動 AI 專業剪輯大腦（自動初剪）
                    </button>
                  </>
                )}

                {/* INSPECTOR 2: 20 VISUAL LUT SWATCHES */}
                {inspectorTab === 'color' && (
                  !timeline ? (
                    <p className="muted">請先點擊「AI 導演 → 啟動 AI 專業剪輯大腦」產生時間軸。</p>
                  ) : (
                    <>
                      <div className="row" style={{ marginBottom: 10 }}>
                        {lutCategories.map((cat) => (
                          <button key={cat} className={`pill ${lutCategory === cat ? 'active' : ''}`} onClick={() => setLutCategory(cat)}>
                            {cat}
                          </button>
                        ))}
                      </div>
                      <div style={{ marginBottom: 10 }}>
                        <div className="muted">濾鏡強度：<strong>{Math.round(timeline.lut_intensity * 100)}%</strong></div>
                        <input
                          type="range"
                          min={0}
                          max={1}
                          step={0.05}
                          value={timeline.lut_intensity}
                          onChange={(e) => handleSaveTimeline({ ...timeline, lut_intensity: Number(e.target.value) })}
                        />
                      </div>
                      <div className="lut-grid scroller">
                        {(catalogs?.luts || [])
                          .filter((l) => lutCategory === '全部' || l.category === lutCategory)
                          .map((l) => (
                            <button
                              key={l.id}
                              className={`lut-swatch ${timeline.lut_id === l.id ? 'active' : ''}`}
                              onClick={() => {
                                handleSaveTimeline({ ...timeline, lut_id: l.id });
                                notify(`已切換濾鏡：${l.name}`);
                              }}
                              title={l.desc}
                            >
                              {activeClip ? (
                                <div className="lut-preview-photo">
                                  <img
                                    src={authMediaUrl(`/api/media/thumb/${activeClip.select_id}`)}
                                    alt={l.name}
                                    loading="lazy"
                                    style={{ filter: LUT_CSS_FALLBACK[l.id] || 'none' }}
                                  />
                                </div>
                              ) : (
                                <div className="lut-preview-bar" style={{ background: LUT_SWATCH_GRADIENTS[l.id] || 'var(--accent)' }} />
                              )}
                              <div className="lut-label">{l.name}</div>
                            </button>
                          ))}
                      </div>
                    </>
                  )
                )}

                {/* INSPECTOR 3: MUSIC, SUBTITLES, FONTS & VOICEOVER */}
                {inspectorTab === 'audio' && (
                  !timeline ? (
                    <p className="muted">請先點擊「AI 導演 → 啟動 AI 專業剪輯大腦」產生時間軸。</p>
                  ) : (
                    <TextAudioInspector
                      timeline={timeline}
                      musicList={musicList}
                      catalogs={catalogs}
                      section={audioSection}
                      onChangeSection={setAudioSection}
                      selectedOverlayId={selectedOverlayId}
                      onSelectOverlay={setSelectedOverlayId}
                      onUpdateTimeline={handleSaveTimeline}
                      onSnapBeats={handleSnapBeats}
                      snappingBeats={snappingBeats}
                      onNotify={notify}
                    />
                  )
                )}
              </div>
            </div>

            {/* BOTTOM FULL-WIDTH INTERACTIVE FILMSTRIP TIMELINE */}
            {timeline && timeline.clips.length > 0 && (
              <TimelineFilmstrip
                timeline={timeline}
                selects={selects}
                catalogs={catalogs}
                selectedClipIdx={safeClipIdx}
                onClickClip={(idx) => {
                  setSelectedClipIdx(idx);
                  setTrimModalOpen(true);
                }}
                onUpdateTimeline={handleSaveTimeline}
                onNotify={notify}
              />
            )}

            {/* CLIP PREVIEW & TRIM MODAL */}
            {trimModalOpen && timeline && activeClip && (
              <ClipTrimModal
                clip={activeClip}
                clipIndex={safeClipIdx}
                totalClips={timeline.clips.length}
                siblings={selects.filter(
                  (s) =>
                    !s.excluded &&
                    ((activeClip.cluster_id && s.cluster_id === activeClip.cluster_id) ||
                      s.asset_id === activeClip.asset_id)
                )}
                catalogs={catalogs}
                onClose={() => setTrimModalOpen(false)}
                onUpdateClip={(patch) => {
                  const clips = [...timeline.clips];
                  clips[safeClipIdx] = { ...activeClip, ...patch };
                  handleSaveTimeline({ ...timeline, clips });
                }}
                onSyncColorToScene={() => {
                  const gid = activeClip.cluster_id || 0;
                  let count = 0;
                  const clips = timeline.clips.map((c) => {
                    const match = gid > 0 ? c.cluster_id === gid : c.asset_id === activeClip.asset_id;
                    if (!match) return c;
                    count += 1;
                    return {
                      ...c,
                      exposure: activeClip.exposure || 0,
                      contrast: activeClip.contrast || 0,
                      warmth: activeClip.warmth || 0,
                      locked: true,
                    };
                  });
                  handleSaveTimeline({ ...timeline, clips });
                  notify(`✨ 已將本鏡調色同步套用至同景點共 ${count} 顆鏡頭！`);
                }}
                onSwapBackup={(nextSel) => {
                  const clips = [...timeline.clips];
                  clips[safeClipIdx] = {
                    ...activeClip,
                    select_id: nextSel.id,
                    asset_id: nextSel.asset_id,
                    original_name: nextSel.original_name,
                    in_sec: nextSel.in_sec,
                    out_sec: nextSel.out_sec,
                    duration_sec: nextSel.duration_sec,
                    color_tag: nextSel.color_tag,
                    shot_scale: nextSel.shot_scale,
                    roll_type: nextSel.roll_type || activeClip.roll_type,
                    ends_with_settle: Boolean(nextSel.ends_with_settle),
                    locked: true,
                    reason: `已切換同景點備用鏡 (#C${activeClip.cluster_id || 0})`,
                  };
                  handleSaveTimeline({ ...timeline, clips });
                  notify(`已換鏡：${nextSel.original_name} (${nextSel.in_sec}s→${nextSel.out_sec}s)`);
                }}
                onMovePrev={() => {
                  if (safeClipIdx <= 0) return;
                  const clips = [...timeline.clips];
                  [clips[safeClipIdx - 1], clips[safeClipIdx]] = [clips[safeClipIdx], clips[safeClipIdx - 1]];
                  handleSaveTimeline({ ...timeline, clips });
                  setSelectedClipIdx(safeClipIdx - 1);
                }}
                onMoveNext={() => {
                  if (safeClipIdx >= timeline.clips.length - 1) return;
                  const clips = [...timeline.clips];
                  [clips[safeClipIdx], clips[safeClipIdx + 1]] = [clips[safeClipIdx + 1], clips[safeClipIdx]];
                  handleSaveTimeline({ ...timeline, clips });
                  setSelectedClipIdx(safeClipIdx + 1);
                }}
                onToggleLock={() => {
                  const nextLocked = !activeClip.locked;
                  const clips = [...timeline.clips];
                  clips[safeClipIdx] = { ...activeClip, locked: nextLocked };
                  handleSaveTimeline({ ...timeline, clips });
                  if (nextLocked && usePrefMemory) {
                    apiFetch(`/api/projects/${activeProjectId}/feedback`, {
                      method: 'POST',
                      body: JSON.stringify({ select_id: activeClip.select_id, action: 'keep' }),
                    }).catch(() => {});
                  }
                }}
                onRemove={() => {
                  const clips = timeline.clips.filter((_, i) => i !== safeClipIdx);
                  handleSaveTimeline({ ...timeline, clips });
                  if (usePrefMemory) {
                    apiFetch(`/api/projects/${activeProjectId}/feedback`, {
                      method: 'POST',
                      body: JSON.stringify({ select_id: activeClip.select_id, action: 'remove' }),
                    }).catch(() => {});
                  }
                  setSelectedClipIdx(Math.max(0, safeClipIdx - 1));
                  setTrimModalOpen(false);
                  notify(`已移除鏡頭 #${safeClipIdx + 1}（已溫和記錄審美偏好）`);
                }}
              />
            )}
          </>
        )}

        {/* ================= TAB 4: SYSTEM & MAINTENANCE ================= */}
        {tab === 'system' && (
          <div style={{ maxWidth: 920, margin: '0 auto' }}>
            {sysInfo && (
              <div className="card">
                <div className="card-header">
                  <h3>💻 硬體加速、硬碟空間與系統維護</h3>
                  <span className="badge">{sysInfo.encoder?.codec} ({sysInfo.encoder?.mode})</span>
                </div>
                <div className="grid-3" style={{ marginBottom: 14 }}>
                  <div className="stat-tile">
                    <div className="muted">原片 / 標準化</div>
                    <div className="stat-val">{(sysInfo.storage_mb?.uploads_and_normalized / 1024).toFixed(2)} GB</div>
                  </div>
                  <div className="stat-tile">
                    <div className="muted">Proxy 暫存（可清理）</div>
                    <div className="stat-val" style={{ color: 'var(--amber)' }}>{sysInfo.storage_mb?.proxies_and_temp} MB</div>
                  </div>
                  <div className="stat-tile">
                    <div className="muted">已輸出成片</div>
                    <div className="stat-val" style={{ color: 'var(--teal)' }}>{sysInfo.storage_mb?.renders} MB</div>
                  </div>
                </div>
                <div className="muted" style={{ marginBottom: 8 }}>
                  資料存放路徑（DATA_DIR） · 編碼降級鏈：{(sysInfo.encoder?.available_modes || []).join(' → ')}
                </div>
                <div className="row" style={{ marginBottom: 10 }}>
                  {(sysInfo.drives || []).map((d: any) => (
                    <button key={d.drive} className="pill" onClick={() => setNewDrivePath(d.recommended_path)}>
                      {d.drive}（剩餘 {d.free_gb} GB）
                    </button>
                  ))}
                </div>
                <div className="row" style={{ marginBottom: 14 }}>
                  <input style={{ flex: 1 }} value={newDrivePath} onChange={(e) => setNewDrivePath(e.target.value)} />
                  <button
                    className="secondary"
                    onClick={async () => {
                      try {
                        const res = await apiFetch('/api/system/switch-data-dir', {
                          method: 'POST',
                          body: JSON.stringify({ new_data_dir: newDrivePath }),
                        });
                        notify(res.message);
                        loadSystemInfo();
                      } catch (e: any) {
                        notify(e.message);
                      }
                    }}
                  >
                    切換硬碟
                  </button>
                </div>
                <div className="row">
                  <button
                    className="danger"
                    onClick={async () => {
                      const res = await apiFetch('/api/system/cleanup-proxies', { method: 'POST' });
                      notify(`${res.message}（釋放 ${res.freed_mb} MB）`);
                      loadSystemInfo();
                    }}
                  >
                    🧹 一鍵清 Proxy 暫存
                  </button>
                  <button
                    className="secondary"
                    onClick={async () => {
                      const res = await apiFetch('/api/system/preferences', { method: 'DELETE' });
                      notify(res.message);
                    }}
                  >
                    重置個人審美記憶
                  </button>
                  <button
                    className="secondary"
                    disabled={downloadingFonts}
                    onClick={async () => {
                      setDownloadingFonts(true);
                      try {
                        await apiFetch<any>('/api/system/fonts/download', { method: 'POST' });
                        const cats = await apiFetch<Catalogs>('/api/system/catalogs');
                        setCatalogs(cats);
                        notify(`字體包同步完成！已內建 ${(cats.fonts || []).filter((f) => f.installed).length}/${(cats.fonts || []).length} 款字體`);
                      } catch (e: any) {
                        notify(e.message || '字體下載失敗');
                      } finally {
                        setDownloadingFonts(false);
                      }
                    }}
                  >
                    {downloadingFonts ? '⏳ 同步字體包中...' : '⬇ 補齊內建 20 款字體包'}
                  </button>
                </div>
              </div>
            )}

            {/* Collapsible Mobile / Tailscale Remote Pairing Drawer */}
            <div className="card">
              <div
                className="card-header"
                style={{ marginBottom: showRemotePairing ? 12 : 0, cursor: 'pointer' }}
                onClick={() => setShowRemotePairing((v) => !v)}
              >
                <div className="row" style={{ gap: 8 }}>
                  <h3>📱 手機遠端連線與配對（Tailscale）</h3>
                  <span className="muted">僅在用手機遠端連回本機時需要設定</span>
                </div>
                <button className="collapse-trigger" type="button">
                  {showRemotePairing ? '收合 ▲' : '展開設定 ▼'}
                </button>
              </div>

              {showRemotePairing && (
                <div className="grid-2" style={{ gap: 14, alignItems: 'start' }}>
                  <div className="collapse-box" style={{ marginTop: 0 }}>
                    <div style={{ fontWeight: 600, fontSize: 13, marginBottom: 6 }}>運算主機位址</div>
                    <div className="muted" style={{ marginBottom: 8 }}>
                      同機操作請留空；手機透過 Tailscale 連線時輸入主機位址。
                    </div>
                    <div className="row">
                      <input style={{ flex: 1 }} value={hostInput} onChange={(e) => setHostInput(e.target.value)} placeholder="留空代表目前主機" />
                      <button
                        onClick={() => {
                          saveHostUrl(hostInput);
                          notify('已更新運算主機位址');
                          loadBootstrap();
                        }}
                      >
                        儲存主機
                      </button>
                    </div>
                  </div>

                  <div className="collapse-box" style={{ marginTop: 0 }}>
                    <div style={{ fontWeight: 600, fontSize: 13, marginBottom: 6 }}>一次性 QR Code 配對</div>
                    <div className="row" style={{ marginBottom: 10 }}>
                      <button
                        className="teal-btn"
                        onClick={async () => {
                          try {
                            const res = await apiFetch('/api/system/pairing/create', { method: 'POST' });
                            setQrData(res);
                          } catch (e: any) {
                            notify(e.message);
                          }
                        }}
                      >
                        產生一次性手機配對 QR（限本機）
                      </button>
                    </div>
                    {qrData && (
                      <div style={{ textAlign: 'center', marginBottom: 10 }}>
                        <img src={qrData.qr_png_data_url} alt="QR" style={{ width: 150, borderRadius: 10 }} />
                        <div className="muted" style={{ marginTop: 4 }}>5 分鐘單次配對碼：<code>{qrData.code}</code></div>
                      </div>
                    )}
                    <div className="row">
                      <input
                        style={{ flex: 1 }}
                        placeholder="手機端輸入配對碼"
                        value={pairCodeInput}
                        onChange={(e) => setPairCodeInput(e.target.value)}
                      />
                      <button
                        className="secondary"
                        onClick={async () => {
                          try {
                            const res = await apiFetch('/api/system/pairing/exchange', {
                              method: 'POST',
                              body: JSON.stringify({ code: pairCodeInput, device_name: 'OPPO Find X8' }),
                            });
                            saveToken(res.token);
                            setPairCodeInput('');
                            notify('手機安全配對成功！');
                            loadBootstrap();
                          } catch (e: any) {
                            notify(e.message);
                          }
                        }}
                      >
                        完成配對
                      </button>
                    </div>
                    {getSavedToken() && <div className="muted" style={{ marginTop: 6 }}>✓ 此裝置已持有短效安全憑證</div>}
                  </div>
                </div>
              )}
            </div>
          </div>
        )}
      </main>

      {/* SELECTS PEEK VIDEO PREVIEW MODAL */}
      {peekClip && (
        <div
          style={{
            position: 'fixed',
            inset: 0,
            zIndex: 60,
            background: 'rgba(5, 7, 12, 0.86)',
            backdropFilter: 'blur(8px)',
            display: 'grid',
            placeItems: 'center',
            padding: 16,
          }}
          onClick={() => setPeekClip(null)}
        >
          <div
            className="card"
            style={{ width: '100%', maxWidth: 640, margin: 0, borderColor: 'var(--teal)' }}
            onClick={(e) => e.stopPropagation()}
          >
            <div className="card-header">
              <h3>▶ 精選片段預覽：{peekClip.original_name}</h3>
              <button className="secondary" style={{ padding: '4px 10px' }} onClick={() => setPeekClip(null)}>✕ 關閉</button>
            </div>
            <div className="muted" style={{ marginBottom: 8 }}>
              區間：{peekClip.in_sec}s → {peekClip.out_sec}s（{peekClip.duration_sec}s）｜{peekClip.summary}
            </div>
            <video
              key={peekClip.id}
              src={`${authMediaUrl(`/api/media/proxy/${peekClip.asset_id}`)}#t=${peekClip.in_sec},${peekClip.out_sec}`}
              controls
              autoPlay
              playsInline
              style={{ width: '100%', maxHeight: 380, borderRadius: 10, background: '#000' }}
              onLoadedMetadata={(e) => {
                e.currentTarget.currentTime = peekClip.in_sec;
              }}
              onTimeUpdate={(e) => {
                if (e.currentTarget.currentTime >= peekClip.out_sec) {
                  e.currentTarget.currentTime = peekClip.in_sec;
                }
              }}
            />
            <div className="row" style={{ marginTop: 12, justifyContent: 'flex-end' }}>
              <button
                className="teal-btn"
                onClick={() => {
                  handleToggleSelect(peekClip, { must_include: !peekClip.must_include, excluded: false });
                  setPeekClip({ ...peekClip, must_include: peekClip.must_include ? 0 : 1, excluded: 0 });
                }}
              >
                {peekClip.must_include ? '★ 已標記必用' : '☆ 設為必用'}
              </button>
              <button
                className="danger"
                onClick={() => {
                  handleToggleSelect(peekClip, { excluded: !peekClip.excluded, must_include: false });
                  setPeekClip(null);
                }}
              >
                {peekClip.excluded ? '恢復此片段' : '🚫 排除此片段'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* MOBILE BOTTOM NAV */}
      <nav className="bottom-nav">
        <button className={tab === 'projects' ? 'active' : ''} onClick={() => setTab('projects')}>📁 專案</button>
        <button className={tab === 'selects' ? 'active' : ''} onClick={() => setTab('selects')}>🎞️ 精選</button>
        <button className={tab === 'director' ? 'active' : ''} onClick={() => setTab('director')}>🎬 剪輯台</button>
        <button className={tab === 'system' ? 'active' : ''} onClick={() => setTab('system')}>🛡️ 系統</button>
      </nav>
    </div>
  );
}

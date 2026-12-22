import React, { useEffect, useState } from 'react';
import {
  apiFetch,
  authMediaUrl,
  getHostUrl,
  getSavedToken,
  saveHostUrl,
  saveToken,
  uploadFileChunked,
} from './api';
import { Catalogs, JobItem, MediaAsset, Project, SelectClip, TextOverlayLayer, TimelineDocument } from './types';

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
  const [lutCategory, setLutCategory] = useState<string>('全部');
  const [fontCategory, setFontCategory] = useState<string>('全部');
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
  const [exportFps, setExportFps] = useState<30 | 60>(30);
  const [bitrateQuality, setBitrateQuality] = useState<number>(70);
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
  const [coverStamp, setCoverStamp] = useState<number>(0);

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
      if (projs.length > 0 && !activeProjectId) {
        setActiveProjectId(projs[0].id);
      } else if (projs.length === 0) {
        setTab('projects');
      }
    } catch (e: any) {
      notify(e.message || '連線失敗，請先於「系統資安」頁完成裝置配對');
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
      setSelectedClipIdx(0);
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
      notify(`AI 專業剪輯大腦完成！共排程 ${tl.clips.length} 顆鏡頭`);
    } catch (e: any) {
      notify(e.message);
    }
  };

  const handleSaveTimeline = async (updated: TimelineDocument) => {
    setTimeline(updated);
    try {
      await apiFetch(`/api/projects/${activeProjectId}/timeline`, {
        method: 'PUT',
        body: JSON.stringify(updated),
      });
    } catch (e: any) {
      notify(e.message);
    }
  };

  const handleRender = async (quality: 'preview_1080p' | 'final_4k') => {
    if (!activeProjectId || !timeline) return;
    try {
      await handleSaveTimeline(timeline);
      await apiFetch(`/api/projects/${activeProjectId}/render`, {
        method: 'POST',
        body: JSON.stringify({
          quality,
          fps: exportFps,
          bitrate_quality: bitrateQuality,
          export_clean_feed: true,
        }),
      });
      notify(
        quality === 'final_4k'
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
  const latestPreviewJob = jobs.find((j) => j.job_type === 'render_preview_1080p' && j.status === 'completed');
  const latest4kJob = jobs.find((j) => j.job_type === 'render_final_4k' && j.status === 'completed');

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

  const uniqueDays = Array.from(new Set(videos.map((v) => v.day_index || 1))).sort((a, b) => a - b);
  const filteredSelects = selects.filter((s) => colorFilter === 'all' || s.color_tag === colorFilter);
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
          <button className={tab === 'projects' ? 'active' : ''} onClick={() => setTab('projects')}>📁 專案與上傳</button>
          <button className={tab === 'selects' ? 'active' : ''} onClick={() => setTab('selects')}>🎞️ 四色精選 ({selects.length})</button>
          <button className={tab === 'director' ? 'active' : ''} onClick={() => setTab('director')}>🎬 剪輯工作台</button>
          <button className={tab === 'system' ? 'active' : ''} onClick={() => setTab('system')}>🛡️ 系統與資安</button>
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
        </div>
      </header>

      {toast && <div className="toast">{toast}</div>}

      <main className="studio-shell">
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

            <div className="row" style={{ marginBottom: 14 }}>
              {['all', 'red', 'blue', 'green', 'yellow'].map((c) => (
                <button key={c} className={`pill ${colorFilter === c ? 'active' : ''}`} onClick={() => setColorFilter(c)}>
                  {c === 'all' ? `全部 (${selects.length})` : COLOR_LABELS[c]}
                </button>
              ))}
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
              {/* LEFT: CINEMA PREVIEW MONITOR & EXPORT BAR */}
              <div className="card" style={{ marginBottom: 0 }}>
                <div className="card-header">
                  <h3>🎬 成片預覽監視器</h3>
                  <div className="row" style={{ gap: 6 }}>
                    {timeline && (
                      <span className="badge">
                        {timeline.clips.length} 鏡 · 約 {totalTimelineSec.toFixed(1)}s · {timeline.music_plan?.bpm || 110} BPM
                      </span>
                    )}
                    <span className="badge">{aspectRatio}</span>
                  </div>
                </div>

                <div className="monitor-stage">
                  {previewUrl ? (
                    <video src={previewUrl} controls playsInline />
                  ) : (
                    <div className="monitor-empty">
                      <div style={{ fontSize: 32, marginBottom: 8 }}>🎞️</div>
                      <div style={{ fontWeight: 600, marginBottom: 6 }}>
                        {latestPreviewJob ? '1080p 預覽成片已就緒' : '點擊右側「啟動 AI 剪輯大腦」並算圖預覽'}
                      </div>
                      <div className="muted" style={{ marginBottom: 14 }}>
                        支援 -14 LUFS 專業響度、片頭淡入＋片尾黑場淡出、20 套 3D LUT 與雙版輸出
                      </div>
                      {latestPreviewJob && (
                        <button
                          className="teal-btn"
                          onClick={() =>
                            setPreviewUrl(
                              authMediaUrl(`/api/media/render/${activeProjectId}/preview_1080p/final`) +
                                `${authMediaUrl('').includes('?') ? '&' : '?'}t=${Date.now()}`
                            )
                          }
                        >
                          ▶ 載入並播放 1080p 預覽
                        </button>
                      )}
                    </div>
                  )}
                </div>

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

                {/* Export Controls: 30/60fps + 0-100 Bitrate + 1080p / 4K / Cover */}
                <div className="grid-2" style={{ marginTop: 12 }}>
                  <div>
                    <div className="muted">輸出幀率 (FPS)</div>
                    <select value={exportFps} onChange={(e) => setExportFps(Number(e.target.value) as 30 | 60)}>
                      <option value={30}>30 fps（電影感／省空間）</option>
                      <option value={60}>60 fps（極致滑順）</option>
                    </select>
                  </div>
                  <div>
                    <div className="muted">位元率品質微調：{bitrateQuality} / 100</div>
                    <input
                      type="range"
                      min={0}
                      max={100}
                      step={5}
                      value={bitrateQuality}
                      onChange={(e) => setBitrateQuality(Number(e.target.value))}
                    />
                  </div>
                </div>

                <div className="row" style={{ marginTop: 12 }}>
                  <button className="teal-btn" disabled={!timeline} onClick={() => handleRender('preview_1080p')}>
                    ⚡ 輸出 1080p ({exportFps}fps)
                  </button>
                  <button disabled={!timeline} onClick={() => handleRender('final_4k')}>
                    💎 輸出 4K 正式版 ({exportFps}fps)
                  </button>
                  {latestPreviewJob && (
                    <button
                      className="secondary"
                      onClick={() =>
                        setPreviewUrl(
                          authMediaUrl(`/api/media/render/${activeProjectId}/preview_1080p/final`) +
                            `${authMediaUrl('').includes('?') ? '&' : '?'}t=${Date.now()}`
                        )
                      }
                    >
                      ▶ 重新播放
                    </button>
                  )}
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
                    🖼️ 自動挑封面
                  </button>
                </div>

                {latest4kJob && (
                  <div className="row" style={{ marginTop: 10 }}>
                    <a href={authMediaUrl(`/api/media/render/${activeProjectId}/final_4k/final`)} style={{ color: 'var(--teal)', fontSize: 12, fontWeight: 600 }}>
                      ⬇ 下載 4K 正式版
                    </a>
                    <a href={authMediaUrl(`/api/media/render/${activeProjectId}/final_4k/clean`)} style={{ color: 'var(--muted)', fontSize: 12 }}>
                      ⬇ 下載 4K 無字幕乾淨備份
                    </a>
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
                  <button className={inspectorTab === 'audio' ? 'active' : ''} onClick={() => setInspectorTab('audio')}>🔤 字幕與配音</button>
                </div>

                {/* INSPECTOR 1: AI DIRECTOR */}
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
                        <select value={aspectRatio} onChange={(e) => setAspectRatio(e.target.value as any)}>
                          <option value="9:16">9:16 直式 Reels</option>
                          <option value="16:9">16:9 橫式電影 Vlog</option>
                        </select>
                      </div>
                      <div>
                        <div className="muted">期望時長（秒，10–600）</div>
                        <input type="number" min={10} max={600} value={targetSec} onChange={(e) => setTargetSec(Number(e.target.value))} />
                      </div>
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

                    <div className="row" style={{ marginTop: 10 }}>
                      {[15, 30, 45, 60, 90, 120, 180, 240, 300].map((s) => (
                        <button key={s} className={`pill ${targetSec === s ? 'active' : ''}`} onClick={() => setTargetSec(s)}>
                          {s >= 60 && s % 60 === 0 ? `${s / 60}分` : `${s}s`}
                        </button>
                      ))}
                    </div>

                    <div className="row" style={{ marginTop: 10, gap: 6 }}>
                      <label className="check-chip"><input type="checkbox" checked={kenBurns} onChange={(e) => setKenBurns(e.target.checked)} />電影微推進</label>
                      <label className="check-chip"><input type="checkbox" checked={cinemaBookends} onChange={(e) => setCinemaBookends(e.target.checked)} />片頭尾淡出入</label>
                      <label className="check-chip"><input type="checkbox" checked={autoColorMatch} onChange={(e) => setAutoColorMatch(e.target.checked)} />跨鏡對色</label>
                      <label className="check-chip"><input type="checkbox" checked={usePrefMemory} onChange={(e) => setUsePrefMemory(e.target.checked)} />審美記憶</label>
                      <label className="check-chip"><input type="checkbox" checked={offlineMode} onChange={(e) => setOfflineMode(e.target.checked)} />純離線</label>
                    </div>

                    <button className="teal-btn" style={{ width: '100%', marginTop: 14, padding: '11px 16px' }} onClick={handleRunDirector}>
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
                              <div className="lut-preview-bar" style={{ background: LUT_SWATCH_GRADIENTS[l.id] || 'var(--accent)' }} />
                              <div className="lut-label">{l.name}</div>
                            </button>
                          ))}
                      </div>
                    </>
                  )
                )}

                {/* INSPECTOR 3: SUBTITLES, FONTS & VOICEOVER */}
                {inspectorTab === 'audio' && (
                  !timeline ? (
                    <p className="muted">請先點擊「AI 導演 → 啟動 AI 專業剪輯大腦」產生時間軸。</p>
                  ) : (
                    <>
                      <div className="grid-2" style={{ marginBottom: 10 }}>
                        <div>
                          <div className="muted">字幕顯示模式</div>
                          <select
                            value={timeline.subtitle_mode}
                            onChange={(e) => handleSaveTimeline({ ...timeline, subtitle_mode: e.target.value as any })}
                          >
                            <option value="off">完全關閉字幕（純畫面）</option>
                            <option value="titles_only">僅顯示片頭與地點標題</option>
                            <option value="full">完整旁白與字幕</option>
                          </select>
                        </div>
                        <div>
                          <div className="muted">
                            Reels 常用 20 款字體（已內建 {(catalogs?.fonts || []).filter((f) => f.installed).length}/{(catalogs?.fonts || []).length}）
                          </div>
                          <select
                            value={timeline.font_id}
                            onChange={(e) => handleSaveTimeline({ ...timeline, font_id: e.target.value })}
                          >
                            {(catalogs?.fonts || [])
                              .filter((f) => fontCategory === '全部' || f.category === fontCategory || f.id === timeline.font_id)
                              .map((f) => (
                                <option key={f.id} value={f.id}>
                                  {f.installed ? '✓ ' : ''}{f.name}
                                </option>
                              ))}
                          </select>
                        </div>
                      </div>

                      <div className="row" style={{ marginBottom: 10, gap: 5 }}>
                        {['全部', '手寫文青', '電影襯線', '探店黑圓', '旅遊英數'].map((cat) => (
                          <button
                            key={cat}
                            className={`pill ${fontCategory === cat ? 'active' : ''}`}
                            style={{ padding: '4px 10px', fontSize: 11 }}
                            onClick={() => setFontCategory(cat)}
                          >
                            {cat}
                          </button>
                        ))}
                        <button
                          className="secondary"
                          style={{ padding: '4px 10px', fontSize: 11, marginLeft: 'auto' }}
                          disabled={downloadingFonts}
                          onClick={async () => {
                            setDownloadingFonts(true);
                            try {
                              const res = await apiFetch<any>('/api/system/fonts/download', { method: 'POST' });
                              const cats = await apiFetch<Catalogs>('/api/system/catalogs');
                              setCatalogs(cats);
                              notify(`字體包同步完成！已內建 ${res.installed_count}/${res.total} 款開源字體至專案資料夾`);
                            } catch (e: any) {
                              notify(e.message || '字體下載失敗');
                            } finally {
                              setDownloadingFonts(false);
                            }
                          }}
                        >
                          {downloadingFonts ? '⏳ 下載字體包中...' : '⬇ 下載內建 20 款字體包'}
                        </button>
                      </div>

                      {(() => {
                        const selFont = (catalogs?.fonts || []).find((f) => f.id === timeline.font_id);
                        return selFont ? (
                          <div className="muted" style={{ marginBottom: 10, fontSize: 11 }}>
                            字體特色：{selFont.desc} {selFont.installed ? '（✓ 已內建於專案，換電腦不消失）' : '（尚未下載，將以系統字體替代）'}
                          </div>
                        ) : null;
                      })()}

                      <div className="grid-3" style={{ marginBottom: 14 }}>
                        <div>
                          <div className="muted">
                            旁白字幕大小：{Math.round((timeline.subtitle_scale ?? 1.0) * 100)}%
                          </div>
                          <input
                            type="range"
                            min={0.6}
                            max={1.8}
                            step={0.05}
                            value={timeline.subtitle_scale ?? 1.0}
                            onChange={(e) =>
                              handleSaveTimeline({ ...timeline, subtitle_scale: Number(e.target.value) })
                            }
                          />
                        </div>
                        <div>
                          <div className="muted">
                            水平位置 X：{Math.round(timeline.subtitle_pos_x_pct ?? 50)}%
                            {(timeline.subtitle_pos_x_pct ?? 50) === 50 ? '（置中）' : ''}
                          </div>
                          <input
                            type="range"
                            min={10}
                            max={90}
                            step={2}
                            value={timeline.subtitle_pos_x_pct ?? 50}
                            onChange={(e) =>
                              handleSaveTimeline({ ...timeline, subtitle_pos_x_pct: Number(e.target.value) })
                            }
                          />
                        </div>
                        <div>
                          <div className="muted">
                            垂直位置 Y：距底 {Math.round(timeline.subtitle_pos_y_pct ?? 26)}%
                            {(timeline.subtitle_pos_y_pct ?? 26) >= 20 && (timeline.subtitle_pos_y_pct ?? 26) <= 35
                              ? '（安全區）'
                              : ''}
                          </div>
                          <input
                            type="range"
                            min={5}
                            max={85}
                            step={2}
                            value={timeline.subtitle_pos_y_pct ?? 26}
                            onChange={(e) =>
                              handleSaveTimeline({ ...timeline, subtitle_pos_y_pct: Number(e.target.value) })
                            }
                          />
                        </div>
                      </div>

                      {/* ================= MULTI-LAYER REELS TEXT OVERLAY STUDIO ================= */}
                      {(() => {
                        const overlays: TextOverlayLayer[] = timeline.text_overlays || [];
                        const activeOv =
                          overlays.find((o) => o.id === selectedOverlayId) || overlays[0] || null;
                        const ROLE_NAMES: Record<string, string> = {
                          title: '大標',
                          subtitle: '副標',
                          tag: '小標',
                          body: '內文',
                        };
                        const COLOR_SWATCHES = [
                          { hex: '#FFFFFF', name: '純白' },
                          { hex: '#FFF7E6', name: '奶油米' },
                          { hex: '#F5D08A', name: '暖金' },
                          { hex: '#FFD1DC', name: '櫻花粉' },
                          { hex: '#D8F3DC', name: '森系綠' },
                          { hex: '#BAE6FD', name: '晴空藍' },
                          { hex: '#111827', name: '炭黑' },
                        ];

                        const updateOverlay = (id: string, patch: Partial<TextOverlayLayer>) => {
                          const next = overlays.map((o) => (o.id === id ? { ...o, ...patch } : o));
                          handleSaveTimeline({ ...timeline, text_overlays: next });
                        };

                        const applyPreset = (preset: 'cinema_3line' | 'cafe_left' | 'quote_3line') => {
                          const baseName = timeline.project_name || '大阪慢旅';
                          let created: TextOverlayLayer[] = [];
                          if (preset === 'cinema_3line') {
                            created = [
                              {
                                id: `ov_${Date.now()}_1`,
                                role: 'title',
                                text: baseName,
                                font_id: 'noto_serif_tc',
                                font_size_pct: 115,
                                color: '#FFFFFF',
                                bg_style: 'shadow',
                                pos_x_pct: 50,
                                pos_y_pct: 16,
                                align: 'center',
                                scope: 'full_video',
                                start_sec: 0,
                                end_sec: 999,
                                bold: true,
                                letter_spacing: 4,
                                enabled: true,
                              },
                              {
                                id: `ov_${Date.now()}_2`,
                                role: 'subtitle',
                                text: 'TRAVEL DIARY · JAPAN',
                                font_id: 'montserrat',
                                font_size_pct: 90,
                                color: '#F5D08A',
                                bg_style: 'shadow',
                                pos_x_pct: 50,
                                pos_y_pct: 23,
                                align: 'center',
                                scope: 'full_video',
                                start_sec: 0,
                                end_sec: 999,
                                bold: false,
                                letter_spacing: 5,
                                enabled: true,
                              },
                              {
                                id: `ov_${Date.now()}_3`,
                                role: 'tag',
                                text: '📍 走進巷弄，收藏這趟旅程的光影',
                                font_id: 'jf_openhuninn',
                                font_size_pct: 92,
                                color: '#FFFFFF',
                                bg_style: 'pill_dark',
                                pos_x_pct: 50,
                                pos_y_pct: 29,
                                align: 'center',
                                scope: 'full_video',
                                start_sec: 0,
                                end_sec: 999,
                                bold: false,
                                letter_spacing: 1.5,
                                enabled: true,
                              },
                            ];
                          } else if (preset === 'cafe_left') {
                            created = [
                              {
                                id: `ov_${Date.now()}_1`,
                                role: 'title',
                                text: baseName,
                                font_id: 'jason_handwriting',
                                font_size_pct: 110,
                                color: '#FFF7E6',
                                bg_style: 'shadow',
                                pos_x_pct: 12,
                                pos_y_pct: 14,
                                align: 'left',
                                scope: 'full_video',
                                start_sec: 0,
                                end_sec: 999,
                                bold: true,
                                letter_spacing: 2,
                                enabled: true,
                              },
                              {
                                id: `ov_${Date.now()}_2`,
                                role: 'subtitle',
                                text: '必訪清單 · 值得專程跑一趟',
                                font_id: 'jf_openhuninn',
                                font_size_pct: 95,
                                color: '#F5D08A',
                                bg_style: 'shadow',
                                pos_x_pct: 12,
                                pos_y_pct: 21,
                                align: 'left',
                                scope: 'full_video',
                                start_sec: 0,
                                end_sec: 999,
                                bold: false,
                                letter_spacing: 1.5,
                                enabled: true,
                              },
                              {
                                id: `ov_${Date.now()}_3`,
                                role: 'tag',
                                text: 'OSAKA EXPLORE · 2026',
                                font_id: 'montserrat',
                                font_size_pct: 85,
                                color: '#E5E7EB',
                                bg_style: 'pill_dark',
                                pos_x_pct: 12,
                                pos_y_pct: 27,
                                align: 'left',
                                scope: 'full_video',
                                start_sec: 0,
                                end_sec: 999,
                                bold: false,
                                letter_spacing: 3,
                                enabled: true,
                              },
                            ];
                          } else {
                            created = [
                              {
                                id: `ov_${Date.now()}_1`,
                                role: 'body',
                                text: `${baseName}\n把喜歡的日子，慢慢拍成電影\nOSAKA · SLOW TRAVEL`,
                                font_id: 'lxgw_wenkai',
                                font_size_pct: 105,
                                color: '#FFFFFF',
                                bg_style: 'shadow',
                                pos_x_pct: 50,
                                pos_y_pct: 22,
                                align: 'center',
                                scope: 'full_video',
                                start_sec: 0,
                                end_sec: 999,
                                bold: false,
                                letter_spacing: 2,
                                enabled: true,
                              },
                            ];
                          }
                          handleSaveTimeline({ ...timeline, text_overlays: created });
                          setSelectedOverlayId(created[0].id);
                          notify('已套用 Reels 多層級字卡範本（整段影片生效，可自由修改文字、顏色與座標）');
                        };

                        const addBlankLayer = () => {
                          const roles: TextOverlayLayer['role'][] = ['title', 'subtitle', 'tag', 'body'];
                          const nextRole = roles[overlays.length % roles.length];
                          const newOv: TextOverlayLayer = {
                            id: `ov_${Date.now()}`,
                            role: nextRole,
                            text: nextRole === 'title' ? '輸入大標文字' : nextRole === 'subtitle' ? '輸入副標文字' : nextRole === 'tag' ? '📍 地點或小標' : '第一行內文\n第二行內文',
                            font_id: nextRole === 'subtitle' ? 'montserrat' : 'jason_handwriting',
                            font_size_pct: 100,
                            color: '#FFFFFF',
                            bg_style: 'shadow',
                            pos_x_pct: 50,
                            pos_y_pct: Math.min(82, 16 + overlays.length * 8),
                            align: 'center',
                            scope: 'full_video',
                            start_sec: 0,
                            end_sec: 999,
                            bold: nextRole === 'title',
                            letter_spacing: 2,
                            enabled: true,
                          };
                          handleSaveTimeline({ ...timeline, text_overlays: [...overlays, newOv] });
                          setSelectedOverlayId(newOv.id);
                        };

                        const isVert = timeline.aspect_ratio === '9:16';

                        return (
                          <div style={{ padding: 12, borderRadius: 12, background: 'var(--bg-elev)', border: '1px solid var(--border-strong)', marginBottom: 12 }}>
                            <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
                              <strong style={{ fontSize: 13 }}>✨ Reels 多層級常駐字卡（大標 / 副標 / 小標 / 多行內文）</strong>
                              <span className="badge">全片套用・百分比座標不跑版</span>
                            </div>

                            {/* One-click Reels Presets */}
                            <div className="row" style={{ gap: 5, marginBottom: 10 }}>
                              <button className="secondary" style={{ padding: '4px 9px', fontSize: 11 }} onClick={() => applyPreset('cinema_3line')}>
                                🎬 電影三行標（偏上置中）
                              </button>
                              <button className="secondary" style={{ padding: '4px 9px', fontSize: 11 }} onClick={() => applyPreset('cafe_left')}>
                                ☕ 探店三行卡（左上角）
                              </button>
                              <button className="secondary" style={{ padding: '4px 9px', fontSize: 11 }} onClick={() => applyPreset('quote_3line')}>
                                ✍️ 三行文青語錄
                              </button>
                              <button className="teal-btn" style={{ padding: '4px 10px', fontSize: 11 }} onClick={addBlankLayer}>
                                ＋ 新增字卡圖層
                              </button>
                            </div>

                            {/* Live Visual Safe-Zone Composition Preview */}
                            <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap', alignItems: 'flex-start', marginBottom: 10 }}>
                              <div
                                style={{
                                  position: 'relative',
                                  width: isVert ? 132 : 210,
                                  height: isVert ? 234 : 118,
                                  borderRadius: 10,
                                  background: 'linear-gradient(160deg, #1b2434 0%, #0d1119 100%)',
                                  border: '1px solid var(--border-strong)',
                                  overflow: 'hidden',
                                  flexShrink: 0,
                                }}
                                title="即時安全區構圖預覽（紅虛線為 IG Reels UI 遮擋區）"
                              >
                                {isVert && (
                                  <>
                                    <div style={{ position: 'absolute', bottom: 0, left: 0, right: 0, height: '22%', borderTop: '1px dashed rgba(248,113,113,0.45)', background: 'rgba(248,113,113,0.06)', pointerEvents: 'none' }} />
                                    <div style={{ position: 'absolute', top: '30%', bottom: '22%', right: 0, width: '15%', borderLeft: '1px dashed rgba(248,113,113,0.4)', pointerEvents: 'none' }} />
                                  </>
                                )}
                                {/* Render each enabled overlay in live preview */}
                                {overlays.filter((o) => o.enabled && o.text.trim()).map((ov) => {
                                  const isSel = activeOv?.id === ov.id;
                                  const basePx = ov.role === 'title' ? 11 : ov.role === 'subtitle' ? 8 : ov.role === 'tag' ? 7 : 8;
                                  const fPx = Math.max(6, Math.round(basePx * (ov.font_size_pct / 100)));
                                  const tx = ov.align === 'left' ? '0%' : ov.align === 'right' ? '-100%' : '-50%';
                                  return (
                                    <div
                                      key={ov.id}
                                      onClick={() => setSelectedOverlayId(ov.id)}
                                      style={{
                                        position: 'absolute',
                                        left: `${ov.pos_x_pct}%`,
                                        top: `${ov.pos_y_pct}%`,
                                        transform: `translate(${tx}, -50%)`,
                                        color: ov.color,
                                        fontSize: fPx,
                                        fontWeight: ov.bold || ov.role === 'title' ? 700 : 400,
                                        textAlign: ov.align,
                                        whiteSpace: 'pre-line',
                                        lineHeight: 1.25,
                                        padding: ov.bg_style === 'pill_dark' || ov.bg_style === 'pill_light' ? '2px 5px' : '1px 2px',
                                        borderRadius: 4,
                                        background: ov.bg_style === 'pill_dark' ? 'rgba(0,0,0,0.6)' : ov.bg_style === 'pill_light' ? 'rgba(255,255,255,0.82)' : 'transparent',
                                        outline: isSel ? '1px solid var(--teal)' : 'none',
                                        cursor: 'pointer',
                                        maxWidth: '90%',
                                      }}
                                    >
                                      {ov.text}
                                    </div>
                                  );
                                })}
                                {/* Regular Subtitle preview marker */}
                                {timeline.subtitle_mode === 'full' && (
                                  <div
                                    style={{
                                      position: 'absolute',
                                      left: `${timeline.subtitle_pos_x_pct ?? 50}%`,
                                      bottom: `${timeline.subtitle_pos_y_pct ?? 26}%`,
                                      transform: 'translateX(-50%)',
                                      fontSize: 7,
                                      color: 'rgba(255,255,255,0.75)',
                                      background: 'rgba(0,0,0,0.4)',
                                      padding: '1px 4px',
                                      borderRadius: 3,
                                      whiteSpace: 'nowrap',
                                      pointerEvents: 'none',
                                    }}
                                  >
                                    旁白字幕區
                                  </div>
                                )}
                              </div>

                              {/* Layer List Chips */}
                              <div style={{ flex: 1, minWidth: 180 }}>
                                <div className="muted" style={{ marginBottom: 6 }}>
                                  已建立圖層（點選即可獨立設定字體、顏色、大小與 X/Y 位置）：
                                </div>
                                {overlays.length === 0 ? (
                                  <div className="muted" style={{ fontSize: 12 }}>
                                    尚未加入常駐字卡，點擊上方「🎬 電影三行標」即可一鍵產生大標＋副標＋小標並套用整支影片！
                                  </div>
                                ) : (
                                  <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                                    {overlays.map((ov, i) => (
                                      <div
                                        key={ov.id}
                                        onClick={() => setSelectedOverlayId(ov.id)}
                                        style={{
                                          display: 'flex',
                                          alignItems: 'center',
                                          justifyContent: 'space-between',
                                          gap: 6,
                                          padding: '6px 9px',
                                          borderRadius: 8,
                                          cursor: 'pointer',
                                          background: activeOv?.id === ov.id ? 'rgba(45,212,191,0.12)' : 'var(--card)',
                                          border: `1px solid ${activeOv?.id === ov.id ? 'var(--teal)' : 'var(--border)'}`,
                                          opacity: ov.enabled ? 1 : 0.45,
                                        }}
                                      >
                                        <div style={{ display: 'flex', alignItems: 'center', gap: 6, overflow: 'hidden' }}>
                                          <span style={{ width: 10, height: 10, borderRadius: '50%', background: ov.color, border: '1px solid #666', flexShrink: 0 }} />
                                          <span className="badge">#{i + 1} {ROLE_NAMES[ov.role] || ov.role}</span>
                                          <span style={{ fontSize: 12, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                                            {ov.text.split('\n')[0] || '（空白）'}
                                          </span>
                                        </div>
                                        <div className="row" style={{ gap: 4, flexShrink: 0 }}>
                                          <button
                                            className="secondary"
                                            style={{ padding: '2px 6px', fontSize: 11 }}
                                            onClick={(e) => {
                                              e.stopPropagation();
                                              updateOverlay(ov.id, { enabled: !ov.enabled });
                                            }}
                                          >
                                            {ov.enabled ? '👁️' : '🚫'}
                                          </button>
                                          <button
                                            className="danger"
                                            style={{ padding: '2px 6px', fontSize: 11 }}
                                            onClick={(e) => {
                                              e.stopPropagation();
                                              const next = overlays.filter((x) => x.id !== ov.id);
                                              handleSaveTimeline({ ...timeline, text_overlays: next });
                                            }}
                                          >
                                            ✕
                                          </button>
                                        </div>
                                      </div>
                                    ))}
                                  </div>
                                )}
                              </div>
                            </div>

                            {/* Selected Layer Full Inspector */}
                            {activeOv && (
                              <div style={{ paddingTop: 10, borderTop: '1px solid var(--border)' }}>
                                <div className="grid-2" style={{ marginBottom: 8 }}>
                                  <div>
                                    <div className="muted">圖層層級</div>
                                    <select
                                      value={activeOv.role}
                                      onChange={(e) => updateOverlay(activeOv.id, { role: e.target.value as any })}
                                    >
                                      <option value="title">大標（主標題）</option>
                                      <option value="subtitle">副標（英文 / 副標題）</option>
                                      <option value="tag">小標（地點 / 標籤）</option>
                                      <option value="body">內文（多行說明文字）</option>
                                    </select>
                                  </div>
                                  <div>
                                    <div className="muted">套用時間範圍</div>
                                    <select
                                      value={activeOv.scope}
                                      onChange={(e) => updateOverlay(activeOv.id, { scope: e.target.value as any })}
                                    >
                                      <option value="full_video">整段影片常駐（0s → 結尾）</option>
                                      <option value="opening">僅片頭出現（0.3s → 3.8s）</option>
                                      <option value="custom">自訂開始 / 結束秒數</option>
                                    </select>
                                  </div>
                                </div>

                                {activeOv.scope === 'custom' && (
                                  <div className="grid-2" style={{ marginBottom: 8 }}>
                                    <div>
                                      <div className="muted">開始秒數</div>
                                      <input
                                        type="number"
                                        min={0}
                                        step={0.5}
                                        value={activeOv.start_sec}
                                        onChange={(e) => updateOverlay(activeOv.id, { start_sec: Number(e.target.value) })}
                                      />
                                    </div>
                                    <div>
                                      <div className="muted">結束秒數</div>
                                      <input
                                        type="number"
                                        min={0.5}
                                        step={0.5}
                                        value={activeOv.end_sec}
                                        onChange={(e) => updateOverlay(activeOv.id, { end_sec: Number(e.target.value) })}
                                      />
                                    </div>
                                  </div>
                                )}

                                <div style={{ marginBottom: 8 }}>
                                  <div className="muted">字卡內容（可按 Enter 直接輸入多行，例如 3 行字）</div>
                                  <textarea
                                    rows={2}
                                    value={activeOv.text}
                                    onChange={(e) => updateOverlay(activeOv.id, { text: e.target.value })}
                                  />
                                </div>

                                <div className="grid-2" style={{ marginBottom: 8 }}>
                                  <div>
                                    <div className="muted">此圖層獨立字體（20 款內建）</div>
                                    <select
                                      value={activeOv.font_id}
                                      onChange={(e) => updateOverlay(activeOv.id, { font_id: e.target.value })}
                                    >
                                      {(catalogs?.fonts || []).map((f) => (
                                        <option key={f.id} value={f.id}>
                                          {f.installed ? '✓ ' : ''}{f.name}
                                        </option>
                                      ))}
                                    </select>
                                  </div>
                                  <div>
                                    <div className="muted">底框與陰影風格</div>
                                    <select
                                      value={activeOv.bg_style}
                                      onChange={(e) => updateOverlay(activeOv.id, { bg_style: e.target.value as any })}
                                    >
                                      <option value="shadow">電影微陰影（最自然）</option>
                                      <option value="pill_dark">深色半透明膠囊底框</option>
                                      <option value="pill_light">淺色文青底框（配炭黑字）</option>
                                      <option value="outline">質感黑描邊</option>
                                      <option value="none">純淨無底無陰影</option>
                                    </select>
                                  </div>
                                </div>

                                {/* Color Swatches + Align + Bold */}
                                <div className="row" style={{ gap: 6, marginBottom: 10, justifyContent: 'space-between' }}>
                                  <div className="row" style={{ gap: 5 }}>
                                    <span className="muted">顏色：</span>
                                    {COLOR_SWATCHES.map((sw) => (
                                      <button
                                        key={sw.hex}
                                        title={sw.name}
                                        onClick={() => updateOverlay(activeOv.id, { color: sw.hex })}
                                        style={{
                                          width: 20,
                                          height: 20,
                                          padding: 0,
                                          borderRadius: '50%',
                                          background: sw.hex,
                                          border: activeOv.color.toUpperCase() === sw.hex ? '2px solid var(--teal)' : '1px solid #555',
                                        }}
                                      />
                                    ))}
                                    <input
                                      type="color"
                                      value={activeOv.color}
                                      onChange={(e) => updateOverlay(activeOv.id, { color: e.target.value })}
                                      style={{ width: 26, height: 22, padding: 0, border: 'none', background: 'transparent' }}
                                      title="自訂任意色碼"
                                    />
                                  </div>
                                  <div className="row" style={{ gap: 4 }}>
                                    {(['left', 'center', 'right'] as const).map((al) => (
                                      <button
                                        key={al}
                                        className={`pill ${activeOv.align === al ? 'active' : ''}`}
                                        style={{ padding: '3px 8px', fontSize: 11 }}
                                        onClick={() => updateOverlay(activeOv.id, { align: al })}
                                      >
                                        {al === 'left' ? '靠左' : al === 'center' ? '置中' : '靠右'}
                                      </button>
                                    ))}
                                    <button
                                      className={`pill ${activeOv.bold ? 'active' : ''}`}
                                      style={{ padding: '3px 8px', fontSize: 11 }}
                                      onClick={() => updateOverlay(activeOv.id, { bold: !activeOv.bold })}
                                    >
                                      粗體
                                    </button>
                                  </div>
                                </div>

                                {/* Size, X, Y Sliders */}
                                <div className="grid-3">
                                  <div>
                                    <div className="muted">大小：{Math.round(activeOv.font_size_pct)}%</div>
                                    <input
                                      type="range"
                                      min={40}
                                      max={240}
                                      step={5}
                                      value={activeOv.font_size_pct}
                                      onChange={(e) => updateOverlay(activeOv.id, { font_size_pct: Number(e.target.value) })}
                                    />
                                  </div>
                                  <div>
                                    <div className="muted">水平 X：{Math.round(activeOv.pos_x_pct)}%{activeOv.pos_x_pct === 50 ? '（置中）' : ''}</div>
                                    <input
                                      type="range"
                                      min={5}
                                      max={95}
                                      step={1}
                                      value={activeOv.pos_x_pct}
                                      onChange={(e) => updateOverlay(activeOv.id, { pos_x_pct: Number(e.target.value) })}
                                    />
                                  </div>
                                  <div>
                                    <div className="muted">垂直 Y（由上）：{Math.round(activeOv.pos_y_pct)}%</div>
                                    <input
                                      type="range"
                                      min={5}
                                      max={95}
                                      step={1}
                                      value={activeOv.pos_y_pct}
                                      onChange={(e) => updateOverlay(activeOv.id, { pos_y_pct: Number(e.target.value) })}
                                    />
                                  </div>
                                </div>
                              </div>
                            )}
                          </div>
                        );
                      })()}

                      <div style={{ marginBottom: 10 }}>
                        <div className="muted">片頭標題</div>
                        <input
                          value={timeline.opening_title}
                          onChange={(e) => handleSaveTimeline({ ...timeline, opening_title: e.target.value })}
                        />
                      </div>

                      <label className="check-chip" style={{ marginBottom: 10 }}>
                        <input
                          type="checkbox"
                          checked={timeline.voiceover_enabled}
                          onChange={(e) => handleSaveTimeline({ ...timeline, voiceover_enabled: e.target.checked })}
                        />
                        開啟免費 AI 台灣中文配音（自動平滑壓低配樂）
                      </label>

                      {timeline.voiceover_enabled && (
                        <>
                          <select
                            style={{ marginBottom: 8 }}
                            value={timeline.voiceover_voice}
                            onChange={(e) => handleSaveTimeline({ ...timeline, voiceover_voice: e.target.value })}
                          >
                            {(catalogs?.voices || []).map((v) => (
                              <option key={v.id} value={v.id}>{v.name}</option>
                            ))}
                          </select>
                          <textarea
                            rows={4}
                            value={timeline.voiceover_script}
                            onChange={(e) => handleSaveTimeline({ ...timeline, voiceover_script: e.target.value })}
                          />
                        </>
                      )}
                    </>
                  )
                )}
              </div>
            </div>

            {/* BOTTOM FULL-WIDTH FILMSTRIP TIMELINE & SELECTED CLIP INSPECTOR */}
            {timeline && timeline.clips.length > 0 && (
              <div className="card">
                <div className="card-header">
                  <h3>🎞️ 視覺化膠片時間軸（點選任意鏡頭微調）</h3>
                  <span className="muted" style={{ maxWidth: 680 }}>
                    {timeline.director_notes[timeline.director_notes.length - 1]}
                  </span>
                </div>

                {/* Horizontal Filmstrip */}
                <div className="filmstrip-track scroller">
                  {timeline.clips.map((c, idx) => (
                    <React.Fragment key={c.clip_id}>
                      {idx > 0 && c.transition_in !== 'hard_cut' && (
                        <div className="trans-chip">{c.transition_in}</div>
                      )}
                      <div
                        className={`film-clip ${idx === safeClipIdx ? 'selected' : ''} ${c.locked ? 'locked' : ''}`}
                        onClick={() => setSelectedClipIdx(idx)}
                      >
                        <div className="film-clip-thumb">
                          <img src={authMediaUrl(`/api/media/thumb/${c.select_id}`)} alt={c.original_name} loading="lazy" />
                          <span className="film-clip-num">#{idx + 1}{c.locked ? ' 🔒' : ''}</span>
                          <span className="film-clip-dur">{(c.duration_sec / (c.speed || 1)).toFixed(1)}s</span>
                        </div>
                        <div className="film-clip-meta">
                          <div className="row" style={{ gap: 4 }}>
                            <span className={`badge ${c.roll_type === 'A' ? 'roll-a' : 'roll-b'}`}>{c.roll_type || 'B'}</span>
                            {(c.speed || 1) !== 1 && <span className="badge">{c.speed}x</span>}
                            {c.original_audio_gain >= 0.65 && <span className="badge">🔊</span>}
                          </div>
                          <div style={{ whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis', color: 'var(--muted)' }}>
                            {c.original_name}
                          </div>
                        </div>
                      </div>
                    </React.Fragment>
                  ))}
                </div>

                {/* Selected Clip Fine-Tuning Bar */}
                {activeClip && (
                  <div style={{ marginTop: 12, padding: 14, borderRadius: 12, background: 'var(--bg-elev)', border: '1px solid var(--border-strong)' }}>
                    <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
                      <div className="row" style={{ gap: 6 }}>
                        <span className={`tag-dot tag-${activeClip.color_tag}`} />
                        <strong>鏡頭 #{safeClipIdx + 1}：{activeClip.original_name}</strong>
                        <span className="badge">{activeClip.in_sec}s → {activeClip.out_sec}s</span>
                        {activeClip.ends_with_settle && <span className="badge">定格✓</span>}
                      </div>
                      <div className="row" style={{ gap: 5 }}>
                        <button
                          className="secondary"
                          style={{ padding: '4px 9px', fontSize: 12 }}
                          disabled={safeClipIdx === 0}
                          onClick={() => {
                            const clips = [...timeline.clips];
                            [clips[safeClipIdx - 1], clips[safeClipIdx]] = [clips[safeClipIdx], clips[safeClipIdx - 1]];
                            handleSaveTimeline({ ...timeline, clips });
                            setSelectedClipIdx(safeClipIdx - 1);
                          }}
                        >
                          ← 前移
                        </button>
                        <button
                          className="secondary"
                          style={{ padding: '4px 9px', fontSize: 12 }}
                          disabled={safeClipIdx === timeline.clips.length - 1}
                          onClick={() => {
                            const clips = [...timeline.clips];
                            [clips[safeClipIdx], clips[safeClipIdx + 1]] = [clips[safeClipIdx + 1], clips[safeClipIdx]];
                            handleSaveTimeline({ ...timeline, clips });
                            setSelectedClipIdx(safeClipIdx + 1);
                          }}
                        >
                          後移 →
                        </button>
                        <button
                          className="secondary"
                          style={{ padding: '4px 10px', fontSize: 12 }}
                          onClick={() => {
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
                        >
                          {activeClip.locked ? '🔒 已鎖定' : '🔓 鎖定'}
                        </button>
                        <button
                          className="danger"
                          style={{ padding: '4px 10px', fontSize: 12 }}
                          onClick={() => {
                            const clips = timeline.clips.filter((_, i) => i !== safeClipIdx);
                            handleSaveTimeline({ ...timeline, clips });
                            if (usePrefMemory) {
                              apiFetch(`/api/projects/${activeProjectId}/feedback`, {
                                method: 'POST',
                                body: JSON.stringify({ select_id: activeClip.select_id, action: 'remove' }),
                              }).catch(() => {});
                            }
                            setSelectedClipIdx(Math.max(0, safeClipIdx - 1));
                            notify(`已移除鏡頭 #${safeClipIdx + 1}（已溫和記錄審美偏好）`);
                          }}
                        >
                          🗑️ 移除
                        </button>
                      </div>
                    </div>

                    <div className="muted" style={{ marginBottom: 10 }}>{activeClip.reason}</div>

                    {/* Action Row: Swap Backup + Audio Boost + Trim In/Out */}
                    <div className="row" style={{ marginBottom: 10, gap: 6 }}>
                      {(() => {
                        const siblings = selects.filter(
                          (s) => !s.excluded && ((activeClip.cluster_id && s.cluster_id === activeClip.cluster_id) || s.asset_id === activeClip.asset_id)
                        );
                        if (siblings.length <= 1) return null;
                        return (
                          <button
                            className="secondary"
                            style={{ padding: '5px 10px', fontSize: 12, borderColor: 'var(--teal)' }}
                            onClick={() => {
                              const curIdx = siblings.findIndex((s) => s.id === activeClip.select_id);
                              const nextSel = siblings[(curIdx + 1) % siblings.length];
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
                          >
                            🔄 換同景點備用鏡 ({siblings.length})
                          </button>
                        );
                      })()}

                      <button
                        className="secondary"
                        style={{ padding: '5px 10px', fontSize: 12, borderColor: activeClip.original_audio_gain >= 0.65 ? 'var(--yellow)' : undefined }}
                        onClick={() => {
                          const boosted = activeClip.original_audio_gain < 0.65;
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, keep_original_audio: true, original_audio_gain: boosted ? 0.88 : 0.25 };
                          handleSaveTimeline({ ...timeline, clips });
                          notify(boosted ? '已開啟原音放大（配樂將自動平滑漸弱）' : '已恢復背景原音');
                        }}
                      >
                        {activeClip.original_audio_gain >= 0.65 ? '🔊 原音放大中' : '🔈 放大原音'}
                      </button>

                      <button
                        className="secondary"
                        style={{ padding: '5px 8px', fontSize: 11 }}
                        onClick={() => {
                          const newIn = Math.max(0, Number((activeClip.in_sec - 0.5).toFixed(2)));
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, in_sec: newIn, duration_sec: Number((activeClip.out_sec - newIn).toFixed(2)), locked: true };
                          handleSaveTimeline({ ...timeline, clips });
                        }}
                      >
                        開頭 -0.5s
                      </button>
                      <button
                        className="secondary"
                        style={{ padding: '5px 8px', fontSize: 11 }}
                        onClick={() => {
                          const newIn = Math.min(activeClip.out_sec - 0.8, Number((activeClip.in_sec + 0.5).toFixed(2)));
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, in_sec: newIn, duration_sec: Number((activeClip.out_sec - newIn).toFixed(2)), locked: true };
                          handleSaveTimeline({ ...timeline, clips });
                        }}
                      >
                        開頭 +0.5s
                      </button>
                      <button
                        className="secondary"
                        style={{ padding: '5px 8px', fontSize: 11 }}
                        onClick={() => {
                          const newOut = Math.max(activeClip.in_sec + 0.8, Number((activeClip.out_sec - 0.5).toFixed(2)));
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, out_sec: newOut, duration_sec: Number((newOut - activeClip.in_sec).toFixed(2)), locked: true };
                          handleSaveTimeline({ ...timeline, clips });
                        }}
                      >
                        結尾 -0.5s
                      </button>
                      <button
                        className="secondary"
                        style={{ padding: '5px 8px', fontSize: 11 }}
                        onClick={() => {
                          const maxDur = activeClip.source_duration_sec && activeClip.source_duration_sec > activeClip.out_sec ? activeClip.source_duration_sec : activeClip.out_sec + 3.0;
                          const newOut = Math.min(maxDur, Number((activeClip.out_sec + 0.5).toFixed(2)));
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, out_sec: newOut, duration_sec: Number((newOut - activeClip.in_sec).toFixed(2)), locked: true };
                          handleSaveTimeline({ ...timeline, clips });
                        }}
                      >
                        結尾 +0.5s
                      </button>
                    </div>

                    <div className="grid-2">
                      <select
                        value={activeClip.transition_in}
                        onChange={(e) => {
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, transition_in: e.target.value };
                          handleSaveTimeline({ ...timeline, clips });
                        }}
                      >
                        {(catalogs?.transitions || []).map((t) => (
                          <option key={t.id} value={t.id}>轉場：{t.name}</option>
                        ))}
                      </select>
                      <select
                        value={String(activeClip.speed || 1)}
                        onChange={(e) => {
                          const spd = Number(e.target.value);
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, speed: spd, locked: true };
                          handleSaveTimeline({ ...timeline, clips });
                          notify(`鏡頭 #${safeClipIdx + 1} 速度已設為 ${spd}x`);
                        }}
                      >
                        <option value="0.5">速度：0.5x 絲滑慢動作</option>
                        <option value="0.75">速度：0.75x 電影微慢</option>
                        <option value="1">速度：1.0x 原速</option>
                        <option value="1.25">速度：1.25x 輕快過渡</option>
                        <option value="1.5">速度：1.5x 快進</option>
                      </select>
                      <input
                        placeholder="單句字幕（留空保留呼吸感）"
                        value={activeClip.subtitle_text}
                        onChange={(e) => {
                          const clips = [...timeline.clips];
                          clips[safeClipIdx] = { ...activeClip, subtitle_text: e.target.value };
                          handleSaveTimeline({ ...timeline, clips });
                        }}
                      />
                    </div>
                  </div>
                )}
              </div>
            )}
          </>
        )}

        {/* ================= TAB 4: SYSTEM & SECURITY ================= */}
        {tab === 'system' && (
          <div className="workbench-top">
            <div>
              <div className="card">
                <div className="card-header">
                  <h3>運算主機與換機連線（Tailscale 加密通道）</h3>
                </div>
                <div className="muted" style={{ marginBottom: 8 }}>
                  同機操作請留空；換電腦或用手機透過 Tailscale 連線時輸入主機位址。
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

              <div className="card">
                <div className="card-header">
                  <h3>一次性 QR Code 裝置配對</h3>
                </div>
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
                  <div style={{ textAlign: 'center', marginBottom: 12 }}>
                    <img src={qrData.qr_png_data_url} alt="QR" style={{ width: 170, borderRadius: 12 }} />
                    <div className="muted" style={{ marginTop: 6 }}>5 分鐘單次配對碼：<code>{qrData.code}</code></div>
                  </div>
                )}
                <div className="row">
                  <input
                    style={{ flex: 1 }}
                    placeholder="手機端輸入配對碼換取短效安全憑證"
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
                {getSavedToken() && <div className="muted" style={{ marginTop: 8 }}>✓ 此裝置已持有短效安全憑證</div>}
              </div>
            </div>

            {sysInfo && (
              <div className="card">
                <div className="card-header">
                  <h3>硬體加速、硬碟切換（DATA_DIR）與快取清理</h3>
                  <span className="badge">{sysInfo.encoder?.codec} ({sysInfo.encoder?.mode})</span>
                </div>
                <div className="muted" style={{ marginBottom: 10 }}>
                  降級鏈：{(sysInfo.encoder?.available_modes || []).join(' → ')}<br />
                  原片/標準化：{sysInfo.storage_mb?.uploads_and_normalized} MB ｜ Proxy 暫存：{sysInfo.storage_mb?.proxies_and_temp} MB ｜ 成片：{sysInfo.storage_mb?.renders} MB
                </div>
                <div className="row" style={{ marginBottom: 10 }}>
                  {(sysInfo.drives || []).map((d: any) => (
                    <button key={d.drive} className="pill" onClick={() => setNewDrivePath(d.recommended_path)}>
                      {d.drive}（剩餘 {d.free_gb} GB）
                    </button>
                  ))}
                </div>
                <div className="row" style={{ marginBottom: 12 }}>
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
                </div>
              </div>
            )}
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

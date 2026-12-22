import React, { useRef, useState } from 'react';
import { authMediaUrl } from './api';
import { Catalogs, MediaAsset, TextOverlayLayer, TimelineDocument } from './types';

interface TextAudioInspectorProps {
  timeline: TimelineDocument;
  musicList: MediaAsset[];
  catalogs: Catalogs | null;
  section: 'overlays' | 'subtitles' | 'music' | 'voiceover';
  onChangeSection: (s: 'overlays' | 'subtitles' | 'music' | 'voiceover') => void;
  selectedOverlayId: string;
  onSelectOverlay: (id: string) => void;
  onUpdateTimeline: (updated: TimelineDocument) => void;
  onSnapBeats: () => Promise<void>;
  snappingBeats: boolean;
  onNotify: (msg: string) => void;
}

function fmtMMSS(sec: number): string {
  const s = Math.max(0, Math.round(sec));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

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

export default function TextAudioInspector({
  timeline,
  musicList,
  catalogs,
  section,
  onChangeSection,
  selectedOverlayId,
  onSelectOverlay,
  onUpdateTimeline,
  onSnapBeats,
  snappingBeats,
  onNotify,
}: TextAudioInspectorProps) {
  const [fontCategory, setFontCategory] = useState<string>('全部');
  const [audioDur, setAudioDur] = useState<number>(0);
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const overlays: TextOverlayLayer[] = timeline.text_overlays || [];
  const activeOv = overlays.find((o) => o.id === selectedOverlayId) || overlays[0] || null;
  const fonts = catalogs?.fonts || [];

  const totalVideoSec = timeline.clips.reduce(
    (acc, c) => acc + Math.max(0.2, c.out_sec - c.in_sec) / Math.max(0.5, c.speed || 1),
    0
  );
  const activeMusicAsset = musicList.find((m) => m.id === timeline.music_plan?.asset_id) || null;
  const trackDur = Math.max(
    audioDur,
    activeMusicAsset?.duration_sec || 0,
    timeline.music_plan?.track_duration_sec || 0,
    totalVideoSec || 60
  );
  const musicStart = Math.max(0, Number(timeline.music_plan?.start_offset_sec || 0));
  const musicEnd = Math.min(trackDur, musicStart + Math.max(5, totalVideoSec || timeline.target_duration_sec));
  const maxStart = Math.max(0, Math.floor(trackDur - 5));

  const updateOverlay = (id: string, patch: Partial<TextOverlayLayer>) => {
    const next = overlays.map((o) => (o.id === id ? { ...o, ...patch } : o));
    onUpdateTimeline({ ...timeline, text_overlays: next });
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
    onUpdateTimeline({ ...timeline, text_overlays: created });
    onSelectOverlay(created[0].id);
    onNotify('已套用 Reels 字卡範本（可直接在左側構圖視窗拖曳定位）');
  };

  const addBlankLayer = () => {
    const roles: TextOverlayLayer['role'][] = ['title', 'subtitle', 'tag', 'body'];
    const nextRole = roles[overlays.length % roles.length];
    const newOv: TextOverlayLayer = {
      id: `ov_${Date.now()}`,
      role: nextRole,
      text:
        nextRole === 'title'
          ? '輸入大標文字'
          : nextRole === 'subtitle'
          ? '輸入副標文字'
          : nextRole === 'tag'
          ? '📍 地點或小標'
          : '第一行內文\n第二行內文',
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
    onUpdateTimeline({ ...timeline, text_overlays: [...overlays, newOv] });
    onSelectOverlay(newOv.id);
  };

  return (
    <div>
      {/* Clean 4-Part Sub-Nav */}
      <div className="row" style={{ gap: 6, marginBottom: 12 }}>
        <button
          className={`pill ${section === 'music' ? 'active' : ''}`}
          onClick={() => onChangeSection('music')}
        >
          🎵 配樂微調
        </button>
        <button
          className={`pill ${section === 'overlays' ? 'active' : ''}`}
          onClick={() => onChangeSection('overlays')}
        >
          ✨ 常駐字卡 ({overlays.length})
        </button>
        <button
          className={`pill ${section === 'subtitles' ? 'active' : ''}`}
          onClick={() => onChangeSection('subtitles')}
        >
          💬 旁白與標題
        </button>
        <button
          className={`pill ${section === 'voiceover' ? 'active' : ''}`}
          onClick={() => onChangeSection('voiceover')}
        >
          🎙️ AI 配音{timeline.voiceover_enabled ? ' ●' : ''}
        </button>
      </div>

      {/* SECTION 0: INTUITIVE MUSIC SEGMENT & MIXING */}
      {section === 'music' && (
        <div>
          {musicList.length === 0 ? (
            <div className="muted" style={{ padding: '12px 0' }}>
              此專案尚未上傳配樂音檔，請先至「1. 素材匯入」上傳 MP3 / WAV 配樂。
            </div>
          ) : (
            <>
              <div style={{ marginBottom: 10 }}>
                <div className="muted">選擇配樂曲目（{timeline.music_plan?.bpm || 110} BPM）</div>
                <select
                  value={timeline.music_plan?.asset_id || ''}
                  onChange={(e) => {
                    const nextId = e.target.value || null;
                    const found = musicList.find((m) => m.id === nextId);
                    onUpdateTimeline({
                      ...timeline,
                      music_plan: {
                        ...timeline.music_plan,
                        asset_id: nextId,
                        original_name: found?.original_name || '',
                        track_duration_sec: found?.duration_sec || 0,
                        start_offset_sec: 0,
                      },
                    });
                    onNotify(found ? `已切換配樂：${found.original_name}` : '已關閉背景配樂');
                  }}
                >
                  <option value="">（無背景配樂・僅保留現場原音）</option>
                  {musicList.map((m) => (
                    <option key={m.id} value={m.id}>
                      🎵 {m.original_name}（{fmtMMSS(m.duration_sec)}）
                    </option>
                  ))}
                </select>
              </div>

              {timeline.music_plan?.asset_id && (
                <>
                  {/* Visual Music Span Bar */}
                  <div className="music-range-card">
                    <div className="row" style={{ justifyContent: 'space-between', marginBottom: 6 }}>
                      <span style={{ fontSize: 12, fontWeight: 600 }}>
                        截取區間：{fmtMMSS(musicStart)} → {fmtMMSS(musicEnd)}
                      </span>
                      <span className="muted">全曲 {fmtMMSS(trackDur)}</span>
                    </div>

                    <div className="music-track-visual">
                      <div
                        className="music-track-window"
                        style={{
                          left: `${trackDur > 0 ? (musicStart / trackDur) * 100 : 0}%`,
                          width: `${trackDur > 0 ? Math.max(4, ((musicEnd - musicStart) / trackDur) * 100) : 100}%`,
                        }}
                      />
                      {timeline.music_plan.drop_sec != null && trackDur > 0 && (
                        <div
                          className="music-drop-marker"
                          style={{ left: `${Math.min(98, (timeline.music_plan.drop_sec / trackDur) * 100)}%` }}
                          title={`AI 偵測高潮點：${fmtMMSS(timeline.music_plan.drop_sec)}`}
                        />
                      )}
                    </div>

                    <input
                      type="range"
                      min={0}
                      max={maxStart}
                      step={1}
                      value={Math.min(maxStart, Math.round(musicStart))}
                      onChange={(e) => {
                        const nextStart = Number(e.target.value);
                        onUpdateTimeline({
                          ...timeline,
                          music_plan: { ...timeline.music_plan, start_offset_sec: nextStart },
                        });
                        if (audioRef.current && audioRef.current.readyState >= 1) {
                          audioRef.current.currentTime = nextStart;
                        }
                      }}
                    />

                    <div className="row" style={{ gap: 6, marginTop: 4 }}>
                      <button
                        className="teal-btn"
                        style={{ padding: '4px 10px', fontSize: 11 }}
                        onClick={() => {
                          const a = audioRef.current;
                          if (!a) return;
                          a.currentTime = musicStart;
                          a.play().catch(() => {});
                        }}
                      >
                        ▶ 從 {fmtMMSS(musicStart)} 試聽
                      </button>
                      <button
                        className="secondary"
                        style={{ padding: '4px 9px', fontSize: 11 }}
                        onClick={() => {
                          onUpdateTimeline({
                            ...timeline,
                            music_plan: { ...timeline.music_plan, start_offset_sec: 0 },
                          });
                          if (audioRef.current) audioRef.current.currentTime = 0;
                        }}
                      >
                        從頭 0:00
                      </button>
                      {timeline.music_plan.drop_sec != null && timeline.music_plan.drop_sec > 2 && (
                        <button
                          className="secondary"
                          style={{ padding: '4px 9px', fontSize: 11, borderColor: 'var(--teal)' }}
                          onClick={() => {
                            const dropStart = Math.max(0, Math.round((timeline.music_plan.drop_sec || 0) - 2));
                            onUpdateTimeline({
                              ...timeline,
                              music_plan: { ...timeline.music_plan, start_offset_sec: dropStart },
                            });
                            if (audioRef.current) {
                              audioRef.current.currentTime = dropStart;
                              audioRef.current.play().catch(() => {});
                            }
                            onNotify(`已對齊副歌高潮前 2 秒（${fmtMMSS(dropStart)}）`);
                          }}
                        >
                          🎯 跳至副歌高潮 ({fmtMMSS(timeline.music_plan.drop_sec)})
                        </button>
                      )}
                      <button
                        className="secondary"
                        style={{ padding: '4px 10px', fontSize: 11, borderColor: 'var(--accent)' }}
                        disabled={snappingBeats}
                        onClick={onSnapBeats}
                        title="根據目前所選配樂與起始秒數，自動微調時間軸所有鏡頭切點以貼合重拍"
                      >
                        {snappingBeats ? '⏳ 分析重拍中...' : '🧲 鏡頭自動對齊配樂重拍'}
                      </button>
                    </div>

                    <audio
                      ref={audioRef}
                      key={timeline.music_plan.asset_id}
                      src={authMediaUrl(`/api/media/audio/${timeline.music_plan.asset_id}`)}
                      controls
                      onLoadedMetadata={(e) => {
                        if (Number.isFinite(e.currentTarget.duration)) {
                          setAudioDur(e.currentTarget.duration);
                        }
                      }}
                      style={{ width: '100%', height: 32, marginTop: 8 }}
                    />
                  </div>

                  {/* Volume, Fade-In, Fade-Out */}
                  <div className="grid-3" style={{ marginTop: 10 }}>
                    <div>
                      <div className="muted">配樂音量：{Math.round((timeline.audio_mix?.music_gain ?? 0.68) * 100)}%</div>
                      <input
                        type="range"
                        min={0.1}
                        max={1.2}
                        step={0.05}
                        value={timeline.audio_mix?.music_gain ?? 0.68}
                        onChange={(e) =>
                          onUpdateTimeline({
                            ...timeline,
                            audio_mix: { ...timeline.audio_mix, music_gain: Number(e.target.value) },
                          })
                        }
                      />
                    </div>
                    <div>
                      <div className="muted">淡入：{(timeline.music_plan.fade_in_sec ?? 0.6).toFixed(1)}s</div>
                      <input
                        type="range"
                        min={0}
                        max={4}
                        step={0.2}
                        value={timeline.music_plan.fade_in_sec ?? 0.6}
                        onChange={(e) =>
                          onUpdateTimeline({
                            ...timeline,
                            music_plan: { ...timeline.music_plan, fade_in_sec: Number(e.target.value) },
                          })
                        }
                      />
                    </div>
                    <div>
                      <div className="muted">淡出：{(timeline.music_plan.fade_out_sec ?? 1.6).toFixed(1)}s</div>
                      <input
                        type="range"
                        min={0}
                        max={5}
                        step={0.2}
                        value={timeline.music_plan.fade_out_sec ?? 1.6}
                        onChange={(e) =>
                          onUpdateTimeline({
                            ...timeline,
                            music_plan: { ...timeline.music_plan, fade_out_sec: Number(e.target.value) },
                          })
                        }
                      />
                    </div>
                  </div>

                  <label className="check-chip" style={{ marginTop: 8 }}>
                    <input
                      type="checkbox"
                      checked={timeline.audio_mix?.ducking_enabled ?? true}
                      onChange={(e) =>
                        onUpdateTimeline({
                          ...timeline,
                          audio_mix: { ...timeline.audio_mix, ducking_enabled: e.target.checked },
                        })
                      }
                    />
                    原音放大／人聲旁白時自動平滑壓低配樂
                  </label>
                </>
              )}
            </>
          )}
        </div>
      )}

      {/* SECTION 1: REELS PERSISTENT TEXT OVERLAYS */}
      {section === 'overlays' && (
        <div>
          <div className="row" style={{ gap: 5, marginBottom: 10 }}>
            <button className="secondary" style={{ padding: '4px 9px', fontSize: 11 }} onClick={() => applyPreset('cinema_3line')}>
              🎬 電影三行標
            </button>
            <button className="secondary" style={{ padding: '4px 9px', fontSize: 11 }} onClick={() => applyPreset('cafe_left')}>
              ☕ 探店左上卡
            </button>
            <button className="secondary" style={{ padding: '4px 9px', fontSize: 11 }} onClick={() => applyPreset('quote_3line')}>
              ✍️ 文青語錄
            </button>
            <button className="teal-btn" style={{ padding: '4px 10px', fontSize: 11, marginLeft: 'auto' }} onClick={addBlankLayer}>
              ＋ 新增圖層
            </button>
          </div>

          {overlays.length === 0 ? (
            <div className="muted" style={{ padding: '12px 0' }}>
              尚未加入常駐字卡。點擊上方範本一鍵套用，並可直接於左側畫面拖曳座標！
            </div>
          ) : (
            <>
              {/* Compact Layer Chips */}
              <div style={{ display: 'flex', flexDirection: 'column', gap: 5, marginBottom: 10 }}>
                {overlays.map((ov, i) => (
                  <div
                    key={ov.id}
                    onClick={() => onSelectOverlay(ov.id)}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      gap: 6,
                      padding: '6px 9px',
                      borderRadius: 8,
                      cursor: 'pointer',
                      background: activeOv?.id === ov.id ? 'rgba(45,212,191,0.12)' : 'var(--bg-elev)',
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
                          onUpdateTimeline({ ...timeline, text_overlays: next });
                        }}
                      >
                        ✕
                      </button>
                    </div>
                  </div>
                ))}
              </div>

              {/* Active Overlay Editor */}
              {activeOv && (
                <div className="collapse-box" style={{ marginTop: 0 }}>
                  <div style={{ marginBottom: 8 }}>
                    <div className="muted">文字內容（可換行）</div>
                    <textarea
                      rows={2}
                      value={activeOv.text}
                      onChange={(e) => updateOverlay(activeOv.id, { text: e.target.value })}
                    />
                  </div>

                  <div className="grid-2" style={{ marginBottom: 8 }}>
                    <div>
                      <div className="muted">字體</div>
                      <select
                        value={activeOv.font_id}
                        onChange={(e) => updateOverlay(activeOv.id, { font_id: e.target.value })}
                      >
                        {fonts.map((f) => (
                          <option key={f.id} value={f.id}>
                            {f.installed ? '✓ ' : ''}{f.name}
                          </option>
                        ))}
                      </select>
                    </div>
                    <div>
                      <div className="muted">底框與陰影</div>
                      <select
                        value={activeOv.bg_style}
                        onChange={(e) => updateOverlay(activeOv.id, { bg_style: e.target.value as any })}
                      >
                        <option value="shadow">電影微陰影</option>
                        <option value="pill_dark">深色膠囊底框</option>
                        <option value="pill_light">淺色文青底框</option>
                        <option value="outline">質感黑描邊</option>
                        <option value="none">無底無陰影</option>
                      </select>
                    </div>
                  </div>

                  <div className="row" style={{ gap: 6, marginBottom: 8, justifyContent: 'space-between' }}>
                    <div className="row" style={{ gap: 5 }}>
                      {COLOR_SWATCHES.map((sw) => (
                        <button
                          key={sw.hex}
                          title={sw.name}
                          onClick={() => updateOverlay(activeOv.id, { color: sw.hex })}
                          style={{
                            width: 19,
                            height: 19,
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
                        style={{ width: 24, height: 20, padding: 0, border: 'none', background: 'transparent' }}
                        title="自訂色碼"
                      />
                    </div>
                    <div className="row" style={{ gap: 4 }}>
                      {(['left', 'center', 'right'] as const).map((al) => (
                        <button
                          key={al}
                          className={`pill ${activeOv.align === al ? 'active' : ''}`}
                          style={{ padding: '2px 7px', fontSize: 11 }}
                          onClick={() => updateOverlay(activeOv.id, { align: al })}
                        >
                          {al === 'left' ? '靠左' : al === 'center' ? '置中' : '靠右'}
                        </button>
                      ))}
                      <button
                        className={`pill ${activeOv.bold ? 'active' : ''}`}
                        style={{ padding: '2px 7px', fontSize: 11 }}
                        onClick={() => updateOverlay(activeOv.id, { bold: !activeOv.bold })}
                      >
                        粗體
                      </button>
                    </div>
                  </div>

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
                      <div className="muted">水平 X：{Math.round(activeOv.pos_x_pct)}%</div>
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
                      <div className="muted">垂直 Y：{Math.round(activeOv.pos_y_pct)}%</div>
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
            </>
          )}
        </div>
      )}

      {/* SECTION 2: SUBTITLES & OPENING TITLE */}
      {section === 'subtitles' && (
        <div>
          <div className="grid-2" style={{ marginBottom: 10 }}>
            <div>
              <div className="muted">字幕顯示模式</div>
              <select
                value={timeline.subtitle_mode}
                onChange={(e) => onUpdateTimeline({ ...timeline, subtitle_mode: e.target.value as any })}
              >
                <option value="off">完全關閉字幕（純畫面）</option>
                <option value="titles_only">僅顯示片頭與地點標題</option>
                <option value="full">完整旁白與字幕</option>
              </select>
            </div>
            <div>
              <div className="muted">主字體（已內建 {fonts.filter((f) => f.installed).length}/{fonts.length}）</div>
              <select
                value={timeline.font_id}
                onChange={(e) => onUpdateTimeline({ ...timeline, font_id: e.target.value })}
              >
                {fonts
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
                style={{ padding: '3px 9px', fontSize: 11 }}
                onClick={() => setFontCategory(cat)}
              >
                {cat}
              </button>
            ))}
          </div>

          {timeline.subtitle_mode !== 'off' && (
            <>
              <div style={{ marginBottom: 10 }}>
                <div className="muted">片頭標題</div>
                <input
                  value={timeline.opening_title}
                  onChange={(e) => onUpdateTimeline({ ...timeline, opening_title: e.target.value })}
                />
              </div>

              <div className="grid-3">
                <div>
                  <div className="muted">大小：{Math.round((timeline.subtitle_scale ?? 1.0) * 100)}%</div>
                  <input
                    type="range"
                    min={0.6}
                    max={1.8}
                    step={0.05}
                    value={timeline.subtitle_scale ?? 1.0}
                    onChange={(e) => onUpdateTimeline({ ...timeline, subtitle_scale: Number(e.target.value) })}
                  />
                </div>
                <div>
                  <div className="muted">水平 X：{Math.round(timeline.subtitle_pos_x_pct ?? 50)}%</div>
                  <input
                    type="range"
                    min={10}
                    max={90}
                    step={2}
                    value={timeline.subtitle_pos_x_pct ?? 50}
                    onChange={(e) => onUpdateTimeline({ ...timeline, subtitle_pos_x_pct: Number(e.target.value) })}
                  />
                </div>
                <div>
                  <div className="muted">距底 Y：{Math.round(timeline.subtitle_pos_y_pct ?? 26)}%</div>
                  <input
                    type="range"
                    min={5}
                    max={85}
                    step={2}
                    value={timeline.subtitle_pos_y_pct ?? 26}
                    onChange={(e) => onUpdateTimeline({ ...timeline, subtitle_pos_y_pct: Number(e.target.value) })}
                  />
                </div>
              </div>
            </>
          )}
        </div>
      )}

      {/* SECTION 3: AI VOICEOVER */}
      {section === 'voiceover' && (
        <div>
          <label className="check-chip" style={{ marginBottom: 10 }}>
            <input
              type="checkbox"
              checked={timeline.voiceover_enabled}
              onChange={(e) => onUpdateTimeline({ ...timeline, voiceover_enabled: e.target.checked })}
            />
            開啟免費 AI 台灣中文配音（自動平滑壓低配樂）
          </label>

          {timeline.voiceover_enabled ? (
            <>
              <div style={{ marginBottom: 8 }}>
                <div className="muted">配音人聲</div>
                <select
                  value={timeline.voiceover_voice}
                  onChange={(e) => onUpdateTimeline({ ...timeline, voiceover_voice: e.target.value })}
                >
                  {(catalogs?.voices || []).map((v) => (
                    <option key={v.id} value={v.id}>{v.name}</option>
                  ))}
                </select>
              </div>
              <div>
                <div className="muted">旁白腳本</div>
                <textarea
                  rows={4}
                  value={timeline.voiceover_script}
                  onChange={(e) => onUpdateTimeline({ ...timeline, voiceover_script: e.target.value })}
                />
              </div>
            </>
          ) : (
            <div className="muted">目前關閉 AI 配音，僅保留旅遊原音與背景配樂。</div>
          )}
        </div>
      )}
    </div>
  );
}

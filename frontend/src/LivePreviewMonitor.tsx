import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { authMediaUrl } from './api';
import { ensureFontLoaded, resolvePreviewFontFamily } from './fontLoader';
import { LUT_CSS_FALLBACK, WebGLLutRenderer } from './lutShader';
import { Catalogs, JobItem, TextOverlayLayer, TimelineDocument } from './types';

interface LivePreviewMonitorProps {
  projectId: string;
  timeline: TimelineDocument | null;
  aspectRatio: '9:16' | '16:9';
  catalogs: Catalogs | null;
  selectedClipIdx: number;
  selectedOverlayId: string;
  onSelectOverlay: (id: string) => void;
  onUpdateTimeline: (updated: TimelineDocument) => void;
  latestFastJob?: JobItem;
  isRenderingNow: boolean;
  fastVideoUrl: string;
  onTriggerFastPreview: () => void;
  onLoadFastVideo: () => void;
  timelineDirtySinceRender: boolean;
  preferredStyleView?: boolean;
}

type MonitorMode = 'fast_480p' | 'style';
type CompareMode = 'graded' | 'split' | 'original';

function wrapSubtitlePreview(text: string, isVert: boolean): string {
  const maxChars = isVert ? 12 : 22;
  if (text.length <= maxChars) return text;
  const lines: string[] = [];
  for (let i = 0; i < text.length; i += maxChars) {
    lines.push(text.slice(i, i + maxChars));
  }
  return lines.slice(0, 2).join('\n');
}

/**
 * Clean 2-Tab Preview Monitor:
 * - ⚡ 480p 速看: fast full-timeline draft MP4 (real transitions, music mix, LUT, subtitles)
 * - 🎨 濾鏡／字卡構圖: zero-CPU static WebGL LUT frame + 50/50 split compare + draggable Reels text overlays
 */
export default function LivePreviewMonitor({
  projectId,
  timeline,
  aspectRatio,
  catalogs,
  selectedClipIdx,
  selectedOverlayId,
  onSelectOverlay,
  onUpdateTimeline,
  latestFastJob,
  isRenderingNow,
  fastVideoUrl,
  onTriggerFastPreview,
  onLoadFastVideo,
  timelineDirtySinceRender,
  preferredStyleView,
}: LivePreviewMonitorProps) {
  const [mode, setMode] = useState<MonitorMode>('fast_480p');
  const [showSafeZone, setShowSafeZone] = useState(true);
  const [compareMode, setCompareMode] = useState<CompareMode>('graded');
  const [webglReady, setWebglReady] = useState(true);
  const [fontTick, setFontTick] = useState(0);
  const [stageSize, setStageSize] = useState({ w: 248, h: 440 });
  const [draggingTarget, setDraggingTarget] = useState<
    { kind: 'overlay'; id: string } | { kind: 'subtitle' } | null
  >(null);
  const [snapLineX, setSnapLineX] = useState<number | null>(null);
  const [snapLineY, setSnapLineY] = useState<number | null>(null);
  const [snapHud, setSnapHud] = useState<string>('');

  const stageRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const thumbImgRef = useRef<HTMLImageElement | null>(null);
  const glRef = useRef<WebGLLutRenderer | null>(null);
  const lastFastJobIdRef = useRef<string>('');
  const timelineRef = useRef<TimelineDocument | null>(timeline);
  timelineRef.current = timeline;

  const effectiveAspect = timeline?.aspect_ratio || aspectRatio;
  const isVert = effectiveAspect === '9:16';
  const dstAspect = isVert ? 9 / 16 : 16 / 9;

  const clips = timeline?.clips || [];
  const safeIdx = clips.length > 0 ? Math.min(selectedClipIdx, clips.length - 1) : 0;
  const activeClip = clips.length > 0 ? clips[safeIdx] : null;

  const totalTimelineSec = useMemo(() => {
    return clips.reduce((acc, c) => acc + Math.max(0.2, c.out_sec - c.in_sec) / Math.max(0.5, c.speed || 1), 0);
  }, [clips]);

  // Reset when switching projects
  useEffect(() => {
    setMode(latestFastJob ? 'fast_480p' : 'style');
  }, [projectId]);

  // Switch to Style Composition view when user switches to Color / Subtitles inspector tab
  useEffect(() => {
    if (preferredStyleView && timeline && clips.length > 0) {
      setMode('style');
    }
  }, [preferredStyleView, timeline?.project_id, clips.length]);

  // Auto-load & switch when a newly triggered 480p fast preview finishes
  useEffect(() => {
    if (latestFastJob?.id && latestFastJob.id !== lastFastJobIdRef.current) {
      const wasTracked = Boolean(lastFastJobIdRef.current);
      lastFastJobIdRef.current = latestFastJob.id;
      if (wasTracked) {
        onLoadFastVideo();
        setMode('fast_480p');
      }
    }
  }, [latestFastJob?.id, onLoadFastVideo]);

  // Load bundled fonts used in timeline + text overlays
  useEffect(() => {
    if (!timeline || !catalogs?.fonts?.length) return;
    const needed = new Set<string>();
    if (timeline.font_id) needed.add(timeline.font_id);
    for (const ov of timeline.text_overlays || []) {
      if (ov.font_id) needed.add(ov.font_id);
    }
    let cancelled = false;
    Promise.all(Array.from(needed).map((fid) => ensureFontLoaded(fid, catalogs.fonts))).then(() => {
      if (!cancelled) setFontTick((n) => n + 1);
    });
    return () => {
      cancelled = true;
    };
  }, [timeline?.font_id, timeline?.text_overlays, catalogs?.fonts]);

  // Track stage size for exact proportional ASS typography
  useEffect(() => {
    const el = stageRef.current;
    if (!el) return;
    const update = () => {
      const r = el.getBoundingClientRect();
      if (r.width > 20 && r.height > 20) {
        setStageSize({ w: r.width, h: r.height });
      }
    };
    update();
    const ro = new ResizeObserver(update);
    ro.observe(el);
    return () => ro.disconnect();
  }, [effectiveAspect, mode, clips.length]);

  // Initialize WebGL LUT renderer (only for static still frame in 'style' mode -> 0% idle CPU)
  useEffect(() => {
    if (mode !== 'style' || !clips.length) return;
    const canvas = canvasRef.current;
    if (!canvas) return;
    const renderer = WebGLLutRenderer.create(canvas);
    if (!renderer) {
      setWebglReady(false);
      return;
    }
    setWebglReady(true);
    glRef.current = renderer;
    return () => {
      renderer.destroy();
      glRef.current = null;
    };
  }, [mode, clips.length]);

  const drawStillFrame = useCallback(() => {
    if (mode !== 'style') return;
    const renderer = glRef.current;
    const canvas = canvasRef.current;
    const tl = timelineRef.current;
    const img = thumbImgRef.current;
    if (!renderer || !canvas || !tl || !img || img.naturalWidth <= 0) return;

    const targetW = isVert ? 450 : 800;
    const targetH = isVert ? 800 : 450;
    if (canvas.width !== targetW || canvas.height !== targetH) {
      canvas.width = targetW;
      canvas.height = targetH;
    }

    const splitX = compareMode === 'original' ? 1.0 : compareMode === 'split' ? 0.5 : 0.0;
    renderer.renderFrame(img, {
      lutId: tl.lut_id || 'natural_true_color',
      intensity: tl.lut_intensity ?? 0.75,
      srcAspect: img.naturalWidth / img.naturalHeight,
      dstAspect,
      kenBurnsOn: false,
      kenBurnsT: 0,
      splitX,
    });
  }, [mode, isVert, dstAspect, compareMode]);

  useEffect(() => {
    if (!activeClip) return;
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.src = authMediaUrl(`/api/media/thumb/${activeClip.select_id}`);
    img.onload = () => {
      thumbImgRef.current = img;
      drawStillFrame();
    };
  }, [activeClip?.select_id, drawStillFrame]);

  useEffect(() => {
    drawStillFrame();
  }, [drawStillFrame, timeline?.lut_id, timeline?.lut_intensity, effectiveAspect, compareMode, fontTick]);

  // Direct Drag-to-Position handler for Text Overlays & Subtitles
  useEffect(() => {
    if (!draggingTarget) return;

    const onMove = (e: PointerEvent) => {
      const stage = stageRef.current;
      const tl = timelineRef.current;
      if (!stage || !tl) return;
      const rect = stage.getBoundingClientRect();
      if (rect.width <= 0 || rect.height <= 0) return;

      let pctX = ((e.clientX - rect.left) / rect.width) * 100;
      let pctY = ((e.clientY - rect.top) / rect.height) * 100;

      // Precision 6-Edge & Center Magnetic Snapping (using actual text element bounding box!)
      let halfWPct = 10;
      let halfHPct = 4;
      if (draggingTarget.kind === 'overlay') {
        const el = stage.querySelector(`[data-overlay-id="${draggingTarget.id}"]`) as HTMLElement | null;
        if (el) {
          const er = el.getBoundingClientRect();
          halfWPct = ((er.width / 2) / rect.width) * 100;
          halfHPct = ((er.height / 2) / rect.height) * 100;
        }
      }

      const snapTh = 2.2;
      const bottomTarget = showSafeZone && isVert ? 78 : 92;
      let sX: number | null = null;
      let hudX = '';
      if (Math.abs(pctX - 50) <= snapTh) {
        pctX = 50; sX = 50; hudX = '水平置中';
      } else if (Math.abs((pctX - halfWPct) - 6) <= snapTh) {
        pctX = 6 + halfWPct; sX = 6; hudX = '左緣貼齊';
      } else if (Math.abs((pctX + halfWPct) - 94) <= snapTh) {
        pctX = 94 - halfWPct; sX = 94; hudX = '右緣貼齊';
      }

      let sY: number | null = null;
      let hudY = '';
      if (Math.abs(pctY - 50) <= snapTh) {
        pctY = 50; sY = 50; hudY = '垂直置中';
      } else if (Math.abs((pctY - halfHPct) - 8) <= snapTh) {
        pctY = 8 + halfHPct; sY = 8; hudY = '頂緣貼齊';
      } else if (Math.abs((pctY + halfHPct) - bottomTarget) <= snapTh) {
        pctY = bottomTarget - halfHPct; sY = bottomTarget; hudY = '底緣貼齊';
      }

      setSnapLineX(sX);
      setSnapLineY(sY);
      setSnapHud([hudX, hudY].filter(Boolean).join(' · '));

      if (draggingTarget.kind === 'overlay') {
        const nx = Number(Math.max(halfWPct + 2, Math.min(98 - halfWPct, pctX)).toFixed(1));
        const ny = Number(Math.max(halfHPct + 2, Math.min(98 - halfHPct, pctY)).toFixed(1));
        const nextOverlays = (tl.text_overlays || []).map((o) =>
          o.id === draggingTarget.id ? { ...o, pos_x_pct: nx, pos_y_pct: ny } : o
        );
        onUpdateTimeline({ ...tl, text_overlays: nextOverlays });
      } else {
        const nx = Math.round(Math.max(10, Math.min(90, pctX)));
        const fromBottom = Math.round(Math.max(5, Math.min(85, 100 - pctY)));
        onUpdateTimeline({ ...tl, subtitle_pos_x_pct: nx, subtitle_pos_y_pct: fromBottom });
      }
    };

    const onUp = () => {
      setDraggingTarget(null);
      setSnapLineX(null);
      setSnapLineY(null);
      setSnapHud('');
    };

    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
    return () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
    };
  }, [draggingTarget, onUpdateTimeline]);

  const visibleOverlays = useMemo<TextOverlayLayer[]>(() => {
    if (!timeline?.text_overlays?.length) return [];
    return timeline.text_overlays.filter((ov) => ov.enabled && ov.text.trim());
  }, [timeline?.text_overlays]);

  const activeSubtitleText = useMemo(() => {
    if (!timeline || timeline.subtitle_mode !== 'full') return '';
    if (activeClip?.subtitle_text?.trim()) {
      return wrapSubtitlePreview(activeClip.subtitle_text.trim(), isVert);
    }
    const firstLine = (timeline.voiceover_script || '')
      .split(/[。，\n]/)
      .map((s) => s.trim())
      .find(Boolean);
    return firstLine ? wrapSubtitlePreview(firstLine, isVert) : '';
  }, [timeline?.subtitle_mode, activeClip?.subtitle_text, timeline?.voiceover_script, isVert]);

  const currentLutName =
    (catalogs?.luts || []).find((l) => l.id === timeline?.lut_id)?.name || timeline?.lut_id || '自然原色';
  const fonts = catalogs?.fonts || [];
  const mainFontFamily = resolvePreviewFontFamily(timeline?.font_id || 'jason_handwriting', fonts);

  const roleBaseRatio: Record<string, number> = {
    title: isVert ? 0.042 : 0.064,
    subtitle: isVert ? 0.024 : 0.038,
    tag: isVert ? 0.019 : 0.030,
    body: isVert ? 0.023 : 0.035,
  };

  return (
    <div>
      {/* Clean 2-Tab Header */}
      <div className="card-header">
        <div className="row" style={{ gap: 8 }}>
          <h3>🎬 預覽監視器</h3>
          {timeline && (
            <span className="badge">
              {clips.length} 鏡 · {totalTimelineSec.toFixed(1)}s · {effectiveAspect}
            </span>
          )}
          {timelineDirtySinceRender && latestFastJob && (
            <span className="badge" style={{ color: '#fbbf24', borderColor: 'rgba(251,191,36,0.45)' }}>
              ● 已修改
            </span>
          )}
        </div>

        <div className="monitor-mode-tabs">
          <button
            className={mode === 'fast_480p' ? 'active' : ''}
            onClick={() => {
              setMode('fast_480p');
              if (!fastVideoUrl && latestFastJob) onLoadFastVideo();
            }}
          >
            ⚡ 480p 速看{latestFastJob ? ' ✓' : ''}
          </button>
          <button
            className={mode === 'style' ? 'active' : ''}
            onClick={() => setMode('style')}
          >
            🎨 濾鏡／字卡構圖
          </button>
        </div>
      </div>

      {/* Main Monitor Viewport */}
      <div className="monitor-stage">
        {mode === 'fast_480p' ? (
          fastVideoUrl ? (
            <div style={{ width: '100%' }}>
              <video key={fastVideoUrl} src={fastVideoUrl} controls playsInline />
            </div>
          ) : (
            <div className="monitor-empty">
              <div style={{ fontSize: 32, marginBottom: 8 }}>⚡</div>
              <div style={{ fontWeight: 600, marginBottom: 6 }}>
                {latestFastJob ? '480p 速看已就緒' : '點擊「⚡ 480p 速看」快速預覽全片節奏、轉場與配樂'}
              </div>
              <div className="muted" style={{ marginBottom: 14 }}>
                確認沒問題後，直接於下方選擇 1080p 或 4K 匯出成片即可。
              </div>
              <div className="row" style={{ justifyContent: 'center' }}>
                {latestFastJob ? (
                  <button className="teal-btn" onClick={onLoadFastVideo}>
                    ▶ 播放 480p 速看
                  </button>
                ) : (
                  <button
                    className="teal-btn"
                    disabled={!timeline || isRenderingNow}
                    onClick={onTriggerFastPreview}
                  >
                    {isRenderingNow ? '⏳ 極速算圖中...' : '⚡ 立即產生 480p 速看'}
                  </button>
                )}
                {timeline && (
                  <button className="secondary" onClick={() => setMode('style')}>
                    🎨 檢視濾鏡與字卡構圖
                  </button>
                )}
              </div>
            </div>
          )
        ) : !timeline || !activeClip ? (
          <div className="monitor-empty">
            <div style={{ fontSize: 32, marginBottom: 8 }}>🎨</div>
            <div style={{ fontWeight: 600, marginBottom: 6 }}>
              點擊右側「✨ 啟動 AI 專業剪輯大腦」即可預覽濾鏡與字卡構圖
            </div>
            <div className="muted">
              零耗能靜態渲染：調整 20 套濾鏡、50/50 原片對比與直接拖曳字卡座標皆即時反映。
            </div>
          </div>
        ) : (
          <>
            <div
              ref={stageRef}
              className={`live-canvas-frame ${isVert ? 'aspect-9-16' : 'aspect-16-9'}`}
            >
              {webglReady ? (
                <canvas ref={canvasRef} className="live-gl-canvas" style={{ pointerEvents: 'none' }} />
              ) : (
                <img
                  src={authMediaUrl(`/api/media/thumb/${activeClip.select_id}`)}
                  alt={activeClip.original_name}
                  style={{
                    width: '100%',
                    height: '100%',
                    objectFit: 'cover',
                    filter: compareMode === 'original' ? 'none' : LUT_CSS_FALLBACK[timeline.lut_id] || 'none',
                  }}
                />
              )}

              {compareMode === 'split' && (
                <div className="compare-split-line" style={{ pointerEvents: 'none' }}>
                  <span className="compare-pill left">原片</span>
                  <span className="compare-pill right">{currentLutName}</span>
                </div>
              )}

              {draggingTarget && snapLineX !== null && (
                <div
                  style={{
                    position: 'absolute',
                    left: `${snapLineX}%`,
                    top: 0,
                    bottom: 0,
                    width: 1.5,
                    background: snapLineX === 50 ? 'var(--teal)' : '#38bdf8',
                    pointerEvents: 'none',
                    zIndex: 12,
                  }}
                />
              )}
              {draggingTarget && snapLineY !== null && (
                <div
                  style={{
                    position: 'absolute',
                    top: `${snapLineY}%`,
                    left: 0,
                    right: 0,
                    height: 1.5,
                    background: snapLineY === 50 ? 'var(--teal)' : '#38bdf8',
                    pointerEvents: 'none',
                    zIndex: 12,
                  }}
                />
              )}
              {draggingTarget && snapHud && (
                <div
                  style={{
                    position: 'absolute',
                    top: 8,
                    right: 8,
                    background: 'rgba(6, 19, 24, 0.88)',
                    border: '1px solid var(--teal)',
                    color: 'var(--teal)',
                    fontSize: 10,
                    fontWeight: 700,
                    padding: '2px 8px',
                    borderRadius: 99,
                    pointerEvents: 'none',
                    zIndex: 13,
                  }}
                >
                  🧲 {snapHud}
                </div>
              )}

              {showSafeZone && isVert && (
                <>
                  <div className="safezone-top" />
                  <div className="safezone-bottom" />
                  <div className="safezone-right" />
                </>
              )}

              {safeIdx === 0 && timeline.subtitle_mode !== 'off' && Boolean(timeline.opening_title?.trim()) && (
                <div
                  style={{
                    position: 'absolute',
                    left: '50%',
                    top: '50%',
                    transform: 'translate(-50%, -50%)',
                    fontFamily: mainFontFamily,
                    fontSize: Math.max(
                      12,
                      Math.round(stageSize.h * (isVert ? 0.036 : 0.055) * (timeline.subtitle_scale ?? 1))
                    ),
                    fontWeight: 700,
                    color: '#FFFFFF',
                    textAlign: 'center',
                    letterSpacing: '2px',
                    textShadow: '0 2px 10px rgba(0,0,0,0.85), 0 0 3px rgba(0,0,0,0.9)',
                    maxWidth: '84%',
                    pointerEvents: 'none',
                    zIndex: 4,
                  }}
                >
                  {timeline.opening_title}
                </div>
              )}

              {activeSubtitleText && (
                <div
                  onPointerDown={(e) => {
                    e.stopPropagation();
                    setDraggingTarget({ kind: 'subtitle' });
                  }}
                  title="拖曳調整旁白字幕位置"
                  style={{
                    position: 'absolute',
                    left: `${timeline.subtitle_pos_x_pct ?? 50}%`,
                    bottom: `${timeline.subtitle_pos_y_pct ?? 26}%`,
                    transform: 'translateX(-50%)',
                    fontFamily: mainFontFamily,
                    fontSize: Math.max(
                      11,
                      Math.round(stageSize.h * (isVert ? 0.026 : 0.04) * (timeline.subtitle_scale ?? 1))
                    ),
                    color: '#FFFFFF',
                    textAlign: 'center',
                    whiteSpace: 'pre-line',
                    lineHeight: 1.32,
                    maxWidth: isVert ? '78%' : '84%',
                    padding: '2px 7px',
                    borderRadius: 6,
                    textShadow: '0 2px 8px rgba(0,0,0,0.92), 0 0 2px rgba(0,0,0,0.95)',
                    outline: draggingTarget?.kind === 'subtitle' ? '1px dashed var(--teal)' : 'none',
                    cursor: 'grab',
                    userSelect: 'none',
                    zIndex: 6,
                  }}
                >
                  {activeSubtitleText}
                </div>
              )}

              {visibleOverlays.map((ov) => {
                const isSel = selectedOverlayId === ov.id;
                const isDragging = draggingTarget?.kind === 'overlay' && draggingTarget.id === ov.id;
                const baseR = roleBaseRatio[ov.role] ?? 0.026;
                const fPx = Math.max(9, Math.round(stageSize.h * baseR * ((ov.font_size_pct || 100) / 100)));
                const tx = ov.align === 'left' ? '0%' : ov.align === 'right' ? '-100%' : '-50%';
                const ovFont = resolvePreviewFontFamily(ov.font_id, fonts);

                let textShadow = 'none';
                let background = 'transparent';
                let padding = '2px 4px';
                if (ov.bg_style === 'shadow') {
                  textShadow = '0 2px 10px rgba(0,0,0,0.85), 0 1px 3px rgba(0,0,0,0.9)';
                } else if (ov.bg_style === 'outline') {
                  textShadow =
                    '-1.5px -1.5px 0 #000, 1.5px -1.5px 0 #000, -1.5px 1.5px 0 #000, 1.5px 1.5px 0 #000, 0 2px 6px rgba(0,0,0,0.75)';
                } else if (ov.bg_style === 'pill_dark') {
                  background = 'rgba(0, 0, 0, 0.58)';
                  padding = '4px 10px';
                } else if (ov.bg_style === 'pill_light') {
                  background = 'rgba(255, 255, 255, 0.84)';
                  padding = '4px 10px';
                }

                return (
                  <div
                    key={ov.id}
                    data-overlay-id={ov.id}
                    onPointerDown={(e) => {
                      e.stopPropagation();
                      onSelectOverlay(ov.id);
                      setDraggingTarget({ kind: 'overlay', id: ov.id });
                    }}
                    title="直接拖曳移動字卡座標"
                    style={{
                      position: 'absolute',
                      left: `${ov.pos_x_pct}%`,
                      top: `${ov.pos_y_pct}%`,
                      transform: `translate(${tx}, -50%)`,
                      fontFamily: ovFont,
                      fontSize: fPx,
                      fontWeight: ov.bold || ov.role === 'title' ? 700 : 400,
                      color: ov.color || '#FFFFFF',
                      textAlign: ov.align,
                      letterSpacing: `${Math.max(0, (ov.letter_spacing || 0) * (stageSize.h / 960))}px`,
                      whiteSpace: 'pre-line',
                      lineHeight: 1.28,
                      background,
                      padding,
                      borderRadius: 6,
                      textShadow,
                      outline: isDragging
                        ? '2px solid var(--teal)'
                        : isSel
                        ? '1px dashed rgba(45, 212, 191, 0.75)'
                        : '1px solid transparent',
                      cursor: isDragging ? 'grabbing' : 'grab',
                      userSelect: 'none',
                      maxWidth: '90%',
                      zIndex: 8,
                    }}
                  >
                    {ov.text}
                  </div>
                );
              })}

              <div className="live-hud-pill" style={{ pointerEvents: 'none' }}>
                <span>{currentLutName} {Math.round((timeline.lut_intensity ?? 0.75) * 100)}%</span>
              </div>
            </div>

            <div className="row" style={{ width: '100%', justifyContent: 'space-between', marginTop: 8 }}>
              <span className="muted" style={{ fontSize: 11 }}>
                💡 直接拖曳字卡／字幕即可調整位置（零耗能靜態構圖）
              </span>
              <div className="row" style={{ gap: 5 }}>
                <button
                  className={`pill ${compareMode !== 'graded' ? 'active' : ''}`}
                  style={{ padding: '3px 9px', fontSize: 11 }}
                  onClick={() =>
                    setCompareMode((p) => (p === 'graded' ? 'split' : p === 'split' ? 'original' : 'graded'))
                  }
                >
                  {compareMode === 'graded' ? '🎨 濾鏡中' : compareMode === 'split' ? '◧ 50/50對比' : '👁️ 原片'}
                </button>
                {isVert && (
                  <button
                    className={`pill ${showSafeZone ? 'active' : ''}`}
                    style={{ padding: '3px 9px', fontSize: 11 }}
                    onClick={() => setShowSafeZone((v) => !v)}
                  >
                    📐 安全區
                  </button>
                )}
              </div>
            </div>
          </>
        )}
      </div>
    </div>
  );
}

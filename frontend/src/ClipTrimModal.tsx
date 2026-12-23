import React, { useEffect, useRef, useState } from 'react';
import { authMediaUrl } from './api';
import { Catalogs, SelectClip, TimelineClip } from './types';

interface ClipTrimModalProps {
  clip: TimelineClip;
  clipIndex: number;
  totalClips: number;
  siblings: SelectClip[];
  catalogs: Catalogs | null;
  onClose: () => void;
  onUpdateClip: (patch: Partial<TimelineClip>) => void;
  onSyncColorToScene?: () => void;
  onSwapBackup: (nextSel: SelectClip) => void;
  onMovePrev: () => void;
  onMoveNext: () => void;
  onToggleLock: () => void;
  onRemove: () => void;
}

export default function ClipTrimModal({
  clip,
  clipIndex,
  totalClips,
  siblings,
  catalogs,
  onClose,
  onUpdateClip,
  onSyncColorToScene,
  onSwapBackup,
  onMovePrev,
  onMoveNext,
  onToggleLock,
  onRemove,
}: ClipTrimModalProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const initialClipRef = useRef<TimelineClip>({ ...clip });
  const panStartRef = useRef<{ x: number; y: number; px: number; py: number } | null>(null);
  const [showColorTuner, setShowColorTuner] = useState(false);
  const [videoDuration, setVideoDuration] = useState<number>(
    Math.max(clip.source_duration_sec || 0, clip.out_sec + 2)
  );
  const [curTime, setCurTime] = useState<number>(clip.in_sec);
  const cropZoom = Math.max(1, Math.min(2, Number(clip.crop_zoom || 1)));
  const cropPanX = Number(clip.crop_pan_x || 0);
  const cropPanY = Number(clip.crop_pan_y || 0);
  const hasClipChanges =
    clip.in_sec !== initialClipRef.current.in_sec ||
    clip.out_sec !== initialClipRef.current.out_sec ||
    clip.speed !== initialClipRef.current.speed ||
    (clip.crop_zoom || 1) !== (initialClipRef.current.crop_zoom || 1) ||
    (clip.exposure || 0) !== (initialClipRef.current.exposure || 0) ||
    (clip.contrast || 0) !== (initialClipRef.current.contrast || 0) ||
    (clip.warmth || 0) !== (initialClipRef.current.warmth || 0) ||
    (clip.speed_ramp || 'none') !== (initialClipRef.current.speed_ramp || 'none');

  const maxDur = Math.max(videoDuration, clip.out_sec, 1);
  const speed = Math.max(0.5, Number(clip.speed || 1));
  const rawSpan = Math.max(0.4, clip.out_sec - clip.in_sec);
  const playDur = rawSpan / speed;

  useEffect(() => {
    const v = videoRef.current;
    if (!v) return;
    v.playbackRate = speed;
  }, [speed]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  const seekVideo = (t: number) => {
    const v = videoRef.current;
    if (v && v.readyState >= 1) {
      try {
        v.currentTime = t;
      } catch {
        // ignore
      }
    }
    setCurTime(t);
  };

  const setInSec = (nextIn: number) => {
    const clamped = Math.max(0, Math.min(Number((clip.out_sec - 0.5).toFixed(2)), Number(nextIn.toFixed(2))));
    onUpdateClip({
      in_sec: clamped,
      duration_sec: Number((clip.out_sec - clamped).toFixed(2)),
      locked: true,
    });
    seekVideo(clamped);
  };

  const setOutSec = (nextOut: number) => {
    const clamped = Math.min(maxDur, Math.max(Number((clip.in_sec + 0.5).toFixed(2)), Number(nextOut.toFixed(2))));
    onUpdateClip({
      out_sec: clamped,
      duration_sec: Number((clamped - clip.in_sec).toFixed(2)),
      locked: true,
    });
    seekVideo(Math.max(clip.in_sec, clamped - 0.3));
  };

  const handleSwapNext = () => {
    if (siblings.length <= 1) return;
    const curIdx = siblings.findIndex((s) => s.id === clip.select_id);
    const nextSel = siblings[(curIdx + 1) % siblings.length];
    onSwapBackup(nextSel);
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="card modal-panel" onClick={(e) => e.stopPropagation()}>
        {/* Header */}
        <div className="card-header" style={{ marginBottom: 8 }}>
          <div className="row" style={{ gap: 6 }}>
            <span className={`tag-dot tag-${clip.color_tag}`} />
            <h3>
              鏡頭 #{clipIndex + 1} / {totalClips}：{clip.original_name}
            </h3>
            <span className="badge">實播 {playDur.toFixed(1)}s</span>
            {clip.ends_with_settle && <span className="badge">定格✓</span>}
          </div>
          <div className="row" style={{ gap: 5 }}>
            {hasClipChanges && (
              <button
                className="secondary"
                style={{ padding: '4px 9px', fontSize: 12, borderColor: 'var(--yellow)', color: 'var(--yellow)' }}
                onClick={() => onUpdateClip({ ...initialClipRef.current })}
                title="復原打開前的原始設定"
              >
                ↺ 復原本鏡
              </button>
            )}
            <button
              className="secondary"
              style={{ padding: '4px 9px', fontSize: 12 }}
              disabled={clipIndex === 0}
              onClick={onMovePrev}
              title="往前移一格"
            >
              ← 前移
            </button>
            <button
              className="secondary"
              style={{ padding: '4px 9px', fontSize: 12 }}
              disabled={clipIndex === totalClips - 1}
              onClick={onMoveNext}
              title="往後移一格"
            >
              後移 →
            </button>
            <button className="secondary" style={{ padding: '4px 10px', fontSize: 12 }} onClick={onClose}>
              ✕ 完成
            </button>
          </div>
        </div>

        {clip.reason && (
          <div className="muted" style={{ marginBottom: 8 }}>
            {clip.reason}
          </div>
        )}

        {/* Looping Hardware-Decoded Proxy Video (supports live 1.0x-2.0x Zoom + Drag Pan!) */}
        <div
          className="trim-video-wrap"
          style={{ overflow: 'hidden', position: 'relative', cursor: cropZoom > 1.02 ? 'grab' : 'default' }}
          onPointerDown={(e) => {
            if (cropZoom <= 1.02) return;
            panStartRef.current = { x: e.clientX, y: e.clientY, px: cropPanX, py: cropPanY };
          }}
          onPointerMove={(e) => {
            if (!panStartRef.current || cropZoom <= 1.02) return;
            const rect = e.currentTarget.getBoundingClientRect();
            const maxS = Math.max(0.02, 0.5 - 0.5 / cropZoom);
            const nx = Math.max(-maxS, Math.min(maxS, panStartRef.current.px + (e.clientX - panStartRef.current.x) / Math.max(1, rect.width)));
            const ny = Math.max(-maxS, Math.min(maxS, panStartRef.current.py + (e.clientY - panStartRef.current.y) / Math.max(1, rect.height)));
            onUpdateClip({ crop_pan_x: Number(nx.toFixed(3)), crop_pan_y: Number(ny.toFixed(3)), locked: true });
          }}
          onPointerUp={() => { panStartRef.current = null; }}
          onPointerLeave={() => { panStartRef.current = null; }}
        >
          <video
            key={clip.asset_id}
            ref={videoRef}
            src={authMediaUrl(`/api/media/proxy/${clip.asset_id}`)}
            controls
            autoPlay
            playsInline
            style={{
              transform: `scale(${cropZoom}) translate(${cropPanX * 100}%, ${cropPanY * 100}%)`,
              filter: `brightness(${Math.pow(2, clip.exposure || 0).toFixed(2)}) contrast(${(1 + (clip.contrast || 0)).toFixed(2)})`,
            }}
            onLoadedMetadata={(e) => {
              const v = e.currentTarget;
              if (Number.isFinite(v.duration) && v.duration > 0.5) {
                setVideoDuration(Number(v.duration.toFixed(2)));
              }
              v.playbackRate = speed;
              v.currentTime = clip.in_sec;
            }}
            onTimeUpdate={(e) => {
              const v = e.currentTarget;
              setCurTime(v.currentTime);
              if (v.currentTime >= clip.out_sec) {
                v.currentTime = clip.in_sec;
              }
            }}
          />
          {cropZoom > 1.02 && (
            <div style={{ position: 'absolute', top: 8, right: 8, background: 'rgba(6,19,24,0.85)', color: 'var(--teal)', padding: '3px 8px', borderRadius: 6, fontSize: 11, fontWeight: 700, pointerEvents: 'none' }}>
              🖐️ {cropZoom.toFixed(2)}x（拖曳畫面平移構圖）
            </div>
          )}
        </div>

        {/* Single-Clip Zoom Crop (1.0x -> 2.0x) */}
        <div className="row" style={{ justifyContent: 'space-between', marginTop: 8, marginBottom: 4 }}>
          <span style={{ fontSize: 12, color: 'var(--teal)', fontWeight: 600 }}>
            🔍 畫面放大裁切：{cropZoom.toFixed(2)}x（可放大超出畫面框去雜物）
          </span>
          {cropZoom > 1.02 && (
            <button className="secondary" style={{ padding: '2px 8px', fontSize: 11 }} onClick={() => onUpdateClip({ crop_zoom: 1, crop_pan_x: 0, crop_pan_y: 0, locked: true })}>
              ↺ 重置構圖
            </button>
          )}
        </div>
        <input
          type="range"
          min={1}
          max={2}
          step={0.05}
          value={cropZoom}
          onChange={(e) => {
            const nz = Number(e.target.value);
            const maxS = Math.max(0, 0.5 - 0.5 / nz);
            onUpdateClip({
              crop_zoom: nz,
              crop_pan_x: Math.max(-maxS, Math.min(maxS, cropPanX)),
              crop_pan_y: Math.max(-maxS, Math.min(maxS, cropPanY)),
              locked: true,
            });
          }}
        />

        {/* Visual In / Out Trim Section */}
        <div className="trim-box">
          <div className="row" style={{ justifyContent: 'space-between', marginBottom: 6 }}>
            <span style={{ fontSize: 12, fontWeight: 600 }}>
              ✂️ 精華段長短微調（目前播放：{curTime.toFixed(1)}s）
            </span>
            <span className="muted">
              區間：{clip.in_sec.toFixed(2)}s → {clip.out_sec.toFixed(2)}s（素材總長 {maxDur.toFixed(1)}s）
            </span>
          </div>

          <div className="grid-2" style={{ gap: 12 }}>
            <div>
              <div className="row" style={{ justifyContent: 'space-between', marginBottom: 2 }}>
                <span className="muted">開頭 In：{clip.in_sec.toFixed(2)}s</span>
                <div className="row" style={{ gap: 4 }}>
                  <button className="secondary" style={{ padding: '2px 7px', fontSize: 11 }} onClick={() => setInSec(clip.in_sec - 0.5)}>
                    -0.5s
                  </button>
                  <button className="secondary" style={{ padding: '2px 7px', fontSize: 11 }} onClick={() => setInSec(clip.in_sec + 0.5)}>
                    +0.5s
                  </button>
                </div>
              </div>
              <input
                type="range"
                min={0}
                max={Math.max(0.5, Number((clip.out_sec - 0.5).toFixed(2)))}
                step={0.1}
                value={clip.in_sec}
                onChange={(e) => setInSec(Number(e.target.value))}
              />
            </div>

            <div>
              <div className="row" style={{ justifyContent: 'space-between', marginBottom: 2 }}>
                <span className="muted">結尾 Out：{clip.out_sec.toFixed(2)}s</span>
                <div className="row" style={{ gap: 4 }}>
                  <button className="secondary" style={{ padding: '2px 7px', fontSize: 11 }} onClick={() => setOutSec(clip.out_sec - 0.5)}>
                    -0.5s
                  </button>
                  <button className="secondary" style={{ padding: '2px 7px', fontSize: 11 }} onClick={() => setOutSec(clip.out_sec + 0.5)}>
                    +0.5s
                  </button>
                </div>
              </div>
              <input
                type="range"
                min={Number((clip.in_sec + 0.5).toFixed(2))}
                max={maxDur}
                step={0.1}
                value={clip.out_sec}
                onChange={(e) => setOutSec(Number(e.target.value))}
              />
            </div>
          </div>
        </div>

        {/* Speed, Speed Ramp & Single-Clip Subtitle */}
        <div className="grid-2" style={{ marginTop: 10 }}>
          <div>
            <div className="muted">播放速度 / 曲線變速</div>
            <div className="row" style={{ gap: 6 }}>
              <select
                style={{ flex: 1 }}
                value={String(clip.speed || 1)}
                onChange={(e) => onUpdateClip({ speed: Number(e.target.value), locked: true })}
              >
                <option value="0.5">0.5x 絲滑慢動作</option>
                <option value="0.75">0.75x 電影微慢</option>
                <option value="1">1.0x 原速</option>
                <option value="1.25">1.25x 輕快過渡</option>
                <option value="1.5">1.5x 快進</option>
              </select>
              <select
                style={{ flex: 1 }}
                value={clip.speed_ramp || 'none'}
                onChange={(e) => onUpdateClip({ speed_ramp: e.target.value as any, locked: true })}
              >
                <option value="none">等速</option>
                <option value="whip_in_out">⚡ 甩鏡加速</option>
                <option value="hero_slowmo">🎬 高光慢動作</option>
              </select>
            </div>
          </div>
          <div>
            <div className="muted">單句字幕（留空保留呼吸感）</div>
            <input
              placeholder="輸入本鏡專屬字幕"
              value={clip.subtitle_text}
              onChange={(e) => onUpdateClip({ subtitle_text: e.target.value })}
            />
          </div>
        </div>

        {/* Collapsible Per-Clip Exposure / Contrast / Warmth Micro-Grading + Same-Scene Sync */}
        <div style={{ marginTop: 10 }}>
          <button
            className="collapse-trigger"
            style={{ width: '100%', textAlign: 'left' }}
            onClick={() => setShowColorTuner((v) => !v)}
          >
            ☀️ 本鏡基礎調色微調（曝光 / 對比 / 暖度救片）{showColorTuner ? ' ▲' : ' ▼'}
          </button>
          {showColorTuner && (
            <div className="collapse-box" style={{ marginTop: 6 }}>
              <div className="grid-2" style={{ gap: 10 }}>
                <div>
                  <div className="muted">曝光：{(clip.exposure || 0).toFixed(2)}</div>
                  <input type="range" min={-0.5} max={0.5} step={0.05} value={clip.exposure || 0} onChange={(e) => onUpdateClip({ exposure: Number(e.target.value) })} />
                </div>
                <div>
                  <div className="muted">對比：{(clip.contrast || 0).toFixed(2)}</div>
                  <input type="range" min={-0.4} max={0.4} step={0.05} value={clip.contrast || 0} onChange={(e) => onUpdateClip({ contrast: Number(e.target.value) })} />
                </div>
                <div>
                  <div className="muted">暖度：{(clip.warmth || 0).toFixed(2)}</div>
                  <input type="range" min={-0.4} max={0.4} step={0.05} value={clip.warmth || 0} onChange={(e) => onUpdateClip({ warmth: Number(e.target.value) })} />
                </div>
                <div className="row" style={{ alignItems: 'flex-end', gap: 6 }}>
                  <button className="secondary" style={{ fontSize: 11 }} onClick={() => onUpdateClip({ exposure: 0, contrast: 0, warmth: 0 })}>
                    ↺ 歸零
                  </button>
                  {onSyncColorToScene && (
                    <button className="teal-btn" style={{ fontSize: 11, padding: '6px 10px' }} onClick={onSyncColorToScene}>
                      ✨ 同步同景點鏡頭
                    </button>
                  )}
                </div>
              </div>
            </div>
          )}
        </div>

        {/* Footer Actions */}
        <div className="row" style={{ marginTop: 12, justifyContent: 'space-between' }}>
          <div className="row" style={{ gap: 6 }}>
            {siblings.length > 1 && (
              <button
                className="secondary"
                style={{ padding: '6px 10px', fontSize: 12, borderColor: 'var(--teal)' }}
                onClick={handleSwapNext}
              >
                🔄 換同景點備用鏡 ({siblings.length})
              </button>
            )}
            <button
              className="secondary"
              style={{
                padding: '6px 10px',
                fontSize: 12,
                borderColor: clip.original_audio_gain >= 0.65 ? 'var(--yellow)' : undefined,
              }}
              onClick={() => {
                const boosted = clip.original_audio_gain < 0.65;
                onUpdateClip({ keep_original_audio: true, original_audio_gain: boosted ? 0.88 : 0.25 });
              }}
            >
              {clip.original_audio_gain >= 0.65 ? '🔊 原音放大中' : '🔈 放大原音'}
            </button>
            <button className="secondary" style={{ padding: '6px 10px', fontSize: 12 }} onClick={onToggleLock}>
              {clip.locked ? '🔒 已鎖定' : '🔓 鎖定'}
            </button>
          </div>

          <button className="danger" style={{ padding: '6px 11px', fontSize: 12 }} onClick={onRemove}>
            🗑️ 移除此鏡
          </button>
        </div>
      </div>
    </div>
  );
}

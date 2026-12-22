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
  onSwapBackup,
  onMovePrev,
  onMoveNext,
  onToggleLock,
  onRemove,
}: ClipTrimModalProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [videoDuration, setVideoDuration] = useState<number>(
    Math.max(clip.source_duration_sec || 0, clip.out_sec + 2)
  );
  const [curTime, setCurTime] = useState<number>(clip.in_sec);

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

        {/* Looping Hardware-Decoded Proxy Video */}
        <div className="trim-video-wrap">
          <video
            key={clip.asset_id}
            ref={videoRef}
            src={authMediaUrl(`/api/media/proxy/${clip.asset_id}`)}
            controls
            autoPlay
            playsInline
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
        </div>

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

        {/* Speed & Single-Clip Subtitle (Transitions are edited directly on the timeline!) */}
        <div className="grid-2" style={{ marginTop: 10 }}>
          <div>
            <div className="muted">播放速度</div>
            <select
              value={String(clip.speed || 1)}
              onChange={(e) => onUpdateClip({ speed: Number(e.target.value), locked: true })}
            >
              <option value="0.5">0.5x 絲滑慢動作</option>
              <option value="0.75">0.75x 電影微慢</option>
              <option value="1">1.0x 原速</option>
              <option value="1.25">1.25x 輕快過渡</option>
              <option value="1.5">1.5x 快進</option>
            </select>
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

import React, { useMemo, useState } from 'react';
import { authMediaUrl } from './api';
import { Catalogs, SelectClip, TimelineClip, TimelineDocument } from './types';

interface TimelineFilmstripProps {
  timeline: TimelineDocument;
  selects: SelectClip[];
  catalogs: Catalogs | null;
  selectedClipIdx: number;
  onClickClip: (idx: number) => void;
  onUpdateTimeline: (updated: TimelineDocument) => void;
  onNotify: (msg: string) => void;
}

const SCALE_LABELS: Record<string, string> = {
  wide: '遠景',
  medium: '中景',
  close: '特寫',
  closeup: '特寫',
  detail: '細節',
};

const COLOR_FILTERS: { id: string; label: string }[] = [
  { id: 'all', label: '全部' },
  { id: 'red', label: '紅標・神畫面' },
  { id: 'blue', label: '藍標・大遠景' },
  { id: 'green', label: '綠標・特寫' },
  { id: 'yellow', label: '黃標・人物' },
];

function shortTransitionLabel(transId: string, transitions: Catalogs['transitions']): string {
  const found = transitions.find((t) => t.id === transId);
  if (!found) return transId;
  // Strip parenthetical English for ultra-clean timeline badge (e.g. "推近縮放 (Zoom In)" -> "推近縮放")
  return found.name.replace(/\s*\([^)]*\)\s*/g, '').trim();
}

export default function TimelineFilmstrip({
  timeline,
  selects,
  catalogs,
  selectedClipIdx,
  onClickClip,
  onUpdateTimeline,
  onNotify,
}: TimelineFilmstripProps) {
  const [showNotes, setShowNotes] = useState(false);
  const [dragFromIdx, setDragFromIdx] = useState<number | null>(null);
  const [dragOverIdx, setDragOverIdx] = useState<number | null>(null);
  const [transPickerTarget, setTransPickerTarget] = useState<'intro' | 'outro' | number | null>(null);
  const [addClipOpen, setAddClipOpen] = useState(false);
  const [addColorFilter, setAddColorFilter] = useState<string>('all');

  const transitions = catalogs?.transitions || [];
  const transCategories = useMemo(() => {
    const cats = Array.from(new Set(transitions.map((t) => t.category)));
    return cats;
  }, [transitions]);

  const handleReorder = (fromIdx: number, toIdx: number) => {
    if (fromIdx === toIdx || fromIdx < 0 || toIdx < 0) return;
    const nextClips = [...timeline.clips];
    const [moved] = nextClips.splice(fromIdx, 1);
    nextClips.splice(toIdx, 0, moved);
    onUpdateTimeline({ ...timeline, clips: nextClips });
    onNotify(`已將鏡頭 #${fromIdx + 1} 移至 #${toIdx + 1}`);
  };

  const introTrans =
    timeline.intro_transition ?? (timeline.cinema_bookends_enabled === false ? 'hard_cut' : 'fade_black');
  const outroTrans =
    timeline.outro_transition ?? (timeline.cinema_bookends_enabled === false ? 'hard_cut' : 'fade_black');

  const handleSetTransition = (target: 'intro' | 'outro' | number, transId: string) => {
    const label = shortTransitionLabel(transId, transitions);
    if (target === 'intro') {
      onUpdateTimeline({
        ...timeline,
        intro_transition: transId,
        cinema_bookends_enabled: transId !== 'hard_cut' || outroTrans !== 'hard_cut',
      });
      setTransPickerTarget(null);
      onNotify(transId === 'hard_cut' ? '已取消片頭進場轉場' : `已設定片頭轉場：${label}`);
      return;
    }
    if (target === 'outro') {
      onUpdateTimeline({
        ...timeline,
        outro_transition: transId,
        cinema_bookends_enabled: transId !== 'hard_cut' || introTrans !== 'hard_cut',
      });
      setTransPickerTarget(null);
      onNotify(transId === 'hard_cut' ? '已取消片尾收尾轉場' : `已設定片尾轉場：${label}`);
      return;
    }
    const nextClips = [...timeline.clips];
    if (!nextClips[target]) return;
    nextClips[target] = {
      ...nextClips[target],
      transition_in: transId,
      transition_duration: transId === 'hard_cut' ? 0 : nextClips[target].transition_duration || 0.4,
    };
    onUpdateTimeline({ ...timeline, clips: nextClips });
    setTransPickerTarget(null);
    onNotify(
      transId === 'hard_cut'
        ? `已移除鏡頭 #${target}→#${target + 1} 的轉場（恢復硬切）`
        : `已於鏡頭 #${target}→#${target + 1} 插入轉場：${label}`
    );
  };

  const handleAppendSelect = (sel: SelectClip) => {
    const newClip: TimelineClip = {
      clip_id: `clip_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      select_id: sel.id,
      asset_id: sel.asset_id,
      original_name: sel.original_name,
      color_tag: sel.color_tag,
      shot_scale: sel.shot_scale || 'medium',
      in_sec: sel.in_sec,
      out_sec: sel.out_sec,
      duration_sec: sel.duration_sec,
      speed: 1.0,
      transition_in: 'hard_cut',
      transition_duration: 0.35,
      j_cut_sec: 0,
      l_cut_sec: 0,
      keep_original_audio: true,
      original_audio_gain: 0.35,
      subtitle_text: '',
      location_title: '',
      is_breathing_shot: sel.shot_scale === 'wide',
      is_hook: false,
      roll_type: sel.roll_type || 'B',
      cluster_id: sel.cluster_id || 0,
      ends_with_settle: Boolean(sel.ends_with_settle),
      source_duration_sec: sel.out_sec,
      locked: true,
      reason: '手動從四色精選補入時間軸',
    };
    onUpdateTimeline({ ...timeline, clips: [...timeline.clips, newClip] });
    setAddClipOpen(false);
    onNotify(`已補入鏡頭 #${timeline.clips.length + 1}（${sel.in_sec}s–${sel.out_sec}s）`);
  };

  const usableSelects = useMemo(() => {
    return selects.filter((s) => !s.excluded && (addColorFilter === 'all' || s.color_tag === addColorFilter));
  }, [selects, addColorFilter]);

  const usedSelectIds = useMemo(() => new Set(timeline.clips.map((c) => c.select_id)), [timeline.clips]);

  return (
    <div className="card">
      <div className="card-header" style={{ marginBottom: 6 }}>
        <div className="row" style={{ gap: 8 }}>
          <h3>🎞️ 視覺化膠片時間軸</h3>
          <span className="muted" style={{ fontSize: 11 }}>
            點擊鏡頭可預覽裁切 · 拖曳卡片換順序 · 點片段中間「＋」插入轉場
          </span>
        </div>
        {timeline.director_notes?.length > 0 && (
          <button
            className="collapse-trigger"
            onClick={() => setShowNotes((v) => !v)}
          >
            ✨ AI 導演筆記{showNotes ? ' ▲' : ' ▼'}
          </button>
        )}
      </div>

      {showNotes && timeline.director_notes?.length > 0 && (
        <div className="collapse-box" style={{ marginTop: 0, marginBottom: 10, fontSize: 12 }}>
          {timeline.director_notes.map((n, i) => (
            <div key={i} className="muted" style={{ marginBottom: i < timeline.director_notes.length - 1 ? 4 : 0 }}>
              • {n}
            </div>
          ))}
        </div>
      )}

      {/* Horizontal Filmstrip with Intro/Outro + Inter-Clip Transition Nodes + Drag Reorder */}
      <div className="filmstrip-track scroller">
        {/* Intro Transition Node (Before Clip #1) */}
        <button
          type="button"
          className={`trans-node ${introTrans !== 'hard_cut' ? 'has-trans' : ''}`}
          onClick={() => setTransPickerTarget('intro')}
          title="設定片頭進場轉場特效（第 1 顆鏡頭之前）"
        >
          {introTrans !== 'hard_cut' ? `片頭·${shortTransitionLabel(introTrans, transitions)}` : '片頭＋'}
        </button>

        {timeline.clips.map((c, idx) => {
          const hasTrans = idx > 0 && c.transition_in && c.transition_in !== 'hard_cut';
          const playDur = c.duration_sec / (c.speed || 1);
          const scaleText = SCALE_LABELS[c.shot_scale] || '';

          return (
            <React.Fragment key={c.clip_id}>
              {/* Clickable Transition Slot between Clip idx-1 and Clip idx */}
              {idx > 0 && (
                <button
                  type="button"
                  className={`trans-node ${hasTrans ? 'has-trans' : ''}`}
                  onClick={(e) => {
                    e.stopPropagation();
                    setTransPickerTarget(idx);
                  }}
                  title={
                    hasTrans
                      ? `轉場：${shortTransitionLabel(c.transition_in, transitions)}（點擊更換或移除）`
                      : `在鏡頭 #${idx} 與 #${idx + 1} 之間插入轉場特效`
                  }
                >
                  {hasTrans ? shortTransitionLabel(c.transition_in, transitions) : '＋'}
                </button>
              )}

              {/* Draggable Clip Card */}
              <div
                draggable
                onDragStart={(e) => {
                  setDragFromIdx(idx);
                  e.dataTransfer.effectAllowed = 'move';
                }}
                onDragOver={(e) => {
                  e.preventDefault();
                  if (dragOverIdx !== idx) setDragOverIdx(idx);
                }}
                onDragLeave={() => {
                  if (dragOverIdx === idx) setDragOverIdx(null);
                }}
                onDrop={(e) => {
                  e.preventDefault();
                  if (dragFromIdx !== null && dragFromIdx !== idx) {
                    handleReorder(dragFromIdx, idx);
                  }
                  setDragFromIdx(null);
                  setDragOverIdx(null);
                }}
                onDragEnd={() => {
                  setDragFromIdx(null);
                  setDragOverIdx(null);
                }}
                className={`film-clip ${idx === selectedClipIdx ? 'selected' : ''} ${c.locked ? 'locked' : ''} ${
                  dragOverIdx === idx && dragFromIdx !== idx ? 'drag-over' : ''
                }`}
                onClick={() => onClickClip(idx)}
                title={`${c.original_name}（點擊預覽與微調長短，拖曳可調整順序）`}
              >
                <div className="film-clip-thumb">
                  <img src={authMediaUrl(`/api/media/thumb/${c.select_id}`)} alt={c.original_name} loading="lazy" />
                  <span className="film-clip-num">#{idx + 1}{c.locked ? ' 🔒' : ''}</span>
                  <span className="film-clip-dur">{playDur.toFixed(1)}s</span>
                  <span className="film-clip-edit-hint">▶ 預覽微調</span>
                </div>
                <div className="film-clip-meta">
                  <div className="row" style={{ gap: 4 }}>
                    <span className={`tag-dot tag-${c.color_tag}`} style={{ marginRight: 0 }} />
                    <span className={`badge ${c.roll_type === 'A' ? 'roll-a' : 'roll-b'}`}>{c.roll_type || 'B'}</span>
                    {scaleText && <span className="muted" style={{ fontSize: 10 }}>{scaleText}</span>}
                    {(c.speed || 1) !== 1 && <span className="badge">{c.speed}x</span>}
                    {c.original_audio_gain >= 0.65 && <span className="badge">🔊</span>}
                  </div>
                  <div className="film-clip-range">
                    {c.in_sec.toFixed(1)}s – {c.out_sec.toFixed(1)}s
                  </div>
                </div>
              </div>
            </React.Fragment>
          );
        })}

        {/* Outro Transition Node (After Last Clip) */}
        <button
          type="button"
          className={`trans-node ${outroTrans !== 'hard_cut' ? 'has-trans' : ''}`}
          onClick={() => setTransPickerTarget('outro')}
          title="設定片尾收尾轉場特效（最後一顆鏡頭之後）"
        >
          {outroTrans !== 'hard_cut' ? `片尾·${shortTransitionLabel(outroTrans, transitions)}` : '片尾＋'}
        </button>

        {/* Add Clip from Selects Card */}
        <button
          type="button"
          className="add-clip-card"
          onClick={() => setAddClipOpen(true)}
          title="從四色精選補插一顆鏡頭到時間軸"
        >
          <span style={{ fontSize: 22, lineHeight: 1 }}>＋</span>
          <span>補鏡頭</span>
        </button>
      </div>

      {/* TRANSITION PICKER MODAL (30 transitions — Intro / Between Clips / Outro) */}
      {transPickerTarget !== null && (
        <div className="modal-backdrop" onClick={() => setTransPickerTarget(null)}>
          <div className="card modal-panel" style={{ maxWidth: 580 }} onClick={(e) => e.stopPropagation()}>
            <div className="card-header" style={{ marginBottom: 10 }}>
              <h3>
                ✨{' '}
                {transPickerTarget === 'intro'
                  ? '片頭進場轉場（第 1 鏡前）'
                  : transPickerTarget === 'outro'
                  ? '片尾收尾轉場（最後一鏡後）'
                  : `轉場特效（鏡頭 #${transPickerTarget} → #${transPickerTarget + 1}）`}
              </h3>
              <button className="secondary" style={{ padding: '4px 10px', fontSize: 12 }} onClick={() => setTransPickerTarget(null)}>
                ✕ 關閉
              </button>
            </div>

            {transCategories.map((cat) => (
              <div key={cat} style={{ marginBottom: 12 }}>
                <div className="muted" style={{ marginBottom: 6, fontWeight: 600 }}>{cat}</div>
                <div className="row" style={{ gap: 6 }}>
                  {transitions
                    .filter((t) => t.category === cat)
                    .map((t) => {
                      const currentVal =
                        transPickerTarget === 'intro'
                          ? introTrans
                          : transPickerTarget === 'outro'
                          ? outroTrans
                          : timeline.clips[transPickerTarget]?.transition_in;
                      const active = currentVal === t.id;
                      return (
                        <button
                          key={t.id}
                          className={`pill ${active ? 'active' : ''}`}
                          style={{ padding: '6px 11px', fontSize: 12 }}
                          onClick={() => handleSetTransition(transPickerTarget, t.id)}
                        >
                          {shortTransitionLabel(t.id, transitions)}
                        </button>
                      );
                    })}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* ADD CLIP FROM SELECTS MODAL */}
      {addClipOpen && (
        <div className="modal-backdrop" onClick={() => setAddClipOpen(false)}>
          <div className="card modal-panel" style={{ maxWidth: 760 }} onClick={(e) => e.stopPropagation()}>
            <div className="card-header" style={{ marginBottom: 10 }}>
              <h3>＋ 從四色精選補入鏡頭到時間軸</h3>
              <button className="secondary" style={{ padding: '4px 10px', fontSize: 12 }} onClick={() => setAddClipOpen(false)}>
                ✕ 關閉
              </button>
            </div>

            <div className="row" style={{ gap: 6, marginBottom: 12 }}>
              {COLOR_FILTERS.map((cf) => (
                <button
                  key={cf.id}
                  className={`pill ${addColorFilter === cf.id ? 'active' : ''}`}
                  style={{ padding: '4px 10px', fontSize: 11 }}
                  onClick={() => setAddColorFilter(cf.id)}
                >
                  {cf.label}
                </button>
              ))}
            </div>

            <div className="media-grid scroller" style={{ maxHeight: 420, overflowY: 'auto', paddingRight: 4 }}>
              {usableSelects.map((s) => {
                const alreadyIn = usedSelectIds.has(s.id);
                return (
                  <div
                    key={s.id}
                    className="select-card"
                    style={{ cursor: 'pointer', borderColor: alreadyIn ? 'var(--border)' : 'var(--border-strong)' }}
                    onClick={() => handleAppendSelect(s)}
                  >
                    <img src={authMediaUrl(`/api/media/thumb/${s.id}`)} alt={s.original_name} loading="lazy" />
                    <div className="select-card-body">
                      <div className="row" style={{ justifyContent: 'space-between', marginBottom: 4 }}>
                        <div className="row" style={{ gap: 4 }}>
                          <span className={`tag-dot tag-${s.color_tag}`} style={{ marginRight: 0 }} />
                          <strong>{s.in_sec}s–{s.out_sec}s</strong>
                        </div>
                        {alreadyIn ? (
                          <span className="muted" style={{ fontSize: 10 }}>已在時間軸</span>
                        ) : (
                          <span className="badge">＋ 加入</span>
                        )}
                      </div>
                      <div className="muted" style={{ fontSize: 11, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                        {s.summary || s.original_name}
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

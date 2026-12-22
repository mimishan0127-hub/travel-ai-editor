import { authMediaUrl } from './api';
import { Catalogs } from './types';

type FontEntry = Catalogs['fonts'][number];

const loadedFontIds = new Set<string>();
const pendingFontIds = new Set<string>();

/**
 * Dynamically load a bundled portable TTF font from /api/media/font/{fontId}
 * via the browser FontFace API so live preview renders the exact FFmpeg ASS font.
 */
export async function ensureFontLoaded(fontId: string, fonts: FontEntry[] = []): Promise<void> {
  if (!fontId || loadedFontIds.has(fontId) || pendingFontIds.has(fontId)) return;
  const entry = fonts.find((f) => f.id === fontId);
  if (!entry || !entry.file || !entry.installed || !entry.family) {
    loadedFontIds.add(fontId);
    return;
  }
  if (typeof FontFace === 'undefined' || !document.fonts) return;

  pendingFontIds.add(fontId);
  try {
    const url = authMediaUrl(`/api/media/font/${encodeURIComponent(fontId)}`);
    const face = new FontFace(entry.family, `url("${url}") format("truetype")`);
    const loaded = await face.load();
    document.fonts.add(loaded);
    loadedFontIds.add(fontId);
  } catch {
    // Keep fallback silently if network/font file is unavailable
  } finally {
    pendingFontIds.delete(fontId);
  }
}

/**
 * Resolve CSS font-family stack matching backend/app/services/fonts_subtitles.py
 */
export function resolvePreviewFontFamily(fontId: string, fonts: FontEntry[] = []): string {
  const entry = fonts.find((f) => f.id === fontId);
  if (!entry) {
    return '"Microsoft JhengHei", "Noto Sans TC", sans-serif';
  }
  const parts: string[] = [];
  if (entry.family) parts.push(`"${entry.family}"`);
  if (entry.fallback && entry.fallback !== entry.family) parts.push(`"${entry.fallback}"`);
  parts.push('"Microsoft JhengHei"', '"Noto Sans TC"', 'sans-serif');
  return parts.join(', ');
}

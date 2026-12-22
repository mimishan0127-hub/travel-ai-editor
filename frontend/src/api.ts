const TOKEN_KEY = 'tae_device_token';
const HOST_KEY = 'tae_host_url';

export function getSavedToken(): string {
  return localStorage.getItem(TOKEN_KEY) || '';
}

export function saveToken(token: string): void {
  if (token) localStorage.setItem(TOKEN_KEY, token);
  else localStorage.removeItem(TOKEN_KEY);
}

export function getHostUrl(): string {
  return localStorage.getItem(HOST_KEY) || '';
}

export function saveHostUrl(url: string): void {
  const clean = url.trim().replace(/\/+$/, '');
  if (clean) localStorage.setItem(HOST_KEY, clean);
  else localStorage.removeItem(HOST_KEY);
}

export function buildApiUrl(path: string): string {
  const base = getHostUrl();
  return `${base}${path}`;
}

export function authMediaUrl(path: string): string {
  const tok = getSavedToken();
  const base = buildApiUrl(path);
  return tok ? `${base}?token=${encodeURIComponent(tok)}` : base;
}

export async function apiFetch<T = any>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers || {});
  const tok = getSavedToken();
  if (tok && !headers.has('Authorization')) {
    headers.set('Authorization', `Bearer ${tok}`);
  }
  if (!(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  const resp = await fetch(buildApiUrl(path), { ...init, headers });
  if (!resp.ok) {
    let detail = `HTTP ${resp.status}`;
    try {
      const err = await resp.json();
      if (err?.detail) detail = err.detail;
    } catch {
      // ignore
    }
    throw new Error(detail);
  }
  return resp.json();
}

/**
 * Resumable chunked upload (2MB chunks with automatic 3x retry per chunk)
 * Safe for large 4K travel videos over Tailscale & mobile Wi-Fi/5G.
 */
export async function uploadFileChunked(
  projectId: string,
  file: File,
  kind: 'video' | 'music',
  onProgress: (pct: number) => void
): Promise<any> {
  const CHUNK_SIZE = 2 * 1024 * 1024;
  const totalChunks = Math.max(1, Math.ceil(file.size / CHUNK_SIZE));
  const uploadId = `${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;

  for (let idx = 0; idx < totalChunks; idx++) {
    const start = idx * CHUNK_SIZE;
    const end = Math.min(file.size, start + CHUNK_SIZE);
    const blob = file.slice(start, end);

    let ok = false;
    for (let attempt = 0; attempt < 3; attempt++) {
      try {
        const fd = new FormData();
        fd.append('upload_id', uploadId);
        fd.append('chunk_index', String(idx));
        fd.append('chunk', blob, file.name);
        await apiFetch(`/api/projects/${projectId}/upload/chunk`, {
          method: 'POST',
          body: fd,
        });
        ok = true;
        break;
      } catch {
        await new Promise((r) => setTimeout(r, 700 * (attempt + 1)));
      }
    }
    if (!ok) {
      throw new Error(`分片 ${idx + 1}/${totalChunks} 上傳失敗，請檢查網路後重試`);
    }
    onProgress(Math.round(((idx + 1) / totalChunks) * 100));
  }

  return apiFetch(`/api/projects/${projectId}/upload/complete`, {
    method: 'POST',
    body: JSON.stringify({
      upload_id: uploadId,
      filename: file.name,
      total_chunks: totalChunks,
      kind,
    }),
  });
}

from __future__ import annotations

import json
import sqlite3
import uuid
from contextlib import contextmanager
from datetime import datetime, timezone
from typing import Any, Dict, Iterator, List, Optional

from .config import settings


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


@contextmanager
def get_conn() -> Iterator[sqlite3.Connection]:
    settings.db_path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(settings.db_path), timeout=30)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL;")
    conn.execute("PRAGMA foreign_keys=ON;")
    try:
        yield conn
        conn.commit()
    finally:
        conn.close()


def init_db() -> None:
    with get_conn() as conn:
        conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS projects (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                core_emotion TEXT NOT NULL DEFAULT 'warm_healing',
                aspect_ratio TEXT NOT NULL DEFAULT '9:16',
                target_duration_sec REAL NOT NULL DEFAULT 45.0,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS media_assets (
                id TEXT PRIMARY KEY,
                project_id TEXT NOT NULL,
                kind TEXT NOT NULL, -- 'video' | 'music'
                original_name TEXT NOT NULL,
                sha256 TEXT NOT NULL,
                file_path TEXT NOT NULL,
                normalized_path TEXT,
                proxy_path TEXT,
                thumb_path TEXT,
                duration_sec REAL DEFAULT 0,
                width INTEGER DEFAULT 0,
                height INTEGER DEFAULT 0,
                fps REAL DEFAULT 0,
                is_vfr INTEGER DEFAULT 0,
                is_hdr INTEGER DEFAULT 0,
                rotation INTEGER DEFAULT 0,
                captured_at TEXT,
                gps_lat REAL,
                gps_lon REAL,
                location_label TEXT,
                day_index INTEGER DEFAULT 1,
                quality_score REAL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'uploaded',
                meta_json TEXT DEFAULT '{}',
                created_at TEXT NOT NULL,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS selects_clips (
                id TEXT PRIMARY KEY,
                project_id TEXT NOT NULL,
                asset_id TEXT NOT NULL,
                in_sec REAL NOT NULL,
                out_sec REAL NOT NULL,
                duration_sec REAL NOT NULL,
                color_tag TEXT NOT NULL, -- 'red' | 'blue' | 'green' | 'yellow'
                shot_scale TEXT NOT NULL, -- 'wide' | 'medium' | 'closeup' | 'detail'
                motion_type TEXT DEFAULT 'steady',
                special_tag TEXT, -- 'whip_pan' | 'bokeh' | null
                quality_score REAL DEFAULT 0,
                stability_score REAL DEFAULT 0,
                sharpness_score REAL DEFAULT 0,
                focus_x REAL DEFAULT 0.5,
                focus_y REAL DEFAULT 0.5,
                summary TEXT DEFAULT '',
                thumb_path TEXT,
                excluded INTEGER DEFAULT 0,
                must_include INTEGER DEFAULT 0,
                created_at TEXT NOT NULL,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE,
                FOREIGN KEY(asset_id) REFERENCES media_assets(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS timelines (
                project_id TEXT PRIMARY KEY,
                timeline_json TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS jobs (
                id TEXT PRIMARY KEY,
                project_id TEXT NOT NULL,
                job_type TEXT NOT NULL,
                status TEXT NOT NULL, -- 'queued' | 'running' | 'completed' | 'failed'
                progress REAL DEFAULT 0,
                message TEXT DEFAULT '',
                result_json TEXT DEFAULT '{}',
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS auth_devices (
                id TEXT PRIMARY KEY,
                device_name TEXT NOT NULL,
                token_hash TEXT NOT NULL UNIQUE,
                expires_at TEXT NOT NULL,
                revoked INTEGER DEFAULT 0,
                created_at TEXT NOT NULL,
                last_used_at TEXT
            );

            CREATE TABLE IF NOT EXISTS pairing_codes (
                code_hash TEXT PRIMARY KEY,
                expires_at TEXT NOT NULL,
                used INTEGER DEFAULT 0,
                created_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS user_preferences (
                feature_key TEXT PRIMARY KEY,
                weight_delta REAL NOT NULL DEFAULT 0.0,
                hits INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL
            );
            """
        )
        # Non-destructive schema migrations for existing projects (e.g. 大阪1)
        migrations = [
            "ALTER TABLE selects_clips ADD COLUMN roll_type TEXT DEFAULT 'B'",
            "ALTER TABLE selects_clips ADD COLUMN cluster_id INTEGER DEFAULT 0",
            "ALTER TABLE selects_clips ADD COLUMN backup_rank INTEGER DEFAULT 1",
            "ALTER TABLE selects_clips ADD COLUMN ends_with_settle INTEGER DEFAULT 0",
            "ALTER TABLE selects_clips ADD COLUMN tilt_deg REAL DEFAULT 0.0",
            "ALTER TABLE selects_clips ADD COLUMN highlight_score REAL DEFAULT 0.5",
            "ALTER TABLE selects_clips ADD COLUMN content_tags TEXT DEFAULT '[]'",
            "ALTER TABLE selects_clips ADD COLUMN hist_json TEXT DEFAULT '[]'",
            "ALTER TABLE selects_clips ADD COLUMN asset_duration_sec REAL DEFAULT 0.0",
            "ALTER TABLE selects_clips ADD COLUMN pan_x REAL DEFAULT 0.0",
            "ALTER TABLE selects_clips ADD COLUMN color_temp REAL DEFAULT 0.0",
        ]
        for sql in migrations:
            try:
                conn.execute(sql)
            except sqlite3.OperationalError:
                pass


# --- Auth Helpers ---
def insert_pairing_code(code_hash: str, expires_at: str) -> None:
    with get_conn() as conn:
        conn.execute(
            "INSERT INTO pairing_codes (code_hash, expires_at, used, created_at) VALUES (?, ?, 0, ?)",
            (code_hash, expires_at, _now_iso()),
        )


def consume_pairing_code(code_hash: str) -> Optional[Dict[str, Any]]:
    now = _now_iso()
    with get_conn() as conn:
        row = conn.execute(
            "SELECT * FROM pairing_codes WHERE code_hash = ? AND used = 0 AND expires_at > ?",
            (code_hash, now),
        ).fetchone()
        if not row:
            return None
        conn.execute("UPDATE pairing_codes SET used = 1 WHERE code_hash = ?", (code_hash,))
        return dict(row)


def insert_auth_device(device_name: str, token_hash: str, expires_at: str) -> str:
    device_id = str(uuid.uuid4())
    with get_conn() as conn:
        conn.execute(
            "INSERT INTO auth_devices (id, device_name, token_hash, expires_at, revoked, created_at) "
            "VALUES (?, ?, ?, ?, 0, ?)",
            (device_id, device_name, token_hash, expires_at, _now_iso()),
        )
    return device_id


def verify_auth_token(token_hash: str) -> Optional[Dict[str, Any]]:
    now = _now_iso()
    with get_conn() as conn:
        row = conn.execute(
            "SELECT id, device_name, expires_at FROM auth_devices "
            "WHERE token_hash = ? AND revoked = 0 AND expires_at > ?",
            (token_hash, now),
        ).fetchone()
        if not row:
            return None
        conn.execute("UPDATE auth_devices SET last_used_at = ? WHERE id = ?", (now, row["id"]))
        return {"device_id": row["id"], "device_name": row["device_name"]}


def list_auth_devices() -> List[Dict[str, Any]]:
    with get_conn() as conn:
        rows = conn.execute(
            "SELECT id, device_name, expires_at, revoked, created_at, last_used_at "
            "FROM auth_devices ORDER BY created_at DESC"
        ).fetchall()
        return [dict(r) for r in rows]


def revoke_auth_device(device_id: str) -> bool:
    with get_conn() as conn:
        cur = conn.execute("UPDATE auth_devices SET revoked = 1 WHERE id = ?", (device_id,))
        return cur.rowcount > 0


# --- Project & Asset Helpers ---
def create_project(
    name: str,
    core_emotion: str = "warm_healing",
    aspect_ratio: str = "9:16",
    target_duration_sec: float = 45.0,
) -> Dict[str, Any]:
    pid = str(uuid.uuid4())[:12]
    now = _now_iso()
    with get_conn() as conn:
        conn.execute(
            "INSERT INTO projects (id, name, core_emotion, aspect_ratio, target_duration_sec, created_at, updated_at) "
            "VALUES (?, ?, ?, ?, ?, ?, ?)",
            (pid, name, core_emotion, aspect_ratio, target_duration_sec, now, now),
        )
    return get_project(pid)  # type: ignore[return-value]


def list_projects() -> List[Dict[str, Any]]:
    with get_conn() as conn:
        rows = conn.execute("SELECT * FROM projects ORDER BY updated_at DESC").fetchall()
        return [dict(r) for r in rows]


def get_project(project_id: str) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute("SELECT * FROM projects WHERE id = ?", (project_id,)).fetchone()
        return dict(row) if row else None


def delete_project(project_id: str) -> bool:
    with get_conn() as conn:
        conn.execute("DELETE FROM jobs WHERE project_id = ?", (project_id,))
        cur = conn.execute("DELETE FROM projects WHERE id = ?", (project_id,))
        return cur.rowcount > 0


def find_asset_by_sha256(project_id: str, sha256: str) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute(
            "SELECT * FROM media_assets WHERE project_id = ? AND sha256 = ?",
            (project_id, sha256),
        ).fetchone()
        return dict(row) if row else None


def upsert_media_asset(asset: Dict[str, Any]) -> Dict[str, Any]:
    now = _now_iso()
    asset_id = asset.get("id") or str(uuid.uuid4())[:12]
    with get_conn() as conn:
        conn.execute(
            """
            INSERT INTO media_assets (
                id, project_id, kind, original_name, sha256, file_path,
                normalized_path, proxy_path, thumb_path, duration_sec,
                width, height, fps, is_vfr, is_hdr, rotation,
                captured_at, gps_lat, gps_lon, location_label, day_index,
                quality_score, status, meta_json, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                normalized_path=excluded.normalized_path,
                proxy_path=excluded.proxy_path,
                thumb_path=excluded.thumb_path,
                duration_sec=excluded.duration_sec,
                width=excluded.width,
                height=excluded.height,
                fps=excluded.fps,
                is_vfr=excluded.is_vfr,
                is_hdr=excluded.is_hdr,
                rotation=excluded.rotation,
                captured_at=excluded.captured_at,
                gps_lat=excluded.gps_lat,
                gps_lon=excluded.gps_lon,
                location_label=excluded.location_label,
                day_index=excluded.day_index,
                quality_score=excluded.quality_score,
                status=excluded.status,
                meta_json=excluded.meta_json
            """,
            (
                asset_id,
                asset["project_id"],
                asset["kind"],
                asset["original_name"],
                asset["sha256"],
                asset["file_path"],
                asset.get("normalized_path"),
                asset.get("proxy_path"),
                asset.get("thumb_path"),
                asset.get("duration_sec", 0.0),
                asset.get("width", 0),
                asset.get("height", 0),
                asset.get("fps", 0.0),
                1 if asset.get("is_vfr") else 0,
                1 if asset.get("is_hdr") else 0,
                asset.get("rotation", 0),
                asset.get("captured_at"),
                asset.get("gps_lat"),
                asset.get("gps_lon"),
                asset.get("location_label"),
                asset.get("day_index", 1),
                asset.get("quality_score", 0.0),
                asset.get("status", "ready"),
                json.dumps(asset.get("meta", {}), ensure_ascii=False),
                asset.get("created_at") or now,
            ),
        )
    return get_asset(asset_id)  # type: ignore[return-value]


def get_asset(asset_id: str) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute("SELECT * FROM media_assets WHERE id = ?", (asset_id,)).fetchone()
        return dict(row) if row else None


def delete_asset(project_id: str, asset_id: str) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute(
            "SELECT * FROM media_assets WHERE id = ? AND project_id = ?",
            (asset_id, project_id),
        ).fetchone()
        if not row:
            return None
        asset = dict(row)
        conn.execute("DELETE FROM media_assets WHERE id = ?", (asset_id,))
        return asset


def list_assets(project_id: str, kind: Optional[str] = None) -> List[Dict[str, Any]]:
    with get_conn() as conn:
        if kind:
            rows = conn.execute(
                "SELECT * FROM media_assets WHERE project_id = ? AND kind = ? ORDER BY day_index ASC, captured_at ASC, created_at ASC",
                (project_id, kind),
            ).fetchall()
        else:
            rows = conn.execute(
                "SELECT * FROM media_assets WHERE project_id = ? ORDER BY kind ASC, day_index ASC, captured_at ASC",
                (project_id,),
            ).fetchall()
        return [dict(r) for r in rows]


def replace_selects_for_asset(project_id: str, asset_id: str, clips: List[Dict[str, Any]]) -> None:
    now = _now_iso()
    with get_conn() as conn:
        conn.execute("DELETE FROM selects_clips WHERE asset_id = ?", (asset_id,))
        for c in clips:
            conn.execute(
                """
                INSERT INTO selects_clips (
                    id, project_id, asset_id, in_sec, out_sec, duration_sec,
                    color_tag, shot_scale, motion_type, special_tag,
                    quality_score, stability_score, sharpness_score,
                    focus_x, focus_y, summary, thumb_path, excluded, must_include,
                    roll_type, cluster_id, backup_rank, ends_with_settle,
                    tilt_deg, highlight_score, content_tags, hist_json, asset_duration_sec,
                    pan_x, color_temp,
                    created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    c.get("id") or str(uuid.uuid4())[:12],
                    project_id,
                    asset_id,
                    c["in_sec"],
                    c["out_sec"],
                    c["duration_sec"],
                    c.get("color_tag", "blue"),
                    c.get("shot_scale", "medium"),
                    c.get("motion_type", "steady"),
                    c.get("special_tag"),
                    c.get("quality_score", 0.5),
                    c.get("stability_score", 0.5),
                    c.get("sharpness_score", 0.5),
                    c.get("focus_x", 0.5),
                    c.get("focus_y", 0.5),
                    c.get("summary", ""),
                    c.get("thumb_path"),
                    1 if c.get("excluded") else 0,
                    1 if c.get("must_include") else 0,
                    c.get("roll_type", "B"),
                    int(c.get("cluster_id", 0)),
                    int(c.get("backup_rank", 1)),
                    1 if c.get("ends_with_settle") else 0,
                    float(c.get("tilt_deg", 0.0)),
                    float(c.get("highlight_score", c.get("quality_score", 0.5))),
                    json.dumps(c.get("content_tags", []), ensure_ascii=False),
                    json.dumps(c.get("hist_vec", [])),
                    float(c.get("asset_duration_sec", 0.0)),
                    float(c.get("pan_x", 0.0)),
                    float(c.get("color_temp", 0.0)),
                    now,
                ),
            )


def list_selects(project_id: str) -> List[Dict[str, Any]]:
    with get_conn() as conn:
        rows = conn.execute(
            """
            SELECT s.*, a.original_name, a.day_index, a.captured_at, a.location_label,
                   a.normalized_path, a.proxy_path, a.file_path, a.duration_sec AS source_duration_sec
            FROM selects_clips s
            JOIN media_assets a ON s.asset_id = a.id
            WHERE s.project_id = ?
            ORDER BY a.day_index ASC, a.captured_at ASC, s.in_sec ASC
            """,
            (project_id,),
        ).fetchall()
        out = []
        for r in rows:
            d = dict(r)
            try:
                d["content_tags"] = json.loads(d.get("content_tags") or "[]")
            except Exception:
                d["content_tags"] = []
            try:
                d["hist_vec"] = json.loads(d.get("hist_json") or "[]")
            except Exception:
                d["hist_vec"] = []
            out.append(d)
        return out


def update_select_flags(
    clip_id: str,
    must_include: Optional[bool] = None,
    excluded: Optional[bool] = None,
    color_tag: Optional[str] = None,
) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute("SELECT * FROM selects_clips WHERE id = ?", (clip_id,)).fetchone()
        if not row:
            return None
        new_must = (1 if must_include else 0) if must_include is not None else row["must_include"]
        new_excl = (1 if excluded else 0) if excluded is not None else row["excluded"]
        new_tag = color_tag if color_tag is not None else row["color_tag"]
        conn.execute(
            "UPDATE selects_clips SET must_include = ?, excluded = ?, color_tag = ? WHERE id = ?",
            (new_must, new_excl, new_tag, clip_id),
        )
        updated = conn.execute("SELECT * FROM selects_clips WHERE id = ?", (clip_id,)).fetchone()
        return dict(updated) if updated else None


def save_timeline(project_id: str, timeline_dict: Dict[str, Any]) -> None:
    now = _now_iso()
    with get_conn() as conn:
        conn.execute(
            """
            INSERT INTO timelines (project_id, timeline_json, updated_at)
            VALUES (?, ?, ?)
            ON CONFLICT(project_id) DO UPDATE SET
                timeline_json=excluded.timeline_json,
                updated_at=excluded.updated_at
            """,
            (project_id, json.dumps(timeline_dict, ensure_ascii=False), now),
        )
        conn.execute("UPDATE projects SET updated_at = ? WHERE id = ?", (now, project_id))


def get_timeline(project_id: str) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute(
            "SELECT timeline_json FROM timelines WHERE project_id = ?", (project_id,)
        ).fetchone()
        return json.loads(row["timeline_json"]) if row else None


# --- Persistent Job Queue ---
def create_job(project_id: str, job_type: str, message: str = "排隊中") -> Dict[str, Any]:
    jid = str(uuid.uuid4())[:12]
    now = _now_iso()
    with get_conn() as conn:
        conn.execute(
            "INSERT INTO jobs (id, project_id, job_type, status, progress, message, result_json, created_at, updated_at) "
            "VALUES (?, ?, ?, 'queued', 0.0, ?, '{}', ?, ?)",
            (jid, project_id, job_type, message, now, now),
        )
    return get_job(jid)  # type: ignore[return-value]


def update_job(
    job_id: str,
    status: Optional[str] = None,
    progress: Optional[float] = None,
    message: Optional[str] = None,
    result: Optional[Dict[str, Any]] = None,
) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute("SELECT * FROM jobs WHERE id = ?", (job_id,)).fetchone()
        if not row:
            return None
        conn.execute(
            "UPDATE jobs SET status = ?, progress = ?, message = ?, result_json = ?, updated_at = ? WHERE id = ?",
            (
                status or row["status"],
                progress if progress is not None else row["progress"],
                message if message is not None else row["message"],
                json.dumps(result, ensure_ascii=False) if result is not None else row["result_json"],
                _now_iso(),
                job_id,
            ),
        )
        return get_job(job_id)


def get_job(job_id: str) -> Optional[Dict[str, Any]]:
    with get_conn() as conn:
        row = conn.execute("SELECT * FROM jobs WHERE id = ?", (job_id,)).fetchone()
        if not row:
            return None
        d = dict(row)
        d["result"] = json.loads(d.pop("result_json") or "{}")
        return d


def list_jobs(project_id: Optional[str] = None, limit: int = 30) -> List[Dict[str, Any]]:
    with get_conn() as conn:
        if project_id:
            rows = conn.execute(
                "SELECT * FROM jobs WHERE project_id = ? ORDER BY created_at DESC LIMIT ?",
                (project_id, limit),
            ).fetchall()
        else:
            rows = conn.execute(
                "SELECT * FROM jobs ORDER BY created_at DESC LIMIT ?", (limit,)
            ).fetchall()
        out = []
        for r in rows:
            d = dict(r)
            d["result"] = json.loads(d.pop("result_json") or "{}")
            out.append(d)
        return out


# --- Gentle Preference Memory (clamped +/-0.15, +/-0.025 per feedback) ---
def record_preference_feedback(feature_keys: List[str], delta: float = -0.025) -> None:
    """Gently nudge user preference weights (+/-0.025 per action, strictly clamped to [-0.15, +0.15])."""
    now = _now_iso()
    with get_conn() as conn:
        for key in feature_keys:
            if not key:
                continue
            row = conn.execute(
                "SELECT weight_delta, hits FROM user_preferences WHERE feature_key = ?", (key,)
            ).fetchone()
            cur = float(row["weight_delta"]) if row else 0.0
            hits = int(row["hits"]) if row else 0
            nxt = round(max(-0.15, min(0.15, cur + delta)), 4)
            conn.execute(
                """
                INSERT INTO user_preferences (feature_key, weight_delta, hits, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(feature_key) DO UPDATE SET
                    weight_delta=excluded.weight_delta,
                    hits=excluded.hits,
                    updated_at=excluded.updated_at
                """,
                (key, nxt, hits + 1, now),
            )


def get_preference_weights() -> Dict[str, float]:
    with get_conn() as conn:
        rows = conn.execute("SELECT feature_key, weight_delta FROM user_preferences").fetchall()
        return {r["feature_key"]: float(r["weight_delta"]) for r in rows}


def reset_preferences() -> None:
    with get_conn() as conn:
        conn.execute("DELETE FROM user_preferences")

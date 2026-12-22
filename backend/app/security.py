from __future__ import annotations

import hashlib
import ipaddress
import re
import secrets
import socket
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Optional
from urllib.parse import urlparse

from fastapi import Depends, HTTPException, Request, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from .config import settings
from . import db

bearer_scheme = HTTPBearer(auto_error=False)

SAFE_FILENAME_RE = re.compile(r"[^A-Za-z0-9._\-\u4e00-\u9fff]+")


def sanitize_filename(name: str) -> str:
    """Strip directory components and dangerous characters from uploaded filenames."""
    base = Path(name).name.strip()
    if not base or base in {".", ".."}:
        return f"file_{secrets.token_hex(4)}"
    cleaned = SAFE_FILENAME_RE.sub("_", base)
    return cleaned[:160]


def safe_resolve_under(base_dir: Path, *parts: str) -> Path:
    """Resolve a path and guarantee it stays strictly inside base_dir (anti Path Traversal)."""
    base_resolved = base_dir.resolve()
    candidate = (base_resolved.joinpath(*parts)).resolve()
    try:
        candidate.relative_to(base_resolved)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="非法路徑存取：目標超出安全白名單目錄",
        ) from exc
    return candidate


def hash_secret(raw: str) -> str:
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def is_localhost_request(request: Request) -> bool:
    client_host = request.client.host if request.client else ""
    return client_host in {"127.0.0.1", "::1", "localhost"}


def create_pairing_code(ttl_minutes: int = 5) -> dict:
    """Generate a short-lived, single-use QR pairing code."""
    code = secrets.token_urlsafe(24)
    expires_at = (datetime.now(timezone.utc) + timedelta(minutes=ttl_minutes)).isoformat()
    db.insert_pairing_code(hash_secret(code), expires_at)
    return {"code": code, "expires_at": expires_at, "ttl_minutes": ttl_minutes}


def exchange_pairing_code(code: str, device_name: str) -> dict:
    """Exchange a valid one-time pairing code for a revocable short-lived device Bearer token."""
    code_hash = hash_secret(code.strip())
    record = db.consume_pairing_code(code_hash)
    if not record:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="配對碼無效、已使用或已過期，請在電腦端重新產生 QR Code",
        )

    raw_token = f"tae_{secrets.token_urlsafe(32)}"
    expires_at = (
        datetime.now(timezone.utc) + timedelta(days=settings.token_ttl_days)
    ).isoformat()
    device_id = db.insert_auth_device(
        device_name=sanitize_filename(device_name) or "Android_Device",
        token_hash=hash_secret(raw_token),
        expires_at=expires_at,
    )
    return {
        "device_id": device_id,
        "device_name": device_name,
        "token": raw_token,
        "expires_at": expires_at,
    }


def require_auth(
    request: Request,
    creds: Optional[HTTPAuthorizationCredentials] = Depends(bearer_scheme),
) -> dict:
    """Enforce revocable Bearer token auth for remote clients; localhost stays convenient."""
    if not settings.require_auth:
        return {"device_id": "local-open", "device_name": "Localhost"}

    if is_localhost_request(request) and creds is None:
        return {"device_id": "localhost", "device_name": "Local Computer"}

    token = creds.credentials if creds else request.query_params.get("token")
    if not token:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="需要裝置配對驗證，請掃描電腦端一次性 QR Code 完成配對",
        )

    device = db.verify_auth_token(hash_secret(token))
    if not device:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="存取憑證無效、已撤銷或已過期，請重新配對裝置",
        )
    return device


def validate_external_import_url(url: str) -> str:
    """Strict SSRF defense for optional link import: HTTPS only, domain allowlist, no private IPs."""
    if not settings.allow_link_import:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="連結匯入功能預設關閉以確保資安；若需開啟請在 .env 設定 ALLOW_LINK_IMPORT=true",
        )

    parsed = urlparse(url.strip())
    if parsed.scheme != "https" or not parsed.hostname:
        raise HTTPException(status_code=400, detail="僅允許 HTTPS 合法網址")

    host = parsed.hostname.lower()
    if not any(host == d or host.endswith(f".{d}") for d in settings.allowed_import_domains):
        raise HTTPException(
            status_code=403,
            detail=f"網域 {host} 不在允許白名單中（{', '.join(settings.allowed_import_domains)}）",
        )

    try:
        infos = socket.getaddrinfo(host, 443, proto=socket.IPPROTO_TCP)
    except socket.gaierror as exc:
        raise HTTPException(status_code=400, detail="無法解析目標網域") from exc

    for info in infos:
        ip_str = info[4][0]
        ip_obj = ipaddress.ip_address(ip_str)
        if (
            ip_obj.is_private
            or ip_obj.is_loopback
            or ip_obj.is_link_local
            or ip_obj.is_multicast
            or ip_obj.is_reserved
        ):
            raise HTTPException(
                status_code=403,
                detail="安全攔截：禁止存取內網或本機位址（SSRF 防護）",
            )
    return url.strip()

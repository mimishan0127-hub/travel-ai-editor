from __future__ import annotations

import os
import shutil
import string
from pathlib import Path
from typing import List, Optional

from dotenv import load_dotenv

PROJECT_ROOT = Path(__file__).resolve().parents[2]
ENV_FILE = PROJECT_ROOT / ".env"

if ENV_FILE.exists():
    load_dotenv(ENV_FILE)


def _bool_env(key: str, default: bool = False) -> bool:
    val = os.getenv(key)
    if val is None:
        return default
    return val.strip().lower() in {"1", "true", "yes", "on"}


def _find_binary(name: str) -> str:
    """Locate ffmpeg/ffprobe in PATH or standard WinGet install locations."""
    direct = shutil.which(name)
    if direct:
        return direct

    # Search WinGet Links & Packages on Windows so freshly installed FFmpeg works without reboot
    local_app = os.getenv("LOCALAPPDATA", "")
    candidates = [
        Path(local_app) / "Microsoft" / "WinGet" / "Links" / f"{name}.exe",
    ]
    winget_pkgs = Path(local_app) / "Microsoft" / "WinGet" / "Packages"
    if winget_pkgs.exists():
        for match in winget_pkgs.glob(f"Gyan.FFmpeg*/**/bin/{name}.exe"):
            candidates.append(match)

    for cand in candidates:
        if cand.exists():
            return str(cand)
    return name


class Settings:
    """Runtime settings with hot-switchable DATA_DIR for easy drive/PC migration."""

    def __init__(self) -> None:
        self.project_root: Path = PROJECT_ROOT
        self.env_file: Path = ENV_FILE
        self.host: str = os.getenv("HOST", "127.0.0.1")
        self.port: int = int(os.getenv("PORT", "8765"))
        self.require_auth: bool = _bool_env("REQUIRE_AUTH", True)
        self.token_ttl_days: int = int(os.getenv("TOKEN_TTL_DAYS", "14"))
        self.gemini_api_key: str = os.getenv("GEMINI_API_KEY", "").strip()
        self.gemini_model: str = os.getenv("GEMINI_MODEL", "gemini-2.5-flash").strip()
        self.video_encoder: str = os.getenv("VIDEO_ENCODER", "auto").strip().lower()
        self.low_spec_mode: bool = _bool_env("LOW_SPEC_MODE", False)
        self.allow_link_import: bool = _bool_env("ALLOW_LINK_IMPORT", False)
        self.max_import_file_mb: int = int(os.getenv("MAX_IMPORT_FILE_MB", "4096"))
        raw_domains = os.getenv(
            "ALLOWED_IMPORT_DOMAINS",
            "drive.google.com,drive.usercontent.google.com",
        )
        self.allowed_import_domains: List[str] = [
            d.strip().lower() for d in raw_domains.split(",") if d.strip()
        ]
        watch = os.getenv("WATCH_IMPORT_DIR", "").strip()
        self.watch_import_dir: Optional[Path] = Path(watch).resolve() if watch else None

        # DATA_DIR: default D:\TravelAIEditorData, fallback to project_root/data if unavailable
        desired_data = os.getenv("DATA_DIR", r"D:\TravelAIEditorData").strip()
        self.data_dir: Path = self._init_data_dir(desired_data)
        self.ffmpeg_bin: str = _find_binary("ffmpeg")
        self.ffprobe_bin: str = _find_binary("ffprobe")

    def _init_data_dir(self, desired: str) -> Path:
        target = Path(desired)
        try:
            target.mkdir(parents=True, exist_ok=True)
            test_file = target / ".write_test"
            test_file.write_text("ok", encoding="utf-8")
            test_file.unlink(missing_ok=True)
            resolved = target.resolve()
        except OSError:
            fallback = (self.project_root / "data").resolve()
            fallback.mkdir(parents=True, exist_ok=True)
            resolved = fallback

        for sub in (
            "uploads",
            "chunks",
            "normalized",
            "proxies",
            "music",
            "renders",
            "luts",
            "fonts",
            "sfx",
            "temp",
            "db",
        ):
            (resolved / sub).mkdir(parents=True, exist_ok=True)
        return resolved

    @property
    def db_path(self) -> Path:
        return self.data_dir / "db" / "travel_editor.sqlite3"

    def list_available_drives(self) -> List[dict]:
        drives: List[dict] = []
        if os.name == "nt":
            for letter in string.ascii_uppercase:
                root = Path(f"{letter}:\\")
                try:
                    if not root.exists():
                        continue
                    usage = shutil.disk_usage(root)
                    drives.append(
                        {
                            "drive": f"{letter}:\\",
                            "total_gb": round(usage.total / (1024**3), 2),
                            "free_gb": round(usage.free / (1024**3), 2),
                            "recommended_path": f"{letter}:\\TravelAIEditorData",
                        }
                    )
                except OSError:
                    continue
        else:
            usage = shutil.disk_usage("/")
            drives.append(
                {
                    "drive": "/",
                    "total_gb": round(usage.total / (1024**3), 2),
                    "free_gb": round(usage.free / (1024**3), 2),
                    "recommended_path": str(Path.home() / "TravelAIEditorData"),
                }
            )
        return drives

    def update_env_key(self, key: str, value: str) -> None:
        """Safely update a key in the local .env file."""
        lines: List[str] = []
        if self.env_file.exists():
            lines = self.env_file.read_text(encoding="utf-8").splitlines()
        elif (self.project_root / ".env.example").exists():
            lines = (self.project_root / ".env.example").read_text(encoding="utf-8").splitlines()

        updated = False
        new_lines: List[str] = []
        for line in lines:
            if line.strip().startswith(f"{key}="):
                new_lines.append(f"{key}={value}")
                updated = True
            else:
                new_lines.append(line)
        if not updated:
            new_lines.append(f"{key}={value}")

        self.env_file.write_text("\n".join(new_lines) + "\n", encoding="utf-8")

    def switch_data_dir(self, new_path_str: str) -> Path:
        """Switch active DATA_DIR and persist to .env for drive/PC migration."""
        new_path = Path(new_path_str.strip())
        if not new_path.is_absolute():
            raise ValueError("DATA_DIR 必須是絕對路徑（例如 D:\\TravelAIEditorData）")
        resolved = self._init_data_dir(str(new_path))
        self.data_dir = resolved
        self.update_env_key("DATA_DIR", str(resolved))
        return resolved

    def set_watch_import_dir(self, new_path_str: str) -> Optional[Path]:
        """Set or clear WATCH_IMPORT_DIR (e.g. Google Drive Desktop private synced folder) and persist to .env."""
        cleaned = new_path_str.strip().strip('"').strip("'")
        if not cleaned:
            self.watch_import_dir = None
            self.update_env_key("WATCH_IMPORT_DIR", "")
            return None
        target = Path(cleaned)
        if not target.is_absolute():
            raise ValueError("請貼上完整的資料夾路徑（例如 G:\\我的雲端硬碟\\大阪旅遊 或 D:\\大阪影片）")
        if not target.exists() or not target.is_dir():
            raise ValueError(f"找不到資料夾：{target}，請確認路徑是否正確")
        resolved = target.resolve()
        self.watch_import_dir = resolved
        self.update_env_key("WATCH_IMPORT_DIR", str(resolved))
        return resolved


settings = Settings()

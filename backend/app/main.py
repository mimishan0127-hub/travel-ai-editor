from __future__ import annotations

from pathlib import Path

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles

from .config import settings
from . import db
from .routers import media, projects, system, timeline
from .services.lut_generator import ensure_all_luts_generated

app = FastAPI(
    title="Travel AI Editor (Pro-Editor Brain)",
    version="1.0.0",
    docs_url="/api/docs",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.on_event("startup")
def on_startup() -> None:
    db.init_db()
    ensure_all_luts_generated()


app.include_router(system.router)
app.include_router(projects.router)
app.include_router(timeline.router)
app.include_router(media.router)

# Serve built PWA frontend when available
frontend_dist = settings.project_root / "frontend" / "dist"
if frontend_dist.exists():
    app.mount("/", StaticFiles(directory=str(frontend_dist), html=True), name="pwa")

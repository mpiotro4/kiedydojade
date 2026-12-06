"""Entry point for the live web server:

    .venv/bin/uvicorn kiedy.app.server:app --port 8134

Stage 1 runs the poller inside the web process; Stage 2 splits it into a collector.
"""
from __future__ import annotations

import logging
import threading
from contextlib import asynccontextmanager

from fastapi import FastAPI

from ..adapter.web.app import create_app
from ..config import load
from .live import LiveService

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")

cfg = load()
service = LiveService(cfg)


@asynccontextmanager
async def lifespan(_: FastAPI):
    if not cfg.api_key:
        raise RuntimeError("ZTM_API_KEY is not set (env var or .env)")
    stop = threading.Event()
    threading.Thread(target=service.run_forever, args=(stop,), daemon=True, name="poller").start()
    yield
    stop.set()


app = create_app(service, cfg.basemap, lifespan)

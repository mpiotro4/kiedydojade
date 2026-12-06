"""FastAPI app. Stage 1 runs the poller inside the web process; Stage 2 splits it into a collector."""
from __future__ import annotations

import logging
import threading
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse

from . import db
from .config import load
from .live import LiveService

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
STATIC = Path(__file__).parent / "static"

cfg = load()
service = LiveService(cfg)
_stop = threading.Event()


@asynccontextmanager
async def lifespan(app: FastAPI):
    if not cfg.api_key:
        raise RuntimeError("ZTM_API_KEY is not set (env var or .env)")
    th = threading.Thread(target=service.run_forever, args=(_stop,), daemon=True, name="poller")
    th.start()
    yield
    _stop.set()


app = FastAPI(title="Kiedy dojadę", lifespan=lifespan)


@app.get("/")
def index():
    return FileResponse(STATIC / "index.html")


@app.get("/agreement")
def agreement_page():
    return FileResponse(STATIC / "agreement.html")


@app.get("/api/live")
def live():
    return service.snapshot()


@app.get("/api/vehicle/{vehicle}")
def vehicle(vehicle: str):
    with service.lock:
        d = service.proc.vehicle_detail(vehicle) if service.proc else None
    if d is None:
        raise HTTPException(404, "vehicle not matched to a trip")
    return d


@app.get("/api/agreement")
def agreement(since: str | None = None):
    with service.lock:
        return db.agreement(service.conn, since)

"""HTTP: the pages and their JSON endpoints. Knows nothing about how data is collected."""
from __future__ import annotations

from contextlib import AbstractAsyncContextManager
from pathlib import Path
from typing import Callable, Protocol

from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles

from .dto import Agreement, Basemap, LiveSnapshot, Routes, VehicleDetail

STATIC = Path(__file__).resolve().parents[5] / "frontend"


class LiveData(Protocol):
    def snapshot(self) -> LiveSnapshot: ...
    def vehicle_detail(self, vehicle: str) -> VehicleDetail | None: ...
    def routes(self) -> Routes: ...
    def agreement(self, since: str | None) -> Agreement: ...


def create_app(data: LiveData, basemap: Basemap | dict,
               lifespan: Callable[[FastAPI], AbstractAsyncContextManager] | None = None) -> FastAPI:
    basemap = Basemap.model_validate(basemap)
    app = FastAPI(title="Kiedy dojadę", lifespan=lifespan)
    app.mount("/static", StaticFiles(directory=STATIC), name="static")

    @app.get("/")
    def index():
        return FileResponse(STATIC / "index.html")

    @app.get("/agreement")
    def agreement_page():
        return FileResponse(STATIC / "agreement.html")

    @app.get("/api/live")
    def live() -> LiveSnapshot:
        return data.snapshot()

    @app.get("/api/map")
    def map_settings() -> Basemap:
        return basemap

    @app.get("/api/routes")
    def routes() -> Routes:
        return data.routes()

    @app.get("/api/vehicle/{vehicle}")
    def vehicle(vehicle: str) -> VehicleDetail:
        d = data.vehicle_detail(vehicle)
        if d is None:
            raise HTTPException(404, "vehicle not matched to a trip")
        return d

    @app.get("/api/agreement")
    def agreement(since: str | None = None) -> Agreement:
        return data.agreement(since)

    return app

"""Live service: poll the APIs, run the pipeline, store observations, serve the current state."""
from __future__ import annotations

import logging
import threading
from datetime import date, datetime

import httpx

from ..adapter import gtfs_feed, sqlite_store
from ..adapter.gtfs_rt import fetch_rt
from ..adapter.web import presenter
from ..adapter.ztm_api import fetch_positions
from ..config import Config
from ..core.pipeline import Processor
from ..model.time import local_date, now_utc, to_local

log = logging.getLogger(__name__)


class LiveService:
    def __init__(self, cfg: Config):
        self.cfg = cfg
        self.conn = sqlite_store.connect(cfg.db_path)
        self.client = httpx.Client()
        self.proc: Processor | None = None
        self.day: date | None = None
        self.last_error: str | None = None
        self.last_poll: datetime | None = None
        self.lock = threading.Lock()

    def _ensure_timetable(self, now: datetime) -> None:
        d = local_date(now)
        if d == self.day:
            return
        tt = gtfs_feed.load_around(self.cfg.gtfs_dir, self.cfg.lines, d, self.cfg.cache_dir)
        log.info("Timetable for %s: %d trips", d, len(tt.trips))
        with self.lock:
            if self.proc is None:
                self.proc = Processor(tt, self.cfg.tracker, self.cfg.reading_filter())
            else:  # keep trackers across midnight, swap the timetable
                self.proc.timetable = tt
            self.day = d

    def poll_once(self) -> None:
        now = now_utc()
        self._ensure_timetable(now)
        if not self.cfg.collecting_now(now):
            return
        readings = fetch_positions(self.client, self.cfg.api_url, self.cfg.api_key, set(self.cfg.lines))
        rt = fetch_rt(self.client, self.cfg.rt_url)
        now = now_utc()
        with self.lock:
            observations = self.proc.process(readings, rt, now)
            sqlite_store.insert_observations(self.conn, observations)
        self.last_poll, self.last_error = now, None

    def run_forever(self, stop: threading.Event) -> None:
        while not stop.is_set():
            started = now_utc()
            try:
                self.poll_once()
            except Exception as e:  # never die; log and try again next tick
                self.last_error = f"{to_local(started):%H:%M:%S} {e}"
                log.exception("Poll failed")
            elapsed = (now_utc() - started).total_seconds()
            stop.wait(max(1.0, self.cfg.interval_s - elapsed))

    # ------------------------------------------------------------ read side (web.LiveData)

    def snapshot(self) -> dict:
        with self.lock:
            if self.proc:
                snap = presenter.live_snapshot(self.proc.views, self.cfg.lines, now_utc(), self.cfg.max_age_s * 2,
                                              self.proc.timetable.shapes)
            else:
                snap = {"vehicles": [], "unmatched": []}
        snap.update(last_poll=f"{to_local(self.last_poll):%H:%M:%S}" if self.last_poll else None,
                    last_error=self.last_error)
        return snap

    def vehicle_detail(self, vehicle: str) -> dict | None:
        with self.lock:
            if not self.proc:
                return None
            return presenter.vehicle_detail(self.proc.trackers.get(vehicle), self.proc.timetable.shapes)

    def routes(self) -> dict:
        with self.lock:
            return presenter.route_shapes(self.proc.timetable) if self.proc else {"routes": []}

    def agreement(self, since: str | None) -> dict:
        with self.lock:
            return sqlite_store.agreement(self.conn, since)

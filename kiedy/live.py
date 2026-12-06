"""The live pipeline: poll -> filter -> match -> stop passages -> store -> snapshot for the page."""
from __future__ import annotations

import logging
import threading
from dataclasses import dataclass, field
from datetime import date, datetime

import httpx

from . import db, gtfs
from .config import Config
from .filters import OK, ReadingFilter
from .sources import Reading, RtVehicle, fetch_positions, fetch_rt
from .timeutil import iso, local_date, now_utc, to_local
from .tracker import UNMATCHED, Status, VehicleTracker

log = logging.getLogger(__name__)


@dataclass
class VehicleView:
    reading: Reading
    status: Status
    rt: RtVehicle | None
    seen_at: datetime


@dataclass
class Processor:
    """Everything except network I/O, so it can be replayed on recorded data in tests."""
    cfg: Config
    timetable: gtfs.Timetable
    conn: object | None = None
    filt: ReadingFilter = None
    trackers: dict[str, VehicleTracker] = field(default_factory=dict)
    views: dict[str, VehicleView] = field(default_factory=dict)

    def __post_init__(self):
        self.filt = self.filt or ReadingFilter(self.cfg.max_age_s, self.cfg.max_speed_kmh)

    def process(self, readings: list[Reading], rt: dict[str, RtVehicle], now: datetime) -> list[dict]:
        rows = []
        for r in readings:
            fs = self.filt.check(r, now)
            if fs == "duplicate":
                continue
            row = dict(fetched_at=iso(now), vehicle=r.vehicle, line=r.line, brigade=r.brigade,
                       time=iso(r.time), lat=r.lat, lon=r.lon, filter_status=fs,
                       our_trip_id=None, match_status=None, match_reason=None,
                       rt_trip_id=rt[r.vehicle].trip_id if r.vehicle in rt else None,
                       rt_time=iso(rt[r.vehicle].time) if r.vehicle in rt else None)
            if fs == OK:
                tr = self.trackers.setdefault(r.vehicle, VehicleTracker(self.cfg.tracker))
                st = tr.update(r, self.timetable)
                row.update(our_trip_id=st.trip.trip_id if st.trip else None,
                           match_status=st.status, match_reason=st.reason or None)
                self.views[r.vehicle] = VehicleView(r, st, rt.get(r.vehicle), now)
            rows.append(row)
        if self.conn is not None:
            db.insert_positions(self.conn, rows)
        return rows

    def snapshot(self, now: datetime) -> dict:
        matched, unmatched = [], []
        for v in sorted(self.views.values(), key=lambda v: (v.reading.line, v.reading.brigade.zfill(4))):
            r, st = v.reading, v.status
            age = (now - r.time).total_seconds()
            if age > self.cfg.max_age_s * 2:
                continue
            base = dict(line=r.line, brigade=r.brigade, vehicle=r.vehicle, lat=r.lat, lon=r.lon,
                        age_s=round(age), time=f"{to_local(r.time):%H:%M:%S}",
                        rt_trip_id=v.rt.trip_id if v.rt else None)
            if st.status == UNMATCHED:
                unmatched.append({**base, "reason": st.reason})
                continue
            lp = st.last_passage
            matched.append({
                **base, "status": st.status, "note": st.reason, "trip_id": st.trip.trip_id,
                "direction": st.trip.headsign, "variant": st.trip.variant,
                "trip_start": f"{to_local(st.trip.start):%H:%M}",
                "last_stop": lp.stop.name if lp else None,
                "last_stop_scheduled": f"{to_local(lp.scheduled):%H:%M}" if lp else None,
                "last_stop_actual": f"{to_local(lp.actual):%H:%M:%S}" if lp else None,
                "last_stop_method": lp.method if lp else None,
                "delay_min": round(st.delay_min, 1) if st.delay_min is not None else None,
                "delay_note": st.delay_note,
                "rt_agrees": (v.rt.trip_id == st.trip.trip_id) if v.rt else None,
                "dist_from_route_m": round(st.dist_m),
            })
        return {"now": f"{to_local(now):%Y-%m-%d %H:%M:%S}", "lines": self.cfg.lines,
                "vehicles": matched, "unmatched": unmatched}

    def vehicle_detail(self, vehicle: str) -> dict | None:
        tr = self.trackers.get(vehicle)
        if not tr or not tr.trip:
            return None
        t = tr.trip
        passed = {p.index: p for p in tr.passages}
        return {"trip_id": t.trip_id, "direction": t.headsign, "brigade": t.brigade, "stops": [
            {"seq": s.seq, "name": s.name, "request_stop": s.request_stop,
             "scheduled": f"{to_local(s.dep):%H:%M}",
             "actual": f"{to_local(passed[i].actual):%H:%M:%S}" if i in passed else None,
             "method": passed[i].method if i in passed else None,
             "delay_min": round(passed[i].delay_min, 1) if i in passed else None}
            for i, s in enumerate(t.stops)]}


class LiveService:
    def __init__(self, cfg: Config):
        self.cfg = cfg
        self.conn = db.connect(cfg.db_path)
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
        tt = gtfs.load_around(self.cfg.gtfs_dir, self.cfg.lines, d, self.cfg.cache_dir)
        log.info("Timetable for %s: %d trips", d, len(tt.trips))
        with self.lock:
            if self.proc is None:
                self.proc = Processor(self.cfg, tt, self.conn)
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
            self.proc.process(readings, rt, now)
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

    def snapshot(self) -> dict:
        with self.lock:
            snap = self.proc.snapshot(now_utc()) if self.proc else {"vehicles": [], "unmatched": []}
        snap.update(last_poll=f"{to_local(self.last_poll):%H:%M:%S}" if self.last_poll else None,
                    last_error=self.last_error)
        return snap

"""Load the GTFS timetable for the configured lines and one service date.

The full feed is ~600 MB (stop_times alone is 528 MB), so we stream it once per
day, keep only our lines, and cache the result as JSON in data/cache/.
"""
from __future__ import annotations

import csv
import json
import logging
from bisect import bisect_left
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta
from pathlib import Path

from .geo import Polyline
from .timeutil import gtfs_time, parse_gtfs_secs

log = logging.getLogger(__name__)


@dataclass
class StopTime:
    seq: int
    stop_id: str
    name: str
    lat: float
    lon: float
    arr: datetime
    dep: datetime
    along_m: float
    request_stop: bool  # "na żądanie": the bus may pass without stopping


@dataclass
class Trip:
    trip_id: str
    line: str
    service_date: date
    brigade: str
    direction_id: str
    headsign: str
    variant: str
    shape_id: str
    stops: list[StopTime] = field(default_factory=list)

    @property
    def start(self) -> datetime:
        return self.stops[0].dep

    @property
    def end(self) -> datetime:
        return self.stops[-1].arr

    def scheduled_at(self, along_m: float) -> datetime:
        """Scheduled time at a point along the route, interpolated between stops."""
        alongs = [s.along_m for s in self.stops]
        i = bisect_left(alongs, along_m)
        if i == 0:
            return self.stops[0].dep
        if i >= len(self.stops):
            return self.stops[-1].arr
        a, b = self.stops[i - 1], self.stops[i]
        f = 0.0 if b.along_m == a.along_m else (along_m - a.along_m) / (b.along_m - a.along_m)
        return a.dep + (b.arr - a.dep) * f


class Timetable:
    def __init__(self, trips: list[Trip], shapes: dict[str, Polyline]):
        self.trips = {t.trip_id: t for t in trips}
        self.shapes = shapes
        self.by_brigade: dict[tuple[str, str], list[Trip]] = {}
        for t in sorted(trips, key=lambda t: t.start):
            self.by_brigade.setdefault((t.line, t.brigade), []).append(t)

    def brigade_trips(self, line: str, brigade: str) -> list[Trip]:
        return self.by_brigade.get((line, brigade), [])

    def merge(self, other: "Timetable") -> "Timetable":
        return Timetable(list(self.trips.values()) + list(other.trips.values()),
                         {**self.shapes, **other.shapes})


# ---------------------------------------------------------------- loading

def _active_services(gtfs_dir: Path, day: date) -> set[str]:
    ymd = day.strftime("%Y%m%d")
    active: set[str] = set()
    cal = gtfs_dir / "calendar.txt"
    if cal.exists():
        wd = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"][day.weekday()]
        with cal.open(encoding="utf-8-sig") as f:
            for r in csv.DictReader(f):
                if r["start_date"] <= ymd <= r["end_date"] and r[wd] == "1":
                    active.add(r["service_id"])
    with (gtfs_dir / "calendar_dates.txt").open(encoding="utf-8-sig") as f:
        for r in csv.DictReader(f):
            if r["date"] == ymd:
                (active.add if r["exception_type"] == "1" else active.discard)(r["service_id"])
    return active


def _extract(gtfs_dir: Path, lines: list[str], day: date) -> dict:
    """Raw rows for our lines on `day`, as a JSON-serialisable dict."""
    services = _active_services(gtfs_dir, day)
    trips = {}
    with (gtfs_dir / "trips.txt").open(encoding="utf-8-sig") as f:
        for r in csv.DictReader(f):
            if r["route_id"] in lines and r["service_id"] in services:
                trips[r["trip_id"]] = {
                    "line": r["route_id"], "brigade": r.get("block_short_name", ""),
                    "direction_id": r.get("direction_id", ""), "headsign": r.get("trip_headsign", ""),
                    "variant": r.get("variant_code", ""), "shape_id": r["shape_id"], "stop_times": [],
                }
    with (gtfs_dir / "stop_times.txt").open(encoding="utf-8-sig") as f:
        header = f.readline().strip().split(",")
        for line in f:
            if line.split(",", 1)[0] not in trips:  # fast skip of the other ~99%
                continue
            r = dict(zip(header, next(csv.reader([line]))))
            trips[r["trip_id"]]["stop_times"].append(
                [int(r["stop_sequence"]), r["stop_id"], r["arrival_time"], r["departure_time"],
                 float(r["shape_dist_traveled"] or 0) * 1000, r.get("pickup_type", "0")])
    stop_ids = {st[1] for t in trips.values() for st in t["stop_times"]}
    stops = {}
    with (gtfs_dir / "stops.txt").open(encoding="utf-8-sig") as f:
        for r in csv.DictReader(f):
            if r["stop_id"] in stop_ids:
                stops[r["stop_id"]] = [f'{r["stop_name"]} {r.get("stop_code", "")}'.strip(),
                                       float(r["stop_lat"]), float(r["stop_lon"])]
    shape_ids = {t["shape_id"] for t in trips.values()}
    shapes: dict[str, list] = {}
    with (gtfs_dir / "shapes.txt").open(encoding="utf-8-sig") as f:
        header = f.readline().strip().split(",")
        for line in f:
            sid = line.split(",", 1)[0]
            if sid not in shape_ids:
                continue
            r = dict(zip(header, line.strip().split(",")))
            shapes.setdefault(sid, []).append([int(r["shape_pt_sequence"]), float(r["shape_pt_lat"]),
                                               float(r["shape_pt_lon"]), float(r["shape_dist_traveled"]) * 1000])
    return {"date": day.isoformat(), "lines": lines, "trips": trips, "stops": stops, "shapes": shapes}


def _build(raw: dict) -> Timetable:
    day = date.fromisoformat(raw["date"])
    shapes = {}
    for sid, pts in raw["shapes"].items():
        pts.sort()
        shapes[sid] = Polyline([(p[1], p[2]) for p in pts], [p[3] for p in pts])
    trips = []
    for tid, t in raw["trips"].items():
        sts = sorted(t["stop_times"])
        if len(sts) < 2:
            continue
        trip = Trip(tid, t["line"], day, t["brigade"], t["direction_id"], t["headsign"],
                    t["variant"], t["shape_id"])
        for seq, sid, arr, dep, along, pickup in sts:
            name, lat, lon = raw["stops"][sid]
            trip.stops.append(StopTime(seq, sid, name, lat, lon, gtfs_time(day, parse_gtfs_secs(arr)),
                                       gtfs_time(day, parse_gtfs_secs(dep)), along, pickup == "3"))
        trips.append(trip)
    return Timetable(trips, shapes)


def load_day(gtfs_dir: str | Path, lines: list[str], day: date,
             cache_dir: str | Path | None = "data/cache") -> Timetable:
    gtfs_dir = Path(gtfs_dir)
    cache = None
    if cache_dir:
        cache = Path(cache_dir) / f"timetable_{day.isoformat()}_{'-'.join(sorted(lines))}.json"
        if cache.exists() and cache.stat().st_mtime >= (gtfs_dir / "trips.txt").stat().st_mtime:
            return _build(json.loads(cache.read_text()))
    log.info("Extracting GTFS for lines %s on %s (takes a while)...", lines, day)
    raw = _extract(gtfs_dir, lines, day)
    if not raw["trips"]:
        log.warning("GTFS has no trips for lines %s on %s", lines, day)
    if cache:
        cache.parent.mkdir(parents=True, exist_ok=True)
        cache.write_text(json.dumps(raw, ensure_ascii=False))
    return _build(raw)


def load_around(gtfs_dir, lines, day: date, cache_dir="data/cache") -> Timetable:
    """Yesterday + today: trips of yesterday's service date can run past midnight."""
    tt = load_day(gtfs_dir, lines, day, cache_dir)
    try:
        prev = load_day(gtfs_dir, lines, day - timedelta(days=1), cache_dir)
        tt = prev.merge(tt)
    except Exception as e:  # the feed may start today
        log.info("No previous-day timetable: %s", e)
    return tt

"""Model objects -> web DTOs (local display times, rounding, field names the pages use)."""
from __future__ import annotations

from collections import Counter
from datetime import datetime

from ...core.tracker import VehicleTracker
from ...model.geometry import Polyline
from ...model.timetable import Timetable
from ...model.tracking import UNMATCHED, VehicleView
from ...util.time import to_local
from .dto import (Agreement, LiveSnapshot, MatchedVehicle, Route, Routes, RouteStop, StopDetail,
                  UnmatchedVehicle, VehicleDetail)


def _latlons(shape: Polyline | None) -> list[tuple[float, float]]:
    return [(round(lat, 6), round(lon, 6)) for lat, lon in shape.latlons()] if shape else []


def live_snapshot(views: dict[str, VehicleView], lines: list[str], now: datetime, max_age_s: float,
                  shapes: dict[str, Polyline] | None = None) -> LiveSnapshot:
    snap = LiveSnapshot(now=f"{to_local(now):%Y-%m-%d %H:%M:%S}", lines=lines)
    for v in sorted(views.values(), key=lambda v: (v.reading.line, v.reading.brigade.zfill(4))):
        r, st = v.reading, v.status
        age = (now - r.time).total_seconds()
        if age > max_age_s:
            continue
        base = dict(line=r.line, brigade=r.brigade, vehicle=r.vehicle, lat=r.lat, lon=r.lon,
                    age_s=round(age), time=f"{to_local(r.time):%H:%M:%S}",
                    rt_trip_id=v.rt.trip_id if v.rt else None)
        if st.status == UNMATCHED:
            snap.unmatched.append(UnmatchedVehicle(**base, reason=st.reason))
            continue
        lp = st.last_passage
        shape = (shapes or {}).get(st.trip.shape_id)
        snap.vehicles.append(MatchedVehicle(
            **base, status=st.status, note=st.reason, trip_id=st.trip.trip_id,
            direction=st.trip.headsign, variant=st.trip.variant,
            trip_start=f"{to_local(st.trip.start):%H:%M}",
            last_stop=lp.stop.name if lp else None,
            last_stop_scheduled=f"{to_local(lp.scheduled):%H:%M}" if lp else None,
            last_stop_actual=f"{to_local(lp.actual):%H:%M:%S}" if lp else None,
            last_stop_method=lp.method if lp else None,
            delay_min=round(st.delay_min, 1) if st.delay_min is not None else None,
            delay_note=st.delay_note,
            rt_agrees=(v.rt.trip_id == st.trip.trip_id) if v.rt else None,
            dist_from_route_m=round(st.dist_m),
            direction_id=st.trip.direction_id,
            bearing=round(shape.bearing_at(st.along_m)) if shape and st.along_m is not None else None,
        ))
    return snap


def vehicle_detail(tr: VehicleTracker | None, shapes: dict[str, Polyline] | None = None) -> VehicleDetail | None:
    """The bus's current trip: stops with scheduled/actual times, and its route shape for the map."""
    if not tr or not tr.trip:
        return None
    t = tr.trip
    passed = {p.index: p for p in tr.passages}
    return VehicleDetail(
        trip_id=t.trip_id, line=t.line, direction=t.headsign, direction_id=t.direction_id, brigade=t.brigade,
        points=_latlons((shapes or {}).get(t.shape_id)),
        stops=[StopDetail(
            seq=s.seq, name=s.name, request_stop=s.request_stop, lat=s.lat, lon=s.lon,
            scheduled=f"{to_local(s.dep):%H:%M}",
            actual=f"{to_local(passed[i].actual):%H:%M:%S}" if i in passed else None,
            method=passed[i].method if i in passed else None,
            delay_min=round(passed[i].delay_min, 1) if i in passed else None)
            for i, s in enumerate(t.stops)])


def route_shapes(tt: Timetable) -> Routes:
    """One route per line and direction: the shape most trips use, with its stops.
    Short or depot variants are left out; they mostly overlap the main route anyway."""
    groups: dict[tuple[str, str], list] = {}
    for t in tt.trips.values():
        groups.setdefault((t.line, t.direction_id), []).append(t)
    routes = Routes()
    for (line, direction_id), trips in sorted(groups.items()):
        shape_id = max(Counter(t.shape_id for t in trips).items(),
                       key=lambda kv: (kv[1], tt.shapes[kv[0]].length_m))[0]
        main = [t for t in trips if t.shape_id == shape_id]
        routes.routes.append(Route(
            line=line, direction_id=direction_id,
            headsign=Counter(t.headsign for t in main).most_common(1)[0][0],
            points=_latlons(tt.shapes[shape_id]),
            stops=[RouteStop(name=s.name, lat=s.lat, lon=s.lon, request_stop=s.request_stop)
                   for s in main[0].stops]))
    return routes


def agreement(stats: dict) -> Agreement:
    """The agreement statistics from the store, as the agreement page reads them."""
    return Agreement.model_validate(stats)

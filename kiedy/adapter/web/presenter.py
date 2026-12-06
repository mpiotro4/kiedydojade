"""Turn pipeline state into the JSON the pages read (local times, rounding, field names)."""
from __future__ import annotations

from datetime import datetime

from ...core.pipeline import VehicleView
from ...core.tracker import VehicleTracker
from ...model.time import to_local
from ...model.tracking import UNMATCHED


def live_snapshot(views: dict[str, VehicleView], lines: list[str], now: datetime, max_age_s: float) -> dict:
    matched, unmatched = [], []
    for v in sorted(views.values(), key=lambda v: (v.reading.line, v.reading.brigade.zfill(4))):
        r, st = v.reading, v.status
        age = (now - r.time).total_seconds()
        if age > max_age_s:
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
    return {"now": f"{to_local(now):%Y-%m-%d %H:%M:%S}", "lines": lines,
            "vehicles": matched, "unmatched": unmatched}


def vehicle_detail(tr: VehicleTracker | None) -> dict | None:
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

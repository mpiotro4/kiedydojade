"""Stop passages: when did the bus leave each stop (or reach the last one).

Every reading is projected onto the trip shape, so all decisions use distance along
the route. A stop is passed once the bus is more than `radius_m` beyond it. Departure
time is the last reading within `radius_m` of the stop if the bus stood there
(>= 2 readings, >= `dwell_min_s`); otherwise it is interpolated between the readings
on either side of the stop. This handles request stops the bus drives straight past
and 15 s gaps in which it skips a stop entirely. Stops passed before tracking started
get no time at all rather than an invented one.

Termini: the first stop counts as left only beyond the whole terminus area (buses wait
in bays and shuffle around); the last stop records an arrival when the bus reaches the
stop point or stops in a bay up to `terminus_radius_m` short of it.
"""
from __future__ import annotations

from datetime import datetime

from ..model.settings import TrackerConfig
from ..model.timetable import StopTime, Trip
from ..model.tracking import ARRIVAL, DWELL, INTERPOLATED, Passage, TrackPoint


def interpolate_time(history: list[TrackPoint], target: float, since: datetime | None) -> datetime | None:
    pts = [p for p in history if since is None or p.t >= since]
    for a, b in zip(pts, pts[1:]):
        if a.along < target <= b.along:
            f = (target - a.along) / (b.along - a.along)
            return a.t + (b.t - a.t) * f
    return None


def _terminus_arrival(s: StopTime, history: list[TrackPoint], since: datetime | None,
                      cfg: TrackerConfig) -> datetime | None:
    cur = history[-1]
    prev = history[-2] if len(history) >= 2 else None
    if cur.along >= s.along_m - cfg.radius_m:  # reached the stop point
        return interpolate_time(history, min(cur.along, s.along_m), since) or cur.t
    if (prev and cur.along >= s.along_m - cfg.terminus_radius_m
            and abs(cur.along - prev.along) < cfg.parked_move_m):  # parked in a bay short of it
        return prev.t
    return None


def _departure(s: StopTime, index: int, history: list[TrackPoint], since: datetime | None,
               cfg: TrackerConfig) -> Passage | None:
    in_zone = [p for p in history if abs(p.along - s.along_m) <= cfg.radius_m and (since is None or p.t >= since)]
    if len(in_zone) >= 2 and (in_zone[-1].t - in_zone[0].t).total_seconds() >= cfg.dwell_min_s:
        return Passage(s, index, in_zone[-1].t, DWELL)
    t = interpolate_time(history, s.along_m, since)
    return Passage(s, index, t, INTERPOLATED) if t is not None else None


def detect_passages(trip: Trip, history: list[TrackPoint], next_idx: int, since: datetime | None,
                    cfg: TrackerConfig) -> tuple[list[Passage], int]:
    """Stops from `next_idx` on that the latest reading shows as passed.
    `since` is the time of the previous passage: older readings are ignored.
    Returns the new passages and the next stop index still ahead."""
    cur = history[-1]
    new: list[Passage] = []
    last = len(trip.stops) - 1
    while next_idx <= last:
        s = trip.stops[next_idx]
        if next_idx == last:
            t = _terminus_arrival(s, history, since, cfg)
            if t is not None:
                new.append(Passage(s, next_idx, t, ARRIVAL))
                next_idx += 1
            break
        leave_m = cfg.terminus_radius_m if next_idx == 0 else cfg.radius_m
        if cur.along <= s.along_m + leave_m:
            break
        p = _departure(s, next_idx, history, since, cfg)
        if p is not None:  # None: we started tracking after this stop, its time is unknown
            new.append(p)
        next_idx += 1
    return new, next_idx

"""Which trips of a brigade could a reading belong to, and where on each trip's route is it."""
from __future__ import annotations

from datetime import timedelta

from ..model.geometry import Polyline, Projection, distance_m
from ..model.settings import TrackerConfig
from ..model.timetable import Trip
from ..model.vehicle import Reading


def candidate_trips(trips: list[Trip], r: Reading, finished: set[str], cfg: TrackerConfig) -> list[Trip]:
    """Unfinished trips whose time window covers the reading, plus the next trip if the bus
    already waits at its first stop (terminus breaks can be longer than the pre-trip window)."""
    pre, post = timedelta(minutes=cfg.pre_min), timedelta(minutes=cfg.post_min)
    cands = [t for t in trips if t.trip_id not in finished and t.start - pre <= r.time <= t.end + post]
    upcoming = next((t for t in trips if t.start > r.time and t.trip_id not in finished), None)
    if upcoming and upcoming not in cands:
        first = upcoming.stops[0]
        if distance_m(r.lat, r.lon, first.lat, first.lon) <= cfg.max_dist_m:
            cands.append(upcoming)
    return cands


def project_onto(shape: Polyline, r: Reading, near_along: float | None, cfg: TrackerConfig) -> Projection:
    """Project the reading onto a trip's shape. For the trip the bus is already on, `near_along`
    (its last position) restricts the search to just around it, so a looping route does not
    snap the bus to the other side of the loop."""
    if near_along is not None:
        p = shape.project(r.lat, r.lon, near_along - 500, near_along + 5000)
        if p.dist_m <= cfg.max_dist_m:
            return p
    return shape.project(r.lat, r.lon)

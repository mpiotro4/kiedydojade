"""Which trip the bus is on: stay on the current one, or pick a new one.

The choice is sticky. A bus stays on its current trip until it
  * parks at the last stop and a next trip is available (HANDOVER),
  * moves backwards along it, i.e. it is going the other way (WRONG_DIRECTION),
  * is no longer near that trip's route or time window (LOST).
Otherwise the current trip is kept (KEEP), also while it waits at the last stop.
"""
from __future__ import annotations

from datetime import datetime

from ..model.geometry import Projection
from ..model.settings import TrackerConfig
from ..model.timetable import Trip
from ..model.tracking import TrackPoint
from .track import left_start

KEEP, HANDOVER, WRONG_DIRECTION, LOST = "keep", "handover", "wrong_direction", "lost"

OnRoute = list[tuple[Trip, Projection]]


def moved_backwards(trip: Trip, history: list[TrackPoint], along: float, now: datetime, cfg: TrackerConfig) -> bool:
    """Clearly behind the furthest point of the last few minutes. Shuffling around in the
    starting terminus area does not count."""
    recent = [p for p in history if (now - p.t).total_seconds() <= cfg.backwards_window_s]
    if not recent:
        return False
    top = max(p.along for p in recent)
    return left_start(trip, top, cfg) and top - along >= cfg.min_move_m


def assess_current(trip: Trip, on_route: OnRoute, arrived: bool, history: list[TrackPoint],
                   now: datetime, cfg: TrackerConfig) -> tuple[str, tuple[Trip, Projection] | None]:
    cur = next(((t, p) for t, p in on_route if t is trip), None)
    if cur is None:
        return LOST, None
    along = cur[1].along_m
    if arrived:
        parked = (along >= trip.stops[-1].along_m - cfg.radius_m
                  or bool(history) and abs(along - history[-1].along) < cfg.parked_move_m)
        has_next = any(t is not trip for t, _ in on_route)
        return (HANDOVER if parked and has_next else KEEP), cur
    if moved_backwards(trip, history, along, now, cfg):
        return WRONG_DIRECTION, cur
    return KEEP, cur


def pick_fresh(on_route: OnRoute, now: datetime, cfg: TrackerConfig) -> tuple[Trip, Projection]:
    """The trip where the bus is closest to its own schedule at its current position. Never a
    trip the bus has already driven to its terminus (e.g. we started while it waits on a layover)
    unless there is nothing else."""
    not_done = [(t, p) for t, p in on_route if p.along_m < t.stops[-1].along_m - cfg.terminus_radius_m]
    pool = not_done or on_route
    return min(pool, key=lambda tp: abs((now - tp[0].scheduled_at(tp[1].along_m)).total_seconds()))

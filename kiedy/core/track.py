"""Shared pieces of vehicle tracking: thresholds and the per-vehicle track along a trip's shape."""
from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime

from ..model.timetable import Trip


@dataclass
class TrackerConfig:
    max_dist_m: float = 150         # farther than this from a trip's shape = not on that trip
    pre_min: float = 20             # a trip is a candidate from this long before its first departure...
    post_min: float = 40            # ...until this long after its last arrival
    min_move_m: float = 40          # forward movement needed to confirm direction
    radius_m: float = 50            # "at the stop"
    terminus_radius_m: float = 200  # buses park in layover bays short of the last stop point
    dwell_min_s: float = 20         # standing this long at a stop = dwell
    parked_move_m: float = 15       # moved less than this since the previous reading = standing
    history_len: int = 60
    backwards_window_s: float = 180


@dataclass
class TrackPoint:
    """A reading projected onto the current trip's shape."""
    t: datetime
    along: float  # metres along the shape
    dist: float   # metres from the shape


def left_start(trip: Trip, along: float, cfg: TrackerConfig) -> bool:
    """Beyond the starting terminus area, where buses shuffle around in layover bays."""
    return along > trip.stops[0].along_m + cfg.terminus_radius_m

"""Helpers shared by the tracking steps."""
from __future__ import annotations

from ..model.settings import TrackerConfig
from ..model.timetable import Trip


def left_start(trip: Trip, along: float, cfg: TrackerConfig) -> bool:
    """Beyond the starting terminus area, where buses shuffle around in layover bays."""
    return along > trip.stops[0].along_m + cfg.terminus_radius_m

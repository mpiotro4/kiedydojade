"""The processing pipeline: filter -> match to a trip -> stop passages -> observations.

No network, files or storage here: the caller feeds readings in (live API or
recordings) and decides what to do with the observations that come out.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime

from ..model.timetable import Timetable
from ..model.tracking import DUPLICATE, OK, Observation, Status
from ..model.vehicle import Reading, RtVehicle
from .filters import ReadingFilter
from .track import TrackerConfig
from .tracker import VehicleTracker


@dataclass
class VehicleView:
    """Latest known state of one vehicle, for the page."""
    reading: Reading
    status: Status
    rt: RtVehicle | None
    seen_at: datetime


@dataclass
class Processor:
    timetable: Timetable
    tracker_cfg: TrackerConfig = field(default_factory=TrackerConfig)
    filt: ReadingFilter = field(default_factory=ReadingFilter)
    trackers: dict[str, VehicleTracker] = field(default_factory=dict)
    views: dict[str, VehicleView] = field(default_factory=dict)

    def process(self, readings: list[Reading], rt: dict[str, RtVehicle], now: datetime) -> list[Observation]:
        out = []
        for r in readings:
            fs = self.filt.check(r, now)
            if fs == DUPLICATE:
                continue
            st = None
            if fs == OK:
                tr = self.trackers.setdefault(r.vehicle, VehicleTracker(self.tracker_cfg))
                st = tr.update(r, self.timetable)
                self.views[r.vehicle] = VehicleView(r, st, rt.get(r.vehicle), now)
            out.append(Observation(now, r, fs, st, rt.get(r.vehicle)))
        return out

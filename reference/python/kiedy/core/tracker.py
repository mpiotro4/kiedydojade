"""Per-vehicle state: which trip it runs, which stops it passed, how late it is.

One reading goes through four steps, each in its own module:
  1. candidates.py  - brigade's trips whose time window covers the reading, projected
                      onto their routes; those within `max_dist_m` are "on route";
  2. trip_choice.py - keep the current trip or pick a new one;
  3. passages.py    - stops the bus has now passed, with times;
  4. status.py      - confirmed / tentative, delay and a note for the page.
This module only holds the state between readings and runs the steps in order.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field
from datetime import datetime, timedelta

from ..model.settings import TrackerConfig
from ..model.timetable import Timetable, Trip
from ..model.tracking import UNMATCHED, Passage, Status, TrackPoint
from ..model.vehicle import Reading
from ..util.time import to_local
from .candidates import candidate_trips, project_onto
from .passages import detect_passages
from .status import build_status
from .trip_choice import HANDOVER, KEEP, WRONG_DIRECTION, OnRoute, assess_current, pick_fresh


@dataclass
class VehicleTracker:
    cfg: TrackerConfig
    trip: Trip | None = None
    history: list[TrackPoint] = field(default_factory=list)  # readings on the current trip
    next_idx: int = 0                                         # first stop not passed yet
    passages: list[Passage] = field(default_factory=list)
    finished: set[str] = field(default_factory=set)           # trip_ids this bus is done with
    previous_trip_delay: float | None = None
    max_along: float = -math.inf

    @property
    def arrived(self) -> bool:
        return self.trip is not None and self.next_idx >= len(self.trip.stops)

    def update(self, r: Reading, tt: Timetable) -> Status:
        cfg = self.cfg
        trips = tt.brigade_trips(r.line, r.brigade)
        if not trips:
            return self._unmatched(f"brygada {r.brigade} nie ma kursów w rozkładzie (GTFS)")
        if self.trip and r.time > self.trip.end + timedelta(minutes=cfg.post_min):  # window ran out
            self.finished.add(self.trip.trip_id)

        # 1. candidates on route
        cands = candidate_trips(trips, r, self.finished, cfg)
        if not cands:
            return self._unmatched(f"brak kursu brygady {r.brigade} około {to_local(r.time):%H:%M}")
        near = self.history[-1].along if self.history else None
        projected = [(t, project_onto(tt.shapes[t.shape_id], r, near if t is self.trip else None, cfg))
                     for t in cands]
        on_route = [(t, p) for t, p in projected if p.dist_m <= cfg.max_dist_m]
        if not on_route:
            nearest = min(p.dist_m for _, p in projected)
            return self._unmatched(f"poza trasą kursów brygady {r.brigade} (najbliżej {nearest:.0f} m)")

        # 2. which trip
        chosen, reason = self._choose(on_route, r.time)
        if chosen is None:
            return self._unmatched(reason or "brak pasującego kursu")
        trip, proj = chosen

        # 3. stop passages
        self.history = (self.history + [TrackPoint(r.time, proj.along_m, proj.dist_m)])[-cfg.history_len:]
        self.max_along = max(self.max_along, proj.along_m)
        since = self.passages[-1].actual if self.passages else None
        new, self.next_idx = detect_passages(trip, self.history, self.next_idx, since, cfg)
        self.passages += new

        # 4. status
        status = build_status(trip, proj, self.history, self.max_along, self.passages, self.arrived,
                              self.previous_trip_delay, r.time, cfg)
        if reason and not status.reason:
            status.reason = reason
        return status

    def _choose(self, on_route: OnRoute, now: datetime):
        """Returns ((trip, projection) or None, reason)."""
        reason = ""
        if self.trip:
            verdict, cur = assess_current(self.trip, on_route, self.arrived, self.history, now, self.cfg)
            if verdict == KEEP:
                return cur, ""
            if verdict in (HANDOVER, WRONG_DIRECTION):
                self.finished.add(self.trip.trip_id)
            if verdict == WRONG_DIRECTION:
                reason = "pojazd cofnął się na trasie poprzedniego kursu, zmieniono kurs"
            on_route = [(t, p) for t, p in on_route if t is not self.trip]
            if not on_route:
                return None, reason
        chosen = pick_fresh(on_route, now, self.cfg)
        self._set_trip(chosen[0])
        return chosen, reason

    def _set_trip(self, trip: Trip | None) -> None:
        if self.trip and self.trip is not trip and self.passages:
            self.previous_trip_delay = self.passages[-1].delay_min
        self.trip, self.history, self.next_idx, self.passages = trip, [], 0, []
        self.max_along = -math.inf

    def _unmatched(self, reason: str) -> Status:
        self._set_trip(None)
        return Status(UNMATCHED, reason)

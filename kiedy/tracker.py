"""Per-vehicle state: which trip it runs, which stops it passed, how late it is.

Matching (Stage 1, step 2):
  line + brigade -> that brigade's trips today -> trips whose time window covers
  "now" -> keep those whose route shape passes within `max_dist_m` of the bus ->
  pick the one where the bus is closest to its schedule. The pick is sticky:
  we stay on it until its last stop is reached, its time window ends, or the
  bus moves backwards along it (wrong direction).
  Direction is "confirmed" once the bus has moved forward along the trip's
  shape by `min_move_m`; until then the match is "tentative".

Stop passages (step 3):
  every reading is projected onto the trip shape, giving distance along it.
  A stop is passed once the bus is more than `radius_m` beyond it along the
  route. Departure time is the last reading within `radius_m` of the stop if the
  bus stood there (>= 2 readings, >= 20 s); otherwise it is interpolated between
  the two readings on either side of the stop. Working along the shape (not
  straight-line distance) handles request stops the bus drives straight past
  and 15 s gaps in which it skips a stop entirely.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field
from datetime import datetime, timedelta

from .geo import Projection, distance_m
from .gtfs import StopTime, Timetable, Trip
from .sources import Reading
from .timeutil import to_local

CONFIRMED, TENTATIVE, UNMATCHED = "confirmed", "tentative", "unmatched"
DWELL, INTERPOLATED, ARRIVAL = "postój", "interpolacja", "przyjazd"


@dataclass
class TrackerConfig:
    max_dist_m: float = 150
    pre_min: float = 20
    post_min: float = 40
    min_move_m: float = 40
    radius_m: float = 50
    terminus_radius_m: float = 200  # buses park in layover bays short of the last stop point
    dwell_min_s: float = 20
    parked_move_m: float = 15       # moved less than this since the previous reading = standing
    history_len: int = 60
    backwards_window_s: float = 180


@dataclass
class Passage:
    stop: StopTime
    index: int
    actual: datetime
    method: str

    @property
    def scheduled(self) -> datetime:
        return self.stop.dep if self.method != ARRIVAL else self.stop.arr

    @property
    def delay_min(self) -> float:
        return (self.actual - self.scheduled).total_seconds() / 60


@dataclass
class _Point:
    t: datetime
    along: float
    dist: float


@dataclass
class Status:
    status: str
    reason: str = ""
    trip: Trip | None = None
    along_m: float | None = None
    dist_m: float | None = None
    last_passage: Passage | None = None
    delay_min: float | None = None
    delay_note: str = ""


@dataclass
class VehicleTracker:
    cfg: TrackerConfig
    trip: Trip | None = None
    history: list[_Point] = field(default_factory=list)
    next_idx: int = 0
    passages: list[Passage] = field(default_factory=list)
    finished: set[str] = field(default_factory=set)
    previous_trip_delay: float | None = None
    max_along: float = -math.inf

    # ------------------------------------------------------------ matching

    def _project(self, trip: Trip, tt: Timetable, r: Reading) -> Projection:
        shape = tt.shapes[trip.shape_id]
        if trip is self.trip and self.history:
            last = self.history[-1].along
            p = shape.project(r.lat, r.lon, last - 500, last + 5000)
            if p.dist_m <= self.cfg.max_dist_m:
                return p
        return shape.project(r.lat, r.lon)

    def _left_start(self, along: float) -> bool:
        """Beyond the starting terminus area, where buses shuffle around in layover bays."""
        return along > self.trip.stops[0].along_m + self.cfg.terminus_radius_m

    def _moved_backwards(self, along: float, now: datetime) -> bool:
        recent = [p for p in self.history if (now - p.t).total_seconds() <= self.cfg.backwards_window_s]
        if not recent:
            return False
        top = max(p.along for p in recent)
        return self._left_start(top) and top - along >= self.cfg.min_move_m

    def _set_trip(self, trip: Trip | None) -> None:
        if self.trip and self.trip is not trip and self.passages:
            self.previous_trip_delay = self.passages[-1].delay_min
        self.trip, self.history, self.next_idx, self.passages = trip, [], 0, []
        self.max_along = -math.inf

    def update(self, r: Reading, tt: Timetable) -> Status:
        cfg = self.cfg
        all_trips = tt.brigade_trips(r.line, r.brigade)
        if not all_trips:
            self._set_trip(None)
            return Status(UNMATCHED, f"brygada {r.brigade} nie ma kursów w rozkładzie (GTFS)")
        cands = [t for t in all_trips
                 if t.trip_id not in self.finished
                 and t.start - timedelta(minutes=cfg.pre_min) <= r.time <= t.end + timedelta(minutes=cfg.post_min)]
        if self.trip and r.time > self.trip.end + timedelta(minutes=cfg.post_min):  # window ran out
            self.finished.add(self.trip.trip_id)
        # Layover: a bus waiting at the first stop of its next trip, earlier than the
        # pre-trip window (terminus breaks can be 40 min), still belongs to that trip.
        upcoming = next((t for t in all_trips if t.start > r.time and t.trip_id not in self.finished), None)
        if upcoming and upcoming not in cands:
            first = upcoming.stops[0]
            if distance_m(r.lat, r.lon, first.lat, first.lon) <= cfg.max_dist_m:
                cands.append(upcoming)
        if not cands:
            self._set_trip(None)
            return Status(UNMATCHED, f"brak kursu brygady {r.brigade} około {to_local(r.time):%H:%M}")

        projected = [(t, self._project(t, tt, r)) for t in cands]
        on_route = [(t, p) for t, p in projected if p.dist_m <= cfg.max_dist_m]
        if not on_route:
            nearest = min(p.dist_m for _, p in projected)
            self._set_trip(None)
            return Status(UNMATCHED, f"poza trasą kursów brygady {r.brigade} (najbliżej {nearest:.0f} m)")

        chosen: tuple[Trip, Projection] | None = None
        reason = ""
        if self.trip:
            cur = next(((t, p) for t, p in on_route if t is self.trip), None)
            arrived = self.next_idx >= len(self.trip.stops)
            parked = cur is not None and (
                cur[1].along_m >= self.trip.stops[-1].along_m - cfg.radius_m
                or (self.history and abs(cur[1].along_m - self.history[-1].along) < cfg.parked_move_m))
            others = [(t, p) for t, p in on_route if t is not self.trip]
            if cur and arrived and parked and others:  # parked at the terminus, next trip available: hand over
                self.finished.add(self.trip.trip_id)
                on_route = others
            elif cur and arrived:  # stay on the arrived trip while the bus waits / parks
                chosen = cur
            elif cur and self._moved_backwards(cur[1].along_m, r.time):
                reason = "pojazd cofnął się na trasie poprzedniego kursu, zmieniono kurs"
                self.finished.add(self.trip.trip_id)
                on_route = [(t, p) for t, p in on_route if t is not self.trip]
            elif cur:
                chosen = cur
        if chosen is None:
            if not on_route:
                self._set_trip(None)
                return Status(UNMATCHED, reason or "brak pasującego kursu")
            # A fresh pick never starts on a trip the bus has already driven to its terminus
            # (e.g. we started while it waits on a layover): that trip is done.
            not_done = [(t, p) for t, p in on_route
                        if p.along_m < t.stops[-1].along_m - cfg.terminus_radius_m]
            if not_done:
                on_route = not_done
            # closest to its own schedule at the bus's current position
            chosen = min(on_route, key=lambda tp: abs((r.time - tp[0].scheduled_at(tp[1].along_m)).total_seconds()))
            self._set_trip(chosen[0])

        trip, proj = chosen
        self.history.append(_Point(r.time, proj.along_m, proj.dist_m))
        self.history = self.history[-cfg.history_len:]
        self.max_along = max(self.max_along, proj.along_m)
        self._detect_passages()

        status = self._status(proj, r.time)
        if reason and not status.reason:
            status.reason = reason
        if self.next_idx >= len(trip.stops):
            status.delay_note = "dojechał do pętli końcowej"
        return status

    # ------------------------------------------------------------ stops

    def _interpolate_time(self, target: float, since: datetime | None) -> datetime | None:
        pts = [p for p in self.history if since is None or p.t >= since]
        for a, b in zip(pts, pts[1:]):
            if a.along < target <= b.along:
                f = (target - a.along) / (b.along - a.along)
                return a.t + (b.t - a.t) * f
        return None

    def _detect_passages(self) -> None:
        trip, cfg = self.trip, self.cfg
        cur = self.history[-1]
        since = self.passages[-1].actual if self.passages else None
        while self.next_idx < len(trip.stops):
            i = self.next_idx
            s = trip.stops[i]
            if i == len(trip.stops) - 1:  # terminus: arrival, not departure
                prev = self.history[-2] if len(self.history) >= 2 else None
                if cur.along >= s.along_m - cfg.radius_m:  # reached the stop point
                    t = self._interpolate_time(min(cur.along, s.along_m), since) or cur.t
                elif (prev and cur.along >= s.along_m - cfg.terminus_radius_m
                      and abs(cur.along - prev.along) < cfg.parked_move_m):  # parked in a bay short of it
                    t = prev.t
                else:
                    break
                self.passages.append(Passage(s, i, t, ARRIVAL))
                self.next_idx += 1
                break
            # The starting terminus counts as left only beyond the whole terminus area:
            # buses wait in bays and shuffle around before really departing.
            leave_m = cfg.terminus_radius_m if i == 0 else cfg.radius_m
            if cur.along <= s.along_m + leave_m:
                break
            in_zone = [p for p in self.history
                       if abs(p.along - s.along_m) <= cfg.radius_m and (since is None or p.t >= since)]
            if len(in_zone) >= 2 and (in_zone[-1].t - in_zone[0].t).total_seconds() >= cfg.dwell_min_s:
                self.passages.append(Passage(s, i, in_zone[-1].t, DWELL))
            else:
                t = self._interpolate_time(s.along_m, since)
                if t is not None:
                    self.passages.append(Passage(s, i, t, INTERPOLATED))
                # else: we started tracking after this stop; its time is unknown
            self.next_idx += 1

    def _status(self, proj: Projection, now: datetime) -> Status:
        trip = self.trip
        first_along = self.history[0].along
        moved = self.max_along - first_along >= self.cfg.min_move_m and self._left_start(self.max_along)
        st = Status(CONFIRMED if moved else TENTATIVE, trip=trip, along_m=proj.along_m, dist_m=proj.dist_m)
        if st.status == TENTATIVE:
            st.reason = "kierunek jeszcze niepotwierdzony (pojazd stoi lub dopiero zaczął kurs)"
        if self.passages:
            st.last_passage = self.passages[-1]
            st.delay_min = st.last_passage.delay_min
        else:
            first = trip.stops[0]
            if abs(proj.along_m - first.along_m) <= self.cfg.terminus_radius_m:
                late = (now - first.dep).total_seconds() / 60
                if late > 0:
                    st.delay_min = late
                    st.delay_note = "jeszcze nie odjechał z pętli"
                else:
                    st.delay_note = f"na pętli, odjazd {to_local(first.dep):%H:%M}"
                    if self.previous_trip_delay is not None:
                        st.delay_note += f" (poprzedni kurs: {self.previous_trip_delay:+.1f} min)"
            else:
                st.delay_note = "brak minionego przystanku w obserwacji"
        return st

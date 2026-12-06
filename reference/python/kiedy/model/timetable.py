"""The scheduled side: trips of a brigade, their stops and route shapes."""
from __future__ import annotations

from bisect import bisect_left
from dataclasses import dataclass, field
from datetime import date, datetime

from .geometry import Polyline


@dataclass
class StopTime:
    seq: int
    stop_id: str
    name: str
    lat: float
    lon: float
    arr: datetime  # UTC
    dep: datetime  # UTC
    along_m: float  # position along the trip's shape
    request_stop: bool  # "na żądanie": the bus may pass without stopping


@dataclass
class Trip:
    trip_id: str
    line: str
    service_date: date
    brigade: str
    direction_id: str
    headsign: str
    variant: str
    shape_id: str
    stops: list[StopTime] = field(default_factory=list)

    @property
    def start(self) -> datetime:
        return self.stops[0].dep

    @property
    def end(self) -> datetime:
        return self.stops[-1].arr

    def scheduled_at(self, along_m: float) -> datetime:
        """Scheduled time at a point along the route, interpolated between stops."""
        alongs = [s.along_m for s in self.stops]
        i = bisect_left(alongs, along_m)
        if i == 0:
            return self.stops[0].dep
        if i >= len(self.stops):
            return self.stops[-1].arr
        a, b = self.stops[i - 1], self.stops[i]
        f = 0.0 if b.along_m == a.along_m else (along_m - a.along_m) / (b.along_m - a.along_m)
        return a.dep + (b.arr - a.dep) * f


class Timetable:
    def __init__(self, trips: list[Trip], shapes: dict[str, Polyline]):
        self.trips = {t.trip_id: t for t in trips}
        self.shapes = shapes
        self.by_brigade: dict[tuple[str, str], list[Trip]] = {}
        for t in sorted(trips, key=lambda t: t.start):
            self.by_brigade.setdefault((t.line, t.brigade), []).append(t)

    def brigade_trips(self, line: str, brigade: str) -> list[Trip]:
        return self.by_brigade.get((line, brigade), [])

    def merge(self, other: "Timetable") -> "Timetable":
        return Timetable(list(self.trips.values()) + list(other.trips.values()),
                         {**self.shapes, **other.shapes})

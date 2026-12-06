"""Results of processing readings: filter verdicts, track points, stop passages, match status, observations."""
from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime

from .timetable import StopTime, Trip
from .vehicle import Reading, RtVehicle

# filter verdicts
OK, STALE, DUPLICATE, GPS_JUMP = "ok", "stale", "duplicate", "gps_jump"

# match status
CONFIRMED, TENTATIVE, UNMATCHED = "confirmed", "tentative", "unmatched"

# how a passage time was obtained
DWELL, INTERPOLATED, ARRIVAL = "postój", "interpolacja", "przyjazd"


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
class TrackPoint:
    """A reading projected onto the current trip's shape."""
    t: datetime
    along: float  # metres along the shape
    dist: float   # metres from the shape


@dataclass
class VehicleView:
    """Latest known state of one vehicle, for the page."""
    reading: Reading
    status: Status
    rt: RtVehicle | None
    seen_at: datetime


@dataclass
class Observation:
    """One non-duplicate reading after processing: what gets stored."""
    fetched_at: datetime
    reading: Reading
    filter_status: str
    status: Status | None  # None when the filter rejected the reading
    rt: RtVehicle | None

    @property
    def our_trip_id(self) -> str | None:
        return self.status.trip.trip_id if self.status and self.status.trip else None

    @property
    def rt_trip_id(self) -> str | None:
        return self.rt.trip_id if self.rt else None

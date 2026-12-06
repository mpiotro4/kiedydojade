"""Web DTOs: the exact JSON the pages read, as typed response models.

Built by presenter.py from model objects; FastAPI validates and serialises them
and documents them at /docs. Times are local (Europe/Warsaw) display strings,
delays are minutes rounded to 0.1, distances metres.
"""
from __future__ import annotations

from pydantic import BaseModel

LatLon = tuple[float, float]


# ------------------------------------------------------------ /api/live

class VehicleBase(BaseModel):
    line: str
    brigade: str
    vehicle: str
    lat: float
    lon: float
    age_s: int                      # age of the GPS reading
    time: str                       # GPS time, HH:MM:SS
    rt_trip_id: str | None          # trip GTFS-RT assigns to this vehicle


class MatchedVehicle(VehicleBase):
    status: str                     # confirmed | tentative
    note: str                       # why tentative / why the trip changed
    trip_id: str
    direction: str                  # headsign
    variant: str
    trip_start: str                 # HH:MM
    last_stop: str | None
    last_stop_scheduled: str | None  # HH:MM
    last_stop_actual: str | None     # HH:MM:SS
    last_stop_method: str | None     # postój | interpolacja | przyjazd
    delay_min: float | None
    delay_note: str
    rt_agrees: bool | None          # None: GTFS-RT has no trip for this vehicle
    dist_from_route_m: int
    direction_id: str
    bearing: int | None             # direction of travel, degrees from north


class UnmatchedVehicle(VehicleBase):
    reason: str


class LiveSnapshot(BaseModel):
    now: str | None = None
    lines: list[str] = []
    vehicles: list[MatchedVehicle] = []
    unmatched: list[UnmatchedVehicle] = []
    last_poll: str | None = None     # HH:MM:SS of the last successful poll
    last_error: str | None = None


# ------------------------------------------------------------ /api/vehicle/{vehicle}

class StopDetail(BaseModel):
    seq: int
    name: str
    request_stop: bool
    lat: float
    lon: float
    scheduled: str                  # HH:MM
    actual: str | None              # HH:MM:SS, once passed
    method: str | None
    delay_min: float | None


class VehicleDetail(BaseModel):
    trip_id: str
    line: str
    direction: str
    direction_id: str
    brigade: str
    points: list[LatLon]            # the trip's route shape
    stops: list[StopDetail]


# ------------------------------------------------------------ /api/routes, /api/map

class RouteStop(BaseModel):
    name: str
    lat: float
    lon: float
    request_stop: bool


class Route(BaseModel):
    line: str
    direction_id: str
    headsign: str
    points: list[LatLon]
    stops: list[RouteStop]


class Routes(BaseModel):
    routes: list[Route] = []


class Basemap(BaseModel):
    url: str
    subdomains: str
    attribution: str                # HTML, shown in the map corner
    dimmed: bool                    # fallback basemap: show grey and faded


# ------------------------------------------------------------ /api/agreement

class AgreementCounts(BaseModel):
    total: int = 0
    both: int | None = None         # SQL SUMs are NULL when there are no rows
    agree: int | None = None
    disagree: int | None = None
    only_ours: int | None = None
    only_rt: int | None = None
    neither: int | None = None
    first: str | None = None        # ISO UTC
    last: str | None = None


class StatusAgreement(BaseModel):
    match_status: str | None
    n: int
    agree: int | None
    with_rt: int | None


class Mismatch(BaseModel):
    vehicle: str
    brigade: str
    our_trip_id: str
    rt_trip_id: str
    match_status: str | None
    from_time: str
    to_time: str
    n: int
    lat: float
    lon: float


class ReasonCount(BaseModel):
    match_reason: str | None
    n: int


class FilterCount(BaseModel):
    filter_status: str
    n: int


class Agreement(BaseModel):
    counts: AgreementCounts
    by_status: list[StatusAgreement] = []
    mismatches: list[Mismatch] = []
    unmatched_reasons: list[ReasonCount] = []
    filter_counts: list[FilterCount] = []

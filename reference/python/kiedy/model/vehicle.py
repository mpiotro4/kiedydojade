"""What we observe about vehicles."""
from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime


@dataclass
class Reading:
    """One GPS position from the ZTM API."""
    vehicle: str    # VehicleNumber (numer taborowy)
    line: str
    brigade: str
    time: datetime  # GPS time, UTC
    lat: float
    lon: float


@dataclass
class RtVehicle:
    """The trip GTFS-RT (mkuran.pl) assigns to a vehicle; used only as a cross-check."""
    trip_id: str
    time: datetime  # UTC


@dataclass
class Poll:
    """One round of fetched data: positions of our lines and the GTFS-RT trips, at one moment."""
    readings: list[Reading]
    rt: dict[str, RtVehicle]  # by vehicle number
    time: datetime            # when it was fetched (UTC); for recordings, the newest GPS time

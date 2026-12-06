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

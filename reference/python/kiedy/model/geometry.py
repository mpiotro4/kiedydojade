"""Geometry: a flat local projection (good to well under 1 m across Warsaw) and polylines."""
from __future__ import annotations

import math
from bisect import bisect_right
from dataclasses import dataclass

R_EARTH = 6_371_000.0
LAT0 = 52.23  # Warsaw
_KX = R_EARTH * math.cos(math.radians(LAT0)) * math.pi / 180
_KY = R_EARTH * math.pi / 180


def to_xy(lat: float, lon: float) -> tuple[float, float]:
    return lon * _KX, lat * _KY


def distance_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    x1, y1 = to_xy(lat1, lon1)
    x2, y2 = to_xy(lat2, lon2)
    return math.hypot(x2 - x1, y2 - y1)


@dataclass
class Projection:
    dist_m: float   # distance from the point to the polyline
    along_m: float  # distance along the polyline to the projected point


class Polyline:
    """A route shape. `along` values come from GTFS shape_dist_traveled (km -> m),
    so stop positions from stop_times use the same scale."""

    def __init__(self, points: list[tuple[float, float]], along_m: list[float]):
        assert len(points) == len(along_m) >= 2
        self.xy = [to_xy(lat, lon) for lat, lon in points]
        self.along = along_m
        self.length_m = along_m[-1]

    def project(self, lat: float, lon: float,
                lo_m: float = -math.inf, hi_m: float = math.inf) -> Projection:
        """Closest point on the polyline, optionally only within [lo_m, hi_m] along it
        (used to avoid snapping to the other side of a loop)."""
        px, py = to_xy(lat, lon)
        best = Projection(math.inf, 0.0)
        for i in range(len(self.xy) - 1):
            a0, a1 = self.along[i], self.along[i + 1]
            if a1 < lo_m or a0 > hi_m:
                continue
            (x0, y0), (x1, y1) = self.xy[i], self.xy[i + 1]
            dx, dy = x1 - x0, y1 - y0
            seg2 = dx * dx + dy * dy
            f = 0.0 if seg2 == 0 else max(0.0, min(1.0, ((px - x0) * dx + (py - y0) * dy) / seg2))
            d = math.hypot(px - (x0 + f * dx), py - (y0 + f * dy))
            if d < best.dist_m:
                best = Projection(d, a0 + f * (a1 - a0))
        return best

    def latlons(self) -> list[tuple[float, float]]:
        return [xy_to_latlon(x, y) for x, y in self.xy]

    def bearing_at(self, along_m: float, span_m: float = 15.0) -> float:
        """Direction of travel at a point along the line, degrees clockwise from north."""
        x0, y0 = self.point_at(max(0.0, along_m - span_m))
        x1, y1 = self.point_at(min(self.length_m, along_m + span_m))
        return math.degrees(math.atan2(x1 - x0, y1 - y0)) % 360

    def point_at(self, along_m: float) -> tuple[float, float]:
        """(x, y) at a given distance along."""
        i = max(0, min(bisect_right(self.along, along_m) - 1, len(self.along) - 2))
        a0, a1 = self.along[i], self.along[i + 1]
        f = 0.0 if a1 == a0 else (along_m - a0) / (a1 - a0)
        (x0, y0), (x1, y1) = self.xy[i], self.xy[i + 1]
        return x0 + f * (x1 - x0), y0 + f * (y1 - y0)


def xy_to_latlon(x: float, y: float) -> tuple[float, float]:
    return y / _KY, x / _KX

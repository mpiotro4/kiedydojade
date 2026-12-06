"""Reject bad GPS readings: stale, duplicate, or physically impossible jumps."""
from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime

from ..model.geometry import distance_m
from ..model.tracking import DUPLICATE, GPS_JUMP, OK, STALE
from ..model.vehicle import Reading


@dataclass
class _VehicleState:
    last: Reading | None = None
    jump_rejects: int = 0


@dataclass
class ReadingFilter:
    max_age_s: float = 300
    max_speed_kmh: float = 80
    # After this many consecutive "jumps", trust the new position instead: the
    # bad point was probably the one we accepted before.
    max_consecutive_jumps: int = 3
    _state: dict[str, _VehicleState] = field(default_factory=dict)

    def check(self, r: Reading, now: datetime) -> str:
        st = self._state.setdefault(r.vehicle, _VehicleState())
        if st.last and r.time <= st.last.time:
            return DUPLICATE
        if (now - r.time).total_seconds() > self.max_age_s:
            return STALE
        if st.last:
            dt = (r.time - st.last.time).total_seconds()
            speed_kmh = distance_m(st.last.lat, st.last.lon, r.lat, r.lon) / dt * 3.6
            if speed_kmh > self.max_speed_kmh:
                st.jump_rejects += 1
                if st.jump_rejects < self.max_consecutive_jumps:
                    return GPS_JUMP
        st.last = r
        st.jump_rejects = 0
        return OK

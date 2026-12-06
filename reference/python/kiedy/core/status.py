"""Match status and delay of a tracked vehicle.

Direction is "confirmed" once the bus has moved forward along the trip by `min_move_m`
and left the starting terminus area; until then the match is "tentative".
Delay = actual - scheduled time at the last passed stop. With no stop passed yet and
the bus still at the starting terminus, the delay runs from the scheduled departure.
"""
from __future__ import annotations

from datetime import datetime

from ..model.geometry import Projection
from ..model.settings import TrackerConfig
from ..model.timetable import Trip
from ..model.tracking import CONFIRMED, TENTATIVE, Passage, Status, TrackPoint
from ..util.time import to_local
from .track import left_start


def build_status(trip: Trip, proj: Projection, history: list[TrackPoint], max_along: float,
                 passages: list[Passage], arrived: bool, previous_trip_delay: float | None,
                 now: datetime, cfg: TrackerConfig) -> Status:
    moved = max_along - history[0].along >= cfg.min_move_m and left_start(trip, max_along, cfg)
    st = Status(CONFIRMED if moved else TENTATIVE, trip=trip, along_m=proj.along_m, dist_m=proj.dist_m)
    if st.status == TENTATIVE:
        st.reason = "kierunek jeszcze niepotwierdzony (pojazd stoi lub dopiero zaczął kurs)"
    if passages:
        st.last_passage = passages[-1]
        st.delay_min = st.last_passage.delay_min
    else:
        first = trip.stops[0]
        if abs(proj.along_m - first.along_m) <= cfg.terminus_radius_m:
            late = (now - first.dep).total_seconds() / 60
            if late > 0:
                st.delay_min = late
                st.delay_note = "jeszcze nie odjechał z pętli"
            else:
                st.delay_note = f"na pętli, odjazd {to_local(first.dep):%H:%M}"
                if previous_trip_delay is not None:
                    st.delay_note += f" (poprzedni kurs: {previous_trip_delay:+.1f} min)"
        else:
            st.delay_note = "brak minionego przystanku w obserwacji"
    if arrived:
        st.delay_note = "dojechał do pętli końcowej"
    return st

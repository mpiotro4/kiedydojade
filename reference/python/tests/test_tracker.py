"""Stop passage detection, trip matching and delay, on synthetic routes and the real line 134 timetable."""
import json
from datetime import date, datetime, timedelta
from pathlib import Path

import pytest

from kiedy.adapter.gtfs_feed import build_timetable
from kiedy.core.tracker import VehicleTracker
from kiedy.model.geometry import Polyline, to_xy, xy_to_latlon
from kiedy.model.settings import TrackerConfig
from kiedy.model.timetable import StopTime, Timetable, Trip
from kiedy.model.tracking import ARRIVAL, CONFIRMED, DWELL, INTERPOLATED, TENTATIVE, UNMATCHED
from kiedy.model.vehicle import Reading
from kiedy.util.time import UTC

FX = Path(__file__).parent / "fixtures"
TD = Path(__file__).resolve().parents[3] / "testdata"
T0 = datetime(2026, 12, 6, 11, 0, tzinfo=UTC)


# ------------------------------------------------------------ synthetic straight route

def straight_route(n_stops=5, spacing=500.0, minutes_between=1):
    """A 2 km west->east line with a stop every 500 m, one minute apart."""
    x0, y0 = to_xy(52.25, 20.95)
    pts = [xy_to_latlon(x0 + i * 50.0, y0) for i in range(41)]  # vertex every 50 m
    shape = Polyline(pts, [i * 50.0 for i in range(41)])
    trip = Trip("T1", "134", date(2026, 12, 6), "1", "0", "Wschód", "V", "S1")
    for k in range(n_stops):
        lat, lon = xy_to_latlon(*shape.point_at(k * spacing))
        t = T0 + timedelta(minutes=k * minutes_between)
        trip.stops.append(StopTime(k, f"s{k}", f"Stop {k}", lat, lon, t, t, k * spacing, k not in (0, n_stops - 1)))
    return Timetable([trip], {"S1": shape}), trip, shape


def at(shape, along, sec):
    lat, lon = xy_to_latlon(*shape.point_at(along))
    return Reading("V1", "134", "1", T0 + timedelta(seconds=sec), lat, lon)


def run(tt, shape, path):
    tr = VehicleTracker(TrackerConfig())
    st = None
    for along, sec in path:
        st = tr.update(at(shape, along, sec), tt)
    return tr, st


def test_departure_after_dwell_is_last_reading_at_stop():
    tt, trip, shape = straight_route()
    # waits at the terminus (stop 0) for 3 readings, leaves, stands at stop 1 for 45 s
    path = [(0, -30), (5, -15), (2, 0), (200, 15), (480, 45), (500, 60), (505, 75), (520, 90), (700, 105)]
    tr, st = run(tt, shape, path)
    p0, p1 = tr.passages[0], tr.passages[1]
    assert (p0.index, p0.method, p0.actual) == (0, DWELL, T0)                         # left at 0 s
    assert (p1.index, p1.method, p1.actual) == (1, DWELL, T0 + timedelta(seconds=90))  # last reading at stop 1
    assert st.status == CONFIRMED
    assert st.delay_min == pytest.approx(0.5)  # scheduled 11:01:00, left 11:01:30


def test_skipped_request_stop_is_interpolated():
    tt, trip, shape = straight_route()
    # 15 s gap jumps from 300 m to 700 m: stop 1 (500 m) never seen within 50 m
    path = [(0, -20), (0, 0), (300, 30), (700, 45), (800, 60)]
    tr, _ = run(tt, shape, path)
    p1 = next(p for p in tr.passages if p.index == 1)
    assert p1.method == INTERPOLATED
    assert p1.actual == T0 + timedelta(seconds=37.5)  # halfway between 30 s and 45 s
    assert p1.delay_min == pytest.approx(37.5 / 60 - 1)  # 22.5 s early


def test_several_stops_in_one_gap_are_all_recorded_in_order():
    tt, trip, shape = straight_route()
    tr, _ = run(tt, shape, [(0, -20), (0, 0), (100, 10), (1700, 130)])
    assert [p.index for p in tr.passages] == [0, 1, 2, 3]
    assert all(a.actual < b.actual for a, b in zip(tr.passages, tr.passages[1:]))


def test_terminus_arrival_finishes_trip():
    tt, trip, shape = straight_route()
    tr, st = run(tt, shape, [(0, -20), (0, 0), (1000, 120), (1980, 240)])
    last = tr.passages[-1]
    assert (last.index, last.method) == (4, ARRIVAL)
    assert st.trip is trip and st.delay_note == "dojechał do pętli końcowej"  # stays until a next trip exists


def test_stops_before_tracking_started_are_unknown_not_invented():
    tt, trip, shape = straight_route()
    tr, _ = run(tt, shape, [(1100, 120), (1300, 140)])
    assert [p.index for p in tr.passages] == []  # stops 0-2 were passed before we saw the bus


def test_off_route_vehicle_is_unmatched_with_reason():
    tt, trip, shape = straight_route()
    lat, lon = xy_to_latlon(*shape.point_at(500))
    st = VehicleTracker(TrackerConfig()).update(Reading("V1", "134", "1", T0, lat + 0.01, lon), tt)  # ~1.1 km north
    assert st.status == UNMATCHED and "poza trasą" in st.reason


def test_unknown_brigade_and_time_window():
    tt, trip, shape = straight_route()
    lat, lon = xy_to_latlon(*shape.point_at(500))
    assert "nie ma kursów" in VehicleTracker(TrackerConfig()).update(Reading("V", "134", "9", T0, lat, lon), tt).reason
    late = Reading("V", "134", "1", T0 + timedelta(hours=3), lat, lon)
    assert VehicleTracker(TrackerConfig()).update(late, tt).status == UNMATCHED


def test_late_departure_from_terminus_shows_running_delay():
    tt, trip, shape = straight_route()
    _, st = run(tt, shape, [(0, 0), (3, 60), (1, 180)])  # still at the terminus 3 min after departure time
    assert st.status == TENTATIVE
    assert st.delay_min == pytest.approx(3.0)
    assert "nie odjechał" in st.delay_note


# ------------------------------------------------------------ real line 134 timetable

@pytest.fixture(scope="module")
def tt134():
    return build_timetable(json.loads((FX / "gtfs_134_2026-12-06.json").read_text()))


def test_real_timetable_shape(tt134):
    trips = tt134.brigade_trips("134", "1")
    assert len(trips) == 19
    assert [t.headsign for t in trips[:3]] == ["Metro Marymont", "Olesin", "Metro Marymont"]
    assert all(a.start < b.start for a, b in zip(trips, trips[1:]))


def _readings_along(tt, trip_id, delay_s, every_s=15, vehicle="V"):
    """Synthetic bus driving a real trip `delay_s` late, one reading every 15 s."""
    trip = tt.trips[trip_id]
    shape = tt.shapes[trip.shape_id]
    out, t = [], trip.start + timedelta(seconds=delay_s)
    while t <= trip.end + timedelta(seconds=delay_s):
        sched_along = None
        for a, b in zip(trip.stops, trip.stops[1:]):
            if a.dep <= t - timedelta(seconds=delay_s) <= b.arr:
                f = (t - timedelta(seconds=delay_s) - a.dep) / (b.arr - a.dep) if b.arr > a.dep else 0
                sched_along = a.along_m + f * (b.along_m - a.along_m)
                break
        if sched_along is not None:
            lat, lon = xy_to_latlon(*shape.point_at(sched_along))
            out.append(Reading(vehicle, "134", trip.brigade, t, lat, lon))
        t += timedelta(seconds=every_s)
    return out


def test_matches_correct_direction_and_measures_delay(tt134):
    tid = "2026-12-06:134:NdS:2:1225"  # brigade 2, 12:25 towards Metro Marymont
    tr = VehicleTracker(TrackerConfig())
    sts = [tr.update(r, tt134) for r in _readings_along(tt134, tid, delay_s=180)]
    mid = sts[len(sts) // 2]
    assert mid.trip.trip_id == tid and mid.status == CONFIRMED
    assert mid.delay_min == pytest.approx(3.0, abs=0.3)


def test_cold_start_during_layover_picks_next_trip(tt134):
    # Real position of bus 1918 (brigade 1) parked at Metro Marymont at 12:44, ~140 m short of the
    # last stop point of the 11:55 trip it had just finished; its next trip leaves at 13:11.
    r = Reading("1918", "134", "1", datetime(2026, 12, 6, 11, 44, 11, tzinfo=UTC), 52.27187, 20.968279)
    st = VehicleTracker(TrackerConfig()).update(r, tt134)
    assert st.trip.trip_id == "2026-12-06:134:NdS:1:1311"
    assert "odjazd 13:11" in st.delay_note


def test_hands_over_to_next_trip_at_terminus(tt134):
    a, b = "2026-12-06:134:NdS:1:1111", "2026-12-06:134:NdS:1:1155"  # Olesin trip, then back to Metro Marymont
    tr = VehicleTracker(TrackerConfig())
    ra, rb = _readings_along(tt134, a, 60), _readings_along(tt134, b, 0)
    sts = [tr.update(r, tt134) for r in ra]
    arrival = next(s for s in sts if s.trip.trip_id == a and s.last_passage and s.last_passage.method == ARRIVAL)
    assert arrival.last_passage.delay_min == pytest.approx(1.0, abs=0.2)
    # once parked at the last stop, the next trip (in its pre-departure window) takes over
    st = tr.update(rb[0], tt134)
    assert a in tr.finished and st.trip.trip_id == b
    assert tr.previous_trip_delay == pytest.approx(1.0, abs=0.2)
    for r in rb[1:]:
        st = tr.update(r, tt134)
    parked = rb[-1]
    st = tr.update(Reading(parked.vehicle, "134", "1", parked.time + timedelta(seconds=30), parked.lat, parked.lon), tt134)
    # end of the 11:55 trip at Metro Marymont = start of the 13:11 trip: on layover
    assert b in tr.finished and st.trip.trip_id.endswith(":1:1311")

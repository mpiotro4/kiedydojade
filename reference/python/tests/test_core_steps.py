"""The tracking steps on their own: candidates, trip choice, passages, status."""
from datetime import date, datetime, timedelta

from kiedy.core.candidates import candidate_trips
from kiedy.core.passages import detect_passages
from kiedy.core.status import build_status
from kiedy.core.trip_choice import HANDOVER, KEEP, LOST, WRONG_DIRECTION, assess_current, pick_fresh
from kiedy.model.geometry import Projection
from kiedy.model.settings import TrackerConfig
from kiedy.model.timetable import StopTime, Trip
from kiedy.model.tracking import ARRIVAL, CONFIRMED, DWELL, INTERPOLATED, TENTATIVE, TrackPoint
from kiedy.model.vehicle import Reading
from kiedy.util.time import UTC

T0 = datetime(2026, 12, 6, 11, 0, tzinfo=UTC)
CFG = TrackerConfig()
LAT, LON = 52.25, 20.95


def trip(tid, start_min, n=5, spacing=500.0, brigade="1"):
    """Trip with a stop every `spacing` m, one minute apart; all stops at one place (geometry unused)."""
    t = Trip(tid, "134", date(2026, 12, 6), brigade, "0", "X", "V", "S")
    for k in range(n):
        at = T0 + timedelta(minutes=start_min + k)
        t.stops.append(StopTime(k, f"s{k}", f"Stop {k}", LAT, LON, at, at, k * spacing, False))
    return t


def pts(*pairs):
    """TrackPoints from (seconds after T0, metres along)."""
    return [TrackPoint(T0 + timedelta(seconds=s), a, 0.0) for s, a in pairs]


# ------------------------------------------------------------ candidates

def test_candidates_use_time_window_and_skip_finished():
    a, b, c = trip("A", 0), trip("B", 60), trip("C", 200)
    r = Reading("V", "134", "1", T0 + timedelta(minutes=50), LAT + 0.01, LON)  # ~1.1 km from all first stops
    # A ends 11:04, window until 11:44 -> out; B starts 12:00, window from 11:40 -> in
    assert candidate_trips([a, b, c], r, set(), CFG) == [b]
    assert candidate_trips([a, b, c], r, {"B"}, CFG) == []


def test_candidates_include_next_trip_when_waiting_at_its_first_stop():
    a, b = trip("A", 0), trip("B", 90)
    r = Reading("V", "134", "1", T0 + timedelta(minutes=50), LAT, LON)  # at B's first stop, 40 min early
    assert candidate_trips([a, b], r, set(), CFG) == [b]


# ------------------------------------------------------------ trip choice

def test_keep_current_while_driving_forward():
    a, b = trip("A", 0), trip("B", 10)
    verdict, cur = assess_current(a, [(a, Projection(5, 900)), (b, Projection(5, 100))], False,
                                  pts((0, 600), (15, 750)), T0 + timedelta(seconds=30), CFG)
    assert verdict == KEEP and cur[0] is a


def test_wrong_direction_when_moving_backwards_beyond_start_area():
    a = trip("A", 0)
    verdict, _ = assess_current(a, [(a, Projection(5, 400))], False,
                                pts((0, 700), (15, 600)), T0 + timedelta(seconds=30), CFG)
    assert verdict == WRONG_DIRECTION


def test_shuffling_in_start_terminus_is_not_wrong_direction():
    a = trip("A", 0)
    verdict, _ = assess_current(a, [(a, Projection(5, 10))], False,
                                pts((0, 150), (15, 120)), T0 + timedelta(seconds=30), CFG)
    assert verdict == KEEP


def test_arrived_hands_over_only_when_parked_and_next_trip_exists():
    a, b = trip("A", 0), trip("B", 10)
    now = T0 + timedelta(minutes=6)
    hist = pts((0, 1750), (15, 1800))  # arrived at the terminus (parked in a bay 200 m short)
    rolling = [(a, Projection(5, 1850)), (b, Projection(5, 0))]  # still covering the last stretch
    standing = [(a, Projection(5, 1805)), (b, Projection(5, 0))]
    assert assess_current(a, rolling, True, hist, now, CFG)[0] == KEEP
    assert assess_current(a, standing, True, hist, now, CFG)[0] == HANDOVER
    assert assess_current(a, standing[:1], True, hist, now, CFG)[0] == KEEP  # no next trip: stay


def test_lost_when_current_trip_not_on_route():
    a, b = trip("A", 0), trip("B", 10)
    assert assess_current(a, [(b, Projection(5, 0))], False, [], T0, CFG) == (LOST, None)


def test_fresh_pick_is_closest_to_schedule_and_skips_finished_trips():
    a, b = trip("A", 0), trip("B", 10)
    now = T0 + timedelta(minutes=4)
    # bus at 1900 m on A (A done, scheduled there ~11:03.8) or at 0 m on B (scheduled 11:10)
    on_route = [(a, Projection(5, 1900)), (b, Projection(5, 0))]
    assert pick_fresh(on_route, now, CFG)[0] is b                                  # A driven to its end
    assert pick_fresh([(a, Projection(5, 1000)), (b, Projection(5, 0))], now, CFG)[0] is a  # A mid-way


# ------------------------------------------------------------ passages

def test_dwell_then_interpolated_passages():
    a = trip("A", 0)
    hist = pts((0, 0), (30, 0), (45, 250), (60, 490), (90, 510), (105, 700))
    new, nxt = detect_passages(a, hist, 0, None, CFG)
    assert [(p.index, p.method) for p in new] == [(0, DWELL), (1, DWELL)]
    assert new[1].actual == T0 + timedelta(seconds=90) and nxt == 2
    new, nxt = detect_passages(a, hist + pts((120, 1300)), 2, new[-1].actual, CFG)
    assert [(p.index, p.method) for p in new] == [(2, INTERPOLATED)]
    assert new[0].actual == T0 + timedelta(seconds=105 + 15 * 300 / 600)


def test_start_terminus_left_only_beyond_its_area():
    a = trip("A", 0)
    assert detect_passages(a, pts((0, 0), (30, 0), (45, 150)), 0, None, CFG) == ([], 0)
    new, nxt = detect_passages(a, pts((0, 0), (30, 0), (45, 150), (60, 250)), 0, None, CFG)
    assert [(p.index, p.method, p.actual) for p in new] == [(0, DWELL, T0 + timedelta(seconds=30))] and nxt == 1


def test_single_reading_at_a_stop_gives_no_time():
    a = trip("A", 0)  # seen once at stop 0, then beyond it: nothing to interpolate from
    assert detect_passages(a, pts((0, 0), (15, 250)), 0, None, CFG) == ([], 1)


def test_terminus_arrival_parked_in_bay_short_of_stop():
    a = trip("A", 0)  # last stop at 2000 m
    new, nxt = detect_passages(a, pts((0, 1850), (15, 1860)), 4, None, CFG)
    assert [(p.index, p.method, p.actual) for p in new] == [(4, ARRIVAL, T0)] and nxt == 5


# ------------------------------------------------------------ status

def test_status_confirmed_and_delay_from_last_passage():
    a = trip("A", 0)
    hist = pts((0, 0), (30, 0), (90, 260), (100, 560))
    new, _ = detect_passages(a, hist, 0, None, CFG)
    assert [(p.index, p.method) for p in new] == [(0, DWELL), (1, INTERPOLATED)]
    st = build_status(a, Projection(3, 560), hist, 560, new, False, None, T0 + timedelta(seconds=100), CFG)
    assert st.status == CONFIRMED
    assert st.delay_min == (98 - 60) / 60  # stop 1 passed at 98 s (interpolated), scheduled at 60 s


def test_status_at_start_terminus_before_departure_mentions_previous_trip():
    a = trip("A", 10)
    hist = pts((0, 0))
    st = build_status(a, Projection(3, 0), hist, 0, [], False, 2.5, T0, CFG)
    assert st.status == TENTATIVE and st.delay_min is None
    assert st.delay_note == "na pętli, odjazd 12:10 (poprzedni kurs: +2.5 min)"

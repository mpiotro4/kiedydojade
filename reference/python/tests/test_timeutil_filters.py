from datetime import date, datetime, timedelta

from kiedy.adapter.gtfs_feed import gtfs_time, parse_gtfs_secs
from kiedy.adapter.ztm_api import parse_api_time
from kiedy.core.filters import ReadingFilter
from kiedy.model.settings import FilterConfig
from kiedy.model.tracking import DUPLICATE, GPS_JUMP, OK, STALE
from kiedy.model.vehicle import Reading
from kiedy.util.time import UTC


def test_api_time_is_local_warsaw():
    assert parse_api_time("2026-12-06 12:00:00") == datetime(2026, 12, 6, 11, 0, tzinfo=UTC)  # CET
    assert parse_api_time("2026-07-01 12:00:00") == datetime(2026, 7, 1, 10, 0, tzinfo=UTC)  # CEST


def test_gtfs_time_on_dst_days():
    # 2027-03-28: clocks go 02:00 -> 03:00. Per the GTFS spec times count from "noon minus 12h",
    # i.e. 10:00 UTC - 12h = 22:00 UTC the day before, so on this day they are 1 h off wall-clock
    # time before 02:00 and exact afterwards.
    assert gtfs_time(date(2027, 3, 28), parse_gtfs_secs("01:00:00")) == datetime(2027, 3, 27, 23, 0, tzinfo=UTC)
    assert gtfs_time(date(2027, 3, 28), parse_gtfs_secs("12:00:00")) == datetime(2027, 3, 28, 10, 0, tzinfo=UTC)
    # after midnight on the same service day
    assert gtfs_time(date(2026, 12, 6), parse_gtfs_secs("25:30:00")) == datetime(2026, 12, 7, 0, 30, tzinfo=UTC)


T0 = datetime(2026, 12, 6, 11, 0, tzinfo=UTC)


def r(sec, lat=52.27, lon=20.97, v="1"):
    return Reading(v, "134", "1", T0 + timedelta(seconds=sec), lat, lon)


def test_duplicate_and_stale():
    f = ReadingFilter()
    assert f.check(r(0), T0 + timedelta(seconds=5)) == OK
    assert f.check(r(0), T0 + timedelta(seconds=20)) == DUPLICATE
    assert f.check(r(15), T0 + timedelta(seconds=15 + 301)) == STALE


def test_gps_jump_rejected_then_recovers():
    f = ReadingFilter(FilterConfig(max_consecutive_jumps=3))
    now = lambda s: T0 + timedelta(seconds=s + 2)  # noqa: E731
    assert f.check(r(0), now(0)) == OK
    # 9 km in 36 s (the real glitch seen on bus 1918)
    assert f.check(r(36, lat=52.3367, lon=21.0468), now(36)) == GPS_JUMP
    assert f.check(r(72, lat=52.27005), now(72)) == OK            # back to normal
    # a vehicle that really moved (e.g. our last point was the bad one): accepted on the 3rd try
    for s in (100, 130):
        assert f.check(r(s, lat=52.40), now(s)) == GPS_JUMP
    assert f.check(r(160, lat=52.40), now(160)) == OK

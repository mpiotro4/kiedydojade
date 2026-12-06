"""End-to-end on 6 minutes of recorded API + GTFS-RT responses (line 134, 2026-12-06 12:36-12:42)."""
import json
from datetime import date
from pathlib import Path

from kiedy.adapter.gtfs_feed import build_timetable
from kiedy.adapter.web.presenter import live_snapshot
from kiedy.app.replay import replay
from kiedy.config import load

FX = Path(__file__).parent / "fixtures"
TD = Path(__file__).resolve().parents[3] / "testdata"


def test_replay_recorded_line_134():
    tt = build_timetable(json.loads((FX / "gtfs_134_2026-12-06.json").read_text()))
    cfg = load()
    proc, obs, stats = replay(TD / "replay" / "134_1236-1242", date(2026, 12, 6), cfg=cfg, timetable=tt)

    assert stats["filter:gps_jump"] == 2          # bus 1918's 9 km glitch at 12:37
    assert stats["match:unmatched"] == 0           # every good reading is matched (incl. layover)
    # 24 polls x 4 buses, but the API refreshes each bus only every ~20-40 s -> about half are duplicates
    assert stats["both"] == 43
    # The only disagreements: bus 1918 parked on its layover at Metro Marymont. We already assign
    # its next trip (13:11); GTFS-RT keeps the finished 11:55 trip for a few more minutes.
    assert stats["disagree"] == 2
    mism = [o for o in obs if o.our_trip_id and o.rt_trip_id and o.our_trip_id != o.rt_trip_id]
    assert {(o.reading.vehicle, o.our_trip_id[-6:], o.rt_trip_id[-6:]) for o in mism} == {("1918", "1:1311", "1:1155")}

    now = max(v.reading.time for v in proc.views.values())
    snap = live_snapshot(proc.views, cfg.lines, now, cfg.filters.max_age_s * 2)
    by_vehicle = {v.vehicle: v for v in snap.vehicles}
    assert set(by_vehicle) == {"1918", "1710", "4418", "8442"}
    assert {v.direction for v in by_vehicle.values()} == {"Metro Marymont", "Olesin"}
    # brigade 1 is on its 40-minute layover at Metro Marymont, waiting for the 13:11 trip
    assert by_vehicle["1918"].trip_id.endswith(":1:1311")


def test_observations_round_trip_through_sqlite(tmp_path):
    from kiedy.adapter import sqlite_store
    tt = build_timetable(json.loads((FX / "gtfs_134_2026-12-06.json").read_text()))
    _, obs, stats = replay(TD / "replay" / "134_1236-1242", date(2026, 12, 6), cfg=load(), timetable=tt)
    conn = sqlite_store.connect(tmp_path / "t.db")
    sqlite_store.insert_observations(conn, obs)
    sqlite_store.insert_observations(conn, obs)  # same (vehicle, time) again: ignored
    c = sqlite_store.agreement(conn)["counts"]
    assert (c["both"], c["agree"], c["disagree"]) == (stats["both"], stats["agree"], stats["disagree"])

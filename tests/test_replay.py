"""End-to-end on 6 minutes of recorded API + GTFS-RT responses (line 134, 2026-12-06 12:36-12:42)."""
import json
from datetime import date
from pathlib import Path

from kiedy import gtfs
from kiedy.config import load
from tools.replay import replay

FX = Path(__file__).parent / "fixtures"


def test_replay_recorded_line_134():
    tt = gtfs._build(json.loads((FX / "gtfs_134_2026-12-06.json").read_text()))
    proc, stats = replay(FX / "replay_134", date(2026, 12, 6), cfg=load(), timetable=tt, verbose=False)
    rows = proc.rows_log

    assert stats["filter:gps_jump"] == 2          # bus 1918's 9 km glitch at 12:37
    assert stats["match:unmatched"] == 0           # every good reading is matched (incl. layover)
    # 24 polls x 4 buses, but the API refreshes each bus only every ~20-40 s -> about half are duplicates
    assert stats["both"] == 43
    # The only disagreements: bus 1918 parked on its layover at Metro Marymont. We already assign
    # its next trip (13:11); GTFS-RT keeps the finished 11:55 trip for a few more minutes.
    assert stats["disagree"] == 2
    mism = [r for r in rows if r["our_trip_id"] and r["rt_trip_id"] and r["our_trip_id"] != r["rt_trip_id"]]
    assert {(r["vehicle"], r["our_trip_id"][-6:], r["rt_trip_id"][-6:]) for r in mism} == {("1918", "1:1311", "1:1155")}

    snap = proc.snapshot(max(v.reading.time for v in proc.views.values()))
    by_vehicle = {v["vehicle"]: v for v in snap["vehicles"]}
    assert set(by_vehicle) == {"1918", "1710", "4418", "8442"}
    assert {v["direction"] for v in by_vehicle.values()} == {"Metro Marymont", "Olesin"}
    # brigade 1 is on its 40-minute layover at Metro Marymont, waiting for the 13:11 trip
    assert by_vehicle["1918"]["trip_id"].endswith(":1:1311")

"""Write the reference results the Java port must reproduce: testdata/expected/<replay>.jsonl

    python tools/export_golden.py            # all replays below
    python tools/export_golden.py --check    # compare instead of write (used by tests)

One JSON object per line:  kind=timetable (every trip loaded), kind=obs (every non-duplicate reading),
kind=passage (final passages of each vehicle's last trip).  Times are UTC ISO with milliseconds.
Parameters are those of config.yaml; if you change them, regenerate and say why in the commit.
"""
from __future__ import annotations

import json
import sys
from datetime import date, datetime
from pathlib import Path

HERE = Path(__file__).resolve()
ROOT = HERE.parents[3]
sys.path.insert(0, str(HERE.parents[1]))

from kiedy.adapter import gtfs_feed  # noqa: E402
from kiedy.adapter.recordings import read_polls  # noqa: E402
from kiedy.config import load  # noqa: E402
from kiedy.core.filters import ReadingFilter  # noqa: E402
from kiedy.core.pipeline import Processor  # noqa: E402
from kiedy.util.time import UTC  # noqa: E402

TESTDATA = ROOT / "testdata"
DAY = date(2026, 12, 6)
LINES = ["134"]
GTFS = TESTDATA / "gtfs" / "134_2026-12-06"
REPLAYS = ["134_1236-1242", "134_1236-1251"]


def ts(dt: datetime | None) -> str | None:
    return dt.astimezone(UTC).isoformat(timespec="milliseconds").replace("+00:00", "Z") if dt else None


def passage(p) -> dict:
    return {"index": p.index, "seq": p.stop.seq, "stop_id": p.stop.stop_id, "actual": ts(p.actual),
            "scheduled": ts(p.scheduled), "method": p.method, "delay_min": p.delay_min}


def export(replay: str) -> list[dict]:
    cfg = load()
    tt = gtfs_feed.load_around(GTFS, LINES, DAY, cache_dir=None)
    out: list[dict] = []
    for t in sorted(tt.trips.values(), key=lambda t: t.trip_id):
        out.append({"kind": "timetable", "trip_id": t.trip_id, "brigade": t.brigade, "direction_id": t.direction_id,
                    "headsign": t.headsign, "variant": t.variant, "shape_id": t.shape_id, "start": ts(t.start),
                    "end": ts(t.end), "stops": len(t.stops), "last_along_m": t.stops[-1].along_m,
                    "request_stops": sum(s.request_stop for s in t.stops)})
    proc = Processor(tt, cfg.tracker, ReadingFilter(cfg.filters))
    for poll in read_polls(TESTDATA / "replay" / replay, set(LINES)):
        for o in proc.process(poll):
            st, r = o.status, o.reading
            out.append({
                "kind": "obs", "fetched_at": ts(o.fetched_at), "vehicle": r.vehicle, "line": r.line,
                "brigade": r.brigade, "gps_time": ts(r.time), "lat": r.lat, "lon": r.lon,
                "filter": o.filter_status, "match": st.status if st else None,
                "trip_id": o.our_trip_id, "reason": st.reason if st else None,
                "along_m": st.along_m if st else None, "dist_m": st.dist_m if st else None,
                "delay_min": st.delay_min if st else None, "delay_note": st.delay_note if st else None,
                "last_passage": passage(st.last_passage) if st and st.last_passage else None,
                "rt_trip_id": o.rt_trip_id, "rt_time": ts(o.rt.time) if o.rt else None})
    for vehicle, tr in sorted(proc.trackers.items()):
        out.append({"kind": "passages", "vehicle": vehicle, "trip_id": tr.trip.trip_id if tr.trip else None,
                    "passages": [passage(p) for p in tr.passages]})
    return out


def render(rows: list[dict]) -> str:
    return "".join(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n" for r in rows)


def main() -> int:
    check = "--check" in sys.argv
    bad = 0
    for replay in REPLAYS:
        path = TESTDATA / "expected" / f"{replay}.jsonl"
        text = render(export(replay))
        if check:
            if not path.exists() or path.read_text() != text:
                print(f"DIFFERS: {path}"); bad = 1
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
            print(f"wrote {path} ({text.count(chr(10))} lines)")
    return bad


if __name__ == "__main__":
    sys.exit(main())

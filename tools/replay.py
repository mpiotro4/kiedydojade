"""Replay recorded API + GTFS-RT snapshots through the pipeline (no network, no DB).

    python -m tools.replay data/recordings [--gtfs-cache data/cache]

Recordings are pairs api_HHMMSS.json / rt_HHMMSS.json as written by tools/record.sh.
"""
from __future__ import annotations

import argparse
import json
from collections import Counter
from datetime import date
from pathlib import Path

from kiedy import gtfs
from kiedy.config import load
from kiedy.live import Processor
from kiedy.sources import parse_positions, parse_rt
from kiedy.timeutil import to_local


def replay(rec_dir: Path, day: date, cfg=None, timetable=None, verbose=True):
    cfg = cfg or load()
    tt = timetable or gtfs.load_around(cfg.gtfs_dir, cfg.lines, day, cfg.cache_dir)
    proc = Processor(cfg, tt)
    proc.rows_log = []
    stats = Counter()
    for api_file in sorted(rec_dir.glob("api_*.json")):
        rt_file = api_file.with_name(api_file.name.replace("api_", "rt_"))
        try:
            readings = parse_positions(json.loads(api_file.read_text()), set(cfg.lines))
        except Exception as e:
            stats["bad_api_file"] += 1
            if verbose:
                print(f"{api_file.name}: {e}")
            continue
        rt = parse_rt(json.loads(rt_file.read_text())) if rt_file.exists() else {}
        # "now" = newest GPS time in the snapshot + a few seconds (like a live poll)
        now = max((r.time for r in readings), default=None)
        if now is None:
            continue
        for row in proc.process(readings, rt, now):
            proc.rows_log.append(row)
            stats[f"filter:{row['filter_status']}"] += 1
            if row["filter_status"] != "ok":
                continue
            stats[f"match:{row['match_status']}"] += 1
            if row["our_trip_id"] and row["rt_trip_id"]:
                stats["both"] += 1
                stats["agree" if row["our_trip_id"] == row["rt_trip_id"] else "disagree"] += 1
    if verbose:
        snap = proc.snapshot(now)
        print(f"Replayed up to {to_local(now):%H:%M:%S}")
        for k, v in sorted(stats.items()):
            print(f"  {k}: {v}")
        for v in snap["vehicles"]:
            print(f"  {v['vehicle']} bryg {v['brigade']} → {v['direction']:<15} {v['status']:<9} "
                  f"last={v['last_stop']} {v['last_stop_actual']} ({v['last_stop_method']}) "
                  f"delay={v['delay_min']} {v['delay_note']} trip={v['trip_id'].split(':', 3)[3]} rt_ok={v['rt_agrees']}")
        for v in snap["unmatched"]:
            print(f"  UNMATCHED {v['vehicle']} bryg {v['brigade']}: {v['reason']}")
    return proc, stats


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("rec_dir", type=Path)
    ap.add_argument("--date", type=date.fromisoformat, default=None)
    a = ap.parse_args()
    first = next(iter(sorted(a.rec_dir.glob("api_*.json"))))
    day = a.date or to_local(max(r.time for r in parse_positions(json.loads(first.read_text())))).date()
    replay(a.rec_dir, day)

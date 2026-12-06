"""Replay recorded API + GTFS-RT snapshots through the pipeline (no network, no DB).

    python -m kiedy.app.replay data/recordings [--date 2026-12-06]
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import date
from pathlib import Path

from ..adapter import gtfs_feed
from ..adapter.recordings import read_snapshots
from ..adapter.web import presenter
from ..config import Config, load
from ..core.pipeline import Processor
from ..model.time import local_date, to_local
from ..model.timetable import Timetable
from ..model.tracking import OK, Observation


def replay(rec_dir: Path, day: date | None = None, cfg: Config | None = None,
           timetable: Timetable | None = None) -> tuple[Processor, list[Observation], Counter]:
    cfg = cfg or load()
    snapshots = list(read_snapshots(rec_dir, set(cfg.lines)))
    if not snapshots:
        raise SystemExit(f"no usable recordings in {rec_dir}")
    day = day or local_date(snapshots[-1].now)
    tt = timetable or gtfs_feed.load_around(cfg.gtfs_dir, cfg.lines, day, cfg.cache_dir)
    proc = Processor(tt, cfg.tracker, cfg.reading_filter())
    observations: list[Observation] = []
    stats = Counter()
    for snap in snapshots:
        for o in proc.process(snap.readings, snap.rt, snap.now):
            observations.append(o)
            stats[f"filter:{o.filter_status}"] += 1
            if o.filter_status != OK:
                continue
            stats[f"match:{o.status.status}"] += 1
            if o.our_trip_id and o.rt_trip_id:
                stats["both"] += 1
                stats["agree" if o.our_trip_id == o.rt_trip_id else "disagree"] += 1
    return proc, observations, stats


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("rec_dir", type=Path)
    ap.add_argument("--date", type=date.fromisoformat, default=None)
    a = ap.parse_args()
    cfg = load()
    proc, _, stats = replay(a.rec_dir, a.date, cfg)
    now = max(v.reading.time for v in proc.views.values())
    snap = presenter.live_snapshot(proc.views, cfg.lines, now, cfg.max_age_s * 2)
    print(f"Replayed up to {to_local(now):%H:%M:%S}")
    for k, v in sorted(stats.items()):
        print(f"  {k}: {v}")
    for v in snap["vehicles"]:
        print(f"  {v['vehicle']} bryg {v['brigade']} → {v['direction']:<15} {v['status']:<9} "
              f"last={v['last_stop']} {v['last_stop_actual']} ({v['last_stop_method']}) "
              f"delay={v['delay_min']} {v['delay_note']} trip={v['trip_id'].split(':', 3)[3]} rt_ok={v['rt_agrees']}")
    for v in snap["unmatched"]:
        print(f"  UNMATCHED {v['vehicle']} bryg {v['brigade']}: {v['reason']}")


if __name__ == "__main__":
    main()

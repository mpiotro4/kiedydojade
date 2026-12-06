"""Recorded API + GTFS-RT responses: pairs api_HHMMSS.json / rt_HHMMSS.json in one directory."""
from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Iterator

from ..model.vehicle import Reading, RtVehicle
from .gtfs_rt import parse_rt
from .ztm_api import parse_positions

log = logging.getLogger(__name__)


@dataclass
class Snapshot:
    name: str
    readings: list[Reading]
    rt: dict[str, RtVehicle]
    now: datetime  # newest GPS time in the snapshot, standing in for the poll time


def read_snapshots(rec_dir: Path, lines: set[str]) -> Iterator[Snapshot]:
    """Snapshots in time order. Unreadable or empty API files are skipped (and logged)."""
    for api_file in sorted(Path(rec_dir).glob("api_*.json")):
        try:
            readings = parse_positions(json.loads(api_file.read_text()), lines)
        except Exception as e:
            log.warning("%s: %s", api_file.name, e)
            continue
        if not readings:
            continue
        rt_file = api_file.with_name(api_file.name.replace("api_", "rt_"))
        rt = parse_rt(json.loads(rt_file.read_text())) if rt_file.exists() else {}
        yield Snapshot(api_file.name, readings, rt, max(r.time for r in readings))

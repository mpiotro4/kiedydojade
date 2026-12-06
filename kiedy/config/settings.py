"""Typed settings from config.yaml (Polish keys) and ZTM_API_KEY from the environment or .env."""
from __future__ import annotations

import os
from dataclasses import dataclass
from datetime import datetime, time
from pathlib import Path

import yaml
from dotenv import load_dotenv

from ..core.filters import ReadingFilter
from ..core.track import TrackerConfig
from ..model.time import to_local

ROOT = Path(__file__).resolve().parents[2]


@dataclass
class Config:
    lines: list[str]
    hours: list[tuple[time, time]]
    interval_s: float
    api_url: str
    rt_url: str
    gtfs_dir: Path
    db_path: Path
    cache_dir: Path
    max_age_s: float
    max_speed_kmh: float
    tracker: TrackerConfig
    api_key: str
    basemap: dict  # for the page: url, subdomains, attribution, dimmed

    def collecting_now(self, now: datetime) -> bool:
        if not self.hours:
            return True
        t = to_local(now).time()
        return any(a <= t <= b for a, b in self.hours)

    def reading_filter(self) -> ReadingFilter:
        return ReadingFilter(self.max_age_s, self.max_speed_kmh)


def load(path: str | Path = ROOT / "config.yaml") -> Config:
    load_dotenv(ROOT / ".env")  # env var set in the shell wins over .env
    c = yaml.safe_load(Path(path).read_text())
    m, p, f, z = c["dopasowanie"], c["przystanki"], c["filtry"], c["zrodla"]
    return Config(
        lines=[str(x["numer"]) for x in c["linie"]],
        hours=[(time.fromisoformat(a), time.fromisoformat(b)) for a, b in (c.get("godziny_zbierania") or [])],
        interval_s=float(c["interwal_odpytywania_s"]),
        api_url=z["ztm_api_url"], rt_url=z["gtfs_rt_url"],
        gtfs_dir=ROOT / z["gtfs_dir"], db_path=ROOT / c["baza"], cache_dir=ROOT / "data" / "cache",
        max_age_s=float(f["max_wiek_odczytu_s"]), max_speed_kmh=float(f["max_predkosc_kmh"]),
        tracker=TrackerConfig(max_dist_m=m["max_odleglosc_od_trasy_m"], pre_min=m["okno_przed_kursem_min"],
                              post_min=m["okno_po_kursie_min"], min_move_m=m["min_ruch_kierunek_m"],
                              radius_m=p["promien_m"], terminus_radius_m=p["promien_petli_m"]),
        api_key=os.environ.get("ZTM_API_KEY", ""),
        basemap=_basemap(c["mapa"], os.environ.get("CARTO_API_KEY", "").strip()),
    )


def _basemap(m: dict, carto_key: str) -> dict:
    b = m["podklad"] if carto_key else m["podklad_bez_klucza"]
    return {"url": b["url"].replace("{key}", carto_key), "subdomains": b.get("subdomeny") or "abc",
            "attribution": b["atrybucja"], "dimmed": not carto_key}

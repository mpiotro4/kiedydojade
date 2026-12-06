"""Time handling.

Convention: every datetime inside the program is timezone-aware UTC.
Conversion happens only at the edges:
  * the ZTM API sends naive local times (Europe/Warsaw) -> parse_api_time()
  * GTFS gives "seconds since noon minus 12h" of a service date -> gtfs_time()
  * the web page shows local time -> to_local()
"""
from __future__ import annotations

from datetime import date, datetime, timedelta, timezone
from zoneinfo import ZoneInfo

TZ = ZoneInfo("Europe/Warsaw")
UTC = timezone.utc


def now_utc() -> datetime:
    return datetime.now(UTC)


def parse_api_time(s: str) -> datetime:
    """'2026-12-06 12:16:43' (local Warsaw time) -> aware UTC.

    During the autumn DST change one local hour happens twice; the API gives no
    offset, so we take the first occurrence (fold=0). Documented in README.
    """
    naive = datetime.strptime(s.strip(), "%Y-%m-%d %H:%M:%S")
    return naive.replace(tzinfo=TZ).astimezone(UTC)


def parse_gtfs_secs(hms: str) -> int:
    """'25:10:00' -> seconds. GTFS allows hours >= 24 for trips past midnight."""
    h, m, s = hms.split(":")
    return int(h) * 3600 + int(m) * 60 + int(s)


def service_day_origin(service_date: date) -> datetime:
    """GTFS reference point: noon local time minus 12 hours (correct on DST days)."""
    noon = datetime(service_date.year, service_date.month, service_date.day, 12, tzinfo=TZ)
    return noon.astimezone(UTC) - timedelta(hours=12)


def gtfs_time(service_date: date, secs: int) -> datetime:
    return service_day_origin(service_date) + timedelta(seconds=secs)


def to_local(dt: datetime) -> datetime:
    return dt.astimezone(TZ)


def local_date(dt: datetime) -> date:
    return to_local(dt).date()


def iso(dt: datetime | None) -> str | None:
    return dt.astimezone(UTC).isoformat() if dt else None

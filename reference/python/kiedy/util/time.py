"""Time convention: every datetime inside the program is timezone-aware UTC.

Adapters convert outside formats to UTC on the way in (ZTM API local time:
adapter/ztm_api.py, GTFS service-day seconds: adapter/gtfs_feed.py). Local time
is used only to show times on the page and to decide which service day it is.
"""
from __future__ import annotations

from datetime import date, datetime, timezone
from zoneinfo import ZoneInfo

TZ = ZoneInfo("Europe/Warsaw")
UTC = timezone.utc


def now_utc() -> datetime:
    return datetime.now(UTC)


def to_local(dt: datetime) -> datetime:
    return dt.astimezone(TZ)


def local_date(dt: datetime) -> date:
    return to_local(dt).date()


def iso(dt: datetime | None) -> str | None:
    return dt.astimezone(UTC).isoformat() if dt else None

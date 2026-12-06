"""Official ZTM open-data API (dane.um.warszawa.pl): live vehicle positions."""
from __future__ import annotations

import logging
import time
from datetime import datetime

import httpx

from ..model.time import TZ, UTC
from ..model.vehicle import Reading

log = logging.getLogger(__name__)


class ApiError(Exception):
    pass


def parse_api_time(s: str) -> datetime:
    """'2026-12-06 12:16:43' (local Warsaw time) -> aware UTC.

    During the autumn DST change one local hour happens twice; the API gives no
    offset, so we take the first occurrence (fold=0). Documented in README.
    """
    naive = datetime.strptime(s.strip(), "%Y-%m-%d %H:%M:%S")
    return naive.replace(tzinfo=TZ).astimezone(UTC)


def kv(record: dict) -> dict:
    """The new ZTM API returns {"values": [{"key": k, "value": v}, ...]} or a bare
    list of such pairs; turn it into a plain dict."""
    pairs = record["values"] if isinstance(record, dict) else record
    return {p["key"]: p["value"] for p in pairs}


def parse_positions(payload, lines: set[str] | None = None) -> list[Reading]:
    """Accepts the bare list the API returns today, or the documented {"result": [...]}.
    A `result` that is a string is an error message from the API."""
    rows = payload
    if isinstance(payload, dict):
        rows = payload.get("result")
        if not isinstance(rows, list):
            raise ApiError(f"API error: {rows if rows is not None else payload!r}"[:300])
    if not isinstance(rows, list):
        raise ApiError(f"Unexpected payload type {type(payload).__name__}")
    out = []
    for r in rows:
        try:
            line = str(r["Lines"]).strip()
            if lines and line not in lines:
                continue
            out.append(Reading(str(r["VehicleNumber"]).strip(), line, str(r["Brigade"]).strip(),
                               parse_api_time(r["Time"]), float(r["Lat"]), float(r["Lon"])))
        except (KeyError, ValueError, TypeError) as e:
            log.debug("Skipping malformed record %r: %s", r, e)
    return out


def fetch_positions(client: httpx.Client, url: str, api_key: str, lines: set[str],
                    attempts: int = 3, backoff_s: float = 2.0) -> list[Reading]:
    last: Exception | None = None
    for i in range(attempts):
        try:
            resp = client.post(url, json={"type": 1}, timeout=20,
                               headers={"Authorization": api_key, "Content-Type": "application/json"})
            resp.raise_for_status()
            return parse_positions(resp.json(), lines)
        except (httpx.HTTPError, ValueError, ApiError) as e:
            last = e
            log.warning("ZTM API attempt %d/%d failed: %s", i + 1, attempts, e)
            if i + 1 < attempts:
                time.sleep(backoff_s * (i + 1))
    raise ApiError(f"ZTM API failed after {attempts} attempts: {last}")

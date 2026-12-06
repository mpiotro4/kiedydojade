"""GTFS-RT vehicle positions as JSON from mkuran.pl: only a cross-check for our own trip matching."""
from __future__ import annotations

import logging
from datetime import datetime

import httpx

from ..model.vehicle import RtVehicle

log = logging.getLogger(__name__)


def parse_rt(payload) -> dict[str, RtVehicle]:
    """GTFS-RT JSON from mkuran.pl -> {side_number (= ZTM VehicleNumber): RtVehicle}."""
    out = {}
    for p in payload.get("positions", []):
        if p.get("side_number") and p.get("trip_id"):
            out[str(p["side_number"])] = RtVehicle(p["trip_id"], datetime.fromisoformat(p["timestamp"]))
    return out


def fetch_rt(client: httpx.Client, url: str) -> dict[str, RtVehicle]:
    """Best effort: the cross-check must never block the main pipeline."""
    try:
        resp = client.get(url, timeout=15)
        resp.raise_for_status()
        return parse_rt(resp.json())
    except Exception as e:
        log.warning("GTFS-RT fetch failed: %s", e)
        return {}

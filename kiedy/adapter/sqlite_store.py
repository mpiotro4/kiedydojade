"""SQLite storage for Stage 1: raw positions with our match and the GTFS-RT trip_id.

Only `pozycje` exists so far. The Stage 2 tables (przejazdy_przystankow, rozklady)
will be proposed separately before they are built. Times are stored as UTC ISO 8601.
Plain SQL with no SQLite-only features, so it ports to PostgreSQL.
"""
from __future__ import annotations

import sqlite3
from pathlib import Path

from ..model.time import iso
from ..model.tracking import Observation

SCHEMA = """
CREATE TABLE IF NOT EXISTS pozycje (
    id            INTEGER PRIMARY KEY,
    fetched_at    TEXT NOT NULL,        -- when we polled the API (UTC)
    vehicle       TEXT NOT NULL,        -- VehicleNumber (numer taborowy)
    line          TEXT NOT NULL,
    brigade       TEXT NOT NULL,
    time          TEXT NOT NULL,        -- GPS time from the API (UTC)
    lat           REAL NOT NULL,
    lon           REAL NOT NULL,
    filter_status TEXT NOT NULL,        -- ok | stale | gps_jump
    our_trip_id   TEXT,                 -- our match (GTFS trip_id), NULL if unmatched
    match_status  TEXT,                 -- confirmed | tentative | unmatched
    match_reason  TEXT,
    rt_trip_id    TEXT,                 -- trip_id from GTFS-RT (mkuran.pl) for the same vehicle
    rt_time       TEXT,                 -- GTFS-RT position time (UTC)
    UNIQUE (vehicle, time)
);
CREATE INDEX IF NOT EXISTS pozycje_time ON pozycje (time);
"""


def connect(path: str | Path) -> sqlite3.Connection:
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(path, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    conn.executescript(SCHEMA)
    return conn


def to_row(o: Observation) -> dict:
    r, st = o.reading, o.status
    return dict(fetched_at=iso(o.fetched_at), vehicle=r.vehicle, line=r.line, brigade=r.brigade,
                time=iso(r.time), lat=r.lat, lon=r.lon, filter_status=o.filter_status,
                our_trip_id=o.our_trip_id, match_status=st.status if st else None,
                match_reason=(st.reason or None) if st else None,
                rt_trip_id=o.rt_trip_id, rt_time=iso(o.rt.time) if o.rt else None)


def insert_observations(conn: sqlite3.Connection, observations: list[Observation]) -> None:
    if not observations:
        return
    rows = [to_row(o) for o in observations]
    cols = list(rows[0])
    conn.executemany(
        f"INSERT OR IGNORE INTO pozycje ({', '.join(cols)}) VALUES ({', '.join(':' + c for c in cols)})", rows)
    conn.commit()


def agreement(conn: sqlite3.Connection, since: str | None = None, examples: int = 30) -> dict:
    """How often our trip match equals the GTFS-RT trip_id, over positions that passed filters."""
    where = "filter_status = 'ok'" + (" AND time >= :since" if since else "")
    q = lambda sql: conn.execute(sql, {"since": since}).fetchall()  # noqa: E731
    counts = q(f"""
        SELECT
          COUNT(*)                                                         AS total,
          SUM(our_trip_id IS NOT NULL AND rt_trip_id IS NOT NULL)          AS both,
          SUM(our_trip_id IS NOT NULL AND our_trip_id = rt_trip_id)        AS agree,
          SUM(our_trip_id IS NOT NULL AND rt_trip_id IS NOT NULL
              AND our_trip_id <> rt_trip_id)                               AS disagree,
          SUM(our_trip_id IS NOT NULL AND rt_trip_id IS NULL)              AS only_ours,
          SUM(our_trip_id IS NULL AND rt_trip_id IS NOT NULL)              AS only_rt,
          SUM(our_trip_id IS NULL AND rt_trip_id IS NULL)                  AS neither,
          MIN(time) AS first, MAX(time) AS last
        FROM pozycje WHERE {where}""")[0]
    by_status = q(f"""
        SELECT match_status, COUNT(*) AS n, SUM(our_trip_id = rt_trip_id) AS agree,
               SUM(rt_trip_id IS NOT NULL) AS with_rt
        FROM pozycje WHERE {where} GROUP BY match_status""")
    # one example per run of consecutive mismatches (vehicle, our, rt)
    mism = q(f"""
        SELECT vehicle, brigade, our_trip_id, rt_trip_id, match_status,
               MIN(time) AS from_time, MAX(time) AS to_time, COUNT(*) AS n,
               MIN(lat) AS lat, MIN(lon) AS lon
        FROM pozycje
        WHERE {where} AND our_trip_id IS NOT NULL AND rt_trip_id IS NOT NULL AND our_trip_id <> rt_trip_id
        GROUP BY vehicle, our_trip_id, rt_trip_id
        ORDER BY from_time DESC LIMIT {int(examples)}""")
    unmatched = q(f"""
        SELECT match_reason, COUNT(*) AS n FROM pozycje
        WHERE {where} AND our_trip_id IS NULL GROUP BY match_reason ORDER BY n DESC LIMIT 20""")
    filtered = q("SELECT filter_status, COUNT(*) AS n FROM pozycje"
                 + (" WHERE time >= :since" if since else "") + " GROUP BY filter_status")
    return {"counts": dict(counts), "by_status": [dict(r) for r in by_status],
            "mismatches": [dict(r) for r in mism], "unmatched_reasons": [dict(r) for r in unmatched],
            "filter_counts": [dict(r) for r in filtered]}

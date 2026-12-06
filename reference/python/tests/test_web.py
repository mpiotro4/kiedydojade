"""Web adapter: route shapes for the map, bus bearing, endpoints."""
import json
from pathlib import Path

from fastapi.testclient import TestClient

from kiedy.adapter.gtfs_feed import build_timetable
from kiedy.adapter.web.app import create_app
from kiedy.adapter.web.dto import Agreement, AgreementCounts, LiveSnapshot, Routes
from kiedy.adapter.web.presenter import route_shapes
from kiedy.model.geometry import Polyline, to_xy, xy_to_latlon

FX = Path(__file__).parent / "fixtures"
TD = Path(__file__).resolve().parents[3] / "testdata"


def test_bearing_follows_the_line():
    x0, y0 = to_xy(52.25, 20.95)
    east_then_north = Polyline([xy_to_latlon(x0, y0), xy_to_latlon(x0 + 100, y0), xy_to_latlon(x0 + 100, y0 + 100)],
                               [0, 100, 200])
    assert round(east_then_north.bearing_at(50)) == 90
    assert round(east_then_north.bearing_at(150)) == 0


def test_one_main_route_per_direction_of_134():
    tt = build_timetable(json.loads((FX / "gtfs_134_2026-12-06.json").read_text()))
    routes = [r.model_dump() for r in route_shapes(tt).routes]
    assert [(r["direction_id"], r["headsign"], len(r["stops"])) for r in routes] == \
        [("0", "Metro Marymont", 31), ("1", "Olesin", 34)]
    assert routes[0]["stops"][0]["name"] == "Olesin 01" and len(routes[0]["points"]) > 100


class FakeData:
    def snapshot(self): return LiveSnapshot()
    def vehicle_detail(self, vehicle): return None
    def routes(self): return Routes()
    def agreement(self, since): return Agreement(counts=AgreementCounts())


def test_endpoints_and_static_files():
    basemap = {"url": "https://tile.example/{z}/{x}/{y}.png", "subdomains": "abc", "attribution": "x", "dimmed": True}
    c = TestClient(create_app(FakeData(), basemap))
    assert c.get("/api/map").json() == basemap
    assert c.get("/api/routes").json() == {"routes": []}
    assert c.get("/api/live").json()["vehicles"] == []
    assert c.get("/api/agreement").json()["counts"]["total"] == 0
    assert "LiveSnapshot" in c.get("/openapi.json").text  # DTOs documented at /docs
    assert c.get("/api/vehicle/1").status_code == 404
    for path in ("/", "/agreement", "/static/logo.png", "/static/favicon.png"):
        assert c.get(path).status_code == 200, path


def test_vehicle_detail_has_route_and_stop_positions():
    from kiedy.adapter.web.presenter import vehicle_detail
    from kiedy.model.settings import TrackerConfig
    from kiedy.core.tracker import VehicleTracker
    tt = build_timetable(json.loads((FX / "gtfs_134_2026-12-06.json").read_text()))
    tr = VehicleTracker(TrackerConfig())
    tr.trip = tt.trips["2026-12-06:134:NdS:2:1225"]
    d = vehicle_detail(tr, tt.shapes)
    assert d.direction_id == "0" and len(d.points) > 100
    assert all(-90 <= s.lat <= 90 and -180 <= s.lon <= 180 for s in d.stops)
    assert vehicle_detail(None, tt.shapes) is None

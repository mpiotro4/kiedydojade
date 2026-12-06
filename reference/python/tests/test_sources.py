import json
from pathlib import Path

import pytest

from kiedy.adapter.gtfs_rt import parse_rt
from kiedy.adapter.ztm_api import ApiError, kv, parse_positions

FX = Path(__file__).parent / "fixtures"
TD = Path(__file__).resolve().parents[3] / "testdata"


def test_bare_list_is_parsed_and_filtered_by_line():
    payload = json.loads((TD / "api" / "api_positions_full.json").read_text())
    all_ = parse_positions(payload)
    only = parse_positions(payload, {"134"})
    assert len(all_) > 100
    assert only and all(r.line == "134" for r in only)
    assert all(r.time.tzinfo is not None for r in only)


def test_documented_result_wrapper_is_accepted():
    rows = [{"Lines": "134", "Brigade": "1", "VehicleNumber": "1918", "Lat": 52.27, "Lon": 20.97,
             "Time": "2026-12-06 12:00:00"}]
    assert len(parse_positions({"result": rows})) == 1


def test_result_as_text_is_an_error():
    with pytest.raises(ApiError, match="Błędna metoda"):
        parse_positions({"result": "Błędna metoda lub parametry wywołania"})


def test_recorded_403_body_is_an_error():
    payload = json.loads((TD / "api" / "api_error_bad_token.json").read_text())
    with pytest.raises(ApiError, match="Nieautoryzowany"):
        parse_positions(payload)


def test_malformed_records_are_skipped():
    rows = [{"Lines": "134", "Brigade": "1", "VehicleNumber": "1", "Lat": "x", "Lon": 1, "Time": "2026-12-06 12:00:00"},
            {"Lines": "134"}]
    assert parse_positions(rows) == []


def test_key_value_records():
    rec = {"values": [{"key": "zespol", "value": "1351"}, {"key": "slupek", "value": "01"}]}
    assert kv(rec) == {"zespol": "1351", "slupek": "01"}
    assert kv([{"key": "czas", "value": "06:46:00"}]) == {"czas": "06:46:00"}


def test_gtfs_rt_json():
    rt = parse_rt(json.loads((TD / "api" / "rt_positions.json").read_text()))
    assert rt["1918"].trip_id.startswith("2026-12-06:134:")

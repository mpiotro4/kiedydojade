"""Cut city-wide recordings down to some lines: python tools/cut_recordings.py SRC DST 134 [more lines]
API files keep only records of these lines; rt files keep positions of those vehicles or routes."""
import json, sys
from pathlib import Path

src, dst, lines = Path(sys.argv[1]), Path(sys.argv[2]), set(sys.argv[3:])
dst.mkdir(parents=True, exist_ok=True)
api_files = sorted(src.glob("api_*.json"))
vehicles = set()
for f in api_files:
    d = json.loads(f.read_text())
    d = d["result"] if isinstance(d, dict) else d
    vehicles |= {str(r["VehicleNumber"]) for r in d if str(r.get("Lines")) in lines}
for f in api_files:
    d = json.loads(f.read_text())
    d = d["result"] if isinstance(d, dict) else d
    kept = [r for r in d if str(r.get("Lines")) in lines]
    (dst / f.name).write_text(json.dumps(kept, ensure_ascii=False))
    rt = f.with_name(f.name.replace("api_", "rt_"))
    if rt.exists():
        p = json.loads(rt.read_text())
        p["positions"] = [x for x in p.get("positions", [])
                          if str(x.get("side_number")) in vehicles
                          or any(f":{l}:" in x.get("trip_id", "") for l in lines)]
        (dst / rt.name).write_text(json.dumps(p, ensure_ascii=False))
print(len(api_files), "polls;", len(vehicles), "vehicles:", sorted(vehicles))

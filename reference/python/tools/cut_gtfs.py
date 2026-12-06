"""Cut a full GTFS feed down to the given routes: python tools/cut_gtfs.py SRC_DIR DST_DIR 134 [more route_ids]"""
import csv, sys
from pathlib import Path

src, dst, routes = Path(sys.argv[1]), Path(sys.argv[2]), set(sys.argv[3:])
dst.mkdir(parents=True, exist_ok=True)


def cut(name, keep):
    """Copy the rows of src/name for which keep(row) holds; return them."""
    with open(src / name, newline="", encoding="utf-8") as f, \
            open(dst / name, "w", newline="", encoding="utf-8") as out:
        r = csv.DictReader(f)
        w = csv.DictWriter(out, r.fieldnames, lineterminator="\n")
        w.writeheader()
        kept = [x for x in r if keep(x)]
        w.writerows(kept)
    print(name, len(kept))
    return kept


cut("routes.txt", lambda x: x["route_id"] in routes)
trips = cut("trips.txt", lambda x: x["route_id"] in routes)
tids = {t["trip_id"] for t in trips}
sids = {t["service_id"] for t in trips}
shapes = {t["shape_id"] for t in trips}
st = cut("stop_times.txt", lambda x: x["trip_id"] in tids)
stops = {x["stop_id"] for x in st}
cut("stops.txt", lambda x: x["stop_id"] in stops)
cut("shapes.txt", lambda x: x["shape_id"] in shapes)
cut("calendar_dates.txt", lambda x: x["service_id"] in sids)

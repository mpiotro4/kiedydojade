"""Parameters of the core logic. Filled from config.yaml by kiedy.config; defaults used in tests."""
from __future__ import annotations

from dataclasses import dataclass


@dataclass
class FilterConfig:
    max_age_s: float = 300          # readings older than this vs. now are stale
    max_speed_kmh: float = 80       # a jump needing a higher speed is a GPS glitch
    # After this many consecutive "jumps", trust the new position instead: the
    # bad point was probably the one accepted before.
    max_consecutive_jumps: int = 3


@dataclass
class TrackerConfig:
    max_dist_m: float = 150         # farther than this from a trip's shape = not on that trip
    pre_min: float = 20             # a trip is a candidate from this long before its first departure...
    post_min: float = 40            # ...until this long after its last arrival
    min_move_m: float = 40          # forward movement needed to confirm direction
    radius_m: float = 50            # "at the stop"
    terminus_radius_m: float = 200  # buses park in layover bays short of the last stop point
    dwell_min_s: float = 20         # standing this long at a stop = dwell
    parked_move_m: float = 15       # moved less than this since the previous reading = standing
    history_len: int = 60
    backwards_window_s: float = 180

"""The Python reference still produces the frozen results in testdata/expected (which the Java port is tested against)."""
import subprocess
import sys
from pathlib import Path

TOOL = Path(__file__).resolve().parents[1] / "tools" / "export_golden.py"


def test_python_matches_golden_files():
    r = subprocess.run([sys.executable, str(TOOL), "--check"], capture_output=True, text=True)
    assert r.returncode == 0, r.stdout + r.stderr

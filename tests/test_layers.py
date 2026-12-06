"""Dependency rule between layers: model <- core <- adapter / config <- app; util is usable by all."""
import ast
from pathlib import Path

import pytest

PKG = Path(__file__).resolve().parent.parent / "kiedy"
ALLOWED = {
    "util": {"util"},
    "model": {"util", "model"},
    "core": {"util", "model", "core"},
    "adapter": {"util", "model", "core", "adapter"},
    "config": {"util", "model", "config"},
    "app": {"util", "model", "core", "adapter", "config", "app"},
}


def test_every_package_has_a_layer():
    pkgs = {p.name for p in PKG.iterdir() if p.is_dir() and (p / "__init__.py").exists()}
    assert pkgs == set(ALLOWED)


def _imported_layers(path: Path) -> set[str]:
    layer_parts = path.relative_to(PKG).parts
    out = set()
    for node in ast.walk(ast.parse(path.read_text())):
        if isinstance(node, ast.ImportFrom):
            if node.level:  # relative: resolve against the module's package
                base = list(layer_parts[:-1])[: len(layer_parts) - node.level]
                parts = base + (node.module.split(".") if node.module else [])
            elif node.module and node.module.startswith("kiedy."):
                parts = node.module.split(".")[1:]
            else:
                continue
            if parts:
                out.add(parts[0])
        elif isinstance(node, ast.Import):
            out |= {a.name.split(".")[1] for a in node.names if a.name.startswith("kiedy.")}
    return out


@pytest.mark.parametrize("layer", sorted(ALLOWED))
def test_layer_imports_only_inner_layers(layer):
    for f in (PKG / layer).rglob("*.py"):
        bad = _imported_layers(f) - ALLOWED[layer]
        assert not bad, f"{f.relative_to(PKG)} imports {bad}"


def test_core_and_model_do_no_io():
    banned = {"httpx", "sqlite3", "fastapi", "yaml", "dotenv", "csv", "json"}
    for layer in ("util", "model", "core"):
        for f in (PKG / layer).rglob("*.py"):
            mods = {n.names[0].name.split(".")[0] for n in ast.walk(ast.parse(f.read_text())) if isinstance(n, ast.Import)}
            mods |= {n.module.split(".")[0] for n in ast.walk(ast.parse(f.read_text()))
                     if isinstance(n, ast.ImportFrom) and n.module and not n.level}
            assert not mods & banned, f"{f.relative_to(PKG)} imports {mods & banned}"

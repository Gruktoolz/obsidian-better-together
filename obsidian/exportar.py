#!/usr/bin/env python3
"""Exporta lo de un módulo como parche para reaplicarlo tras una actualización o restauración.

  python3 obsidian/exportar.py <modulo> [--base REF]   escribe .local/parches/<modulo>.patch
  python3 obsidian/exportar.py <modulo> --aplicar      git apply --3way del parche

El parche contiene los archivos propios y los archivos de enganche del módulo frente a REF
(por defecto origin/main). Un archivo de enganche puede traer también cambios de otros módulos;
al aplicar, git --3way ignora lo que ya está. Revisa siempre con verificar.py después.
"""
import argparse
import subprocess
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def git(*args, check=True):
    r = subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True)
    if check and r.returncode not in (0, 1):
        sys.exit(r.stderr)
    return r.stdout


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("modulo")
    ap.add_argument("--base", default="origin/main")
    ap.add_argument("--aplicar", action="store_true")
    a = ap.parse_args()
    with open(ROOT / "obsidian" / "manifiesto.toml", "rb") as f:
        m = tomllib.load(f)
    if a.modulo not in m["modulo"]:
        sys.exit(f"Módulo desconocido: {a.modulo}. Los hay: {', '.join(m['modulo'])}")
    out = ROOT / ".local" / "parches" / f"{a.modulo}.patch"
    if a.aplicar:
        r = subprocess.run(["git", "apply", "--3way", str(out)], cwd=ROOT)
        sys.exit(r.returncode)
    rutas = list(m["modulo"][a.modulo].get("propios", []))
    rutas += [h["archivo"] for h in m.get("enganche", []) if h["modulo"] == a.modulo]
    rutas += [r["archivo"] for r in m.get("requiere", []) if r["modulo"] == a.modulo]
    rutas = sorted(set(rutas))
    parche = git("diff", "--binary", a.base, "--", *rutas)
    # Archivos propios aún sin commit: no los ve `git diff REF`.
    for p in git("ls-files", "--others", "--exclude-standard", "--", *rutas).split():
        parche += git("diff", "--no-index", "--binary", "/dev/null", p, check=False)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(parche, encoding="utf-8")
    print(f"{out.relative_to(ROOT)}: {parche.count(chr(10))} líneas, {len(rutas)} rutas.")


if __name__ == "__main__":
    main()

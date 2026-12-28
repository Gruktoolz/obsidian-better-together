#!/usr/bin/env python3
"""Un parche pequeño por módulo con sus enganches en archivos de Obsidian (obsidian/parches/<módulo>.patch).

  python3 obsidian/parches.py --guardar      regenera los parches (lo hace sola la comprobación previa al commit)
  python3 obsidian/parches.py --ver MODULO   muestra el parche de un módulo

Cada parche es el diff de los archivos de enganche frente a la base de Obsidian (`merge-base HEAD origin/main`), reducido a los
trozos (hunks) que llevan la marca `obsidian:hook <módulo>` o una de sus anclas. Tras actualizar upstream, un enganche que se
perdió se vuelve a poner con `python3 obsidian/actualizar.py --reaplicar <módulo>` (GNU patch, tolera cambios de línea) o, si
hace falta, leyendo este parche: son pocas líneas, no hay que releer el archivo de Obsidian.
Los archivos propios no van aquí: son nuestros y fusionan sin conflicto.
"""
import argparse
import re
import subprocess
import sys
import tomllib
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SALIDA = ROOT / "obsidian" / "parches"
UPSTREAM = "origin/main"
MAX_LINEAS = 60


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True)


def trozos(diff):
    """[(archivo, cabecera_del_archivo, [trozo, ...])] a partir de un `git diff` en texto."""
    out, actual = [], None
    for bloque in re.split(r"(?m)^(?=diff --git )", diff):
        if not bloque.startswith("diff --git "):
            continue
        m = re.match(r"diff --git a/(\S+) b/\S+", bloque)
        cabecera, *cuerpo = re.split(r"(?m)^(?=@@ )", bloque)
        out.append((m.group(1), cabecera, cuerpo))
    return out


def guardar(silencioso=False):
    base = git("merge-base", "HEAD", UPSTREAM).stdout.strip()
    if not base:
        if not silencioso:
            print("Sin origin/main: no se generan parches.")
        return 0
    with open(ROOT / "obsidian" / "manifiesto.toml", "rb") as f:
        m = tomllib.load(f)
    por_modulo = defaultdict(lambda: defaultdict(list))
    archivos = sorted({h["archivo"] for h in m.get("enganche", [])})
    propios = {p for d in m["modulo"].values() for p in d.get("propios", [])}
    archivos = [a for a in archivos if a not in propios]
    diff = git("diff", "-U1", "--no-color", base, "--", *archivos).stdout
    anclas = defaultdict(list)
    for h in m.get("enganche", []):
        anclas[h["modulo"]].append(h["ancla"])
    for archivo, cabecera, cuerpo in trozos(diff):
        for t in cuerpo:
            if not t.startswith("@@ "):
                continue
            añadidas = "\n".join(l[1:] for l in t.split("\n") if l.startswith("+"))
            if añadidas.count("\n") > MAX_LINEAS:
                continue  # un trozo así de grande no es un enganche: es código nuestro dentro de un archivo (lo cubre la fusión)
            for modulo in m["modulo"]:
                if f"obsidian:hook {modulo}" in añadidas or any(a in añadidas for a in anclas.get(modulo, [])):
                    por_modulo[modulo][archivo].append((cabecera, t))
    SALIDA.mkdir(exist_ok=True)
    for viejo in SALIDA.glob("*.patch"):
        viejo.unlink()
    for modulo, porarchivo in por_modulo.items():
        texto = ""
        for archivo, lista in porarchivo.items():
            texto += lista[0][0] + "".join(t for _, t in lista)
        (SALIDA / f"{modulo}.patch").write_text(texto if texto.endswith("\n") else texto + "\n", encoding="utf-8")
    if not silencioso:
        print(f"{len(por_modulo)} parches en obsidian/parches/ (base {base[:10]}).")
    return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--guardar", action="store_true")
    ap.add_argument("--silencioso", action="store_true")
    ap.add_argument("--ver", metavar="MODULO")
    a = ap.parse_args()
    if a.ver:
        f = SALIDA / f"{a.ver}.patch"
        sys.exit(f.read_text(encoding="utf-8") if f.exists() else f"No hay parche para {a.ver}.")
    sys.exit(guardar(a.silencioso))


if __name__ == "__main__":
    main()

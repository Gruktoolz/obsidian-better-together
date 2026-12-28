#!/usr/bin/env python3
"""Comprueba que lo que Obsidian añade sobre Obsidian sigue en su sitio (obsidian/manifiesto.toml).

  python3 obsidian/verificar.py             comprueba todo (sale con 1 si algo falta)
  python3 obsidian/verificar.py -m touch    solo un módulo
  python3 obsidian/verificar.py --marcar    pone la marca `obsidian:hook <modulo>` sobre cada ancla sin marca
  python3 obsidian/verificar.py --sugerir   tras fusionar: cada FALTA con lo que había y la línea más parecida
  python3 obsidian/verificar.py --hito      etiqueta git `obsidian-base-<fecha>` (árbol limpio) con la base de upstream

Tras fusionar upstream: ejecutarlo; cada línea `FALTA` dice qué enganche reaplicar y en qué ficha está.
No compila ni lee más que los archivos del manifiesto.
"""
import argparse
import re
import subprocess
import sys
import tomllib
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OBS = ROOT / "obsidian"
MARCA = "obsidian:hook"


def comentario(path: str) -> str:
    return "//" if path.endswith((".rs", ".kt", ".kts", ".java")) else "#"


def buscar_ancla(lineas, ancla):
    exactas = [i for i, l in enumerate(lineas) if l.strip() == ancla]
    if exactas:
        return exactas[0]
    return next((i for i, l in enumerate(lineas) if ancla in l), None)


def tiene_marca(lineas, i, modulo):
    texto = f"{MARCA} {modulo}"
    return any(texto in l for l in lineas[max(0, i - 3):i])


def cargar():
    with open(OBS / "manifiesto.toml", "rb") as f:
        return tomllib.load(f)


def comprobar(m, solo, marcar):
    faltas = []
    modulos = m["modulo"]
    for nombre, datos in modulos.items():
        if solo and nombre != solo:
            continue
        if not (OBS / "modulos" / f"{nombre}.md").exists():
            faltas.append(f"[{nombre}] sin ficha obsidian/modulos/{nombre}.md")
        for p in datos.get("propios", []):
            if not (ROOT / p).exists():
                faltas.append(f"[{nombre}] archivo propio ausente: {p}")
            elif subprocess.run(["git", "ls-files", "--error-unmatch", p], cwd=ROOT, capture_output=True).returncode:
                faltas.append(f"[{nombre}] archivo propio SIN `git add` (no llegaría a un clon): {p}")
        ficha = OBS / "modulos" / f"{nombre}.md"
        if ficha.exists() and "reaplic" not in ficha.read_text(encoding="utf-8").lower():
            faltas.append(f"[{nombre}] la ficha no explica cómo reaplicar (sección «Reaplicar tras actualizar upstream»)")
    indice = (OBS / "INDEX.md").read_text(encoding="utf-8")
    for nombre in modulos:
        if (not solo or nombre == solo) and f"| {nombre} |" not in indice:
            faltas.append(f"[{nombre}] sin fila en obsidian/INDEX.md")
    for f in sorted((OBS / "modulos").glob("*.md")):
        if f.stem not in modulos and f.stem != "INVENTARIO":  # INVENTARIO.md lo genera la herramienta de inventarios, no es una ficha
            faltas.append(f"[{f.stem}] ficha sin tabla [modulo.{f.stem}] en el manifiesto")
    cambios = {}
    for h in m.get("enganche", []):
        if solo and h["modulo"] != solo:
            continue
        if h["modulo"] not in modulos:
            faltas.append(f"enganche de módulo desconocido: {h['modulo']}")
            continue
        ruta = ROOT / h["archivo"]
        if not ruta.exists():
            faltas.append(f"[{h['modulo']}] archivo de enganche ausente: {h['archivo']}")
            continue
        lineas = cambios.setdefault(h["archivo"], ruta.read_text(encoding="utf-8").split("\n"))
        i = buscar_ancla(lineas, h["ancla"])
        if i is None:
            faltas.append(f"[{h['modulo']}] FALTA enganche en {h['archivo']}: `{h['ancla']}` "
                          f"(reaplicar según obsidian/modulos/{h['modulo']}.md)")
        elif not tiene_marca(lineas, i, h["modulo"]):
            if marcar:
                sangria = re.match(r"\s*", lineas[i]).group()
                lineas.insert(i, f"{sangria}{comentario(h['archivo'])} {MARCA} {h['modulo']}")
            else:
                faltas.append(f"[{h['modulo']}] sin marca en {h['archivo']}:{i + 1} (ejecutar --marcar)")
    if marcar:
        for archivo, lineas in cambios.items():
            (ROOT / archivo).write_text("\n".join(lineas), encoding="utf-8")
    for r in m.get("requiere", []):
        if solo and r["modulo"] != solo:
            continue
        ruta = ROOT / r["archivo"]
        if not ruta.exists() or r["texto"] not in ruta.read_text(encoding="utf-8"):
            faltas.append(f"[{r['modulo']}] FALTA `{r['texto']}` en {r['archivo']}")
    if not solo or solo == "menu-semantico":
        faltas += claves_de_texto()
    return faltas


def claves_de_texto():
    """Los textos de obsidian-lang sustituyen claves de Obsidian: si upstream renombra una, el cambio dejaría de verse sin avisar."""
    import json
    base = ROOT / "crates/obsidian-client/assets/obsidian/lang/en_us.json"
    carpeta = ROOT / "crates/obsidian-client-core/assets/obsidian-lang"
    if not base.exists() or not carpeta.exists():
        return []
    claves = json.loads(base.read_text(encoding="utf-8"))
    faltan = []
    for f in sorted(carpeta.glob("*.json")):
        for k in json.loads(f.read_text(encoding="utf-8")):
            if k not in claves:
                faltan.append(f"[menu-semantico] texto de {f.name}: la clave `{k}` ya no existe en Obsidian (renombrada o borrada)")
    return faltan


def contexto_antiguo(archivo, ancla, n=3):
    """Las líneas del enganche tal como estaban antes de la fusión (ORIG_HEAD, o HEAD), para saber qué volver a poner."""
    for ref in ("ORIG_HEAD", "HEAD"):
        r = subprocess.run(["git", "show", f"{ref}:{archivo}"], cwd=ROOT, capture_output=True, text=True)
        if r.returncode == 0:
            lineas = r.stdout.split("\n")
            i = buscar_ancla(lineas, ancla)
            if i is not None:
                return lineas[max(0, i - n):i + n + 1], i + 1
    return None, None


def sugerir(faltas, m):
    """Por cada FALTA de enganche: qué había, y las líneas más parecidas que quedan en el archivo."""
    import difflib
    hechos = set()
    for h in m.get("enganche", []):
        ruta = ROOT / h["archivo"]
        if not ruta.exists():
            continue
        lineas = ruta.read_text(encoding="utf-8").split("\n")
        if buscar_ancla(lineas, h["ancla"]) is not None:
            continue
        clave = (h["archivo"], h["ancla"])
        if clave in hechos:
            continue
        hechos.add(clave)
        print(f"\n[{h['modulo']}] {h['archivo']}  ancla: {h['ancla']}")
        antes, n = contexto_antiguo(h["archivo"], h["ancla"])
        if antes:
            print(f"  así estaba (línea {n} de tu versión):")
            for l in antes:
                print(f"    | {l}")
        parche = OBS / "parches" / f"{h['modulo']}.patch"
        if parche.exists():
            print(f"  parche guardado: obsidian/parches/{h['modulo']}.patch → `python3 obsidian/actualizar.py --reaplicar {h['modulo']}`")
        cand = difflib.get_close_matches(h["ancla"].strip(), [l.strip() for l in lineas], n=2, cutoff=0.5)
        for c in cand:
            print(f"  parecida ahora, línea {[l.strip() for l in lineas].index(c) + 1}: {c}")
        if not cand:
            print("  sin línea parecida: el código se movió; buscar con `git grep` el nombre de la función o el campo del ancla.")


def hito():
    git = lambda *a: subprocess.run(["git", *a], cwd=ROOT, capture_output=True, text=True)
    if git("status", "--porcelain").stdout.strip():
        sys.exit("Árbol con cambios: haz commit antes de etiquetar el hito.")
    base = git("merge-base", "HEAD", "origin/main").stdout.strip() or "desconocida"
    nombre = f"obsidian-base-{date.today():%Y%m%d}"
    mods = ", ".join(cargar()["modulo"])
    r = git("tag", "-a", nombre, "-m", f"Obsidian sobre Obsidian {base[:10]}. Módulos: {mods}")
    print(r.stderr.strip() or f"Etiqueta {nombre} (upstream {base[:10]}). No se hace push.")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-m", "--modulo")
    ap.add_argument("--marcar", action="store_true")
    ap.add_argument("--hito", action="store_true")
    ap.add_argument("--sugerir", action="store_true", help="tras fusionar: para cada FALTA, qué había y qué línea se le parece")
    a = ap.parse_args()
    if a.hito:
        return hito()
    faltas = comprobar(cargar(), a.modulo, a.marcar)
    for f in faltas:
        print(f)
    if a.sugerir and faltas:
        sugerir(faltas, cargar())
    n = len(cargar().get("enganche", []))
    print(f"Obsidian: {len(faltas)} problemas ({n} enganches registrados).")
    sys.exit(1 if faltas else 0)


if __name__ == "__main__":
    main()

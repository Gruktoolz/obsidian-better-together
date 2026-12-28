#!/usr/bin/env python3
"""Dónde duelen los enganches: cuántos tiene cada archivo de Obsidian y cuánto lo cambia upstream (obsidian/medidas/enganches.md).

  python3 obsidian/enganches_resumen.py

Riesgo = enganches × commits de upstream que tocaron ese archivo desde nuestra base. Los de más riesgo son los que primero conviene
quitar (mover a un archivo propio, o a un registro de `obsidian-hooks`: páginas, HUD, textos, ajustes) o proponer a Obsidian como punto
de extensión. Los que no tocan nada de upstream no cuestan nada aunque sean muchos.
"""
import subprocess
import tomllib
from collections import Counter, defaultdict
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def git(*a):
    return subprocess.run(["git", *a], cwd=ROOT, capture_output=True, text=True).stdout


def main():
    with open(ROOT / "obsidian/manifiesto.toml", "rb") as f:
        m = tomllib.load(f)
    base = git("merge-base", "HEAD", "origin/main").strip()
    propios = {p for d in m["modulo"].values() for p in d.get("propios", [])}
    por_archivo = Counter(h["archivo"] for h in m["enganche"] if h["archivo"] not in propios)
    modulos = defaultdict(set)
    for h in m["enganche"]:
        modulos[h["archivo"]].add(h["modulo"])
    filas = []
    for archivo, n in por_archivo.items():
        churn = len(git("log", "--oneline", f"{base}..origin/main", "--", archivo).split("\n")) - 1 if base else 0
        filas.append((n * churn, n, churn, archivo, sorted(modulos[archivo])))
    filas.sort(reverse=True)
    total = sum(por_archivo.values())
    L = [f"# Enganches y riesgo ({date.today():%Y-%m-%d})",
         f"{total} enganches en {len(por_archivo)} archivos de Obsidian · base {base[:10]} · {len(git('rev-list', f'{base}..origin/main').split())} commits de upstream.",
         "", "Riesgo = enganches × commits de upstream sobre el archivo. Los de arriba son los que primero conviene quitar o proponer a Obsidian.", "",
         "| riesgo | enganches | upstream | archivo | módulos |", "|---:|---:|---:|---|---|"]
    for riesgo, n, churn, archivo, mods in filas[:25]:
        L.append(f"| {riesgo} | {n} | {churn} | `{archivo}` | {', '.join(mods)} |")
    sin = [a for _, n, c, a, _ in filas if c == 0]
    L += ["", f"Sin ningún cambio de upstream: {len(sin)} archivos (no cuestan nada hoy).", "",
          "## Qué cabe en `obsidian-hooks` (registros que Obsidian ya ofrece)",
          "- `lang`: ficheros de texto propios (claves nuevas; en una clave que ya tiene Obsidian gana la de Obsidian, así que no sirve para *sustituir* textos).",
          "- `pages`: páginas nuevas de ajustes y filas en Extras sin tocar archivos del motor. Sirve para páginas que se *añaden*; no para *reordenar* el menú (lo que hace `menu-semantico`).",
          "- `hud`: dibujar en las esquinas del HUD sin enganche (cabría un indicador, no los controles táctiles, que dibujan por todo el lienzo).",
          "- `Hooks::started / frame / tick / activity`: arranque y bucle sin editar `window_handler.rs`: candidato para `precarga`, `entrada-fluida` y `obsidian_refresco`.",
          "- No caben: reorden del menú, entrada táctil, controles de perfiles, chat sobre el teclado, gráficos del teléfono (cambian el comportamiento del motor).",
          ]
    (ROOT / "obsidian/medidas").mkdir(exist_ok=True)
    (ROOT / "obsidian/medidas/enganches.md").write_text("\n".join(L) + "\n", encoding="utf-8")
    print("\n".join(L[:14]))


if __name__ == "__main__":
    main()

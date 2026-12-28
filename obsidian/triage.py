#!/usr/bin/env python3
"""Resume los errores de compilación por módulo de Obsidian (o «Obsidian» si el archivo no es nuestro).

  tools/android.sh check 2>&1 | python3 obsidian/triage.py
  cargo test -p obsidian-client-input --lib 2>&1 | python3 obsidian/triage.py
  android-launcher/gradlew --project-dir android-launcher assembleDebug 2>&1 | python3 obsidian/triage.py

Lee la salida de cargo (`error[E0432]: ... --> ruta:línea:col`) y de Kotlin (`e: file:///ruta:línea:col mensaje`). Agrupa por
módulo del manifiesto y dice qué ficha abrir. Tras una fusión, un error en un archivo de Obsidian casi siempre es un enganche
que usa una firma que upstream cambió: el módulo que aparece junto a la línea es el que hay que adaptar.
"""
import re
import sys
import tomllib
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAX_POR_GRUPO = 6


def mapa_modulos():
    with open(ROOT / "obsidian" / "manifiesto.toml", "rb") as f:
        m = tomllib.load(f)
    out = defaultdict(set)
    for nombre, d in m["modulo"].items():
        for p in d.get("propios", []):
            out[p].add(nombre)
    for h in m.get("enganche", []):
        out[h["archivo"]].add(h["modulo"])
    return out


def modulo_de(ruta, mapa):
    ruta = ruta.replace(str(ROOT) + "/", "")
    return sorted(mapa.get(ruta, [])), ruta


def main():
    mapa = mapa_modulos()
    grupos = defaultdict(list)
    pendiente = None
    total = 0
    for l in sys.stdin:
        l = l.rstrip()
        m = re.match(r"^(error(?:\[\w+\])?): (.*)", l)
        if m:
            pendiente = m.group(2)[:140]
            continue
        m = re.match(r"^\s*--> (.+?):(\d+):\d+", l)
        if m and pendiente:
            mods, ruta = modulo_de(m.group(1), mapa)
            grupos[", ".join(mods) or "Obsidian (no es nuestro)"].append(f"{ruta}:{m.group(2)}  {pendiente}")
            pendiente = None
            total += 1
            continue
        m = re.match(r"^e: (?:file://)?(.+?):(\d+):\d+:? (.*)", l)
        if m:
            mods, ruta = modulo_de(m.group(1), mapa)
            grupos[", ".join(mods) or "Obsidian (no es nuestro)"].append(f"{ruta}:{m.group(2)}  {m.group(3)[:140]}")
            total += 1
    if not total:
        print("Sin errores de compilación en la entrada.")
        return
    print(f"{total} errores en {len(grupos)} grupos:")
    for g, items in sorted(grupos.items(), key=lambda kv: -len(kv[1])):
        ficha = "" if g.startswith("Obsidian") else f"   → obsidian/modulos/{g.split(', ')[0]}.md"
        print(f"\n[{g}] {len(items)}{ficha}")
        for i in items[:MAX_POR_GRUPO]:
            print("  ", i)
        if len(items) > MAX_POR_GRUPO:
            print(f"   … y {len(items) - MAX_POR_GRUPO} más")
    sys.exit(1)


if __name__ == "__main__":
    main()

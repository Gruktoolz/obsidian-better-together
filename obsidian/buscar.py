#!/usr/bin/env python3
"""Buscador local del índice de Obsidian: python3 obsidian/buscar.py <palabra> [...]

Devuelve solo los módulos cuyo nombre, palabras clave, archivos o enganches contienen todas las
palabras, con sus rutas y su ficha. Sin red ni base de datos: lee INDEX.md y las fichas."""
import pathlib, sys, unicodedata

ROOT = pathlib.Path(__file__).resolve().parent

def norm(text):
    return unicodedata.normalize("NFKD", text.lower()).encode("ascii", "ignore").decode()

def main():
    words = [norm(w) for w in sys.argv[1:]]
    if not words:
        print(__doc__)
        return 1
    found = 0
    for line in (ROOT / "INDEX.md").read_text(encoding="utf-8").splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) != 5 or cells[0] in ("Módulo", "---"):
            continue
        name = cells[0]
        card = ROOT / "modulos" / f"{name}.md"
        haystack = norm(line + (card.read_text(encoding="utf-8") if card.exists() else ""))
        if all(w in haystack for w in words):
            found += 1
            print(f"{name}\n  archivos:   {cells[2]}\n  enganches:  {cells[3]}\n  ficha:      obsidian/modulos/{name}.md")
    if not found:
        print("Sin resultados en el índice. Busca en código solo como último recurso.")
    return 0

if __name__ == "__main__":
    sys.exit(main())

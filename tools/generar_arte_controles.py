#!/usr/bin/env python3
"""Obsidian (controles-perfiles): copia el arte del prototipo a la APK y genera la lista que el juego embebe.

Entrada: controles-prototipo/app/src/main/assets/{hud,iconos,items,ui}. Salida:
  crates/obsidian-client-render/assets/android-ui/controles-v1/<carpeta>/<nombre>.png  (+ placa.png y placa_pressed.png)
  crates/obsidian-client-render/src/obsidian_controles_arte_lista.rs                    (include_bytes! de cada uno)
Los nombres de sprite en el juego son `obsidian/controles/<nombre>` (sin carpeta, como en el prototipo).
Se vuelve a ejecutar cuando cambia el arte del prototipo; no toca nada fuera de esas rutas."""
import collections, pathlib, shutil
from PIL import Image

RAIZ = pathlib.Path(__file__).resolve().parent.parent
ORIGEN = RAIZ / "controles-prototipo/app/src/main/assets"
DESTINO = RAIZ / "crates/obsidian-client-render/assets/android-ui/controles-v1"
LISTA = RAIZ / "crates/obsidian-client-render/src/obsidian_controles_arte_lista.rs"
CARPETAS = ["hud", "iconos", "items", "ui"]
# Hojas grandes del prototipo que el juego no usa (el HUD las trae ya recortadas).
OMITIR = {"spritesheet", "spritesheet2", "touchgui", "touchgui2", "realms_art_icon", "gui"}

def placa(pulsada: bool) -> Image.Image:
    """La placa vacía del HUD: el valor más repetido de cada píxel entre las fichas 22x22 (igual que Sprites.kt)."""
    fichas = []
    for f in sorted((ORIGEN / "hud").glob("*.png")):
        if f.stem.endswith("_pressed") != pulsada:
            continue
        im = Image.open(f).convert("RGBA")
        if im.size == (22, 22):
            fichas.append(im)
    out = Image.new("RGBA", (22, 22))
    px = [list(f.getdata()) for f in fichas]
    for i in range(22 * 22):
        out.putpixel((i % 22, i // 22), collections.Counter(p[i] for p in px).most_common(1)[0][0])
    cara = collections.Counter(p[y * 22 + x] for p in px for y in range(4, 18) for x in range(4, 18)).most_common(1)[0][0]
    for y in range(5, 17):
        for x in range(5, 17):
            out.putpixel((x, y), cara)
    return out

def main():
    if DESTINO.exists():
        shutil.rmtree(DESTINO)
    nombres = {}
    for carpeta in CARPETAS:
        for f in sorted((ORIGEN / carpeta).glob("*.png")):
            if f.stem in OMITIR or f.stem in nombres:
                continue
            nombres[f.stem] = f"{carpeta}/{f.name}"
            (DESTINO / carpeta).mkdir(parents=True, exist_ok=True)
            shutil.copy(f, DESTINO / carpeta / f.name)
    (DESTINO / "ui").mkdir(parents=True, exist_ok=True)
    placa(False).save(DESTINO / "ui/placa.png")
    placa(True).save(DESTINO / "ui/placa_pressed.png")
    nombres["placa"] = "ui/placa.png"
    nombres["placa_pressed"] = "ui/placa_pressed.png"
    # el gui.png de Bedrock se recorta en las tres fichas del HUD (perspective, chat, pause) como hace el prototipo
    gui = Image.open(ORIGEN / "ui/gui.png").convert("RGBA")
    for n, (sx, sy) in {"perspective": (236, 46), "chat": (200, 82), "pause": (200, 64)}.items():
        gui.crop((sx, sy, sx + 18, sy + 18)).save(DESTINO / "hud" / f"{n}.png")
        nombres[n] = f"hud/{n}.png"
    lineas = ["// Generado por tools/generar_arte_controles.py: no editar a mano.",
              "pub const ARTE: &[(&str, &[u8])] = &["]
    for n in sorted(nombres):
        lineas.append(f'    ("{n}", include_bytes!("../assets/android-ui/controles-v1/{nombres[n]}")),')
    lineas.append("];")
    # nombres de las fichas completas del HUD (ya con su marco): se pintan sin placa debajo
    hud = sorted(n for n, r in nombres.items() if r.startswith("hud/"))
    lineas.append("pub const HUD: &[&str] = &[" + ", ".join(f'"{n}"' for n in hud) + "];")
    LISTA.write_text("\n".join(lineas) + "\n")
    print(len(nombres), "imágenes")

main()

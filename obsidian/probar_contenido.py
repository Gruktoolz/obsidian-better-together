#!/usr/bin/env python3
"""Prueba en un teléfono (build debug) que el contenido del catálogo se instala y el juego lo carga.

Uso:  python3 obsidian/probar_contenido.py -s SERIAL [--ids all | id1 id2 ...] [--espera 45]
Hace: instala por id con el launcher (storage/DebugRegistry.kt) y los activa, arranca el juego directo
en "Mundo nuevo" y resume el registro: cuántos mods cargó, avisos del juego, ANR, caídas.
Salida 1 si algo falla. Módulo: contenido-catalogo.
"""
import argparse, re, subprocess, sys, time

PAQ = "dev.obsidian.android.debug"


def adb(s, *a, entrada=None):
    return subprocess.run(["adb", "-s", s, *a], capture_output=True, input=entrada, text=entrada is None and None or None).stdout


def run(s, *a):
    return subprocess.run(["adb", "-s", s, *a], capture_output=True, text=True).stdout


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-s", required=True)
    ap.add_argument("--ids", nargs="*", default=["all"])
    ap.add_argument("--espera", type=int, default=45)
    a = ap.parse_args()
    s, fallos = a.s, []
    run(s, "shell", "am", "force-stop", PAQ)
    run(s, "logcat", "-c")
    run(s, "shell", "am", "start", "-n", f"{PAQ}/dev.obsidianreborn.android.MainActivity",
        "--es", "obsidian_install", ",".join(a.ids), "--ez", "obsidian_enable", "true")
    for _ in range(90):
        time.sleep(2)
        log = run(s, "logcat", "-d", "-s", "ObsidianDebug")
        if "DONE" in log:
            break
    for l in log.splitlines():
        if " E ObsidianDebug" in l or "FAIL" in l:
            fallos.append(l.split("ObsidianDebug: ")[-1])
    print(f"instalación: {log.count(' OK ')} bien, {len(fallos)} mal")
    run(s, "shell", "am", "force-stop", PAQ)
    time.sleep(1)
    subprocess.run(["adb", "-s", s, "shell", f"run-as {PAQ} sh -c 'cat > files/game/launch.json'"],
                   input='["--world","Mundo nuevo"]', text=True)
    run(s, "logcat", "-c")
    run(s, "shell", "am", "start", "-n", f"{PAQ}/dev.obsidianreborn.android.ObsidianNativeActivity")
    time.sleep(a.espera)
    vivo = bool(run(s, "shell", "pidof", f"{PAQ}:game").strip())
    juego = run(s, "shell", f"run-as {PAQ} sh -c 'cat files/game/logs/latest.log'")
    mods = re.findall(r"content from (\d+) mod", juego)
    print(f"juego vivo: {vivo}; mods con contenido cargados: {mods[-1] if mods else 'ninguno'}")
    for l in juego.splitlines():
        if re.search(r"\[CHAT\]|panick|ERROR|WARN\]: shader pack|refused", l) and "Narrator" not in l:
            print("  ", l[:200])
    if "ANR in" in run(s, "logcat", "-d"):
        fallos.append("ANR durante la prueba")
    if not vivo:
        fallos.append("el juego murió")
    for f in fallos:
        print("FALLA:", f)
    sys.exit(1 if fallos else 0)


if __name__ == "__main__":
    main()

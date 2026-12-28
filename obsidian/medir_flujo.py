#!/usr/bin/env python3
"""Recorre en el dispositivo el flujo menú -> Un jugador -> primer mundo -> Jugar y resume la estabilidad.

Uso (desde la raíz del repo):
  python3 obsidian/medir_flujo.py                  # un recorrido en frío
  python3 obsidian/medir_flujo.py -n 3             # tres recorridos
  python3 obsidian/medir_flujo.py -s SERIAL        # elige dispositivo
  python3 obsidian/medir_flujo.py --pantallas      # guarda una captura por paso en el scratchpad

Informa por recorrido: segundos de cada paso, cada parada del hilo principal (`Obsidian: main thread
stalled`, de `crates/obsidian-client/src/obsidian_stall.rs`, >250 ms) con la última fase conocida, ANR,
cierres del proceso, y si el juego salió por su cuenta (`finish` de la actividad). exit 1 si hay ANR,
cierre, o una parada >1000 ms. Los toques usan fracciones de la pantalla (1340x800 de la SM-X110).
Módulo: estabilidad. Línea de medición de arranque: obsidian/medir_arranque.py.
"""
import argparse
import re
import subprocess
import sys
import tempfile
import time
from pathlib import Path

PAQUETE = "dev.obsidian.android.debug"
ACTIVIDAD = f"{PAQUETE}/dev.obsidianreborn.android.ObsidianNativeActivity"
# Fracciones (x, y) de cada botón sobre 1340x800.
TOQUES = {"un_jugador": (0.4985, 0.465), "primer_mundo": (0.4985, 0.25), "jugar": (0.321, 0.841)}
PARADA_GRAVE_MS = 1000


def adb(serie, *args, timeout=60, binario=False):
    cmd = ["adb"] + (["-s", serie] if serie else []) + list(args)
    r = subprocess.run(cmd, capture_output=True, timeout=timeout)
    return r.stdout if binario else r.stdout.decode(errors="replace")


def dispositivo(serie):
    if serie:
        return serie
    d = [l.split()[0] for l in adb(None, "devices").splitlines()[1:] if l.endswith("device")]
    if len(d) != 1:
        sys.exit(f"Hay {len(d)} dispositivos; elige uno con -s ({', '.join(d)})")
    return d[0]


def tamano(serie):
    m = re.search(r"(\d+)x(\d+)", adb(serie, "shell", "wm", "size"))
    w, h = int(m.group(1)), int(m.group(2))
    return (max(w, h), min(w, h))  # el juego va en horizontal


def tocar(serie, medida, nombre):
    x, y = TOQUES[nombre]
    adb(serie, "shell", "input", "tap", str(int(x * medida[0])), str(int(y * medida[1])))


def teclado_visible(serie):
    return "mInputShown=true" in adb(serie, "shell", "dumpsys", "input_method")


def esperar_texto(serie, patron, limite):
    """Segundos hasta que el log del juego contiene `patron` (None si no llega)."""
    t0 = time.time()
    while time.time() - t0 < limite:
        if re.search(patron, adb(serie, "logcat", "-d", "-v", "time")):
            return round(time.time() - t0, 1)
        time.sleep(0.5)
    return None


def un_recorrido(serie, medida, capturas, carpeta, n):
    adb(serie, "shell", "am", "force-stop", PAQUETE)
    time.sleep(2)
    adb(serie, "logcat", "-b", "all", "-c")
    pasos = {}
    t0 = time.time()
    adb(serie, "shell", "am", "start", "-n", ACTIVIDAD)
    pasos["menu_principal"] = esperar_texto(serie, r"first frame after", 60)
    time.sleep(1)

    def captura(nombre):
        if capturas:
            (carpeta / f"{n}-{nombre}.png").write_bytes(adb(serie, "exec-out", "screencap", "-p", binario=True))

    captura("menu")
    tocar(serie, medida, "un_jugador")
    pasos["seleccion_mundos"] = esperar_texto(serie, r"worldgen data loaded", 20)
    # El teclado del sistema puede abrirse solo sobre la lista: se cuenta y se espera a que se oculte.
    visible = teclado_visible(serie)
    pasos["teclado_auto"] = visible
    for _ in range(20):
        if not teclado_visible(serie):
            break
        time.sleep(0.5)
    time.sleep(1)
    captura("seleccion")
    tocar(serie, medida, "primer_mundo")
    time.sleep(0.5)
    tocar(serie, medida, "jugar")
    pasos["entra_al_mundo"] = esperar_texto(serie, r"joined the game", 45)
    time.sleep(4)
    captura("mundo")
    texto = adb(serie, "logcat", "-d", "-v", "time")
    eventos = adb(serie, "logcat", "-b", "events", "-d", "-v", "time")
    res = {"pasos": pasos, "total": round(time.time() - t0, 1)}
    res["paradas"] = [
        (m.group(1), int(m.group(2)), m.group(3))
        for m in re.finditer(r"(\d\d:\d\d:\d\d\.\d+).*Obsidian: main thread resumed after (\d+) ms \(now at ([^)]*)\)", texto)
    ]
    res["anr"] = bool(re.search(r"ANR in .*obsidianreborn|Input dispatching timed out", texto))
    res["cierre_propio"] = bool(re.search(r"wm_finish_activity.*ObsidianNativeActivity,app-request", eventos))
    res["proceso_muerto"] = bool(re.search(r"am_proc_died.*obsidianreborn.*:game", eventos))
    res["pack_sin_programas"] = bool(re.search(r"shader pack [^\n]* 0 programs", texto))
    res["pack_error_grupos"] = len(re.findall(r"TooManyGroups \{ actual: (\d+), max: (\d+)", texto))
    return res


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-s", "--serie")
    ap.add_argument("-n", type=int, default=1)
    ap.add_argument("--pantallas", action="store_true")
    a = ap.parse_args()
    serie = dispositivo(a.serie)
    medida = tamano(serie)
    carpeta = Path(tempfile.gettempdir())
    malo = False
    for n in range(1, a.n + 1):
        r = un_recorrido(serie, medida, a.pantallas, carpeta, n)
        print(f"== recorrido {n}: {r['total']} s")
        for k, v in r["pasos"].items():
            print(f"  {k:<18}{v if v is not None else 'NO LLEGÓ'}")
        graves = [p for p in r["paradas"] if p[1] >= PARADA_GRAVE_MS]
        print(f"  paradas del hilo principal: {len(r['paradas'])} (>= {PARADA_GRAVE_MS} ms: {len(graves)})")
        for hora, ms, fase in sorted(r["paradas"], key=lambda p: -p[1])[:6]:
            print(f"    {hora}  {ms:>5} ms  tras «{fase}»")
        print(f"  ANR: {'SÍ' if r['anr'] else 'no'} | cierre propio: {'SÍ' if r['cierre_propio'] else 'no'}"
              f" | proceso muerto: {'SÍ' if r['proceso_muerto'] else 'no'}")
        if r["pack_error_grupos"]:
            print(f"  AVISO: el pack de shaders falló {r['pack_error_grupos']} veces por TooManyGroups; "
                  f"programas: {'0' if r['pack_sin_programas'] else 'algunos'}")
        if a.pantallas:
            print(f"  capturas en {carpeta}/{n}-*.png")
        if r["anr"] or r["proceso_muerto"] or graves or r["pasos"].get("entra_al_mundo") is None:
            malo = True
    sys.exit(1 if malo else 0)


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Mide el arranque en frío del juego en un dispositivo Android y lo compara con una línea base.

Uso (desde la raíz del repo):
  python3 obsidian/medir_arranque.py                      # 1 arranque en frío, tabla de fases
  python3 obsidian/medir_arranque.py -n 3                 # mediana de 3 arranques
  python3 obsidian/medir_arranque.py --apk <ruta.apk>     # instala antes de medir
  python3 obsidian/medir_arranque.py --guardar nombre     # guarda el resultado como línea base
  python3 obsidian/medir_arranque.py --comparar nombre    # compara con la línea base (exit 1 si empeora >10 %)
  python3 obsidian/medir_arranque.py -s SERIAL            # elige dispositivo (por defecto el único conectado)
  python3 obsidian/medir_arranque.py --log                # además imprime las líneas del juego (sin ruido del sistema)

"Frío" = `am force-stop` + log vacío + lanzamiento por LaunchActivity (el camino del icono) (sin root no se
puede vaciar la caché de páginas del sistema). Las fases salen de las líneas `Obsidian:` del propio juego.
Líneas base en obsidian/medidas/<nombre>.json. Módulo: arranque-rapido.
"""
import argparse
import json
import re
import statistics
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MEDIDAS = ROOT / "obsidian" / "medidas"
PAQUETE = "dev.obsidian.android.debug"
# Camino real del icono: LaunchActivity (sin interfaz) abre el juego en el proceso :game.
ACTIVIDAD = f"{PAQUETE}/dev.obsidianreborn.android.LaunchActivity"

# (clave, regex con un grupo = milisegundos o valor). Orden = orden de aparición en pantalla.
FASES = [
    ("ui_listo", r"UI bundle ready after (\d+) ms"),
    ("nucleo_listo", r"core-ready after (\d+) ms"),
    ("recursos_listos", r"rest-ready after (\d+) ms"),
    ("pantalla_titulo", r"loading the title artwork after (\d+) ms"),
    ("pantalla_carga", r"loading screen shown after (\d+) ms"),
    ("renderer_mundo", r"world renderer ready after (\d+) ms"),
    ("traspaso_total", r"startup handoff (\d+) ms"),
    ("traspaso_renderer", r"startup handoff \d+ ms \(renderer (\d+) ms"),
    ("primer_frame_tras_traspaso", r"first frame after (\d+) ms"),
]
LIMITE_EMPEORA = 1.10


def adb(serie, *args, timeout=60):
    cmd = ["adb"] + (["-s", serie] if serie else []) + list(args)
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout).stdout


def dispositivo(serie):
    if serie:
        return serie
    lineas = [l.split()[0] for l in adb(None, "devices").splitlines()[1:] if l.endswith("device")]
    if len(lineas) != 1:
        sys.exit(f"Hay {len(lineas)} dispositivos; elige uno con -s ({', '.join(lineas)})")
    return lineas[0]


def marca_ms(linea):
    m = re.match(r"\d\d-\d\d (\d\d):(\d\d):(\d\d)\.(\d+)", linea)
    h, mi, s, ms = (int(x) for x in m.groups()) if m else (0, 0, 0, 0)
    return ((h * 60 + mi) * 60 + s) * 1000 + ms


def primera_marca(texto, patron):
    """Marca (ms del día) de la primera línea del log que casa con `patron`, o None."""
    for l in texto.splitlines():
        if re.search(patron, l):
            return marca_ms(l)
    return None


def analizar(texto):
    """Log completo (logcat -v time) -> fases en ms. Pura: no toca el teléfono."""
    juego = [l for l in texto.splitlines() if "RustStdoutStderr" in l or "ANR in" in l
             or "Input dispatching timed out" in l or "FATAL EXCEPTION" in l]
    limpio = [re.sub(r"^(.{18}).*RustStdoutStderr\( *\d+\): ", r"\1 ", l) for l in juego]
    res = {}
    for clave, patron in FASES:
        for l in limpio:
            m = re.search(patron, l)
            if m:
                res[clave] = int(m.group(1))
                break
    ini = next((marca_ms(l) for l in juego if "Obsidian 0.1.0" in l), None)
    fin_f = next((marca_ms(l) for l in juego if "first frame after" in l), None)
    if ini is not None and fin_f is not None:
        res["hasta_primer_frame"] = fin_f - ini
    # Desde el inicio del proceso principal (el toque en el icono). shortcut: no cruza la medianoche.
    p = re.escape(PAQUETE)
    toque = primera_marca(texto, rf"Start proc \d+:{p}/")
    for clave, patron in [("proceso_game", rf"Start proc \d+:{p}:game"),
                          ("ventana_android", rf"Displayed {p}/"),
                          ("toque_a_pantalla_carga", r"loading screen shown after"),
                          ("toque_a_titulo", r"first frame after \d+ ms")]:
        m = primera_marca(texto, patron)
        if toque is not None and m is not None:
            res[clave] = m - toque
    hits = misses = compila = 0
    for l in limpio:
        m = re.search(r"reuse stats key \d+ us, make (\d+) us, hits (\d+), misses (\d+)", l)
        if m:
            compila += int(m.group(1)) // 1000
            hits += int(m.group(2))
            misses += int(m.group(3))
    res.update(pipelines_compilados_ms=compila, reuse_aciertos=hits, reuse_fallos=misses)
    res["anr"] = any("ANR in" in l or "Input dispatching timed out" in l for l in juego)
    res["crash"] = any("FATAL EXCEPTION" in l for l in juego)
    res["_limpio"] = limpio
    return res


def una_medida(serie, espera, mostrar_log):
    adb(serie, "shell", "am", "force-stop", PAQUETE)
    time.sleep(2)
    adb(serie, "logcat", "-c")
    arranque = adb(serie, "shell", "am", "start", "-W", "-n", ACTIVIDAD)
    total = re.search(r"TotalTime: (\d+)", arranque)
    fin = time.time() + espera
    texto = ""
    while time.time() < fin:
        time.sleep(3)
        texto = adb(serie, "logcat", "-d", "-v", "time")
        if "first frame after" in texto:
            time.sleep(2)  # que el log termine de escribirse
            texto = adb(serie, "logcat", "-d", "-v", "time")
            break
    res = analizar(texto)
    limpio = res.pop("_limpio")
    res["am_start_ms"] = int(total.group(1)) if total else None
    if mostrar_log:
        print("\n".join(l[:200] for l in limpio if "Obsidian" in l or "Obsidian" in l))
    return res


def mediana(medidas):
    claves = {k for m in medidas for k, v in m.items() if isinstance(v, int) and not isinstance(v, bool)}
    out = {k: int(statistics.median(m[k] for m in medidas if k in m)) for k in claves}
    out["anr"] = any(m["anr"] for m in medidas)
    out["crash"] = any(m["crash"] for m in medidas)
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-s", "--serie")
    ap.add_argument("-n", type=int, default=1, help="arranques (se usa la mediana)")
    ap.add_argument("--apk")
    ap.add_argument("--guardar")
    ap.add_argument("--comparar")
    ap.add_argument("--espera", type=int, default=60, help="segundos máximos por arranque")
    ap.add_argument("--log", action="store_true")
    a = ap.parse_args()
    serie = dispositivo(a.serie)
    if a.apk:
        print("instalando:", adb(serie, "install", "-r", a.apk, timeout=300).strip().splitlines()[-1])
    medidas = [una_medida(serie, a.espera, a.log) for _ in range(a.n)]
    res = mediana(medidas)
    base = None
    if a.comparar:
        ruta = MEDIDAS / f"{a.comparar}.json"
        base = json.loads(ruta.read_text())["medidas"] if ruta.exists() else None
        if base is None:
            sys.exit(f"No existe la línea base {ruta}")
    print(f"{'fase':<30}{'ms':>8}" + (f"{'base':>8}{'cambio':>9}" if base else ""))
    peor = False
    for k in ["am_start_ms", "proceso_game", "ventana_android", "toque_a_pantalla_carga", "toque_a_titulo",
              *[f[0] for f in FASES], "hasta_primer_frame",
              "pipelines_compilados_ms", "reuse_aciertos", "reuse_fallos"]:
        if k not in res:
            continue
        linea = f"{k:<30}{res[k]:>8}"
        if base and k in base and base[k]:
            d = res[k] / base[k]
            linea += f"{base[k]:>8}{(d - 1) * 100:>+8.0f}%"
            if k in ("hasta_primer_frame", "traspaso_total", "toque_a_titulo") and d > LIMITE_EMPEORA:
                peor = True
        print(linea)
    print(f"ANR: {'SÍ' if res['anr'] else 'no'} | crash: {'SÍ' if res['crash'] else 'no'} | arranques: {a.n}")
    if "hasta_primer_frame" not in res:
        print("AVISO: no llegó al primer frame (¿crash, espera corta o el juego no arrancó?)")
        peor = True
    if a.guardar:
        MEDIDAS.mkdir(exist_ok=True)
        (MEDIDAS / f"{a.guardar}.json").write_text(json.dumps(
            {"dispositivo": adb(serie, "shell", "getprop", "ro.product.model").strip(),
             "fecha": time.strftime("%Y-%m-%d"), "arranques": a.n, "medidas": res}, indent=2) + "\n")
        print(f"guardada en obsidian/medidas/{a.guardar}.json")
    sys.exit(1 if peor or res["anr"] or res["crash"] else 0)


if __name__ == "__main__":
    main()

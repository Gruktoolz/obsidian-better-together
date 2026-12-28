#!/usr/bin/env python3
"""Instala un APK de Obsidian en el teléfono sin perder nada y deja todo en orden (regla 17 de AGENTS.md).

  python3 obsidian/instalar.py                    copia de seguridad → instalar → comprobar datos → Descargas
  python3 obsidian/instalar.py --autotest         además: la autoprueba de controles del juego (entra a un mundo y pulsa cada botón)
  python3 obsidian/instalar.py --en-seco          muestra qué haría (solo lee del teléfono)
  python3 obsidian/instalar.py --restaurar [TAR]  devuelve al teléfono una copia (por defecto la última)
  python3 obsidian/instalar.py -s SERIAL --apk RUTA

Pasos, y por qué existen:
 1. Copia de la carpeta del juego (mundos, opciones, perfiles de controles) en ~/respaldo-obsidian/ — una instalación llegó a dejar
    la app sin datos y no se supo por qué. Se conservan las 10 últimas.
 2. `adb install -r`, y comprobación de que siguen los mundos y los recursos; si faltan, se restauran solos.
 3. En /sdcard/Download: se retira el APK «NUEVO» anterior y se copia el nuevo con versión, fecha y número consecutivo.
 4. (--autotest) `obsidian-controles/autotest` activa la autoprueba de `obsidian_perfiles_prueba.rs`; se lee `Obsidian-autotest:`
    del registro y se resume en OK/FALLA. Necesita el mundo «Mundo nuevo» ya creado.
Sale con 1 si algo falla. Pensado para un teléfono que no se está usando: toca la pantalla solo con --autotest.
"""
import argparse
import re
import subprocess
import sys
import time
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PAQUETE = "dev.obsidian.android.debug"
APK = ROOT / "android-launcher/app/build/outputs/apk/debug/app-debug.apk"
RESPALDOS = Path.home() / "respaldo-obsidian"
DATOS = "files/game/saves files/game/options.txt files/game/obsidian-controles"
# Toques del recorrido hasta un mundo, como fracción de la pantalla (medidos en el POCO, 2712x1220).
TOQUES = [("Jugar", 0.855, 0.821, 14), ("Un jugador", 0.5015, 0.489, 4), ("el mundo", 0.2843, 0.284, 1), ("Jugar el mundo", 0.3543, 0.830, 50)]


def adb(serie, *args, binario=False, timeout=120):
    r = subprocess.run(["adb", "-s", serie, *args], capture_output=True, timeout=timeout)
    return r.stdout if binario else r.stdout.decode(errors="replace")


def runas(serie, cmd, **kw):
    return adb(serie, "shell", f"run-as {PAQUETE} sh -c '{cmd}'", **kw)


def dispositivo(serie):
    if serie:
        return serie
    d = [l.split()[0] for l in subprocess.run(["adb", "devices"], capture_output=True, text=True).stdout.splitlines()[1:] if l.endswith("device")]
    if len(d) != 1:
        sys.exit(f"Hay {len(d)} dispositivos: elige con -s SERIAL.")
    return d[0]


def version():
    m = re.search(r'versionName\s*=\s*"([^"]+)"', (ROOT / "android-launcher/app/build.gradle.kts").read_text(encoding="utf-8"))
    return m.group(1) if m else "0"


def siguiente_nombre(serie):
    previos = adb(serie, "shell", "ls /sdcard/Download").split()
    n = max([int(m.group(1)) for f in previos if (m := re.search(r"NUEVO-controles-v(\d+)\.apk$", f))] or [0]) + 1
    return f"Obsidian-{version()}-{datetime.now():%Y%m%d}-NUEVO-controles-v{n}.apk", [f for f in previos if re.search(r"NUEVO-controles-v\d+\.apk$", f)]


def respaldar(serie):
    RESPALDOS.mkdir(exist_ok=True)
    destino = RESPALDOS / f"juego-{datetime.now():%Y%m%d-%H%M%S}.tar"
    destino.write_bytes(adb(serie, "exec-out", f"run-as {PAQUETE} tar cf - {DATOS} 2>/dev/null", binario=True))
    if destino.stat().st_size < 2048:
        destino.unlink()
        return None
    for viejo in sorted(RESPALDOS.glob("juego-*.tar"))[:-10]:
        viejo.unlink()
    return destino


def datos_presentes(serie):
    ls = lambda p: runas(serie, f"ls {p} 2>&1")
    return {"mundos": "No such" not in ls("files/game/saves") and "denied" not in ls("files/game/saves"),
            "recursos": "resources" in ls("files/game/versions/26.3")}


def restaurar(serie, tar=None):
    tar = Path(tar) if tar else (sorted(RESPALDOS.glob("juego-*.tar")) or [None])[-1]
    if not tar or not tar.exists():
        sys.exit("No hay copia que restaurar.")
    adb(serie, "push", str(tar), "/data/local/tmp/respaldo.tar")
    adb(serie, "shell", f"run-as {PAQUETE} sh -c 'cp /data/local/tmp/respaldo.tar files/respaldo.tar && tar xf files/respaldo.tar && rm files/respaldo.tar'")
    print(f"Restaurado desde {tar.name}.")


def pixel(serie, fx, fy):
    """Color RGB de un punto de la pantalla, leído de la captura cruda (sin Pillow): 16 bytes de cabecera (ancho, alto, formato, espacio de color) y píxeles RGBA."""
    raw = adb(serie, "exec-out", "screencap", binario=True)
    ancho, alto = int.from_bytes(raw[0:4], "little"), int.from_bytes(raw[4:8], "little")
    i = 16 + (int(fy * alto) * ancho + int(fx * ancho)) * 4
    return tuple(raw[i:i + 3]) if len(raw) > i + 3 else (0, 0, 0)


def esperar_gris(serie, fx, fy, segundos):
    """Espera a que en ese punto haya el gris de un botón del juego (el menú principal): R≈G≈B entre 90 y 190."""
    fin = time.time() + segundos
    while time.time() < fin:
        c = pixel(serie, fx, fy)
        if abs(c[0] - c[1]) < 14 and abs(c[1] - c[2]) < 14 and 90 < c[0] < 190:
            return True
        time.sleep(1)
    return False


def autotest(serie):
    tam = re.search(r"(\d+)x(\d+)", adb(serie, "shell", "wm size"))
    w, h = (int(tam.group(1)), int(tam.group(2))) if tam else (2712, 1220)
    w, h = max(w, h), min(w, h)
    runas(serie, "mkdir -p files/game/obsidian-controles && rm -f files/game/obsidian-controles/autotest.hecho && touch files/game/obsidian-controles/autotest")
    adb(serie, "shell", f"am force-stop {PAQUETE}")
    adb(serie, "logcat", "-c")
    adb(serie, "shell", f"monkey -p {PAQUETE} 1")
    time.sleep(8)
    toca = lambda fx, fy: adb(serie, "shell", f"input tap {int(fx * w)} {int(fy * h)}")
    # El juego precargado tarda en estar listo (más tras instalar): se toca Jugar y se espera a ver el menú del juego, no un tiempo fijo.
    visto = False
    for _ in range(4):
        toca(*TOQUES[0][1:3])
        if esperar_gris(serie, TOQUES[1][1], TOQUES[1][2], 40):
            visto = True
            break
    if not visto:
        print("El menú del juego no apareció.")
        return False
    for nombre, fx, fy, espera in TOQUES[1:]:
        toca(fx, fy)
        time.sleep(espera)
    fin = time.time() + 120
    log = ""
    while time.time() < fin:
        log = adb(serie, "logcat", "-d")
        if "Obsidian-autotest: termina" in log:
            break
        time.sleep(5)
    lineas = [l.split("Obsidian-autotest:", 1)[1].strip() for l in log.splitlines() if "Obsidian-autotest:" in l]
    ok = [l for l in lineas if ": OK" in l]
    mal = [l for l in lineas if "FALLA" in l]
    print(f"Autoprueba: {len(ok)} OK · {len(mal)} FALLA" + ("" if any("termina" in l for l in lineas) else " · NO TERMINÓ (¿no está el mundo «Mundo nuevo»?)"))
    for l in mal:
        print("   ", l[:160])
    return not mal and any("termina" in l for l in lineas)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-s", "--serie")
    ap.add_argument("--apk", default=str(APK))
    ap.add_argument("--autotest", action="store_true")
    ap.add_argument("--en-seco", action="store_true")
    ap.add_argument("--solo-autotest", action="store_true", help="no instala: solo corre la autoprueba con lo que hay")
    ap.add_argument("--restaurar", nargs="?", const="")
    a = ap.parse_args()
    serie = dispositivo(a.serie)
    if a.restaurar is not None:
        return restaurar(serie, a.restaurar or None)
    if a.solo_autotest:
        sys.exit(0 if autotest(serie) else 1)
    apk = Path(a.apk)
    if not apk.exists():
        sys.exit(f"No hay APK en {apk}: compila primero (tools/android.sh build).")
    nombre, viejos = siguiente_nombre(serie)
    print(f"Dispositivo {serie} · APK {apk.name} ({apk.stat().st_size // 2**20} MB, {datetime.fromtimestamp(apk.stat().st_mtime):%H:%M}) → {nombre}")
    if a.en_seco:
        print("En seco. Haría: copia de seguridad →", "install -r → comprobar mundos y recursos → retirar", viejos or "ningún APK anterior", "→ copiar a Descargas",
              "→ autoprueba" if a.autotest else "")
        print("Datos ahora:", datos_presentes(serie))
        return
    antes = datos_presentes(serie)
    copia = respaldar(serie) if antes["mundos"] or antes["recursos"] else None
    print("Copia de seguridad:", copia.name if copia else "no había datos que copiar")
    r = adb(serie, "install", "-r", str(apk))
    if "Success" not in r:
        sys.exit("Falló la instalación: " + r.strip()[-300:])
    despues = datos_presentes(serie)
    perdido = [k for k, v in antes.items() if v and not despues[k]]
    if perdido:
        print("¡Se perdieron datos al instalar:", ", ".join(perdido), "! Restaurando la copia…")
        if copia:
            restaurar(serie, copia)
        else:
            print("No había copia: los recursos se reinstalan desde el launcher («Descargar recursos»).")
    for v in viejos:
        adb(serie, "shell", f"rm /sdcard/Download/{v}")
    adb(serie, "push", str(apk), f"/sdcard/Download/{nombre}")
    en_dl = nombre in adb(serie, "shell", "ls /sdcard/Download")
    print("Instalado ✔ · Descargas:", "✔ " + nombre if en_dl else "✘ no se copió")
    ok = en_dl and not perdido
    if a.autotest:
        ok = autotest(serie) and ok
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()

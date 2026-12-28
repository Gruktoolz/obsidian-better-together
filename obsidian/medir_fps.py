#!/usr/bin/env python3
"""Mide los FPS en partida, con el mundo ya cargado y asentado, en un dispositivo Android (build debug).

Uso (desde la raíz del repo):
  python3 obsidian/medir_fps.py                       # mide con los ajustes actuales del juego
  python3 obsidian/medir_fps.py --guardar ultra-base  # guarda la medida como línea base
  python3 obsidian/medir_fps.py --comparar ultra-base # compara (exit 1 si p50/1% empeoran >10 %)
  python3 obsidian/medir_fps.py --ajustes renderDistance=16   # cambia ajustes del juego solo para esta medida
  python3 obsidian/medir_fps.py -s SERIAL --mundo "Mundo nuevo"

Qué hace: arranca el juego directo en el mundo (`--world`, con el canal de control TCP del juego:
crates/obsidian-client/src/control.rs, `--control-socket <...>.json`), espera a que el mundo se asiente
(ventanas de 4 s con p95 < 40 ms dos veces seguidas; los chunks se han cargado), y mide dos escenas:
  1. QUIETO: 15 s sin moverse.
  2. VUELO: `fly` a 14 bloques/s sobre el terreno, 30 s (carga chunks nuevos: caso exigente).
Informa FPS medio, p50/p95/p99 del tiempo de fotograma, % de fotogramas dentro de 60 FPS, CPU y GPU, y las
pasadas de GPU más caras. Reglas: no se afirma una mejora de FPS sin esta tabla; la escena inicial del mundo
(sin chunks) no cuenta. Módulo: rendimiento-ultra.
"""
import argparse
import json
import socket
import statistics
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MEDIDAS = ROOT / "obsidian" / "medidas"
PAQUETE = "dev.obsidian.android.debug"
ACTIVIDAD = f"{PAQUETE}/dev.obsidianreborn.android.ObsidianNativeActivity"
JUEGO = "files/game"
FRAME_60_MS = 1000 / 60 * 1.05  # 5 % de margen sobre 16,67 ms
LIMITE_EMPEORA = 1.10


def adb(serie, *args, entrada=None, timeout=60):
    cmd = ["adb"] + (["-s", serie] if serie else []) + list(args)
    r = subprocess.run(cmd, input=entrada, capture_output=True, timeout=timeout)
    return r.stdout.decode(errors="replace")


def dentro(serie, comando):
    return adb(serie, "shell", f"run-as {PAQUETE} sh -c '{comando}'")


def temperatura(serie):
    """Máxima temperatura de las zonas térmicas (°C) y estado térmico del sistema."""
    t = adb(serie, "shell", "cat /sys/class/thermal/thermal_zone*/temp 2>/dev/null")
    v = [int(x) for x in t.split() if x.lstrip("-").isdigit()]
    return round(max(v) / (1000 if v and max(v) > 1000 else 1), 1) if v else None


def enfriar(serie, objetivo, limite=240):
    """Espera a que la tablet baje de `objetivo` °C (máx `limite` s): sin esto el estrangulamiento térmico falsea las medidas."""
    t0 = time.time()
    while time.time() - t0 < limite:
        t = temperatura(serie)
        if t is None or t <= objetivo:
            return t
        time.sleep(10)
    return temperatura(serie)


def dispositivo(serie):
    if serie:
        return serie
    d = [l.split()[0] for l in adb(None, "devices").splitlines()[1:] if l.endswith("device")]
    if len(d) != 1:
        sys.exit(f"Hay {len(d)} dispositivos; elige uno con -s ({', '.join(d)})")
    return d[0]


class Control:
    """Canal de control del juego por TCP (adb forward) con su token."""

    def __init__(self, serie, puerto, token):
        adb(serie, "forward", f"tcp:{puerto}", f"tcp:{puerto}")
        self.sock = socket.create_connection(("127.0.0.1", puerto), timeout=30)
        self.f = self.sock.makefile("rw", buffering=1)
        self.f.write(f"auth {token}\n")
        if '"ok":true' not in self.f.readline():
            sys.exit("El juego rechazó el token del canal de control")

    def orden(self, texto, espera=60):
        self.sock.settimeout(espera)
        self.f.write(texto + "\n")
        linea = self.f.readline()
        if not linea:
            sys.exit(f"El juego cerró el canal de control al ejecutar «{texto}» (¿se cerró?)")
        return json.loads(linea)


def percentil(valores, p):
    v = sorted(valores)
    return v[min(len(v) - 1, int(len(v) * p))]


def resumen(d):
    ms = d.get("frame_ms") or []
    if not ms:
        return {}
    fps = 1000 / statistics.mean(ms)
    r = {
        "fps_medio": round(fps, 1),
        "p50_ms": round(percentil(ms, 0.50), 1),
        "p95_ms": round(percentil(ms, 0.95), 1),
        "p99_ms": round(percentil(ms, 0.99), 1),
        "fps_1pct_bajo": round(1000 / percentil(ms, 0.99), 1),
        "pct_dentro_60fps": round(100 * sum(1 for x in ms if x <= FRAME_60_MS) / len(ms)),
        "frames": len(ms),
    }
    for k in ("cpu", "gpu"):
        if k in d:
            r[f"{k}_medio_ms"] = round(d[k]["avg_ms"], 1)
            r[f"{k}_p95_ms"] = round(d[k]["p95_ms"], 1)
    if d.get("gpu_passes"):
        top = sorted(d["gpu_passes"].items(), key=lambda kv: -kv[1])[:6]
        r["gpu_pasadas_ms"] = {k: round(v, 2) for k, v in top}
    return r


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-s", "--serie")
    ap.add_argument("--mundo")
    ap.add_argument("--guardar")
    ap.add_argument("--comparar")
    ap.add_argument("--ajustes", nargs="*", default=[], help="clave=valor de options.txt, solo para esta medida")
    ap.add_argument("--barrido", nargs="*", help='configuraciones en vivo, cada una "orden; orden" (ej. "render-distance 12; lod-distance 24"); mide solo la escena quieta de cada una')
    ap.add_argument("--solo-quieto", action="store_true", help="no mide el vuelo (más rápido)")
    ap.add_argument("--enfriar", type=float, default=0, help="espera a que la temperatura máxima baje de N °C antes de medir")
    ap.add_argument("--pasadas", action="store_true", help="cronometra las pasadas de GPU (cuesta algo de rendimiento)")
    ap.add_argument("--quieto", type=int, default=15)
    ap.add_argument("--vuelo", type=int, default=30)
    a = ap.parse_args()
    serie = dispositivo(a.serie)

    if a.enfriar:
        print(f"temperatura inicial {temperatura(serie)} °C; enfriando a {a.enfriar}...", flush=True)
        enfriar(serie, a.enfriar)
    t_ini = temperatura(serie)
    mundo = a.mundo or dentro(serie, f"ls {JUEGO}/saves").split("\n")[0].strip()
    if not mundo:
        sys.exit("No hay mundos en el dispositivo")
    lanzamiento = dentro(serie, f"cat {JUEGO}/launch.json")
    opciones = dentro(serie, f"cat {JUEGO}/options.txt")
    graficos = dentro(serie, f"cat {JUEGO}/obsidian-graphics.txt")
    try:
        previos = json.loads(lanzamiento)
    except ValueError:
        previos = []
    # Sin los argumentos que esta herramienta pone (cada uno con su valor).
    argumentos, i = [], 0
    while i < len(previos):
        if previos[i] in ("--world", "--control-socket"):
            i += 2
        else:
            argumentos.append(previos[i])
            i += 1
    ruta_ctl = f"/data/data/{PAQUETE}/{JUEGO}/ctl.json"
    nuevo = json.dumps(argumentos + ["--control-socket", ruta_ctl, "--world", mundo])
    try:
        adb(serie, "shell", "am", "force-stop", PAQUETE)
        time.sleep(2)
        dentro(serie, f"rm -f {JUEGO}/ctl.json")
        adb(serie, "shell", f"run-as {PAQUETE} sh -c 'cat > {JUEGO}/launch.json'", entrada=nuevo.encode())
        if a.ajustes:
            # Cada ajuste va al archivo donde ya existe su clave: options.txt o obsidian-graphics.txt.
            clave = lambda l: l.split(":")[0]
            en_graficos = {clave(l) for l in graficos.splitlines()}
            for archivo, texto, es_suyo in ((f"{JUEGO}/options.txt", opciones, lambda k: k not in en_graficos),
                                            (f"{JUEGO}/obsidian-graphics.txt", graficos, lambda k: k in en_graficos)):
                claves = {x.split("=")[0] for x in a.ajustes if es_suyo(x.split("=")[0])}
                if not claves:
                    continue
                lineas = [l for l in texto.splitlines() if clave(l) not in claves]
                lineas += [x.replace("=", ":", 1) for x in a.ajustes if x.split("=")[0] in claves]
                adb(serie, "shell", f"run-as {PAQUETE} sh -c 'cat > {archivo}'", entrada=("\n".join(lineas) + "\n").encode())
        adb(serie, "logcat", "-b", "all", "-c")
        adb(serie, "shell", "am", "start", "-n", ACTIVIDAD)
        endpoint = None
        for _ in range(90):
            time.sleep(1)
            t = dentro(serie, f"cat {JUEGO}/ctl.json").strip()
            if t.startswith("{"):
                endpoint = json.loads(t)
                break
        if not endpoint:
            sys.exit("El juego no abrió el canal de control en 90 s")
        c = Control(serie, endpoint["port"], endpoint["token"])
        for _ in range(120):  # a que el mundo esté abierto
            if c.orden("state").get("screen") == "playing":
                break
            time.sleep(1)
        if a.pasadas:
            c.orden("gpu-passes on")
        # Asentamiento: el mundo está cargado cuando no quedan chunks pendientes y su número deja de crecer
        # (con distancia alta tarda minutos; medir antes falsea el resultado: más chunks = más GPU).
        t0, estables, ultimo = time.time(), 0, -1
        while time.time() - t0 < 240 and estables < 3:
            time.sleep(3)
            st = c.orden("status")
            n, pend = st.get("chunks", 0), st.get("pending_chunks", 1)
            estables = estables + 1 if pend == 0 and abs(n - ultimo) <= max(2, n // 100) else 0
            ultimo = n
        chunks = ultimo
        c.orden("stats reset")
        time.sleep(2)
        asentado = round(time.time() - t0)
        pos = c.orden("state")["player"]["position"]
        x, y, z = pos
        if a.barrido:
            x, y, z = c.orden("state")["player"]["position"]
            alto = y + 12
            filas = []
            for cfg in a.barrido:
                for orden in cfg.split(";"):
                    if orden.strip():
                        c.orden(orden.strip())
                time.sleep(6)  # los chunks nuevos llegan y se mallan
                r = c.orden(f"fly {x} {alto} {z} {x} {alto} {z} 8 5 raw", espera=70)
                r["gpu_passes"] = c.orden("stats").get("gpu_passes")
                m = resumen(r)
                filas.append((cfg, m))
                print(f"{cfg:<42} {m.get('fps_medio'):>5} FPS | p50 {m.get('p50_ms'):>5} ms | GPU {m.get('gpu_medio_ms'):>5} ms | CPU {m.get('cpu_medio_ms'):>5} ms"
                      f" | mundo {(m.get('gpu_pasadas_ms') or {}).get('World')} ms", flush=True)
            return
        # 1. QUIETO: en el aire sobre el terreno, cámara al obsidiante (no dentro de un árbol).
        alto = y + 12
        quieto = c.orden(f"fly {x} {alto} {z} {x} {alto} {z} {a.quieto} 5 raw", espera=a.quieto + 60)
        quieto["gpu_passes"] = c.orden("stats").get("gpu_passes")  # `fly` no incluye las pasadas
        if a.solo_quieto:
            r = resumen(quieto)
            r["gpu_pasadas_ms"] = {k: round(v, 2) for k, v in sorted((quieto.get("gpu_passes") or {}).items(), key=lambda kv: -kv[1])[:3]}
            print(f"[{chunks} chunks, {asentado}s] {' '.join(a.ajustes) or 'base':<46} {r.get('fps_medio'):>5} FPS | p50 {r.get('p50_ms'):>5} ms | GPU {r.get('gpu_medio_ms'):>5} ms | CPU {r.get('cpu_medio_ms'):>5} ms | {r.get('gpu_pasadas_ms')}", flush=True)
            return
        # 2. VUELO sobre el terreno: ruta fija
        vuelo = c.orden(
            f"fly {x} {alto} {z} {x + 14 * a.vuelo} {alto} {z} {a.vuelo} 12 raw", espera=a.vuelo + 90)
        vuelo["gpu_passes"] = c.orden("stats").get("gpu_passes")
        sal = {
            "mundo": mundo,
            "ajustes": a.ajustes,
            "preset": dentro(serie, f"grep '^preset' {JUEGO}/obsidian-graphics.txt").strip(),
            "escala": dentro(serie, f"grep '^resolutionScale' {JUEGO}/obsidian-graphics.txt").strip(),
            "distancia": dentro(serie, f"grep '^renderDistance' {JUEGO}/options.txt").strip(),
            "segundos_hasta_asentar": asentado,
            "chunks": chunks,
            "quieto": resumen(quieto),
            "vuelo": resumen(vuelo),
        }
    finally:
        adb(serie, "shell", "am", "force-stop", PAQUETE)
        adb(serie, "shell", f"run-as {PAQUETE} sh -c 'cat > {JUEGO}/launch.json'", entrada=lanzamiento.encode())
        if a.ajustes:
            adb(serie, "shell", f"run-as {PAQUETE} sh -c 'cat > {JUEGO}/options.txt'", entrada=opciones.encode())
            adb(serie, "shell", f"run-as {PAQUETE} sh -c 'cat > {JUEGO}/obsidian-graphics.txt'", entrada=graficos.encode())
        adb(serie, "forward", "--remove-all")

    base = None
    if a.comparar:
        ruta = MEDIDAS / f"fps-{a.comparar}.json"
        if not ruta.exists():
            sys.exit(f"No existe la línea base {ruta}")
        base = json.loads(ruta.read_text())["medidas"]
    print(f"mundo={sal['mundo']} {sal['preset']} {sal['distancia']} {sal['escala']} ajustes={sal['ajustes']} asentado en {asentado} s")
    peor = False
    for escena in ("quieto", "vuelo"):
        r = sal[escena]
        if not r:
            print(f"{escena}: sin datos")
            peor = True
            continue
        print(f"-- {escena}: {r['fps_medio']} FPS medio | p50 {r['p50_ms']} ms | p95 {r['p95_ms']} ms | "
              f"p99 {r['p99_ms']} ms | 1% bajo {r['fps_1pct_bajo']} FPS | {r['pct_dentro_60fps']} % de fotogramas dentro de 60 FPS")
        print(f"   CPU {r.get('cpu_medio_ms')} ms (p95 {r.get('cpu_p95_ms')}) | GPU {r.get('gpu_medio_ms')} ms (p95 {r.get('gpu_p95_ms')})")
        if r.get("gpu_pasadas_ms"):
            print("   pasadas GPU: " + ", ".join(f"{k} {v}" for k, v in r["gpu_pasadas_ms"].items()))
        if base and base.get(escena):
            b = base[escena]
            for clave in ("p50_ms", "p99_ms"):
                if r[clave] > b[clave] * LIMITE_EMPEORA:
                    print(f"   EMPEORA {clave}: {r[clave]} vs base {b[clave]}")
                    peor = True
    if a.guardar:
        MEDIDAS.mkdir(exist_ok=True)
        (MEDIDAS / f"fps-{a.guardar}.json").write_text(json.dumps(
            {"dispositivo": adb(serie, "shell", "getprop", "ro.product.model").strip(),
             "fecha": time.strftime("%Y-%m-%d"), "medidas": sal}, indent=2) + "\n")
        print(f"guardada en obsidian/medidas/fps-{a.guardar}.json")
    sys.exit(1 if peor else 0)


if __name__ == "__main__":
    main()

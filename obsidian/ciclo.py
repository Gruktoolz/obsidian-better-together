#!/usr/bin/env python3
"""Ejecuta una herramienta en ciclo hasta que funcione; si falla, abre una incidencia y se arregla sola cuando puede.

Uso:  python3 obsidian/ciclo.py --nombre lote [--max 40] -- python3 obsidian/lote_nativos.py --mixins ...
Cada fallo:
  1. se guarda como incidencia en ~/Obsidian-Mods/incidencias/<nombre>-<n>.json (orden, código, firma del error, cola del registro);
  2. si encaja una regla de obsidian/reglas_ciclo.toml, se aplica su arreglo y se reintenta (sin gastar razonamiento);
  3. si no hay regla (o la misma firma falla dos veces seguidas con arreglo), la incidencia queda «abierta»: se escribe una línea en
     ~/Obsidian-Mods/incidencias/nuevas.log (la vigila quien arregla: Claude con Monitor), se avisa con notify-send y se ESPERA
     (sondeo barato cada 20 s) a que cambie cualquier archivo de obsidian/ o la incidencia pase a `"resuelta": true`; entonces reintenta.
  4. termina cuando la orden sale con 0 (deja <nombre>.ok) o al llegar a --max intentos.
Las incidencias resueltas a mano deben acabar como una regla nueva en reglas_ciclo.toml. Módulo: herramientas.
"""
import argparse, hashlib, json, os, re, subprocess, sys, time, tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CARPETA = Path.home() / "Obsidian-Mods" / "incidencias"


def firma(log):
    """Resumen estable del error: las primeras líneas de error sin números de línea ni rutas variables."""
    lineas = [l for l in log.splitlines() if re.match(r"\s*(error|Error|E_|Traceback|FALLA|apply falló|no encuentro|\d+ culpables)", l)][:3]
    texto = re.sub(r"\d+", "N", " | ".join(lineas) or log[-300:])
    return hashlib.sha1(texto.encode()).hexdigest()[:10], texto[:240]


def reglas():
    with open(ROOT / "obsidian" / "reglas_ciclo.toml", "rb") as f:
        return tomllib.load(f).get("regla", [])


def mtime_codigo():
    return max((p.stat().st_mtime for p in (ROOT / "obsidian").rglob("*") if p.is_file() and p.suffix in (".py", ".toml", ".md")), default=0)


def avisar(texto):
    with open(CARPETA / "nuevas.log", "a") as f:
        f.write(time.strftime("%H:%M:%S ") + texto + "\n")
    try:
        subprocess.run(["notify-send", "Obsidian: herramienta atascada", texto], capture_output=True)
    except OSError:
        pass  # sin notify-send: queda en nuevas.log y en la salida
    print("AVISO:", texto, flush=True)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--nombre", required=True)
    ap.add_argument("--max", type=int, default=40)
    ap.add_argument("orden", nargs=argparse.REMAINDER)
    a = ap.parse_args()
    orden = a.orden[1:] if a.orden and a.orden[0] == "--" else a.orden
    CARPETA.mkdir(parents=True, exist_ok=True)
    ok = CARPETA / f"{a.nombre}.ok"
    ok.unlink(missing_ok=True)
    ultima, repetida = None, 0
    for intento in range(1, a.max + 1):
        entorno = {**os.environ, "PATH": f"{Path.home()}/.cargo/bin:" + os.environ.get("PATH", "")}
        r = subprocess.run(orden, capture_output=True, text=True, env=entorno, cwd=ROOT)
        log = (r.stdout or "") + (r.stderr or "")
        (CARPETA / f"{a.nombre}.ultimo.log").write_text(log)
        if r.returncode == 0:
            ok.write_text(time.strftime("%F %T") + f" intento {intento}\n")
            print(f"[{a.nombre}] terminó bien en el intento {intento}")
            return 0
        sig, resumen = firma(log)
        repetida = repetida + 1 if sig == ultima else 0
        ultima = sig
        inc = CARPETA / f"{a.nombre}-{intento}.json"
        regla = next((x for x in reglas() if re.search(x["patron"], log)), None)
        datos = {"nombre": a.nombre, "intento": intento, "orden": orden, "codigo": r.returncode, "firma": sig, "resumen": resumen,
                 "regla": regla["nombre"] if regla else None, "cola": log[-3000:], "resuelta": False}
        inc.write_text(json.dumps(datos, indent=1, ensure_ascii=False))
        if regla and repetida < 2:
            print(f"[{a.nombre}] intento {intento}: «{regla['nombre']}» → arreglo automático", flush=True)
            if regla.get("arreglo"):
                subprocess.run(regla["arreglo"], shell=True, capture_output=True, cwd=ROOT)
            time.sleep(regla.get("esperar", 10))
            continue
        # Sin regla (o el arreglo no bastó): incidencia abierta y espera barata a que alguien cambie algo.
        avisar(f"{a.nombre}: {resumen}  → {inc}")
        base = mtime_codigo()
        while True:
            time.sleep(20)
            if mtime_codigo() > base or json.loads(inc.read_text()).get("resuelta"):
                break
        print(f"[{a.nombre}] cambió el código: reintento", flush=True)
        ultima, repetida = None, 0
    avisar(f"{a.nombre}: se agotaron {a.max} intentos")
    return 1


if __name__ == "__main__":
    sys.exit(main())

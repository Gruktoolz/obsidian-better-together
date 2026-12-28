#!/usr/bin/env python3
"""Resume por causa todos los «Obsidian no responde» (ANR) que el teléfono ha registrado.

Uso:  python3 obsidian/anr_resumen.py -s SERIAL        # lee los diagnósticos del teléfono (build debug)
      python3 obsidian/anr_resumen.py --archivo eventos.jsonl [...]
El launcher guarda cada ANR como evento `anr_exit` (diagnostics/AnrReporter.kt) con el proceso, la razón de Android y la
pila del hilo principal. Esta herramienta los agrupa por (proceso, tipo de razón, primera función propia de la pila) y
escribe obsidian/medidas/anr.md: qué ocurre, cuántas veces y dónde. Módulo: sin-aviso-anr.
"""
import argparse, collections, json, re, subprocess, sys
from pathlib import Path

PAQ = "dev.obsidian.android.debug"
ROOT = Path(__file__).resolve().parent.parent


def leer_dispositivo(s):
    cmd = f"run-as {PAQ} sh -c 'cat files/diagnostics/*.jsonl'"
    return subprocess.run(["adb", "-s", s, "shell", cmd], capture_output=True, text=True).stdout.splitlines()


def tipo(desc):
    d = desc.lower()
    if "does not have a focused window" in d:
        return "toque sin ventana con foco (la actividad aún no tiene ventana enfocada)"
    if "waited" in d and "motionevent" in d:
        return "toque esperando >5 s: el hilo principal estaba bloqueado"
    if "broadcast" in d:
        return "broadcast lento"
    if "executing service" in d:
        return "servicio lento"
    return desc[:90]


def cima(pila):
    for l in pila.splitlines()[1:]:
        m = re.search(r"at (\S+)", l)
        if m and not m.group(1).startswith(("android.", "java.", "libc", "com.android.", "kotlin.")):
            return m.group(1)
    m = re.search(r"at (\S+)", pila)
    return m.group(1) if m else "(sin pila)"


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-s")
    ap.add_argument("--archivo", nargs="*")
    a = ap.parse_args()
    lineas = []
    if a.s:
        lineas += leer_dispositivo(a.s)
    for f in a.archivo or []:
        lineas += Path(f).read_text().splitlines()
    grupos = collections.OrderedDict()
    for l in lineas:
        try:
            e = json.loads(l)
        except ValueError:
            continue
        if e.get("event") != "anr_exit":
            continue
        d = e["data"]["detail"]
        proc = re.search(r"process=(\S+)", d)
        desc = re.search(r"description=(.*)", d)
        pila = d.split("--- main thread ---\n", 1)[-1]
        clave = (proc.group(1) if proc else "?", tipo(desc.group(1) if desc else ""), cima(pila))
        g = grupos.setdefault(clave, {"n": 0, "ejemplo": pila[:1200], "cuando": []})
        g["n"] += 1
        g["cuando"].append(e.get("timestamp_utc", ""))
    md = ["# ANR registrados (generado por `obsidian/anr_resumen.py`)", ""]
    if not grupos:
        md.append("Ninguno registrado todavía (se recogen al abrir el launcher después de cada ANR).")
    for (proc, t, top), g in sorted(grupos.items(), key=lambda x: -x[1]["n"]):
        md += [f"## {g['n']}× {proc}: {t}", f"- Función donde estaba el hilo principal: `{top}`", f"- Últimas veces: {', '.join(g['cuando'][-3:])}",
               "```", g["ejemplo"], "```", ""]
    (ROOT / "obsidian" / "medidas" / "anr.md").write_text("\n".join(md))
    print(f"{sum(g['n'] for g in grupos.values())} ANR en {len(grupos)} causas → obsidian/medidas/anr.md")
    for (proc, t, top), g in sorted(grupos.items(), key=lambda x: -x[1]["n"]):
        print(f"  {g['n']:3}× {proc} | {t} | {top}")


if __name__ == "__main__":
    main()

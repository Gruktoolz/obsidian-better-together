#!/usr/bin/env python3
"""Actualizar Obsidian a un Obsidian nuevo en minutos: informe en seco, fusión guiada y pruebas de contrato.

  python3 obsidian/actualizar.py              prueba EN SECO (solo hace `git fetch`): qué se rompería, por módulo
  python3 obsidian/actualizar.py --fusionar   CARPETA NUEVA (git worktree ../obsidian-actualizar-<fecha>, rama obsidian/actualizar-<fecha>)
                                              + `git merge origin/main` allí + verificar. La carpeta de trabajo no se toca.
  python3 obsidian/actualizar.py --semanal            informe en seco para cron → ~/obsidian-semanal.md (+ notificación si cambió)
  python3 obsidian/actualizar.py --instalar-semanal   lo programa en el cron del usuario (lunes 09:00)
  python3 obsidian/actualizar.py --reaplicar MODULO   vuelve a poner los enganches de un módulo con su parche (obsidian/parches/)
  python3 obsidian/actualizar.py --promover RAMA   cuando la carpeta nueva ya compila, pasa las pruebas y se probó en el teléfono
  python3 obsidian/actualizar.py --probar     las pruebas de contrato (las que protegen lo que Obsidian supone de Obsidian)
  python3 obsidian/actualizar.py --sin-fetch  no consulta la red (usa el origin/main que ya hay)

El informe junta lo que antes pedía comparar archivos uno por uno:
  * archivos que fusionan con conflicto y a qué módulos pertenecen (ficha a abrir);
  * archivos de enganche que upstream tocó aunque no choquen (riesgo semántico);
  * anclas de Obsidian que ya no existen en su versión nueva, con las líneas más parecidas;
  * archivos de Obsidian que upstream movió o borró.
Escribe también `.local/actualizacion.md`. No modifica el árbol salvo con --fusionar.
"""
import argparse
import difflib
import subprocess
import sys
import tomllib
from collections import defaultdict
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
UPSTREAM = "origin/main"

# Pruebas rápidas que protegen lo que Obsidian supone de Obsidian (cada una nombra su crate y filtro).
CONTRATOS = [
    ("perfiles (motor de controles, 27)", ["cargo", "test", "-p", "obsidian-client-input", "--lib", "perfiles"]),
    ("widgets del HUD de un botón", ["cargo", "test", "-p", "obsidian-client-render", "--lib", "obsidian_hud_menu"]),
    ("menú semántico y páginas de opciones", ["cargo", "test", "-p", "obsidian-client-render", "--lib", "options_ui"]),
    ("textos auditados y nombres", ["cargo", "test", "-p", "obsidian-client-core", "--lib", "branding"]),
    ("lista de mods", ["cargo", "test", "-p", "obsidian-client-render", "--lib", "mod_list"]),
]


def git(*args, check=False):
    r = subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True)
    if check and r.returncode not in (0, 1):
        sys.exit(r.stderr.strip())
    return r


def manifiesto():
    with open(ROOT / "obsidian" / "manifiesto.toml", "rb") as f:
        return tomllib.load(f)


def modulos_por_archivo(m):
    """archivo -> {módulo: 'propio' | 'enganche' | 'requiere'}"""
    out = defaultdict(dict)
    for nombre, datos in m["modulo"].items():
        for p in datos.get("propios", []):
            out[p][nombre] = "propio"
    for h in m.get("enganche", []):
        out[h["archivo"]].setdefault(h["modulo"], "enganche")
    for r in m.get("requiere", []):
        out[r["archivo"]].setdefault(r["modulo"], "requiere")
    return out


def leer(ref, ruta):
    r = git("show", f"{ref}:{ruta}")
    return r.stdout if r.returncode == 0 else None


def parecidas(texto, ancla, n=2):
    lineas = [l.strip() for l in texto.split("\n")]
    cand = difflib.get_close_matches(ancla.strip(), lineas, n=n, cutoff=0.55)
    return [(lineas.index(c) + 1, c) for c in cand]


def informe(sin_fetch):
    if not sin_fetch:
        r = git("fetch", "origin", "main")
        if r.returncode:
            print("AVISO: no se pudo consultar la red; se usa el origin/main que hay.", r.stderr.strip()[:120])
    base = git("merge-base", "HEAD", UPSTREAM, check=True).stdout.strip()
    nuevos = git("rev-list", "--count", f"{base}..{UPSTREAM}").stdout.strip()
    corto = git("diff", "--shortstat", base, UPSTREAM).stdout.strip()
    tocados = set(git("diff", "--name-only", base, UPSTREAM).stdout.split())
    movidos = {}
    for l in git("diff", "-M", "--name-status", base, UPSTREAM).stdout.splitlines():
        p = l.split("\t")
        if p[0].startswith("R") and len(p) == 3:
            movidos[p[1]] = p[2]
        elif p[0] == "D":
            movidos[p[1]] = None
    m = manifiesto()
    mapa = modulos_por_archivo(m)
    L = [f"# Actualización a {UPSTREAM} ({git('rev-parse', '--short', UPSTREAM).stdout.strip()})",
         f"Base actual {base[:10]} · {nuevos} commits por delante · {corto or 'sin cambios'}", ""]

    # 1. Conflictos de fusión (merge-tree no toca el árbol)
    mt = git("merge-tree", "--write-tree", "--name-only", "--no-messages", "HEAD", UPSTREAM)
    conflictos = []
    if mt.returncode == 1:
        for l in mt.stdout.splitlines()[1:]:  # la primera línea es el árbol; luego un archivo por línea hasta la vacía
            if not l.strip():
                break
            conflictos.append(l.strip())
        conflictos = sorted(set(conflictos))
    L.append(f"## Conflictos al fusionar: {len(conflictos)}")
    for c in conflictos:
        mods = ", ".join(f"{k} ({v})" for k, v in mapa.get(c, {}).items()) or "ninguno (reaplicar a mano; no es de Obsidian)"
        L.append(f"- `{c}` → {mods}")
    L.append("")

    # 2. Archivos de enganche/propios que upstream tocó
    L.append("## Archivos nuestros que upstream también cambió (revisar aunque no choquen)")
    hubo = False
    for archivo, mods in sorted(mapa.items()):
        if archivo in tocados and archivo not in conflictos:
            hubo = True
            L.append(f"- `{archivo}` → " + ", ".join(f"{k} ({v})" for k, v in mods.items()))
    if not hubo:
        L.append("- ninguno")
    L.append("")

    # 3. Anclas de Obsidian (líneas que ya existían en la base) que ya no están en la versión nueva
    L.append("## Anclas de Obsidian que cambiaron o se movieron")
    malas = 0
    rotos = set()
    for h in m.get("enganche", []):
        archivo, ancla = h["archivo"], h["ancla"]
        if archivo not in tocados:
            continue
        en_base = leer(base, archivo)
        if en_base is None or ancla not in en_base:
            continue  # la línea es nuestra: su suerte la decide la fusión (sección 1)
        nuevo_ruta = movidos.get(archivo, archivo)
        if nuevo_ruta is None:
            L.append(f"- [{h['modulo']}] `{archivo}` fue BORRADO upstream (ancla `{ancla}`): buscar a dónde fue su código")
            malas += 1
            rotos.add(h["modulo"])
            continue
        nuevo = leer(UPSTREAM, nuevo_ruta)
        if nuevo is not None and ancla in nuevo:
            continue
        malas += 1
        rotos.add(h["modulo"])
        dest = f" → ahora `{nuevo_ruta}`" if nuevo_ruta != archivo else ""
        L.append(f"- [{h['modulo']}] `{archivo}`{dest}: ancla `{ancla}` ya no está")
        for n, c in parecidas(nuevo or "", ancla):
            L.append(f"    parecida en :{n}: `{c}`")
    if not malas:
        L.append("- ninguna")
    L.append("")

    primero = sorted({k for c in conflictos for k in mapa.get(c, {})} | {k for k in rotos})
    despues = sorted({k for a in tocados for k in mapa.get(a, {})} - set(primero))
    L.append(f"## Fichas: primero {', '.join(primero) or 'ninguna'}")
    L.append(f"   después (solo si `verificar.py` da FALTA o no compila): {', '.join(despues) or 'ninguna'}")
    L.append("")
    L.append("Siguiente: `python3 obsidian/actualizar.py --fusionar` (crea una CARPETA NUEVA; nunca se fusiona aquí) y seguir allí con "
             "`verificar.py --sugerir`, `triage.py` y `--probar`.")
    texto = "\n".join(L)
    (ROOT / ".local").mkdir(exist_ok=True)
    (ROOT / ".local" / "actualizacion.md").write_text(texto + "\n", encoding="utf-8")
    print(texto)


def carpeta_nueva():
    return ROOT.parent / f"obsidian-actualizar-{date.today():%Y%m%d}"


def fusionar():
    """La fusión NUNCA se hace en esta carpeta: se crea otra (git worktree) para no romper la compilación en curso."""
    if git("status", "--porcelain").stdout.strip():
        sys.exit("Árbol con cambios sin commit: la carpeta nueva parte de lo commiteado. Haz commit (y `git status` sin `??`) antes.")
    destino = carpeta_nueva()
    rama = f"obsidian/actualizar-{date.today():%Y%m%d}"
    if destino.exists():
        sys.exit(f"Ya existe {destino}: continúa ahí (o bórrala con `git worktree remove {destino}`).")
    git("tag", "-f", f"obsidian-antes-{date.today():%Y%m%d}", "HEAD")  # punto de retorno
    r = git("worktree", "add", "-b", rama, str(destino), "HEAD")
    if r.returncode:
        sys.exit(f"No se pudo crear la carpeta nueva: {r.stderr.strip()}")
    local = ROOT / ".local"  # los recursos del juego, el almacén de claves y los artefactos se comparten (no se copian 40 GB)
    if local.exists() and not (destino / ".local").exists():
        (destino / ".local").symlink_to(local.resolve())
    print(f"Carpeta nueva: {destino}  (rama {rama}). La de trabajo no se toca.")
    # Sin identidad global (el caso de este equipo) git no puede crear el commit de fusión: se usa la del último commit.
    quien = git("log", "-1", "--format=%an%n%ae").stdout.split("\n")
    ident = ["-c", f"user.name={quien[0]}", "-c", f"user.email={quien[1]}"] if len(quien) > 1 else []
    en = lambda *a: subprocess.run(["git", *ident, *a], cwd=destino, capture_output=True, text=True)
    r = en("merge", "--no-edit", UPSTREAM)
    print((r.stdout + r.stderr).strip()[-500:])
    mapa = modulos_por_archivo(manifiesto())
    if r.returncode:
        con = en("diff", "--name-only", "--diff-filter=U").stdout.split()
        print(f"\n{len(con)} archivos en conflicto (en {destino.name}):")
        for c in con:
            print(f"- {c} → {', '.join(mapa.get(c, {})) or 'no es de Obsidian'}")
        print(f"\nSigue EN LA CARPETA NUEVA: cd {destino}\n  resolver (rerere recuerda lo ya resuelto), git add, git commit,\n"
              "  python3 obsidian/verificar.py --sugerir")
        return
    print(f"\nFusión limpia. Sigue en la carpeta nueva: cd {destino} && python3 obsidian/verificar.py --sugerir")
    subprocess.run([sys.executable, str(destino / "obsidian" / "verificar.py"), "--sugerir"], cwd=destino)


def promover(rama):
    """Cuando la carpeta nueva compila, pasa las pruebas y se probó en el teléfono: la de trabajo avanza hasta allí (solo avance rápido)."""
    if git("status", "--porcelain").stdout.strip():
        sys.exit("La carpeta de trabajo tiene cambios sin commit: guárdalos antes de promover.")
    r = git("merge", "--ff-only", rama)
    print((r.stdout + r.stderr).strip()[-400:])
    if r.returncode:
        sys.exit("No es un avance rápido: la rama de actualización no contiene el trabajo actual (¿se siguió trabajando aquí?). Fusiona a mano.")
    print(f"Listo. Recompila aquí y retira la carpeta nueva con: git worktree remove {carpeta_nueva()}")


def reaplicar(modulo):
    """Vuelve a poner los enganches de un módulo con su parche guardado (GNU patch: tolera líneas movidas; salta lo ya puesto)."""
    parche = ROOT / "obsidian" / "parches" / f"{modulo}.patch"
    if not parche.exists():
        sys.exit(f"No hay obsidian/parches/{modulo}.patch (¿el módulo no toca archivos de Obsidian?).")
    r = subprocess.run(["patch", "-p1", "-N", "-F3", "--no-backup-if-mismatch", "-r", "-", "-i", str(parche)],
                       cwd=ROOT, capture_output=True, text=True)
    salida = (r.stdout + r.stderr).strip().splitlines()
    puestos = [l for l in salida if "succeeded" in l]
    no = [l for l in salida if "FAILED" in l and "out of" not in l]
    print(f"[{modulo}] trozos aplicados: {len(puestos)} · no aplicados: {len(no)} (los que ya estaban puestos también salen aquí)")
    # La verdad la dice la comprobación del manifiesto, no el parche:
    v = subprocess.run([sys.executable, str(ROOT / "obsidian" / "verificar.py"), "-m", modulo], cwd=ROOT, capture_output=True, text=True)
    faltas = [l for l in v.stdout.splitlines() if "FALTA" in l or "sin marca" in l]
    for l in faltas:
        print("  ", l)
    if faltas:
        print(f"  → leer obsidian/parches/{modulo}.patch (son pocas líneas) y ponerlas a mano donde corresponda.")
    else:
        print("  enganches del módulo completos. Siguiente: python3 obsidian/verificar.py --marcar")
    fallos = faltas
    sys.exit(1 if fallos else 0)


def semanal():
    """Informe en seco para ejecutar solo (cron): lo deja en ~/obsidian-semanal.md y avisa con una notificación si hay algo nuevo."""
    import contextlib
    import io
    import re
    import shutil
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf):
        informe(False)
    texto = buf.getvalue()
    atras = re.search(r"(\d+) commits por delante", texto)
    conf = re.search(r"Conflictos al fusionar: (\d+)", texto)
    anclas = len(re.findall(r"^- \[.+\] `.+`.*ancla", texto, re.M))
    resumen = f"Obsidian: {atras.group(1) if atras else '?'} commits por delante · {conf.group(1) if conf else '?'} conflictos · {anclas} anclas movidas"
    marca = ROOT / ".local" / "semanal.txt"
    anterior = marca.read_text(encoding="utf-8").strip() if marca.exists() else ""
    (ROOT / ".local").mkdir(exist_ok=True)
    marca.write_text(resumen + "\n", encoding="utf-8")
    (Path.home() / "obsidian-semanal.md").write_text(f"# {date.today():%Y-%m-%d}\n{resumen}\n\n{texto}", encoding="utf-8")
    print(resumen)
    if resumen != anterior and shutil.which("notify-send"):
        subprocess.run(["notify-send", "Obsidian: Obsidian avanzó", resumen + "\nVer ~/obsidian-semanal.md"])


def instalar_semanal():
    """Añade al cron del usuario una ejecución semanal (lunes 09:00). Se quita con `crontab -e`."""
    linea = f"0 9 * * 1 cd {ROOT} && /usr/bin/python3 obsidian/actualizar.py --semanal >> $HOME/.obsidian-semanal.log 2>&1"
    actual = subprocess.run(["crontab", "-l"], capture_output=True, text=True).stdout
    if "actualizar.py --semanal" in actual:
        print("Ya está programado.")
        return
    subprocess.run(["crontab", "-"], input=actual.rstrip("\n") + "\n" + linea + "\n", text=True, check=True)
    print("Programado: lunes 09:00. Quitar con `crontab -e`.")


def probar():
    mal = 0
    for nombre, cmd in CONTRATOS:
        r = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True)
        res = [l for l in (r.stdout + r.stderr).splitlines() if l.startswith("test result")]
        fallos = [l for l in (r.stdout + r.stderr).splitlines() if l.startswith("test ") and l.endswith("FAILED")]
        estado = "OK" if r.returncode == 0 else "FALLA"
        mal += r.returncode != 0
        print(f"{estado:5} {nombre}: {res[-1] if res else 'no compiló'}")
        for f in fallos[:8]:
            print("      ", f)
    print(f"\n{len(CONTRATOS) - mal}/{len(CONTRATOS)} contratos en pie.")
    sys.exit(1 if mal else 0)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--fusionar", action="store_true")
    ap.add_argument("--probar", action="store_true")
    ap.add_argument("--promover", metavar="RAMA")
    ap.add_argument("--semanal", action="store_true")
    ap.add_argument("--instalar-semanal", action="store_true")
    ap.add_argument("--reaplicar", metavar="MODULO")
    ap.add_argument("--sin-fetch", action="store_true")
    a = ap.parse_args()
    if a.probar:
        probar()
    elif a.semanal:
        semanal()
    elif a.instalar_semanal:
        instalar_semanal()
    elif a.promover:
        promover(a.promover)
    elif a.reaplicar:
        reaplicar(a.reaplicar)
    elif a.fusionar:
        fusionar()
    else:
        informe(a.sin_fetch)


if __name__ == "__main__":
    main()

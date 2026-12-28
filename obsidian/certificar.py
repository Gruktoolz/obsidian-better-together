#!/usr/bin/env python3
"""Certifica el catálogo de contenido (mods, shaders, texturas, mods nativos) sin gastar razonamiento.

Uso (desde la raíz del repo):
  python3 obsidian/certificar.py                    # todo el catálogo
  python3 obsidian/certificar.py --tipo mod shader  # solo esos tipos
  python3 obsidian/certificar.py --id voltz         # un elemento
  python3 obsidian/certificar.py --carpeta ~/Obsidian-Mods   # dónde guardar (por defecto ésa)

Por cada elemento (versión más reciente para el juego 26.3):
  1. lo descarga (caché en <carpeta>/descargas) y comprueba tamaño y sha256 contra el catálogo;
  2. comprueba que no esté revocado;
  3. valida su estructura con las MISMAS reglas que el launcher (AddonManager.kt) y el motor
     (crates/obsidian-mods/src/manifest.rs): rutas seguras, límites, manifiesto, API, mod.wasm salvo
     contenido con la capacidad `registries`;
  4. si pasa, lo copia a <carpeta>/certificados/<tipo>/ y lo anota en <carpeta>/certificados.json.
Escribe además obsidian/medidas/certificacion.json (resumen) y sale con 1 si algo falla.
Módulo: contenido-catalogo (obsidian/modulos/contenido-catalogo.md).
"""
import argparse, concurrent.futures as cf, hashlib, io, json, re, shutil, sys, urllib.request, zipfile
from pathlib import Path

INDEX = "https://obsidian-rust.github.io/obsidian-mods/index.json"
GAME = "26.3"
ROOT = Path(__file__).resolve().parent.parent
MAX_ENTRIES, MAX_UNCOMPRESSED, MAX_FILE = 10_000, 64 << 20, 64 << 20
MOD_APIS, SHADER_APIS = {"0.1", "0.2", "0.3"}, {"0.1", "0.2"}
EXT = {"mod": ".hmod", "shader": ".hshader", "resourcepack": ".zip", "native-mod": ".hnmod", "modpack": ""}


def descargar(url, destino, tam, sha):
    if destino.exists() and hashlib.sha256(destino.read_bytes()).hexdigest() == sha:
        return destino.read_bytes()
    datos = urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "Obsidian-certificar"}), timeout=60).read()
    destino.parent.mkdir(parents=True, exist_ok=True)
    destino.write_bytes(datos)
    return datos


def zip_seguro(z):
    """Las comprobaciones comunes de AddonManager.validateAndReadModZip."""
    nombres = z.namelist()
    if len(nombres) > MAX_ENTRIES:
        return f"demasiados archivos internos ({len(nombres)} > {MAX_ENTRIES})"
    if sum(i.file_size for i in z.infolist()) > MAX_UNCOMPRESSED:
        return "descomprimido supera 64 MB"
    for n in nombres:
        if ".." in n or n.startswith(("/", "\\")) or any(ord(c) < 32 for c in n):
            return f"ruta no segura: {n!r}"
    return None


def capacidades(toml):
    m = re.search(r"(?m)^\s*capabilities\s*=\s*\[([^\]]*)\]", toml)
    return re.findall(r"[\"']([^\"']+)[\"']", m.group(1)) if m else []


def valor(toml, clave):
    m = re.search(rf'(?m)^\s*{clave}\s*=\s*["\']?([^"\'#\n]+)', toml)
    return m.group(1).strip() if m else ""


def validar(tipo, datos, version):
    try:
        z = zipfile.ZipFile(io.BytesIO(datos))
    except zipfile.BadZipFile:
        return "no es un zip válido", {}
    if (e := zip_seguro(z)):
        return e, {}
    n = set(z.namelist())
    info = {}
    if tipo == "mod":
        if "obsidian-mod.toml" not in n:
            return "falta obsidian-mod.toml", {}
        t = z.read("obsidian-mod.toml").decode("utf8", "ignore")
        api, caps = valor(t, "api"), capacidades(t)
        info = {"api": api, "capacidades": caps, "con_codigo": "mod.wasm" in n}
        if api not in MOD_APIS:
            return f"API de mod no soportada: {api!r}", info
        if "mod.wasm" not in n and "registries" not in caps:
            return "falta mod.wasm (solo el contenido con la capacidad registries va sin código)", info
    elif tipo == "shader":
        manifiestos = [x for x in n if x.endswith("obsidian-shaders.toml")]
        if not manifiestos:
            return "falta obsidian-shaders.toml", {}
        api = valor(z.read(manifiestos[0]).decode("utf8", "ignore"), "api")
        info = {"api": api}
        if api not in SHADER_APIS:
            return f"API de shader no soportada: {api!r}", info
    elif tipo == "resourcepack":
        if "pack.mcmeta" not in n:
            return "falta pack.mcmeta", {}
    elif tipo == "native-mod":
        tomls = [x for x in n if x.endswith("obsidian-mixin.toml")]
        if not tomls:
            return "falta obsidian-mixin.toml", {}
        t = z.read(tomls[0]).decode("utf8", "ignore")
        rs = "".join(z.read(x).decode("utf8", "ignore") for x in n if x.endswith(".rs"))
        info = {"tipo_nativo": "trait" if "Hooks for" in rs else "mixin",
                "obsidian_revision": valor(t, "obsidian_revision"), "api": version.get("api", "")}
        if not info["obsidian_revision"]:
            return "falta [compatibility] obsidian_revision", info
    return None, info


def certificar(proyecto, revocados, carpeta):
    tipo, pid = proyecto["kind"], proyecto["id"]
    v = next((x for x in proyecto["versions"] if x.get("game") == GAME), None)
    if v is None:
        return dict(id=pid, tipo=tipo, estado="omitido", motivo=f"sin versión para {GAME}")
    f = v["file"]
    res = dict(id=pid, tipo=tipo, version=v["version"], archivo=f["name"], bytes=f["size"])
    if any(r["id"] == pid and (r.get("sha256") in (None, f["sha256"])) for r in revocados):
        return {**res, "estado": "falla", "motivo": "revocado por el catálogo"}
    if f["size"] > MAX_FILE:
        return {**res, "estado": "falla", "motivo": "supera 64 MB"}
    try:
        datos = descargar(f["url"], carpeta / "descargas" / tipo / f["name"], f["size"], f["sha256"])
    except Exception as e:  # noqa: BLE001
        return {**res, "estado": "falla", "motivo": f"descarga: {e}"}
    if len(datos) != f["size"]:
        return {**res, "estado": "falla", "motivo": f"tamaño {len(datos)} ≠ {f['size']}"}
    if hashlib.sha256(datos).hexdigest() != f["sha256"]:
        return {**res, "estado": "falla", "motivo": "sha256 no coincide con el catálogo"}
    error, info = validar(tipo, datos, v)
    if error:
        return {**res, "estado": "falla", "motivo": error, **info}
    destino = carpeta / "certificados" / tipo / f["name"]
    destino.parent.mkdir(parents=True, exist_ok=True)
    destino.write_bytes(datos)
    return {**res, "estado": "certificado", "sha256": f["sha256"], **info}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--tipo", nargs="*", help="mod shader resourcepack native-mod")
    ap.add_argument("--id", nargs="*")
    ap.add_argument("--carpeta", default=str(Path.home() / "Obsidian-Mods"))
    a = ap.parse_args()
    carpeta = Path(a.carpeta).expanduser()
    indice = json.load(urllib.request.urlopen(INDEX, timeout=60))
    proyectos = [p for p in indice["projects"] if p["kind"] != "modpack"
                 and (not a.tipo or p["kind"] in a.tipo) and (not a.id or p["id"] in a.id)]
    with cf.ThreadPoolExecutor(8) as ex:
        resultados = list(ex.map(lambda p: certificar(p, indice.get("revoked", []), carpeta), proyectos))
    for r in sorted(resultados, key=lambda r: (r["estado"], r["tipo"], r["id"])):
        if r["estado"] != "certificado":
            print(f"{r['estado'].upper():9} {r['tipo']:12} {r['id']}: {r.get('motivo','')}")
    cuenta = {}
    for r in resultados:
        cuenta[(r["tipo"], r["estado"])] = cuenta.get((r["tipo"], r["estado"]), 0) + 1
    for (tipo, estado), n in sorted(cuenta.items()):
        print(f"{tipo:12} {estado:11} {n}")
    carpeta.mkdir(parents=True, exist_ok=True)
    (carpeta / "certificados.json").write_text(json.dumps([r for r in resultados if r["estado"] == "certificado"], indent=1))
    medidas = ROOT / "obsidian" / "medidas"
    medidas.mkdir(exist_ok=True)
    (medidas / "certificacion.json").write_text(json.dumps(resultados, indent=1, ensure_ascii=False))
    sys.exit(1 if any(r["estado"] == "falla" for r in resultados) else 0)


if __name__ == "__main__":
    main()

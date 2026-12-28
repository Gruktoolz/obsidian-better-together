#!/usr/bin/env python3
"""Extract only Bedrock touch-control PNGs from a locally installed APK split.

The outputs are personal-use assets and intentionally go under .local/; do not
commit them or bundle them in public APKs.
"""
from __future__ import annotations

import argparse
import struct
import zipfile
from pathlib import Path, PurePosixPath

MAGIC = 0x267052A0B125277D
ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / ".local/android/bedrock-controls/assets/minecraft/textures/gui/bedrock/controls"
ARCHIVES = {
    "assets/assets/resource_packs/vanilla/__brarchive/textures/gui/controls.brarchive": None,
    "assets/assets/resource_packs/vanilla/__brarchive/textures/ui.brarchive": {
        "attack.png", "attack_pressed.png", "interact.png", "interact_pressed.png",
        "jump.png", "jump_pressed.png", "sneak.png", "sneak_pressed.png",
        "sprint.png", "sprint_disable.png", "sprint_pressed.png",
        "joystick_frame.png", "joystick_knob.png",
    },
}


def unpack(data: bytes, wanted: set[str] | None) -> dict[str, bytes]:
    if len(data) < 16:
        raise ValueError("El .brarchive está truncado")
    magic, count, version = struct.unpack_from("<QII", data)
    if magic != MAGIC or version != 1 or count > 100_000:
        raise ValueError("Cabecera .brarchive no reconocida")
    base = 16 + count * 256
    if base > len(data):
        raise ValueError("Índice .brarchive fuera de rango")
    result: dict[str, bytes] = {}
    for index in range(count):
        pos = 16 + index * 256
        name_len = data[pos]
        if name_len > 247:
            raise ValueError("Nombre .brarchive inválido")
        name = data[pos + 1 : pos + 1 + name_len].decode("utf-8")
        relative = PurePosixPath(name)
        if relative.is_absolute() or any(part in ("", ".", "..") for part in relative.parts):
            raise ValueError(f"Ruta insegura en .brarchive: {name}")
        offset, size = struct.unpack_from("<II", data, pos + 248)
        start = base + offset
        end = start + size
        if end > len(data):
            raise ValueError(f"Contenido fuera de rango: {name}")
        if wanted is not None and name not in wanted:
            continue
        blob = data[start:end]
        if name.endswith(".png") and not blob.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ValueError(f"Textura PNG inválida: {name}")
        if name.endswith(".png"):
            result[name] = blob
    return result


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="APK split de recursos de Minecraft Bedrock")
    parser.add_argument("--output", type=Path, default=DEST)
    args = parser.parse_args()
    if not args.apk.is_file():
        raise SystemExit(f"No existe el APK: {args.apk}")

    output = args.output.resolve()
    files: dict[str, bytes] = {}
    try:
        with zipfile.ZipFile(args.apk) as apk:
            for member, wanted in ARCHIVES.items():
                files.update(unpack(apk.read(member), wanted))
    except KeyError as error:
        raise SystemExit(
            "Este no es el split de recursos Bedrock que contiene las texturas; "
            "en Android suele llamarse split_install_pack.apk."
        ) from error
    if not files:
        raise SystemExit("No se encontraron texturas de controles Bedrock")
    output.mkdir(parents=True, exist_ok=True)
    for name, content in files.items():
        target = output / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(content)
    print(f"Extraídas {len(files)} texturas Bedrock a {output}")


if __name__ == "__main__":
    main()

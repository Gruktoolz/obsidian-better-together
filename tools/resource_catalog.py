#!/usr/bin/env python3
"""Prepare immutable personal resource ZIPs and a backward-compatible catalog.

Uploads are deliberately separate: publish the ZIP, verify it remotely, and
publish resources.json last. Never replace an existing ZIP at a mutable URL.
All game resources and generated catalogs belong under .local, not in Git.
"""
import argparse
import copy
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import zipfile


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def prepare(archive, overlay, catalog, output, minecraft, revision, variant="default"):
    for value in (minecraft, revision, variant):
        if not re.fullmatch(r"[A-Za-z0-9._-]{1,64}", value):
            raise ValueError("Invalid Minecraft version, revision or variant")
    if catalog.get("schema") != 1:
        raise ValueError("Unsupported existing catalog schema")
    output.mkdir(parents=True, exist_ok=True)
    temporary = output / ".resources.zip.part"
    if temporary.exists():
        raise FileExistsError("Another preparation or incomplete ZIP already exists")
    prefix = "assets/minecraft/textures/gui/bedrock"
    additions = {}
    if overlay is not None:
        base = overlay / prefix
        if base.is_symlink() or any(p.is_symlink() for p in base.rglob("*")):
            raise ValueError("UI overlay must not contain symlinks")
        for name in ("StoreTopBar", "gear", "chevron_left", "edit_box_indent", "chat_send", "button_borderless_light"):
            if not (base / "ui" / f"{name}.png").is_file():
                raise ValueError("Incomplete private chat UI overlay: " + name)
        additions = {str(p.relative_to(overlay)): p for p in base.rglob("*.png")}
    try:
        with zipfile.ZipFile(archive) as source:
            manifest = json.loads(source.read("obsidian-resources.json"))
            if manifest.get("minecraft") != minecraft:
                raise ValueError("ZIP resources do not match the requested Minecraft version")
            names = source.namelist()
            if len(names) != len(set(names)):
                raise ValueError("Source ZIP has ambiguous duplicate entries")
            for name in names:
                if name.startswith("/") or ".." in PurePosixPath(name).parts or "\\" in name:
                    raise ValueError("Unsafe source ZIP path")
            with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_DEFLATED, allowZip64=True) as target:
                for info in source.infolist():
                    if info.filename in additions:
                        continue
                    with source.open(info) as incoming, target.open(copy.copy(info), "w") as outgoing:
                        shutil.copyfileobj(incoming, outgoing, 1024 * 1024)
                for name, path in sorted(additions.items()):
                    target.write(path, name)
        checksum = digest(temporary)
        relative = f"resources/sha256-{checksum}.zip"
        destination = output / relative
        destination.parent.mkdir(exist_ok=True)
        if destination.exists():
            if digest(destination) != checksum:
                raise ValueError("Existing immutable ZIP has unexpected contents")
            temporary.unlink()
        else:
            temporary.rename(destination)
        entry = {"minecraft": minecraft, "variant": variant, "version": revision,
                 "file": relative, "size": destination.stat().st_size, "sha256": checksum}
        result = copy.deepcopy(catalog)
        legacy = {key: catalog[key] for key in ("minecraft", "version", "file", "size", "sha256")}
        entries = result.get("bundles", [legacy])
        key = lambda item: (item["minecraft"], item.get("variant", "default"))
        keys = [key(item) for item in entries]
        if len(set(keys)) != len(keys):
            raise ValueError("Existing catalog has ambiguous version/variant entries")
        result["bundles"] = [item for item in entries if key(item) != key(entry)] + [entry]
        # Old APKs resume into a fixed cache filename. Keep their root pinned so
        # they cannot append a new revision's bytes to an older partial download.
        # New APKs read bundles and use content-addressed cache files instead.
        text = json.dumps(result, ensure_ascii=False, separators=(",", ":")) + "\n"
        if len(text.encode()) > 32 * 1024 or len(result["bundles"]) > 128:
            raise ValueError("Catalog exceeds client limits")
        pending = output / "resources.json.part"
        pending.write_text(text, encoding="utf-8")
        pending.replace(output / "resources.json")
        return entry
    finally:
        if temporary.exists():
            temporary.unlink()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--ui-overlay", type=Path)
    parser.add_argument("--catalog", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--minecraft", required=True)
    parser.add_argument("--revision", required=True)
    parser.add_argument("--variant", default="default")
    args = parser.parse_args()
    entry = prepare(args.archive, args.ui_overlay, json.loads(args.catalog.read_text()),
                    args.output, args.minecraft, args.revision, args.variant)
    print(json.dumps(entry, indent=2))


if __name__ == "__main__":
    main()

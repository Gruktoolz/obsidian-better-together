import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from tools.resource_catalog import prepare


class ResourceCatalogTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.catalog = {"schema": 1, "minecraft": "26.3", "version": "legacy",
                        "file": "resources/original.zip", "size": 1, "sha256": "a" * 64}

    def archive(self, minecraft="26.3", unsafe=False):
        path = self.root / f"{minecraft}.zip"
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("obsidian-resources.json", json.dumps({"minecraft": minecraft}))
            archive.writestr("assets/unchanged.bin", bytes(range(256)))
            if unsafe:
                archive.writestr("../outside.bin", b"bad")
        return path

    def test_updated_default_preserves_legacy_download_and_original_payload(self):
        archive = self.archive()
        original = hashlib.sha256(archive.read_bytes()).hexdigest()
        overlay = self.root / "overlay"
        folder = overlay / "assets/minecraft/textures/gui/bedrock/ui"
        folder.mkdir(parents=True)
        for name in ("StoreTopBar", "gear", "chevron_left", "edit_box_indent", "chat_send", "button_borderless_light"):
            (folder / f"{name}.png").write_bytes(b"test texture")
        output = self.root / "published"
        entry = prepare(archive, overlay, self.catalog, output, "26.3", "new")
        result = json.loads((output / "resources.json").read_text())
        for key, value in self.catalog.items():
            self.assertEqual(result[key], value, "old APKs must retain the original URL/hash")
        self.assertEqual(result["bundles"], [entry])
        with zipfile.ZipFile(output / entry["file"]) as built:
            self.assertEqual(built.read("assets/unchanged.bin"), bytes(range(256)))
            self.assertEqual(built.read("assets/minecraft/textures/gui/bedrock/ui/gear.png"), b"test texture")
        self.assertEqual(hashlib.sha256(archive.read_bytes()).hexdigest(), original)

    def test_future_version_keeps_existing_default_available(self):
        output = self.root / "published"
        entry = prepare(self.archive("27.0"), None, self.catalog, output, "27.0", "next")
        result = json.loads((output / "resources.json").read_text())
        self.assertEqual(result["minecraft"], "26.3")
        self.assertEqual(result["bundles"][0]["minecraft"], "26.3")
        self.assertEqual(result["bundles"][1], entry)

    def test_incompatible_source_and_unsafe_archive_are_rejected(self):
        with self.assertRaises(ValueError):
            prepare(self.archive("27.0"), None, self.catalog, self.root / "wrong", "26.3", "new")
        with self.assertRaises(ValueError):
            prepare(self.archive(unsafe=True), None, self.catalog, self.root / "unsafe", "26.3", "new")
        self.assertFalse(list(self.root.rglob("resources.json")))

    def test_incomplete_overlay_does_not_publish_a_catalog(self):
        with self.assertRaises(ValueError):
            prepare(self.archive(), self.root / "missing", self.catalog, self.root / "out", "26.3", "new")
        self.assertFalse((self.root / "out/resources.json").exists())


if __name__ == "__main__":
    unittest.main()

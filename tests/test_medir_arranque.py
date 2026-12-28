import importlib.util
import unittest
from pathlib import Path

RUTA = Path(__file__).resolve().parent.parent / "obsidian" / "medir_arranque.py"
spec = importlib.util.spec_from_file_location("medir_arranque", RUTA)
medir = importlib.util.module_from_spec(spec)
spec.loader.exec_module(medir)

MUESTRA = """\
12-08 18:18:50.592 I/ActivityManager( 1935): Start proc 24001:dev.obsidian.android.debug/u0a246 for activity {dev.obsidian.android.debug/dev.obsidianreborn.android.LaunchActivity}
12-08 18:18:50.747 I/ActivityManager( 1935): Start proc 24050:dev.obsidian.android.debug:game/u0a246 for next-top-activity {dev.obsidian.android.debug/dev.obsidianreborn.android.ObsidianNativeActivity}
12-08 18:18:51.099 I/ActivityTaskManager( 1935): Displayed dev.obsidian.android.debug/dev.obsidianreborn.android.ObsidianNativeActivity for user 0: +518ms
12-08 18:18:51.200 I/RustStdoutStderr(24050): Obsidian 0.1.0
12-08 18:18:52.252 I/RustStdoutStderr(24050): Obsidian: loading screen shown after 1570 ms
12-08 18:18:54.144 I/RustStdoutStderr(24050): Obsidian: first frame after 132 ms
"""


class MedirArranque(unittest.TestCase):
    def test_fases_desde_el_toque(self):
        r = medir.analizar(MUESTRA)
        self.assertEqual(r["proceso_game"], 155)
        self.assertEqual(r["ventana_android"], 507)
        self.assertEqual(r["toque_a_pantalla_carga"], 1660)
        self.assertEqual(r["toque_a_titulo"], 3552)
        self.assertEqual(r["hasta_primer_frame"], 2944)
        self.assertEqual(r["pantalla_carga"], 1570)
        self.assertFalse(r["anr"] or r["crash"])

    def test_sin_titulo_no_inventa_fases(self):
        r = medir.analizar(MUESTRA.replace("first frame after", "otra cosa"))
        self.assertNotIn("toque_a_titulo", r)
        self.assertNotIn("hasta_primer_frame", r)


if __name__ == "__main__":
    unittest.main()

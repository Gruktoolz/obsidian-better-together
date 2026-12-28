# mojang-objects (descargas bajo demanda)
**Qué hace:** descarga de Mojang, por SHA-1, música e idiomas cuando se necesitan, y los enlaza al almacén compartido.
**Archivo:** `obsidian-client-core/src/mojang_objects.rs`.
**Pendiente:** reenganchar en `lang.rs` (idiomas), `audio.rs` y `sound_events.rs` (música) del Obsidian actual.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py mojang-objects` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m mojang-objects --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py mojang-objects --base <ref>` y `--aplicar`.

# branding (nombres)
**Qué hace:** en Android, las etiquetas de opciones quitan el prefijo de marca («Obsidian Graphics» → «Graphics») y otras menciones al nombre del juego se normalizan. Los créditos no cambian.
**Etiquetas de menú:** `branding::replaced(code)` cambia, solo en Android, las claves vanilla del menú (p. ej. `options.video` → «Gráficos y pantalla...») en español y en inglés; `branding::added(code)` añade las claves nuevas del menú semántico en todos los idiomas (inglés fuera de español). No son reemplazos de palabras: cambian la clave y no tocan valores ni claves guardadas.
**Idiomas:** `kept_language` (solo Android): `es_*` → `es_mx`, `en_*` → `en_us`; la lista de idiomas solo ofrece esos dos.
**Menú principal:** `title.rs` dice «Obsidian 26.3 (Rust)» en Android (un literal, no pasa por el idioma). **Archivo:** `obsidian-client-core/src/branding.rs` (con pruebas). **Enganche:** `lang.rs::set` (pasa el código de idioma).
**Ficha del orden:** [menu-semantico](menu-semantico.md).

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py branding` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m branding --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py branding --base <ref>` y `--aplicar`.

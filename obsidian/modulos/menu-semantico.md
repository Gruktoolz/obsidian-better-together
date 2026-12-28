# menu-semantico (orden del menú, Android)
**Qué hace:** en Obsidian Android, el menú principal agrupa las opciones por lo que la persona quiere configurar (orden de PROPUESTA_ORDEN_SEMANTICO): Gráficos y pantalla, Sonido y música, Controles, Accesibilidad, Interfaz y combate, Chat, Personaje, Multijugador, Idioma y fuente, Contenido, Herramientas, Créditos. Las páginas nuevas (Interfaz y combate, Contenido, Herramientas) y las extendidas (Personaje, Multijugador, Controles, Sonido, Chat) solo reorganizan filas existentes: cada opción conserva su identidad, valor, rango, default y dependencia. Escritorio no usa esta capa.

**Archivos propios:**
- `obsidian-client-render/src/options_ui/obsidian_menu.rs`: `enabled()` (Android con obsidian-extras; en pruebas, `force`), `main_entries`, `rows` (páginas compuestas y extendidas), y los grupos por página.
- `obsidian-client-core/src/branding.rs`: nombres por idioma (`replaced`, `added`) y `kept_language`.

**Enganches en Obsidian** (mínimos):
- `options_ui.rs`: variantes `Page::Interface`, `Page::Content`, `Page::Tools`; títulos; `list_rows` pasa por `obsidian_menu::rows` antes de `list_rows_engine` (el motor, sin cambios); la rejilla de la página principal usa `main_entries` en Android; `pvp_item_rows` (la fila de PvP extraída, mismo comportamiento).
- `options_ui_pages.rs`: `added_entries` visible al módulo.
- `lang.rs`: `load` y `available` aplican `kept_language` en Android; `bundled_code` lleva los variantes a `es_mx` / `en_us`.

**Periféricos:** `phone::inputs` (teclado, ratón, mando físicos; Kotlin `reportInputDevices` → JNI en `back_bridge.rs`). Controles muestra Ratón/Teclas/Mando y atajos de teclado solo con ese dispositivo; los valores guardados no cambian. Pantalla completa/exclusiva se ocultan en Android (`graphics_ui::shown`).

**Idiomas:** Obsidian ofrece `en_us` y `es_mx`. Los demás variantes de español (es_*) leen `es_mx`; los de inglés (en_*), `en_us`. Otros idiomas no cambian.

**Pruebas:** `every_setting_and_page_is_reached_from_one_place` (escritorio) y `every_setting_and_page_is_reached_on_the_semantic_menu` (Android, forzado). Mismo recorrido: cada opción en un solo sitio.

**Cómo añadir una fila a una página:** en `obsidian_menu.rs`, añadir el `Item` a la función de su página con `extra_pairs` (dos por fila); si es una sección nueva, añadir su clave a `branding.rs` (`added`).

**Pendiente (dato):** `tools/verify_localization.py` falla por la paridad de claves del menú radial, que no tiene traducción al español desde antes. Las claves sin traducción se ven en inglés.


## Widgets del HUD y textos (2026-11-12)
- **Un botón por widget** (`obsidian-client-render/src/obsidian_hud_menu.rs`): el motor lista cada widget como dos filas (interruptor y esquina). En el teléfono es **un** botón cuyo valor es su estado: *Desactivado → Arriba izq. → Arriba der. → Abajo izq. → Abajo der.* (toca para avanzar, mayús/atrás para retroceder). Los mismos dos campos cambian; solo cambia cómo se muestra y se recorre. Enganches: `lib.rs` (el `mod`), `extras.rs` (`Item::value` y `Item::cycle`, una guarda cada uno). Las esquinas ya no se listan (`obsidian_menu::interface`).
- **Lo que depende de un interruptor apagado se oculta** (no se atenúa): la mira personalizada apagada muestra solo su interruptor; al encenderla aparecen forma, tamaño, color…
- **Textos cortos y auditados:** `obsidian-client-core/assets/obsidian-lang/{es_mx,en_us}.json` (≈85 claves: subtítulos de los widgets, esquinas abreviadas, descripciones ≤92 caracteres sin «Obsidian»). Se aplican en `branding::apply` después de los textos del motor, así que los archivos de idioma de Obsidian no se tocan. Una prueba exige las mismas claves en ambos idiomas y el límite de longitud. Para corregir un texto: editar los dos JSON.
- **Pendiente de textos:** las 72 claves del menú radial del mando (`obsidian.radial.*`) y 12 de `obsidian.options.*` no tienen español (solo se ven con un mando conectado); `tools/verify_localization.py` las marca.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py menu-semantico` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m menu-semantico --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py menu-semantico --base <ref>` y `--aplicar`.

## 2026-11-15
- Sliders siempre dibujados (`settings_shell.rs`), sin la fila de desenfoque de fondo en Android (`options_ui.rs`, `obsidian_menu.rs`, `graphics_ui.rs::shown`; el motor no dibuja el desenfoque: `screen_backgrounds.rs`).
- **Zona segura** (`Graphics::safe_zone`, 0–20 %) y **Tamaño de F3** (`debug_size`, Auto o 1–8): `game/obsidian_zona_segura.rs` encoge menús y F3 hacia el centro dejando los fondos de pantalla completa; el toque se corrige con `screen_ui_cursor`.

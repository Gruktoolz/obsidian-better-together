# android-input (Atrás y teclado del sistema)
**Qué hace:** el botón y el gesto Atrás llegan como Escape (en el título, retrocede); el teclado del sistema escribe por la vía de texto de Obsidian (`ime_commit`) y borrar/Enter como teclas. Abre o cierra el teclado según haya un campo de texto (`sync_android_ime`).
**Archivo:** `obsidian-client/src/game/android_input.rs`.
**Enganches:** `game/window_handler.rs` (`user_event`, `about_to_wait`), `game/split.rs` y `game/loading_screen.rs` (reenvían `user_event`), `game/control.rs` (`control_key_down/up` visibles).

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py android-input` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m android-input --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py android-input --base <ref>` y `--aplicar`.

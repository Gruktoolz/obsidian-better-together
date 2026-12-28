# touch (controles táctiles de Obsidian)
**Qué hace:** joystick, botones (estilo Bedrock), mirar con sensibilidad por aceleración/distancia, gestos, toques y desplazamiento en menús, Close y Shift táctiles del inventario. En Android sustituye a los controles táctiles de Obsidian (`obsidian-client-render/src/touch.rs`, que queda sin usar).
**Archivos:** lógica pura `obsidian-client-input/src/touch.rs` + `touch/{layout,keyboard,chat_layout}.rs`; adaptador al juego `obsidian-client/src/game/touch.rs`; texturas `obsidian-client-render/src/touch_assets.rs`.
**Diseño guardado:** `touch::layout::FILE` en la carpeta del juego (base para la futura pestaña de personalización).
**Enganches:** `game.rs` (campos `touch`, `touch_pointer`, `android_*`), `game/window_handler.rs` (eventos Touch, botones del inventario), `game/pad/radial_play.rs` (dibujo), `game/pad_menu.rs` (`pad_typing` visible).
**Fuera por ahora:** cámara libre/hombro, editor de diseño, márgenes seguros (safe area), giroscopio.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py touch` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m touch --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py touch --base <ref>` y `--aplicar`.

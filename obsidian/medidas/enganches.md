# Enganches y riesgo (2026-11-12)
167 enganches en 61 archivos de Obsidian · base 5070174aef · 2209 commits de upstream.

Riesgo = enganches × commits de upstream sobre el archivo. Los de arriba son los que primero conviene quitar o proponer a Obsidian.

| riesgo | enganches | upstream | archivo | módulos |
|---:|---:|---:|---|---|
| 1188 | 12 | 99 | `crates/obsidian-client/src/game.rs` | activity-bridge, chat-teclado, controles-perfiles, entrada-fluida, obsidian-estado, phone-graphics, touch |
| 504 | 8 | 63 | `crates/obsidian-client-render/src/gfx.rs` | arranque-rapido, shaders-moviles |
| 198 | 11 | 18 | `crates/obsidian-client-render/src/options_ui.rs` | controles-perfiles, entrada-tactil, menu-semantico |
| 36 | 9 | 4 | `crates/obsidian-client/src/game/window_handler.rs` | android-input, controles-perfiles, entrada-tactil, estabilidad, precarga, touch |
| 32 | 4 | 8 | `crates/obsidian-client-render/src/lib.rs` | controles-perfiles, entrada-tactil, menu-semantico, touch |
| 32 | 2 | 16 | `crates/obsidian-client/src/game/control.rs` | android-input, shaders-moviles |
| 30 | 5 | 6 | `crates/obsidian-client/src/game/loading_screen.rs` | activity-bridge, android-input, estabilidad, touch |
| 28 | 7 | 4 | `crates/obsidian-client-render/src/graphics_ui.rs` | menu-semantico, perfiles-moviles, shaders-moviles |
| 18 | 2 | 9 | `crates/obsidian-client-render/src/gfx/surface_setup.rs` | arranque-rapido, entrada-fluida |
| 17 | 1 | 17 | `crates/obsidian-client/src/client_lib.rs` | entrada-tactil |
| 13 | 1 | 13 | `crates/obsidian-client-render/src/hud.rs` | controles-perfiles |
| 12 | 4 | 3 | `crates/obsidian-client-render/src/graphics.rs` | shaders-moviles |
| 12 | 2 | 6 | `crates/obsidian-client/src/game/packs.rs` | archivos |
| 12 | 2 | 6 | `crates/obsidian-client/src/game/options.rs` | controles-perfiles, shaders-moviles |
| 8 | 4 | 2 | `crates/obsidian-client/src/game/shader_packs.rs` | shaders-moviles |
| 7 | 1 | 7 | `crates/obsidian-client-render/src/spans.rs` | estabilidad |
| 7 | 1 | 7 | `crates/obsidian-client-render/src/settings_shell.rs` | menu-semantico |
| 5 | 1 | 5 | `crates/obsidian-client/src/game/native_shaders.rs` | shaders-moviles |
| 4 | 2 | 2 | `crates/obsidian-client-render/src/extras.rs` | menu-semantico |
| 3 | 1 | 3 | `crates/obsidian-client/src/title.rs` | estabilidad |
| 2 | 1 | 2 | `crates/obsidian-client/src/game/split.rs` | android-input |
| 2 | 1 | 2 | `crates/obsidian-client-render/src/options_ui_pages.rs` | menu-semantico |
| 2 | 1 | 2 | `crates/obsidian-client-render/src/gfx/flat.rs` | arranque-rapido |
| 1 | 1 | 1 | `crates/obsidian-shaders/src/lib.rs` | shaders-moviles |
| 1 | 1 | 1 | `crates/obsidian-client/src/game/pad_menu.rs` | touch |

Sin ningún cambio de upstream: 33 archivos (no cuestan nada hoy).

## Qué cabe en `obsidian-hooks` (registros que Obsidian ya ofrece)
- `lang`: ficheros de texto propios (claves nuevas; en una clave que ya tiene Obsidian gana la de Obsidian, así que no sirve para *sustituir* textos).
- `pages`: páginas nuevas de ajustes y filas en Extras sin tocar archivos del motor. Sirve para páginas que se *añaden*; no para *reordenar* el menú (lo que hace `menu-semantico`).
- `hud`: dibujar en las esquinas del HUD sin enganche (cabría un indicador, no los controles táctiles, que dibujan por todo el lienzo).
- `Hooks::started / frame / tick / activity`: arranque y bucle sin editar `window_handler.rs`: candidato para `precarga`, `entrada-fluida` y `obsidian_refresco`.
- No caben: reorden del menú, entrada táctil, controles de perfiles, chat sobre el teclado, gráficos del teléfono (cambian el comportamiento del motor).

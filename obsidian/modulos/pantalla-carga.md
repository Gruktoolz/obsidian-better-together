# pantalla-carga

## Qué hace
1. En Android, `Loading::about_to_wait` dibuja el primer fotograma de la pantalla de carga **antes** de `poll_menu_resources()`, evitando esperar la reconstrucción inicial de recursos del menú para mostrar imagen.
2. En `ui_theme::draw_boot`, en Android el primer cuadro es el violeta de la ventana (`#0E0A17`, `launcher_intro_background`) sin marca, texto ni consola: no hay pantalla de carga visible, solo el fondo hasta que sale el título.

## Piezas
- Enganches en `crates/obsidian-client/src/game/loading_screen.rs` y `crates/obsidian-client/src/ui_theme.rs`.

## Reaplicar tras actualizar upstream
Tres enganches en `obsidian/manifiesto.toml`; `python3 obsidian/verificar.py -m pantalla-carga` indica cuál falta o usar `exportar.py pantalla-carga`.

## Cómo quitarlo
Retirar los tres bloques `obsidian:hook pantalla-carga` de `loading_screen.rs` y `ui_theme.rs`.

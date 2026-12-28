# obsidian-estado (un solo punto de entrada de Obsidian en `game.rs`)
**Qué hace:** `game.rs` es el archivo de Obsidian más cambiado por upstream (≈100 commits en 2 semanas) y el que más enganches tenía (23). Ahora Obsidian entra por **tres líneas**: `include!("game/obsidian_mods.rs");` (declara todos los módulos `obsidian_*`, `android_input` y `phone_perf` de `game/`), el campo `obs: obsidian_estado::ObsEstado` en `Game` y su inicializador `obs: Default::default()`. Todo el estado de Obsidian dentro de `Game` (motor de perfiles, bandera del editor, calidad automática del teléfono, desplazamiento táctil del inventario) vive en `ObsEstado` (`game/obsidian_estado.rs`): se usa como `self.obs.perfiles`, `self.obs.phone_perf`…
**Añadir un módulo o un campo de Obsidian:** una línea en `game/obsidian_mods.rs` (o un campo en `ObsEstado`); **no se toca `game.rs`**.
**Archivos propios:** `game/obsidian_mods.rs`, `game/obsidian_estado.rs`.
**Enganches:** los tres de `game.rs` arriba; el resto de enganches de `game.rs` son llamadas dentro de funciones (se ven en `obsidian/parches/*.patch`).
**Notas:** `include!` en `game.rs` resuelve los `mod x;` relativos a `game/`. Cada módulo de Android se declara con `#[cfg(target_os = "android")]` dentro de `obsidian_mods.rs`; los demás compilan también en escritorio (`cargo check -p obsidian-client --no-default-features --bins`).

## Reaplicar tras actualizar upstream
Si `verificar.py` da FALTA en `game.rs`: `python3 obsidian/actualizar.py --reaplicar obsidian-estado` (o poner a mano las tres líneas de arriba cerca de `mod loading_window;` y en el struct/constructor de `Game`). Las llamadas `self.obs.…` ya están dentro de los archivos propios.

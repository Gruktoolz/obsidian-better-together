# activity-bridge (puente con Android)
**Qué hace:** arranca el motor dentro de la actividad: registra las partes de Obsidian (`obsidian_official::register`) y llama a `entry::main`, como el ejecutable de PC. Da el bucle de eventos de la actividad, la carpeta de la instancia elegida, los recursos por versión, JNI del lanzador (recursos, Atrás, teclado, giroscopio, térmico, ADPF).
**Archivos:** `crates/obsidian-android/` (JNI, `android_main`), `crates/obsidian-client/src/android.rs`, `src/android/{storage,input_state}.rs`.
**Enganches:** `obsidian-client/src/lib.rs` (`deny(unsafe_code)` + `#[allow(unsafe_code)] mod android`, `launch_args()`), `game.rs::new_event_loop`, `game/window_handler.rs` (suspend/resume/touch), `game/loading_screen.rs`, `game/split.rs`, `game/resource_loader.rs`, `game/no_resources.rs`, `obsidian-game/Cargo.toml` (sin mandos en Android).
**Ojo al sincronizar:** si Obsidian cambia `entry`, `window_handler` o el bucle de eventos.

**Arranque de audio:** `audio::prewarm()` (llamada en `android::run`) abre y suelta un flujo silencioso en un hilo aparte para que la apertura real, en el hilo que dibuja, no pague ~3 s (medido en el registro del POCO el 2026-11-11; el efecto del precalentamiento aún no está medido).

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py activity-bridge` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m activity-bridge --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py activity-bridge --base <ref>` y `--aplicar`.

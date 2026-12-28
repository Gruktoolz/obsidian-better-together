# reportes (datos que faltaban en los informes)
- **FPS y p95 vacíos en los 200 informes:** nada escribía `diagnostics/performance.json` ni la línea `OBSIDIAN_PERF` que lee el lanzador. `game/obsidian_informe.rs` lo escribe cada segundo (FPS, p95 de los tiempos de fotograma, `playing`/`menu`, distancia, backend, GPU y driver; estos vienen de `phone::note_adapter`, llamado en `surface_setup.rs`).
- **`exit_unmatched` (73 de 200):** el lanzador cerraba el intento en cuanto el juego quitaba su marca de «en ejecución», antes de que Android registrara la salida del proceso. `diagnostics/ExitWait.kt` espera hasta 4 s a ese registro.
- No son de Obsidian: «narrator: Unsupported platform android» (cliente Java vanilla 1.12+) y «Services public key» (solo servidor dedicado).

## Reaplicar tras actualizar upstream
- `python3 obsidian/verificar.py -m reportes --sugerir`.

## Perfil de GPU (esquema 2, 0.6.0-beta.3.34)
El juego escribe `diagnostics/gpu-profile.json` cada 10 s (`phone.rs`: notas; `obsidian_informe.rs`: archivo). Lleva:
- `caps`: GPU, límites, ids de fabricante/dispositivo, compresión de texturas (ASTC/ETC2/BC), funciones.
- `shader_pack`: nombre, SHA-256 del contenido (no de fechas), bytes, manifiesto y las opciones que eligió el jugador; `resources`: packs de recursos, upscaling, FXAA/TAA, perfil automático.
- `samples`: tres ventanas de 12 s (menú a los 20 s, mundo a los 90 s y a los 300 s): fps, p50/p95/p99, dibujos, VRAM, cuello de botella (`gpu` si los pasos suman ≥75 % del fotograma) y tiempos por paso, con el pack medido (`obsidian_medicion.rs`).
- `shader_builds` / `shader_failures`: programas, ms y notas del compilador, y el error de los packs que no cargaron.
- `fallbacks`: cuándo el motor cayó a un modo menor (`obsidian_gpu.rs`).
`Diagnostics.kt` lo pasa al resumen de la hoja (`gpu_caps`, `gpu_samples`, `shader_pack`, `shader_builds`, `shader_failures`, `engine_fallbacks`, `graphics_settings`, `last_stage`, `last_shader_pack`; las dos últimas vienen de `performance.json`, que se reescribe cada segundo: tras un cierre dicen dónde estaba el juego). El envío sigue siendo solo con permiso del jugador. El pack se obtiene del índice del proyecto por nombre/huella.

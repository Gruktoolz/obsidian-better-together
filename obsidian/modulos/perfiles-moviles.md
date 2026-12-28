# perfiles-moviles (perfiles de rendimiento por gama + «Reset to Recommended»)
**Meta (North Star):** Ultra a 60 FPS sostenidos en la tablet (SM-X110); en cualquier móvil, 60 como mínimo con los ajustes recomendados de su gama.

## Qué hace
- `phone::apply_recommended` (en `phone.rs`, archivo propio de Obsidian): aplica, según `DeviceTier` (Low <3,5 GB o Android <11; Mid; High ≥5,5 GB y Android ≥12), la mirada de Ultra con las distancias y presupuestos que esa gama sostiene: Low = Balanced con distancia 8, hojas rápidas, mipmaps 2; Mid = Ultra con distancia 16/8 y nubes apagadas; High = Ultra con distancia 20/10 y nubes rápidas. Siempre: `chunk_updates 24`, `upload_budget 4096 KiB`, FPS sin tope, y **calidad automática, guardia térmica y perfil automático de shaders activados**. La calidad automática (`phone_perf.rs`, `STEPS`) baja primero la resolución (lo que menos se nota) y luego la distancia.
- **Botón «Reset to Recommended»** (Gráficos → General, solo Android): llama a `apply_recommended`. No es un preset (no pone «Custom» por sí solo) y no toca el resto de opciones.
- **Migración** (`phone::migrate_profile`, llamada al cargar ajustes): una vez por instalación (marcador `phone-profile-1` en la carpeta del juego) activa los tres interruptores automáticos que instalaciones anteriores guardaron en `false`; quien los apague después los conserva apagados.

## Medido (SM-X110, `obsidian/medir_fps.py`, mundo asentado: sin chunks pendientes)
- Ultra, 24 chunks, **quieto**: 61 FPS, GPU 13–14 ms (pasada World 8–9 ms): sin margen.
- Mientras se cargan chunks (vuelo): 16–23 FPS, GPU 35–57 ms y CPU 20–23 ms: es lo que cubren la distancia menor, los presupuestos de carga y la calidad automática.
- Palancas de coste por píxel medidas (sin asentar, orientativas): hojas con recorte (~13 ms de la pasada World) y reescalado Performance (World 37 → 14 ms); nubes, AO, mipmaps y HDR no pesan.
Las cifras previas al asentamiento sobrestiman el coste: la herramienta ya espera a `pending_chunks == 0`.

## Resultado del perfil recomendado (SM-X110, Mid, mundo asentado, `fps-mid-recomendado.json`)
| Escena | Antes (Ultra, 24 chunks) | Con «Reset to Recommended» (16/8 + calidad automática) |
|---|---|---|
| Vuelo cargando chunks | 16 FPS, GPU 35–57 ms | **57 FPS**, p50 16,7 ms, GPU 15,5 ms |
| Quieto | 61 FPS (GPU 13–14 ms, sin margen) | 57 FPS, p50 17,5 ms |
Aún no son 60 sostenidos: p95 22 ms (GPU p95 19,6 ms). Siguiente: margen de GPU (el total, 15,5 ms, no cuadra con la pasada World, 4–8 ms) y picos de CPU al cargar chunks (p99 32 ms).

## Reaplicar tras actualizar upstream
`python3 obsidian/verificar.py -m perfiles-moviles`. Huella en upstream: una línea en `Settings::load`, una variante `H::RecommendedReset` y cuatro puntos en `graphics_ui.rs`. Probar con `python3 obsidian/medir_fps.py -s <serie> --solo-quieto`.
**Pendiente:** validar los valores del perfil Mid con vuelo asentado; textos del botón solo en inglés (Gráficos de Obsidian no está traducido).

## Escala de resolución de shaders por nivel (2026-11-11)
`shader_resolution_scale` (resolución a la que dibuja el mundo con un pack activo) ya no es 70 fijo en Android: **Low 50, Mid 60, High 70** (`graphics.rs`, enganche `shaders-moviles`). No arregla por sí solo shaders pesados como Aurora (~2 FPS en Mali): reduce el coste por píxel, no el número de pasos.

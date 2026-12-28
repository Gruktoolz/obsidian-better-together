# phone-graphics (optimizaciones para teléfono)
**Qué hace:** detecta la gama del teléfono; en el primer arranque aplica valores por gama (distancia 12/10/8, FOV 90, sin tope de FPS, nubes, subida de chunks limitada); calidad automática: baja la escala de resolución de Obsidian y luego la distancia para mantener FPS estables, y baja antes de que el teléfono se caliente.
**Archivos:** `obsidian-client-render/src/phone.rs` (gama, valores, interruptores `phone::switches`), `obsidian-client/src/game/phone_perf.rs`.
**Enganches:** `settings.rs::load` (primer arranque), `game.rs` (campo `phone_perf`, llamada por segundo), `client_lib.rs` (reexporta `phone`).
**Pendiente:** página de ajustes vía `obsidian_hooks::pages` + `settings` (archivo propio), ADPF por fotograma, perfil móvil de shaders.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py phone-graphics` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m phone-graphics --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py phone-graphics --base <ref>` y `--aplicar`.

## 2026-11-15: filosofía de los valores por defecto (CAMBIADA el 2026-12-13, ver abajo)
Nada baja la calidad ni limita los FPS sin que el jugador lo pida: calidad automática, guardia térmica, perfil de shader, modo bajo consumo y shader al 70 % apagados; VSync apagado y sin tope de FPS; opciones visuales en su valor de fábrica; auto salto activado; sin desenfoque de menús. Migraciones `phone-profile-6` y `-7`.
**Excepción: poca RAM** (`phone::low_ram_device`, menos de 4 GiB (los «4 GB» reales tienen 3,5–3,9); Android 10 con 2 GB): conserva el perfil ligero (`lean_visuals`: distancia 6, sin sombras ni nubes), los interruptores automáticos, el tope de LOD de 128 y el tope de mapas PBR y de arenas por RAM. El tope por RAM ya no depende del modo bajo consumo.
Menú: sliders siempre visibles; fila de desenfoque eliminada; «Zona segura» y «Tamaño de F3» (menus y F3 solamente); árbol de LOD de vuelta (LOD Distance, Far Detail, BlueMap).
**Probar la poca RAM en un teléfono grande:** `adb shell setprop debug.obsidian.ram_gib 2` y reiniciar el juego (`phone::simulated_ram_gib`); el registro dice «simulating a phone with 2 GiB». `adb shell setprop debug.obsidian.ram_gib ""` lo quita. Solo cambia las rutas de memoria (topes de mapas PBR y arenas, LOD, terreno en una pasada, interruptores automáticos al reparar); el perfil ligero de primer arranque solo se aplica con datos nuevos.

## 2026-11-15: límite de RAM (`Graphics::ram_limit`, fila «RAM Limit» en Rendimiento, Android)
Slider: Off, 1, 1.5, 2, 3, 4, 6, 8 GB. Con un límite: (1) las protecciones van por el menor de la RAM del teléfono y el límite (`phone::effective_ram_gib`: tope de mapas PBR, paso de crecimiento de arenas, tope de LOD, perfil ligero, terreno en una pasada); (2) el presupuesto de texturas de bloques baja (96 MiB hasta 1,5 GB, 128 hasta 2, 192 hasta 3; `limited_texture_budget`); (3) la protección de memoria baja un paso de calidad cuando el tamaño residente del propio juego pasa del 85 % del límite (`memory_pressure`, por calidad automática, que el slider activa); el límite cuenta como modo bajo consumo. No es un tope duro: Android no deja fijar uno desde la aplicación; es una guía de las protecciones. Una carga de mundo ya empezada no cambia su presupuesto de texturas hasta recargar recursos.

## Medido con 2 GiB simulados (POCO F6 Pro, 8 GB, release, 2026-11-15)
`debug.obsidian.ram_gib=2`, mundo cargado, quieto y recorrido: 61 FPS, p99 25 ms (escalera automática 40→45→60 en marcha), sin errores ni cierres. Memoria del proceso `:game` con el mundo: PSS 1,57–1,84 GB (heap nativo ~0,49 GB, gráficos ~0,79 GB, swap 0,2–0,4 GB). **Es mucho para un teléfono real de 2 GB**: la simulación no cambia la memoria libre real, así que la protección `memory_pressure` no actúa aquí, y los ajustes ya guardados no pasan por el perfil ligero de primer arranque. Falta probar en un equipo real de 2 GB con datos nuevos (perfil ligero, distancia 6) o con el límite de RAM en 2 GB.

## 2026-11-15: topes de memoria en uso (`phone::capped_distance`, `limited_texture_budget`)
Un teléfono con menos de 2,5 GiB (propios o por el límite de RAM) dibuja hasta 6 chunks, con menos de 4 GiB hasta 8, y el presupuesto de texturas de bloques baja (96/128/192 MiB según la RAM); los ajustes guardados no cambian. Se aplica en `render_settings.rs`, `world_loading.rs` e `integrated.rs`. Motivo: con 2 GiB simulados el proceso llegó a 2,3 GB de PSS a distancia 12 (heap nativo 0,92 GB, memoria gráfica 0,87 GB).

## Medido con el perfil `obsidian` (LTO completo), mismo mundo, POCO F6 Pro (2026-11-15)
Mundo guardado con un pack de shaders y PBR pesado, ajustes del usuario (distancia 12), calidad automática apagada de fábrica:
| | FPS | PSS `:game` | Gráficos | Heap nativo |
|---|---|---|---|---|
| Normal (8 GB) | 31 | 2,20 GB | 1,37 GB | 0,38 GB |
| 2 GiB simulados (distancia 6, texturas 128 MiB, tope de mapas PBR, calidad automática activa) | 38–40 | 1,61–1,66 GB | 0,85–0,88 GB | 0,47 GB |
Los topes de poca RAM bajan ~0,55 GB (−26 %) y la memoria gráfica un 36 %, pero 1,6 GB sigue siendo alto para un teléfono real de 2 GB: ese caso mide un mundo con shader y PBR, que un 2 GB no arrancaría con el perfil ligero de primer arranque (sin shader). Los 31 FPS «normal» son el costo del pack con calidad automática apagada, no un fallo de la compilación. Herramientas: `entrar.sh` y `medir.py` ahora aceptan la actividad al frente (`topResumedActivity`) cuando `mCurrentFocus` es nulo.
**Sin packs de shaders en poca RAM** (`phone::no_shader_packs`, menos de 2,5 GiB propios o del límite de RAM): `shader_packs::picked_pack` devuelve «ninguno»; el ajuste guardado no cambia.

## Medido con 2 GiB simulados y sin pack de shaders (`no_shader_packs`), mismo mundo y POCO (2026-11-15)
61 FPS (p50 16 ms, p95 16 ms, p99 33 ms); RSS `:game` 1,16 GB (antes 1,48–1,52 GB), memoria gráfica 0,42 GB (antes 0,85–0,88; normal 1,37), heap nativo 0,56 GB; PSS 1,55 GB (cuenta la memoria gráfica del driver y el swap). Sigue por encima del objetivo (~1,2 GB de PSS) para un equipo real de 2 GB; el heap nativo viene del resource pack del mundo de prueba (VibrantPBR) y los datos de chunks. Los topes se deciden por la RAM total del dispositivo (`MemTotal`) o el límite de RAM; solo la protección de presión de memoria mira la RAM libre.

## Fase 0: línea base (POCO F6 Pro, perfil `fast`, ajustes fabulosos con distancia alta, mismo mundo; 2026-11-15)
Con `OBSIDIAN_GPU_PASSES=1` y `OBSIDIAN_SPIKES=6` (ver `herramientas.md`):
| | FPS | GPU «World» | Efectos de pantalla | HUD | PSS | Gráficos | Heap nativo |
|---|---|---|---|---|---|---|---|
| Normal (8 GB) | 31 | 30,1 ms | 0,64 ms | 0,23 ms | 3,69 GB | 1,51 GB | 1,23 GB |
| 2 GiB simulados (distancia ≤ 6, sin shader) | 58 | 16,2 ms | 0,61 ms | 0,24 ms | 2,22 GB | 0,56 GB | 1,21 GB |
**Conclusión:** con ajustes altos el fotograma está limitado por la GPU (el pase World es casi todo el tiempo); la CPU gasta ~5–10 ms por fotograma (renderer 5 ms de CPU, el resto espera a la GPU) y el tick del servidor con 839 mobs 16–20 ms. Lo que más FPS da es recortar trabajo de GPU en el pase World (geometría lejana, relleno); PGO y los recortes de CPU ayudan sobre todo a equipos con CPU floja. El heap nativo de 1,2 GB no baja con la distancia de dibujo simulada: viene de otra parte (resource pack, datos de chunks del servidor integrado, LOD) y es lo que hay que revisar para 2 GB.

## 2026-11-15: subida de chunks por tiempo en Android — probada y NO incluida
Se probó aplicar el tope de tiempo de subida (`AUTO_UPLOAD_TIME` 2 ms / 6 ms mientras llega el terreno) también con los topes por cantidad (24 chunks, 4 MiB) en Android (`world_update.rs`, `let auto = !budgeted || cfg!(target_os = "android")`). Sin crashes, pero con los ajustes pesados del usuario la GPU limita (27–33 FPS) y la prueba no mostró diferencia medible; sin beneficio demostrado no se incluye. Reintentar con una medición de los tirones (p99) durante la carga del mundo.
**Descartado con datos:** recortar las texturas animadas (el pase «Animated sprites» cuesta 0,05 ms de GPU en el POCO; ganancia nula).

## 2026-12-13 (0.7.0-beta.5): el valor por defecto vuelve a sostener los FPS
Decisión del usuario: la configuración por defecto debe garantizar calidad visual y FPS, en general y con shaders. `phone::balanced_automatics` (antes `no_automatic_downgrades`, que hacía lo contrario) deja **activados** calidad automática, guardia térmica y perfil automático de shaders, con la resolución de shader al 70 %; el modo bajo consumo solo en teléfonos de poca RAM. Se aplica en el primer arranque (`minimal_profile`), con «Reset to Recommended» y una vez a las instalaciones existentes (`phone-profile-9`); quien apague un interruptor después lo conserva apagado. La calidad automática solo baja mientras los FPS están bajo su meta, así que con un teléfono que sobra mantiene la imagen entera. Con la calidad automática bajando, las sombras se redibujan menos veces (`auto_shadow_rate`). Sin probar en el teléfono.

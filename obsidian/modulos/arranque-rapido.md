# arranque-rapido (arranque en frío rápido en Android)
**Meta del proyecto (North Star):** 60 FPS en gráficos Ultra en dispositivos de gama media como la Samsung SM-X110 (Mali-G57 MC2, 4 GB). Este módulo cubre solo el arranque; los FPS en partida son trabajo aparte (ver `shaders-moviles`, `phone-graphics`).

**Medido** con `python3 obsidian/medir_arranque.py` en la SM-X110, arranque en frío (`force-stop`, `ObsidianNativeActivity` directo), mediana de 3:

| Fase | Antes | Reutilizando layouts | + caché de pipelines en disco |
|---|---|---|---|
| Pantalla de título | 4920 ms | 5360 ms | 2007 ms |
| Renderer del mundo listo | 10008 ms | 7321 ms | 3845 ms |
| Traspaso lanzador→juego | 4623 ms | 2369 ms | 1992 ms |
| **Hasta el primer fotograma** | **12669 ms** | **9106 ms** | **5433 ms** |

Líneas base en `obsidian/medidas/{antes,despues-reuse,despues-cache-disco}.json`. La primera vez tras instalar (caché vacía) tarda ~9 s; el resto ~5,4 s. Sin ANR en las 3+3 medidas.

## Qué cambió (dos causas, dos arreglos)
1. **Reutilización de pipelines rota** (`gfx/reuse.rs` ya existía en upstream: la pantalla de arranque, la del título y la del mundo construyen un renderer cada una sobre el mismo dispositivo). `Flat::new` creaba `draw_layout` y su layout de pipeline directo en el dispositivo: ids nuevos en cada renderer, así que la clave de los 17 pipelines de terreno que los nombran nunca coincidía y se recompilaban (1,5 s cada vez, dos veces). Ahora pasan por `kept` (`flat.rs`, parámetro `kept: &reuse::On`). Resultado: 85 aciertos, 0 fallos en las reconstrucciones; 2,4 s → 0,8–1,0 s.
2. **Caché de pipelines del driver en disco** (`gfx/pipeline_disk.rs`, solo Android + Vulkan + `Features::PIPELINE_CACHE`): `Reuse::open_disk` la abre una vez, `On::create_render_pipeline` la pasa en `descriptor.cache`, `Reuse::finish` la guarda si hubo compilaciones nuevas. Archivo: `<OBSIDIAN_HOME>/cache/wgpu_pipeline_cache_vulkan_<vendor>_<device>_<driver>.bin` (~700 KB). Si el driver la rechaza (actualización del sistema) arranca vacía (`fallback: true`). La llamada `unsafe` vive en `obsidian-hdr` (`pipeline_cache`) porque `obsidian-client-render` usa `#![forbid(unsafe_code)]`.

`reuse.rs` imprime por renderer `reuse stats … make N us, hits H, misses M`: es la señal que lee la herramienta; si `misses` vuelve a salir >0 en una reconstrucción, hay un layout nuevo fuera de `kept` (buscar el `create_bind_group_layout`/`create_pipeline_layout` que no pasa por `kept`).

## Cómo medir (sin razonar sobre logs)
```
python3 obsidian/medir_arranque.py -n 3 --comparar despues-cache-disco     # exit 1 si el arranque o el traspaso empeoran >10 %
python3 obsidian/medir_arranque.py --apk <apk> --guardar <nombre>          # instala, mide y guarda línea base
```
Regla: cada cambio que toque `gfx.rs`, `reuse.rs`, `loading_*`, `resource_loader` o el audio se mide con esto antes de commitear; no se interpretan logcat a mano.

## Reaplicar tras actualizar upstream
`python3 obsidian/verificar.py -m arranque-rapido` (cada `FALTA` es un enganche) o `exportar.py arranque-rapido --base <ref>` y `--aplicar`. Los enganches son pequeños: parámetro `kept` y dos llamadas en `flat.rs`/`gfx.rs`, tres líneas en `reuse.rs`, una en `surface_setup.rs`, el `mod`. Si upstream ya reutiliza esos layouts, retirar el parámetro y quedarse con `pipeline_disk.rs`.
**Precalentamiento (`obsidian_prewarm.rs`):** al terminar los recursos, un hilo carga `vanillagen::shared_data` (worldgen, 0,85 s) para que «Un jugador» ya lo encuentre en caché. La precarga completa con el lanzador está diseñada y bloqueada por 3 hallazgos: ver `estabilidad.md`.
**Pendiente (no hecho):** el renderer del mundo aún cuesta ~1 s por reconstrucción (texturas y HUD); `load core tables` ~1,6 s; el audio real tarda ~1,4 s tras el traspaso aunque el precalentamiento ya lo abre en 54 ms; no se ha investigado la trabada de la selección de mundos.

## Caché de pipelines también para shaders nativos (2026-11-11)
Los pipelines de un pack `.hshader` (`native_*.rs`) se creaban con `cache: None`: cada arranque recompilaba todo en el hilo principal (Aurora: 23 s en Mali-G57, ANR). Ahora usan `pipeline_disk::shared()` (la misma caché del driver en disco) y `save_shared()` la guarda tras construir el pack. La primera vez sigue compilando (el escudo de entrada evita el aviso «no responde»); las siguientes leen de disco. Pendiente: construir el pack en un hilo propio (como `load_shader_pack` hace con los `shaders/`).

## Medición en la base beta.3.1 (2026-12-08)
`python3 obsidian/medir_arranque.py -s <serie> -n 3` arranca en frío por el camino real del icono (`LaunchActivity`, paquete `dev.obsidian.android.debug`) y mide desde el toque: `proceso_game`, `ventana_android`, `toque_a_pantalla_carga` y `toque_a_titulo` (la cifra que importa), además de las fases del motor. La línea base `obsidian/medidas/base-beta3-poco.json` (POCO X7, mediana de 3): toque→título 4398 ms, pantalla de carga a 1939 ms, ventana de Android a 492 ms. El paso por Kotlin (`proceso_game`) cuesta ~135 ms: el tiempo está dentro del motor. El nombre de paquete viejo (`dev.obsidianreborn.android.debug`) impedía medir; corregido también en `anr_resumen`, `probar_contenido`, `medir_flujo`, `medir_fps` e `instalar`. Prueba: `tests/test_medir_arranque.py`.

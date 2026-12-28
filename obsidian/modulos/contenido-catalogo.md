# contenido-catalogo (qué del catálogo de Obsidian se puede descargar en Android)
El lanzador lee `https://obsidian-rust.github.io/obsidian-mods/index.json` (`AddonManager.loadRegistry`). **Medido (2026-11-11): 166 proyectos** y el lanzador solo listaba los 14 de tipo `mod` (.hmod) y `resourcepack` (.zip).
| Tipo | Cantidad | Estado |
|---|---|---|
| `mod` / `resourcepack` | 12 + 2 | ya se descargaban |
| **`shader`** (`.hshader`, API de shaders 0.1/0.2, WGSL) | 13 | **habilitado**: descarga verificada (hash/firma), validación del `.hshader`, instalación administrada en `shaderpacks/`; se elige en Gráficos › Shaders |
| `native-mod` (`.hnmod`, código Rust compilado contra el motor, `api: native-1/<hash>/<hash>`) | 138 | **no viable al vuelo en Android**: el escritorio los compila con cargo; haría falta compilarlos dentro del APK en tiempo de build |
| `modpack` | 1 | depende de `native-mod` |
Reaplicar tras actualizar upstream: `verificar.py -m contenido-catalogo`. Pendiente: probar un `.hshader` en la Mali (BSL falla por `TooManyGroups`; los nativos de Obsidian pueden no tener ese límite) y decidir si se compilan mods nativos escogidos dentro del APK.

## Shaders del catálogo en GPU Mali (prueba 2026-11-11, SM-X110 / Mali-G57)
- `aurora-5.9.3.hshader` (WGSL nativo) **sí corre** en Mali, sin el `TooManyGroups 6>4` que rompe BSL; se ven sombras, luz volumétrica, bloom y reflejos.
- Rendimiento a calidad por defecto: **~2 FPS** y 23,5 s de compilación de pipelines. Inusable sin un perfil ligero (resolución interna menor, menos pasos).
- Pendiente: perfil automático «ligero» para shaders en GPU de gama media/baja (por `phone::` tiers) y caché de pipelines ya activa (`pipeline_disk.rs`) para la segunda vez.

## Fichas completas y escudo fiable (2026-11-11)
- `RegistryContent` guarda `description`, `authors` y `tags` del catálogo; la ficha los muestra (con scroll) en vez del resumen de una línea; la tarjeta permite 2 líneas de nombre y 3 de resumen.
- `sin-aviso-anr`: si la ventana del juego aún no tenía token al pedir el escudo, no se mostraba y nunca se reintentaba (ANR visto en el POCO a las 17:54); ahora reintenta cada 100 ms mientras dure el bloqueo.
- Nota de pruebas: MIUI mata el proceso del juego con «SwipeUpClean»/«OneKeyClean» (ocupa ~2,5 GB) si se desliza la app en Recientes; no es un fallo del juego.

## Mods de contenido sin código (2026-11-11)
`validateAndReadModZip` exigía `mod.wasm` a todo `.hmod`: **11 de los 12 mods del catálogo** (api 0.2: bloques, ítems, datos) no llevan código y se rechazaban con «falta el componente mod.wasm». El motor sí los admite (`obsidian-mods/manifest.rs`: sin código vale si declara la capacidad `registries`); el launcher ahora hace lo mismo. Probado en el POCO: `additional_lights` se descarga e instala.

## Herramientas reutilizables (2026-11-11)
- `python3 obsidian/certificar.py [--tipo ...] [--id ...]`: descarga cada elemento del catálogo, comprueba sha256, tamaño y revocados, y valida su estructura con las reglas del launcher y del motor. Lo que pasa se guarda en **`~/Obsidian-Mods/certificados/<tipo>/`** (+ `certificados.json`); el resumen va a `obsidian/medidas/certificacion.json`. Primera pasada: 12 mods, 13 shaders, 2 texturas y 137 mods nativos certificados; 1 nativo revocado por el catálogo. Sin red ni razonamiento: solo Python.
- `python3 obsidian/probar_contenido.py -s SERIAL [--ids ...]`: en un teléfono con build debug instala por id (`storage/DebugRegistry.kt`, solo si la app es depurable), activa, arranca el mundo y resume cuántos mods cargó el juego, avisos, ANR y caídas.
- Límite de archivos por mod subido de 2000 a 10 000 (`voltz` tiene 2040).
- Defensa: al recibir «Jugar» desde una precarga el juego relee `obsidian-mods.txt` (`obsidian_prewarm.rs`); un proceso oculto con la lista antigua la volvía a escribir encima y dejaba solo 2 de 11 mods activos.
- Hallazgo: varios mods de «assets» necesitan su mod nativo compañero (`deepbore_quarry_native`, `wayfarer_stones_native`): el juego lo avisa en el chat. Son justo los nativos que hay que compilar.
- Causa raíz del «solo 2 de 11 mods activos»: el juego precargado (oculto) guardaba su `obsidian-mods.txt` antiguo encima del que el launcher acababa de escribir. `ModList` guarda ahora su línea base al leer y `save` **solo escribe si el jugador cambió algo** (`mod_list.rs`, prueba `saving_without_a_change_keeps_what_the_launcher_wrote`). La relectura al «Jugar» queda como segunda defensa.
- **Teclas por mod:** `python3 obsidian/documentar_teclas.py` genera `obsidian/medidas/mods-teclas.md` (tabla) y `~/Obsidian-Mods/teclas.json`: teclas reasignables (`native_mod_key`), teclas fijas en el código y botones de ratón extra de cada mod certificado, sin contar golpear/usar. Primera pasada: 149 mods, 57 con teclas. Pendiente (solo documentado, no resuelto): cómo alcanzar esas teclas en táctil y qué hacen golpear/usar dentro de cada mod.

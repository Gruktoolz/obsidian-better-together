# estabilidad (paradas, cierres y teclado en Android)
**Meta:** que el juego no se congele ni se cierre, y que las pantallas de carga sean mínimas (North Star: ver `arranque-rapido`). Aquí viven el detector de paradas, la herramienta de recorrido y los arreglos de estabilidad.

## Detector de paradas (`crates/obsidian-client/src/obsidian_stall.rs`)
Un hilo vigila el latido del bucle principal (`beat()` en cada `about_to_wait`, de la pantalla de carga y del juego; `sleeping()` cuando la app está en segundo plano a propósito). Si pasan >250 ms escribe `Obsidian: main thread stalled N+ ms (after <último paso de arranque>)` y al volver `... resumed after N ms`. La fase sale de `spans::startup::last()` (último `step`/`mark` de arranque: un enganche de 2 líneas en `spans.rs`). Android considera «no responde» a partir de 5000 ms; se detecta desde 250.

## Herramienta: `python3 obsidian/medir_flujo.py [-n N] [--pantallas]`
Recorre en el dispositivo menú → Un jugador → primer mundo → Jugar, y resume por recorrido: segundos de cada paso, paradas del hilo principal con su fase, ANR, cierre propio del juego (`finish` con `app-request`), proceso muerto y si el pack de shaders falló por `TooManyGroups`. exit 1 si hay ANR, cierre o una parada ≥1000 ms. Usa fracciones de pantalla (1340x800). Regla: tras cualquier cambio de carga o de pantallas, correrla antes de commitear.

## Arreglos
- **Teclado automático (`title.rs::enter_singleplayer`):** vainilla enfoca la búsqueda al abrir «Seleccionar mundo»; en Android eso abría el teclado del sistema sobre la lista y tapaba «Jugar» y «Atrás» (con salidas accidentales al intentar cerrarlo). Ahora la búsqueda no tiene foco en Android hasta que el jugador toca el campo.
- **«window closed» (`loading_screen.rs::about_to_wait`):** con la app en segundo plano antes de tener ventana, la carga llegaba a `finish()`, no encontraba la ventana y terminaba con el error fatal (crash reports de 13:55–13:58 del 2026-11-11). Ahora, sin ventana en Android, el bucle espera; los hilos de carga siguen y el traspaso ocurre al volver. Probado mandando la app al fondo a los 0,4, 1,2 y 2,5 s de la carga: sobrevive y llega al primer fotograma.

## Medido (SM-X110, flujo completo, 2 recorridos)
Lista de mundos: 0,9 s → 0,1 s tras el precalentamiento (`arranque-rapido`, `obsidian_prewarm.rs`); entra al mundo en ~0,8 s; sin ANR ni cierres.

## Pendiente / hallazgos que no se han arreglado
- **El pack BSL no funciona en esta GPU:** `TooManyGroups { actual: 6, max: 4 }` en los 22 programas (la Mali permite 4 grupos de enlace; el pack pide 6). Resultado: «0 programs» y 1,8 s de compilación inútil al entrar a un mundo. Hace falta fusionar grupos de enlace o descartar el pack antes de compilar; sin eso no hay shaders en esta clase de GPU.
- Quedan 2 paradas ≥1 s durante el arranque (traspaso a juego, reconstrucción del renderer del mundo): son la carga, no un congelamiento a mitad de partida.
- **Precarga completa con el lanzador (pedida por el usuario), NO implementada**: arrancar `ObsidianNativeActivity` a escondidas al abrir el lanzador y traerla al frente al pulsar Jugar (`REORDER_TO_FRONT` ya se usa). Bloqueos medidos en el código: (1) la cuenta y el skin se escriben en `launch.json` justo antes de Jugar (`writeLaunchSession`) y `Options::read()` consume el archivo de sesión de un solo uso; (2) `ObsidianNativeActivity.onCreate` convierte `--skin/--skin-model` en variables de entorno y reescribe `launch.json` (`adaptLaunchArguments`); (3) `GameInstanceStore.recordRunning` y `PlayAttemptTracker` marcan «juego en marcha» desde `onCreate`, y el lanzador cambia su flujo si hay instancia viva. Diseño: marcador `prewarm` en la carpeta del juego; Rust vuelve a leer `Options` en `Loading::resumed` si `launch.json` es posterior al arranque; Kotlin repite `adaptLaunchArguments` en `onNewIntent`; el lanzador trata la instancia precalentada como «no iniciada». Criterio de aceptación: `medir_arranque.py` con el menú a <1 s tras pulsar Jugar y la cuenta correcta en `logged in`.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py estabilidad` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m estabilidad --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py estabilidad --base <ref>` y `--aplicar`.

## 2026-11-15: avisos de memoria del sistema (`onTrimMemory`)
`ObsidianNativeActivity.onTrimMemory` pasa el nivel al motor (`NativeBridge.reportTrimMemory` → `phone::report_trim`): desde RUNNING_LOW (10), o en segundo plano (40+), mimalloc devuelve sus páginas libres al instante (`obsidian_threads::trim_heap`, `mi_collect(true)`) y el juego cuenta como corto de memoria durante 30 s (`phone::memory_pressure`, que baja un paso de calidad si la automática está activa). La protección por RAM libre también llama a `trim_heap` al actuar. mimalloc ya devolvía páginas sin demora (`purge_delay` 0).

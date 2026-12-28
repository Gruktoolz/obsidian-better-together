# entrada-fluida (latencia del toque)
**Cómo es la entrada táctil (medido en el código):**
- **Juego:** nativa. `obsidian-client-input::touch::Layout` reconoce multitáctil y emite acciones (`Look`, movimiento, botones); el giro de cámara se aplica en cada evento (`turn_player`), sin filtro ni espera. Solo hay una zona muerta de 7 px al empezar a arrastrar en el esquema «tap» y, opcionalmente, ganancia por distancia/velocidad (`camera_rotation_mode`).
- **Menús:** emulada como ratón. `Pointer::events` produce `CursorMoved` y `MouseInput` izquierdo; al tocar solo mueve el cursor, el clic va al **soltar**, y el desplazamiento de listas no empieza hasta 8 px de recorrido.
- **Limitación estructural:** el motor procesa eventos y dibuja en el mismo hilo, así que un toque espera a que acabe el fotograma en curso: la latencia crece cuando bajan los FPS. Hacerla independiente de los FPS exige hilo de entrada y «late latching» de la cámara o reproyección, no implementado.

## Qué se hizo
1. `frame_latency()`: la cola de la cadena de intercambio pasa de 2 fotogramas a **1** en Android (un fotograma menos entre el toque y la imagen). `<carpeta del juego>/frame-latency` (1–3) la cambia para comparar.
2. ~~`dispatchTouchEvent` con `requestUnbufferedDispatch`~~: **retirado**, no tenía efecto: `NativeActivity` entrega la cola de entrada al código nativo (`takeInputQueue`) y ese método de la actividad no se ejecuta. La entrega por fotograma de la cola nativa no se puede cambiar desde Java.
3. **Sonda** (`obsidian_latency.rs`): registra cada 10 s `Obsidian: touch-to-present p50 … p95 …` (toque atendido → fotograma entregado a la pantalla; no incluye entrega del sistema ni barrido de pantalla; sirve para comparar).

## Medido (SM-X110, mundo, arrastres sintéticos de cámara)
| Cola | p50 | p95 |
|---|---|---|
| 2 fotogramas (antes) | 17,8–22,8 ms | 21,3–29,5 ms |
| 1 fotograma (ahora) | 15,8–15,9 ms | 15,8–20,1 ms |
Con ~60 FPS el toque tarda ≈1 fotograma hasta presentarse; el resto es el sistema y la pantalla.

## Siguientes pasos (no hechos)
Hilo de entrada con acumulación de giro y «late latching» (aplicar el giro más reciente justo antes de construir la cámara); clic con estado «pulsado» al tocar en los menús; reducir la zona muerta de 7–8 px.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py entrada-fluida` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m entrada-fluida --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py entrada-fluida --base <ref>` y `--aplicar`.

## 2026-11-15: ritmo fijo, núcleos y ADPF
- `ObsidianNativeActivity.holdFrameRate`: `Surface.setFrameRate(tasa pedida, FIXED_SOURCE)` (Android 11+), para que la pantalla no baje a 60 Hz.
- `obsidian-threads/src/obsidian_nucleos.rs`: el hilo de render y el del servidor van a los núcleos grandes (`pin_big`), los ayudantes que arman chunks evitan el más rápido (`pin_helper`); lee `cpu_capacity` o `cpuinfo_max_freq`; sin datos o con 4 núcleos o menos no toca nada. Sesión ADPF (`APerformanceHint_*` de `libandroid.so`, Android 13+) con el tiempo de CPU de cada fotograma.
- Modo de rendimiento sostenido: NO se usa a propósito (limita los relojes).

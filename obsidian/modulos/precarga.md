# precarga (el juego arranca oculto detrás del lanzador)
**Meta:** al pulsar Jugar no hay pantalla de lanzamiento ni negra: el juego ya está cargado, con su menú dibujado, y «Jugar» solo lo descubre. Un solo entorno de carga (la pantalla de logo del lanzador al abrir) y nada después.

## Cómo funciona
1. **Al abrir el lanzador** (`MainActivity` → `GamePrewarm.maybeStart`, cuando hay almacenamiento y recursos; no si el dispositivo tiene <3 GB o poca memoria libre, el ajuste `prewarm_game` está apagado, ya hay proceso `:game` o se intentó 3 veces) arranca `ObsidianNativeActivity` con el extra `PREWARM`.
2. La actividad, con `PREWARM`, usa el tema `Theme.Obsidian.Game` (**translúcido y sin fondo**) y `hideWindow()`: `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE` y `alpha = 0`. El lanzador queda **visible y con foco y toques** debajo (el sistema entrega los toques a la ventana de detrás). No registra «juego en marcha» ni el intento de partida. Exporta `OBSIDIAN_PREWARM=1` antes de que arranque el hilo nativo.
3. El motor arranca **igual que siempre**: carga recursos, crea ventana y renderer, dibuja su menú. Cuando termina el traspaso (`Game` creado) y sigue oculto (`obsidian_prewarm::hidden()`), `Game::about_to_wait` deja de dibujar y espera 100 ms entre vistas al «go»: ~4 % de CPU en reposo; el último fotograma queda en la ventana transparente.
4. **Jugar** (`startGame`): el lanzador escribe la cuenta y el skin en `launch.json` como siempre, crea `prewarm-go` y trae el juego al frente con `REORDER_TO_FRONT | SINGLE_TOP` + el id del intento. `onNewIntent` (o `onResume` si ya existe el go) ejecuta `completePrewarm`: limpia el skin viejo del entorno y repite `adaptLaunchArguments`, registra intento e instancia, `showWindow()` (sin flags, `alpha = 1`) y llama `NativeBridge.prewarmGo()`. El motor (`take_refresh`) vuelve a leer `Options::read()`: cuenta, sesión de un solo uso y nombre (`Game::refresh_launch_options`).
5. Un arranque que no es oculto (sin memoria, Android mató el juego, falló) es el normal: la ventana translúcida deja ver la pantalla de logo del lanzador («Iniciando el juego…») mientras carga, nunca negro. Si algo del modo oculto falla, se ve el lanzador.

## Medido (SM-X110, adb + capturas)
- Con «Jugar» a los 12 s de abrir el lanzador: **menú del juego visible a +1,0–1,5 s**, 60 FPS en el menú; antes había ~2,6 s de negro.
- Si se pulsa antes de que el juego termine de cargar o el lanzador esté en frío: el juego aparece a los ~9 s, y entre medias se ve el lanzador (la espera es el trabajo previo del lanzador: intento, motor, token, y el fondo de intro que consume toques los primeros segundos).
- En partida con el arranque oculto: 61 FPS en un mundo (ventana translúcida; `convertFromTranslucent` no es accesible, la tarea sigue `translucent=true`, y no se notó coste).
- Con el juego a 1,4 GB el sistema mata el lanzador (proceso principal): ya no consume nada, pero al volver arranca en frío.

## Riesgos y límites conocidos
- La ventana translúcida obliga al compositor a mezclar con lo de debajo en partida; en la SM-X110 no se notó. Si aparece en otro dispositivo: apagar el ajuste `prewarm_game`.
- Ajustes del lanzador editados después de la precarga (idioma, perfil ligero `--render-distance`) no se aplican hasta reiniciar el juego; solo el nombre/cuenta/skin se reinyectan.
- El contador de FPS del juego muestra el tiempo en reposo como `max` el primer instante tras «Jugar» (cosmético).
- La cuenta de un solo uso (`--session-file`) la consume la lectura del arranque oculto con los argumentos viejos: se reescribe en cada Jugar, así que no se pierde.

## Reaplicar tras actualizar upstream
`python3 obsidian/verificar.py -m precarga` (cada `FALTA` es un enganche) o `exportar.py precarga --base <ref>` y `--aplicar`. Huella en upstream: dos bloques en `Game::about_to_wait` (`window_handler.rs`), un `mod` en `game.rs`, un `init()` en `android::run`, el JNI `prewarmGo` y el hook de worldgen en `resource_load.rs`; en Kotlin, `ObsidianNativeActivity`, `MainActivity` (señal + banderas), el tema y la declaración en el manifiesto.
Si upstream cambia el arranque, comprobar con `python3 obsidian/medir_flujo.py` y la medición de «Jugar a los 12 s» descrita arriba.

## El interruptor del launcher (2026-11-12)
«Optimizar antes de iniciar» (heredado del launcher de upstream) guardaba `optimize_before_start`, una clave que **nada leía**: no hacía nada. Ahora se llama «Iniciar más rápido» y gobierna `prewarm_game` (la precarga de arriba; por defecto activada). Enganche: `SettingsPage.kt` (interruptor) y `PlayPage.kt` (indicador discreto). Corrige la prueba que se propuso en `sin-aviso-anr.md`: apagar el interruptor antes no probaba nada.

## Revivir la precarga y el launcher que no vive (2026-12-08)
- **Regla:** el launcher de Kotlin no puede vivir mientras el juego en Rust corre. En cuanto «Jugar» entrega el juego, `MainActivity.onStop` termina su proceso (`GamePrewarm.playing()`: «Jugar» fue hace menos de 2 min). Al acabar el juego, Android recrea el launcher en frío y su arranque (`onCreate`/`onResume` → `GamePrewarm.maybeStart`) carga el siguiente juego oculto. Nada depende de que el launcher siga vivo.
- **Por qué no revivía:** `maybeStart` tenía un máximo de 3 arranques que nunca se reiniciaba, una espera de 30 s entre arranques (se salía del juego antes) y miraba una sola vez si quedaba un proceso `:game` (el que acaba de terminar aún figuraba). Ahora `signalGo` reinicia contador y espera, y `maybeStart` mira de nuevo cada 400 ms hasta 8 veces.
- **Volver al launcher:** matar el proceso del launcher borra su sitio en la pila de pantallas (probado: al salir del juego Android iba a otra app). Por eso `ObsidianNativeActivity.finish()` abre el launcher (`MainActivity`, NEW_TASK + CLEAR_TOP) mientras el juego aún está delante; el arranque en frío del launcher carga el siguiente juego oculto.
- **Interruptor «Iniciar más rápido» (ahora en `SettingsPage.kt`, con indicador sutil en `PlayPage.kt`):** el juego oculto escribe `prewarm-ready` en su carpeta al dibujar su menú (`obsidian_prewarm::mark_ready`). `GamePrewarm.state()` (cada 500 ms, y con el proceso `:game` vivo) da `LOADING` (interruptor gris, sin toque, círculo verde girando), `READY` (verde, activo), `OFF` (apagado por el jugador, activo) o `IDLE` (no arrancó o pasó 1 min: activo, para que nunca quede bloqueado).

## Teclado en pantalla (campos de texto del launcher) — 0.6.0-beta.3.29
**Fallo:** con «Iniciar más rápido» el juego oculto es la actividad superior y su ventana es `NOT_FOCUSABLE`: Android no encuentra ventana con foco (`mCurrentFocus=null`), el teclado en pantalla no llega al campo y a los 5 s sale «Obsidian no responde» (`Input dispatching timed out (Application does not have a focused window)`). La defensa de teclado/mando físico (`keysConnected`/`dropHidden`) se perdió al volver a la base beta.3; se repone y se amplía.
**Arreglo:**
- `ObsidianInput.onFieldFocus` (obsidian-ui-kit) + `Modifier.obsidianFieldTouch()`: cada campo de texto (`ObsidianTextField`, buscadores de Servidores y Contenido, `CajaTexto` del editor de controles vía `alEnfocarTexto`) avisa **al primer toque**, no al foco (con la ventana sin foco, Compose no avisa del foco).
- `GamePrewarm.textFieldFocus`: al tocar un campo, termina el juego oculto (`dropHidden`), pide el teclado de nuevo a los 450 ms y pone `typing = true` (`maybeStart` no arranca otro: al apartarse el oculto, `onResume` lo reiniciaba al instante). Vigila cada segundo: con el teclado cerrado (`WindowInsets.ime`), `typing = false` y vuelve a precalentar (~5 s). La tecla atrás deja el campo con foco sin evento, por eso se mira el teclado y no el foco.
- Teclado/mando físico: `keysConnected()` impide arrancar el oculto y `InputDeviceListener` (en `MainActivity`) lo termina al conectarse uno.
- **Motor (juego en curso):** `ObsidianNativeActivity.imeWanted` recuerda que el motor tiene un campo abierto; al recuperar el foco de ventana (`onWindowFocusChanged`) se vuelve a pedir el teclado (Android lo cierra con el foco). `finish()` lo cierra y lo olvida: el teclado del juego no sigue al launcher.
**Probado en el POCO (3.29):** con el oculto vivo, tocar el buscador de Servidores → oculto termina, teclado sale, «hola» entra, 0 ANR; atrás → teclado cierra y el oculto vuelve a los ~5 s; Jugar → mismo proceso pasa a primer plano con foco. **No probado:** campos dentro de diálogos (usan el mismo `ObsidianTextField`), editor de controles, teclado con el juego en curso (chat), teclado físico.


## Arranque rápido apagado por defecto en teléfonos parecidos al que no arrancaba (2026-12-11, beta.4)
**Problema:** un Huawei Y9 Prime 2019 (Kirin 710F, Mali-G51 MP4) no arrancaba el juego con el arranque rápido, y un teléfono cuyo juego no arranca no manda ningún reporte: no lo veíamos.
**Cambios (`GamePrewarm.kt`):**
- `enabled(context)` es el único sitio que lee el interruptor: lo que eligió el jugador y, si no eligió, `defaultOn`: apagado con menos de 4 GiB de memoria (un «4 GB» da 3,5–3,9 GiB; el 17 % de esos teléfonos moría por poca memoria) y en la familia Kirin 659/710 (`Build.HARDWARE`). Probado: `GamePrewarmDefaultTest`.
- Freno automático: un juego oculto que muere antes de estar listo cuenta (`settleLastStart`); dos seguidos apagan el arranque rápido en ese teléfono (queda como elección guardada, visible en Ajustes) y lo dejan en el reporte (`prewarm_failed`, `prewarm_auto_off`, con cómo terminó el proceso según Android). Un juego que llega a estar listo borra la cuenta.
- Sin el arranque rápido el juego arranca al pulsar Jugar, y ese intento genera su reporte: así los teléfonos que antes no llegaban a arrancar entran en «Resumen» y «Errores».
- Además, las reglas remotas de la hoja (`Compatibilidad`, «Sin precarga») cubren `STK-` (Huawei/Honor de esa familia) y `Mali-G51` desde ya.
**Límite:** un teléfono con más de 4 GiB y un chip que falle de otra forma sigue arrancando con el arranque rápido hasta que el freno lo apague (dos intentos) o una regla de la hoja lo diga.

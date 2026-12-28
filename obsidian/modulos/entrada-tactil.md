# entrada-tactil (cámara táctil, giroscopio y multitáctil)
**Meta:** que girar la cámara y apuntar se sienta como en PUBG Mobile o CS: sensibilidades separadas, perfiles de aceleración y giroscopio real.

## Qué hay (Opciones › Controles › «Cámara táctil» y «Giroscopio», solo Android)
- **Sensibilidad general, horizontal y vertical** del toque (20–300 %; se multiplican: general × eje × la del editor de controles).
- **Perfil de giro:** *Fixed* (un píxel, un giro fijo), *Distance* (más giro por píxel cuanto más largo el arrastre) y *Speed* (más giro por píxel cuanto más rápido el barrido; el de los tiradores móviles, por defecto) y su **Aceleración** (0–100 %). Son los `RotationMode` del `Layout`.
- **Giroscopio:** interruptor, sensibilidad general, horizontal y vertical (20–300 %). El sensor lo filtra y lo mapea a la rotación de pantalla `ObsidianNativeActivity` (ya existía); **antes los ángulos se acumulaban y nada los usaba**. Ahora `Game::apply_gyroscope` (`game/obsidian_touch.rs`) los aplica cada vuelta del bucle mientras se juega, respetando «invertir X/Y», y descarta lo acumulado en menús.
- Los valores viven en `obsidian-extras.txt` (`Extras::touch`: `obsidianTouchSens/SensX/SensY/Profile/Accel`, `obsidianGyro`, `obsidianGyroSens/SensX/SensY/Mode`; `options.txt` los descartaba) y se leen con `touch_camera::current()`; Kotlin activa el sensor según `obsidianGyro`.

## Multitáctil y primer píxel
- **Dedo de reserva** (`Finger::Spare`): un segundo dedo en la zona de cámara con el primero ocupado ya no se ignora para siempre; cuando el primero se levanta, toma la cámara sin generar un toque (dos pulgares apuntando y disparando).
- **Sin zona muerta al empezar a arrastrar:** en el esquema «tap» los primeros 7 px no movían la cámara; al cruzar ese umbral ahora gira todo lo recorrido desde el inicio.

## Refresco y muestreo al máximo (2026-11-11)
- **Pantalla:** `requestDisplayRefreshRate` ahora fija el **modo de pantalla** más rápido del mismo tamaño (`preferredDisplayModeId`), no solo una frecuencia «preferida», que un panel adaptable puede ignorar al tocar. La SM-X110 solo tiene 60 Hz (nada que subir); el POCO ofrece 30/60/90/120 Hz.
- **Giroscopio:** muestreo `SENSOR_DELAY_FASTEST` (sin tope de 400 Hz; el permiso `HIGH_SAMPLING_RATE_SENSORS` evita el límite de 200 Hz de Android 12+) y filtro de paso bajo de 60 Hz en vez de 18 Hz (unos 6 ms menos de retraso).
- **Late latching:** `Game::apply_gyroscope` también se ejecuta al inicio de `render()`, justo antes de construir la cámara, con el ángulo más reciente del sensor.
- **Modo del giroscopio:** Always / While Attacking / While Using (apuntar con el botón de atacar o de usar), y la escala del zoom se aplica como al dedo.

## Todas las muestras del panel (2026-11-11)
- Android agrupa las muestras táctiles de un fotograma (el panel reporta a 120–240 Hz y el juego dibuja a 60) y winit solo entregaba la **última**. `third_party/winit` (copia de 0.30.13, `[patch.crates-io]`) entrega primero cada muestra anterior (`pointer.history()`), de la más antigua a la más nueva. Mismo efecto en ambos dispositivos y en cualquiera. Mejora la precisión de los perfiles *Speed/Distance* y la suavidad del giro. Para reaplicar: copiar el winit nuevo y repetir el bloque marcado `obsidian:hook entrada-tactil` en `platform_impl/android/mod.rs`.

## Límites / pendiente
- Signo del giroscopio: el 12-nov-2026 el dueño lo vio invertido en horizontal; se corrigió el mapa de ejes a los de la pantalla (derecha/arriba) en `ObsidianNativeActivity`. Si algún eje sigue al revés, usar «invertir X/Y» del juego y avisar.
- Menús: el toque sigue emulando ratón (clic al soltar, umbral de 8 px): ver `entrada-fluida.md`.
- Falta: recentrado del giroscopio. Los menús no cambian a «clic al tocar»: arrastrar listas o páginas activaría botones sin querer.

- 2026-11-12: el eje vertical del giroscopio iba invertido en el POCO: ahora subir la parte de arriba del teléfono mira hacia arriba (`ObsidianNativeActivity`, `pitchDeltaRad`). Si en otro dispositivo va al revés, usar «invertir Y».

- 2026-11-12 **tasa de refresco:** el juego solo pedía a Android una tasa *preferida* en la ventana (`requestDisplayRefreshRate`); la política táctil y de energía del sistema puede dejar un panel adaptativo en 60 Hz (se sentía como un tope de 60 FPS y un táctil flojo). Ahora además se pide como **tasa de la superficie** (`obsidian_refresco.rs`, `android::set_surface_frame_rate`: `ANativeWindow_setFrameRateWithChangeStrategy` o `ANativeWindow_setFrameRate`, Android 11+, por `dlsym`), 240 Hz (el sistema elige la más alta del panel), cada segundo. En Android 8–10 no hay nada que pedir. Enganches: `lib.rs` (módulo) y `window_handler.rs` (`mantener()` en `about_to_wait`).

- 2026-11-12 **límites de FPS fuera en Android** (`obsidian-client-input/src/window.rs::framerate_limit`): se quitaron el limitador de inactividad de vanilla (30 FPS tras un minuto sin tocar y 10 tras diez; se notaba como un tope que aparecía de la nada, sobre todo jugando con el giroscopio) y el tope de 60 FPS en menús. Solo se limita (10 FPS) una ventana que ya no se ve; el límite que manda es el del jugador (`maxFps`). **Muestreo de entradas:** el táctil y el giroscopio no dependen de la tasa de la pantalla: el táctil entrega todas las muestras de cada fotograma (`pointer.history()`) y el giroscopio se registra a la frecuencia máxima del sensor (`SENSOR_DELAY_FASTEST` y el permiso `HIGH_SAMPLING_RATE_SENSORS`); el giro acumulado se aplica una vez por fotograma.

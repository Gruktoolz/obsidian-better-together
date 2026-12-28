# Controles y navegación — propuesta basada en Zelda, GTA y Warzone

> Documento de ideas para `20261121-beta3-estabilidad`. No implementa nada por sí solo:
> ordena las mejoras por impacto y las ata a los archivos que ya existen.

## Punto de partida (lo que ya está resuelto)

No hay que reinventar esto; ya está en el árbol y funciona:

- **Inventario y menús con mando** (`game/pad_menu.rs`): foco por cruceta/flechas, modo puntero para inventarios, LB/RB cambian pestañas, stick derecho desplaza, teclado en pantalla (`osk`), Y = movimiento rápido (shift-click), X = soltar.
- **Snap de cursor** (`snap::nearest`): el puntero se imanta a ranuras y controles.
- **Ruedas radiales** (`gamepad::radial::Pages`): mantener o alternar, stick selector, háptica por ranura.
- **Sensibilidad y sticks** (`gamepad.rs`): deadzone radial de movimiento y cámara, inversión X/Y, umbral de gatillo, curva cuadrática, frenado al apuntar.
- **Vibración y gatillos** (`pad/hardware.rs`): daño, bloque roto, explosión, tótem, rueda; DualSense con gatillos adaptativos.
- **Guía de juego** (`game/pad/guide.rs`) y **glifos en el HUD** (`obs_insignia`): la guía está apagada en Android porque el HUD ya lleva los iconos.
- **Giroscopio** (`game/obsidian_touch.rs`): ya existe, pero solo se aplica en modo táctil (`touch_playing()`).
- **Accesibilidad**: narración (`screen_narrator.rs`), subtítulos (`subtitle_hud.rs`), reducción de cámara.

El problema no es falta de soporte: es que **el juego no siempre dice qué botón toca**, el apuntado no se puede **calibrar**, y las acciones que no caben en un botón no tienen un sitio **directo**.

## Los cinco principios

1. **Contexto antes que memoria (Zelda).** El botón correcto aparece cuando hace falta: «A · Dormir», «X · Comerciar», «LT · Colocar». El jugador no memoriza; reconoce.
2. **Lo que no cabe, va a una rueda (GTA/Zelda).** Ocho acciones, tiempo lento, háptica por ranura. La rueda no es un menú: es un gesto.
3. **El apuntado se calibra, no se adivina (Warzone).** Deadzone mínimo sin drift, curva de respuesta, sensibilidad por contexto y un test que enseña los números.
4. **Los menús se navegan con foco, no con píxeles (Controlify/Bedrock).** Rejilla, saltos de sección, memoria de foco, sin precisión de ratón.
5. **Todo se prueba y se comparte (Nintendo/COD).** Presets, test de entrada y códigos para pasar la configuración.

## Lo que cada juego enseña

| Juego | Idea que funciona | Traducción a Minecraft |
|---|---|---|
| **Zelda BOTW/TOTK** | A contextual; inventario rápido con cruz + stick; giro con el mando; paravelas | A contextual; rueda de hotbar; giroscopio; modo elytra |
| **GTA V** | Rueda de armas de 8 segmentos; menú de interacción; tiempo lento | Rueda de acciones; menú rápido; cámara lenta al abrir rueda |
| **Warzone** | Deadzone, curva dinámica, multiplicador ADS, ping wheel, test de sticks | Calibración, curvas, sensibilidad por zoom, rueda de frases, test |
| **Controlify** | Snap de cursor, radial, teclado en pantalla, glifos por mando, calibración automática | Snap configurable, radial, OSK, glifos por modelo, calibración |
| **Bedrock** | Doble toque para correr, auto-salto, quick move, cursor de inventario | Sprint automático, auto-salto, quick move, cursor |

## Top 12, por impacto

### 1. Guía contextual «mira y pulsa» — el mayor cambio percibido
**Qué:** al apuntar a algo interactuable, 1–3 filas cerca de la mira con el botón real: `A · Dormir`, `X · Comerciar`, `LT · Colocar`, `Y · Atacar`. Se desvanece a los 3 s, se puede apagar y respeta el mapa de botones.
**Por qué:** es el lenguaje de Zelda/GTA; elimina la sensación de «no sé qué hace este botón».
**Dónde:** `game/pad/guide.rs` ya resuelve los hechos; falta dibujarlo en Android y limitarlo a las filas relevantes. Los glifos salen de `gamepad::GlyphStyle`.

### 2. Test de entrada y calibración de deadzone
**Qué:** una página en `Opciones › Controles` con dos círculos (sticks), barras de gatillo, cuadrícula de botones y un botón **Calibrar**. Mides el drift con los dedos fuera y el juego fija el deadzone mínimo; enseña el valor y permite subirlo a mano.
**Por qué:** Warzone y Controlify lo tienen; es la diferencia entre «el mando va raro» y «el mando va fino».
**Dónde:** `options_ui.rs` (página nueva) + `gamepad.rs` (`move_deadzone`/`look_deadzone` ya existen).

### 3. Curvas de respuesta y sensibilidad por contexto
**Qué:** presets **Lineal / Estándar / Dinámica** con una gráfica pequeña; multiplicador para arco, catalejo, elytra, barca y vagoneta; «transición instantánea» al apuntar.
**Por qué:** Warzone demuestra que la curva importa tanto como la sensibilidad; hoy la curva es fija (cuadrática) y el zoom del catalejo está fijado a 0,25.
**Dónde:** `gamepad.rs` (`look_delta`), `options_ui.rs` (deslizadores y gráfica).

### 4. Giroscopio con mando + flick stick
**Qué:** «Giroscopio: siempre / al apuntar / al atacar / off», sensibilidad X/Y, y un modo **flick stick** opcional: el stick derecho gira la cámara de golpe según el ángulo del gesto y el giro fino lo pone el sensor.
**Por qué:** Zelda y Steam Deck lo usan para puntería fina; es el mayor diferenciador frente a Bedrock.
**Dónde:** `game/obsidian_touch.rs` ya tiene el filtro y las sensibilidades; hoy exige `touch_playing()`. Hay que abrirlo a `Fuente::Mando` y `Fuente::TecladoRaton`, y añadir el modo flick.

### 5. Inventario «sin ratón» de verdad
**Qué:** mantener Y para mover **todos** los stacks del mismo tipo; LT/RT para partir/colocar uno; botón **Ordenar** y **Buscar** en cofres e inventario; intensidad del snap **Off / Suave / Fuerte**; el foco recuerda la última ranura al cambiar de pestaña.
**Por qué:** los hilos de Bedrock se quejan del cursor lento y del snap agresivo; Controlify lo resuelve con snap configurable y botones dedicados.
**Dónde:** `pad_menu.rs` (Y ya hace quick move), `native_quick_move.rs`, `container_screen.rs`, `recipe_book.rs`.

### 6. Rueda de acciones y rueda de frases
**Qué:** mantener LB abre una rueda de 8 acciones: inventario, fabricar, mapa, chat, cámara, guardar, captura, salir. En multijugador, mantener D-pad derecha abre frases y pings: «Sí», «No», «Ayuda», «Base», «Peligro», coordenadas.
**Por qué:** GTA y Zelda convierten lo que no cabe en un gesto; Warzone añade el ping wheel para comunicarse sin teclado.
**Dónde:** `gamepad::radial::Pages` ya existe; añadir páginas nuevas y dibujarlas en `obsidian_perfiles_draw.rs`.

### 7. Presets «como X» + código para compartir
**Qué:** «Como Bedrock», «Como Zelda», «PvP», «Constructor», «Accesibilidad». Cada preset muestra un diagrama del mando, se puede afinar y se comparte con un código (como los códigos de HUD que ya existen).
**Por qué:** es la forma más rápida de que «todo sea fácil y visual»: un toque y ya juegas; luego ajustas.
**Dónde:** `gamepad.rs` (`bindings`), `options_ui.rs`, `controles-prototipo/.../MapaFisico.kt` para el editor.

### 8. Háptica con intención
**Qué:** pulso corto al picar, golpe al romper, latido a baja vida, tensión al tensar el arco, clic al pasar por la rueda, aviso al pescar. Intensidad por evento.
**Por qué:** Controlify y DualSense lo hacen; hoy hay daño/bloque/explosión/tótem/rueda, pero falta el pulso continuo de minar y el arco.
**Dónde:** `pad/hardware.rs` (`Rumble`, `Pulse`), `pad/hardware/trigger_effects.rs`.

### 9. Modos de contexto (Zelda)
**Qué:** cuando llevas elytra, barca, caballo o estás en una escalera, cambian los prompts y algún botón: `A · Impulso`, `X · Cohete`, `B · Frenar`; `A · Montar`, `B · Bajar`; `A · Subir`.
**Por qué:** Zelda cambia el significado de los botones según el contexto; Minecraft hoy los mantiene fijos y el jugador duda.
**Dónde:** `game/pad/guide.rs` (hechos), `game/play_input.rs` (movimiento), `game/obsidian_entrada.rs` (`Fuente`).

### 10. Construcción asistida
**Qué:** colocación al frente (como Bedrock), alcance vertical, herramienta automática al mirar un bloque y rejilla de construcción. Todo con interruptor y aviso de que algunos servidores lo consideran ventaja.
**Por qué:** MidnightControlsExtra y Bedrock lo tienen; para un constructor con mando es la diferencia entre fluir y pelearse con la cámara.
**Dónde:** `game/block_edit.rs`, `game/building_*`, `game/pad/guide.rs`.

### 11. Navegación de menús con intención
**Qué:** LB/RB pestañas, mantener LB rueda de pestañas, B vuelve, **mantener B sale**, migas de pan, buscar ajustes, «cambios recientes», foco recordado y «Restablecer sección».
**Por qué:** GTA/COD evitan el cursor libre en menús; Controlify usa navegación de 4 ejes. `pad_menu.rs` ya tiene la base; falta pulir la salida y la memoria.
**Dónde:** `game/pad_menu.rs`, `options_ui.rs`, `widgets`.

### 12. Accesibilidad y latencia
**Qué:** narración de menús, subtítulos de sonidos, reducir balanceo de cámara, FOV, layouts a una mano, medidor de latencia de entrada y «modo respuesta» vs «modo batería».
**Por qué:** Minecraft tiene narración y subtítulos; Warzone enseña la latencia. Son mejoras baratas que amplían el público.
**Dónde:** `screen_narrator.rs`, `subtitle_hud.rs`, `camera.rs`, `options_ui.rs`.

## Fuera de la caja

- **Modo director:** la asistencia se adapta al contexto (más ayuda al construir/explorar, menos en PvP). Interruptor y aviso claro.
- **Perfiles comunitarios:** compartir el layout con un código/QR, como los códigos de HUD. «Pega el código de tu configuración».
- **Segunda pantalla:** el móvil/tablet como mapa e inventario (la idea de Wii U/Zelda). Requiere una vista web por LAN; grande, pero muy diferencial.
- **Campo de pruebas:** mundo pequeño con dianas, puentes y parkour para practicar puntería y movimiento, con estadísticas.
- **Modo foto/cine:** ocultar HUD, cámara libre, profundidad de campo y marca de agua. Barato y muy compartible.

## Plan sugerido

| Fase | Contenido | Esfuerzo |
|---|---|---|
| 1. Quick wins | Guía contextual, test de entrada, curvas, presets | 2–3 días |
| 2. Apuntado | Giroscopio con mando, flick stick, sensibilidad por contexto | 4–6 días |
| 3. Flujo | Inventario QoL, rueda de acciones/frases, háptica | 1 semana |
| 4. Contexto | Elytra/barca/caballo, construcción asistida, accesibilidad | 1–2 semanas |
| 5. Grandes | Modo director, perfiles comunitarios, segunda pantalla, campo de pruebas | según alcance |

## Fuentes

- Controlify (radial, snap de cursor, giroscopio, háptica, guía de botones, teclado en pantalla, calibración): <https://github.com/isXander/Controlify>
- MidnightControls (mando/táctil, reach-around, indicador de botones): <https://www.midnightdust.eu/midnightcontrols/>
- Minecraft Wiki — jugar con mando (doble toque para correr, sensibilidad, cursor): <https://minecraft.wiki/w/Tutorial:Playing_with_a_controller>
- Hilos de Bedrock sobre cursor lento/snap agresivo: <https://www.reddit.com/r/Minecraft/comments/fklskc/> y <https://www.reddit.com/r/Minecraft/comments/1qfa14e/>
- Warzone — deadzone, curva dinámica, multiplicador ADS, test de sticks: <https://www.setup.gg/game/warzone/best-controller-settings/> y <https://www.dexerto.com/wikis/warzone/best-controller-settings-warzone/>
- Zelda BOTW — A contextual, inventario rápido, giro: <https://www.piggyback.com/online-guide/the-legend-of-zelda/en/>
- Zelda TOTK — rueda radial (mantener L): <https://www.polygon.com/zelda-tears-of-the-kingdom-guide/23717512/how-to-un-fuse-weapons>
- GTA V — rueda de armas de 8 segmentos y tiempo lento: <https://gtaforums.com/topic/545386-weapon-wheel/>
- Steam Deck — flick stick y giroscopio: <https://www.reddit.com/r/SteamDeck/comments/11jllsb/>

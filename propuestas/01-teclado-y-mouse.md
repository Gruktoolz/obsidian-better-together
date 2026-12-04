# Propuesta 01 — Soporte de teclado y mouse

## Qué es

Que un teclado y un mouse físicos (USB o Bluetooth) conectados al teléfono funcionen dentro de Obsidian: moverse con WASD, mirar con el mouse, hacer clic para romper/colocar, y cambiar las teclas desde los ajustes.

## Quién lo pidió

**4 usuarios en Discord** (lo más pedido junto con el arreglo del cierre al abrir): mhx_07., antonio027609, chris_striker1, rdnee._20039. ifeow respondió en Discord que aún no hay soporte y que viene próximamente.

## Por qué importa

Es la sugerencia con más personas detrás. Sin teclado y mouse, Obsidian solo se puede jugar bien con los botones táctiles, y eso deja fuera a todos los que juegan en teléfono con teclado y mouse (un uso muy común en Android) y a los que vienen de Java Edition en PC. Es además la puerta de entrada a jugar "en serio" (PvP, construcción precisa, atajos).

## Cómo se vería / usaría (paso a paso)

1. El jugador conecta un teclado y un mouse al teléfono (USB-C, OTG o Bluetooth) y abre Obsidian.
2. En la pantalla de inicio aparece un aviso discreto: "Teclado y mouse detectados".
3. Al entrar a un mundo, el mouse controla la mirada y aparece un cursor; WASD mueve, Espacio salta, clic izquierdo rompe, clic derecho coloca/usa.
4. En Ajustes → Controles hay una pestaña nueva "Teclado y mouse" donde se ve cada acción con su tecla actual y se puede tocar una acción y pulsar una tecla nueva para cambiarla. Hay un botón "Restablecer valores".
5. Si el jugador desconecta el teclado/mouse, el juego vuelve solo a los botones táctiles, sin cerrar la partida.
6. El mouse virtual (el cursor que se mueve con el dedo, pedido también en la sugerencia 09) sigue disponible para los que no tienen mouse físico.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- `crates/horizon-client-input/` es el sistema de entrada. Ya tiene todo el mapa de teclas: `keybinds.rs` (`KeyBinds` con `get()`, `default_of()`, `is_default()`, `key_code()`, `key_name()`, `mouse_name()`, `mouse_button()`), `keymapping.rs`, `actions.rs` y `input_source.rs`. Las acciones del juego ya tienen nombre y tecla asociada; no hay que inventar el sistema de atajos.
- `touch/layout.rs` tiene `CustomButton { id, key, mode }` con modos Tap/Hold/Toggle y presets de teclas (`key_preset()`). Los botones táctiles ya se apoyan en el mismo mapa de teclas, así que un cambio en los atajos se refleja en ambos.
- El cliente ya procesa eventos de ventana con winit (`learn_layout` en `keybinds.rs` recibe `winit::event::KeyEvent`), así que el camino para recibir teclas existe.

Lo nuevo:

- **Conectar los eventos físicos de Android.** Hoy el cliente no recibe (o no usa) los eventos de teclado y mouse físicos del teléfono. Hay que enchufar los eventos de tecla y de movimiento/botón del mouse que entrega Android (vía winit en el launcher) al `input_source` y al mapa de `KeyBinds`, de modo que una tecla física dispare la misma acción que su botón táctil.
- **Modo cursor del mouse.** Un estado en el que el mouse mueve la mirada (captura del puntero) y otro en el que el cursor queda libre para tocar menús (inventario, pausa). Cambiar entre ambos con una tecla (por ejemplo Escape) y al abrir/cerrar menús.
- **Pantalla de atajos.** Una pantalla nueva en Controles (primera candidata para evaluar egui, igual que importar mundos) que liste acción → tecla, permita reasignar y guarde el perfil. El guardado puede ir en el mismo archivo de ajustes donde ya viven los botones táctiles.
- **Detección de conexión/desconexión.** Escuchar cuando aparece o desaparece un teclado/mouse y cambiar el modo de entrada sin reiniciar.

## Riesgos y límites

- **Android no siempre entrega los eventos igual.** Cada marca de teclado/mouse y cada versión de Android puede mandar las teclas con códigos distintos; hay que probar con varios aparatos y no asumir que todos se comportan igual.
- **El mouse en Android no es un mouse de PC.** No hay captura de puntero garantizada en todos los teléfonos; en algunos solo se mueve un cursor. Si la captura no funciona, la mirada con el mouse se siente mal. Hay que detectar si el aparato la soporta y, si no, avisar.
- **No es gratis en rendimiento.** Escuchar entrada física y repintar el cursor es poco, pero el trabajo real está en probar en aparatos reales, no en el código.
- **No confundir con el mouse virtual.** El mouse físico y el mouse virtual (dedo) son dos modos distintos; si se mezclan, el jugador se pierde. Deben ser un ajuste claro: físico / virtual / táctil.

## Prioridad / Fase

**Fase 2 — Alcance, n.º 2** (después de importar mundos). Es lo más pedido de toda la bandeja junto con el cierre al abrir, y ifeow ya prometió que viene próximamente, así que va justo después de la Fase 1 de estabilidad.

# Propuesta 04 — Botones arrastrables

## Qué es

Poder mover los botones táctiles del juego (saltar, atacar, moverse, inventario) a donde le resulte cómodo a cada jugador, arrastrándolos con el dedo, y que el juego recuerde dónde los dejó.

## Quién lo pidió

**1 usuario en Discord:** souzxs__22 — «Add the function to make the buttons draggable».

## Por qué importa

Cada mano y cada teléfono son distintos: en una pantalla grande los botones quedan lejos, en una chica se tapan entre ellos. Hoy la posición de los botones es fija y el jugador se tiene que adaptar al juego, cuando debería ser al revés. Es un cambio pequeño que se nota cada minuto de juego y que otros launchers ya tienen.

## Cómo se vería / usaría (paso a paso)

1. En Ajustes → Controles hay un botón "Editar botones".
2. Al entrar, el juego muestra los botones táctiles sobre el mundo (o sobre un fondo de ejemplo) con un borde que indica que se pueden mover.
3. El jugador arrastra cada botón con el dedo hasta donde quiere. Al soltarlo, el botón se queda ahí.
4. Hay un botón "Restablecer" que devuelve todos los botones a su sitio original.
5. Al salir del modo edición, los botones quedan en su sitio nuevo y así se quedan cada vez que se juega, hasta que el jugador los vuelva a mover.
6. Los botones no se pueden sacar de la pantalla ni poner uno encima de otro: si se suelta en un sitio no válido, vuelve a su sitio anterior.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- `crates/horizon-client-input/src/touch/layout.rs` ya tiene el modelo de botón táctil: `CustomButton { id, key, mode }` con `ActivationMode` (Tap, Hold, Toggle) y `key_preset()` para saber qué tecla representa cada botón. Es decir, los botones ya son datos (id + tecla + modo) con una posición; moverlos es cambiar su posición guardada.
- `crates/horizon-client-input/src/touch.rs` es el módulo de entrada táctil que lee esos botones y los convierte en acciones; no hay que tocar cómo se pulsan, solo de dónde se leen sus coordenadas.
- El sistema de guardado de ajustes del launcher ya existe (los botones y sus teclas ya se guardan); la posición pasaría a guardarse en el mismo sitio.

Lo nuevo:

- **Modo edición.** Un estado en la pantalla de controles que, en vez de pulsar los botones, los arrastra. Hay que distinguir "arrastrar para mover" de "pulsar para jugar": en modo edición el toque mueve el botón y no dispara su acción.
- **Guardar la posición.** Añadir las coordenadas (x, y) de cada botón al perfil de controles guardado, y cargarlas al arrancar. Si no hay posición guardada (jugador viejo), usar la de siempre.
- **Límites al soltar.** Al soltar un botón, comprobar que queda dentro de la pantalla y sin tapar a otro botón; si no, devolverlo a su sitio. Esto evita que un jugador deje un botón perdido fuera de la pantalla y luego no pueda saltar.
- **Botón de restablecer.** Un botón que borra las posiciones guardadas y vuelve a las de fábrica.

Nota: esto es sobre los botones táctiles dentro del juego. Los botones del menú principal (Inicio, Jugar, Contenido) usan el sistema `Button` hecho a mano de `title.rs` y no entran en esta propuesta; si algún día se quieren mover, es otro trabajo.

## Riesgos y límites

- **Un botón mal puesto rompe el juego.** Si el jugador pone el botón de saltar donde no llega el pulgar, no puede jugar. El modo edición tiene que ser fácil de salir y el "Restablecer" tiene que estar siempre a mano.
- **Cada tamaño de pantalla es distinto.** Una posición guardada en un teléfono no vale igual en otro con otra proporción. Hay que guardar las posiciones en fracción de pantalla (0-1), no en píxeles, para que valgan al cambiar de aparato o de orientación.
- **El arrastre y el juego no se deben mezclar.** Si el modo edición se activa por accidente en mitad de una partida, el jugador mueve botones sin querer. El modo edición solo se entra desde Ajustes, nunca durante el juego.
- **Alcance corto a propósito.** Esta propuesta mueve los botones que ya existen; no crea botones nuevos ni cambia su forma. Si luego se quieren botones nuevos (por ejemplo, uno para el voice chat), eso es otro trabajo.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 3.** Es un cambio pequeño y muy visible, pero va después de estabilidad (Fase 1) y alcance (Fase 2) porque no deja a nadie fuera del juego; lo hace más cómodo.

# Propuesta 09 — Mejor soporte de mods y mouse virtual

## Qué es

Dos mejoras juntas, porque vienen del mismo usuario: que instalar un mod o un texture pack en Obsidian funcione de verdad (hoy hay reportes de que no se instalan), y que haya un mouse virtual (un cursor que se mueve con el dedo) para jugar con precisión sin un mouse físico.

## Quién lo pidió

**1 usuario en Discord:** rip_adham1213 — «Wish they just add good mod support and the virtual mouse and I think it would be amazing». Además, en errores hay 1 reporte de Discord (yazama69) de que los mods y los texture packs no se instalan.

## Por qué importa

Los mods son lo que hace que Minecraft dure años: cambian el juego, añaden cosas y lo hacen propio. Si instalar un mod en Obsidian falla, el jugador se va a otro launcher. Y el mouse virtual es el puente para los que no tienen mouse físico pero quieren apuntar con precisión (inventario, menús, construir). Juntas, las dos cosas hacen que Obsidian se sienta completo.

## Cómo se vería / usaría (paso a paso)

**Mods y texture packs:**

1. En Contenido hay una sección "Mods" con la lista de los mods instalados, cada uno con su nombre, su versión y un interruptor para activarlo o desactivarlo.
2. Para instalar un mod, hay un botón "Instalar mod": se elige el archivo del mod (`.jar` o el formato de Obsidian) y Obsidian comprueba que sea compatible con la versión 26.3 y que no choque con otro mod.
3. Si es compatible, el mod aparece en la lista y se activa al entrar al juego. Si no lo es, dice por qué (versión distinta, falta otro mod, archivo roto) en vez de fallar en silencio.
4. Los texture packs se instalan igual, desde su sección, y se pueden ordenar (cuál va encima de cuál).

**Mouse virtual:**

1. En Ajustes → Controles hay un interruptor "Mouse virtual".
2. Al activarlo, aparece un cursor en la pantalla que se mueve arrastrando el dedo por una zona (o con el joystick virtual). Un toque equivale a un clic.
3. El cursor sirve sobre todo en menús e inventario, donde hoy hay que tocar directamente; con el cursor se apunta con precisión.
4. Tiene ajuste de sensibilidad, y se puede apagar en cualquier momento para volver a los botones táctiles normales.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- El sistema de mods ya existe, no hay que crearlo: hay crates dedicados (`horizon-mods`, `horizon-mod-registry`, `horizon-mod-deps`, `horizon-mod-api-gen`, `cargo-horizon-mod`) y el juego ya tiene `mod_api` con `Hooks` y `Host` (se usa en `game/chat.rs`, `advancements.rs` y otros). Los mods ya pueden engancharse al juego; lo que falla es la instalación y la gestión desde el launcher.
- El cursor/mouse virtual ya aparece en el código: `touch.rs` y `touch/layout.rs` en `horizon-client-input`, y `ui.rs` y `widgets.rs` en `horizon-client-render` hablan de cursor y mouse virtual. Es decir, hay piezas de cursor; lo que falta es el modo completo y su ajuste.
- La lista de contenido ya existe en el título (pantalla Contenido); la sección de mods se añadiría ahí.

Lo nuevo:

- **Flujo de instalación de mods.** Un instalador que: lea el archivo del mod, compruebe su versión y sus dependencias (con `horizon-mod-registry` / `horizon-mod-deps`), lo copie a la carpeta de mods y lo registre. Y lo mismo para texture packs (comprobar formato, colocar, ordenar). Hoy ese flujo no existe o no funciona: hay que encontrar por qué falla la instalación actual (el reporte de yazama69) y arreglarlo antes de añadir nada nuevo.
- **Pantalla de mods.** Lista con activar/desactivar, versión, dependencias y errores (si un mod no cargó, decir cuál y por qué).
- **Modo mouse virtual.** Un modo de entrada que dibuja un cursor, lo mueve con el arrastre del dedo y traduce el toque a clic. Reutiliza el sistema de botones táctiles y el cursor que ya existe en `ui.rs`/`widgets.rs`, pero como un modo propio con su sensibilidad y su zona de movimiento.

## Riesgos y límites

- **Primero arreglar lo que hay.** Hay un reporte de que los mods no se instalan; añadir una pantalla nueva encima de una instalación rota no sirve. El primer paso es reproducir ese fallo y arreglarlo.
- **Mods incompatibles.** Un mod de otra versión puede romper el juego al cargar. Hay que comprobar la versión antes de instalar y avisar; y si un mod rompe el arranque, el juego tiene que poder arrancar sin él y decir cuál fue.
- **El mouse virtual no es un mouse físico.** No tiene la precisión de un mouse de verdad; si se vende como sustituto total, decepciona. Es una ayuda para menús y puntería, no un reemplazo del soporte de mouse físico (propuesta 01).
- **Seguridad de los mods.** Un mod es código que se ejecuta en el teléfono; instalar un mod de cualquier sitio es un riesgo. Hay que avisar de dónde viene cada mod y no instalar nada sin que el jugador lo elija.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 4.** Va en la primera mitad de la Fase 3 porque toca algo que ya está roto (la instalación de mods) y algo muy pedido por los que juegan sin mouse físico; pero va después de OpenGL ES, inglés y botones arrastrables, que son más pequeños.

# Propuesta 07 — Importar controles de Pojav / droidbridge / Zalith / MJ launcher

## Qué es

Poder traer a Obsidian el esquema de controles que el jugador ya tiene en otro launcher (PojavLauncher, droidbridge, Zalith o MJ launcher): que sus botones y teclas aparezcan en Obsidian tal como los tenía, sin tener que configurarlos otra vez desde cero.

## Quién lo pidió

**1 usuario en Discord:** gourav075689 — «Bro can u add importing pojav droidbridge zalith mj launcher control option to obsedian».

## Por qué importa

La gente que llega a Obsidian viene de otro launcher y ya tiene sus controles hechos a su medida. Si tiene que rehacerlos botón a botón, muchos no se cambian. Importar el esquema es la forma de que el cambio de launcher cueste un toque en vez de media hora.

## Cómo se vería / usaría (paso a paso)

1. En Ajustes → Controles hay un botón nuevo "Importar controles".
2. Al tocarlo, Obsidian pregunta de qué launcher vienen: Pojav, droidbridge, Zalith o MJ launcher.
3. El jugador elige el archivo de controles de ese launcher (o Obsidian lo busca en la carpeta de ese launcher si está instalado).
4. Obsidian lee el archivo y muestra un resumen: cuántos botones trae, qué acciones cubre y cuáles no se pudieron traer (porque Obsidian no tiene esa acción).
5. El jugador confirma y los botones aparecen en su layout táctil, en las posiciones del launcher original. Si un botón choca con uno que ya existe, se pregunta qué hacer.
6. El jugador puede después mover o cambiar los botones importados como cualquier otro (ver propuesta 04).

## Enfoque técnico

Lo que ya existe y se reutiliza:

- El sistema de teclas y botones ya existe: `horizon-client-input/src/keybinds.rs` (`KeyBinds`, `key_code()`, `key_name()`, `mouse_name()`, `mouse_button()`), `keymapping.rs` y `actions.rs` definen las acciones y sus teclas; `touch/layout.rs` define los botones táctiles (`CustomButton { id, key, mode }` con Tap/Hold/Toggle y presets de teclas). Importar es convertir el esquema de otro launcher a este modelo, no inventar un modelo nuevo.
- El guardado de controles ya existe; los botones importados se guardarían en el mismo perfil que los creados a mano.

Lo nuevo:

- **Lectores de formato, uno por launcher.** No se localizó en el código ningún lector para Pojav, droidbridge, Zalith ni MJ launcher: hay que escribir uno por cada uno. Cada launcher guarda sus controles en su propio formato (en general un JSON con la lista de botones, su posición y su tecla); hay que leer un archivo real de cada launcher y escribir el lector a partir de ese archivo, no de memoria.
- **Tabla de equivalencias.** Cada launcher nombra las acciones a su manera ("jump", "sprint", "attack"...); hay que hacer una tabla que diga qué acción de ese launcher es qué acción de Obsidian, y qué hacer cuando no hay equivalente (avisar y saltarla, no inventar).
- **Pantalla de importación.** Elegir el launcher, elegir el archivo, ver el resumen (qué se trae y qué no) y confirmar. Es una pantalla nueva; si la evaluación de egui (ver propuesta 02) sale bien, se puede hacer con egui.
- **Detección del archivo.** Si el otro launcher está instalado, ofrecer buscar su archivo de controles automáticamente; si no, dejar elegir el archivo a mano con el selector de Android.

## Riesgos y límites

- **Cada formato es distinto y cambia.** Pojav, droidbridge, Zalith y MJ launcher no se ponen de acuerdo en cómo guardan los controles, y cada versión puede cambiar el formato. Hay que leer archivos reales de cada uno y probar con varias versiones; un lector hecho de memoria fallará.
- **No todo tiene equivalente.** Algunas acciones de esos launchers no existen en Obsidian (o se llaman distinto). Hay que decir claramente qué no se importó, en vez de poner un botón que no hace nada.
- **Las posiciones no valen igual.** Un botón puesto para una pantalla de 16:9 no queda igual en una de 20:9. Hay que guardar las posiciones en fracción de pantalla y avisar de que puede que haya que recolocar alguno.
- **Empezar por uno.** No se pueden hacer los cuatro lectores a la vez con garantías. El orden sensato es Pojav primero (es el más usado) y luego los demás según lo pida la comunidad.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 7.** Va al final de la Fase 3 porque solo lo pide una persona y porque exige leer cuatro formatos distintos; primero van las mejoras que ayudan a más gente.

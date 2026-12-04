# Propuesta 02 — Importar mundos al launcher

## Qué es

Poder traer un mundo que ya existe (de Java Edition, de otro launcher o de un amigo) al launcher: elegir el archivo del mundo en el teléfono y que aparezca en la lista de mundos para jugarlo.

## Quién lo pidió

**2 usuarios:** 1 en GitHub (issue #4, chrisnaarya450-jpg — «Please make this launcher so that it can import worlds») + 1 en WhatsApp (Gabriel, Forja de Ideas, 3 dic 2:23 p.m., junto con los mods de Sunrise). Ya está en el roadmap del proyecto. Es la primera candidata para evaluar egui en pantallas nuevas.

## Por qué importa

Hoy el jugador solo puede jugar mundos que crea dentro de Obsidian. Si tiene un mundo de años en Java Edition, o un amigo le pasa su mundo, no hay forma de meterlo. Es una de las dos sugerencias de la Fase 2 (alcance) y la que más acerca Obsidian a ser "el launcher principal" de alguien, en vez de un segundo launcher.

## Cómo se vería / usaría (paso a paso)

1. En la pantalla de mundos (Jugar), hay un botón nuevo "Importar mundo".
2. Al tocarlo se abre el selector de archivos de Android. El jugador elige un archivo `.zip` o una carpeta con el mundo.
3. Obsidian revisa el archivo: tiene que traer un `level.dat` válido. Si no lo trae, avisa "Este archivo no es un mundo válido" y no hace nada.
4. Si es válido, muestra el nombre del mundo, su modo y su versión, y pregunta dónde ponerlo. Si ya existe un mundo con ese nombre, ofrece renombrarlo o reemplazarlo (con aviso de que reemplazar borra el anterior).
5. Copia el mundo a la carpeta de mundos y aparece en la lista, con su icono y su última fecha de juego.
6. El jugador lo abre y juega normal. Si el mundo es de una versión distinta a la 26.3, avisa que puede haber bloques o datos que no se lean igual.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- Los mundos guardados viven en `saves/` dentro de la carpeta del juego: `integrated.rs:461` (`current_dir().join("saves").join(folder)`) y `repro.rs:200` (`saves_dir()`). La ruta y el formato de carpeta ya están definidos.
- `datapack.rs:290` (`seed_create_world`) y `:310` (`install_new_world_packs`) ya saben crear un mundo nuevo y colocarle paquetes de datos; la lógica de "poner un mundo en `saves/` y dejarlo listo" existe en parte.
- `horizon-ctl` ya gestiona mundos por línea de comandos: `worlds` (lista), `world-rename`, `world-backup`, `world-delete`. La lista de mundos, el renombre y el respaldo ya están implementados; la importación es la pieza que falta.
- La pantalla de mundos ya existe en el título (Jugar); solo hay que añadirle el botón y el flujo.

Lo nuevo:

- **Selector de archivos.** Usar el selector de Android (Storage Access Framework) para elegir un `.zip` o una carpeta. Hay que pedir el permiso de lectura y copiar el archivo a un lugar temporal antes de procesarlo.
- **Descompresión y validación.** Descomprimir el `.zip`, buscar `level.dat` en la raíz o en la primera carpeta, y leer su nombre, modo y versión. Si no hay `level.dat`, rechazar con un mensaje claro. Si el `.zip` trae más de un mundo, preguntar cuál importar.
- **Copia con nombre único.** Copiar la carpeta a `saves/` con un nombre de carpeta que no choque con los que ya existen (si choca, añadir un número). Después, refrescar la lista de mundos.
- **Pantalla nueva.** Es la primera candidata para evaluar egui en pantallas nuevas (decisión ya tomada en el proyecto): la pantalla de importar (elegir archivo, ver el resumen del mundo, confirmar) se haría con egui si la evaluación sale bien; si no, con el sistema de botones hecho a mano del título.

## Riesgos y límites

- **Mundos de versiones viejas.** Un mundo de una versión muy anterior puede no abrirse bien o perder datos. Hay que avisar antes de importar y no prometer que todo se vea igual.
- **Archivos grandes.** Un mundo puede pesar cientos de MB; descomprimirlo y copiarlo en el teléfono tarda y puede quedarse sin espacio. Hay que revisar el espacio libre antes de copiar y mostrar el progreso.
- **Mundos con mods o paquetes de datos.** Si el mundo necesita un mod o un datapack que no está instalado, el mundo abre pero le faltan cosas. Hay que avisar cuáles faltan en vez de fallar en silencio.
- **Permisos de Android.** El selector de archivos y la lectura de carpetas dependen de los permisos; en Android 13+ hay que usar el selector del sistema, no pedir acceso a todo el almacenamiento.

## Prioridad / Fase

**Fase 2 — Alcance, n.º 1** (lo primero de la Fase 2). Es el primer paso para que más gente pueda jugar en Obsidian con lo que ya tiene, y la pantalla nueva sirve para evaluar egui.

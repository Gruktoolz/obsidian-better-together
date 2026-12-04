# Propuesta 03 — Renderizador OpenGL ES

## Qué es

Poder elegir que Obsidian dibuje el juego con OpenGL ES en vez de Vulkan, y que el juego cambie solo a OpenGL ES cuando el Vulkan del teléfono está roto. Para los equipos a los que Vulkan les da errores visuales o les cierra el juego.

## Quién lo pidió

**1 usuario en Discord:** yanixarts. Lo pidió para equipos a los que les salen errores visuales por falta de compatibilidad con Vulkan. Además, los reportes de Drive muestran que los pánicos de Vulkan son reales: 20 reportes en `device.rs` (Samsung SM-S911U) y 8 en `descriptor.rs` (6 modelos).

## Por qué importa

Vulkan es el renderizador principal, pero no todos los drivers Vulkan de Android funcionan bien. En esos teléfonos el juego se ve mal o se cierra, y el jugador no tiene a qué cambiar. OpenGL ES es el camino alternativo que ya existe en el motor (wgpu lo soporta) y que hoy solo se usa cuando el juego detecta que Vulkan falló. Hacerlo visible y elegible convierte un rescate de emergencia en una opción normal.

## Cómo se vería / usaría (paso a paso)

1. En Ajustes → Video hay una opción nueva "Renderizador" con tres valores: Automático (lo que hay hoy), Vulkan y OpenGL ES.
2. En Automático el juego se comporta como hoy: prueba Vulkan y, si falla, cambia a OpenGL ES y lo recuerda.
3. Si el jugador elige OpenGL ES, el juego arranca directamente con OpenGL ES y en la pantalla de inicio se ve un aviso pequeño: "Renderizador: OpenGL ES".
4. Si el jugador elige Vulkan en un teléfono cuyo Vulkan está roto, el juego lo intenta, y si falla, muestra "Vulkan falló en este equipo, se cambió a OpenGL ES" y guarda esa decisión.
5. El cambio de renderizador pide reiniciar el juego (no se puede cambiar en caliente) y lo dice antes de aplicar.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- `crates/horizon-client/src/game/obsidian_gpu.rs` ya tiene toda la selección de renderizador: `open_renderer(api, open)` prueba Vulkan y, en Android con modo automático, reintenta con OpenGL ES si Vulkan falla; `vulkan_unsupported(name)` manda directo a OpenGL ES a las GPU PowerVR Rogue (GE8300/GE8320 y resto de la serie 8XE), cuyo driver el propio foro de Imagination califica de incompleto; `vulkan_gpu()` guarda el nombre de la GPU en el archivo `vulkan-gpu` para no preguntarlo cada vez.
- El marcador `vulkan-failed` ya existe: `crash.rs:616-620` lo escribe cuando un pánico de Vulkan (`mapped range`, `descriptor.rs`) mata el hilo de render, y `obsidian_gpu.rs` lo lee para arrancar directo en OpenGL ES la próxima vez. El mecanismo de "caída y recuerdo" ya funciona.
- wgpu ya expone el backend OpenGL (`GraphicsApi::OpenGl`); no hay que añadir un motor nuevo, solo elegirlo.

Lo nuevo:

- **Ajuste visible.** Añadir la opción "Renderizador: Automático / Vulkan / OpenGL ES" en Ajustes → Video, guardada en los ajustes del launcher, y que `open_renderer` la respete (hoy solo distingue Automático; hay que pasarle la elección del usuario).
- **Mostrar cuál está activo.** En la pantalla de inicio o en Ajustes, indicar el renderizador en uso, para que el jugador sepa en cuál está y para que los reportes de errores lo incluyan.
- **Verificar el camino de OpenGL ES.** Probar que el juego completo (menú, mundo, shaders, agua, nubes) funciona con OpenGL ES en un teléfono real. Hay código que ya contempla OpenGL con menos funciones: `gfx/animate.rs` señala que sin shaders de cómputo (OpenGL antes de 4.3) hay que hacer las mismas capas por otro camino. Hay que revisar qué efectos se degradan o se apagan en OpenGL ES y dejarlo anotado, no descubrirlo por los reportes.

## Riesgos y límites

- **OpenGL ES no es igual a Vulkan.** Algunos efectos (los que usan shaders de cómputo) pueden verse distinto o ir más lentos. No se puede prometer que todo se vea idéntico; hay que decir qué cambia.
- **El cambio pide reinicio.** No se puede cambiar de Vulkan a OpenGL ES con el juego abierto; si el jugador no lo sabe, parece que el ajuste no funciona.
- **Probar en aparatos reales es obligatorio.** El problema es justo que cada driver se comporta distinto; sin probar en un PowerVR, un Mali viejo y un Adreno, no se sabe si el camino de OpenGL ES realmente ayuda.
- **No arregla el atlas ni los demás errores.** Cambiar de renderizador evita los pánicos de Vulkan, pero el atlas 4096x6144 y los demás errores de la Fase 1 son independientes y se arreglan aparte.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 1.** Va primero de la Fase 3 porque es la salida para los equipos que hoy no pueden jugar por Vulkan, y porque gran parte del mecanismo (detección y caída automática) ya existe; falta hacerlo visible y comprobado.

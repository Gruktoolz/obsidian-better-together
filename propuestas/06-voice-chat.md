# Propuesta 06 — Voice chat

## Qué es

Poder hablar con otros jugadores dentro del juego con la voz (micrófono del teléfono), con un botón para hablar y con volumen por jugador, sin salir de Obsidian ni usar otra app.

## Quién lo pidió

**1 usuario en Discord:** soydrackyt. — «Poner voicechat chat».

## Por qué importa

Jugar con amigos sin voz es jugar a medias: hay que escribir en el chat mientras se juega, y eso en el teléfono es lento. El voice chat es lo que convierte un servidor en un lugar donde la gente se queda. Es además la función que más piden los servidores con minijuegos (ver propuesta 11), porque coordinarse por voz cambia el juego.

## Cómo se vería / usaría (paso a paso)

1. En Ajustes → Audio hay una sección "Voice chat" con un interruptor para activarlo, el volumen general y el modo: pulsar para hablar (lo normal) o micrófono abierto.
2. En el juego aparece un botón de micrófono en la pantalla (se puede mover como los demás botones, ver propuesta 04). Con "pulsar para hablar", se mantiene pulsado mientras se habla; con micrófono abierto, se habla sin pulsar.
3. Cuando alguien habla, se ve su nombre con un icono de sonido, y se oye su voz por el altavoz o los auriculares.
4. En la lista de jugadores se puede silenciar a una persona concreta o bajarle el volumen sin silenciar a los demás.
5. Si el jugador no quiere voz, lo apaga y no le afecta en nada: el chat de texto sigue igual.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- `crates/horizon-client-render/src/audio.rs` ya es el sistema de audio del juego (reproduce sonidos), y `horizon-client-core/src/sound_source.rs` ya maneja las fuentes de sonido. La salida de audio (que se oiga algo) existe; lo que falta es la entrada (micrófono) y la red de voz.
- El sistema de mods (`horizon-mods`, `mod_api`) ya permite que un mod escuche eventos del juego; el voice chat se puede apoyar ahí para saber quién está cerca o en el mismo equipo, si se decide que la voz sea por proximidad.

Lo nuevo (es lo más grande de esta lista):

- **Captura de micrófono en Android.** No hay código de micrófono en el proyecto (no se localizó nada de captura de voz). Hay que capturar el micrófono del teléfono (Android AudioRecord), con permiso del usuario, y con cancelación de eco para que no se oiga a sí mismo por el altavoz.
- **Códec de voz.** Comprimir la voz con Opus (el estándar para esto) para que ocupe poco y llegue con poca latencia. Es una librería nueva que hay que añadir al proyecto.
- **Transporte de voz: la decisión grande.** La voz tiene que viajar de un jugador a otro. Hay dos caminos: (a) por el servidor de Minecraft (el servidor reenvía la voz, como hacen los mods de voice chat de Java); (b) directo entre jugadores (P2P). El camino (a) es más sencillo de moderar pero exige que el servidor lo soporte; el (b) no necesita servidor, pero es más difícil de moderar y de que funcione detrás de redes móviles. Esta propuesta recomienda empezar por (a) con el servidor oficial (propuesta 11) y dejar (b) para después.
- **Interfaz.** Botón de micrófono (reutiliza los botones táctiles de `touch/layout.rs`), indicador de quién habla, lista de jugadores con volumen/silencio, y ajustes de voz.

## Riesgos y límites

- **Es la función más grande de las 12.** Toca micrófono, códec, red, interfaz y moderación. No es un cambio de una semana; hay que hacerlo por partes (primero hablar y oír en el servidor oficial, luego lo demás).
- **Latencia y batería.** La voz en tiempo real gasta batería y datos; en una red móvil mala se corta. Hay que medirlo y poner un modo de bajo consumo.
- **Moderación.** Con voz, alguien puede molestar hablando; tiene que haber silencio por jugador y reporte, y el servidor tiene que poder expulsar. Sin eso, la función se vuelve un problema.
- **Permiso del micrófono.** Android pide el permiso en el momento; si el jugador lo niega, el voice chat no funciona y hay que explicarlo, no fallar en silencio.
- **Coste del servidor.** Si la voz pasa por un servidor, ese servidor tiene que poder con el tráfico. Con presupuesto $0, hay que medir cuánto aguanta el servidor oficial antes de prometerlo para todos.
- **No sustituye al chat de texto.** El chat de texto sigue siendo necesario (jugadores sin micrófono, sordos, o en sitios donde no se puede hablar).

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 5.** Va en la segunda mitad de la Fase 3 por su tamaño: primero van estabilidad, alcance y las mejoras pequeñas (OpenGL ES, inglés, botones), y el voice chat se hace cuando esas están fuera, empezando por el servidor oficial.

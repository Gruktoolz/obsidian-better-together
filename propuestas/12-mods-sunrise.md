# Propuesta 12 — Soporte para los mods de Sunrise

## Qué es

Que los mods de Sunrise funcionen en Obsidian: poder instalarlos y jugar con ellos, igual que con cualquier otro mod, sin que el juego los rechace o se rompa.

## Quién lo pidió

**1 usuario en WhatsApp:** Gabriel (Forja de Ideas, 3 dic 2:23 p.m.), junto con importar mundos — «La opción de importar mundos y soporte para los mods de sunrise».

## Por qué importa

Gabriel pide importar mundos y, en la misma frase, que los mods de Sunrise funcionen. Si sus mundos o su forma de jugar dependen de esos mods, importar el mundo sin sus mods no le sirve: el mundo abre pero le faltan cosas. Es el complemento de la propuesta 02 para ese jugador.

## Cómo se vería / usaría (paso a paso)

1. Antes de escribir código, se le pregunta a Gabriel (en WhatsApp, Forja de Ideas) qué son para él «los mods de Sunrise»: ¿un cargador de mods, una colección de mods, un cliente? Y, si puede, que pase un ejemplo (un mod concreto o un enlace).
2. Con esa respuesta, se define qué hay que soportar exactamente y se escribe aquí.
3. Una vez definido, el jugador instala un mod de Sunrise desde Contenido → Mods (igual que cualquier mod, ver propuesta 09): elige el archivo, Obsidian comprueba que sea compatible y lo activa.
4. Al entrar al juego, los mods de Sunrise cargan y funcionan; si uno no es compatible, dice cuál y por qué, en vez de fallar en silencio.
5. Si el mod necesita otro mod o una versión concreta, Obsidian lo dice antes de instalar.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- El sistema de mods ya existe: crates dedicados (`horizon-mods`, `horizon-mod-registry`, `horizon-mod-deps`, `horizon-mod-api-gen`, `cargo-horizon-mod`) y `mod_api` en el juego (con `Hooks` y `Host`). Cualquier mod que use esa API ya puede cargarse; el soporte de Sunrise sería, en principio, hacer que esos mods se reconozcan e instalen por el mismo camino.
- El flujo de instalación de mods es el de la propuesta 09 (Contenido → Mods, comprobar compatibilidad, activar). Si esa propuesta está hecha, Sunrise usa ese mismo flujo.

Lo que NO se encontró:

- **No se localizó soporte para «Sunrise» en el código.** La palabra «sunrise» sí aparece en el código, pero es el color del amanecer/atardecer del cielo (`sunrise_color` en `environment.rs`, `sunrise_sunset_color`, y el tinte de amanecer en `fog.rs`). Es el sol saliendo, no un mod ni un cargador. No hay ninguna mención a un mod, cargador o plataforma llamada Sunrise.
- **Tampoco se localizó qué es «Sunrise».** Sin la respuesta de Gabriel no se puede saber si Sunrise es un cargador de mods (como Fabric), un cliente, una colección de mods o un servidor con mods propios. Cada una de esas cosas se hace de forma distinta.

Lo nuevo (una vez definido):

- Si Sunrise es un cargador de mods, habría que añadir su formato de mod al registro (`horizon-mod-registry`) y su forma de cargarse.
- Si es una colección de mods, habría que comprobar uno por uno que funcionen con la API de Obsidian y listar los que no.
- Si es otra cosa, se define cuando Gabriel responda.

## Riesgos y límites

- **No se puede hacer sin definirlo.** Es la segunda propuesta (junto con «hyper punchy», n.º 10) que depende de una aclaración de la comunidad. Escribir código antes de saber qué es Sunrise es adivinar.
- **Compatibilidad no garantizada.** Aunque se defina, puede que algunos mods de Sunrise usen cosas que la API de Obsidian no tiene; en ese caso habría que ampliar la API o decir que esos mods no se soportan.
- **Un solo usuario de momento.** Solo Gabriel lo ha pedido. Antes de dedicarle mucho trabajo, conviene confirmar que hay más gente que usa mods de Sunrise (preguntar en Discord).
- **Depende de la propuesta 09.** El soporte de mods en general (instalar, activar, comprobar) es la base; Sunrise se monta encima. Si la 09 no está hecha, esta no tiene dónde apoyarse.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 8.** Va en la segunda mitad de la Fase 3, después de la propuesta 09 (soporte de mods en general), y solo después de que Gabriel aclare qué son los mods de Sunrise. La única acción ahora es preguntarle.

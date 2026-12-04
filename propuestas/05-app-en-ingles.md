# Propuesta 05 — App totalmente en inglés

## Qué es

Que todo Obsidian — menú, ajustes, botones táctiles y mensajes — se pueda poner en inglés, con un ajuste de idioma. Hoy la mitad del layout táctil y del menú está en español aunque el juego esté en inglés.

## Quién lo pidió

**1 usuario en Discord:** rip_adham1213. Señaló que la mitad del layout táctil está en español y pidió la app totalmente en inglés.

## Por qué importa

Obsidian tiene usuarios que no hablan español (la comunidad de Discord tiene canal en inglés, `general-eng`, y usuarios de varios países). Si la mitad de la app está en español, esos jugadores no entienden los botones ni los ajustes, y la app parece sin terminar. Además, el propio juego (Minecraft) ya se puede poner en inglés; es el launcher el que se queda a medias.

## Cómo se vería / usaría (paso a paso)

1. En Ajustes hay una opción nueva "Idioma / Language" con dos valores: Español y English.
2. Al elegir English, todo el menú (JUGAR, Contenido, Perfil, Controles, Laboratorio), los ajustes y los botones táctiles pasan a inglés en el momento, sin reiniciar.
3. Los textos del juego (nombres de bloques, menús de Minecraft) ya siguen el idioma del juego; si el jugador tiene el juego en inglés y el launcher en inglés, todo queda en inglés.
4. Si falta traducir algún texto, ese texto se muestra en español y queda anotado para traducirlo después, en vez de mostrar una clave rara o un hueco vacío.
5. El idioma elegido se guarda y se mantiene al volver a abrir la app.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- `crates/horizon-client-core/src/lang.rs` ya tiene el sistema de idioma del juego: `LanguageManager` carga `lang/<código>.json` desde la raíz de recursos y los pone en capas sobre `en_us`, con un idioma actual para toda la app. Es decir, el juego ya sabe cambiar de idioma con archivos de traducción; el trabajo es usar ese mismo sistema (o uno equivalente) para los textos del launcher.
- El menú del launcher ya pasa todos sus textos por una función de traducción: `t(clave, texto)` en `title.rs:77` (por ejemplo `t("obsidian.titulo.contenido", "Contenido")` y `t("obsidian.titulo.jugar_grande", "JUGAR")` en `inicio.rs`). Cada texto ya tiene una clave y un texto en español como respaldo. No hay que cazar textos sueltos por el código: están todos detrás de `t()`.
- La pantalla de Perfil usa el mismo `t()`: `t("iniciar", "Iniciar sesión con Microsoft")`, `t("cuenta_ms", "Cuenta Microsoft")`, `t("conectando", "Conectando con Microsoft…")` en `obsidian_perfil.rs`. El patrón es el mismo en todo el launcher.

Lo nuevo:

- **Tabla de textos en inglés.** Un archivo de traducción (por ejemplo `lang/en_us.json` del launcher, o una tabla junto a `lang.rs`) con la versión en inglés de cada clave `obsidian.*` que hoy existe. Es un trabajo de traducción, no de código: hay que listar todas las claves que usa `t()` y escribir su inglés.
- **Ajuste de idioma del launcher.** Una opción en Ajustes (Español / English) que cambie el idioma que usa `t()` y que se guarde. Hoy `t()` devuelve el texto en español que se le pasa como respaldo; hay que hacer que busque primero en la tabla del idioma elegido y solo use el respaldo si la clave no está traducida.
- **Revisión de los textos fuera de `t()`.** Buscar los textos del launcher que NO pasan por `t()` (si hay alguno) y pasarlos por `t()` también, para que no se quede ninguno en español cuando se elige inglés.
- **El layout táctil.** La mitad del layout táctil que rip_adham1213 vio en español son los nombres de los botones táctiles; esos nombres salen de los presets de teclas (`touch/layout.rs` y `key_names.rs`). Al cambiar el idioma, esos nombres también deben salir en inglés.

## Riesgos y límites

- **Textos más largos en inglés.** Algunas frases en inglés ocupan más que en español y se pueden salir del botón o de la tarjeta. Hay que revisar las pantallas en inglés y acortar donde haga falta; no basta con traducir.
- **Claves sin traducir.** Si se añade un texto nuevo y no se traduce, se verá en español en modo inglés. La regla tiene que ser: ningún texto nuevo entra sin su clave y su traducción.
- **No es solo el menú.** Hay que revisar también los mensajes de error, los avisos y las pantallas de servidores y amigos, que son las que más se olvidan.
- **El juego y el launcher son dos idiomas distintos.** El idioma del juego (Minecraft) y el del launcher se pueden elegir por separado; si el jugador pone el launcher en inglés pero el juego en español, eso es su decisión y está bien, pero hay que explicarlo en el ajuste para que no parezca un fallo.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 2.** Va justo después del renderizador OpenGL ES en la Fase 3: es un trabajo sobre todo de traducción y de un ajuste, sin riesgo para la estabilidad, y desbloquea a los usuarios que no hablan español.

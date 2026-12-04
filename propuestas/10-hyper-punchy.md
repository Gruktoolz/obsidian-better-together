# Propuesta 10 — «Hyper punchy» / «punchy»

## Qué es

Sin definir. Dos usuarios pidieron algo llamado «hyper punchy» o «punchy», pero nadie ha explicado qué es. Esta propuesta no construye nada todavía: propone qué podría ser, cómo averiguarlo y qué se haría en cada caso.

## Quién lo pidió

**2 usuarios en Discord:** yazama69 y angusandree. ifeow respondió en Discord que no sabe qué es «Punchy» y que no hay presupuesto para eso.

## Por qué importa

Es la única sugerencia que no se puede hacer porque no se sabe qué es. Si se ignora, dos usuarios se quedan sin respuesta; si se adivina mal y se construye otra cosa, se gasta tiempo en algo que nadie pidió. Lo correcto es aclararlo primero con la comunidad, con algo concreto que mirar, y solo después decidir si se hace y cuánto cuesta.

## Cómo se vería / usaría (paso a paso)

1. Se publica en Discord (canal de ideas) y en WhatsApp (Forja de Ideas) una pregunta corta con ejemplos: «¿Qué es para ti "punchy"?» con tres opciones y un hueco para explicarlo con sus palabras.
2. Según lo que respondan, se sigue uno de los caminos de abajo.
3. Si sale que es algo visual, se muestra una captura de ejemplo y se pregunta si es eso.
4. Solo cuando haya una respuesta clara se escribe la propuesta de verdad y se le pone fase.

## Enfoque técnico

No se localizó nada llamado «punchy» o «hyper punchy» en el código. Estas son las hipótesis, de más a menos probable, y qué tocaría cada una:

**Hipótesis A — Un estilo visual (lo más probable).** «Punchy» como adjetivo de imagen: colores saturados, contraste alto, contornos marcados. Sería un preset visual (como un shader o un ajuste de color) que hace que el juego se vea más vivo. Qué tocaría: el sistema de post-procesado y shaders (`gfx/pack_post.rs` y los pases de color), añadiendo un preset «Punchy» junto a los que ya hay. Sería un ajuste en Video, no un sistema nuevo.

**Hipótesis B — Una sensación de juego.** «Punchy» como que los golpes y las acciones se sientan contundentes: más retroceso de cámara, más partículas, más sonido al golpear. Qué tocaría: los efectos al golpear y la retroalimentación (partículas, sonido, vibración), que ya existen en parte. Sería un ajuste de "sensación" con valores más fuertes.

**Hipótesis C — Un texture pack o un shader concreto.** Que «Punchy» sea el nombre de un pack o shader que los usuarios conocen de otro sitio y quieren ver en Obsidian. En ese caso no hay nada que programar: habría que conseguir ese pack y ver si se puede incluir o enlazar.

**Hipótesis D — Otra cosa.** Si no es ninguna de las tres, la respuesta de la comunidad dirá qué es.

Lo nuevo en todos los casos: primero la pregunta a la comunidad; después, y solo después, el trabajo que corresponda a la hipótesis ganadora. No se escribe código para esto hasta que esté definido.

## Riesgos y límites

- **Adivinar es lo peor.** Si se construye la hipótesis equivocada, se gasta el poco tiempo que hay y los dos usuarios siguen sin lo que pidieron.
- **ifeow ya dijo que no hay presupuesto.** Aunque se defina qué es, si resulta ser algo grande (por ejemplo, un sistema visual nuevo), no se puede hacer sin presupuesto o sin tiempo. Hay que decirlo claro cuando se defina: si es grande, queda aparcado; si es un ajuste pequeño (un preset), sí se puede.
- **Dos personas no son muchas.** Si al preguntar solo responden esos dos, la prioridad sigue siendo baja frente a las demás sugerencias. La pregunta sirve también para medir cuánta gente lo quiere de verdad.
- **El nombre no ayuda.** «Punchy» puede significar cosas distintas en inglés y en español; la pregunta tiene que ir con ejemplos (imágenes o vídeos), no solo con palabras.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 10 (último, aparcado hasta definir).** No se le pone fecha ni trabajo hasta que la comunidad diga qué es. La única acción ahora es la pregunta en Discord y WhatsApp.

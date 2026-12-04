# Propuesta 11 — Servidor oficial de Obsidian con minijuegos

## Qué es

Un servidor de Minecraft oficial de Obsidian, solo para miembros de la comunidad, con minijuegos, con registro (el jugador pone su número y un admin lo verifica por WhatsApp) y con una pestaña dentro del launcher que muestra la IP para copiarla y entrar.

## Quién lo pidió

**1 usuario en WhatsApp:** Ramsés (Forja de Ideas, 3 dic 2:10 p.m.) — «Me gustaría que crearán un SV de Minecraft que sea oficial de obsidian que tenga minijuegos y que sea solo exclusivamente para los miembros y te tienes que registrar tienes que poner tu número y un admin lo tiene que buscar en WhatsApp o algo así un sistema de seguridad para no modificar los recursos del Minecraft que añadan una pestaña de la IP para copiarla y ponerla».

## Por qué importa

Un servidor oficial es lo que convierte a Obsidian de "un launcher" en "una comunidad con un sitio donde jugar": es donde la gente se encuentra, donde se prueban los minijuegos y donde los reportes y las ideas salen jugando, no solo escribiendo. Además es el sitio natural para probar primero el voice chat (propuesta 06) y para que los jugadores nuevos tengan a dónde entrar sin buscar servidores por fuera.

## Cómo se vería / usaría (paso a paso)

1. En el launcher, en la lista de servidores, aparece una entrada fija: «Servidor oficial de Obsidian» con su IP y un botón «Copiar IP». Al tocar la entrada, entra directo si el jugador ya está registrado.
2. Para registrarse, el jugador toca «Registrarme» en esa misma entrada y pone su número de WhatsApp. Le llega un mensaje de que un admin lo tiene que verificar.
3. Un admin revisa el número en WhatsApp (que sea un miembro real de la comunidad) y lo aprueba. A partir de ahí, ese jugador (su cuenta) puede entrar.
4. Dentro del servidor hay minijuegos (los que se decidan: por ejemplo, un minijuego de supervivencia, uno de construcción y uno de PvP sencillo). Se entra a cada uno desde un menú dentro del servidor.
5. Hay normas claras y un sistema anti-trampas: si alguien modifica los recursos del juego para hacer trampa o rompe las normas, se le expulsa. Los admins pueden ver quién entra y echar a quien haga falta.
6. Si el servidor está lleno o apagado, la entrada lo dice («lleno» / «apagado») en vez de dejar al jugador intentando entrar sin saber por qué no puede.

## Enfoque técnico

Esto es sobre todo infraestructura, no código del cliente. Lo que ya existe y se reutiliza en el cliente:

- La lista de servidores ya existe en el título (`obsidian_titulo.rs`, con sus fichas de ordenar: Recientes, Nombre, Activos, Ping) y hay una pantalla de servidores recomendados (`title/servidores_recomendados.rs`: si no hay servidores guardados, los recomendados llenan la lista). Es decir, el launcher ya sabe mostrar servidores y tiene un sitio para los recomendados: el servidor oficial iría ahí como entrada fija.
- El juego ya sabe entrar a un servidor por su dirección (el flujo de añadir y entrar a un servidor ya existe; es el mismo que usa Alejandro y que está en arreglo). Copiar la IP y entrar no necesita nada nuevo en el cliente, salvo la pestaña con la IP y el botón de copiar.

Lo nuevo (casi todo fuera del cliente):

- **El servidor en sí.** Hay que poner un servidor de Minecraft (versión 26.3, la misma del juego) en algún sitio que esté encendido siempre, con los minijuegos instalados como plugins o datapacks. Esto es trabajo de servidor, no del launcher.
- **Registro y verificación.** Un sistema sencillo: el jugador deja su número, un admin lo verifica por WhatsApp y su cuenta queda autorizada (lista blanca). Al principio se puede hacer a mano (una lista que el admin gestiona); si crece, se automatiza.
- **Anti-trampas y normas.** Un plugin anti-trampas y un registro de quién entra, para poder expulsar. Esto es parte del servidor, no del cliente.
- **La pestaña de la IP.** En el cliente, la entrada del servidor oficial con su IP visible, un botón para copiarla y su estado (en línea, jugadores conectados, lleno).

## Riesgos y límites

- **Cuesta dinero y tiempo mantenerlo.** Un servidor encendido siempre hay que pagarlo (alojamiento) y moderarlo (admins). Con presupuesto $0, hay que decidir quién lo paga y cuánto aguanta antes de anunciarlo. Si se anuncia y se apaga a la semana, es peor que no tenerlo.
- **La moderación es trabajo de personas.** Verificar números por WhatsApp, expulsar a quien hace trampa y resolver peleas lo hacen personas, no código. Si no hay admins, el servidor se desordena.
- **La lista blanca tiene que funcionar.** Si el registro tarda días, la gente se cansa; si es demasiado fácil, entra cualquiera y deja de ser «solo para miembros».
- **Los minijuegos hay que hacerlos.** Un servidor sin minijuegos es solo un mundo vacío; cada minijuego es su propio trabajo. Conviene empezar con uno o dos minijuegos sencillos y añadir más si la gente juega.
- **No es lo primero.** Es la propuesta con más trabajo fuera del código y con coste continuo. No se puede hacer hasta que la Fase 1 (estabilidad) esté fuera, porque un servidor oficial con un juego que se cierra no sirve.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 9.** Va casi al final de la Fase 3 porque es sobre todo infraestructura y moderación, no una mejora del cliente, y porque tiene coste continuo. La parte del cliente (la entrada con la IP) es pequeña y se puede hacer antes, pero el servidor en sí va después de la estabilidad.

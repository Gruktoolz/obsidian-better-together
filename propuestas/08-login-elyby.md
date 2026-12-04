# Propuesta 08 — Login con ely.by

## Qué es

Poder entrar a Obsidian con una cuenta de ely.by (un servicio de cuentas para Minecraft) además de con Microsoft, y elegir con cuál de las dos se quiere jugar.

## Quién lo pidió

**1 usuario en Discord:** rip_adham1213 — «Add ely.by login».

## Por qué importa

Hoy la única forma de entrar es con Microsoft. Hay jugadores que no tienen o no quieren usar una cuenta de Microsoft, o que ya tienen su cuenta y sus skins en ely.by, y para ellos Obsidian hoy no es una opción. Añadir ely.by es abrir la puerta a esos jugadores sin quitar nada a los que ya entran con Microsoft.

## Cómo se vería / usaría (paso a paso)

1. En Perfil → Cuenta, donde hoy pone "Iniciar sesión con Microsoft", hay dos botones: "Iniciar sesión con Microsoft" y "Iniciar sesión con ely.by".
2. Al tocar ely.by, se abre el inicio de sesión de ely.by (su página, dentro del launcher o en el navegador) y el jugador mete su cuenta de ely.by.
3. Al volver, Obsidian muestra el nombre y la skin de esa cuenta, igual que hace hoy con Microsoft.
4. El jugador puede tener las dos cuentas guardadas y cambiar entre ellas sin borrar nada; la que esté activa es la que se usa para entrar a los servidores.
5. Si el jugador cierra sesión en ely.by, vuelve a la pantalla de elegir cuenta; su cuenta de Microsoft, si la tiene, sigue ahí.

## Enfoque técnico

Lo que ya existe y se reutiliza:

- El inicio de sesión con Microsoft ya existe y funciona: `crates/horizon-client/src/title/obsidian_perfil.rs` tiene el flujo completo — estado `SinSesion`, botón `t("iniciar", "Iniciar sesión con Microsoft")`, texto `t("cuenta_ms", "Cuenta Microsoft")` y `t("conectando", "Conectando con Microsoft…")`, y «una sesión de Microsoft guardada que se le pasa al juego para esa partida». Es decir, el launcher ya sabe guardar una sesión y entregársela al juego; ely.by usaría el mismo camino con otro proveedor.
- La pantalla de Perfil/Cuenta ya existe (`obsidian_perfil.rs` y su carpeta `obsidian_perfil/`); añadir un segundo botón es extender esa pantalla, no crear una nueva.
- La clave pública de Minecraft Services (`horizon-server-files/src/profiles.rs`) ya se usa para las sesiones; ely.by tiene su propio servicio de claves y habría que pedirlas a él cuando la sesión activa sea de ely.by.

Lo nuevo:

- **Flujo de ely.by.** No se localizó ningún código de ely.by en el proyecto: hay que implementar su inicio de sesión (OAuth, como el de Microsoft) desde cero, con su página de autorización y el intercambio del código por un token. Antes de escribirlo hay que leer la documentación de ely.by y confirmar el flujo exacto.
- **Guardar dos cuentas.** Hoy se guarda una sesión (Microsoft); hay que guardar la sesión de ely.by aparte, con su token y su fecha de caducidad, y saber cuál está activa.
- **Skin y nombre de ely.by.** Al iniciar con ely.by, pedir su perfil (nombre y skin) y mostrarlo en la píldora de cuenta de Inicio, igual que se hace con Microsoft.
- **Qué pasa en los servidores.** No todos los servidores aceptan cuentas de ely.by: los servidores en modo online de Mojang/Microsoft pueden rechazarlas. Al entrar a un servidor con una cuenta de ely.by, si el servidor la rechaza hay que explicarlo, no dejar al jugador con un error raro.

## Riesgos y límites

- **ely.by es un tercero.** No es Mojang ni Microsoft: es un servicio externo con sus propias condiciones y su propia seguridad. Hay que revisar sus términos y su política de datos antes de pedirle a nadie que meta su cuenta ahí, y dejar claro en la app que es un servicio externo.
- **No todos los servidores lo aceptan.** Un jugador con ely.by puede entrar a unos servidores y a otros no. Si no se explica, parecerá que Obsidian falla cuando es el servidor el que no lo admite.
- **Las cuentas se pueden robar.** Guardar tokens exige guardarlos bien (cifrados, no en texto plano) y poder revocarlos al cerrar sesión. Esto vale para Microsoft y para ely.by.
- **Si ely.by cambia o cierra, se rompe.** Depender de un servicio externo es un riesgo: si cambia su API, el login deja de funcionar hasta que se actualice. Hay que dejar el código preparado para que, si ely.by falla, el login de Microsoft siga funcionando.
- **Solo una persona lo ha pedido.** Es un trabajo de integración con un servicio externo para un solo usuario de momento; antes de hacerlo, conviene preguntar en Discord si hay más gente que lo quiere.

## Prioridad / Fase

**Fase 3 — Experiencia, n.º 6.** Va en la segunda mitad de la Fase 3: es una integración nueva con un tercero, solo la ha pedido una persona, y antes conviene confirmar que hay más gente que la quiere.

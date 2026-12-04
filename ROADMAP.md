# Roadmap — Obsidian Better Together

Estado actual y plan a partir de los commits del repo, los issues pendientes y los reportes de la comunidad (Discord, Drive y WhatsApp). Actualizado: 3 dic 2026.

## Dónde estamos

- **Repo:** solo README en `main` (3 commits, todos de documentación). No hay código Android en `main`.
- **Versión en pruebas:** 0.6.0-beta.2 (APK arm64-v8a, Android 8+).
- **Issues abiertos en GitHub:** 5.
  - #1 Crash al abrir Minecraft Rust Edition (gikoco93-hub).
  - #2, #5, #6 Soporte 32-bit / armeabi-v7a (Gabrieldnz69, SugarDaddy696, rickrolledhahaha302-boop). Decidido el 3 dic 2026: no se hará soporte 32-bit. #5 y #6 duplican a #2.
  - #4 Importar mundos (chrisnaarya450-jpg).
- **Bandeja de reportes:** Discord (servidor «Obsidian: BETTER TOGETHER»), archivos de Drive (575 reportes auto-generados, beta.2) y WhatsApp (comunidad; Taller de Errores y Forja de Ideas leídos el 3 dic: 2 errores nuevos de Alejandro y 2 sugerencias nuevas, Ramsés y Gabriel). Listas completas en `ERRORES_CONOCIDOS.md` y `SUGERENCIAS_CONOCIDAS.md`.

## Fase 1 — Estabilidad (lo primero)

El cierre al abrir es lo más reportado y lo que más usuarios deja fuera. Atacar en este orden:

1. **Atlas 4096x6144 no cabe en GPU 4096x4096** — 38 reportes, 6 modelos (TECNO KG6k, Samsung SM-A037F). El atlas compartido excede el límite de textura de estas GPU.
2. **Pánico wgpu en Samsung SM-S911U** — 20 reportes, 2 modelos. Panic en `wgpu-30.0.1/src/util/device.rs:72`.
3. **Clave pública de Minecraft Services** — 52 reportes, 26 modelos. `Failed to request Minecraft Services public key`.
4. **Cierre al abrir (general)** — 6 usuarios en Discord + issue #1. Incluye gama alta (S23 Plus, 12 GB RAM). ifeow ya indicó que era compilación de shaders / renderizado y que queda en la siguiente actualización.
5. **Pánico wgpu (descriptor.rs, Vulkan)** — 8 reportes, 6 modelos.
6. **Texturas no caben en el atlas** — 6 reportes, 2 modelos.
7. **SIGSEGV nativo** — 13 reportes.
8. **No se pueden añadir servidores** — 1 usuario en WhatsApp (Alejandro, video).
9. **No se ve lo que escribes con resolución estirada** — 1 usuario en WhatsApp (Alejandro, video).

## Fase 2 — Alcance (que más gente pueda jugar)

1. **Importar mundos** — issue #4 + 1 en WhatsApp (Gabriel). Ya está en el roadmap. Primera candidata para evaluar egui en pantallas nuevas.
2. **Soporte de teclado y mouse** — 4 personas en Discord. Lo más pedido junto con el cierre. ifeow: «próximamente».

## Fase 3 — Experiencia (lo que pide la comunidad)

1. **Renderizador OpenGL ES** — para equipos sin Vulkan (errores visuales).
2. **App totalmente en inglés** — la mitad del layout táctil está en español.
3. **Botones arrastrables** — poder mover los botones.
4. **Mejor soporte de mods y mouse virtual** — mods y texture packs no se instalan (1 reporte en Discord).
5. **Voice chat**.
6. **Login con ely.by**.
7. **Importar controles de Pojav / droidbridge / Zalith / MJ launcher**.
8. **Soporte para los mods de Sunrise** — 1 en WhatsApp (Gabriel).
9. **Servidor oficial de Obsidian con minijuegos** — 1 en WhatsApp (Ramsés). Solo para miembros, con registro y verificación.
10. **«Hyper punchy»** — sin definir qué es; ifeow: no sabe qué es y no hay presupuesto.

## Fuera de alcance por ahora

- **Soporte 32-bit (armeabi-v7a):** decidido que NO se hará (3 dic 2026). Lo pidieron 4 personas (issues #2, #5, #6 y 1 en Discord), pero no entra en el plan.
- **Error del Narrador** (372 reportes, 139 modelos) y **aviso JVM** (48 reportes): casi seguro ruido de arranque, no la causa del cierre. No priorizar.
- **Agua plana / fullbright / letras en el chat:** 1 reporte cada uno en Discord. Revisar después de la Fase 1.

## Cómo se actualiza este roadmap

Cada vez que la bandeja junte reportes nuevos (Discord, WhatsApp, Drive), se actualizan `ERRORES_CONOCIDOS.md` y `SUGERENCIAS_CONOCIDAS.md` con su conteo, y este roadmap se reordena si cambia lo más repetido. Nada se publica en GitHub sin que Angel revise la lista antes.

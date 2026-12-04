# Errores conocidos — Obsidian Better Together

Lista de errores reportados por la comunidad, ordenados por cantidad de personas o equipos distintos que los reportaron. Un mismo usuario o modelo cuenta una sola vez, aunque lo haya reportado varias veces.

Fuentes: Discord (servidor «Obsidian: BETTER TOGETHER»), archivos de Drive (575 reportes auto-generados, versión 0.6.0-beta.2), WhatsApp (Taller de Errores, 3 dic 2026) y GitHub (issues abiertos). Actualizado: 4 dic 2026 (segunda opinión + rondas 2 y 3, compilación verificada).

## Cómo leer el conteo

- **Discord / GitHub:** número de usuarios distintos que lo reportaron.
- **Drive:** número de modelos de teléfono distintos que lo registraron (los reportes no traen ID de usuario; el modelo es lo más cercano a una ID).
- **Reportes:** total de reportes en Drive para ese error (sin deduplicar).

---

## 1. La app se cierra al abrirla / no deja entrar al juego

- **Discord:** 6 usuarios (avie3_, aravind_jithu, luis_11209, reynaldoidk, seifou__gg_23166, adrin05767). Incluye gama alta: S23 Plus (Snapdragon 8 Gen 2), 12 GB de RAM.
- **GitHub:** issue #1 (gikoco93-hub) — «Obsidian Launcher crashes when I try to open Minecraft Rust Edition».
- **Drive:** se refleja en los errores técnicos de abajo (atlas, pánicos wgpu, SIGSEGV) y en 269 reportes con resultado «process_terminated_or_killed_by_android» y 247 con «returned_to_launcher».
- **Nota:** ifeow ya respondió en Discord que era un problema en la compilación de los shaders / renderizado y que está solucionado para la siguiente actualización.

## 2. El atlas 4096x6144 no cabe en GPU 4096x4096

- **Drive:** 38 reportes, 6 modelos distintos.
- **Modelos más afectados:** TECNO KG6k (13), Samsung SM-A037F (9).
- **Error:** `[Render thread/ERROR]: Horizon crashed: the shared atlas is 4096x6144; this GPU allows 4096x4096`.
- **Solución:** ya corregido en el código por el commit `6186370acb` (el atlas respeta el límite de la GPU). Los reportes son de la beta.2.

## 3. Pánico wgpu (device.rs)

- **Drive:** 20 reportes, 2 modelos distintos.
- **Modelo más afectado:** Samsung SM-S911U (17).
- **Error:** `[unnamed/ERROR]: Caught previously unhandled exception in thread Render thread: panicked at wgpu-30.0.1/src/util/device.rs:72:18`.
- **Solución:** si el pánico es del driver Vulkan, se escribe la marca `vulkan-failed` y el siguiente arranque usa OpenGL ES. El primer cierre no se evita. Verificado que compila (`tools/android.sh check`, 0 errores).

## 4. Fallo al pedir la clave pública de Minecraft Services

- **Drive:** 52 reportes, 26 modelos distintos.
- **Error:** `[Services keys/ERROR]: Horizon: Failed to request Minecraft Services public key`.
- **Solución:** no cierra el juego (es un fallo de red, 15 s de espera). En Android ahora se registra como aviso, no como error, para que no parezca un fallo del juego. Verificado que compila (`tools/android.sh check`, 0 errores).

## 5. Pánico wgpu (descriptor.rs, Vulkan)

- **Drive:** 8 reportes, 6 modelos distintos.
- **Error:** `[unnamed/ERROR]: Caught previously unhandled exception in thread Render thread: panicked at third_party/wgpu-hal/src/vulkan/descriptor.rs:208:55`.
- **Solución:** el error `ERROR_FRAGMENTED_POOL` ya no es un pánico (`unreachable!`), ahora devuelve un error y el juego puede caer a OpenGL ES. Verificado que compila (`tools/android.sh check`, 0 errores).

## 6. Las texturas no caben en el atlas 4096x4096

- **Drive:** 6 reportes, 2 modelos distintos.
- **Error:** `[Render thread/ERROR]: Horizon crashed: the textures (4946 images, 14933463 texels) do not fit a 4096x4096 atlas`.
- **Solución:** una ronda más de reducción de texturas (umbral 32: `[512, 256, 128, 64, 32]`) para que quepan en el atlas. Verificado que compila (`tools/android.sh check`, 0 errores).

## 7. Mods y texture packs no se instalan

- **Discord:** 1 usuario (yazama69).

## 8. Agua plana / los shaders muestran agua vanilla

- **Discord:** 1 usuario (itszhenno.).

## 9. Fullbright no funciona al entrar a un servidor

- **Discord:** 1 usuario (argie3528).

## 10. Las letras no funcionan en el chat

- **Discord:** 1 usuario (anyonekosmebk).

## 11. El juego modded falla en Samsung de gama alta

- **Discord:** 1 usuario (i.dont.know.what.should.i.put.in) — «high end Samsung is always bugging in some launcher, well it always failed to run modded game».

## 12. Cierre nativo SIGSEGV

- **Drive:** 13 reportes con señal SIGSEGV (11).
- **Causa (segunda opinión, 3 dic 2026):** solo pasa en GPU **Mali-G57 / Mali-G57 MC2** (11 de 13). Mali-G57: 90 teléfonos, 6 con SIGSEGV. Mali-G57 MC2: 118 teléfonos, 5 con SIGSEGV. Todos los demás GPU: 0. Es el ~5% de los teléfonos con Mali-G57.
- **Solución:** tras un SIGSEGV en Mali-G57, el siguiente arranque usa OpenGL ES (se escribe la marca `vulkan-failed`). El primer cierre no se evita. Verificado que compila (`tools/android.sh check`, 0 errores, 4 dic 2026).

## 13. No se pueden añadir servidores

- **WhatsApp (Taller de Errores):** 1 usuario (Alejandro, +34 633 45 42 00, 3 dic 2:16 p.m., video).
- **Causa (confirmada, 3 dic 2026):** el teclado tapa el botón Done. La pantalla de Añadir servidor no se subía con el teclado (solo el chat lo hacía). Done está en `quarter(h)+114`, en la mitad baja de la pantalla.
- **Solución:** la pantalla de Añadir/Editar servidor (y Conexión directa y Añadir amigo) ahora sube con el teclado para que Done quede visible. Verificado que compila (`tools/android.sh check`, 0 errores, 4 dic 2026). Falta probarlo en el POCO.

## 14. No se ve lo que escribes con resolución estirada

- **WhatsApp (Taller de Errores):** 1 usuario (Alejandro, +34 633 45 42 00, 3 dic 2:19 p.m., video).
- **Causa:** la altura del teclado llegaba en píxeles reales de pantalla pero se dividía por `batch.scale` (buffer reducido con resolución estirada), así que el chat se subía de menos y quedaba bajo el teclado.
- **Solución:** el chat ahora divide la altura del teclado entre `surface_stretch().1`. Verificado que compila (`tools/android.sh check`, 0 errores).

---

## Ruido de arranque (no es lo primero a atacar)

Estos aparecen en casi todos los intentos y casi seguro no son la causa del cierre. Se dejan aquí para no perderlos.

- **Error del Narrador** — Drive: 372 reportes, 139 modelos. `[Narrator/ERROR]: Error while loading the narrator: Unsupported platform android`.
- **Aviso JVM «spurious callback»** — Drive: 48 reportes, 32 modelos. El resultado fue salida normal en 44 de ellos.

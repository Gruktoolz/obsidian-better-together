# Reporte de errores Obsidian — Claude (3 dic 2026)

> **Verificación (Pecas, 3 dic 20:57):** después de este reporte corrí `tools/android.sh check` en la PC y **pasó con 0 errores** (`Finished dev profile in 47.46s`). Las correcciones de abajo SÍ compilan. Lo que Claude marcó como "check: no ejecutado" quedó verificado por mí.

> **Segunda opinión y ronda 2 (Pecas, 3 dic 21:30 – 4 dic 02:08):** segunda revisión encontró la causa del SIGSEGV (GPU Mali-G57) y confirmó que el teclado tapa el botón Done al añadir servidores. Claude implementó ambas correcciones (ronda 2) y arregló un error de compilación que dejó (ronda 3). Corrí `tools/android.sh check` en la PC y **pasó con 0 errores** (`Finished dev profile in 12.52s`). Las correcciones de las rondas 2 y 3 SÍ compilan. Detalle en #7 y #13 abajo.

## Aviso importante: `tools/android.sh check` NO se pudo ejecutar

En esta sesión (no interactiva) `tools/android.sh check` y `cargo check` piden aprobación y fueron denegados. **Ninguna corrección está verificada por compilador.** Todos los cambios son pequeños y los revisé a mano (tipos, visibilidad de `super::get_unexpected_err`, `surface_stretch` ya es `pub` en `horizon_client::android`). Hay que correr `tools/android.sh check` antes de dar nada por bueno.
Nota: `grep` trata `crates/horizon-client-render/src/hud.rs` como binario; usar `grep -a`.

No cambié la versión ni el versionCode, ni nada de `android-launcher`.

---

## Fase 1

### 2. Atlas 4096x6144 no cabe en GPU 4096x4096
- **Causa:** el atlas se calcula en `crates/horizon-client-render/src/hud.rs` (`HudAtlas::layout`, ~1203; límite por `atlas_side_limit`, 143). Antes de beta.3 no se respetaba el límite de la GPU: con el ancho de 4096 las texturas por defecto necesitan 4096x5120+ de alto. El error sale de `crates/horizon-client-render/src/gfx.rs:3732`.
- **Estado:** ya corregido en el árbol por el commit `6186370acb` (`layout_shrinking` hud.rs:1139 reduce texturas por rondas; `set_gpu_texture_limit` hud.rs:134; límite recordado en `phone.rs:403`). Los reportes de Drive son de la 0.6.0-beta.2.
- **Cambio mío:** ninguno específico (ver #6).
- **check:** no ejecutado.

### 6. Texturas (4946 imágenes) no caben en atlas 4096x4096
- **Causa:** `hud.rs:1217` (`HudAtlas::layout`): tras `layout_shrinking` todavía no cabía (se reducían solo texturas de 512/256/128/64 px o más).
- **Cambio:** `hud.rs:1148` añade una ronda más de reducción (umbral 32): `[512, 256, 128, 64, 32]`.
- **check:** no ejecutado. Si aún no cupiera, sigue dando el error (no hay más reducción posible sin tocar animadas/fuentes).

### 3. Pánico wgpu `device.rs:72` (Samsung SM-S911U, 20 reportes)
- **Causa:** wgpu llena un buffer (`create_buffer_init`, "Failed to get mapped range…") cuando el driver Vulkan (Adreno 740) ya perdió el dispositivo. `crates/horizon-client/src/game/obsidian_gpu.rs:46` (`open_renderer`) ya reintenta en OpenGL ES, pero solo si el fallo ocurre al abrir el renderizador. Si ocurre después, en el hilo de render, el pánico cae en `crash.rs` (gancho `install`, rama «Caught previously unhandled exception») y no se deja marca. Código de wgpu (`wgpu-30.0.1/src/util/device.rs`) no está en el repo: no pude leer la línea 72; la causa se deduce del mensaje y del comentario de `obsidian_gpu.rs:1-6`.
- **Cambio:** `crates/horizon-client-render/src/crash.rs:607-625`: en Android, si el mensaje del pánico contiene «mapped range» o «descriptor.rs», se escribe `vulkan-failed` en la carpeta del juego; el siguiente arranque usa OpenGL ES (`obsidian_gpu.rs` ya lee esa marca).
- **Límite:** no evita el primer cierre; evita el siguiente.
- **check:** no ejecutado.

### 5. Pánico wgpu `descriptor.rs:208` Vulkan (8 reportes)
- **Causa:** `third_party/wgpu-hal/src/vulkan/descriptor.rs:208` (antes): `Err(vk::Result::ERROR_FRAGMENTED_POOL) => unreachable!()`. Algunos drivers Android devuelven ese error y wgpu lo da por imposible.
- **Cambio:** `third_party/wgpu-hal/src/vulkan/descriptor.rs:208-213`: ese caso devuelve un `DeviceError` (`super::get_unexpected_err`) en vez de pánico. Más lo de #3 (la marca `vulkan-failed` también se escribe si el mensaje trae «descriptor.rs»).
- **Límite:** el error de dispositivo puede acabar en otro fallo más tarde; es mejor que el pánico en ese punto, no una cura del driver. `ERROR_OUT_OF_POOL_MEMORY` (línea 196) lo dejé igual.
- **check:** no ejecutado.

### 4. Fallo clave pública Minecraft Services (52 reportes)
- **Causa:** `crates/horizon-server-files/src/profiles.rs:81` (`fetch_profile_key_keys`) falla al hacer la petición HTTP (sin red, filtro, tiempo agotado a 15 s). Se lanza en un hilo aparte desde `crates/horizon-client/src/game/remote.rs:1131-1144` y solo deja `ServicesKeys::Missing`. **No cierra el juego**; es el mismo mensaje que da vanilla.
- **Cambio:** `remote.rs:1139-1147`: en Android se registra como `warn` en vez de `error`, para que no parezca un fallo del juego en los reportes.
- **check:** no ejecutado.

### 1. Cierre al abrir / no deja entrar (6 usuarios + issue #1)
- **Causa:** no es un solo fallo; es la suma de #2, #3, #5, #6 y #7 (todos terminan en cierre en el arranque o al abrir mundo). No encontrada una causa única en el código. Ifeow ya dijo que era compilación de shaders; el mecanismo de reintento está en `obsidian_gpu.rs`.
- **Cambio:** los de #3, #5 y #6.
- **check:** no ejecutado.

### 7. SIGSEGV nativo (13 reportes)
- **Causa (ronda 1):** **no encontrada en el código.** Solo hay manejo de diagnóstico (`Diagnostics.kt:498`, `back_bridge.rs:115` es una prueba controlada). Un SIGSEGV en el driver de GPU no deja pánico de Rust; sin tombstone no se sabe la función. Las marcas de `obsidian_gpu.rs` (OpenGL ES tras fallo; PowerVR Rogue) son la mitigación existente.
- **Causa (segunda opinión, Pecas, 3 dic 21:10):** el SIGSEGV **solo pasa en GPU Mali-G57 / Mali-G57 MC2**: 11 de 13 reportes. Mali-G57: 90 teléfonos, 6 con SIGSEGV. Mali-G57 MC2: 118 teléfonos, 5 con SIGSEGV. Todos los demás GPU (Mali-G52, PowerVR Rogue GE8320, Adreno 610/710/740/619, Mali-G68/G615/G76): 0 con SIGSEGV. Es el ~5% de los teléfonos con Mali-G57. Es un fallo del driver Vulkan de Mali-G57 con algo que hace el juego (no se pudo probar qué exactamente: shader, textura, etc.).
- **Hallazgo (ronda 2):** ya existía un mecanismo en Kotlin (`GraphicsStartupRecovery.kt`, `graphics-recovery.json`) que debía forzar OpenGL ES tras un crash nativo, pero **está muerto**: exige que el juego rellene `graphics-startup.json` (`backend`, `process_id`, `stage`) y nadie en Rust lo escribe; tampoco nadie en Rust lee `force_gles`/`graphics-recovery.json`. Nunca se cumple `eligible()`. No se tocó (arreglarlo exige código nuevo en Rust y es más amplio).
- **Cambio (ronda 2):** enganche en el lado Kotlin, el único que se entera del crash nativo: `android-launcher/.../diagnostics/GraphicsStartupRecovery.kt`, `markMaliNativeCrash` + `isMaliG57` y `recordFailure` (que ya llama `Diagnostics.kt:771`). Si la salida correlada del intento es SIGSEGV nativo (señal 11, mismo pid, proceso y hora) y el archivo `vulkan-gpu` (lo escribe `obsidian_gpu.rs`) contiene «Mali-G57», escribe `vulkan-failed` en la carpeta del juego. El siguiente arranque con API Auto usa OpenGL ES (`obsidian_gpu.rs` `open_renderer`). Opción mínima: solo Mali-G57/MC2 y solo tras un crash nativo registrado (5% de fallo ahí, 0% en los demás). Una elección manual de API se respeta; `AppUpdateMigration` borra el marcador al actualizar. Prueba añadida: `GraphicsStartupRecoveryTest.kt`, `nativeCrashOnMaliG57WritesTheVulkanFailedMarkerOnlyThere` (no ejecutada).
- **Límite:** no evita el primer cierre; evita el siguiente. El crash se detecta en el siguiente arranque del launcher. Si `vulkan-gpu` no existe, no se marca. No se afirma qué lo causa dentro del driver.
- **check:** verificado por Pecas (ronda 2 + ronda 3, `Finished dev profile in 12.52s`, 0 errores).

---

## Fase 2 (WhatsApp, Alejandro)

### 14. No se ve lo que escribes con resolución estirada
- **Causa:** `crates/horizon-client/src/game/obsidian_chat.rs:13` (`obsidian_chat_shift`). La altura del teclado llega de Kotlin (`HorizonNativeActivity.kt:289-308`) en **píxeles reales de pantalla**, pero se dividía por `batch.scale`, que sale del buffer reducido (resolución estirada, `phone_perf.rs:89`). El chat se subía de menos y quedaba bajo el teclado. Ya existía `horizon_client::android::surface_stretch()` (android.rs:122), usada en `obsidian_perfiles_draw.rs:118`, pero no aquí.
- **Cambio:** `obsidian_chat.rs:16-22`: se divide la altura del teclado entre `surface_stretch().1` antes de pasarla a GUI. El toque de los botones usa la misma función, así que queda coherente. **Ronda 2:** ese cálculo se extrajo a `keyboard_height_gui(scale)` en `android.rs` y el chat la usa ahora (mismo comportamiento, sin duplicar código); la misma función alimenta el desplazamiento de la pantalla de servidores (#13).
- **Límite:** solo cubre el **chat** y las pantallas de servidores (#13). Otras pantallas del título no tienen subida por teclado.
- **check:** no ejecutado (ronda 1); verificado por Pecas tras rondas 2 y 3 (`Finished dev profile in 12.52s`, 0 errores).

### 13. No se pueden añadir servidores
- **Lo que vi (ronda 1):** la lógica de añadir (`crates/horizon-client/src/multiplayer.rs:1455-1463` abre la pantalla; `:1611-1645` guarda con el botón Done id 50) es correcta. Done solo está activo si `servers::parse_address(address).is_some()` (`multiplayer.rs:694`). Los botones Done/Cancelar se dibujan a `quarter(h)+114/138` GUI (`:689-704`) y las pantallas del título no se suben por encima del teclado de Android (solo el chat lo hace), por lo que el teclado puede tapar el campo de dirección y el botón Done.
- **Causa (ronda 1):** **no encontrada con certeza en el código** (no vi el video). Hipótesis: teclado tapando Done/campo; con resolución estirada empeora por lo mismo que #14.
- **Causa (confirmada, segunda opinión, Pecas, 3 dic 21:10):** el desplazamiento por teclado (`obsidian_chat_shift`) SOLO se usa en el chat, NUNCA en la pantalla de servidores. Los botones de la pantalla Editar están en `quarter(h)+72` (packs, id 60), `quarter(h)+114` (Done, id 50) y `quarter(h)+138` (Cancel, id 59). Cuando se abre el teclado en Añadir servidor, tapa el botón Done (está en la mitad baja). El campo de dirección está arriba (y=66..126), así que lo que quedaba tapado era sobre todo Done.
- **Cambio (ronda 2):** se aplica el mismo desplazamiento por teclado a la pantalla Añadir/Editar servidor (y a Conexión directa y Añadir amigo, que comparten el dibujo):
  - `crates/horizon-client/src/android.rs` (tras `surface_stretch`): nueva `keyboard_height_gui(scale)`: altura del teclado en unidades GUI, con el mismo cálculo que ya usaba el chat.
  - `crates/horizon-client/src/game/obsidian_chat.rs:13`: el chat usa ahora esa función (mismo comportamiento, sin duplicar código).
  - `crates/horizon-client/src/multiplayer.rs` (`lift_for_keyboard`, antes de `focused_field`): cuánto subir la pantalla para que Done/Join quede 4 unidades por encima del teclado; máx. 56 (el campo de dirección sigue visible); 0 en otras pantallas.
  - `crates/horizon-client/src/title.rs`: campo `keyboard_lift`; en el dibujo de `Mode::Multiplayer` se calcula, se pasa el cursor sumando el desplazamiento y se mueve lo dibujado con `translate_since`; `click` y `press_field` suman el desplazamiento al toque (`keyboard_lift_now`).
- **Corrección de compilación (ronda 3):** `title.rs` se compila dentro de `horizon-client-lib` y no ve el módulo `android` del crate `horizon-client`. Se usó el patrón del portapapeles (`clipboard::ANDROID_SET`): un puntero a función registrado al arrancar. `crates/horizon-client-input/src/window.rs:736-739`: nuevo `pub static ANDROID_KEYBOARD_HEIGHT_GUI: OnceLock<fn(f32) -> f32>` (solo Android). `crates/horizon-client/src/android.rs:293`: tras `register_clipboard()`, registra `keyboard_height_gui` en esa estática. `crates/horizon-client/src/title.rs:3380-3382`: lee la estática (`map_or(0.0, ..)`; sin registro, 0).
- **Límite:** no se probó en el POCO. Cancel puede quedar bajo el teclado en pantallas muy bajas (el límite de 56 prioriza Done y el campo). Sin prueba unitaria de `lift_for_keyboard`.
- **check:** verificado por Pecas (ronda 2 + ronda 3, `Finished dev profile in 12.52s`, 0 errores).

---

## Errores que NO pude corregir
- **#7 SIGSEGV nativo (ronda 1):** causa no está en el código (driver nativo). **Actualización ronda 2:** causa encontrada (solo Mali-G57/MC2, ~5% de esos teléfonos) y mitigación aplicada (tras un SIGSEGV en Mali-G57, el siguiente arranque usa OpenGL ES). El primer cierre no se evita.
- **#13 No se pueden añadir servidores (ronda 1):** causa no confirmada; hipótesis sin arreglo aplicado. **Actualización ronda 2:** causa confirmada (teclado tapa Done) y corrección aplicada (la pantalla sube con el teclado). Falta probarlo en el POCO.
- **#3 / #5:** mitigados (el siguiente arranque va a OpenGL ES, ya no hay `unreachable!`), pero el primer fallo del driver no se evita.
- **#1:** agregado de los demás; sin causa única.
- **Todos (ronda 1):** sin `check` por falta de permiso para ejecutarlo. **Actualización:** Pecas verificó la compilación tras las rondas 1, 2 y 3 (`tools/android.sh check`, 0 errores).

## Archivos tocados
- `third_party/wgpu-hal/src/vulkan/descriptor.rs`
- `crates/horizon-client-render/src/crash.rs`
- `crates/horizon-client-render/src/hud.rs` (una línea)
- `crates/horizon-client/src/game/remote.rs`
- `crates/horizon-client/src/game/obsidian_chat.rs`
- Ronda 2: `crates/horizon-client/src/android.rs`, `crates/horizon-client/src/multiplayer.rs`, `crates/horizon-client/src/title.rs`, `android-launcher/app/src/main/kotlin/dev/obsidianreborn/android/diagnostics/GraphicsStartupRecovery.kt` (+ test `GraphicsStartupRecoveryTest.kt`)
- Ronda 3: `crates/horizon-client-input/src/window.rs`, `crates/horizon-client/src/android.rs`, `crates/horizon-client/src/title.rs`

Nota para el verificador de Obsidian: no añadí marcas `obsidian:hook`; si `obsidian/verificar.py` exige registrar estos cambios en el manifiesto/parches, hay que hacerlo aparte.

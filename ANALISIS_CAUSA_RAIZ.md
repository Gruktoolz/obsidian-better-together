# Reporte de errores Obsidian — Claude (3 dic 2026)

> **Verificación (Pecas, 3 dic 20:57):** después de este reporte corrí `tools/android.sh check` en la PC y **pasó con 0 errores** (`Finished dev profile in 47.46s`). Las correcciones de abajo SÍ compilan. Lo que Claude marcó como "check: no ejecutado" quedó verificado por mí.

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
- **Causa:** **no encontrada en el código.** Solo hay manejo de diagnóstico (`Diagnostics.kt:498`, `back_bridge.rs:115` es una prueba controlada). Un SIGSEGV en el driver de GPU no deja pánico de Rust; sin tombstone no se sabe la función. Las marcas de `obsidian_gpu.rs` (OpenGL ES tras fallo; PowerVR Rogue) son la mitigación existente.
- **Cambio:** ninguno.

---

## Fase 2 (WhatsApp, Alejandro)

### 14. No se ve lo que escribes con resolución estirada
- **Causa:** `crates/horizon-client/src/game/obsidian_chat.rs:13` (`obsidian_chat_shift`). La altura del teclado llega de Kotlin (`HorizonNativeActivity.kt:289-308`) en **píxeles reales de pantalla**, pero se dividía por `batch.scale`, que sale del buffer reducido (resolución estirada, `phone_perf.rs:89`). El chat se subía de menos y quedaba bajo el teclado. Ya existía `horizon_client::android::surface_stretch()` (android.rs:122), usada en `obsidian_perfiles_draw.rs:118`, pero no aquí.
- **Cambio:** `obsidian_chat.rs:16-22`: se divide la altura del teclado entre `surface_stretch().1` antes de pasarla a GUI. El toque de los botones usa la misma función, así que queda coherente.
- **Límite:** solo cubre el **chat**. Los campos de pantallas del título (p. ej. Añadir servidor) no tienen subida por teclado.
- **check:** no ejecutado.

### 13. No se pueden añadir servidores
- **Lo que vi:** la lógica de añadir (`crates/horizon-client/src/multiplayer.rs:1455-1463` abre la pantalla; `:1611-1645` guarda con el botón Done id 50) es correcta. Done solo está activo si `servers::parse_address(address).is_some()` (`multiplayer.rs:694`). Los botones Done/Cancelar se dibujan a `quarter(h)+114/138` GUI (`:689-704`) y las pantallas del título no se suben por encima del teclado de Android (solo el chat lo hace), por lo que el teclado puede tapar el campo de dirección y el botón Done.
- **Causa:** **no encontrada con certeza en el código** (no vi el video). Hipótesis: teclado tapando Done/campo; con resolución estirada empeora por lo mismo que #14.
- **Cambio:** ninguno (requeriría subir toda la pantalla de servidores con el teclado, cambio mayor que no pude compilar ni probar).

---

## Errores que NO pude corregir
- **#7 SIGSEGV nativo:** causa no está en el código (driver nativo).
- **#13 No se pueden añadir servidores:** causa no confirmada; hipótesis sin arreglo aplicado.
- **#3 / #5:** mitigados (el siguiente arranque va a OpenGL ES, ya no hay `unreachable!`), pero el primer fallo del driver no se evita.
- **#1:** agregado de los demás; sin causa única.
- **Todos:** sin `check` por falta de permiso para ejecutarlo.

## Archivos tocados
- `third_party/wgpu-hal/src/vulkan/descriptor.rs`
- `crates/horizon-client-render/src/crash.rs`
- `crates/horizon-client-render/src/hud.rs` (una línea)
- `crates/horizon-client/src/game/remote.rs`
- `crates/horizon-client/src/game/obsidian_chat.rs`

Nota para el verificador de Obsidian: no añadí marcas `obsidian:hook`; si `obsidian/verificar.py` exige registrar estos cambios en el manifiesto/parches, hay que hacerlo aparte.

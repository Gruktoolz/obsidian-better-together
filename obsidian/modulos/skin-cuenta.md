# skin-cuenta (la skin de la cuenta de Minecraft en el launcher)
**Qué hace:** al iniciar sesión con Microsoft (y cada vez que se renueva la sesión al pulsar Jugar) el launcher descarga la skin activa de la cuenta y la muestra en **Jugar** (modelo 3D) y en **Perfiles** (avatar y vista previa), en lugar del Steve del perfil sin conexión. Antes la interfaz solo miraba la skin del perfil offline, aunque hubiera cuenta.
**Archivos propios:** `storage/AccountSkin.kt` (descarga con HTTPS solo desde `textures.minecraft.net`, ≤ 256 KB, validada con `SkinManager.validateSkinBytes`, guardada bajo la clave `msa_<nombre>` y el modelo clásico/slim).
**Enganches (`obsidian:hook skin-cuenta`):** `auth/MicrosoftAccount.kt` (`MinecraftSession.skinUrl/skinSlim`, leídos de `/minecraft/profile` → `skins[ACTIVE]`), `MainActivity.kt` (`syncAccountSkin` tras el login y tras renovar), `ui/launcher/PlayPage.kt` y `ui/launcher/VersionAndProfilePage.kt` (qué skin se dibuja).
**El juego:** con cuenta Microsoft recibe `--session-file` (el motor obtiene la skin de la cuenta); el modo sin conexión sigue usando `--skin` del perfil.
**Límites:** la skin se sincroniza al iniciar sesión y al renovar (Jugar); no hay botón de «actualizar ahora». Cambiar la skin en minecraft.net se ve en la siguiente renovación. No se puede cambiar la skin de la cuenta desde el launcher (solo verla).
**Probar:** `adb logcat -s` no aplica; comprobar que existe `files/game/skins/msa_<nombre>.png` tras iniciar sesión (build debug) y que Jugar/Perfiles la muestran.

## Corrección tras la primera prueba (2026-11-12)
La skin no se veía en Jugar/Perfiles aunque en el juego sí: Mojang devuelve las texturas como `http://textures.minecraft.net/...` y `AccountSkin` solo admitía `https://` (el motor, `skins.rs`, admite ambas). Ahora se pasa a https (mismo host). Además, **al abrir el launcher con sesión ya iniciada** se busca la skin por UUID en el servidor de sesión público (`syncByUuid`, sin token, igual que hace el juego con un jugador), así no hace falta volver a iniciar sesión ni pulsar Jugar. Si falla, queda `account_skin_sync_failed` en los diagnósticos.

## Perfiles: ranuras (2026-11-12)
- La skin sincronizada es la de la **ranura seleccionada** (una sola vez, sin duplicarla en otra ranura); las demás ranuras conservan las del perfil sin conexión.
- Las cinco ranuras están activas: una **sin skin** ya no muestra a Steve sino el mismo personaje en blanco pálido a baja opacidad (68 %) con una cruz «+» encima (tocar = añadir skin).
- Las cabezas de las ranuras no seleccionadas **giran con naturalidad hacia la seleccionada** (`PlayerLookTarget` + los resortes de `PlayerMotion`; el punto es la cara de la tarjeta seleccionada medida con `onGloballyPositioned`), como si todos la miraran.
- **Toques:** un toque sobre una ranura (skin o silueta) **solo la selecciona**. El menú «Elegir nueva skin / Ver cuerpo completo» (ranura con skin) y el selector de skin (ranura vacía) se abren únicamente con la **cruz «+»** (su área táctil) o con **doble toque** (350 ms) sobre la ranura, para evitar toques accidentales.
- **Foco de luz:** la ranura activa lleva un pequeño spotlight (luz desde arriba y brillo en el suelo bajo los pies) y el panel de Skins es algo más claro; Perfiles sigue más apagada que Jugar, y la **paridad visual entre ambas pestañas** queda como tarea futura.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py skin-cuenta` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m skin-cuenta --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py skin-cuenta --base <ref>` y `--aplicar`.

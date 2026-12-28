# launcher (lanzador)
**Qué hace:** la app Android en Kotlin: login Microsoft (ventana `auth/MicrosoftLinkActivity`), servidores (`ui/launcher/ServersScreen.kt`), perfiles y sesión, descargas desde Mojang (`storage/MojangStore.kt`, `MojangResources.kt`), Jugar.
**Dónde:** `android-launcher/`. **Enganches en Obsidian:** ninguno.
**Con el motor:** escribe `launch.json` y `options.txt` en la instancia; `ObsidianNativeActivity.adaptLaunchArguments` convierte `--skin`/`--lang` al formato de Obsidian actual (entorno / options.txt) y fija `RUST_MIN_STACK`.
**Versión:** `app/build.gradle.kts` (`versionName`, `versionCode`).

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py launcher` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m launcher --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py launcher --base <ref>` y `--aplicar`.

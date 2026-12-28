# build-tools (compilación)
**Qué hace:** compila el motor para arm64 y el APK firmado; prepara recursos derivados.
**Archivos:** `tools/android.sh` (`check`, `build`), `tools/build-obsidian-apk.sh arm64`, `tools/prepare_android_resources.py`, `tools/prepare_java_engine.sh`.
**Requisitos:** `~/Android/Sdk` (platform 36, build-tools 36.0.0, NDK), JDK de Android Studio, `.local/` (recursos, keystore). Nombre del APK en Descargas: `Obsidian-<versión>-<AAAAMMDD-HHMM>-NUEVO-<desc>.apk`.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py build-tools` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m build-tools --sugerir` (cada FALTA con lo que había y la línea que se le parece).
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`; o traer el módulo entero de una versión anterior con `python3 obsidian/exportar.py build-tools --base <ref>` y `--aplicar`.

## 2026-11-15: perfil `obsidian` (el APK de más rendimiento)
`[profile.obsidian]` en `Cargo.toml` (hereda de `release`; LTO completo `fat`, `codegen-units = 1`, `opt-level = 3`; los pánicos siguen desenrollándose, porque el juego contiene los de shaders y controladores). Compilar con `OBSIDIAN_RUST_PROFILE=obsidian tools/build-obsidian-apk.sh arm64` (mucho más lento que `release`; usa mucha RAM al enlazar). `fast` sigue siendo el de iteración.

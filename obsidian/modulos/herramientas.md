# herramientas (verificar, marcar, exportar)
**Qué hace:** hace reproducible a Obsidian: el manifiesto lista archivos propios, enganches en Obsidian y dependencias; los scripts lo comprueban y exportan.
**Archivos:** `obsidian/manifiesto.toml` (fuente de verdad), `verificar.py`, `exportar.py`, `buscar.py`, y de catálogo: `certificar.py`, `probar_contenido.py`, `documentar_teclas.py`, `clasificar_mods.py`, `compilar_nativos.py` (ver `ACTUALIZAR.md`). Enganche: `.githooks/pre-commit` ejecuta `verificar.py`.
**Uso tras fusionar upstream:** `python3 obsidian/verificar.py`; por cada `FALTA`, leer la ficha del módulo y reaplicar solo ese enganche; o `python3 obsidian/exportar.py <modulo> --base <ref antiguo>` y `--aplicar`.
**Alta de un enganche:** añadir `[[enganche]]` al manifiesto, ejecutar `verificar.py --marcar`, actualizar ficha/INDEX/CHANGELOG.

## Ciclo de autoarreglo (2026-11-12)
`obsidian/ciclo.py` ejecuta una herramienta en bucle hasta que funcione: cada fallo abre una incidencia en `~/Obsidian-Mods/incidencias/`, se aplica el arreglo de `obsidian/reglas_ciclo.toml` si hay regla (adb sin dispositivo, red caída, cargo bloqueado o fuera del PATH, copia limpia obsoleta, disco lleno) y, si no, se avisa (`nuevas.log` + `notify-send`) y se espera barato (sondeo cada 20 s, sin gastar razonamiento) a que cambie el código o la incidencia se marque resuelta; luego reintenta. Una incidencia resuelta a mano debe acabar como regla nueva. Uso: `python3 obsidian/ciclo.py --nombre <x> -- <orden>`. Lo que ya corre bajo el ciclo: `lote_nativos.py`.

## Actualizar upstream en minutos (2026-11-12)
`actualizar.py` (informe en seco, `--fusionar`, `--probar` con las pruebas de contrato), `triage.py` (errores de compilación por módulo) y `verificar.py --sugerir` (cada enganche perdido con lo que había y la línea parecida). `verificar.py` además exige que cada archivo propio esté en git, que cada ficha explique cómo reaplicar y que las claves de `obsidian-lang/*.json` sigan existiendo en Obsidian. Medido en seco contra `origin/main` (1402 commits): 6 conflictos, cada uno con su módulo, en ~2 s.

Además (2026-11-12): `parches.py` (un parche pequeño por módulo en `obsidian/parches/`, regenerado por el pre-commit), `instalar.py` (copia de seguridad, instalación, comprobación de datos, Descargas y autoprueba), `actualizar.py --reaplicar/--semanal/--instalar-semanal`, `enganches_resumen.py` (`medidas/enganches.md`) y la skill `.claude/skills/actualizar-upstream/`.

## 2026-11-15: variables de entorno del motor en el teléfono (ayuda de pruebas)
`adb shell setprop debug.obsidian.env "OBSIDIAN_SPIKES=8 OBSIDIAN_TRACE=/sdcard/Android/data/dev.obsidian.android.debug/files/trace.json"` y reiniciar el juego: `ObsidianNativeActivity` las fija antes de arrancar el motor (solo nombres `OBSIDIAN_*` y `OBSIDIAN_*`). `OBSIDIAN_SPIKES=MS` imprime (logcat, `RustStdoutStderr`) el desglose de cada fotograma que pasa de MS ms de CPU; `OBSIDIAN_TRACE=ARCHIVO` escribe una traza de Perfetto. Quitar con `setprop debug.obsidian.env ""`.
- `OBSIDIAN_GPU_PASSES=1` (por `debug.obsidian.env`): cada 10 s, en el registro, `Obsidian gpu passes (sum X ms): <pasada>=<ms> …` con los tiempos medianos de GPU de cada pasada (las del motor y las del pack de shaders). `game/obsidian_medicion.rs`.

## PGO (optimización guiada por perfil), 2026-11-15
1. Compilar una versión instrumentada: `RUSTFLAGS="-Cprofile-generate=/sdcard/Android/data/dev.obsidian.android.debug/files --cfg obsidian_pgo" OBSIDIAN_RUST_PROFILE=obsidian tools/build-obsidian-apk.sh arm64` (mismo perfil que el final, para que el perfil case).
2. En el teléfono: `adb shell setprop debug.obsidian.env "OBSIDIAN_PGO_DUMP=1"` (el juego escribe el perfil cada 30 s; Android lo mata sin ejecutar el cierre del perfilador); jugar un rato representativo (menú, carga, recorrido, inventario).
3. `adb pull /sdcard/Android/data/dev.obsidian.android.debug/files/ <carpeta>` y fusionar: `llvm-profdata merge -o obsidian.profdata *.profraw` (el de `~/.rustup/toolchains/stable-*/lib/rustlib/*/bin/`).
4. Compilar el final: `RUSTFLAGS="-Cprofile-use=<ruta>/obsidian.profdata" OBSIDIAN_RUST_PROFILE=obsidian tools/build-obsidian-apk.sh arm64`.
El `.profdata` se guarda en `obsidian/pgo/` (no se sube si pesa mucho).
- Un valor de propiedad admite 92 bytes: hay una segunda, `debug.obsidian.env2`, que se suma a la primera. Para PGO: `env` = `OBSIDIAN_PGO_DUMP=1`, `env2` = `LLVM_PROFILE_FILE=/sdcard/Android/data/dev.obsidian.android.debug/files/o%p.raw` (sin `%m`: el modo de fusión bloquea el archivo y la memoria compartida de Android no admite bloqueos, así que la escritura fallaba).

## 2026-12-13 (0.7.0-beta.5): lectura y ajustes en vivo (`OBSIDIAN_LIVE=1`)
`adb shell setprop debug.obsidian.env "OBSIDIAN_LIVE=1"` y reiniciar el juego (se puede sumar `OBSIDIAN_GPU_PASSES=1` en la misma propiedad). Entonces, sin compilar más: cada 5 s el registro trae `Obsidian live: pack=… fps=… shadow_rate=… (in force N) auto_quality=… level=… thermal_guard=… shader_auto=… shader_scale=… render_distance=…`, y cada 3 s el juego lee `debug.obsidian.cmd`: un valor nuevo como `adb shell setprop debug.obsidian.cmd "shadow_rate=5 auto_quality=0"` se aplica en memoria (claves: `shadow_rate`, `auto_quality`, `thermal_guard`, `shader_auto`) y no toca los ajustes guardados. Código: `game/obsidian_medicion.rs` (`obs_en_vivo`, `apply_live_command`). Solo Android.

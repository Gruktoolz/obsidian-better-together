# Actualizar Obsidian Android a una versión nueva de Obsidian (receta de minutos)

Objetivo: dejar Obsidian Android a la par de Obsidian upstream (`main`) sin releer nada de lo hecho. Todo lo propio está en el manifiesto; solo hay que reaplicar lo que upstream movió.

> **Regla de oro: la actualización NUNCA se hace en la carpeta de trabajo** (la que compila y está instalada en el teléfono). `--fusionar` crea una carpeta nueva (`git worktree` en `../obsidian-actualizar-<fecha>`, rama `obsidian/actualizar-<fecha>`, con el mismo `.local` enlazado); todo lo demás se hace allí. Su primera compilación es completa (carpeta `target` propia, tarda y ocupa disco). Solo cuando compila, pasa las pruebas y se probó en el POCO se promueve (`--promover`, avance rápido) y se retira la carpeta.

## La receta corta (agente o persona; ≈5 comandos, pocos tokens)
```sh
python3 obsidian/actualizar.py                 # 1. EN SECO (solo `git fetch`): qué choca, a qué módulo, qué anclas se movieron → .local/actualizacion.md
python3 obsidian/actualizar.py --fusionar      # 2. CARPETA NUEVA ../obsidian-actualizar-<fecha> + merge allí; lista los conflictos con su módulo/ficha
cd ../obsidian-actualizar-<fecha>               #    desde aquí, todo en la carpeta nueva
#   resolver SOLO esos archivos (git rerere repite lo ya resuelto), git add, git commit
python3 obsidian/verificar.py --sugerir        # 3. cada FALTA con «así estaba» y la línea que se le parece ahora (reaplicar y repetir)
python3 obsidian/verificar.py --marcar         #    deja las marcas `obsidian:hook` y comprueba que no falta nada (0 problemas)
tools/android.sh check 2>&1 | python3 obsidian/triage.py   # 4. errores de compilación agrupados por módulo (qué ficha abrir)
python3 obsidian/actualizar.py --probar        # 5. pruebas de contrato: lo que Obsidian supone de Obsidian sigue cierto
```
Después, siempre en la carpeta nueva: APK (`tools/build-obsidian-apk.sh arm64`), instalar en el POCO (copia de seguridad antes), `medir_flujo.py`/`medir_fps.py` si algo toca rendimiento, `verificar.py --hito` con el árbol limpio. Y **solo entonces**, desde la carpeta de trabajo: `python3 obsidian/actualizar.py --promover obsidian/actualizar-<fecha>` y `git worktree remove ../obsidian-actualizar-<fecha>`. Si sale mal: se borra la carpeta nueva y la de trabajo sigue intacta.

**Herramientas de apoyo:** `obsidian/parches/<módulo>.patch` (los enganches de cada módulo en pocas líneas; se regeneran solos en cada commit) y `actualizar.py --reaplicar <módulo>` para volver a ponerlos; `instalar.py [--autotest]` para instalar con copia de seguridad; `actualizar.py --semanal` (informe en seco para cron; programarlo con `--instalar-semanal`, lo ejecuta el usuario) y `enganches_resumen.py` (dónde duelen los enganches: `medidas/enganches.md`). La skill `/actualizar-upstream` sigue esta receta.

**Qué leer y qué no:** solo `.local/actualizacion.md` y las fichas que nombra («primero»). Nunca comparar archivos de Obsidian upstream a mano: la herramienta ya dice cuáles, de qué módulo y qué había en el enganche.

**Cómo se inyecta Obsidian Android (para no tener que releer nada):** código propio en archivos propios (`obsidian_*.rs`, `Obsidian*.kt`, JSON en `obsidian-lang/`, `perfiles/fabrica/`); en Obsidian (upstream) solo líneas marcadas `obsidian:hook <módulo>` registradas en `manifiesto.toml` (`[[enganche]] archivo + ancla`). Un enganche es de una de dos clases: *ancla nuestra* (una línea que añadimos: la fusión la conserva salvo que upstream edite justo ahí) o *ancla de Obsidian upstream* (una línea suya a la que nos pegamos: el informe en seco avisa si desapareció). Todo cambio de enganche pasa por manifiesto + ficha + `INDEX.md` + `CHANGELOG.md` (reglas 11–16 de `AGENTS.md`), y `verificar.py` lo comprueba (también que cada archivo propio esté en git y que cada ficha explique cómo reaplicar).

## 1. (detalle) Fusionar y ver qué se rompió (en la carpeta nueva)
```sh
cd ../obsidian-actualizar-<fecha> && git merge origin/main   # rerere repite resoluciones ya hechas (`--fusionar` ya lo hizo)
python3 obsidian/verificar.py --sugerir                # cada FALTA = un enganche que upstream movió, con la pista
```
Por cada `FALTA`: abrir **solo** esa ficha (`python3 obsidian/buscar.py <módulo>`) o `python3 obsidian/exportar.py <módulo> --base <ref viejo> --aplicar`. Después `python3 obsidian/verificar.py --marcar`.

## 2. Parches de terceros que hay que revisar al subir de versión
| Carpeta | Para qué | Qué hacer si upstream actualiza la dependencia |
|---|---|---|
| `third_party/winit` | entrega todas las muestras táctiles (`entrada-tactil`) | copiar el winit nuevo y repetir el bloque `obsidian:hook entrada-tactil` de `platform_impl/android/mod.rs` |
| `third_party/wgpu-hal`, `naga`, `libmimalloc-sys` | parches de Obsidian (no nuestros) | se mantienen como upstream |

## 3. Compilar y comprobar (≈10 min)
```sh
tools/android.sh check
tools/build-obsidian-apk.sh arm64
cargo test -p obsidian-client-render --lib mod_list       # la prueba que protege la lista de mods
```
Instalar en el teléfono de pruebas (el POCO) y comprobar sin tocarlo a mano:
```sh
python3 obsidian/probar_contenido.py -s <SERIAL> --ids all   # instala todo el catálogo, arranca un mundo, resume el registro
python3 obsidian/medir_arranque.py -s <SERIAL>               # arranque en frío
```

## 4. Catálogo y mods (cuando cambia el catálogo o el juego)
```sh
python3 obsidian/certificar.py                  # valida hash, estructura y revocados; guarda en ~/Obsidian-Mods/certificados
python3 obsidian/clasificar_mods.py             # trait vs mixin
python3 obsidian/compilar_nativos.py --mixins ~/Obsidian-Mods/herramientas/target/release/obsidian-mixins   # ¿encajan en este commit?
python3 obsidian/documentar_teclas.py           # teclas de cada mod → obsidian/medidas/mods-teclas.md
```

## 5. Si algo falla, dónde mirar primero
- «no responde» (ANR): `sin-aviso-anr.md`; los bloqueos del hilo principal salen en el registro como `Obsidian: main thread stalled`.
- Mods que no cargan: `contenido-catalogo.md` (reglas `mod.wasm`/`registries`, lista `obsidian-mods.txt`).
- Shaders: `shaders-moviles.md` (construcción en hilo aparte, caché de pipelines).
- Arranque lento o pantalla negra: `arranque-rapido.md`, `precarga.md`.

## 6. Reglas que ya cuestan caro
- Cada APK se instala en el teléfono de pruebas y se copia a Descargas con su nombre (regla 17 de `AGENTS.md`).
- Antes de decir que algo mejora los FPS, medirlo con `medir_fps.py` con el mundo asentado.
- No reabrir decisiones ya tomadas (menús: clic al soltar, no al tocar; ver `entrada-fluida.md`).

## Estado de upstream (medido 2026-11-12, `git fetch origin main`)
- Obsidian Android parte de `5070174aef` (2026-11-10). `origin/main` está en `2abe71ca92`: **1402 commits por delante, 804 archivos, +48 925 / −8 777 líneas**.
- Prueba en seco (`git merge-tree --write-tree HEAD origin/main`): **solo 6 conflictos** — `extras.rs`, `graphics.rs`, `graphics_ui.rs` (crate render), `client_lib.rs`, `game/options.rs` y `mobs/cem.rs` (esta última es la corrección local de `own` ya reportable a Obsidian upstream). El resto fusiona solo.
- Aún **no se ha fusionado**: la fusión se hace en una rama aparte (`obsidian/rebase-upstream`-nueva), con `verificar.py` y la receta de arriba, y solo después de cerrar el lote de mods nativos, porque cada mod pide una revisión distinta de Obsidian y `compilar_nativos.py` debe repetirse tras fusionar (la matriz de compatibilidad cambiará).

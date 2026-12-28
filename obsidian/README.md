# Obsidian Android: la capa sobre Obsidian

**Obsidian** (upstream `Gruktoolz/obsidian-better-together`, rama `main`) es el motor y la base del juego, sin cambios
innecesarios. **Obsidian Android** es una capa modular encima: el lanzador de Android, el puente con la
actividad, los controles táctiles y las optimizaciones para teléfono.

Regla de oro: **cada función de Obsidian Android vive en sus propios archivos y toca archivos de Obsidian (upstream) solo
en "enganches" con nombre**, listados en su ficha. Así, actualizar Obsidian es fusionar upstream y
revisar solo los enganches afectados.

- ¿Dónde está algo? → [INDEX.md](INDEX.md), o `python3 obsidian/buscar.py <palabra>`.
- ¿Qué significa un término? → [GLOSARIO.md](GLOSARIO.md).
- ¿Eres un agente de IA? → lee primero [AGENTS.md](AGENTS.md).
- ¿Qué cambió? → [CHANGELOG.md](CHANGELOG.md).
- ¿Poner Obsidian Android a la par de una versión nueva de Obsidian? → [ACTUALIZAR.md](ACTUALIZAR.md) (receta paso a paso).
- Documentación del proyecto en inglés: [docs/README.md](../docs/README.md).

## Actualizar Obsidian Android (sincronizar upstream)

Atajo: `python3 obsidian/actualizar.py` (en seco) → `--fusionar` (en una **carpeta nueva**, nunca en la de trabajo) → `verificar.py --sugerir` → `triage.py` → `--probar`. Receta completa en [ACTUALIZAR.md](ACTUALIZAR.md).

```sh
git fetch origin main && git merge origin/main   # SOLO en la carpeta nueva que crea `actualizar.py --fusionar`
tools/android.sh check                            # motor para Android
cargo check -p obsidian-client --no-default-features --bins   # escritorio
tools/build-obsidian-apk.sh arm64                 # APK
```

Después de fusionar y antes de compilar: `python3 obsidian/verificar.py`. Cada línea `FALTA` indica
el archivo y el módulo; abre solo esa ficha (`buscar.py <módulo>`) y reaplica ese enganche. Para
traer un módulo entero de una versión anterior: `python3 obsidian/exportar.py <módulo> --base <ref>`
y `--aplicar`. Si algo no compila, el error señala un enganche: adapta solo ese.

## Compilar e instalar

`tools/build-obsidian-apk.sh arm64` deja el APK en `.local/artifacts/`. Necesita el SDK en
`~/Android/Sdk` (platform 36, build-tools 36.0.0, un NDK) y los recursos en `.local/`.

# importar-todo (cualquier textura, shader o mod, desde cualquier sitio)
`UniversalImport` (Kotlin) lee **el tipo del propio archivo**, no la pestaña desde la que se importa, y lo enruta a los importadores de `AddonManager`:
| Archivo | Qué es | Destino |
|---|---|---|
| `.zip`/`.mcpack`/`.mcaddon` con `pack.mcmeta`, `assets/` o `textures/` | texturas (Java o Bedrock) | `resourcepacks/` (normalizadas y activadas) |
| `.hshader`, o `.zip` con `obsidian-shaders.toml` o carpeta `shaders/` (OptiFine/Iris) | shaders | `shaderpacks/` |
| `.hmod`, o `.zip` con `mod.wasm`/`obsidian-mod.toml` | mods de Obsidian | `obsidian-mods/` (desactivado hasta activarlo) |
| `.jar` (Fabric/Forge/NeoForge) | mod Java: no se puede ejecutar, pero se **porta su `assets/`** (texturas, modelos, sonidos, idiomas) a un paquete de texturas «<mod>-assets» | `resourcepacks/` |
| `.hnmod` | mod nativo (código Rust que se compila con cargo) | se explica: no se instala en Android |
Entradas: los tres selectores del lanzador (permiten elegir varios archivos), **«Abrir con»/Compartir** desde cualquier gestor de archivos o navegador (filtros en `MainActivity`: zip, octet-stream, java-archive) y el catálogo del lanzador (`contenido-catalogo`). Cada archivo informa su resultado con un aviso; un fallo en uno no detiene los demás.
**Límites:** los mods Java no ejecutan lógica; los nativos requieren compilar dentro del APK en tiempo de build (pendiente de decidir qué mods). Reaplicar tras actualizar upstream: `verificar.py -m importar-todo`.

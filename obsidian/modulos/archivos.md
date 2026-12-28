# archivos (que el juego abra carpetas y enlaces en Android)
**Problema:** el juego vive en almacenamiento privado (`/data/data/<paquete>/files/game`), invisible para el jugador, y los botones «Abrir la carpeta» (paquetes, shaders, mods, mundos, copias, estudio) y los enlaces no hacían nada: en escritorio abren un proceso (`xdg-open`/`explorer`) que en Android no existe.

## Qué hace
- **Proveedor de documentos** (`ObsidianFilesProvider`, ya existía): raíz «Obsidian — Mundos, ajustes, packs y capturas» en el gestor de archivos del sistema, sin permisos especiales. Expone solo lo del jugador: Datos del juego (mundos, `options.txt`, ajustes, servidores), **Mundos**, **Copias de mundos**, Paquetes de recursos, Shaders, Contenido (mods), Capturas, Registros, Reportes; las cuentas y sesiones quedan fuera. Se pueden abrir, copiar dentro y fuera, renombrar y borrar. Se añadieron los accesos «Mundos» y «Copias» (editables) y el icono/resumen de la raíz.
- **Salida del motor** (`obsidian_files.rs`): `open_path` y `open_url` llaman por JNI a `ObsidianNativeActivity.openObsidianPath/openObsidianUrl` (`android::call_activity_string`). Se enganchan los tres puntos de salida: `game/packs.rs::open_folder`, `game/packs.rs::open_uri` y `title/world_management.rs::open_folder` (este último en el crate `obsidian-client-lib`, que no ve `android`: usa `phone::open_path`, un gancho que el crate del juego registra al arrancar).
- **Apertura** (`GameFiles.kt`): convierte la ruta a un id del proveedor (con accesos directos para `saves`, `resourcepacks`, `shaderpacks`, `obsidian-mods`, `screenshots`, `logs`, `reports`, `backups`), abre directamente el visor de documentos del sistema (`com.google.android.documentsui`, `com.android.documentsui`; sin selector) y si no existe prueba cualquier visor y, al final, el selector de carpetas en esa ubicación. Los enlaces solo abren `http(s)`.

## Probado (tablet)
Opciones › Contenido › Paquetes de recursos › «Abrir la carpeta»: se abre «Archivos» en *Obsidian › Paquetes de recursos*.

## Límites
- El texto «Arrastra archivos a esta ventana» de la pantalla de paquetes no se puede cumplir en Android: se gestionan desde el gestor de archivos.
- Si el fabricante no incluye DocumentsUI de Google/AOSP (p. ej. algunos Samsung) se usa el selector del sistema.

## Reaplicar tras actualizar upstream
`python3 obsidian/verificar.py -m archivos`. Huella: tres líneas en puntos de salida del motor, un `mod` y un registro en `android::run`.

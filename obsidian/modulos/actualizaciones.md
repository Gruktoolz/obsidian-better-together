# actualizaciones (actualizar sin borrar datos)
**Problema:** tras actualizar la app el juego no abría o se cerraba hasta borrar datos o reinstalar.
**Causas:** (1) el contrato del motor guardado por instancia bloqueaba Jugar si el motor nuevo cambiaba un campo (solo `mod_format` se perdonaba); (2) elecciones forzadas por crashes de la versión vieja (`graphics-recovery.json`, `vulkan-failed`) y la caché de pipelines quedaban; (3) los recursos instalados no se comparaban con el paquete del APK nuevo antes de Jugar; (4) conectar ratón/teclado/mando o cambiar de ventana recreaba la actividad del juego (faltaba `navigation`, `smallestScreenSize`... en `configChanges`) y el proceso `:game` moría.
**Arreglo:**
- `AppUpdateMigration.run` (una vez por `versionCode` nuevo, al inicio de `MainActivity.onCreate`): `GameInstanceStore.forgetEngineContracts` (se vuelven a vincular al motor nuevo en el próximo Jugar, con versión de Minecraft y recursos estrictos), borra `graphics-recovery.json`, `vulkan-failed` y `cache/*.bin`. Una bajada de versión solo anota el número.
- `refreshResources` exige `resourceBundleCurrent()`: si el sello instalado no es el del APK, Jugar reinstala (solo lo que cambió).
- El juego, si no puede cargar los recursos, escribe `resources-invalid` (`game/obsidian_actualizaciones.rs`); el lanzador lo lee y los repara en el siguiente Jugar.
- `AndroidManifest.xml`: `configChanges` completo en `ObsidianNativeActivity` (y `navigation|smallestScreenSize` en `MainActivity`).

## Reaplicar tras actualizar upstream
- `python3 obsidian/verificar.py -m actualizaciones --sugerir`; el `[[requiere]]` comprueba el `configChanges`.

## Actualizador automático (restaurado 2026-12-11, beta.4)
**Qué hace:** al abrir el launcher y cada 6 horas busca en GitHub la release más nueva del repositorio `UPDATE_REPOSITORY` (solo las no borradores con un APK de esta arquitectura). Si es más nueva que la instalada, muestra «Hay una versión nueva» en Ajustes con el botón para descargarla.
**Qué no hace:** no instala nada sin que la persona lo confirme. Descarga el APK al caché, comprueba el SHA-256 que da GitHub para ese archivo, comprueba que el paquete es el mismo y que la firma coincide con la instalada (`ApkUpdateVerifier`), y luego lo entrega a la instalación de Android (`UpdateInstaller`, con sesión de instalación y receptor de estado).
**Pide permiso «instalar apps desconocidas»** la primera vez (`REQUEST_INSTALL_PACKAGES`); si no está, abre los ajustes del sistema.
**Código:** `updates/AppUpdater.kt`, `updates/ApkUpdateVerifier.kt`, `updates/UpdateInstaller.kt`; proveedor `${applicationId}.updates` (`res/xml/update_paths.xml`); receptor `UpdateInstallStatusReceiver`. Cableado en `MainActivity` (estado, comprobación al abrir y cada 6 h, `downloadAndInstall`, paso de parámetros a la pantalla).
**Historia:** existía hasta la 0.4.0 y se quitó en la 0.5.0 (commit `ba7c84eb28`); se restauró desde `bba8fe8b2a1`.
**Requisito:** que cada release traiga su APK por arquitectura y el `digest` que GitHub calcula (las releases de la beta.3 en adelante lo traen). Una versión con otra firma no se instala encima: la verificación lo rechaza.
**Pendiente:** probar en un teléfono que la descarga, la verificación y la instalación completan de principio a fin. Los testers con la beta.3 instalada a mano tienen que instalar la beta.4 una vez para tener el actualizador.

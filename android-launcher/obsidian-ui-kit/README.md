# Obsidian UI Kit

Módulo Android reutilizable con el tema Compose, componentes visuales, tokens y recursos visuales del launcher Obsidian. Se puede compilar como AAR e incluir en otra app Android. No contiene autenticación, almacenamiento, catálogo ni lógica del juego.

## Integrarlo en otro proyecto Android

1. Copia la carpeta `obsidian-ui-kit` dentro del proyecto Android.
2. En `settings.gradle.kts`, agrega `include(":obsidian-ui-kit")`.
3. En el `build.gradle.kts` del módulo app, agrega `implementation(project(":obsidian-ui-kit"))`.
4. Usa los componentes públicos de `dev.obsidian.uikit`, `ObsidianTheme` y `dev.obsidian.uikit.R`.
5. Mantén una versión compatible de Kotlin Compose Compiler, Compose BOM y Android Gradle Plugin. El módulo requiere Android API 29 o posterior.

Para producir un AAR independiente desde el proyecto anfitrión ejecuta `./gradlew :obsidian-ui-kit:assembleRelease`; el resultado se genera en `obsidian-ui-kit/build/outputs/aar/`. Para una integración Maven, publica el AAR junto con sus dependencias Compose compatibles; no copies únicamente el AAR a `libs/` si la app anfitriona no resuelve Compose.

Los PNG/WebP de `src/main/res/drawable-nodpi` se exponen por `R`; los archivos de `src/main/assets/obsidian_visual_assets` y `src/main/assets/obsidian-ui-kit` se incorporan al APK/AAB anfitrión. Los recursos de `obsidian_visual_assets` se leen por `AssetManager`, así que conserva sus rutas relativas al copiarlos.

## Límite de reutilización

Este kit incluye recursos visuales y componentes genéricos de UI. Las páginas Jugar, Versión y perfil, Contenido y Ajustes siguen en el launcher de Obsidian porque llaman a sus propios modelos y operaciones. Para otra app, se reutiliza el kit y se construyen pantallas anfitrionas propias.

Los recursos de Minecraft y el HUD del motor no se incluyen en este AAR. Los assets de Minecraft requieren su sistema de licencias, carga y atlas correspondiente; no son recursos independientes de launcher.

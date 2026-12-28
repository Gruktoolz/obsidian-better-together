# Glosario

- **Obsidian / upstream / vanilla**: el motor oficial (`Gruktoolz/obsidian-better-together`). "Vanilla" = sin Obsidian.
- **Obsidian Android**: la capa para Android encima de Obsidian upstream (carpeta `obsidian/` y app `android-launcher/`).
- **Módulo**: una función de Obsidian Android con sus propios archivos y su ficha en `modulos/`.
- **Enganche (hook)**: el punto exacto donde un módulo toca un archivo de Obsidian (upstream). Pocas líneas.
- **Sincronizar**: fusionar la última versión de Obsidian upstream (`git merge origin/main`).
- **Lanzador**: la app Kotlin (`android-launcher/`): login, servidores, descargas, Jugar.
- **Actividad / NativeActivity**: la pantalla de Android donde corre el motor Rust.
- **JNI**: el puente entre el lanzador (Kotlin) y el motor (Rust).
- **IME**: el teclado del sistema de Android.
- **ADPF**: pistas de rendimiento de Android: dicen a la CPU cuánto trabajo tiene cada fotograma.
- **Gama (tier)**: Low / Mid / High según la memoria y la versión de Android del teléfono.
- **Calidad automática**: baja resolución y luego distancia para mantener FPS estables.
- **obsidian_hooks**: el sistema de Obsidian upstream para que capas externas (como Obsidian Android) añadan páginas de ajustes,
  archivos de ajustes y textos sin editar el motor.

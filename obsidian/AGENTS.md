# Reglas para agentes de IA (obligatorias)

Los tokens son limitados: la eficiencia es parte de la arquitectura.

1. **Consulta primero**: lee este archivo e [INDEX.md](INDEX.md), o ejecuta
   `python3 obsidian/buscar.py <palabra>` para obtener solo las rutas relevantes.
2. Abre **solo** la ficha del módulo (`obsidian/modulos/<modulo>.md`) y los archivos que nombra.
3. No recorras el repositorio si el índice ya responde. Búsquedas específicas, nunca auditorías completas.
4. No releas archivos que ya analizaste si no cambiaron. Reutiliza documentación y resultados.
5. Cambios pequeños, precisos y verificables (`tools/android.sh check`, build del APK).
6. Código de Obsidian Android en archivos propios; en archivos de Obsidian (upstream) solo enganches mínimos con
   `#[cfg(target_os = "android")]` y un comentario `// Obsidian (<módulo>)`.
7. Al añadir o mover un enganche, actualiza la ficha del módulo, `INDEX.md` y `CHANGELOG.md`
   (una línea). Nada más.
8. Respuestas cortas: un resumen basta.
9. Elige el agente/modelo más barato que resuelva bien la tarea: tareas mecánicas y bien
   descritas → modelo económico; diseño o depuración difícil → modelo potente. Recomiéndalo antes
   de empezar.
10. Nunca subas archivos de Mojang ni `.local/`. No hagas push sin permiso.

## Orden y reproducibilidad (obligatorias)

11. **Todo lo de Obsidian Android está en `obsidian/manifiesto.toml`**: archivos propios, cada enganche en
    Obsidian upstream (`[[enganche]]`), y dependencias, configuración o recursos (`[[requiere]]`). Lo que no
    está en el manifiesto no existe para las herramientas.
12. **Al crear, mover o quitar un enganche**: añadirlo al manifiesto, ejecutar
    `python3 obsidian/verificar.py --marcar`, y actualizar la ficha, `INDEX.md` y una línea de
    `CHANGELOG.md`. Un enganche sin marca `obsidian:hook <módulo>` encima es un error.
13. **Módulo nuevo**: tabla `[modulo.<id>]` + ficha en `modulos/` + fila en `INDEX.md`. Las tres o ninguna.
14. **Antes de cada commit** se ejecuta `python3 obsidian/verificar.py` (el hook `pre-commit` lo hace);
    debe terminar con 0 problemas. Tras `git merge origin/main` se ejecuta también, y cada `FALTA`
    se reaplica leyendo solo la ficha de ese módulo.
15. **Hitos**: con el árbol limpio tras una actualización o entrega estable, `verificar.py --hito`
    etiqueta `obsidian-base-<fecha>`. Para recuperar un módulo: `exportar.py <módulo> --base <etiqueta>`
    y `--aplicar`.
16. Orden: código de Obsidian Android en archivos propios; en Obsidian (upstream) solo enganches mínimos y marcados; una
    ficha por módulo con «propios», «enganches», «dependencias y configuración» y «cómo reaplicar».
17. Cada APK compilado se instala en el teléfono (regla del usuario) y se copia a Descargas con su nombre.
18. **North Star de rendimiento**: 60 FPS en gráficos Ultra en dispositivos de gama media (tablet de pruebas: Samsung SM-X110, Mali-G57, 4 GB). Todo cambio de rendimiento se mide con la herramienta, no a ojo: arranque con `python3 obsidian/medir_arranque.py -n 3 --comparar <línea base>` (líneas base en `obsidian/medidas/`); no se afirma una mejora sin esa tabla, ni se leen logs a mano si la herramienta ya los resume.

19. **Actualizar Obsidian Android a una versión nueva de Obsidian upstream, SIEMPRE en una carpeta nueva** (`actualizar.py --fusionar` la crea como `git worktree`; nunca se fusiona ni se cambia de rama en la carpeta de trabajo, para no romper la compilación en curso): usa `obsidian/ACTUALIZAR.md` («receta corta»). Empieza siempre por `python3 obsidian/actualizar.py` (en seco) y lee solo `.local/actualizacion.md` y las fichas que nombra; los errores de compilación se resumen con `obsidian/triage.py`. No compares archivos de Obsidian upstream a mano.
20. **Archivos nuevos**: un `git commit -a` no añade archivos nuevos. `verificar.py` avisa de un archivo propio sin `git add`; antes de cada commit, `git status --short` no debe mostrar `??` de Obsidian Android.

## Elección de modelo (Claude Code, mientras no haya Codex ni Antigravity)

Antes de cada tarea, el agente indica el modelo con su ID. Usa el más barato que la resuelva bien:

| Tarea | Modelo | ID |
|---|---|---|
| Buscar rutas en el índice, leer una ficha, editar un texto o un valor, renombrar, commit y compilación ya definidos | Haiku 5.5 | `claude-haiku-5-5` |
| Cambio pequeño en un módulo conocido, enganche claro, documentación, depurar un error de compilación acotado | Sonnet 5.5 | `claude-sonnet-5-5` |
| Port nuevo con varias piezas, diseño de un módulo, sincronizar upstream con conflictos, depurar un fallo en el teléfono | Opus 5.5 | `claude-opus-5-5` |
| Solo si Opus 5.5 falla dos veces en la misma tarea o hay que decidir arquitectura de alto impacto | Fable 5.1 | `claude-fable-5-1` |

Reglas:
- Sube de modelo solo tras un fallo real, no por precaución.
- Dale a cada subagente solo la ficha y los archivos de su módulo, nunca el repositorio entero.
- Fuera de esta tabla, decide con la regla de "el más barato que lo resuelva bien" y dilo al inicio.

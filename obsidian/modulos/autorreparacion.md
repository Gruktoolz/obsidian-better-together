# autorreparacion (el mundo que no abre se repara solo)
**Qué hace:** si el proceso muere mientras un mundo se abre (un shader que cierra el driver, un ajuste que el teléfono no aguanta), el siguiente arranque lo detecta y desactiva lo que lo causa, sin que el jugador tenga que hacer nada. Además, Gráficos → Rendimiento → «Repair Settings» hace lo mismo a mano.
**Cómo:** `phone::world_opening` escribe `world-opening` en la carpeta del juego al abrir un mundo; `phone::world_stable` lo borra a los 20 s jugando o al salir del mundo. Si al arrancar existe, `phone::repair_after_failed_opening` aplica `phone::repair` (nivel 1: sin shader, sin generación de fotogramas, HDR, TAA/FXAA, escalado, culling por GPU, resolución de ventana ni interruptores automáticos; nivel 2, en un segundo fallo seguido: también distancia ≤ 8, sin LOD, sin batching translúcido y sin caché de pipelines), guarda los ajustes en el acto y escribe `repair-notice`, que `ObsidianNativeActivity` muestra como aviso una vez. `repairs` cuenta los fallos seguidos.
**Archivos:** `obsidian-client-render/src/phone.rs` (sección «self-repair»), `graphics_ui.rs` (`H::Repair`), `game/world_session.rs`, `game/phone_perf.rs`, `ObsidianNativeActivity.kt`.
**Límite:** solo cubre muertes durante la apertura de un mundo; un cierre durante el menú principal no se cuenta.

## Reaplicar tras actualizar upstream
- Qué toca en Obsidian: `python3 obsidian/buscar.py autorreparacion` (archivos y enganches).
- Tras fusionar: `python3 obsidian/verificar.py -m autorreparacion --sugerir`.
- Si un enganche cambió de sitio: reaplicarlo con esa pista y `python3 obsidian/verificar.py --marcar`.

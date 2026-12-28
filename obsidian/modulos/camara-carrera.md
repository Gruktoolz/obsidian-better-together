# camara-carrera (cámara del LG: FOV por vista, cámara libre, cámara al hombro, cuerpo en 1.ª persona)

Origen: Obsidian Reborn del LG, `0.4.0-alpha.45` (versionCode 16777692), commit `a33c415d46` del checkout
`~/.local/share/opencode/worktree/86b083/jolly-cabin` (rama de la cámara: `c040356701`..`40cfca8099`). Clean room:
se porta el comportamiento de ese commit, nunca código de Cinnabar ni de Mojang. Plan y estado en
`obsidian/pendiente/PORT-CAMARA-LG.md`.

## Estado (2026-11-22, beta.29)

| Parte del LG | Aquí | Estado |
|---|---|---|
| Opciones › Gameplay, sección «Cámara» arriba («Hombro», «Campo de visión» o «FOV 1.ª persona»/«FOV 3.ª persona» y «Modo de hombro» según Hombro, «Cuerpo 1.ª persona» y «Correr: Siempre») | `obsidian_camara.rs`, `options_ui/obsidian_menu.rs`, `options_ui.rs` | Hecho, sin compilar; falta ver el menú en el POCO |
| FOV contextual (`fov_option`, distancia con el FOV): sin Hombro la 3.ª persona usa el FOV de la 1.ª; con Hombro, cada vista con el suyo | `game/fov.rs`, `obsidian_camara.rs` | Hecho |
| Cámara sobre el hombro con colisión (`align_new_camera`: sube 0,25, se desliza 0,55, distancia 2,6 a 70°) | `obsidian_camara.rs` (`align_new_camera`), `game/perspective.rs` | Hecho |
| Cámara libre (orbitar, movimiento relativo a la cámara, cuerpo con muelles, cuello de 60°, recentrado, hombro dinámico y por botón, encuadre) | `game/obsidian_camara_libre.rs` | Hecho |
| Alinear la mira al golpear, disparar o usar (`aim`) | `game/obsidian_camara_libre.rs`, `game.rs` (`aim`) | Hecho |
| Cuerpo en 1.ª persona: sin cabeza ni sombrero, 0,2 atrás (nado 0,75 atrás y 0,2 abajo), respiración, cuerpo y objeto en la pasada de la mano | `game/obsidian_cuerpo.rs`, `perspective.rs`, `frame_geometry.rs`, `mobs/anim.rs` | Hecho, compila; falta ver el resultado en el POCO |
| Manos vanilla con objeto en uso, mapa o ballesta (`needs_vanilla_hands`) | `game/obsidian_cuerpo.rs` | Hecho |
| Desvanecer el cuerpo al acercarse la cámara (sobre el hombro) | `game/obsidian_cuerpo.rs` (`obs_fade_close_player`) | Hecho en versión simple: solo por distancia; falta el término del hueco al hombro (`shoulder_reached`) |
| Sombra de shaders con cabeza (pasada de sombra) | — | **Pendiente**: el cuerpo en 1.ª persona no dibuja copia para la sombra de shaders |
| Manos con FOV propio cuando hay cuerpo | — | **Pendiente** |
| Suavizado táctil 1€ (giro de la cámara libre) | — | **Retirado** (2026-11-22): añadía retraso de entrada |
| Soltar (inercia y ímpetu) y agarrar (parar el planeo) | `game/touch.rs` (`LookReleased`, `LookGrabbed`) | Hecho |
| Botón de cambiar de hombro (F6) en modo Botón | `game/touch.rs` (acción F6), entrada táctil (`shoulder_button`) | Hecho |
| Puntería fina (`touch.precision`) según la opción | `game/obsidian_perfiles.rs` (cámara propia del juego) | Hecho; ojo: antes era siempre encendida, ahora sigue la opción (por defecto apagada en Android, como el LG) |

Todo apagado o en 0 = comportamiento de Obsidian (vanilla).

## Propios

- `crates/obsidian-client-render/src/obsidian_camara.rs`: opciones y su lectura/escritura (`touch_camera`, archivo de
  Obsidian), FOV, `align_new_camera`, auto-sprint, la bandera de la cabeza oculta (`head_hidden`, `with_head_hidden`) y pruebas.
- `crates/obsidian-client/src/game/obsidian_camara_libre.rs`: la cámara libre (estado `FreeCamera`, muelles, alinear con la mira,
  manejo de giro, soltar/agarrar, botón de hombro).
- `crates/obsidian-client/src/game/obsidian_cuerpo.rs`: el cuerpo en 1.ª persona (`first_person_body`,
  `player_model_geometry` como envoltorio, `obs_body_hand`, desvanecer).
- `obsidian/modulos/camara-carrera.md`.

Estado compartido: `ObsEstado::camara` (`game/obsidian_estado.rs`) y `ObsEstado::cuerpo` (vértices del cuerpo entre la pasada del mundo y la de la mano).

## Enganches en Obsidian (todos de una o dos líneas, marcados `obsidian:hook camara-carrera`)

- `obsidian-client-render/src/lib.rs`: `pub mod obsidian_camara;`; `obsidian-client/src/client_lib.rs`: reexporta `obsidian_camara`.
- `game/obsidian_mods.rs`: `mod obsidian_cuerpo;` (y `obsidian_camara_libre`, que ya estaba).
- `settings.rs`: las variantes `Obs…` (FOV, cuerpo, hombro, cámara).
- `options_ui.rs`: los textos, pasos, deslizadores, valores y pulsaciones de las opciones `Obs…` y de «Correr».
- `game/fov.rs`: el FOV base de `fov_degrees` y de `zoom_magnification` (`self.obs_fov_option()`).
- `game/remote.rs` (teclas del tick): `keys = self.obs_libre_keys(keys);` y `keys.sprint = …sprint_key(…)`.
- `game.rs` (`aim`): `if let Some(dir) = self.obs_aim_dir() {…}`.
- `game/window_handler.rs` (una vez por cuadro, antes de `pads`): `self.obs_libre_frame();`.
- `game/perspective.rs`: la entidad de cámara (`obs_libre_entity`), la vista (`obs_libre_view`, `align_new_camera`,
  guardar `obs.camara.view`), `own_body_in_view` (`first_person_body()`), la función original renombrada a
  `player_model_geometry_at`, el giro del modelo (`obs_libre_acting_model`, `obs_libre_model_look`, cuerpo y cabeza) y
  `turn_player` (`obs_libre_turn`).
- `game/frame_geometry.rs` (`hand_geometry`): el cuerpo reemplaza la mano (`obs_body_hand`).
- `mobs/anim.rs` (tras `player_model_visibility`): sin cabeza ni sombrero si `head_hidden()`.
- `game/touch.rs`: la acción F6 (cambiar hombro). El suavizado (`Action::Look`) y el planeo (`LookReleased`/`LookGrabbed`) se retiraron el 2026-11-22: el giro se aplica en el mismo fotograma, sin retraso.
- `game/obsidian_perfiles.rs` (cámara propia del juego): `touch.shoulder_button` y `touch.precision` según la opción.

Fuera de este módulo (arreglos de compilación, no de cámara): `obsidian-threads/src/obsidian_nucleos.rs` lleva `#![allow(unexpected_cfgs)]` por el cfg `obsidian_pgo`, y `obsidian-client-input/src/perfiles/motor.rs` un `if` unido para clippy.

En archivos de Obsidian (sin enganche): `options_ui/obsidian_menu.rs` (Gameplay → «Cámara» arriba, FOV contextual, sin «Sincronizar FOV»), `branding.rs` (textos es/en).

## Dependencias y configuración

- Las opciones se guardan en `obsidian-extras.txt` (dentro de `touch_camera::TouchCamera::camara`), no en `options.txt`. `obsidianFovLinked` (`fov_linked`) se sigue leyendo por compatibilidad, pero ya no hay opción en el menú: mover un slider lo desactiva (`unlink_fov`); `third_person_fov` se conserva y reaparece al activar Hombro. El FOV vanilla de la pantalla principal queda oculto en Android con menú semántico.
- Valores por defecto en Android: cuerpo en 1.ª persona encendido, hombro dinámico, puntería fina, suavizado, inercia e ímpetu apagados (como el LG).
- Cámara sobre el hombro y cámara libre dependen de la vista «tercera persona detrás».

## Cómo reaplicar tras actualizar upstream

1. `python3 obsidian/verificar.py`: cada `FALTA` de este módulo es una de las líneas de arriba.
2. `game/perspective.rs` cambió de forma: el cuerpo de `camera_view` va tras la entidad de cámara y el de `player_model_geometry_at` debe seguir siendo la función que dibuja el modelo del jugador (`render_with` o `render_layers`).
3. `game/remote.rs` cambió: el enganche de teclas va justo antes de que las teclas del tick se conviertan en `input` (tras `native_movement_input`).
4. `mobs/anim.rs` cambió: la cabeza oculta se aplica sobre las partes del jugador después de `player_model_visibility`.
5. Al cambiar un enganche, `python3 obsidian/verificar.py --marcar` y actualizar esta ficha, `INDEX.md` y `CHANGELOG.md`.

## Retirado el 2026-11-22 (beta.40)

El apartado «Manejo de cámara» se quitó entero: Puntería fina, Suavizado, Peso al seguir, Colisión
anticipada, Giro adelantado, Recentrado, Inercia e Impulso. Añadían retraso de entrada y no aportaban.
La cámara (libre y normal) gira en el mismo fotograma que el dedo, el ratón o el stick; la puntería
fina queda apagada (`touch.precision = false`). Las claves viejas de `obsidian-extras.txt` se ignoran.
Quedan en la sección «Cámara» de Gameplay, arriba de la página, en este orden: «Hombro» (con «Modo de hombro», F6 en modo Botón, solo cuando está activo), «Campo de visión» sin Hombro o «FOV 1.ª persona» y «FOV 3.ª persona» con Hombro, «Cuerpo 1.ª persona» y «Correr: Siempre». Textos es/en: «Hombro»/«Over shoulder», «Campo de visión»/«Field of view», «FOV 1.ª persona»/«FOV 1st person», «FOV 3.ª persona»/«FOV 3rd person», «Modo de hombro»/«Shoulder mode» (Fijo/Dinámico/Botón, Fixed/Dynamic/Button), «Cuerpo 1.ª persona»/«1st-person body». «Sincronizar FOV» se quitó del menú: el campo guardado `fov_linked` sigue por compatibilidad.

**Decisión: sin interruptores dibujados.** Las páginas de opciones solo tienen deslizador y botón de ciclo; no existe widget de interruptor on/off. Los booleanos se leen como «Hombro: Sí» / «Hombro: No» (`options.on` / `options.off`) en la misma fila, sin dibujar un interruptor aparte.

## 2026-12-13: el personaje blanco con la cámara cerca (sin probar en el teléfono)
Con la cámara sobre el hombro y muy cerca del cuerpo, este salía como una forma blanca plana, dibujada sobre los mobs de detrás y con un coste alto de GPU con un pack de shaders. Causa: `obs_fade_close_player` bajaba el alfa y reemplazaba la capa de cada vértice por `TRANSLUCENT_ITEM_OVERLAY`, que dibuja con la hoja de objetos, no con la piel. Ahora conserva su capa y se marca `OIT_ENTITY`, como el resto de cuerpos translúcidos (`mobs/render.rs::mark_oit`). Pendiente de comprobar en pantalla con y sin pack; si la mezcla no se ve bien sin «improved transparency», revisar cómo el material 0 mezcla el alfa de los cuerpos.

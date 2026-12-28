//! Obsidian's names and languages over the engine's own (a module of the Obsidian layer: calls in
//! `lang` on the phone build, nothing else of the engine changes). What players read drops
//! "Obsidian": "Obsidian Graphics" reads "Graphics", "Obsidian's cosmetics" reads "cosmetics", and any
//! other mention reads "Obsidian". Credits keep the engine's name. The menu's names follow the
//! semantic order (PROPUESTA_ORDEN_SEMANTICO): see [`replaced`] and [`added`].

use std::collections::HashMap;

/// Rewrites every translated string the player can see, except the credits', then sets the
/// menu's names: [`replaced`] for Spanish and English, [`added`] for every language.
pub fn apply(code: &str, map: &mut HashMap<String, String>) {
    for (key, value) in map.iter_mut() {
        if key.contains("credits") || !value.contains("Obsidian") {
            continue;
        }
        *value = rename(value);
    }
    for (key, text) in replaced(code) {
        map.insert((*key).to_owned(), (*text).to_owned());
    }
    for (key, text) in added(code) {
        map.insert((*key).to_owned(), (*text).to_owned());
    }
    // The audited short texts (obsidian/modulos/menu-semantico.md, "Textos").
    for (key, text) in audited(code) {
        map.insert(key, text);
    }
}

/// Short, audited texts for the phone's menus, in Spanish (any es_*) and English (any en_*): the
/// engine's long or redundant captions and descriptions, replaced here so its own files stay as they are.
fn audited(code: &str) -> HashMap<String, String> {
    let json = if code.starts_with("es_") {
        include_str!("../assets/obsidian-lang/es_mx.json")
    } else if code.starts_with("en_") {
        include_str!("../assets/obsidian-lang/en_us.json")
    } else {
        return HashMap::new();
    };
    serde_json::from_str(json).unwrap_or_default()
}

/// The languages Obsidian offers: one Spanish (es_mx) and one English (en_us), the other
/// Spanish and English variants read those; every other language is kept as it is.
pub fn kept_language(code: &str) -> &str {
    if code.starts_with("es_") {
        "es_mx"
    } else if code.starts_with("en_") {
        "en_us"
    } else {
        code
    }
}

/// Spanish (any es_*) and English texts for the vanilla keys of the menu the semantic order
/// renames. Other languages keep their own text.
pub fn replaced(code: &str) -> &'static [(&'static str, &'static str)] {
    if code.starts_with("es_") {
        &[
            ("options.video", "Gráficos..."),
            ("options.sounds", "Sonido y música..."),
            ("options.controls", "Controles..."),
            ("options.accessibility", "Accesibilidad..."),
            ("options.chat", "Chat..."),
            ("options.skinCustomisation", "Personaje..."),
            ("options.online", "Multijugador..."),
            ("options.language", "Idioma y fuente..."),
            ("obsidian.pvp.preset", "Aplicar perfil de combate..."),
            ("options.guiScale", "Tamaño de la interfaz"),
            ("options.renderDistance", "Distancia de terreno detallado"),
            ("options.simulationDistance", "Distancia de simulación"),
            ("options.on", "Activado"),
            ("options.off", "Desactivado"),
        ]
    } else if code.starts_with("en_") {
        &[
            ("options.video", "Graphics..."),
            ("options.sounds", "Sound & music..."),
            ("options.controls", "Controls..."),
            ("options.accessibility", "Accessibility..."),
            ("options.chat", "Chat..."),
            ("options.skinCustomisation", "Character..."),
            ("options.online", "Multiplayer..."),
            ("options.language", "Language & font..."),
            ("obsidian.pvp.preset", "Apply combat profile..."),
            ("options.guiScale", "Interface size"),
            ("options.renderDistance", "Detailed terrain distance"),
            ("options.simulationDistance", "Simulation distance"),
        ]
    } else {
        &[]
    }
}

/// Keys the semantic menu adds: Spanish for any es_*, English for every other language.
pub fn added(code: &str) -> &'static [(&'static str, &'static str)] {
    if code.starts_with("es_") {
        &ADDED_ES
    } else {
        &ADDED_EN
    }
}

const ADDED_ES: [(&str, &str); 96] = [
    ("obsidian.act.adelante", "Adelante"),
    ("obsidian.act.atras", "Atrás"),
    ("obsidian.act.izq", "Izquierda"),
    ("obsidian.act.der", "Derecha"),
    ("obsidian.act.saltar", "Saltar"),
    ("obsidian.act.agachar", "Agacharse"),
    ("obsidian.act.correr", "Correr"),
    ("obsidian.act.atacar", "Atacar"),
    ("obsidian.act.usar", "Usar"),
    ("obsidian.act.clic_central", "Clic central"),
    ("obsidian.act.inventario", "Inventario"),
    ("obsidian.act.soltar", "Soltar"),
    ("obsidian.act.chat", "Chat"),
    ("obsidian.act.comando", "Comando"),
    ("obsidian.act.f3", "Depuración"),
    ("obsidian.act.perspectiva", "Cámara"),
    ("obsidian.act.ocultar_hud", "Ocultar HUD"),
    ("obsidian.act.pausa", "Pausa"),
    ("obsidian.mode.tomar", "Tomar"),
    ("obsidian.mode.mitad", "Mitad"),
    ("obsidian.mode.rapido", "Rápido"),
    ("obsidian.mode.tirar", "Tirar 1"),
    ("obsidian.mode.tirarpila", "Tirar pila"),
    ("obsidian.mode.mano2", "Mano 2"),
    ("obsidian.mode.iguales", "Iguales"),
    // obsidian:hook controles-perfiles
    ("obsidian.controls.mine", "HUD personalizado"),
    // obsidian:hook entrada-fisica
    ("obsidian.controls.devices", "Mando, teclado y ratón"),
    ("obsidian.hud.hide_pad", "Ocultar HUD con mando"),
    ("obsidian.hud.hide_keys", "Ocultar HUD con teclado"),
    ("obsidian.mouse.profile", "Giro del ratón"),
    ("obsidian.mouse.accel", "Aceleración del ratón"),
    ("obsidian.pad.profile", "Giro del mando"),
    ("obsidian.pad.accel", "Aceleración del mando"),
    ("obsidian.rueda.cancelar", "Cancelar"),
    ("obsidian.rueda.desliza", "Desliza"),
    ("obsidian.controls.moves", "Movimiento y acciones"),
    ("obsidian.controls.customize", "Editar HUD personalizado"),
    ("obsidian.controls.pad", "Mando"),
    (
        "obsidian.controls.pad.configure",
        "Configurar botones del mando",
    ),
    ("obsidian.controls.pad.sens", "Sensibilidad del mando"),
    ("obsidian.controls.keys", "Teclado y ratón"),
    ("obsidian.controls.keys.sens", "Sensibilidad"),
    // obsidian:hook entrada-tactil
    ("obsidian.controls.touch", "Cámara táctil"),
    ("obsidian.controls.gyro", "Giroscopio"),
    ("obsidian.touch.sens", "Sensibilidad"),
    ("obsidian.touch.sens_x", "Sensibilidad horizontal"),
    ("obsidian.touch.sens_y", "Sensibilidad vertical"),
    ("obsidian.touch.profile", "Perfil de giro"),
    ("obsidian.touch.accel", "Aceleración"),
    ("obsidian.gyro.enabled", "Giroscopio"),
    ("obsidian.gyro.sens", "Sensibilidad del giroscopio"),
    ("obsidian.gyro.sens_x", "Giroscopio horizontal"),
    ("obsidian.gyro.sens_y", "Giroscopio vertical"),
    ("obsidian.gyro.mode", "Modo del giroscopio"),
    ("obsidian.menu.interface", "Interfaz y combate..."),
    ("obsidian.menu.gameplay", "Gameplay"),
    ("obsidian.menu.content", "Contenido..."),
    ("obsidian.menu.tools", "Herramientas..."),
    ("obsidian.interface.hud", "Información en pantalla"),
    ("obsidian.interface.aim", "Mira y resaltado"),
    ("obsidian.interface.look", "Apariencia del juego"),
    ("obsidian.interface.combat_look", "Apariencia del combate"),
    ("obsidian.interface.rules", "Reglas en tus mundos"),
    ("obsidian.tools.replays", "Repeticiones guardadas"),
    ("obsidian.tools.agent", "Agente y diagnóstico"),
    ("obsidian.tools.world", "Preparación del mundo"),
    ("obsidian.tools.extensions", "Extensiones"),
    ("obsidian.online.connection", "Conexión"),
    ("obsidian.online.presence", "Presencia"),
    ("obsidian.online.split", "Pantalla dividida"),
    ("obsidian.skin.name", "Nombre y cosméticos"),
    ("obsidian.skin.cosmetics", "Cosméticos"),
    ("obsidian.controls.inventory", "Inventario"),
    ("obsidian.controls.menus", "Menús"),
    ("obsidian.chat.presentation", "Presentación de mensajes"),
    ("obsidian.chat.tools", "Herramientas de mensajes"),
    ("obsidian.sound.channels", "Canales de sonido"),
    ("obsidian.sound.music", "Música"),
    ("obsidian.content.browse", "Buscar paquetes"),
    ("obsidian.sprint.always", "Siempre"),
    ("obsidian.camera.header", "Cámara"),
    ("obsidian.camera.fov", "Campo de visión"),
    (
        "obsidian.camera.fov.tooltip",
        "Campo de visión de todas las vistas. Con «Hombro» activado hay uno para cada vista.",
    ),
    ("obsidian.camera.first_fov", "FOV 1.ª persona"),
    (
        "obsidian.camera.first_fov.tooltip",
        "Campo de visión en primera persona.",
    ),
    ("obsidian.camera.third_fov", "FOV 3.ª persona"),
    (
        "obsidian.camera.third_fov.tooltip",
        "Campo de visión en las dos vistas de tercera persona. El personaje mantiene su tamaño.",
    ),
    ("obsidian.camera.first_person_body", "Cuerpo 1.ª persona"),
    (
        "obsidian.camera.first_person_body.tooltip",
        "Muestra tu cuerpo en primera persona, desplazado hacia atrás para que el torso no tape la vista. La cabeza queda oculta; con un objeto en uso, un mapa o una ballesta se ven las manos de siempre.",
    ),
    ("obsidian.camera.over_shoulder", "Hombro"),
    (
        "obsidian.camera.over_shoulder.tooltip",
        "En la vista de tercera persona por detrás, la cámara se pone sobre el hombro y gira libre alrededor del jugador; al golpear, usar o disparar, el jugador mira a la mira.",
    ),
    ("obsidian.camera.shoulder_mode", "Modo de hombro"),
    (
        "obsidian.camera.shoulder_mode.tooltip",
        "Fijo: siempre el derecho. Dinámico: sigue una carrera de lado. Botón: un botón táctil lo cambia.",
    ),
    ("obsidian.camera.shoulder_mode.fixed", "Fijo"),
    ("obsidian.camera.shoulder_mode.dynamic", "Dinámico"),
    ("obsidian.camera.shoulder_mode.button", "Botón"),
];

const ADDED_EN: [(&str, &str); 96] = [
    ("obsidian.act.adelante", "Forward"),
    ("obsidian.act.atras", "Back"),
    ("obsidian.act.izq", "Left"),
    ("obsidian.act.der", "Right"),
    ("obsidian.act.saltar", "Jump"),
    ("obsidian.act.agachar", "Sneak"),
    ("obsidian.act.correr", "Sprint"),
    ("obsidian.act.atacar", "Attack"),
    ("obsidian.act.usar", "Use"),
    ("obsidian.act.clic_central", "Middle click"),
    ("obsidian.act.inventario", "Inventory"),
    ("obsidian.act.soltar", "Drop"),
    ("obsidian.act.chat", "Chat"),
    ("obsidian.act.comando", "Command"),
    ("obsidian.act.f3", "Debug"),
    ("obsidian.act.perspectiva", "Camera"),
    ("obsidian.act.ocultar_hud", "Hide HUD"),
    ("obsidian.act.pausa", "Pause"),
    ("obsidian.mode.tomar", "Take"),
    ("obsidian.mode.mitad", "Half"),
    ("obsidian.mode.rapido", "Quick"),
    ("obsidian.mode.tirar", "Drop 1"),
    ("obsidian.mode.tirarpila", "Drop stack"),
    ("obsidian.mode.mano2", "Offhand"),
    ("obsidian.mode.iguales", "Same"),
    // obsidian:hook controles-perfiles
    ("obsidian.controls.mine", "Custom HUD"),
    // obsidian:hook entrada-fisica
    ("obsidian.controls.devices", "Gamepad, keyboard and mouse"),
    ("obsidian.hud.hide_pad", "Hide HUD with gamepad"),
    ("obsidian.hud.hide_keys", "Hide HUD with keyboard"),
    ("obsidian.mouse.profile", "Mouse turn"),
    ("obsidian.mouse.accel", "Mouse acceleration"),
    ("obsidian.pad.profile", "Gamepad turn"),
    ("obsidian.pad.accel", "Gamepad acceleration"),
    ("obsidian.rueda.cancelar", "Cancel"),
    ("obsidian.rueda.desliza", "Slide"),
    ("obsidian.controls.moves", "Movement and actions"),
    ("obsidian.controls.customize", "Edit custom HUD"),
    ("obsidian.controls.pad", "Gamepad"),
    (
        "obsidian.controls.pad.configure",
        "Configure gamepad buttons",
    ),
    ("obsidian.controls.pad.sens", "Gamepad sensitivity"),
    ("obsidian.controls.keys", "Keyboard and mouse"),
    ("obsidian.controls.keys.sens", "Sensitivity"),
    // obsidian:hook entrada-tactil
    ("obsidian.controls.touch", "Touch camera"),
    ("obsidian.controls.gyro", "Gyroscope"),
    ("obsidian.touch.sens", "Sensitivity"),
    ("obsidian.touch.sens_x", "Horizontal Sensitivity"),
    ("obsidian.touch.sens_y", "Vertical Sensitivity"),
    ("obsidian.touch.profile", "Turn Profile"),
    ("obsidian.touch.accel", "Acceleration"),
    ("obsidian.gyro.enabled", "Gyroscope"),
    ("obsidian.gyro.sens", "Gyroscope Sensitivity"),
    ("obsidian.gyro.sens_x", "Gyroscope Horizontal"),
    ("obsidian.gyro.sens_y", "Gyroscope Vertical"),
    ("obsidian.gyro.mode", "Gyroscope Mode"),
    ("obsidian.menu.interface", "Interface & combat..."),
    ("obsidian.menu.gameplay", "Gameplay"),
    ("obsidian.menu.content", "Content..."),
    ("obsidian.menu.tools", "Tools..."),
    ("obsidian.interface.hud", "On-screen information"),
    ("obsidian.interface.aim", "Crosshair & highlight"),
    ("obsidian.interface.look", "Game appearance"),
    ("obsidian.interface.combat_look", "Combat appearance"),
    ("obsidian.interface.rules", "Rules in your worlds"),
    ("obsidian.tools.replays", "Saved replays"),
    ("obsidian.tools.agent", "Agent & diagnostics"),
    ("obsidian.tools.world", "World preparation"),
    ("obsidian.tools.extensions", "Extensions"),
    ("obsidian.online.connection", "Connection"),
    ("obsidian.online.presence", "Presence"),
    ("obsidian.online.split", "Splitscreen"),
    ("obsidian.skin.name", "Name & cosmetics"),
    ("obsidian.skin.cosmetics", "Cosmetics"),
    ("obsidian.controls.inventory", "Inventory"),
    ("obsidian.controls.menus", "Menus"),
    ("obsidian.chat.presentation", "Message presentation"),
    ("obsidian.chat.tools", "Message tools"),
    ("obsidian.sound.channels", "Sound channels"),
    ("obsidian.sound.music", "Music"),
    ("obsidian.content.browse", "Browse packs"),
    ("obsidian.sprint.always", "Always"),
    ("obsidian.camera.header", "Camera"),
    ("obsidian.camera.fov", "Field of view"),
    (
        "obsidian.camera.fov.tooltip",
        "Field of view for every view. With Over shoulder on, each view has its own.",
    ),
    ("obsidian.camera.first_fov", "FOV 1st person"),
    (
        "obsidian.camera.first_fov.tooltip",
        "Field of view in first person.",
    ),
    ("obsidian.camera.third_fov", "FOV 3rd person"),
    (
        "obsidian.camera.third_fov.tooltip",
        "Field of view in both third-person views. The player keeps its size on screen.",
    ),
    ("obsidian.camera.first_person_body", "1st-person body"),
    (
        "obsidian.camera.first_person_body.tooltip",
        "Shows your body in first person, pushed back so the torso does not cover the view. The head stays hidden; an item in use, a map or a crossbow shows the usual hands.",
    ),
    ("obsidian.camera.over_shoulder", "Over shoulder"),
    (
        "obsidian.camera.over_shoulder.tooltip",
        "In the back third-person view, the camera sits over the shoulder and orbits freely around the player; hitting, using or shooting turns the player to the crosshair.",
    ),
    ("obsidian.camera.shoulder_mode", "Shoulder mode"),
    (
        "obsidian.camera.shoulder_mode.tooltip",
        "Fixed: always the right. Dynamic: follows a sideways run. Button: a touch button swaps it.",
    ),
    ("obsidian.camera.shoulder_mode.fixed", "Fixed"),
    ("obsidian.camera.shoulder_mode.dynamic", "Dynamic"),
    ("obsidian.camera.shoulder_mode.button", "Button"),
];

fn rename(text: &str) -> String {
    let mut out = text.to_owned();
    for (from, to) in [
        ("Obsidian's ", ""),
        ("Obsidian: ", ""),
        (" de Obsidian", ""),
        (" del Obsidian", ""),
        (" in Obsidian", ""),
        ("Obsidian ", ""),
        ("Obsidian", "Obsidian"),
    ] {
        out = out.replace(from, to);
    }
    // A string that began with the removed word starts with a capital again.
    let mut chars = out.chars();
    match (text.starts_with("Obsidian"), chars.next()) {
        (true, Some(first)) => first.to_uppercase().chain(chars).collect(),
        _ => out,
    }
}

#[cfg(test)]
mod tests {
    use super::audited;
    #[test]
    fn the_audited_texts_cover_the_same_keys_in_both_languages_and_stay_short() {
        let es = audited("es_mx");
        let en = audited("en_us");
        assert!(es.len() > 50);
        let mut keys: Vec<_> = es.keys().collect();
        let mut other: Vec<_> = en.keys().collect();
        keys.sort();
        other.sort();
        assert_eq!(keys, other);
        for (key, text) in es.iter().chain(en.iter()) {
            assert!(
                text.chars().count() <= 92,
                "{key} is too long for a phone: {text}"
            );
        }
        assert!(audited("fr_fr").is_empty());
    }

    use super::{apply, kept_language, rename};
    use std::collections::HashMap;

    #[test]
    fn generic_names() {
        assert_eq!(rename("Obsidian Graphics"), "Graphics");
        assert_eq!(rename("Obsidian's cosmetics"), "Cosmetics");
        assert_eq!(rename("Ajustes de Obsidian"), "Ajustes");
        assert_eq!(rename("Welcome to Obsidian"), "Welcome to Obsidian");
    }

    #[test]
    fn only_one_spanish_and_one_english_are_kept() {
        assert_eq!(kept_language("es_es"), "es_mx");
        assert_eq!(kept_language("es_ar"), "es_mx");
        assert_eq!(kept_language("es_mx"), "es_mx");
        assert_eq!(kept_language("en_gb"), "en_us");
        assert_eq!(kept_language("en_us"), "en_us");
        assert_eq!(kept_language("fr_fr"), "fr_fr");
    }

    #[test]
    fn menu_names_by_language() {
        let mut map = HashMap::new();
        map.insert("options.video".to_owned(), "Video Settings...".to_owned());
        map.insert(
            "options.credits_and_attribution".to_owned(),
            "Obsidian credits".to_owned(),
        );
        apply("fr_fr", &mut map);
        assert_eq!(
            map["options.video"], "Video Settings...",
            "other languages keep their text"
        );
        assert_eq!(
            map["obsidian.menu.tools"], "Tools...",
            "new keys read English"
        );
        apply("es_mx", &mut map);
        assert_eq!(map["options.video"], "Gráficos...");
        assert_eq!(map["obsidian.menu.tools"], "Herramientas...");
        assert_eq!(map["options.credits_and_attribution"], "Obsidian credits");
    }
}

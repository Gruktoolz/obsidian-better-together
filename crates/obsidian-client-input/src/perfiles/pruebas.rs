use super::fabrica;
use super::modelo::{Contexto, Perfil, Tipo, mezclar};
use super::motor::{Evento, Motor};
use super::salida::{Estado, Registro, SalidaControles, Sonido};

const W: f32 = 2000.0;
const H: f32 = 1000.0;

fn perfil(controles: &str) -> Perfil {
    Perfil::desde_json(&format!(r#"{{"nombre":"t","controles":[{controles}]}}"#)).unwrap()
}
fn motor(controles: &str) -> Motor {
    Motor::nuevo(perfil(controles), W, H)
}
const JOY: &str = r#"{"id":"joy","tipo":"joystick","x":0.14,"y":0.72,"tam":0.3}"#;

#[test]
fn factory_profiles_parse_and_follow_the_rules() {
    for (nombre, texto) in [
        ("bedrock", fabrica::BEDROCK),
        ("obsidian", fabrica::OBSIDIAN),
        ("casual", fabrica::CASUAL),
        ("pvp", fabrica::PVP),
        ("tecnico", fabrica::TECNICO),
        ("inventario", fabrica::INVENTARIO),
    ] {
        let p = Perfil::desde_json(texto).unwrap_or_else(|e| panic!("{nombre}: {e}"));
        assert!(!p.controles.is_empty(), "{nombre}");
        assert!(
            p.controles.iter().all(|c| c.tipo != Tipo::Camara),
            "{nombre}: the camera is not a control"
        );
        assert!(
            p.controles
                .iter()
                .filter(|c| c.tipo == Tipo::Joystick)
                .all(|c| c.contexto == Contexto::Juego),
            "{nombre}: the joystick only lives in the game"
        );
        // every action a profile names must press something (or be a message / item / profile)
        for c in &p.controles {
            for a in c
                .accion
                .iter()
                .chain(c.dirs.values())
                .chain(c.sectores.iter().filter_map(|s| s.accion.as_ref()))
            {
                assert!(
                    a == "equipar"
                        || super::acciones::mensaje(a).is_some()
                        || !super::acciones::resolver(a).is_empty(),
                    "{nombre}: unknown action {a}"
                );
            }
        }
    }
    let pvp = Perfil::desde_json(fabrica::PVP).unwrap();
    let barra = pvp.controles.iter().find(|c| c.id == "rad_hotbar").unwrap();
    assert!(!barra.es_vinculada() && barra.sectores.len() == 8);
    let inv = Perfil::desde_json(fabrica::INVENTARIO).unwrap();
    let todo = mezclar(&pvp, &inv);
    assert!(todo.de(Contexto::Inventario).any(|c| c.tipo == Tipo::Modos));
    assert!(todo.de(Contexto::Juego).all(|c| c.tipo != Tipo::Modos));
}

#[test]
fn combination_presses_in_order_and_releases_backwards() {
    let mut m =
        motor(r#"{"id":"b","tipo":"boton","x":0.5,"y":0.5,"tam":0.2,"accion":"f3+tecla:g"}"#);
    let mut out = Registro::default();
    m.abajo(1, [1000.0, 500.0], 0, &mut out);
    assert_eq!(
        out.lineas,
        [
            "key.keyboard.f3 down",
            "key.keyboard.g down",
            "key.keyboard.g up",
            "key.keyboard.f3 up"
        ]
    );
}

#[test]
fn joystick_walks_runs_and_locks_the_run() {
    let mut m = motor(JOY);
    let mut out = Registro::default();
    let c = [280.0, 720.0]; // radius 150
    m.abajo(1, c, 0, &mut out);
    assert!(
        out.lineas.is_empty(),
        "inside the dead zone nothing is pressed"
    );
    m.mueve(1, [280.0, 645.0], &mut out);
    assert_eq!(out.lineas, ["key.forward down"]);
    m.mueve(1, [280.0, 560.0], &mut out); // 1.07 radii: runs
    assert_eq!(out.lineas.last().unwrap(), "key.sprint down");
    m.mueve(1, [280.0, 480.0], &mut out); // above the mark (1.6 radii * 0.92)
    out.lineas.clear();
    m.arriba(1, [280.0, 480.0], &mut out);
    assert!(
        out.lineas.is_empty(),
        "letting go on the mark keeps running: {:?}",
        out.lineas
    );
    m.abajo(2, c, 10, &mut out); // the next touch ends it
    assert_eq!(out.lineas, ["key.sprint up", "key.forward up"]);
}

#[test]
fn wheel_cancels_when_it_goes_back_to_the_centre_and_sends_chat() {
    let rueda = r#"{"id":"r","tipo":"radial","x":0.5,"y":0.5,"tam":0.2,"vinculada":false,"sectores":[{"etiqueta":"Hola","accion":"msg:Hola"},{"etiqueta":"G","accion":"msg:/lobby"}]}"#;
    let mut m = motor(rueda);
    let mut out = Registro::default();
    // up = first option: released on it, it is sent
    m.abajo(1, [1000.0, 500.0], 0, &mut out);
    m.mueve(1, [1000.0, 380.0], &mut out);
    assert_eq!(m.sector_abierto("r"), Some(0));
    m.arriba(1, [1000.0, 380.0], &mut out);
    assert_eq!(out.lineas, ["chat Hola"]);
    // option, then back to the centre: cancelled, nothing is sent
    out.lineas.clear();
    m.abajo(2, [1000.0, 500.0], 0, &mut out);
    m.mueve(2, [1000.0, 380.0], &mut out);
    m.mueve(2, [1000.0, 500.0], &mut out);
    assert_eq!(m.sector_abierto("r"), Some(-2));
    m.arriba(2, [1000.0, 500.0], &mut out);
    assert!(out.lineas.is_empty());
}

#[test]
fn wheel_can_switch_profile() {
    let mut m = motor(
        r#"{"id":"r","tipo":"radial","x":0.5,"y":0.5,"tam":0.2,"vinculada":false,"sectores":[{"perfil":"PvP"},{"accion":"saltar"}]}"#,
    );
    let mut out = Registro::default();
    m.abajo(1, [1000.0, 500.0], 0, &mut out);
    m.mueve(1, [1000.0, 380.0], &mut out);
    m.arriba(1, [1000.0, 380.0], &mut out);
    assert_eq!(m.eventos, [Evento::CambiarPerfil("PvP".into())]);
}

#[test]
fn release_all_leaves_no_key_pressed() {
    let mut m = motor(&format!(
        r#"{JOY},{{"id":"a","tipo":"boton","x":0.9,"y":0.7,"tam":0.2,"accion":"agachar","modo":"toggle"}},{{"id":"h","tipo":"boton","x":0.8,"y":0.2,"tam":0.2,"accion":"atacar","modo":"mantener"}}"#
    ));
    let mut out = Registro::default();
    m.abajo(1, [280.0, 720.0], 0, &mut out);
    m.mueve(1, [280.0, 645.0], &mut out); // w
    m.abajo(2, [1800.0, 700.0], 0, &mut out); // toggle on: shift
    m.arriba(2, [1800.0, 700.0], &mut out);
    m.abajo(3, [1600.0, 200.0], 0, &mut out); // held attack
    let mut abiertas: Vec<String> = Vec::new();
    for l in &out.lineas {
        let (k, e) = l.rsplit_once(' ').unwrap();
        if e == "down" {
            abiertas.push(k.into())
        } else {
            abiertas.retain(|x| x != k)
        }
    }
    assert_eq!(abiertas.len(), 3);
    out.lineas.clear();
    m.cancelar_todo(&mut out);
    for l in &out.lineas {
        let (k, e) = l.rsplit_once(' ').unwrap();
        assert_eq!(e, "up");
        abiertas.retain(|x| x != k);
    }
    assert!(abiertas.is_empty(), "still pressed: {abiertas:?}");
}

#[test]
fn inventory_modes_fast_holds_shift_and_one_time_modes_spend_themselves() {
    let mut m =
        motor(r#"{"id":"m","tipo":"modos","contexto":"inventario","x":0.13,"y":0.5,"tam":0.105}"#);
    let mut out = Registro::default();
    m.poner_contexto(Contexto::Inventario, &mut out);
    let g = m.geo_modos(&m.perfil().controles[0].clone());
    let centro = |i: usize| [g[i][0] + g[i][2] / 2.0, g[i][1] + g[i][3] / 2.0];
    m.abajo(1, centro(2), 0, &mut out); // rapido
    m.arriba(1, centro(2), &mut out);
    assert_eq!(m.modo_inv, "rapido");
    assert!(
        out.lineas
            .contains(&"key.keyboard.left.shift down".to_string())
    );
    m.abajo(2, centro(3), 0, &mut out); // tirar 1 (one time)
    m.arriba(2, centro(3), &mut out);
    assert_eq!(m.modo_inv, "tirar");
    assert!(
        out.lineas
            .contains(&"key.keyboard.left.shift up".to_string()),
        "leaving fast releases Shift"
    );
    out.lineas.clear();
    m.abajo(3, [1200.0, 500.0], 0, &mut out); // a slot: a free area
    m.arriba(3, [1200.0, 500.0], &mut out);
    assert_eq!(
        out.lineas
            .iter()
            .filter(|l| l.as_str() == "key.drop tap")
            .count(),
        1
    );
    assert_eq!(m.modo_inv, "tomar");
}

#[test]
fn double_tap_needs_two_touches_close_together() {
    let mut m = motor(
        r#"{"id":"d","tipo":"boton","x":0.5,"y":0.5,"tam":0.2,"accion":"saltar","modo":"doble"}"#,
    );
    let mut out = Registro::default();
    m.abajo(1, [1000.0, 500.0], 1000, &mut out);
    m.arriba(1, [1000.0, 500.0], &mut out);
    assert!(out.lineas.is_empty());
    m.abajo(2, [1000.0, 500.0], 1200, &mut out);
    assert_eq!(out.lineas, ["key.jump tap"]);
}

/// A game that takes the joystick as an analog vector (the phone's).
#[derive(Default)]
struct Analogico {
    teclas: Vec<String>,
    mov: Vec<[f32; 2]>,
}
impl SalidaControles for Analogico {
    fn tecla(&mut self, nombre: &str, estado: Estado) {
        self.teclas.push(format!("{nombre} {estado:?}"));
    }
    fn mirar(&mut self, _: f32, _: f32) {}
    fn chat(&mut self, _: &str) {}
    fn analogico(&self) -> bool {
        true
    }
    fn mover(&mut self, x: f32, y: f32) {
        self.mov.push([x, y]);
    }
}

#[test]
fn analog_joystick_speed_follows_the_thumb_and_stops_on_release() {
    let perfil = Perfil::desde_json(fabrica::CASUAL).unwrap();
    let j = perfil
        .controles
        .iter()
        .find(|c| c.tipo == Tipo::Joystick)
        .unwrap()
        .clone();
    let mut m = Motor::nuevo(perfil, 2000.0, 1000.0);
    let mut out = Analogico::default();
    let (cx, cy, r) = (j.x * 2000.0, j.y * 1000.0, j.tam * 1000.0 / 2.0);
    m.abajo(1, [cx, cy], 0, &mut out);
    m.mueve(1, [cx, cy - r * 0.5], &mut out);
    m.mueve(1, [cx, cy - r], &mut out);
    let medio = out.mov[out.mov.len() - 2];
    let lleno = out.mov[out.mov.len() - 1];
    assert!(
        medio[1] > 0.1 && medio[1] < 0.9 && medio[0].abs() < 1e-3,
        "half way is a slow walk: {medio:?}"
    );
    assert!(
        (lleno[1] - 1.0).abs() < 1e-3,
        "the edge is full speed: {lleno:?}"
    );
    assert!(
        !out.teclas.iter().any(|k| k.contains("key.forward")),
        "no W key: {:?}",
        out.teclas
    );
    m.arriba(1, [cx, cy - r], &mut out);
    assert_eq!(*out.mov.last().unwrap(), [0.0, 0.0]);
}

#[test]
fn a_held_button_can_turn_the_camera_with_the_same_finger() {
    let mut perfil = Perfil::desde_json(fabrica::CASUAL).unwrap();
    let i = perfil
        .controles
        .iter()
        .position(|c| c.tipo == Tipo::Boton && c.contexto == Contexto::Juego)
        .unwrap();
    perfil.controles[i].girar = true;
    perfil.controles[i].modo = super::modelo::Modo::Mantener;
    perfil.controles[i].accion = Some("atacar".into());
    let (cx, cy) = (
        perfil.controles[i].x * 2000.0,
        perfil.controles[i].y * 1000.0,
    );
    let mut m = Motor::nuevo(perfil, 2000.0, 1000.0);
    let mut out = Registro::default();
    m.abajo(1, [cx, cy], 0, &mut out);
    m.mueve(1, [cx + 12.0, cy - 5.0], &mut out);
    m.arriba(1, [cx + 12.0, cy - 5.0], &mut out);
    assert_eq!(
        out.lineas,
        vec!["key.attack down", "mirar 12.0 -5.0", "key.attack up"]
    );
}

/// Collects the sounds the engine asks for.
#[derive(Default)]
struct Suena {
    sonidos: Vec<Sonido>,
}
impl SalidaControles for Suena {
    fn tecla(&mut self, _: &str, _: Estado) {}
    fn mirar(&mut self, _: f32, _: f32) {}
    fn chat(&mut self, _: &str) {}
    fn sonido(&mut self, s: Sonido) {
        self.sonidos.push(s);
    }
}

#[test]
fn only_selections_and_switches_make_a_sound() {
    let mut perfil = Perfil::desde_json(fabrica::CASUAL).unwrap();
    let mut pon = |id: &str, accion: &str, modo| {
        let i = perfil.controles.iter().position(|c| c.id == id).unwrap();
        perfil.controles[i].accion = Some(accion.into());
        perfil.controles[i].modo = modo;
        [
            perfil.controles[i].x * 2000.0,
            perfil.controles[i].y * 1000.0,
        ]
    };
    let saltar = pon("saltar", "saltar", super::modelo::Modo::Mantener);
    let atacar = pon("atacar", "atacar", super::modelo::Modo::Mantener);
    let inv = pon("inv", "inventario", super::modelo::Modo::Tap);
    let agachar = pon("agachar", "agachar", super::modelo::Modo::Toggle);
    let mut m = Motor::nuevo(perfil, 2000.0, 1000.0);
    let mut out = Suena::default();
    for (n, p) in [saltar, atacar].into_iter().enumerate() {
        m.abajo(n as u64, p, 0, &mut out);
        m.arriba(n as u64, p, &mut out);
    }
    assert!(
        out.sonidos.is_empty(),
        "jump and hit are silent: {:?}",
        out.sonidos
    );
    m.abajo(5, inv, 0, &mut out);
    m.arriba(5, inv, &mut out);
    m.abajo(6, agachar, 0, &mut out);
    m.arriba(6, agachar, &mut out);
    assert_eq!(
        out.sonidos,
        vec![Sonido::Clic, Sonido::Clic],
        "the inventory and a switch click"
    );
}

#[test]
fn every_profile_always_has_the_hotbar_and_the_off_hand_frame() {
    let p = Perfil::desde_json(r#"{"nombre":"x","controles":[]}"#).unwrap();
    assert!(
        p.controles
            .iter()
            .any(|c| c.tipo == Tipo::Hotbar && c.contexto == Contexto::Juego)
    );
    assert!(
        p.controles
            .iter()
            .any(|c| c.accion.as_deref() == Some("usar_mano2"))
    );
}

#[test]
fn analog_joystick_right_is_a_negative_x_like_the_games_own_touch_stick() {
    let perfil = Perfil::desde_json(fabrica::CASUAL).unwrap();
    let j = perfil
        .controles
        .iter()
        .find(|c| c.tipo == Tipo::Joystick)
        .unwrap()
        .clone();
    let mut m = Motor::nuevo(perfil, 2000.0, 1000.0);
    let mut out = Analogico::default();
    let (cx, cy, r) = (j.x * 2000.0, j.y * 1000.0, j.tam * 500.0);
    m.abajo(1, [cx, cy], 0, &mut out);
    m.mueve(1, [cx + r, cy], &mut out);
    let derecha = *out.mov.last().unwrap();
    m.mueve(1, [cx - r, cy], &mut out);
    let izquierda = *out.mov.last().unwrap();
    assert!(
        derecha[0] < -0.9 && izquierda[0] > 0.9,
        "right {derecha:?} left {izquierda:?}"
    );
}

#[test]
fn buttons_are_smart_about_hold_and_pulse() {
    use super::motor::es_sostenida;
    for a in ["saltar", "agachar", "correr", "atacar", "usar", "tecla:x"] {
        assert!(es_sostenida(a), "{a} is held while touched");
    }
    for a in [
        "inventario",
        "chat",
        "perspectiva",
        "pausa",
        "mano2",
        "soltar",
        "hotbar_3",
        "msg:hola",
        "f3+tecla:g",
    ] {
        assert!(!es_sostenida(a), "{a} is one pulse");
    }
}

#[test]
fn jump_in_one_tap_mode_holds_while_touched_so_flying_and_swimming_can_go_up() {
    let mut perfil = Perfil::desde_json(fabrica::CASUAL).unwrap();
    let i = perfil
        .controles
        .iter()
        .position(|c| c.accion.as_deref() == Some("saltar"))
        .unwrap();
    perfil.controles[i].modo = super::modelo::Modo::Tap;
    let p = [
        perfil.controles[i].x * 2000.0,
        perfil.controles[i].y * 1000.0,
    ];
    let mut m = Motor::nuevo(perfil, 2000.0, 1000.0);
    let mut out = Registro::default();
    m.abajo(1, p, 0, &mut out);
    assert_eq!(
        out.lineas,
        ["key.jump down"],
        "pressed while the finger is on it"
    );
    m.arriba(1, p, &mut out);
    assert_eq!(out.lineas, ["key.jump down", "key.jump up"]);
}

/// The centre of a control as the engine hit-tests it (a hotbar: its first slot; the inventory modes: their first rectangle).
fn centro_de(m: &Motor, c: &super::modelo::Control) -> [f32; 2] {
    match c.tipo {
        Tipo::Hotbar => {
            let lado = c.tam * m.alto;
            let (x0, y0) = (c.x * m.ancho - lado * 4.5, c.y * m.alto - lado / 2.0);
            if c.vertical {
                [c.x * m.ancho, c.y * m.alto - lado * 4.0]
            } else {
                [x0 + lado / 2.0, y0 + lado / 2.0]
            }
        }
        Tipo::Modos => {
            let r = m.geo_modos(c)[1]; // the second mode: the first is the one already on
            [r[0] + r[2] / 2.0, r[1] + r[3] / 2.0]
        }
        _ => [c.x * m.ancho, c.y * m.alto],
    }
}

#[test]
fn every_control_of_every_factory_profile_answers_a_touch() {
    for (nombre, json) in [
        ("bedrock", fabrica::BEDROCK),
        ("obsidian", fabrica::OBSIDIAN),
        ("casual", fabrica::CASUAL),
        ("pvp", fabrica::PVP),
        ("tecnico", fabrica::TECNICO),
    ] {
        let inventario = Perfil::desde_json(fabrica::INVENTARIO).unwrap();
        let perfil = mezclar(&Perfil::desde_json(json).unwrap(), &inventario);
        for contexto in [Contexto::Juego, Contexto::Inventario] {
            for c in perfil
                .controles
                .iter()
                .filter(|c| c.contexto == contexto && c.tipo != Tipo::Camara)
            {
                let mut m = Motor::nuevo(perfil.clone(), 2712.0, 1220.0);
                let mut out = Registro::default();
                m.poner_contexto(contexto, &mut out);
                out.lineas.clear();
                let p = centro_de(&m, c);
                assert!(
                    m.golpea(p),
                    "{nombre}/{}: a touch at its centre {p:?} must land on it",
                    c.id
                );
                m.abajo(1, p, 0, &mut out);
                m.arriba(1, p, &mut out);
                let responde = !out.lineas.is_empty()
                    || matches!(c.tipo, Tipo::Joystick | Tipo::Radial | Tipo::Deslizar)
                    || c.modo == super::modelo::Modo::Doble;
                assert!(
                    responde,
                    "{nombre}/{} ({:?}, {:?}) did nothing on a touch",
                    c.id, c.tipo, c.accion
                );
            }
        }
    }
}

#[test]
fn every_action_the_editor_offers_gives_the_engine_something_to_press() {
    use super::acciones::{BASE, resolver};
    let mut ids: Vec<String> = BASE.iter().map(|(n, _)| (*n).to_owned()).collect();
    ids.extend((1..=9).map(|n| format!("hotbar_{n}")));
    ids.push("usar_mano2".into());
    ids.extend(
        "abcdefghijklmnopqrstuvwxyz0123456789"
            .chars()
            .map(|c| format!("tecla:{c}")),
    );
    ids.extend((1..=12).map(|n| format!("tecla:f{n}")));
    ids.extend(
        [
            "space",
            "tab",
            "enter",
            "escape",
            "left.shift",
            "left.control",
            "left.alt",
            "backspace",
            "up",
            "down",
            "left",
            "right",
        ]
        .iter()
        .map(|n| format!("tecla:{n}")),
    );
    ids.push("f3+tecla:g".into());
    for id in &ids {
        assert!(!resolver(id).is_empty(), "{id} resolves to nothing");
    }
}

#[test]
fn every_mapping_the_actions_name_exists_in_the_games_key_table() {
    use super::acciones::BASE;
    for (id, nombre) in BASE {
        let existe = nombre.starts_with("key.keyboard.")
            || nombre.starts_with("key.mouse.")
            || *nombre == "obsidian.offhand_use"
            || *nombre == "obsidian.phone_keyboard"
            || crate::keybinds::all_mappings().any(|m| m.0 == *nombre);
        assert!(
            existe,
            "action {id} names `{nombre}`, which the game does not know"
        );
    }
}

// ----------------------------------------------------------------------------------------------------------------------------
// The whole mapping system, against the editor that writes it (the prototype's Kotlin, shared with the launcher): what the editor can
// put in a profile must be something the engine understands. These read the editor's own files, the contract between the two.

fn prototipo(ruta: &str) -> Option<String> {
    std::fs::read_to_string(format!(
        "{}/../../controles-prototipo/app/src/main/{ruta}",
        env!("CARGO_MANIFEST_DIR")
    ))
    .ok()
}

/// Every quoted text of `texto` that comes right after `desde`.
fn tras(texto: &str, desde: &str) -> Vec<String> {
    texto
        .split(desde)
        .skip(1)
        .filter_map(|r| r.split('"').next().map(str::to_owned))
        .collect()
}

#[test]
fn every_action_the_editor_registers_is_understood_by_the_engine() {
    use super::acciones::resolver;
    let Some(kt) = prototipo("java/dev/obsidianreborn/controles/Acciones.kt") else {
        return;
    };
    let mut ids: Vec<String> = tras(&kt, " k(\"");
    ids.extend(tras(&kt, "; k(\""));
    ids.extend(tras(&kt, "{ k(\""));
    ids.sort();
    ids.dedup();
    ids.retain(|i| !i.contains('$'));
    assert!(ids.len() >= 20, "the registry was not read: {ids:?}");
    for id in &ids {
        assert!(
            !resolver(id).is_empty(),
            "the editor offers `{id}` but the engine resolves it to nothing"
        );
    }
    assert!((1..=9).all(|n| !resolver(&format!("hotbar_{n}")).is_empty()));
}

#[test]
fn every_named_key_the_editor_offers_is_a_key_of_the_game() {
    use super::acciones::resolver;
    let Some(kt) = prototipo("java/dev/obsidianreborn/controles/Acciones.kt") else {
        return;
    };
    let tramo = kt
        .split("val otras = listOf(")
        .nth(1)
        .and_then(|r| r.split("for ((k, v) in otras)").next())
        .unwrap_or_default();
    let partes: Vec<&str> = tramo.split(" to (\"").collect();
    // the key name is the last quoted text BEFORE each ` to ("`
    let nombres: Vec<String> = partes[..partes.len().saturating_sub(1)]
        .iter()
        .filter_map(|p| p.rsplit('"').nth(1).map(str::to_owned))
        .filter(|n| !n.is_empty() && !n.contains(' '))
        .collect();
    assert!(
        nombres.len() >= 30,
        "the named keys were not read: {nombres:?}"
    );
    for n in &nombres {
        let tecla = resolver(&format!("tecla:{n}"));
        assert_eq!(tecla.len(), 1, "tecla:{n}");
        assert!(
            crate::keybinds::key_code(&tecla[0]).is_some(),
            "the editor offers the key `{n}` but the game has no key named `{}`",
            tecla[0]
        );
    }
    for c in "abcdefghijklmnopqrstuvwxyz0123456789"
        .chars()
        .map(|c| c.to_string())
        .chain((1..=12).map(|n| format!("f{n}")))
    {
        let tecla = resolver(&format!("tecla:{c}"));
        assert!(
            crate::keybinds::key_code(&tecla[0]).is_some(),
            "tecla:{c} -> {}",
            tecla[0]
        );
    }
}

#[test]
fn the_actions_of_mods_are_the_prototypes_and_each_names_a_real_key() {
    use super::acciones::resolver;
    let Some(json) = prototipo("assets/acciones_mods.json") else {
        return;
    };
    assert_eq!(
        json,
        fabrica::ACCIONES_MODS,
        "the game's copy of acciones_mods.json differs from the prototype's"
    );
    let v: Vec<serde_json::Value> = serde_json::from_str(&json).unwrap();
    assert!(!v.is_empty());
    for o in v {
        let id = o["id"].as_str().unwrap();
        let tecla = resolver(id);
        assert_eq!(tecla.len(), 1, "the mod action `{id}` does nothing");
        assert!(
            crate::keybinds::key_code(&tecla[0]).is_some(),
            "`{id}` names the key `{}`, which the game does not have",
            tecla[0]
        );
    }
}

#[test]
fn everything_a_factory_profile_asks_for_is_understood() {
    use super::acciones::{mensaje, resolver};
    let inventario = Perfil::desde_json(fabrica::INVENTARIO).unwrap();
    let nombres = ["bedrock", "obsidian", "casual", "pvp", "tecnico"];
    for (nombre, json) in [
        ("bedrock", fabrica::BEDROCK),
        ("obsidian", fabrica::OBSIDIAN),
        ("casual", fabrica::CASUAL),
        ("pvp", fabrica::PVP),
        ("tecnico", fabrica::TECNICO),
        ("inventario", fabrica::INVENTARIO),
    ] {
        let perfil = mezclar(&Perfil::desde_json(json).unwrap(), &inventario);
        let entiende = |a: &str| a == "equipar" || mensaje(a).is_some() || !resolver(a).is_empty();
        for c in &perfil.controles {
            if let Some(a) = c.accion.as_deref() {
                assert!(
                    entiende(a),
                    "{nombre}/{}: action `{a}` is not understood",
                    c.id
                );
            }
            for (dir, a) in &c.dirs {
                assert!(
                    entiende(a),
                    "{nombre}/{}: the {dir} swipe `{a}` is not understood",
                    c.id
                );
            }
            for s in &c.sectores {
                if let Some(a) = s.accion.as_deref() {
                    assert!(
                        entiende(a),
                        "{nombre}/{}: wheel option `{a}` is not understood",
                        c.id
                    );
                }
                if let Some(p) = s.perfil.as_deref() {
                    assert!(
                        nombres
                            .iter()
                            .any(|n| n.eq_ignore_ascii_case(p) || p.to_lowercase().contains(n)),
                        "{nombre}/{}: wheel switches to the unknown profile `{p}`",
                        c.id
                    );
                }
            }
            if c.tipo == Tipo::Item
                && c.accion
                    .as_deref()
                    .is_some_and(|a| a.starts_with("hotbar_"))
            {
                assert!(
                    c.accion
                        .as_deref()
                        .and_then(|a| a[7..].parse::<u8>().ok())
                        .is_some_and(|n| (1..=9).contains(&n)),
                    "{nombre}/{}",
                    c.id
                );
            }
        }
    }
}

#[test]
fn a_profile_survives_being_written_and_read_again() {
    for json in [
        fabrica::BEDROCK,
        fabrica::OBSIDIAN,
        fabrica::CASUAL,
        fabrica::PVP,
        fabrica::TECNICO,
        fabrica::INVENTARIO,
    ] {
        let a = Perfil::desde_json(json).unwrap();
        let b = Perfil::desde_json(&a.a_json()).unwrap();
        assert_eq!(a, b, "{}", a.nombre);
    }
}

#[test]
fn an_item_frame_with_quick_use_asks_the_game_to_use_its_slot_and_lets_go_on_release() {
    let mut perfil = Perfil::desde_json(fabrica::CASUAL).unwrap();
    let i = perfil
        .controles
        .iter()
        .position(|c| c.tipo == Tipo::Item && c.accion.as_deref() == Some("usar_mano2"))
        .unwrap();
    perfil.controles[i].accion = Some("hotbar_4".into());
    perfil.controles[i].uso_rapido = true;
    let p = [
        perfil.controles[i].x * 2000.0,
        perfil.controles[i].y * 1000.0,
    ];
    let mut m = Motor::nuevo(perfil, 2000.0, 1000.0);
    let mut out = Registro::default();
    m.abajo(1, p, 0, &mut out);
    m.arriba(1, p, &mut out);
    assert_eq!(
        out.lineas,
        ["obsidian.quick_use.4 down", "obsidian.quick_use.4 up"]
    );
}

#[test]
fn the_mirror_frame_always_quick_uses_the_item_in_hand() {
    let mut perfil = Perfil::desde_json(fabrica::CASUAL).unwrap();
    let i = perfil
        .controles
        .iter()
        .position(|c| c.tipo == Tipo::Item && c.accion.as_deref() == Some("usar_mano2"))
        .unwrap();
    perfil.controles[i].accion = Some("hotbar_sel".into());
    let p = [
        perfil.controles[i].x * 2000.0,
        perfil.controles[i].y * 1000.0,
    ];
    let mut m = Motor::nuevo(perfil, 2000.0, 1000.0);
    let mut out = Registro::default();
    m.abajo(1, p, 0, &mut out);
    m.arriba(1, p, &mut out);
    assert_eq!(
        out.lineas,
        ["obsidian.quick_use.0 down", "obsidian.quick_use.0 up"],
        "slot 0 is the one in hand"
    );
}

#[test]
fn every_finger_at_once_is_followed_for_expert_multitouch() {
    // An expert holds as many controls as they have fingers (ten): none is dropped, each lets go on its own.
    let inventario = Perfil::desde_json(fabrica::INVENTARIO).unwrap();
    let perfil = mezclar(&Perfil::desde_json(fabrica::TECNICO).unwrap(), &inventario);
    let mut m = Motor::nuevo(perfil.clone(), 2712.0, 1220.0);
    let mut out = Registro::default();
    m.poner_contexto(Contexto::Juego, &mut out);
    let botones: Vec<_> = perfil
        .controles
        .iter()
        .filter(|c| c.contexto == Contexto::Juego && c.tipo == Tipo::Boton)
        .collect();
    assert!(
        botones.len() >= 4,
        "the profile should offer several buttons"
    );
    let dedos: Vec<_> = botones.iter().take(10).enumerate().collect();
    for (i, c) in &dedos {
        m.abajo(*i as u64 + 1, centro_de(&m, c), 0, &mut out);
    }
    for (_, c) in &dedos {
        assert!(
            m.dedo_en(&c.id).is_some(),
            "{} must stay held while the other fingers are down",
            c.id
        );
    }
    for (i, c) in dedos.iter().rev() {
        m.arriba(*i as u64 + 1, centro_de(&m, c), &mut out);
        assert!(
            m.dedo_en(&c.id).is_none(),
            "{} must let go with its own finger",
            c.id
        );
    }
}

#[test]
fn deleted_hotbar_and_offhand_frame_stay_deleted() {
    let con = Perfil::desde_json(r#"{"nombre":"t","controles":[]}"#).unwrap();
    assert!(
        con.controles.iter().any(|c| c.tipo == Tipo::Hotbar),
        "an old profile gets the hotbar back"
    );
    let sin =
        Perfil::desde_json(r#"{"nombre":"t","sin_hotbar":true,"sin_mano2":true,"controles":[]}"#)
            .unwrap();
    assert!(
        sin.controles.is_empty(),
        "a deleted hotbar and off-hand frame are not put back"
    );
    let otra = Perfil::desde_json(&sin.a_json()).unwrap();
    assert!(
        otra.sin_hotbar && otra.sin_mano2 && otra.controles.is_empty(),
        "the flags survive saving"
    );
}

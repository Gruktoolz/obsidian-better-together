//! Obsidian (module `controles-perfiles`): the game side of the profile controls. The engine
//! (`obsidian_client_input::perfiles`) knows nothing of the game; this file feeds it the fingers, runs what it asks
//! (keys, camera, chat) through the same paths the old touch controls used (`touch_action`), and draws the controls.
//! Plan: `controles-prototipo/INTEGRACION.md`. Hooks in Obsidian files are marked `obsidian:hook controles-perfiles`.
use super::*;
use obsidian_client_input::keybinds::key_code;
use obsidian_client_input::perfiles::{
    fabrica,
    modelo::{Contexto, Perfil, mezclar},
    motor::{Evento, Motor},
    salida::{Estado, SalidaControles, Sonido},
};
use obsidian_client_input::touch::{Action, Binding};
use winit::event::{MouseButton, TouchPhase};

/// Folder (inside the game home) with the player's profiles: `perfiles/*.json`, `inventario.json`, `activo`.
pub(super) const CARPETA: &str = "obsidian-controles";

/// What the engine asked for, collected so the game runs it after the engine returns (no double borrow of `Game`).
enum Pedido {
    Mover([f32; 2]),
    /// A key mapping (`key.jump`) or a fixed key (`key.keyboard.f3`), pressed or released.
    Tecla(String, bool),
    Mirar([f32; 2]),
    Chat(String),
    Sonido(Sonido),
}

#[derive(Default)]
struct Cola(Vec<Pedido>);

impl SalidaControles for Cola {
    fn tecla(&mut self, nombre: &str, estado: Estado) {
        match estado {
            Estado::Tap => {
                self.0.push(Pedido::Tecla(nombre.to_owned(), true));
                self.0.push(Pedido::Tecla(nombre.to_owned(), false));
            }
            Estado::Down => self.0.push(Pedido::Tecla(nombre.to_owned(), true)),
            Estado::Up => self.0.push(Pedido::Tecla(nombre.to_owned(), false)),
        }
    }
    fn analogico(&self) -> bool {
        true
    }
    fn mover(&mut self, x: f32, y: f32) {
        self.0.push(Pedido::Mover([x, y]));
    }
    fn mirar(&mut self, dx: f32, dy: f32) {
        self.0.push(Pedido::Mirar([dx, dy]));
    }
    fn chat(&mut self, texto: &str) {
        self.0.push(Pedido::Chat(texto.to_owned()));
    }
    fn sonido(&mut self, sonido: Sonido) {
        self.0.push(Pedido::Sonido(sonido));
    }
}

/// The wheels' own sounds, synthesized like the prototype's (`Sonidos.kt`): a dry tick as the option changes and a dull bop
/// as one is chosen. Mono, 22 050 Hz, played through the game's mixer (`Audio::push_voice`).
const HZ_SONIDO: u32 = 22_050;
fn sonidos_rueda() -> &'static (Vec<f32>, Vec<f32>) {
    static S: std::sync::OnceLock<(Vec<f32>, Vec<f32>)> = std::sync::OnceLock::new();
    S.get_or_init(|| {
        let tono = |ms: u32, f: &dyn Fn(f32) -> f32| -> Vec<f32> {
            let n = HZ_SONIDO * ms / 1000;
            (0..n).map(|i| f(i as f32 / HZ_SONIDO as f32)).collect()
        };
        let tau = std::f32::consts::TAU;
        let mut ruido = 7_u32;
        let mut azar = move || {
            ruido = ruido.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            (ruido >> 8) as f32 / 16_777_216.0 - 0.5
        };
        let n = HZ_SONIDO * 14 / 1000;
        let cambia: Vec<f32> = (0..n)
            .map(|i| {
                let t = i as f32 / HZ_SONIDO as f32;
                ((tau * 1900.0 * t).sin() * 0.8 + azar() * 0.3) * (-t * 320.0).exp() * 0.5 * 0.6
            })
            .collect();
        let elige = tono(110, &|t| ((tau * 330.0 * t).sin() * 0.7 + (tau * 495.0 * t).sin() * 0.3) * (-t * 38.0).exp() * (1.0 - (-t * 900.0).exp()) * 0.55 * 0.6);
        (cambia, elige)
    })
}

/// The editor over the game: waiting for the screen to be redrawn without the game's own controls, then open.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(super) enum ObsEditor {
    #[default]
    Ninguno,
    Esperando(Instant),
    Abierto,
}

/// How the engine takes an action.
#[derive(Clone, Copy, Debug)]
pub(super) enum Nativa {
    Tecla(KeyCode),
    Raton(MouseButton),
    Literal(Binding),
}

/// A key the game polls once per tick (20 per second) must stay down for at least one tick, or a quick tap is lost
/// (the jump button "did nothing"). A release that comes sooner waits.
const TOQUE_MINIMO: std::time::Duration = std::time::Duration::from_millis(70);

/// The engine plus what the adapter keeps between frames.
pub(super) struct Perfiles {
    pub(super) motor: Motor,
    origen: Instant,
    /// The joystick's analog move vector, while a thumb is on it.
    mov: Option<[f32; 2]>,
    /// How the quick-use frame being touched uses its item (`perfiles_uso_rapido`).
    uso_rapido: Option<obsidian_client_input::perfiles::uso::Uso>,
    /// The off hand is in use through the frame (the hands are swapped until it is let go).
    mano2_activa: bool,
    /// When each key was pressed, and the releases that wait for their minimum time.
    bajadas: Vec<(String, Instant)>,
    soltar_luego: Vec<(String, Instant)>,
    /// Fingers on a button that allows camera rotation: they also drive the game's own touch camera.
    girar_dedos: std::collections::HashSet<u64>,
    /// Fingers that started on the game's own hotbar (they select a slot and do nothing else).
    hotbar_dedos: std::collections::HashSet<u64>,
    /// Fingers the engine owns in the inventory (the others go to the screen's own slots).
    propios: std::collections::HashSet<u64>,
    /// A finger that started on a slot while a "one time" mode waited: its release spends the mode.
    una_vez: Option<u64>,
    /// The wheel the keyboard, mouse or pad holds open (`perfiles_rueda_virtual`): its place among
    /// the profile's wheels, its centre, and where the virtual finger points from it (-1 to 1).
    virtual_rueda: Option<(usize, [f32; 2], [f32; 2])>,
}

/// The finger the keyboard, mouse and pad drive a wheel with: the same engine as a real finger,
/// so a wheel chooses, sounds and draws the same whatever opened it. No real finger has this id.
const DEDO_VIRTUAL: u64 = u64::MAX - 7;

/// A step of a wheel driven without a finger.
#[derive(Clone, Copy, Debug)]
pub(super) enum RuedaVirtual {
    /// Open the profile's n-th wheel (in game), closing one already open without choosing.
    Abrir(usize),
    /// Point from the centre (x, y each -1 to 1; under half way, the centre: nothing chosen).
    Apuntar([f32; 2]),
    /// Let go: what is pointed at runs.
    Soltar,
}

impl Game<'_> {
    /// How many wheels the active profile has in play.
    pub(super) fn perfiles_ruedas(&self) -> usize {
        self.obs.perfiles.as_ref().map_or(0, |p| {
            p.motor.perfil().controles.iter().filter(|c| c.tipo == obsidian_client_input::perfiles::modelo::Tipo::Radial && c.contexto == Contexto::Juego).count()
        })
    }

    /// Drives a wheel without a finger: open, point, let go (`RuedaVirtual`).
    pub(super) fn perfiles_rueda_virtual(&mut self, paso: RuedaVirtual) -> Result<()> {
        if let Some(renderer) = &self.renderer {
            let (ancho, alto) = (renderer.config.width as f32, renderer.config.height as f32);
            self.perfiles_asegurar(ancho, alto);
        }
        let Some(p) = &mut self.obs.perfiles else { return Ok(()) };
        let mut cola = Cola::default();
        if p.motor.contexto() != Contexto::Juego {
            p.motor.poner_contexto(Contexto::Juego, &mut cola);
        }
        let ruedas: Vec<usize> = p.motor.perfil().controles.iter().enumerate()
            .filter(|(_, c)| c.tipo == obsidian_client_input::perfiles::modelo::Tipo::Radial && c.contexto == Contexto::Juego)
            .map(|(i, _)| i)
            .collect();
        match paso {
            RuedaVirtual::Abrir(n) => {
                if ruedas.is_empty() {
                    return Ok(());
                }
                if let Some((_, centro, _)) = p.virtual_rueda.take() {
                    p.motor.arriba(DEDO_VIRTUAL, centro, &mut cola);
                }
                let n = n % ruedas.len();
                let c = &p.motor.perfil().controles[ruedas[n]];
                let centro = [c.x * p.motor.ancho, c.y * p.motor.alto];
                let ahora = p.origen.elapsed().as_millis() as u64;
                p.motor.abajo(DEDO_VIRTUAL, centro, ahora, &mut cola);
                p.virtual_rueda = Some((n, centro, [0.0; 2]));
            }
            RuedaVirtual::Apuntar(dir) => {
                let Some((n, centro, _)) = p.virtual_rueda else { return Ok(()) };
                let Some(&i) = ruedas.get(n) else { return Ok(()) };
                let r = p.motor.perfil().controles[i].radio(p.motor.alto);
                let largo = dir[0].hypot(dir[1]);
                // Past half way the finger stands on the ring; under it, at the centre (nothing).
                let lejos = if largo > 0.5 { r * 1.2 / largo } else { 0.0 };
                let punto = [centro[0] + dir[0] * lejos, centro[1] + dir[1] * lejos];
                if let Some(v) = &mut p.virtual_rueda {
                    v.2 = dir;
                }
                p.motor.mueve(DEDO_VIRTUAL, punto, &mut cola);
            }
            RuedaVirtual::Soltar => {
                let Some((_, centro, _)) = p.virtual_rueda.take() else { return Ok(()) };
                p.motor.arriba(DEDO_VIRTUAL, centro, &mut cola);
            }
        }
        let eventos = std::mem::take(&mut p.motor.eventos);
        self.perfiles_ejecutar(cola, eventos)
    }
}

/// Reads one profile by name: the player's file first, then the one that ships with the game.
pub(super) fn cargar_perfil_nombre(home: &std::path::Path, nombre: &str) -> Option<Perfil> {
    leer_perfil(home, nombre)
}

/// Remembers which profile is in use.
pub(super) fn escribir_activo(home: &std::path::Path, nombre: &str) {
    let _ = std::fs::create_dir_all(home.join(CARPETA));
    let _ = std::fs::write(home.join(CARPETA).join("activo"), nombre);
}

/// The file name of a profile, as the launcher's editor writes it: lowercase, letters and digits, `_` between words.
pub(super) fn archivo_de(nombre: &str) -> String {
    let mut out = String::new();
    for c in nombre.to_lowercase().chars() {
        if c.is_ascii_alphanumeric() {
            out.push(c);
        } else if !out.ends_with('_') {
            out.push('_');
        }
    }
    out.trim_matches('_').to_owned()
}

/// Whether the controls make sound: the editor's switch writes/removes the file `obsidian-controles/sin_sonidos`.
fn sonidos_permitidos() -> bool {
    !obsidian_client::logging::game_home().join(CARPETA).join("sin_sonidos").exists()
}

fn leer_perfil(home: &std::path::Path, nombre: &str) -> Option<Perfil> {
    let nombre = &archivo_de(nombre);
    let archivo = home.join(CARPETA).join("perfiles").join(format!("{nombre}.json"));
    if let Ok(texto) = std::fs::read_to_string(&archivo) {
        match Perfil::desde_json(&texto) {
            Ok(p) => return Some(p),
            Err(e) => log::warn!("Obsidian: perfil {nombre} no válido: {e}"),
        }
    }
    let fabrica = match nombre.as_str() {
        "bedrock" | "0_bedrock" => fabrica::BEDROCK,
        "obsidian" | "0_obsidian" => fabrica::OBSIDIAN,
        "casual" => fabrica::CASUAL,
        "pvp" => fabrica::PVP,
        "tecnico" | "t_cnico" => fabrica::TECNICO,
        _ => return None,
    };
    Perfil::desde_json(fabrica).ok()
}

/// The profile to play (the active one merged with the inventory every profile shares).
fn cargar(home: &std::path::Path) -> Option<Perfil> {
    let activo = std::fs::read_to_string(home.join(CARPETA).join("activo")).unwrap_or_default();
    let nombre = activo.trim();
    let perfil = leer_perfil(home, if nombre.is_empty() { "bedrock" } else { nombre })
        .or_else(|| leer_perfil(home, "bedrock"))?;
    let inventario = std::fs::read_to_string(home.join(CARPETA).join("inventario.json"))
        .ok()
        .and_then(|t| Perfil::desde_json(&t).ok())
        .or_else(|| Perfil::desde_json(fabrica::INVENTARIO).ok())?;
    Some(mezclar(&perfil, &inventario))
}

impl Game<'_> {
    /// The profile controls are the only touch HUD.
    pub(super) fn perfiles_activos(&self) -> bool {
        self.obs.perfiles.is_some()
    }

    /// Loads the engine once and keeps the screen size; the off-hand frame follows the game's own hotbar.
    pub(super) fn perfiles_asegurar(&mut self, ancho: f32, alto: f32) {
        self.touch.camara_sola = true;
        if self.obs.perfiles.is_none() {
            let home = obsidian_client::logging::game_home();
            if let Ok(json) = std::fs::read_to_string(home.join(CARPETA).join("acciones_mods.json")) {
                obsidian_client_input::perfiles::acciones::cargar_mods(&json);
            }
            if let Some(perfil) = cargar(&home) {
                self.obs.perfiles = Some(Perfiles { motor: Motor::nuevo(perfil, ancho, alto), origen: Instant::now(), propios: Default::default(), una_vez: None, mov: None, bajadas: Vec::new(), soltar_luego: Vec::new(), hotbar_dedos: Default::default(), girar_dedos: Default::default(), mano2_activa: false, uso_rapido: None, virtual_rueda: None });
            }
        }
        let Some(p) = &mut self.obs.perfiles else { return };
        p.motor.ancho = ancho;
        p.motor.alto = alto;
    }

    /// Options > Controls > "Customize controls": the launcher's own editor opens over the game (it writes the profile files).
    pub(super) fn abrir_editor_perfiles(&mut self) {
        self.perfiles_soltar();
        // With a world open the editor shows over the game itself (the options close first, so what is behind is the
        // play screen); from the title there is no game to show.
        let sobre_juego = self.player.is_some() && self.title.is_none();
        if sobre_juego {
            self.keys.clear();
            self.screen = Screen::Playing;
        }
        // The game redraws a few frames without its own controls (the editor is translucent: it would show them twice),
        // then the editor opens (`perfiles_pulso`).
        self.obs.recargar = ObsEditor::Esperando(Instant::now() + std::time::Duration::from_millis(350));
        self.obs.sobre_juego = sobre_juego;
    }

    /// The game is back in front: what the editor wrote is read again.
    pub(super) fn perfiles_recargar(&mut self) {
        if std::mem::take(&mut self.obs.recargar) == ObsEditor::Abierto {
            self.perfiles_soltar();
            self.obs.perfiles = None;
        }
    }

    /// What an action name is for the engine. A mapping (`key.jump`) is the game's own action: its default key is how the game
    /// holds and handles it (`Action::key`, `mapped_key`), whatever key the player bound it to, so a touch needs no key of its own.
    /// A fixed key (`key.keyboard.f3`, `tecla:x`) is that key.
    pub(super) fn perfiles_nativa(&self, nombre: &str) -> Option<Nativa> {
        if nombre.starts_with("key.keyboard.") || nombre.starts_with("key.mouse.") {
            if let Some(b) = obsidian_client_input::keybinds::mouse_button(nombre) {
                return Some(Nativa::Literal(Binding::Mouse(b)));
            }
            return key_code(nombre).map(|k| Nativa::Literal(Binding::Key(k)));
        }
        let accion = Mapping::ALL.iter().copied().find(|a| a.name() == nombre)?;
        match (accion.key(), nombre) {
            (Some(k), _) => Some(Nativa::Tecla(k)),
            (None, "key.attack") => Some(Nativa::Raton(MouseButton::Left)),
            (None, "key.use") => Some(Nativa::Raton(MouseButton::Right)),
            (None, "key.pickItem") => Some(Nativa::Raton(MouseButton::Middle)),
            // A mapping the held state does not keep under a key (sneak and sprint are toggle mappings): its default key all the same.
            _ => key_code(obsidian_client_input::keybinds::KeyBinds::default_of(nombre)).map(Nativa::Tecla),
        }
    }

    /// Runs one press or release straight into the game's input: the action's own key through `mapped_key`, a mouse mapping through
    /// `mouse_mapping`, a fixed key through the touch path (it also reaches F3's combinations).
    fn perfiles_entrada(&mut self, n: Nativa, down: bool) -> Result<()> {
        // Sneak, sprint and the inventory's quick mode are the Shift and Control keys. The game settles "is this modifier really held"
        // from the keyboard's own modifier state (`heal_hold_latches` lets a held sneak or sprint go when the keyboard says its
        // modifier is up), so a press that did not come from a keyboard must say so there, as the controller's own presses do
        // (`modifiers::hold`). Without it the game released sneak a frame after the button pressed it.
        let modificador = match n {
            Nativa::Tecla(k) | Nativa::Literal(Binding::Key(k)) => Some(k),
            _ => None,
        };
        if down && let Some(k) = modificador {
            obsidian_client_input::modifiers::set_key(&mut self.modifiers, &mut self.physical_keys, k, true);
        }
        let r = match n {
            Nativa::Tecla(k) => {
                let r = self.mapped_key(k, down, false, k, obsidian_client_input::held::Source::Keyboard);
                if matches!(k, KeyCode::ShiftLeft | KeyCode::ControlLeft) {
                    log::debug!("Obsidian: {k:?} {} -> interruptor agachar {} correr {}", if down { "abajo" } else { "arriba" }, self.toggles.is_down(0), self.toggles.is_down(1));
                }
                r
            }
            Nativa::Raton(b) => self.mouse_mapping(b, down, obsidian_client_input::held::Source::Keyboard),
            Nativa::Literal(b) => self.touch_action(Action::Button(b, down)),
        };
        if !down && let Some(k) = modificador {
            obsidian_client_input::modifiers::set_key(&mut self.modifiers, &mut self.physical_keys, k, false);
        }
        r
    }

    /// Press or release by name, keeping the action down for at least one game tick (the game polls held actions 20 times a second).
    pub(super) fn perfiles_tecla(&mut self, nombre: &str, down: bool) -> Result<()> {
        let Some(n) = self.perfiles_nativa(nombre) else { return Ok(()) };
        let ahora = Instant::now();
        let Some(p) = &mut self.obs.perfiles else { return self.perfiles_entrada(n, down) };
        if down {
            p.soltar_luego.retain(|(x, _)| x != nombre);
            p.bajadas.retain(|(x, _)| x != nombre);
            p.bajadas.push((nombre.to_owned(), ahora));
            log::debug!("Obsidian: {nombre} abajo");
            return self.perfiles_entrada(n, true);
        }
        let desde = p.bajadas.iter().find(|(x, _)| x == nombre).map(|(_, t)| *t);
        match desde {
            Some(t) if ahora.duration_since(t) < TOQUE_MINIMO => {
                if !p.soltar_luego.iter().any(|(x, _)| x == nombre) {
                    p.soltar_luego.push((nombre.to_owned(), t + TOQUE_MINIMO));
                }
                Ok(())
            }
            _ => {
                p.bajadas.retain(|(x, _)| x != nombre);
                log::debug!("Obsidian: {nombre} arriba");
                self.perfiles_entrada(n, false)
            }
        }
    }

    /// A quick-use item frame (`uso_rapido`): a touch selects hotbar slot `n` and uses the item in it the way its kind needs
    /// (`perfiles::uso`): drawn and held (bow, food), one use (block, bucket), or just selected (sword, empty).
    pub(super) fn perfiles_uso_rapido(&mut self, n: usize, down: bool) -> Result<()> {
        use obsidian_client_input::perfiles::uso::{Uso, clasificar};
        // 0 is the mirror frame: the slot already selected, whatever it is (no selection to make).
        if n > 9 {
            return Ok(());
        }
        let Some(p) = &mut self.obs.perfiles else { return Ok(()) };
        let tecla = |uso: Uso| match uso {
            Uso::Golpe => Some("key.attack"),
            Uso::Pulso | Uso::Sostenido => Some("key.use"),
            Uso::Solo => None,
        };
        if down {
            let slot = if n == 0 { self.selected } else { n - 1 };
            let uso = self.inventory.get(slot).and_then(|s| s.as_ref()).map_or(Uso::Golpe, |s| clasificar(&s.item));
            p.uso_rapido = Some(uso);
            if n != 0 {
                let tecla_ranura = format!("key.hotbar.{n}");
                self.perfiles_tecla(&tecla_ranura, true)?;
                self.perfiles_tecla(&tecla_ranura, false)?;
            }
            if let Some(t) = tecla(uso) {
                self.perfiles_tecla(t, true)?;
            }
        } else if let Some(uso) = p.uso_rapido.take()
            && let Some(t) = tecla(uso)
        {
            self.perfiles_tecla(t, false)?;
        }
        Ok(())
    }

    /// A wheel option that equips an item: the first slot of the hotbar that holds that kind of item becomes the selected one (the
    /// same action as its number key). An item that is not on the hotbar stays where it is.
    fn perfiles_equipar(&mut self, objeto: &str) {
        let objeto = objeto.trim_start_matches("minecraft:");
        let hallado = self.inventory[..9].iter().position(|s| s.as_ref().is_some_and(|s| s.item.trim_start_matches("minecraft:") == objeto));
        match hallado {
            Some(n) => {
                let _ = self.perfiles_tecla(&format!("key.hotbar.{}", n + 1), true);
                let _ = self.perfiles_tecla(&format!("key.hotbar.{}", n + 1), false);
            }
            None => log::info!("Obsidian: equipar {objeto}: no está en la hotbar"),
        }
    }

    /// The second hand's frame: a touch uses what the off hand holds (hold to keep using: a shield, a bow). The game only picks the
    /// main hand for an explicit use, so the two hands swap for the use and swap back when it ends.
    fn perfiles_usar_mano2(&mut self, down: bool) -> Result<()> {
        let (intercambio, usar) = ("key.swapOffhand", "key.use");
        let Some(p) = &mut self.obs.perfiles else { return Ok(()) };
        if down {
            if self.offhand.is_none() || p.mano2_activa {
                return Ok(());
            }
            p.mano2_activa = true;
            self.perfiles_tecla(intercambio, true)?;
            self.perfiles_tecla(intercambio, false)?;
            self.perfiles_tecla(usar, true)
        } else if p.mano2_activa {
            p.mano2_activa = false;
            self.perfiles_tecla(usar, false)?;
            self.perfiles_tecla(intercambio, true)?;
            self.perfiles_tecla(intercambio, false)
        } else {
            Ok(())
        }
    }

    /// Every frame: the editor's launch, and the releases that were waiting for their minimum time.
    pub(super) fn perfiles_pulso(&mut self) {
        // The HUD is there the moment the world is: the engine loads on entering it, not on the first touch.
        if self.obs.perfiles.is_none() && (self.touch_playing() || self.perfiles_en_inventario()) {
            if let Some(r) = &self.renderer {
                let (w, h) = (r.config.width as f32, r.config.height as f32);
                self.perfiles_asegurar(w, h);
            }
        }
        if let ObsEditor::Esperando(hasta) = self.obs.recargar
            && Instant::now() >= hasta
        {
            self.obs.recargar = ObsEditor::Abierto;
            obsidian_client::android::open_controls_editor(self.obs.sobre_juego, false);
        }
        let Some(p) = &mut self.obs.perfiles else { return };
        if p.soltar_luego.is_empty() {
            return;
        }
        let ahora = Instant::now();
        let listos: Vec<String> = p.soltar_luego.iter().filter(|(_, t)| *t <= ahora).map(|(n, _)| n.clone()).collect();
        p.soltar_luego.retain(|(_, t)| *t > ahora);
        for nombre in listos {
            if let Some(p) = &mut self.obs.perfiles {
                p.bajadas.retain(|(x, _)| *x != nombre);
            }
            log::debug!("Obsidian: {nombre} arriba (espera)");
            if let Some(n) = self.perfiles_nativa(&nombre)
                && let Err(e) = self.perfiles_entrada(n, false)
            {
                log::warn!("Obsidian: soltar {nombre}: {e}");
            }
        }
    }

    /// Puts another profile in play: everything is released first.
    pub(super) fn perfiles_poner(&mut self, perfil: Perfil) {
        let Some(p) = &mut self.obs.perfiles else { return };
        let mut cola = Cola::default();
        p.motor.poner_perfil(perfil, &mut cola);
        let _ = self.perfiles_ejecutar(cola, Vec::new());
    }

    /// Runs what the engine asked, in order, through the game's own input paths.
    fn perfiles_ejecutar(&mut self, cola: Cola, eventos: Vec<Evento>) -> Result<()> {
        for pedido in cola.0 {
            match pedido {
                Pedido::Mover(v) => {
                    if let Some(p) = &mut self.obs.perfiles {
                        p.mov = (v != [0.0, 0.0]).then_some(v);
                    }
                }
                Pedido::Tecla(nombre, down) => {
                    if nombre == "obsidian.phone_keyboard" {
                        if down {
                            #[cfg(target_os = "android")]
                            self.request_android_keyboard();
                        }
                    } else if nombre == "obsidian.offhand_use" {
                        self.perfiles_usar_mano2(down)?;
                    } else if let Some(n) = nombre.strip_prefix("obsidian.quick_use.").and_then(|n| n.parse::<usize>().ok()) {
                        self.perfiles_uso_rapido(n, down)?;
                    } else {
                        self.perfiles_tecla(&nombre, down)?;
                    }
                }
                // the camera is the game's own (`touch::Controls`, fed in `perfiles_toque`); the engine's own look is not used
                Pedido::Mirar(_) => {}
                // the player turned the controls' sounds off (a switch in the editor: the file `sin_sonidos`)
                Pedido::Sonido(_) if !sonidos_permitidos() => {}
                Pedido::Sonido(sonido) => match sonido {
                    Sonido::Clic => self.audio.play_button_click(),
                    Sonido::RadialCambia => {
                        self.audio.push_voice("obsidian-controles", 1, &sonidos_rueda().0, HZ_SONIDO, None);
                    }
                    Sonido::RadialElige => {
                        self.audio.push_voice("obsidian-controles", 1, &sonidos_rueda().1, HZ_SONIDO, None);
                    }
                },
                Pedido::Chat(texto) => {
                    if texto.starts_with('/') {
                        self.send_command(&texto[1..]);
                    } else {
                        self.send_chat(&texto);
                    }
                }
            }
        }
        for evento in eventos {
            match evento {
                Evento::CambiarPerfil(nombre) => self.perfiles_cambiar(&nombre),
                // F3 (inventory): equipping from a wheel.
                Evento::Equipar(objeto) => self.perfiles_equipar(&objeto),
            }
        }
        Ok(())
    }

    fn perfiles_cambiar(&mut self, nombre: &str) {
        let home = obsidian_client::logging::game_home();
        let Some(perfil) = leer_perfil(&home, nombre) else { return };
        let Some(p) = &self.obs.perfiles else { return };
        // the inventory is one for every profile
        let inventario = Perfil { controles: p.motor.perfil().de(Contexto::Inventario).cloned().collect(), ..perfil.clone() };
        escribir_activo(&home, nombre);
        self.perfiles_poner(mezclar(&perfil, &inventario));
    }

    /// A finger while playing. The profile's controls (buttons, joystick, wheels) take theirs; a finger on the game's own
    /// hotbar selects its slot; every other finger is the game's own touch camera (look, tap to use or hit, hold to break).
    pub(super) fn perfiles_toque(&mut self, finger: winit::event::Touch) -> Result<bool> {
        let Some(renderer) = &self.renderer else { return Ok(false) };
        let (ancho, alto) = (renderer.config.width as f32, renderer.config.height as f32);
        let batch = HudBatch::new([renderer.config.width, renderer.config.height]);
        let safe = self.android_safe_area_hud(&batch);
        let gui = [finger.location.x as f32 / batch.scale, finger.location.y as f32 / batch.scale];
        let gui_tam = [batch.width, batch.height];
        self.perfiles_asegurar(ancho, alto);
        let Some(p) = &mut self.obs.perfiles else { return Ok(false) };
        let punto = [finger.location.x as f32, finger.location.y as f32];
        let ahora = p.origen.elapsed().as_millis() as u64;
        let mut cola = Cola::default();
        if p.motor.contexto() != Contexto::Juego {
            p.motor.poner_contexto(Contexto::Juego, &mut cola);
        }
        // who owns this finger
        let mut propio = p.propios.contains(&finger.id);
        let de_hotbar = false;
        if finger.phase == TouchPhase::Started {
            if p.motor.golpea(punto) {
                p.propios.insert(finger.id);
                propio = true;
                if p.motor.permite_rotacion(punto) {
                    p.girar_dedos.insert(finger.id);
                }
            }
        }
        log::debug!("Obsidian: dedo {} {:?} propio={propio} hotbar={de_hotbar}", finger.id, finger.phase);
        if propio {
            match finger.phase {
                TouchPhase::Started => p.motor.abajo(finger.id, punto, ahora, &mut cola),
                TouchPhase::Moved => p.motor.mueve(finger.id, punto, &mut cola),
                TouchPhase::Ended => {
                    p.propios.remove(&finger.id);
                    p.motor.arriba(finger.id, punto, &mut cola);
                }
                TouchPhase::Cancelled => {
                    p.propios.clear();
                    p.motor.cancelar_todo(&mut cola);
                }
            }
        }
        let girar = p.girar_dedos.contains(&finger.id);
        if matches!(finger.phase, TouchPhase::Ended | TouchPhase::Cancelled) {
            p.girar_dedos.remove(&finger.id);
        }
        let eventos = std::mem::take(&mut p.motor.eventos);
        self.perfiles_ejecutar(cola, eventos)?;
        if girar && finger.phase != TouchPhase::Cancelled {
            // a control that allows rotation: its finger turns the camera on its own (sensitivity, acceleration, fine aim, zoom),
            // apart from the free-area camera finger, so hitting, jumping and looking at once never steal each other's finger
            self.touch.precision = true;
            for action in self.touch.girar_dedo(finger.id, finger.phase, gui, gui_tam) {
                self.touch_action(action)?;
            }
        }
        if !propio && !de_hotbar || finger.phase == TouchPhase::Cancelled {
            // the game's own touch camera
            // obsidian:hook camara-carrera - the shoulder button and fine aim follow the camera's settings
            self.touch.shoulder_button = self.obs_shoulder_button_shown();
            self.touch.auto_sprint = obsidian_client::obsidian_camara::current().auto_sprint;
            self.touch.precision = true;
            for action in self.touch.update_with_safe_area(finger.id, finger.phase, gui, gui_tam, safe) {
                self.touch_action(action)?;
            }
        }
        Ok(true)
    }

    /// Leaving the world screen (inventory, menus, chat): nothing stays pressed.
    pub(super) fn perfiles_soltar(&mut self) {
        let Some(p) = &mut self.obs.perfiles else { return };
        if !p.motor.ocupado() {
            return;
        }
        let mut cola = Cola::default();
        p.motor.cancelar_todo(&mut cola);
        let _ = self.perfiles_ejecutar(cola, Vec::new());
    }

    /// The joystick as the move vector (analog), while a thumb is on it.
    pub(super) fn perfiles_movimiento(&self) -> Option<[f32; 2]> {
        self.obs.perfiles.as_ref().and_then(|p| p.mov)
    }

    /// The profile has the off-hand frame: the game does not draw its own off-hand sprite then (or both would show).
    pub(super) fn perfiles_tiene_mano2(&self) -> bool {
        self.obs.perfiles.as_ref().is_some_and(|p| {
            p.motor.perfil().controles.iter().any(|c| matches!(c.accion.as_deref(), Some("mano2" | "usar_mano2")) && c.contexto == Contexto::Juego)
        })
    }

    fn perfiles_en_inventario(&self) -> bool {
        matches!(self.screen, Screen::Inventory | Screen::Creative) && self.title.is_none()
    }

    /// Where and how big the game's own hotbar is drawn: the profile's hotbar control (position, size). `None` leaves it alone.
    pub(super) fn perfiles_hotbar_transformacion(&self, ancho: f32, alto: f32) -> Option<(f32, f32, f32)> {
        let p = self.obs.perfiles.as_ref()?;
        let Some(c) = p.motor.perfil().controles.iter().find(|c| c.tipo == obsidian_client_input::perfiles::modelo::Tipo::Hotbar && c.contexto == Contexto::Juego) else {
            // the player deleted the hotbar from the game's controls: it is not drawn (it collapses to a point)
            return Some((0.0, 0.0, 0.0001));
        };
        // default: centred at the bottom, 20 interface units per slot, 22 tall
        let k = ((c.tam * alto) / 20.0).max(0.2);
        let (cx, cy) = (ancho / 2.0, alto - 11.0);
        let (tx, ty) = (c.x * ancho, c.y * alto);
        let k = if (k - 1.0).abs() < 0.001 { 1.001 } else { k };
        // scaling about P sends the default centre C to T when P = (T - kC) / (1 - k)
        Some(((tx - k * cx) / (1.0 - k), (ty - k * cy) / (1.0 - k), k))
    }

    /// Whether the profile controls are drawn over the inventory screens (modes, quick wheels, close, hotbar).
    pub(super) fn perfiles_inventario_activo(&self) -> bool {
        self.perfiles_activos() && matches!(self.screen, Screen::Inventory | Screen::Creative) && self.title.is_none()
    }

    /// A finger on an inventory screen. Returns `Ok(true)` when the engine took it; otherwise the screen handles it
    /// (a touch on a slot), with the inventory mode applied: "Half" turns the click into a right click and a "one time"
    /// mode waits for the release to act on the slot under the finger.
    pub(super) fn perfiles_inventario(&mut self, finger: winit::event::Touch) -> Result<bool> {
        if !self.perfiles_inventario_activo() {
            self.perfiles_soltar();
            return Ok(false);
        }
        let Some(r) = &self.renderer else { return Ok(false) };
        let (ancho, alto) = (r.config.width as f32, r.config.height as f32);
        let batch = HudBatch::new([r.config.width, r.config.height]);
        let sobre_casilla = self.slot_at(&batch, finger.location.x as f32 / batch.scale, finger.location.y as f32 / batch.scale).is_some();
        self.perfiles_asegurar(ancho, alto);
        let Some(p) = &mut self.obs.perfiles else { return Ok(false) };
        let mut cola = Cola::default();
        if p.motor.contexto() != Contexto::Inventario {
            p.motor.poner_contexto(Contexto::Inventario, &mut cola);
        }
        let punto = [finger.location.x as f32, finger.location.y as f32];
        let ahora = p.origen.elapsed().as_millis() as u64;
        let mut tomado = p.propios.contains(&finger.id);
        match finger.phase {
            TouchPhase::Started => {
                if p.motor.golpea(punto) {
                    p.propios.insert(finger.id);
                    p.motor.abajo(finger.id, punto, ahora, &mut cola);
                    tomado = true;
                } else if sobre_casilla && p.motor.modo_una_vez() {
                    p.una_vez = Some(finger.id);
                    tomado = true;
                }
            }
            TouchPhase::Moved => {
                if p.propios.contains(&finger.id) {
                    p.motor.mueve(finger.id, punto, &mut cola);
                }
            }
            TouchPhase::Ended | TouchPhase::Cancelled => {
                if p.propios.remove(&finger.id) {
                    p.motor.arriba(finger.id, punto, &mut cola);
                } else if p.una_vez == Some(finger.id) {
                    p.una_vez = None;
                    if finger.phase == TouchPhase::Ended {
                        // the cursor goes to the slot, then the mode acts on it
                        self.cursor = (finger.location.x as f32 / batch.scale, finger.location.y as f32 / batch.scale);
                        let p = self.obs.perfiles.as_mut().expect("engine");
                        p.motor.casilla_tocada(&mut cola);
                    }
                    tomado = true;
                }
            }
        }
        let eventos = self.obs.perfiles.as_mut().map(|p| std::mem::take(&mut p.motor.eventos)).unwrap_or_default();
        self.perfiles_ejecutar(cola, eventos)?;
        Ok(tomado)
    }

    /// The inventory mode "Half": a left click on a slot is a right click.
    pub(super) fn perfiles_modo_evento(&self, e: WindowEvent) -> WindowEvent {
        let mitad = self.perfiles_inventario_activo() && self.obs.perfiles.as_ref().is_some_and(|p| p.motor.modo_inv == "mitad");
        match e {
            WindowEvent::MouseInput { device_id, state, button: MouseButton::Left } if mitad => {
                WindowEvent::MouseInput { device_id, state, button: MouseButton::Right }
            }
            other => other,
        }
    }
}

//! The engine: fingers in, actions out. Port of the prototype's `Motor.kt`. It reacts the moment a touch arrives
//! (never waits for a frame) and allocates nothing per frame; the geometry comes straight from the profile.
use super::acciones::{mensaje, resolver};
use super::modelo::{Contexto, Control, Modo, Perfil, Tipo};
use super::salida::{Estado, SalidaControles, Sonido};
use std::collections::{HashMap, HashSet};

/// What the engine asks of the rest of the game besides keys.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Evento {
    /// A wheel option switches to another profile.
    CambiarPerfil(String),
    /// A wheel option equips this item (`icono` is the item type).
    Equipar(String),
}

/// The actions that sound when pressed: selections and switches. Hit, jump, sneak, sprint and place do not.
const SONORAS: &[&str] = &[
    "inventario",
    "chat",
    "comando",
    "perspectiva",
    "pausa",
    "ocultar_hud",
    "f3",
    "mano2",
];

/// Whether an action is held while the finger is on its button (and pulsed otherwise). The button is smart about it: jump, sneak,
/// sprint, hit, use and a plain key keep their key down while touched, so a tap is a short press and a hold carries on (jump
/// while flying or swimming goes up, hit mines, use places on). Inventory, chat, pause, the camera, the hotbar, a message or a
/// combination are one pulse. "One tap" and "hold" are therefore the same thing; only a switch or a double tap differ.
pub fn es_sostenida(accion: &str) -> bool {
    if accion.starts_with("uso_rapido:") {
        return true; // held while touched: the game releases or keeps using by the item
    }
    if accion.contains('+') || mensaje(accion).is_some() || accion.starts_with("hotbar_") {
        return false;
    }
    !matches!(
        accion,
        "inventario"
            | "chat"
            | "comando"
            | "perspectiva"
            | "pausa"
            | "ocultar_hud"
            | "f3"
            | "mano2"
            | "soltar"
            | "clic_central"
    )
}

/// Modes of the inventory (the same for every profile).
pub const MODOS_INV: &[(&str, &str, bool)] = &[
    ("tomar", "Tomar", false),
    ("mitad", "Mitad", false),
    ("rapido", "Rápido", false),
    ("tirar", "Tirar 1", true),
    ("tirarpila", "Tirar pila", true),
    ("mano2", "Mano 2", true),
    ("iguales", "Iguales", true),
];

const SHIFT: &str = "key.keyboard.left.shift";
const CTRL: &str = "key.keyboard.left.control";

#[derive(Clone, Copy, Debug, PartialEq)]
enum Destino {
    Control(usize),
    /// Any free area: looks around.
    Camara,
}

struct Toque {
    destino: Destino,
    inicio: [f32; 2],
    centro: [f32; 2],
    ultimo: [f32; 2],
    /// Action ids the joystick holds down.
    teclas: Vec<&'static str>,
    /// Wheel: chosen option; -1 centre, -2 "cancel" (went back to the centre after an option).
    sector: i32,
    bloquea: bool,
}

pub struct Motor {
    pub ancho: f32,
    pub alto: f32,
    perfil: Perfil,
    contexto: Contexto,
    toques: HashMap<u64, Toque>,
    toggles: HashSet<String>,
    /// Joysticks whose run is locked on.
    bloqueados: HashSet<String>,
    ultimo_tap: HashMap<String, u64>,
    pub modo_inv: String,
    pub eventos: Vec<Evento>,
}

impl Motor {
    pub fn nuevo(perfil: Perfil, ancho: f32, alto: f32) -> Self {
        Self {
            ancho,
            alto,
            perfil,
            contexto: Contexto::Juego,
            toques: HashMap::new(),
            toggles: HashSet::new(),
            bloqueados: HashSet::new(),
            ultimo_tap: HashMap::new(),
            modo_inv: "tomar".into(),
            eventos: Vec::new(),
        }
    }
    /// Changes controls in place (a position the game computes: the off-hand frame beside its own hotbar). Not saved.
    pub fn ajustar(&mut self, f: impl Fn(&mut Control)) {
        self.perfil.controles.iter_mut().for_each(f);
    }
    pub fn perfil(&self) -> &Perfil {
        &self.perfil
    }
    pub fn contexto(&self) -> Contexto {
        self.contexto
    }

    /// Switches profile or screen (game <-> inventory): everything is released first, nothing stays pressed.
    pub fn poner_perfil(&mut self, perfil: Perfil, out: &mut impl SalidaControles) {
        self.cancelar_todo(out);
        self.perfil = perfil;
    }
    pub fn poner_contexto(&mut self, contexto: Contexto, out: &mut impl SalidaControles) {
        self.cancelar_todo(out);
        self.contexto = contexto;
    }

    fn controles(&self) -> impl Iterator<Item = (usize, &Control)> {
        let ctx = self.contexto;
        self.perfil
            .controles
            .iter()
            .enumerate()
            .filter(move |(_, c)| c.contexto == ctx)
    }

    fn enviar(out: &mut impl SalidaControles, id: &str, estado: Estado) {
        if estado != Estado::Up && SONORAS.contains(&id) {
            out.sonido(Sonido::Clic);
        }
        let teclas = resolver(id);
        match (teclas.len(), estado) {
            (0, _) => {}
            (1, e) => out.tecla(&teclas[0], e),
            (_, Estado::Down) => teclas.iter().for_each(|t| out.tecla(t, Estado::Down)),
            (_, Estado::Up) => teclas.iter().rev().for_each(|t| out.tecla(t, Estado::Up)),
            (_, Estado::Tap) => {
                teclas.iter().for_each(|t| out.tecla(t, Estado::Down));
                teclas.iter().rev().for_each(|t| out.tecla(t, Estado::Up));
            }
        }
    }

    // ------------------------------------------------------------------ geometry
    fn slot_de(&self, c: &Control, p: [f32; 2]) -> Option<usize> {
        let lado = c.tam * self.alto;
        let largo = lado * 9.0;
        let (an, al) = if c.vertical {
            (lado, largo)
        } else {
            (largo, lado)
        };
        let (x0, y0) = (c.x * self.ancho - an / 2.0, c.y * self.alto - al / 2.0);
        if p[0] < x0 || p[0] > x0 + an || p[1] < y0 || p[1] > y0 + al {
            return None;
        }
        let along = if c.vertical { p[1] - y0 } else { p[0] - x0 };
        Some(((along / lado) as usize).min(8))
    }
    /// Rectangles of the inventory mode selector: left the modes that stay, right the "one time" ones.
    pub fn geo_modos(&self, c: &Control) -> Vec<[f32; 4]> {
        let l = c.tam * self.alto;
        let gap = l * 0.12;
        let izq = MODOS_INV.iter().filter(|m| !m.2).count();
        let der = MODOS_INV.len() - izq;
        let filas = izq.max(der) as f32;
        let (ancho, total) = (2.0 * l + gap, filas * l + (filas - 1.0) * gap);
        let (x0, y0) = (
            c.x * self.ancho - ancho / 2.0,
            c.y * self.alto - total / 2.0,
        );
        let (mut fi, mut fd) = (0.0, 0.0);
        MODOS_INV
            .iter()
            .map(|m| {
                let (col, fila) = if m.2 { (1.0, &mut fd) } else { (0.0, &mut fi) };
                let r = [x0 + col * (l + gap), y0 + *fila * (l + gap), l, l];
                *fila += 1.0;
                r
            })
            .collect()
    }

    fn hit(&self, p: [f32; 2]) -> Destino {
        let mut mejor = None;
        for (i, c) in self.controles() {
            let dentro = match c.tipo {
                Tipo::Hotbar => self.slot_de(c, p).is_some(),
                Tipo::Modos => self.geo_modos(c).iter().any(|r| contiene(*r, p)),
                Tipo::Camara => false,
                Tipo::Joystick => {
                    let r = c.radio(self.alto);
                    let f = if c.flotante { 1.2 } else { 1.0 };
                    ((p[0] - c.x * self.ancho).powi(2) + (p[1] - c.y * self.alto).powi(2)).sqrt()
                        <= r * f
                }
                _ => {
                    // Buttons are squares, touched over their whole square and a 5 % margin.
                    let r = c.radio(self.alto) * 1.05;
                    (p[0] - c.x * self.ancho).abs() <= r && (p[1] - c.y * self.alto).abs() <= r
                }
            };
            if dentro {
                mejor = Some(i); // later controls are drawn above: the last one wins
            }
        }
        mejor.map_or(Destino::Camara, Destino::Control)
    }

    // ------------------------------------------------------------------ touches
    pub fn abajo(&mut self, id: u64, p: [f32; 2], ahora_ms: u64, out: &mut impl SalidaControles) {
        if self.toques.contains_key(&id) {
            return;
        }
        let destino = self.hit(p);
        let mut t = Toque {
            destino,
            inicio: p,
            centro: p,
            ultimo: p,
            teclas: Vec::new(),
            sector: -1,
            bloquea: false,
        };
        match destino {
            Destino::Camara => {}
            Destino::Control(i) => {
                let c = self.perfil.controles[i].clone();
                match c.tipo {
                    Tipo::Boton | Tipo::Item => self.boton_abajo(&c, ahora_ms, out),
                    Tipo::Joystick => {
                        if self.bloqueados.remove(&c.id) {
                            // a new touch ends the locked run
                            Self::enviar(out, "correr", Estado::Up);
                            Self::enviar(out, "adelante", Estado::Up);
                        }
                        t.centro = if c.flotante {
                            p
                        } else {
                            [c.x * self.ancho, c.y * self.alto]
                        };
                        self.toques.insert(id, t);
                        self.mover_joystick(id, &c, p, out);
                        return;
                    }
                    Tipo::Radial => t.centro = [c.x * self.ancho, c.y * self.alto],
                    Tipo::Hotbar => {
                        if let Some(n) = self.slot_de(&c, p) {
                            Self::enviar(out, &format!("hotbar_{}", n + 1), Estado::Tap);
                        }
                    }
                    Tipo::Modos => {
                        let r = self.geo_modos(&c).iter().position(|r| contiene(*r, p));
                        if let Some(n) = r {
                            self.elegir_modo(MODOS_INV[n].0, out);
                        }
                    }
                    Tipo::Deslizar | Tipo::Camara => {}
                }
            }
        }
        self.toques.insert(id, t);
    }

    /// The action a control sends: an item frame with quick use asks the game to use its slot's item.
    fn accion_de(c: &Control) -> Option<String> {
        let a = c.accion.as_deref()?;
        // The mirror frame (`hotbar_sel`) shows the selected slot and always quick-uses it: 0 is "the one in hand".
        if a == "hotbar_sel" && c.tipo == Tipo::Item {
            return Some("uso_rapido:0".to_owned());
        }
        match a.strip_prefix("hotbar_") {
            Some(n) if c.uso_rapido && c.tipo == Tipo::Item => Some(format!("uso_rapido:{n}")),
            _ => Some(a.to_owned()),
        }
    }

    fn boton_abajo(&mut self, c: &Control, ahora_ms: u64, out: &mut impl SalidaControles) {
        let Some(accion) = Self::accion_de(c) else {
            return;
        };
        let accion = accion.as_str();
        if let Some(texto) = mensaje(accion) {
            if c.modo == Modo::Tap && !texto.is_empty() {
                out.chat(texto);
            }
            return;
        }
        match c.modo {
            Modo::Mantener | Modo::Tap if es_sostenida(accion) => {
                Self::enviar(out, accion, Estado::Down)
            }
            Modo::Mantener => Self::enviar(out, accion, Estado::Tap),
            Modo::Toggle => {
                out.sonido(Sonido::Clic); // a switch sounds, on and off
                if self.toggles.remove(&c.id) {
                    Self::enviar(out, accion, Estado::Up);
                } else {
                    self.toggles.insert(c.id.clone());
                    Self::enviar(out, accion, Estado::Down);
                }
            }
            Modo::Doble => {
                let anterior = self.ultimo_tap.get(&c.id).copied().unwrap_or(0);
                if ahora_ms.saturating_sub(anterior) < 350 && anterior != 0 {
                    Self::enviar(out, accion, Estado::Tap);
                    self.ultimo_tap.remove(&c.id);
                } else {
                    self.ultimo_tap.insert(c.id.clone(), ahora_ms);
                }
            }
            Modo::Tap => Self::enviar(out, accion, Estado::Tap),
        }
    }

    pub fn mueve(&mut self, id: u64, p: [f32; 2], out: &mut impl SalidaControles) {
        let Some(t) = self.toques.get_mut(&id) else {
            return;
        };
        let (destino, ultimo) = (t.destino, t.ultimo);
        t.ultimo = p;
        match destino {
            Destino::Camara => out.mirar(p[0] - ultimo[0], p[1] - ultimo[1]),
            Destino::Control(i) => {
                let c = self.perfil.controles[i].clone();
                match c.tipo {
                    Tipo::Joystick => self.mover_joystick(id, &c, p, out),
                    // hit and look at once: with "slide" the finger that holds the button also turns the camera
                    Tipo::Boton if c.girar => out.mirar(p[0] - ultimo[0], p[1] - ultimo[1]),
                    Tipo::Radial => {
                        let r = c.radio(self.alto);
                        let n = c.sectores.len();
                        let Some(t) = self.toques.get_mut(&id) else {
                            return;
                        };
                        let d = [p[0] - t.centro[0], p[1] - t.centro[1]];
                        let nuevo = if n > 0 && d[0].hypot(d[1]) > r * 0.6 {
                            let ang = (d[1].atan2(d[0]).to_degrees() + 90.0).rem_euclid(360.0);
                            ((ang / (360.0 / n as f32)).round() as usize % n) as i32
                        } else {
                            -1
                        };
                        // back to the centre after having been on an option = CANCEL: releasing does nothing
                        let antes = t.sector;
                        t.sector = if nuevo >= 0 {
                            nuevo
                        } else if t.sector != -1 {
                            -2
                        } else {
                            -1
                        };
                        if t.sector != antes && t.sector >= 0 {
                            out.sonido(Sonido::RadialCambia);
                        }
                    }
                    _ => {}
                }
            }
        }
    }

    fn mover_joystick(
        &mut self,
        id: u64,
        c: &Control,
        p: [f32; 2],
        out: &mut impl SalidaControles,
    ) {
        let r = c.radio(self.alto);
        let Some(t) = self.toques.get_mut(&id) else {
            return;
        };
        let (dx, dy) = ((p[0] - t.centro[0]) / r, (p[1] - t.centro[1]) / r);
        let zm = c.zona_muerta;
        let analogico = out.analogico();
        let mut nuevo: Vec<&'static str> = Vec::with_capacity(5);
        if analogico {
            // Speed follows the thumb: nothing inside the dead zone, full at the edge (no jump when it is crossed).
            let d = dx.hypot(dy);
            let m = ((d - zm) / (1.0 - zm).max(0.05)).clamp(0.0, 1.0);
            // The game's move vector is x LEFT-positive, y forward-positive (like `touch::movement_value`): a thumb to the
            // right gives a negative x.
            let (sx, fy) = if d > 0.0 {
                (-dx / d * m, -dy / d * m)
            } else {
                (0.0, 0.0)
            };
            out.mover(sx, fy);
        }
        if dy < -zm && !analogico {
            nuevo.push("adelante");
        }
        if !analogico {
            if dy > zm {
                nuevo.push("atras");
            }
            if dx < -zm {
                nuevo.push("izq");
            }
            if dx > zm {
                nuevo.push("der");
            }
        }
        if c.correr && dx.hypot(dy) >= c.zona_correr && dy < -zm {
            nuevo.push("correr");
        }
        // Run without holding (always on): reach the mark, in a lane as wide as the joystick, and let go.
        t.bloquea = c.correr
            && (t.centro[1] - p[1]) >= c.altura_auto * r * 0.92
            && (p[0] - t.centro[0]).abs() <= r;
        for k in t.teclas.iter().filter(|k| !nuevo.contains(k)) {
            Self::enviar(out, k, Estado::Up);
        }
        for k in nuevo.iter().filter(|k| !t.teclas.contains(k)) {
            Self::enviar(out, k, Estado::Down);
        }
        t.teclas = nuevo;
    }

    pub fn arriba(&mut self, id: u64, p: [f32; 2], out: &mut impl SalidaControles) {
        let Some(t) = self.toques.remove(&id) else {
            return;
        };
        let Destino::Control(i) = t.destino else {
            // a touch on a free area of the inventory is a click on a slot: it spends a "one time" mode
            if self.contexto == Contexto::Inventario {
                self.casilla_tocada(out);
            }
            return;
        };
        let c = self.perfil.controles[i].clone();
        match c.tipo {
            Tipo::Boton | Tipo::Item => {
                if matches!(c.modo, Modo::Mantener | Modo::Tap)
                    && let Some(a) = Self::accion_de(&c)
                    && es_sostenida(&a)
                {
                    Self::enviar(out, &a, Estado::Up);
                }
            }
            Tipo::Joystick => {
                if out.analogico() {
                    out.mover(0.0, 0.0);
                }
                if t.bloquea {
                    // let go on the mark: keeps running forward until the next touch
                    for k in t
                        .teclas
                        .iter()
                        .filter(|k| **k != "adelante" && **k != "correr")
                    {
                        Self::enviar(out, k, Estado::Up);
                    }
                    for k in ["adelante", "correr"] {
                        if !t.teclas.contains(&k) {
                            Self::enviar(out, k, Estado::Down);
                        }
                    }
                    self.bloqueados.insert(c.id);
                } else {
                    for k in &t.teclas {
                        Self::enviar(out, k, Estado::Up);
                    }
                }
            }
            Tipo::Radial => {
                if t.sector >= 0 {
                    out.sonido(Sonido::RadialElige);
                }
                if let Some(s) = usize::try_from(t.sector)
                    .ok()
                    .and_then(|n| c.sectores.get(n))
                {
                    if let Some(perfil) = &s.perfil {
                        self.eventos.push(Evento::CambiarPerfil(perfil.clone()));
                    } else if let Some(a) = s.accion.as_deref() {
                        if let Some(texto) = mensaje(a) {
                            if !texto.is_empty() {
                                out.chat(texto);
                            }
                        } else if a == "equipar" {
                            if let Some(item) = &s.icono {
                                self.eventos.push(Evento::Equipar(item.clone()));
                            }
                        } else {
                            Self::enviar(out, a, Estado::Tap);
                        }
                    }
                }
            }
            Tipo::Deslizar => {
                let r = c.radio(self.alto);
                let (dx, dy) = (p[0] - t.inicio[0], p[1] - t.inicio[1]);
                let accion = if dx.hypot(dy) < r * 0.5 {
                    c.accion.clone()
                } else {
                    let dir = if dx.abs() > dy.abs() {
                        if dx > 0.0 { "der" } else { "izq" }
                    } else if dy > 0.0 {
                        "abajo"
                    } else {
                        "arriba"
                    };
                    c.dirs.get(dir).cloned()
                };
                if let Some(a) = accion {
                    Self::enviar(out, &a, Estado::Tap);
                }
            }
            Tipo::Camara | Tipo::Hotbar | Tipo::Modos => {}
        }
    }

    /// A touch on the inventory's free area is a click on a slot: it spends a "one time" mode.
    pub fn casilla_tocada(&mut self, out: &mut impl SalidaControles) {
        let Some(m) = MODOS_INV.iter().find(|m| m.0 == self.modo_inv && m.2) else {
            return;
        };
        match m.0 {
            "tirar" => Self::enviar(out, "soltar", Estado::Tap),
            "tirarpila" => {
                out.tecla(CTRL, Estado::Down);
                Self::enviar(out, "soltar", Estado::Tap);
                out.tecla(CTRL, Estado::Up);
            }
            "mano2" => Self::enviar(out, "tecla:f", Estado::Tap),
            "iguales" => Self::enviar(out, "atacar", Estado::Tap), // the touch was the first click of the double click
            _ => {}
        }
        out.nota(&format!("inventario: {} (una vez) hecho", m.1));
        self.elegir_modo("tomar", out);
    }

    /// "Rápido" holds Shift (a touch = Shift + click); tapping the same "one time" mode again cancels it.
    pub fn elegir_modo(&mut self, id: &str, out: &mut impl SalidaControles) {
        let una_vez = MODOS_INV.iter().any(|m| m.0 == id && m.2);
        let id = if self.modo_inv == id && una_vez {
            "tomar"
        } else {
            id
        };
        if self.modo_inv == id {
            return;
        }
        if self.modo_inv == "rapido" {
            out.tecla(SHIFT, Estado::Up);
        }
        if id == "rapido" {
            out.tecla(SHIFT, Estado::Down);
        }
        self.modo_inv = id.to_owned();
        out.sonido(Sonido::Clic);
        out.nota(&format!("inventario: tocar = {id}"));
    }

    /// Releases everything at once: fingers, toggles, the locked run and Shift of the fast mode. An open wheel is cancelled.
    /// Called on opening the inventory, changing profile or screen, and going to the background.
    pub fn cancelar_todo(&mut self, out: &mut impl SalidaControles) {
        let ids: Vec<u64> = self.toques.keys().copied().collect();
        for id in ids {
            if let Some(t) = self.toques.get_mut(&id) {
                t.sector = -1;
                t.bloquea = false;
            }
            let ultimo = self.toques.get(&id).map_or([0.0; 2], |t| t.ultimo);
            self.arriba(id, ultimo, out);
        }
        for id in std::mem::take(&mut self.toggles) {
            if let Some(c) = self.perfil.controles.iter().find(|c| c.id == id)
                && let Some(a) = c.accion.as_deref()
            {
                Self::enviar(out, a, Estado::Up);
            }
        }
        if !self.bloqueados.is_empty() {
            Self::enviar(out, "correr", Estado::Up);
            Self::enviar(out, "adelante", Estado::Up);
            self.bloqueados.clear();
        }
        if self.modo_inv == "rapido" {
            out.tecla(SHIFT, Estado::Up);
        }
        self.modo_inv = "tomar".into();
    }

    /// A "one time" inventory mode waits for a slot.
    pub fn modo_una_vez(&self) -> bool {
        MODOS_INV.iter().any(|m| m.0 == self.modo_inv && m.2)
    }
    /// Whether the control under `p` lets the finger turn the camera as well (the button's "allow camera rotation").
    pub fn permite_rotacion(&self, p: [f32; 2]) -> bool {
        match self.hit(p) {
            Destino::Control(i) => self.perfil.controles[i].girar,
            Destino::Camara => false,
        }
    }
    /// Whether a touch at `p` lands on a control of the current context (otherwise it is the free area).
    pub fn golpea(&self, p: [f32; 2]) -> bool {
        matches!(self.hit(p), Destino::Control(_))
    }
    /// For drawing: where the finger that holds this control is now (joystick knob, wheel), if any.
    pub fn dedo_en(&self, id: &str) -> Option<[f32; 2]> {
        self.toques.values().find_map(|t| match t.destino {
            Destino::Control(i) if self.perfil.controles[i].id == id => Some(t.ultimo),
            _ => None,
        })
    }
    /// For drawing: the joystick's centre (it follows the finger when floating).
    pub fn centro_de(&self, id: &str) -> Option<[f32; 2]> {
        self.toques.values().find_map(|t| match t.destino {
            Destino::Control(i) if self.perfil.controles[i].id == id => Some(t.centro),
            _ => None,
        })
    }
    /// For drawing: the control looks pressed (a finger on it, a toggle on, or a locked run).
    pub fn pulsado(&self, id: &str) -> bool {
        self.toggles.contains(id) || self.bloqueados.contains(id) || self.dedo_en(id).is_some()
    }
    /// Whether any finger or key is held by the engine (the adapter skips `cancelar_todo` when nothing is).
    pub fn ocupado(&self) -> bool {
        !self.toques.is_empty()
            || !self.toggles.is_empty()
            || !self.bloqueados.is_empty()
            || self.modo_inv == "rapido"
    }

    /// For drawing: the wheel option chosen by a finger now (-1 centre, -2 cancel), if one is open.
    pub fn sector_abierto(&self, id: &str) -> Option<i32> {
        self.toques.values().find_map(|t| match t.destino {
            Destino::Control(i) if self.perfil.controles[i].id == id => Some(t.sector),
            _ => None,
        })
    }
}

fn contiene(r: [f32; 4], p: [f32; 2]) -> bool {
    p[0] >= r[0] && p[0] <= r[0] + r[2] && p[1] >= r[1] && p[1] <= r[1] + r[3]
}

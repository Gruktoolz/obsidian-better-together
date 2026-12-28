// Copyright (c) 2026 Ludovic Marie and the Horizon contributors, under the same MIT license as Horizon (LICENSE at the repository root).

//! Controles táctiles: cada dedo recibe un papel al posarse y lo conserva hasta alzarse.
pub mod aim;
pub mod layout;

use obsidian_client_input::gamepad::{Button, PadState};
use std::collections::BTreeMap;
use std::time::{Duration, Instant};

pub use layout::{Control, Mode, Placement, Settings};

pub const HOLD_DELAY: Duration = Duration::from_millis(350);
pub const DOUBLE_TAP: Duration = Duration::from_millis(300);
pub const MARKER_TIME: Duration = Duration::from_millis(180);
pub const DRAG_SLOP: f32 = 0.018;
/// Nombre de la acción de intercambio de manos para `key_events`.
pub const SWAP_HANDS: &str = "action:key.swapOffhand";

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Role {
    Move([f32; 2]),
    Look {
        start: [f32; 2],
        since: Instant,
        dragged: bool,
        held_use: bool,
        committed: bool,
    },
    Ignore,
    Shield,
    Button(Button),
}

#[derive(Default)]
pub struct TouchControls {
    pub settings: Settings,
    pub force_crosshair: bool,
    pub projectile_crosshair: bool,
    pub shield_available: bool,
    pub auxiliary_only: bool,
    pub context_use: bool,
    pub vertical_movement: bool,
    pub swimming: bool,
    pub mounted: bool,
    pub hold_uses_item: bool,
    pub aim: Option<[f32; 2]>,
    pub holding: bool,
    pub holding_use: bool,
    pub clicked: bool,
    pub chat_requested: bool,
    pub settings_requested: bool,
    pub debug_requested: bool,
    pub perspective_requested: bool,
    pub fingers: BTreeMap<u64, (Role, [f32; 2])>,
    pub pending: PadState,
    key_events: Vec<(String, bool)>,
    pub tap_aim: Option<[f32; 2]>,
    pub pending_tap: Option<bool>,
    pub last_marker: Option<([f32; 2], Instant)>,
    pub last_sneak_tap: Option<Instant>,
    pub sprint_latched: bool,
    pub aspect: f32,
}

impl TouchControls {
    fn aspect(&self) -> f32 {
        if self.aspect > 0.0 {
            self.aspect
        } else {
            16.0 / 9.0
        }
    }

    pub fn viewport(&mut self, width: u32, height: u32) {
        self.aspect = width as f32 / height.max(1) as f32;
    }

    pub fn crosshair(&self) -> bool {
        self.force_crosshair || self.settings.crosshair()
    }

    /// Visibilidad final: ajustes + estado del juego (superposición, escudo, uso contextual).
    pub fn visible(&self, c: Control) -> bool {
        if self.auxiliary_only {
            return c.auxiliary();
        }
        let vis = |c: Control| self.settings.button_visibility[c.index()];
        match c {
            Control::Shield
                if !self.shield_available
                    || (self.force_crosshair
                        && vis(c) == layout::FOLLOW_SCHEME
                        && vis(Control::Use) == layout::FOLLOW_SCHEME) =>
            {
                false
            }
            Control::Attack | Control::Use
                if self.force_crosshair && vis(c) == layout::FOLLOW_SCHEME =>
            {
                true
            }
            Control::Use
                if vis(c) != layout::HIDDEN
                    && self.settings.contextual_interact
                    && (self.context_use
                        || self
                            .fingers
                            .values()
                            .any(|(r, _)| *r == Role::Button(Button::LeftTrigger))) =>
            {
                true
            }
            _ => self.settings.visible(c),
        }
    }

    fn move_active(&self) -> bool {
        self.fingers
            .values()
            .any(|(r, _)| matches!(r, Role::Move(_)))
    }

    /// ¿`point` cae en la franja dinámica y puede tomar Move? (solo sin otro dedo Move)
    fn in_strip(&self, point: [f32; 2]) -> bool {
        !self.move_active()
            && self
                .settings
                .dynamic_area(self.aspect())
                .is_some_and(|a| layout::contains(a, point))
    }

    /// Control visible bajo `point`, el último dibujado primero; `None` = mundo.
    pub fn control_at(&self, point: [f32; 2]) -> Option<Control> {
        let aspect = self.aspect();
        if let Some(c) = Control::ALL.iter().rev().copied().find(|&c| {
            c != Control::Move
                && self.visible(c)
                && layout::contains(self.settings.rect(c, aspect), point)
        }) {
            return Some(c);
        }
        let home = layout::contains(self.settings.rect(Control::Move, aspect), point);
        (self.visible(Control::Move) && (home || self.in_strip(point))).then_some(Control::Move)
    }

    pub fn owns_pointer(&self, id: u64) -> bool {
        self.fingers.contains_key(&id)
    }

    /// Cede el dedo a otra cosa (un menú) hasta que se alce.
    pub fn ignore(&mut self, id: u64) {
        self.fingers.insert(id, (Role::Ignore, [0.0; 2]));
    }

    pub fn tap(&mut self, button: Button) {
        self.clicked = true;
        self.queue_press(button);
    }

    /// Anota la pulsación para el próximo sondeo; los gatillos son ejes, no botones.
    fn queue_press(&mut self, b: Button) {
        let trigger = match b {
            Button::LeftTrigger => Some(0),
            Button::RightTrigger => Some(1),
            _ => None,
        };
        match trigger {
            Some(i) => self.pending.triggers[i] = 1.0,
            None => self.pending.set(b, true),
        }
    }

    pub fn shield_held(&self) -> bool {
        self.settings.shield_button
            && self.shield_available
            && self.fingers.values().any(|(r, _)| *r == Role::Shield)
    }

    /// Marcador táctil: bajo el dedo de mirar (solo sin mira), o un instante donde cayó un toque.
    pub fn pointer(&self) -> Option<[f32; 2]> {
        if self.crosshair() {
            return None;
        }
        let look = self
            .fingers
            .values()
            .find_map(|(r, p)| matches!(r, Role::Look { .. }).then_some(*p));
        look.or_else(|| {
            self.last_marker
                .filter(|(_, t)| t.elapsed() < MARKER_TIME)
                .map(|(p, _)| p)
        })
    }

    pub fn aim_at(&self, point: [f32; 2]) -> [f32; 2] {
        if self.crosshair() || self.projectile_crosshair {
            [0.5, 0.5]
        } else {
            point
        }
    }

    pub fn take_tap(&mut self) -> Option<bool> {
        self.pending_tap.take()
    }

    pub fn key_events(&mut self) -> Vec<(String, bool)> {
        std::mem::take(&mut self.key_events)
    }

    fn world_gestures(&self) -> bool {
        !self.crosshair() || self.settings.crosshair_gestures
    }
}

/// Botón del mando de cada control; Move y los de solicitud no tienen.
fn button_for(c: Control) -> Option<Button> {
    Some(match c {
        Control::Sprint => Button::LeftStick,
        Control::Jump => Button::South,
        Control::Sneak => Button::RightStick,
        Control::Attack => Button::RightTrigger,
        Control::Use => Button::LeftTrigger,
        Control::Pause => Button::Start,
        Control::Inventory => Button::North,
        _ => return None,
    })
}

impl TouchControls {
    /// Un dedo cambia. Devuelve el giro de cámara en fracciones de superficie.
    pub fn update(&mut self, id: u64, point: [f32; 2], started: bool, ended: bool) -> [f32; 2] {
        if ended {
            self.lift(id);
        } else if started {
            self.land(id, point);
        } else {
            return self.drag(id, point);
        }
        [0.0; 2]
    }

    fn lift(&mut self, id: u64) {
        let Some((role, _)) = self.fingers.remove(&id) else {
            return;
        };
        let Role::Look {
            start,
            since,
            dragged,
            held_use,
            ..
        } = role
        else {
            return;
        };
        let short_tap = !dragged && since.elapsed() < HOLD_DELAY;
        if !(short_tap && self.world_gestures()) {
            return;
        }
        self.pending_tap = Some(held_use);
        self.last_marker = Some((start, Instant::now()));
        self.tap_aim = Some(self.aim_at(start));
    }

    fn land(&mut self, id: u64, point: [f32; 2]) {
        let role = self.role_at_landing(point);
        match role {
            Role::Button(b) => {
                self.clicked = true;
                self.queue_press(b);
            }
            Role::Shield => {
                self.clicked = true;
                self.pending.triggers[0] = 1.0;
            }
            _ => {}
        }
        self.fingers.insert(id, (role, point));
    }

    /// Papel que toma un dedo recién posado; aquí también se anotan los efectos de pulsar cada control.
    fn role_at_landing(&mut self, point: [f32; 2]) -> Role {
        let now = Instant::now();
        let Some(control) = self.control_at(point) else {
            return Role::Look {
                start: point,
                since: now,
                dragged: false,
                held_use: self.hold_uses_item,
                committed: false,
            };
        };
        match control {
            Control::Move if self.move_active() => Role::Ignore,
            Control::Move => Role::Move(self.stick_anchor(point)),
            Control::Shield => Role::Shield,
            Control::Offhand => {
                self.clicked = true;
                for down in [true, false] {
                    self.key_events.push((SWAP_HANDS.to_owned(), down));
                }
                Role::Ignore
            }
            Control::Chat => self.raise(|s| s.chat_requested = true),
            Control::Settings => self.raise(|s| s.settings_requested = true),
            Control::Debug => self.raise(|s| s.debug_requested = true),
            Control::Perspective => self.raise(|s| s.perspective_requested = true),
            Control::Sneak if self.sneak_is_double_tap_key() => self.sneak_tap(now),
            Control::Sprint if self.settings.sprint_toggle => {
                self.sprint_latched = !self.sprint_latched;
                Role::Ignore
            }
            other => {
                if other == Control::Sprint {
                    self.sprint_latched = false;
                }
                button_for(other).map_or(Role::Ignore, Role::Button)
            }
        }
    }

    /// En la franja dinámica el ancla es el punto de aterrizaje; en el joystick fijo, su centro.
    fn stick_anchor(&self, point: [f32; 2]) -> [f32; 2] {
        if self.in_strip(point) {
            point
        } else {
            self.settings.fit(Control::Move, self.aspect()).center
        }
    }

    /// Con cruceta y sin nada que sumergir, montar ni volar, Sneak necesita doble toque para agacharse.
    fn sneak_is_double_tap_key(&self) -> bool {
        self.settings.mode == Mode::Dpad
            && !(self.vertical_movement || self.swimming || self.mounted)
    }

    fn sneak_tap(&mut self, now: Instant) -> Role {
        match self.last_sneak_tap.take() {
            Some(prev) if prev.elapsed() < DOUBLE_TAP => Role::Button(Button::RightStick),
            _ => {
                self.last_sneak_tap = Some(now);
                Role::Ignore
            }
        }
    }

    /// Un control de solicitud: levanta su bandera y el dedo no hace nada más.
    fn raise(&mut self, set_flag: impl FnOnce(&mut Self)) -> Role {
        set_flag(self);
        self.clicked = true;
        Role::Ignore
    }

    fn drag(&mut self, id: u64, point: [f32; 2]) -> [f32; 2] {
        let aspect = self.aspect();
        let look_button = self.crosshair() && self.settings.attack_button_look;
        let Some((role, prev)) = self.fingers.get_mut(&id) else {
            return [0.0; 2];
        };
        let delta = [point[0] - prev[0], point[1] - prev[1]];
        *prev = point;
        match role {
            Role::Look {
                start,
                since,
                dragged,
                committed,
                ..
            } => {
                if !*dragged && since.elapsed() >= HOLD_DELAY {
                    *committed = true;
                }
                if ((point[0] - start[0]) * aspect).hypot(point[1] - start[1]) > DRAG_SLOP {
                    *dragged = true;
                }
                if *dragged { delta } else { [0.0; 2] }
            }
            Role::Button(Button::RightTrigger) if look_button => delta,
            _ => [0.0; 2],
        }
    }

    /// Vector del joystick (arriba = +y) desde su ancla, en radios del joystick ya escalado.
    fn stick(&self, anchor: [f32; 2], at: [f32; 2]) -> [f32; 2] {
        let aspect = self.aspect();
        let radius = self.settings.fit(Control::Move, aspect).size / 2.0;
        [
            (at[0] - anchor[0]) * aspect / radius,
            (anchor[1] - at[1]) / radius,
        ]
    }

    fn state(&self) -> PadState {
        let mut s = PadState::default();
        if self.settings.sprint_toggle && self.settings.sprint_button && self.sprint_latched {
            s.set(Button::LeftStick, true);
        }
        for (role, at) in self.fingers.values() {
            match *role {
                Role::Move(anchor) => {
                    let mut v = self.stick(anchor, *at);
                    if self.settings.mode == Mode::Dpad {
                        v = v.map(|a| if a.abs() < 1.0 / 3.0 { 0.0 } else { a.signum() });
                    } else if v[1] > 1.0 && self.settings.sprint_with_joystick {
                        s.set(Button::LeftStick, true); // antes de normalizar
                    }
                    let len = v[0].hypot(v[1]).max(1.0);
                    s.left = [v[0] / len, v[1] / len];
                }
                Role::Button(Button::LeftTrigger) | Role::Shield => s.triggers[0] = 1.0,
                Role::Button(Button::RightTrigger) => s.triggers[1] = 1.0,
                Role::Button(b) => s.set(b, true),
                Role::Look { .. } | Role::Ignore => {}
            }
        }
        s
    }

    /// Estado del mando de este tick; las pulsaciones ya alzadas sobreviven un sondeo.
    pub fn poll_state(&mut self) -> PadState {
        let mut state = self.state().merge(&std::mem::take(&mut self.pending));
        self.aim = self.tap_aim.take();
        self.holding = false;
        self.holding_use = false;
        if !self.world_gestures() {
            return state;
        }
        let mut hold = None;
        for (role, at) in self.fingers.values_mut() {
            if let Role::Look {
                since,
                dragged,
                committed,
                held_use,
                ..
            } = role
            {
                if !*dragged && since.elapsed() >= HOLD_DELAY {
                    *committed = true;
                }
                if !*dragged || *committed {
                    hold = Some((*at, *committed, *held_use));
                    if *committed {
                        break;
                    }
                }
            }
        }
        if let Some((at, committed, held_use)) = hold {
            self.aim = Some(self.aim_at(at));
            if committed {
                self.holding = true;
                self.holding_use = held_use;
                state.triggers[!held_use as usize] = 1.0;
            }
        }
        state
    }

    /// Una pulsación firme pasa a ser «usar» aunque el objeto haya cambiado (última manzana).
    pub fn latch_use(&mut self) {
        for (role, _) in self.fingers.values_mut() {
            if let Role::Look {
                held_use,
                committed: true,
                ..
            } = role
            {
                *held_use = true;
                self.holding_use = true;
            }
        }
    }

    pub fn clear(&mut self) {
        self.fingers.clear();
        self.aim = None;
        self.holding = false;
        self.holding_use = false;
        self.last_marker = None;
        self.pending = PadState::default();
        self.key_events.clear();
        self.sprint_latched = false;
        self.last_sneak_tap = None;
        self.tap_aim = None;
        self.pending_tap = None;
        self.clicked = false;
        self.chat_requested = false;
        self.settings_requested = false;
        self.debug_requested = false;
        self.perspective_requested = false;
    }
}

#[cfg(test)]
mod tests;

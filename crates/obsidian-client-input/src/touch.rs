//! Finger ownership and analog movement. Coordinates are GUI pixels, shared
//! by hit testing and painting; a finger keeps its role until it ends.
use std::{
    collections::BTreeMap,
    time::{Duration, Instant},
};
pub mod chat_layout;
pub mod keyboard;
pub mod layout;
use winit::{
    event::{ElementState, MouseButton, Touch, TouchPhase, WindowEvent},
    keyboard::KeyCode,
};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Binding {
    Key(KeyCode),
    Mouse(MouseButton),
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Action {
    Button(Binding, bool),
    Look([f32; 2]),
    /// The finger that turned the camera lifted (the free camera's swipe inertia).
    LookReleased,
    /// A finger came down on the camera area: a camera still gliding stops at once.
    LookGrabbed,
    Tap([f32; 2]),
}

/// Vertical actions use the original Bedrock context glyphs while keeping the
/// same Jump/Shift bindings consumed by Java-compatible physics.
pub fn vertical_control_sprites(
    flying: bool,
    water: bool,
    pressed: bool,
) -> (&'static str, &'static str) {
    match (flying, water, pressed) {
        (true, _, false) => ("flyingascend", "flyingdescend"),
        (true, _, true) => ("flyingascend_pressed", "flyingdescend_pressed"),
        (false, true, false) => ("waterascend", "waterdescend"),
        (false, true, true) => ("waterascend_pressed", "waterdescend_pressed"),
        (_, _, false) => ("jump", "sneak"),
        (_, _, true) => ("jump_pressed", "sneak_pressed"),
    }
}

#[derive(Clone, Debug)]
pub struct Button {
    pub rect: [f32; 4],
    pub label: &'static str,
    pub id: String,
    pub binding: Binding,
    pub bindings: Vec<Binding>,
    pub toggle: bool,
    pub sprite: Option<String>,
    pub fallback_glyph: Option<String>,
}

/// Normalized defaults shared by the saved layout and the fallback hitboxes.
pub(super) fn default_button_center(id: &str) -> [f32; 2] {
    match id {
        "MOVE" => [0.119827375, 0.74326426],
        "RUN" => [0.119827375, 0.48],
        "HIT" => [0.81, 0.68],
        "USE" => [0.91, 0.60],
        "JUMP" => [0.91, 0.80],
        "DUCK" => [0.79, 0.86],
        "PERSPECTIVE" => [0.06, 0.08],
        "CHAT" => [0.90, 0.08],
        "SHOULDER" => [0.91, 0.24],
        "MENU" => [0.96, 0.08],
        _ => [0.5, 0.5],
    }
}
impl Button {
    fn contains(&self, p: [f32; 2]) -> bool {
        let [x, y, w, h] = self.rect;
        p[0] >= x && p[0] < x + w && p[1] >= y && p[1] < y + h
    }
}

/// The reference image is 1280x575; scale geometry from its usable height.
pub fn unit(height: f32) -> f32 {
    height * 78.0 / 575.0
}
pub fn stick_center(height: f32) -> [f32; 2] {
    stick_center_with_safe_bottom(height, 0.0)
}
pub fn stick_center_with_safe_bottom(height: f32, safe_bottom: f32) -> [f32; 2] {
    stick_center_with_safe_area(height, [0.0, 0.0, 0.0, safe_bottom])
}
pub fn stick_center_with_safe_area(height: f32, safe: [f32; 4]) -> [f32; 2] {
    let s = (height - safe[1] - safe[3]).max(1.0) / 575.0;
    [safe[0] + 192.0 * s, safe[1] + 318.0 * s]
}
pub fn stick_radius(height: f32) -> f32 {
    height * 96.0 / 575.0
}
/// All ten cells, including the inventory button, share the rendered geometry.
pub fn hotbar_rect(width: f32, height: f32, safe: [f32; 4]) -> [f32; 4] {
    let s = ((height - safe[1] - safe[3]).max(1.0) / 575.0)
        .min((width - safe[0] - safe[2]).max(1.0) / 500.0);
    let slot = 47.6 * s;
    [
        (safe[0] + width - safe[2] - slot * 10.0) / 2.0,
        height - safe[3] - 54.0 * s,
        slot,
        50.0 * s,
    ]
}
pub fn buttons(width: f32, height: f32) -> Vec<Button> {
    buttons_with_safe_area(width, height, [0.0; 4])
}
/// Reference positions are anchored to the safe area, never to phone pixels.
pub fn buttons_with_safe_area(width: f32, height: f32, safe: [f32; 4]) -> Vec<Button> {
    let [left, top, right, bottom] = safe.map(|v| v.max(0.0));
    let s = ((height - top - bottom).max(1.0) / 575.0).min((width - left - right).max(1.0) / 800.0);
    let usable = [
        (width - left - right).max(1.0),
        (height - top - bottom).max(1.0),
    ];
    let mut out = Vec::new();
    let hud_size = 78.0 * 0.75;
    let rect_at = |id: &str, size: f32| {
        let [cx, cy] = default_button_center(id);
        let size = size * s;
        [
            left + cx * usable[0] - size / 2.0,
            top + cy * usable[1] - size / 2.0,
            size,
            size,
        ]
    };
    for (label, binding) in [
        ("MENU", Binding::Key(KeyCode::Escape)),
        ("PERSPECTIVE", Binding::Key(KeyCode::F5)),
        ("CHAT", Binding::Key(KeyCode::KeyT)),
        ("JUMP", Binding::Key(KeyCode::Space)),
        ("HIT", Binding::Mouse(MouseButton::Left)),
        ("USE", Binding::Mouse(MouseButton::Right)),
        ("RUN", Binding::Key(KeyCode::ControlLeft)),
        ("DUCK", Binding::Key(KeyCode::ShiftLeft)),
        ("SHOULDER", Binding::Key(KeyCode::F6)),
    ] {
        let size = if matches!(label, "MENU" | "PERSPECTIVE" | "CHAT" | "SHOULDER") {
            hud_size
        } else {
            78.0
        };
        let rect = rect_at(label, size);
        out.push(Button {
            rect,
            label,
            id: label.to_owned(),
            binding,
            bindings: vec![binding],
            toggle: false,
            sprite: None,
            fallback_glyph: (label == "SHOULDER").then(|| "<>".to_owned()),
        });
    }
    let [x, y, slot, h] = hotbar_rect(width, height, safe);
    for (i, key) in [
        KeyCode::Digit1,
        KeyCode::Digit2,
        KeyCode::Digit3,
        KeyCode::Digit4,
        KeyCode::Digit5,
        KeyCode::Digit6,
        KeyCode::Digit7,
        KeyCode::Digit8,
        KeyCode::Digit9,
    ]
    .into_iter()
    .enumerate()
    {
        out.push(Button {
            rect: [x + i as f32 * slot, y, slot, h],
            label: "",
            id: format!("HOTBAR_{}", i + 1),
            binding: Binding::Key(key),
            bindings: vec![Binding::Key(key)],
            toggle: false,
            sprite: None,
            fallback_glyph: None,
        });
    }
    out.push(Button {
        rect: [x + 9.0 * slot, y, slot, h],
        label: "INV",
        id: "INV".into(),
        binding: Binding::Key(KeyCode::KeyE),
        bindings: vec![Binding::Key(KeyCode::KeyE)],
        toggle: false,
        sprite: None,
        fallback_glyph: None,
    });
    out
}

#[derive(Clone)]
enum Finger {
    Move {
        origin: [f32; 2],
        visual_origin: [f32; 2],
        value: [f32; 2],
    },
    Look {
        last: [f32; 2],
        travel: f32,
        velocity: SwipeVelocity,
        start: [f32; 2],
        since: Instant,
        dragged: bool,
        held: Option<MouseButton>,
    },
    Button {
        bindings: Vec<Binding>,
        last: [f32; 2],
        camera_on_drag: bool,
        travel: f32,
        velocity: SwipeVelocity,
        custom_id: Option<String>,
    },
    /// obsidian:hook entrada-tactil - a finger down while the camera finger is busy: it waits and takes
    /// over the camera the moment that one lifts (two thumbs aiming and shooting).
    Spare { last: [f32; 2] },
}

/// Velocity is measured when native touch samples reach the engine. A small
/// sample window handles events delivered in a batch without dividing by a
/// near-zero interval. Camera deltas are always applied immediately.
#[derive(Clone)]
struct SwipeVelocity {
    at: Instant,
    distance: f32,
    speed: f32,
}
impl Default for SwipeVelocity {
    fn default() -> Self {
        Self {
            at: Instant::now(),
            distance: 0.0,
            speed: 0.0,
        }
    }
}
impl SwipeVelocity {
    fn observe(&mut self, delta: [f32; 2], size: [f32; 2], now: Instant) -> f32 {
        let elapsed = now.saturating_duration_since(self.at);
        if elapsed > Duration::from_millis(100) {
            self.at = now;
            self.distance = 0.0;
            self.speed = 0.0;
            return 0.0;
        }
        self.distance += delta[0].hypot(delta[1]) / size[0].min(size[1]).max(1.0);
        if elapsed >= Duration::from_millis(8) {
            self.speed = self.distance / elapsed.as_secs_f32();
            self.distance = 0.0;
            self.at = now;
        }
        self.speed
    }
}
fn speed_gain(speed: f32, strength: f32) -> f32 {
    let strength = if strength.is_finite() {
        strength.clamp(0.0, 1.0)
    } else {
        0.0
    };
    let t = ((speed - 0.25) / 1.75).clamp(0.0, 1.0);
    1.0 + strength * t * t * (3.0 - 2.0 * t)
}
fn camera_look(
    delta: [f32; 2],
    travel: &mut f32,
    velocity: &mut SwipeVelocity,
    size: [f32; 2],
    strength: f32,
    mode: layout::RotationMode,
    precision: bool,
) -> [f32; 2] {
    let speed = (precision || mode == layout::RotationMode::Speed)
        .then(|| velocity.observe(delta, size, Instant::now()));
    let out = match mode {
        layout::RotationMode::Fixed => delta,
        layout::RotationMode::Distance => accelerated_look(delta, travel, size, strength),
        layout::RotationMode::Speed => {
            let gain = speed_gain(speed.unwrap_or(0.0), strength);
            delta.map(|v| v * gain)
        }
    };
    match speed.filter(|_| precision) {
        Some(speed) => {
            let gain = precision_gain(speed);
            out.map(|v| v * gain)
        }
        None => out,
    }
}

/// Fine aim: a slow finger (under about a third of the screen a second) turns the camera down
/// to 65% as far; a swipe keeps all of it.
fn precision_gain(speed: f32) -> f32 {
    let t = (speed / 0.3).clamp(0.0, 1.0);
    0.65 + 0.35 * t * t * (3.0 - 2.0 * t)
}

/// Integrating the gain along the swipe makes the result independent of
/// event batching and frame rate. Each finger owns its own normalized travel;
/// lifting/cancelling drops it. No filtering or delayed camera motion.
fn accelerated_look(delta: [f32; 2], travel: &mut f32, size: [f32; 2], strength: f32) -> [f32; 2] {
    const RAMP: f32 = 0.25;
    let distance = delta[0].hypot(delta[1]) / size[0].min(size[1]).max(1.0);
    if distance <= f32::EPSILON {
        return delta;
    }
    let strength = if strength.is_finite() {
        strength.clamp(0.0, 1.0)
    } else {
        0.0
    };
    let start = *travel;
    let end = start + distance;
    let integral = |s: f32| {
        if s < RAMP {
            s * s / (2.0 * RAMP)
        } else {
            s - RAMP / 2.0
        }
    };
    let gain = 1.0 + strength * ((integral(end) - integral(start)) / distance).clamp(0.0, 1.0);
    *travel = end.min(RAMP);
    delta.map(|v| v * gain)
}

fn movement_value(origin: [f32; 2], p: [f32; 2], radius: f32) -> [f32; 2] {
    let delta = [(origin[0] - p[0]) / radius, (origin[1] - p[1]) / radius];
    let length = delta[0].hypot(delta[1]);
    if length == 0.0 {
        return [0.0; 2];
    }
    // Keep the physical stick travel linear here; the shared gamepad deadzone
    // is applied once in pad_move(), so touch does not get a doubled deadzone.
    let magnitude = length.clamp(0.0, 1.0);
    [delta[0] / length * magnitude, delta[1] / length * magnitude]
}

#[derive(Default)]
pub struct Controls {
    pub layout: layout::Settings,
    pub editor: Option<layout::Editor>,
    pub aim: Option<[f32; 2]>,
    aim_owner: Option<u64>,
    viewport: [f32; 2],
    last_contact: Option<([f32; 2], Instant)>,
    fingers: BTreeMap<u64, Finger>,
    toggled_custom: std::collections::BTreeSet<String>,
    pub auto_sprint: bool,
    /// The camera's shoulder-swap button shows (the free camera in its Button mode).
    pub shoulder_button: bool,
    /// Slow finger movement turns the camera less, for fine aim (gameplay option).
    pub precision: bool,
    /// Obsidian (controles-perfiles): only the free-area camera of this engine runs (look, tap, hold to break);
    /// the buttons and the joystick are the profile's (`perfiles/`), so no finger becomes one of the classic ones.
    pub camara_sola: bool,
    /// Obsidian: fingers that sit on a profile control with "allow camera rotation". Each one turns the camera on its own,
    /// apart from `fingers`, so it never takes (or loses) the one free-area camera finger: both can look at once.
    giros: BTreeMap<u64, ([f32; 2], f32, SwipeVelocity)>,
}
impl Controls {
    /// A finger on a control that allows camera rotation: the same look as the free-area camera (sensitivity, acceleration,
    /// fine aim), with state of its own. Returns the `Look` actions for this event.
    pub fn girar_dedo(
        &mut self,
        id: u64,
        phase: TouchPhase,
        p: [f32; 2],
        size: [f32; 2],
    ) -> Vec<Action> {
        if !p.into_iter().chain(size).all(f32::is_finite) || size[0] <= 0.0 || size[1] <= 0.0 {
            return Vec::new();
        }
        match phase {
            TouchPhase::Started => {
                self.giros.insert(id, (p, 0.0, SwipeVelocity::default()));
                Vec::new()
            }
            TouchPhase::Moved => match self.giros.get_mut(&id) {
                Some((last, travel, velocity)) => {
                    let delta = [p[0] - last[0], p[1] - last[1]];
                    *last = p;
                    vec![Action::Look(camera_look(
                        delta,
                        travel,
                        velocity,
                        size,
                        self.layout.camera_acceleration,
                        self.layout.camera_rotation_mode,
                        self.precision,
                    ))]
                }
                None => Vec::new(),
            },
            TouchPhase::Ended | TouchPhase::Cancelled => {
                self.giros.remove(&id);
                Vec::new()
            }
        }
    }

    pub fn load(home: &std::path::Path) -> Self {
        Self {
            layout: layout::Settings::load(&home.join(layout::FILE)),
            ..Self::default()
        }
    }
    pub fn empty() -> Self {
        Self {
            layout: layout::Settings {
                layouts: Default::default(),
                joystick_mode: Some(layout::JoystickMode::Fixed),
                ..Default::default()
            },
            ..Self::default()
        }
    }
    pub fn start_editor(&mut self) {
        self.editor = Some(layout::Editor::new(&self.layout));
        self.aim = None;
        self.aim_owner = None;
    }
    pub fn cancel_editor(&mut self) {
        if let Some(editor) = self.editor.take() {
            editor.cancel(&mut self.layout);
        }
    }
    pub fn editor_input(
        &mut self,
        id: u64,
        phase: TouchPhase,
        p: [f32; 2],
        size: [f32; 2],
        safe: [f32; 4],
    ) -> layout::EditResult {
        let Some(mut editor) = self.editor.take() else {
            return layout::EditResult::Continue;
        };
        let result = editor.input(&mut self.layout, id, phase, p, size, safe);
        if result == layout::EditResult::Cancel {
            editor.cancel(&mut self.layout);
        } else {
            self.layout.sync_action_layouts();
            self.editor = Some(editor);
        }
        result
    }
    pub fn tick_gestures(&mut self, use_item: bool) -> Vec<Action> {
        if !self.layout.scheme.tap() || self.editor.is_some() {
            return vec![];
        }
        for (&id, finger) in self.fingers.iter_mut() {
            if let Finger::Look {
                start,
                since,
                dragged,
                held,
                ..
            } = finger
                && !*dragged
                && held.is_none()
                && since.elapsed() >= Duration::from_millis(350)
            {
                let button = if use_item {
                    MouseButton::Right
                } else {
                    MouseButton::Left
                };
                *held = Some(button);
                self.aim = Some([
                    start[0] / self.viewport[0].max(1.0),
                    start[1] / self.viewport[1].max(1.0),
                ]);
                self.aim_owner = Some(id);
                return vec![Action::Button(Binding::Mouse(button), true)];
            }
        }
        vec![]
    }
    /// Whether a finger is holding `binding` now (module `entrada-tactil`: the gyroscope's modes).
    pub fn button_held(&self, binding: Binding) -> bool {
        self.held().contains(&binding)
    }
    fn held(&self) -> Vec<Binding> {
        let mut held = Vec::new();
        for finger in self.fingers.values() {
            if let Finger::Look {
                held: Some(button), ..
            } = finger
            {
                let binding = Binding::Mouse(*button);
                if !held.contains(&binding) {
                    held.push(binding);
                }
            }
            if let Finger::Button { bindings, .. } = finger {
                for binding in bindings {
                    if !held.contains(binding) {
                        held.push(*binding);
                    }
                }
            }
        }
        for id in &self.toggled_custom {
            if let Some(button) = self
                .layout
                .custom_buttons
                .iter()
                .find(|button| button.id == *id)
            {
                for binding in button.bindings() {
                    if !held.contains(&binding) {
                        held.push(binding);
                    }
                }
            }
        }
        // Key chords must be delivered in a useful order: modifier keys
        // first, then the primary key or mouse action. This makes a single
        // hybrid button such as Shift + right-click behave like a real chord.
        held.sort_by_key(|binding| match binding {
            Binding::Key(
                winit::keyboard::KeyCode::ShiftLeft
                | winit::keyboard::KeyCode::ShiftRight
                | winit::keyboard::KeyCode::ControlLeft
                | winit::keyboard::KeyCode::ControlRight
                | winit::keyboard::KeyCode::AltLeft
                | winit::keyboard::KeyCode::AltRight
                | winit::keyboard::KeyCode::SuperLeft
                | winit::keyboard::KeyCode::SuperRight,
            ) => 0,
            Binding::Key(_) => 1,
            Binding::Mouse(_) => 2,
        });
        held
    }
    pub fn pressed(&self, binding: Binding) -> bool {
        self.held().contains(&binding)
    }
    pub fn custom_button_pressed(&self, id: &str) -> bool {
        let mode = self
            .layout
            .custom_buttons
            .iter()
            .find(|button| button.id == id)
            .map(|button| button.mode);
        if mode == Some(layout::ActivationMode::Toggle) {
            return self.toggled_custom.contains(id);
        }
        self.fingers.values().any(|finger| {
                matches!(finger, Finger::Button { custom_id: Some(active), .. } if active == id)
            })
    }
    pub fn movement(&self) -> Option<[f32; 2]> {
        self.fingers.values().find_map(|finger| match finger {
            Finger::Move { value, .. } if *value != [0.0, 0.0] => Some(*value),
            _ => None,
        })
    }
    pub fn has_movement_finger(&self) -> bool {
        self.fingers
            .values()
            .any(|finger| matches!(finger, Finger::Move { .. }))
    }
    pub fn visual_movement(&self) -> [f32; 2] {
        self.movement().unwrap_or([0.0; 2])
    }
    pub fn interaction_feedback(&self) -> Option<([f32; 2], f32)> {
        if !self.layout.scheme.tap() {
            return None;
        }
        self.fingers
            .values()
            .find_map(|finger| match finger {
                Finger::Look {
                    start,
                    since,
                    dragged: false,
                    ..
                } => Some((*start, (since.elapsed().as_secs_f32() / 0.35).min(1.0))),
                _ => None,
            })
            .or_else(|| {
                self.last_contact
                    .filter(|(_, at)| at.elapsed() < Duration::from_millis(160))
                    .map(|(p, _)| (p, 1.0))
            })
    }

    pub fn movement_origin(&self) -> Option<[f32; 2]> {
        self.fingers.values().find_map(|finger| match finger {
            Finger::Move { visual_origin, .. } => Some(*visual_origin),
            _ => None,
        })
    }
    /// Clear every owned finger when focus, layout or screen changes.
    pub fn clear(&mut self) -> Vec<Action> {
        let out = self
            .held()
            .into_iter()
            .rev()
            .map(|b| Action::Button(b, false))
            .collect();
        self.fingers.clear();
        self.giros.clear();
        self.toggled_custom.clear();
        self.last_contact = None;
        self.aim = None;
        self.aim_owner = None;
        out
    }
    pub fn update(
        &mut self,
        id: u64,
        phase: TouchPhase,
        p: [f32; 2],
        size: [f32; 2],
    ) -> Vec<Action> {
        self.update_with_safe_area(id, phase, p, size, [0.0; 4])
    }

    pub fn update_with_safe_area(
        &mut self,
        id: u64,
        phase: TouchPhase,
        p: [f32; 2],
        size: [f32; 2],
        safe: [f32; 4],
    ) -> Vec<Action> {
        if !p.into_iter().chain(size).all(f32::is_finite) || size[0] <= 0.0 || size[1] <= 0.0 {
            return self.clear();
        }
        // Android ACTION_CANCEL cancels the complete multi-pointer gesture,
        // so release every held game action, not only the cancelled pointer.
        if phase == TouchPhase::Cancelled {
            return self.clear();
        }
        let old = self.held();
        let mut out = Vec::new();
        self.viewport = size;
        let movement = self.layout.movement_rect(size, safe);
        let radius = (movement[2] / 2.0).max(1.0);
        let move_center = [movement[0] + radius, movement[1] + movement[3] / 2.0];
        let floating = self.layout.effective_joystick_mode() == layout::JoystickMode::Floating;
        let usable_width = (size[0] - safe[0] - safe[2]).max(1.0);
        let usable_height = (size[1] - safe[1] - safe[3]).max(1.0);
        match phase {
            TouchPhase::Started => {
                let role = if let Some(b) = self
                    .layout
                    .buttons(size, safe)
                    .into_iter()
                    .filter(|b| !(b.label == "RUN" && self.auto_sprint))
                    .filter(|b| b.label != "SHOULDER" || self.shoulder_button)
                    // obsidian:hook controles-perfiles
                    .filter(|_| !self.camara_sola) // obsidian:hook controles-perfiles
                    .find(|b| b.contains(p))
                {
                    let custom_mode = self
                        .layout
                        .custom_buttons
                        .iter()
                        .find(|custom| custom.id == b.id)
                        .map(|custom| custom.mode);
                    if custom_mode == Some(layout::ActivationMode::Toggle) {
                        if !self.toggled_custom.insert(b.id.clone()) {
                            self.toggled_custom.remove(&b.id);
                        }
                    } else if custom_mode == Some(layout::ActivationMode::Tap) {
                        // A tap is a real down/up pulse at touch-down, routed
                        // through Action::Button to the same game key state as
                        // a physical keyboard. Do not release a key owned by
                        // another active finger.
                        let pulse: Vec<_> = b
                            .bindings
                            .iter()
                            .copied()
                            .filter(|binding| !old.contains(binding))
                            .collect();
                        for binding in &pulse {
                            out.push(Action::Button(*binding, true));
                        }
                        for binding in pulse.iter().rev() {
                            out.push(Action::Button(*binding, false));
                        }
                    }
                    Finger::Button {
                        bindings: if b.toggle || custom_mode == Some(layout::ActivationMode::Tap) {
                            Vec::new()
                        } else {
                            b.bindings.clone()
                        },
                        last: p,
                        camera_on_drag: self.layout.look_on_drag(&b.id),
                        travel: 0.0,
                        velocity: SwipeVelocity::default(),
                        custom_id: b.id.starts_with("CUSTOM_").then(|| b.id.clone()),
                    }
                // obsidian:hook controles-perfiles
                } else if !self.camara_sola // obsidian:hook controles-perfiles
                    && (layout::contains(movement, p)
                    || (floating
                        && p[0] <= safe[0] + usable_width * 0.44
                        && p[1] >= safe[1] + usable_height * 0.45))
                    && !self
                        .fingers
                        .values()
                        .any(|f| matches!(f, Finger::Move { .. }))
                {
                    let origin = if floating {
                        // Movement always uses the physical touch-down coordinate.
                        p
                    } else {
                        move_center
                    };
                    // Keep the drawn base exactly under the touch-down point.
                    // The viewport clips any part that lands beneath a screen edge.
                    let visual_origin = origin;
                    Finger::Move {
                        origin,
                        visual_origin,
                        value: [0.0; 2],
                    }
                } else if !self
                    .fingers
                    .values()
                    .any(|f| matches!(f, Finger::Look { .. }))
                {
                    self.aim = None;
                    self.aim_owner = None;
                    out.push(Action::LookGrabbed);
                    Finger::Look {
                        last: p,
                        travel: 0.0,
                        velocity: SwipeVelocity::default(),
                        start: p,
                        since: Instant::now(),
                        dragged: false,
                        held: None,
                    }
                } else {
                    Finger::Spare { last: p }
                };
                self.fingers.insert(id, role);
            }
            TouchPhase::Moved => match self.fingers.get_mut(&id) {
                Some(Finger::Move { origin, value, .. }) => {
                    *value = movement_value(*origin, p, radius);
                }
                Some(Finger::Button {
                    last,
                    camera_on_drag: true,
                    travel,
                    velocity,
                    ..
                }) => {
                    out.push(Action::Look(camera_look(
                        [p[0] - last[0], p[1] - last[1]],
                        travel,
                        velocity,
                        size,
                        self.layout.camera_acceleration,
                        self.layout.camera_rotation_mode,
                        self.precision,
                    )));
                    *last = p;
                }
                Some(Finger::Button { last, .. }) => *last = p,
                Some(Finger::Spare { last }) => *last = p,
                Some(Finger::Look {
                    last,
                    travel,
                    velocity,
                    start,
                    dragged,
                    held,
                    ..
                }) => {
                    let was_dragged = *dragged;
                    *dragged |= (p[0] - start[0]).hypot(p[1] - start[1]) > 7.0;
                    // obsidian:hook entrada-tactil - the first pixels of a drag are not lost: when the
                    // finger crosses the tap threshold the camera turns by everything it has travelled.
                    if *dragged && !was_dragged {
                        *last = *start;
                    }
                    if !self.layout.scheme.tap() || *dragged || held.is_some() {
                        out.push(Action::Look(camera_look(
                            [p[0] - last[0], p[1] - last[1]],
                            travel,
                            velocity,
                            size,
                            self.layout.camera_acceleration,
                            self.layout.camera_rotation_mode,
                            self.precision,
                        )));
                    }
                    *last = p;
                }
                _ => {}
            },
            TouchPhase::Ended => {
                if let Some(Finger::Look {
                    last,
                    dragged: false,
                    held: None,
                    ..
                }) = self.fingers.get(&id)
                    && self.layout.scheme.tap()
                {
                    self.last_contact = Some((*last, Instant::now()));
                    out.push(Action::Tap([last[0] / size[0], last[1] / size[1]]));
                }
                let removed = self.fingers.remove(&id);
                if let Some(Finger::Look { dragged: true, .. }) = removed {
                    out.push(Action::LookReleased);
                }
                // The camera finger lifted: a waiting finger takes the camera over without a tap.
                if matches!(removed, Some(Finger::Look { .. }))
                    && let Some(spare) = self
                        .fingers
                        .iter()
                        .find_map(|(id, f)| matches!(f, Finger::Spare { .. }).then_some(*id))
                    && let Some(Finger::Spare { last }) = self.fingers.remove(&spare)
                {
                    out.push(Action::LookGrabbed);
                    self.fingers.insert(
                        spare,
                        Finger::Look {
                            last,
                            travel: 0.0,
                            velocity: SwipeVelocity::default(),
                            start: last,
                            since: Instant::now(),
                            dragged: true,
                            held: None,
                        },
                    );
                }
                if self.aim_owner == Some(id) {
                    self.aim = None;
                    self.aim_owner = None;
                }
            }
            TouchPhase::Cancelled => unreachable!("cancelled gestures are cleared above"),
        }
        let held = self.held();
        out.extend(
            old.iter()
                .rev()
                .filter(|b| !held.contains(b))
                .map(|b| Action::Button(*b, false)),
        );
        out.extend(
            held.iter()
                .filter(|b| !old.contains(b))
                .map(|b| Action::Button(*b, true)),
        );
        out
    }
}

/// Menus receive one pointer; secondary fingers cannot release its drag.
/// A stationary short touch clicks on release, a drag presses at its original
/// point, and a stationary long touch sends a right click. Long drags remain
/// drags so sliders do not turn into hover gestures after a pause.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum DedicatedClick {
    Left,
    Right,
}

pub struct Pointer {
    pub finger: Option<u64>,
    pub start: [f64; 2],
    pub last: [f64; 2],
    pub started: Option<Instant>,
    pub dragging: bool,
    pub scrolling: bool,
    /// When true, relative touchpad-style cursor motion is active instead of direct touch.
    pub virtual_mouse: bool,
    /// Virtual cursor position in window physical coordinates.
    pub virtual_cursor: [f64; 2],
    /// Sensitivity multiplier for virtual mouse movement (1.0 default).
    pub sensitivity: f32,
    /// Fractional scroll generated by direct finger drags; independent from
    /// mouse-wheel sensitivity and discrete-wheel settings.
    touch_scroll_delta: f32,
    touch_scroll_step_remainder: f32,
    /// Viewport bounds [width, height] in window physical coordinates.
    pub viewport: [f64; 2],
    /// Long presses in menu pointer mode may synthesize RMB only on screens
    /// where a secondary click is useful. Gameplay's block-use actions are
    /// handled separately by the touch controls.
    pub right_click_enabled: bool,
    device_id: Option<winit::event::DeviceId>,
    right_click_started: bool,
    right_click_armed: bool,
    last_right_click: Option<Instant>,
}
impl Default for Pointer {
    fn default() -> Self {
        Self {
            finger: None,
            start: [0.0; 2],
            last: [0.0; 2],
            started: None,
            dragging: false,
            scrolling: false,
            virtual_mouse: false,
            virtual_cursor: [0.0; 2],
            sensitivity: 0.0,
            touch_scroll_delta: 0.0,
            touch_scroll_step_remainder: 0.0,
            viewport: [0.0; 2],
            right_click_enabled: true,
            device_id: None,
            right_click_started: false,
            right_click_armed: false,
            last_right_click: None,
        }
    }
}
impl Pointer {
    pub fn clear(&mut self) {
        self.finger = None;
        self.started = None;
        self.dragging = false;
        self.scrolling = false;
        self.right_click_started = false;
        self.right_click_armed = false;
        self.last_right_click = None;
        self.touch_scroll_delta = 0.0;
        self.touch_scroll_step_remainder = 0.0;
        self.device_id = None;
    }
    /// Consume smooth touch scrolling in UI units. The 0.25 factor is applied
    /// when touch movement is collected, not through mouse-wheel settings.
    pub fn take_touch_scroll(&mut self) -> f32 {
        std::mem::take(&mut self.touch_scroll_delta)
    }
    /// Consume whole steps for screens whose wheel behavior is discrete.
    pub fn take_touch_scroll_steps(&mut self) -> f32 {
        let accumulated = self.touch_scroll_step_remainder + self.take_touch_scroll();
        let steps = accumulated.trunc();
        self.touch_scroll_step_remainder = accumulated - steps;
        steps
    }
    pub fn set_virtual_mouse(&mut self, enabled: bool) {
        self.virtual_mouse = enabled;
    }
    pub fn set_right_click_enabled(&mut self, enabled: bool) {
        self.right_click_enabled = enabled;
    }
    pub fn set_viewport(&mut self, width: f64, height: f64) {
        self.viewport = [width.max(1.0), height.max(1.0)];
        if self.virtual_cursor == [0.0, 0.0] {
            self.virtual_cursor = [self.viewport[0] / 2.0, self.viewport[1] / 2.0];
        }
    }
    pub fn dedicated_click(
        &self,
        device_id: winit::event::DeviceId,
        button: MouseButton,
        state: ElementState,
    ) -> Vec<WindowEvent> {
        vec![
            Self::cursor(
                device_id,
                winit::dpi::PhysicalPosition::new(self.virtual_cursor[0], self.virtual_cursor[1]),
            ),
            Self::mouse(device_id, button, state),
        ]
    }
    pub fn events(&mut self, touch: Touch, drag_threshold: f64) -> Vec<WindowEvent> {
        if self.virtual_mouse {
            return self.virtual_mouse_events(touch, drag_threshold);
        }
        match touch.phase {
            TouchPhase::Started if self.finger.is_none() => {
                self.finger = Some(touch.id);
                self.device_id = Some(touch.device_id);
                self.start = [touch.location.x, touch.location.y];
                self.last = [touch.location.x, touch.location.y];
                self.started = Some(Instant::now());
                self.dragging = false;
                self.scrolling = false;
                self.right_click_started = false;
                self.right_click_armed = self.right_click_enabled;
                self.last_right_click = None;
                return vec![Self::cursor(touch.device_id, touch.location)];
            }
            _ if self.finger != Some(touch.id) => return vec![],
            _ => {}
        }
        let mut out = Vec::new();
        match touch.phase {
            TouchPhase::Moved => {
                if !self.right_click_enabled {
                    self.right_click_armed = false;
                }
                let dx = touch.location.x - self.start[0];
                let dy = touch.location.y - self.start[1];
                let step_dy = touch.location.y - self.last[1];
                self.last = [touch.location.x, touch.location.y];
                if !self.dragging && !self.scrolling && dx.hypot(dy) >= drag_threshold.max(1.0) {
                    if dy.abs() > dx.abs() * 1.1 {
                        self.scrolling = true;
                        self.touch_scroll_delta += (step_dy / 18.0) as f32 * 0.25;
                    } else {
                        out.push(Self::cursor(
                            touch.device_id,
                            winit::dpi::PhysicalPosition::new(self.start[0], self.start[1]),
                        ));
                        out.push(Self::mouse(
                            touch.device_id,
                            MouseButton::Left,
                            ElementState::Pressed,
                        ));
                        out.push(Self::cursor(touch.device_id, touch.location));
                        self.dragging = true;
                    }
                } else if self.scrolling {
                    self.touch_scroll_delta += (step_dy / 18.0) as f32 * 0.25;
                } else {
                    out.push(Self::cursor(touch.device_id, touch.location));
                }
            }
            TouchPhase::Ended => {
                out.push(Self::cursor(touch.device_id, touch.location));
                if self.scrolling {
                    // Touch scroll completed without synthesizing an accidental button click
                } else if self.dragging {
                    out.push(Self::mouse(
                        touch.device_id,
                        MouseButton::Left,
                        ElementState::Released,
                    ));
                } else {
                    let held = self
                        .started
                        .take()
                        .is_some_and(|at| at.elapsed() >= Duration::from_millis(350));
                    if !self.right_click_started {
                        let button = if held && self.right_click_armed {
                            MouseButton::Right
                        } else {
                            MouseButton::Left
                        };
                        out.push(Self::mouse(touch.device_id, button, ElementState::Pressed));
                        out.push(Self::mouse(touch.device_id, button, ElementState::Released));
                    }
                }
                self.finger = None;
                self.started = None;
                self.dragging = false;
                self.scrolling = false;
                self.right_click_started = false;
                self.right_click_armed = false;
                self.last_right_click = None;
                self.device_id = None;
            }
            TouchPhase::Cancelled => {
                if self.dragging {
                    out.push(Self::mouse(
                        touch.device_id,
                        MouseButton::Left,
                        ElementState::Released,
                    ));
                }
                self.finger = None;
                self.started = None;
                self.dragging = false;
                self.scrolling = false;
                self.right_click_started = false;
                self.right_click_armed = false;
                self.last_right_click = None;
                self.device_id = None;
            }
            // A second `Started` for the finger already tracked (Android reuses an id when it lost
            // the `Up`): nothing to add. It used to panic here (7 of 600 tester reports).
            // obsidian:hook shaders-moviles
            TouchPhase::Started => {}
        }
        out
    }

    /// Repeated, discrete right-clicks for a held inventory touch. This is
    /// called from the event loop (not the game tick) so the gesture stays
    /// responsive while the inventory is open. Dragging and scrolling cancel
    /// the hold before any secondary click is sent.
    pub fn held_right_click_events(&mut self) -> Vec<WindowEvent> {
        const HOLD_DELAY: Duration = Duration::from_millis(350);
        const REPEAT_DELAY: Duration = Duration::from_millis(120);
        if !self.right_click_enabled
            || !self.right_click_armed
            || self.virtual_mouse
            || self.dragging
            || self.scrolling
            || self.finger.is_none()
            || !self.started.is_some_and(|at| at.elapsed() >= HOLD_DELAY)
        {
            return Vec::new();
        }
        let Some(device_id) = self.device_id else {
            return Vec::new();
        };
        let now = Instant::now();
        if self
            .last_right_click
            .is_some_and(|last| now.duration_since(last) < REPEAT_DELAY)
        {
            return Vec::new();
        }
        self.right_click_started = true;
        self.last_right_click = Some(now);
        vec![
            Self::cursor(
                device_id,
                winit::dpi::PhysicalPosition::new(self.last[0], self.last[1]),
            ),
            Self::mouse(device_id, MouseButton::Right, ElementState::Pressed),
            Self::mouse(device_id, MouseButton::Right, ElementState::Released),
        ]
    }

    /// Progress for the next contextual click, including repeated clicks.
    pub fn held_right_click_progress(&self) -> Option<([f64; 2], f32)> {
        const HOLD_DELAY: Duration = Duration::from_millis(350);
        const REPEAT_DELAY: Duration = Duration::from_millis(120);
        if !self.right_click_enabled
            || !self.right_click_armed
            || self.virtual_mouse
            || self.dragging
            || self.scrolling
            || self.finger.is_none()
        {
            return None;
        }
        let started = self.started?;
        let elapsed = started.elapsed();
        let progress = if elapsed < HOLD_DELAY {
            elapsed.as_secs_f32() / HOLD_DELAY.as_secs_f32()
        } else {
            let last = self.last_right_click.unwrap_or(started + HOLD_DELAY);
            (Instant::now().duration_since(last).as_secs_f32() / REPEAT_DELAY.as_secs_f32())
                .clamp(0.0, 1.0)
        };
        Some((self.last, progress.clamp(0.0, 1.0)))
    }

    fn virtual_mouse_events(&mut self, touch: Touch, drag_threshold: f64) -> Vec<WindowEvent> {
        let max_w = self.viewport[0].max(1.0);
        let max_h = self.viewport[1].max(1.0);
        match touch.phase {
            TouchPhase::Started if self.finger.is_none() => {
                self.finger = Some(touch.id);
                self.start = [touch.location.x, touch.location.y];
                self.last = [touch.location.x, touch.location.y];
                self.started = Some(Instant::now());
                self.dragging = false;
                return vec![Self::cursor(
                    touch.device_id,
                    winit::dpi::PhysicalPosition::new(
                        self.virtual_cursor[0],
                        self.virtual_cursor[1],
                    ),
                )];
            }
            _ if self.finger != Some(touch.id) => return vec![],
            _ => {}
        }
        let mut out = Vec::new();
        match touch.phase {
            TouchPhase::Moved => {
                let sens = if self.sensitivity > 0.0 {
                    f64::from(self.sensitivity)
                } else {
                    1.0
                };
                let dx = (touch.location.x - self.last[0]) * sens;
                let dy = (touch.location.y - self.last[1]) * sens;
                self.virtual_cursor[0] = (self.virtual_cursor[0] + dx).clamp(0.0, max_w);
                self.virtual_cursor[1] = (self.virtual_cursor[1] + dy).clamp(0.0, max_h);
                self.last = [touch.location.x, touch.location.y];
                if (touch.location.x - self.start[0]).hypot(touch.location.y - self.start[1])
                    >= drag_threshold.max(1.0)
                {
                    self.dragging = true;
                }
                out.push(Self::cursor(
                    touch.device_id,
                    winit::dpi::PhysicalPosition::new(
                        self.virtual_cursor[0],
                        self.virtual_cursor[1],
                    ),
                ));
            }
            TouchPhase::Ended => {
                out.push(Self::cursor(
                    touch.device_id,
                    winit::dpi::PhysicalPosition::new(
                        self.virtual_cursor[0],
                        self.virtual_cursor[1],
                    ),
                ));
                if !self.dragging {
                    let held = self
                        .started
                        .take()
                        .is_some_and(|at| at.elapsed() >= Duration::from_millis(350));
                    let button = if held && self.right_click_enabled {
                        MouseButton::Right
                    } else {
                        MouseButton::Left
                    };
                    out.push(Self::mouse(touch.device_id, button, ElementState::Pressed));
                    out.push(Self::mouse(touch.device_id, button, ElementState::Released));
                }
                self.finger = None;
                self.started = None;
                self.dragging = false;
            }
            TouchPhase::Cancelled => {
                self.finger = None;
                self.started = None;
                self.dragging = false;
            }
            TouchPhase::Started => unreachable!("started touch is handled above"),
        }
        out
    }
    fn cursor(
        device_id: winit::event::DeviceId,
        position: winit::dpi::PhysicalPosition<f64>,
    ) -> WindowEvent {
        WindowEvent::CursorMoved {
            device_id,
            position,
        }
    }
    fn mouse(
        device_id: winit::event::DeviceId,
        button: MouseButton,
        state: ElementState,
    ) -> WindowEvent {
        WindowEvent::MouseInput {
            device_id,
            state,
            button,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fine_aim_slows_a_slow_finger_and_leaves_a_swipe() {
        assert!((precision_gain(0.0) - 0.65).abs() < 1.0e-6);
        assert!((precision_gain(1.0) - 1.0).abs() < 1.0e-6);
        assert!(precision_gain(0.1) < precision_gain(0.2));
    }

    #[test]
    fn rotation_modes_are_independent_and_saved() {
        let mut travel = 0.0;
        let mut velocity = SwipeVelocity::default();
        assert_eq!(
            camera_look(
                [30.0, 5.0],
                &mut travel,
                &mut velocity,
                [600.0, 300.0],
                1.0,
                layout::RotationMode::Fixed,
                false
            ),
            [30.0, 5.0]
        );
        for mode in layout::RotationMode::ALL {
            let s = layout::Settings {
                camera_rotation_mode: mode,
                camera_acceleration: 0.8,
                ..Default::default()
            };
            let saved: layout::Settings =
                serde_json::from_str(&serde_json::to_string(&s).unwrap()).unwrap();
            assert_eq!(saved.camera_rotation_mode, mode);
            assert_eq!(saved.camera_acceleration, 0.8);
        }
    }

    #[test]
    fn speed_response_tracks_speed_handles_batches_and_resets_after_pause() {
        let start = Instant::now();
        let mut velocity = SwipeVelocity {
            at: start,
            distance: 0.0,
            speed: 0.0,
        };
        // 3 GUI pixels in 10ms on a 300px short side is one screen/second.
        assert!(
            (velocity.observe(
                [3.0, 0.0],
                [600.0, 300.0],
                start + Duration::from_millis(10)
            ) - 1.0)
                .abs()
                < 0.001
        );
        let slow = speed_gain(velocity.speed, 1.0);
        assert!((1.0..2.0).contains(&slow));
        assert_eq!(
            velocity.observe(
                [30.0, 0.0],
                [600.0, 300.0],
                start + Duration::from_millis(10)
            ),
            1.0
        );
        assert!(
            velocity.observe(
                [0.0, 0.0],
                [600.0, 300.0],
                start + Duration::from_millis(20)
            ) > 1.0
        );
        assert_eq!(speed_gain(velocity.speed, 1.0), 2.0);
        assert_eq!(
            velocity.observe(
                [1.0, 0.0],
                [600.0, 300.0],
                start + Duration::from_millis(500)
            ),
            0.0
        );
        assert_eq!(speed_gain(100.0, 0.0), 1.0);
    }

    #[test]
    fn acceleration_off_is_linear_and_full_gain_is_bounded() {
        let mut travel = 0.0;
        assert_eq!(
            accelerated_look([20.0, -5.0], &mut travel, [600.0, 300.0], 0.0),
            [20.0, -5.0]
        );
        for _ in 0..30 {
            let delta = accelerated_look([10.0, -5.0], &mut travel, [600.0, 300.0], 1.0);
            assert!((10.0..=20.0).contains(&delta[0]));
            assert!((-10.0..=-5.0).contains(&delta[1]));
        }
    }

    #[test]
    fn acceleration_is_independent_of_event_batching_and_gui_scale() {
        let mut single_travel = 0.0;
        let single = accelerated_look([150.0, 0.0], &mut single_travel, [600.0, 300.0], 0.8)[0];
        let mut split_travel = 0.0;
        let split: f32 = (0..30)
            .map(|_| accelerated_look([5.0, 0.0], &mut split_travel, [600.0, 300.0], 0.8)[0])
            .sum();
        assert!((single - split).abs() < 0.001);
        let mut scaled_travel = 0.0;
        let scaled = accelerated_look([300.0, 0.0], &mut scaled_travel, [1200.0, 600.0], 0.8)[0];
        assert!((single - scaled / 2.0).abs() < 0.001);
    }

    #[test]
    fn acceleration_resets_on_cancel_and_persists_without_changing_axes() {
        let mut controls = Controls::empty();
        controls.layout.camera_acceleration = 0.75;
        controls.layout.camera_rotation_mode = layout::RotationMode::Distance;
        controls.layout.camera_sensitivity_y = 1.2;
        let size = [600.0, 300.0];
        controls.update(1, TouchPhase::Started, [300.0, 120.0], size);
        let first = controls.update(1, TouchPhase::Moved, [310.0, 120.0], size);
        controls.update(1, TouchPhase::Moved, [320.0, 120.0], size);
        controls.update(1, TouchPhase::Cancelled, [320.0, 120.0], size);
        controls.update(2, TouchPhase::Started, [300.0, 120.0], size);
        assert_eq!(
            first,
            controls.update(2, TouchPhase::Moved, [310.0, 120.0], size)
        );
        let json = serde_json::to_string(&controls.layout).unwrap();
        let saved: layout::Settings = serde_json::from_str(&json).unwrap();
        assert_eq!(saved.camera_acceleration, 0.75);
        assert_eq!(saved.camera_sensitivity_y, 1.2);
        let mut legacy: serde_json::Value = serde_json::from_str(&json).unwrap();
        legacy
            .as_object_mut()
            .unwrap()
            .remove("camera_acceleration");
        legacy
            .as_object_mut()
            .unwrap()
            .remove("camera_rotation_mode");
        assert_eq!(
            serde_json::from_value::<layout::Settings>(legacy)
                .unwrap()
                .camera_rotation_mode,
            layout::RotationMode::Fixed
        );
    }

    #[test]
    fn custom_key_tap_sends_a_native_down_up_pulse() {
        let mut controls = Controls::empty();
        let size = [1280.0, 575.0];
        controls
            .layout
            .add_custom_button("funciones/F3", size, [0.0; 4]);
        let button = controls
            .layout
            .buttons(size, [0.0; 4])
            .into_iter()
            .find(|button| button.id == "CUSTOM_1")
            .unwrap();
        let point = [
            button.rect[0] + button.rect[2] / 2.0,
            button.rect[1] + button.rect[3] / 2.0,
        ];
        assert_eq!(
            controls.update(1, TouchPhase::Started, point, size),
            vec![
                Action::Button(Binding::Key(KeyCode::F3), true),
                Action::Button(Binding::Key(KeyCode::F3), false),
            ]
        );
        assert!(controls.custom_button_pressed("CUSTOM_1"));
        controls.update(1, TouchPhase::Ended, point, size);
        assert!(!controls.custom_button_pressed("CUSTOM_1"));
    }

    #[test]
    fn custom_key_hold_releases_on_lift_and_cancel() {
        let mut controls = Controls::empty();
        let size = [1280.0, 575.0];
        controls
            .layout
            .add_custom_button("letras/W", size, [0.0; 4]);
        controls.layout.custom_button_mut("CUSTOM_1").unwrap().mode = layout::ActivationMode::Hold;
        let button = controls
            .layout
            .buttons(size, [0.0; 4])
            .into_iter()
            .find(|button| button.id == "CUSTOM_1")
            .unwrap();
        let point = [
            button.rect[0] + button.rect[2] / 2.0,
            button.rect[1] + button.rect[3] / 2.0,
        ];
        assert_eq!(
            controls.update(1, TouchPhase::Started, point, size),
            vec![Action::Button(Binding::Key(KeyCode::KeyW), true)]
        );
        assert_eq!(
            controls.update(1, TouchPhase::Ended, point, size),
            vec![Action::Button(Binding::Key(KeyCode::KeyW), false)]
        );
        controls.update(2, TouchPhase::Started, point, size);
        assert_eq!(
            controls.update(2, TouchPhase::Cancelled, point, size),
            vec![Action::Button(Binding::Key(KeyCode::KeyW), false)]
        );
    }

    #[test]
    fn custom_key_toggle_matches_sent_state_until_second_tap_or_clear() {
        let mut controls = Controls::empty();
        let size = [1280.0, 575.0];
        controls
            .layout
            .add_custom_button("especiales/SHIFT", size, [0.0; 4]);
        controls.layout.custom_button_mut("CUSTOM_1").unwrap().mode =
            layout::ActivationMode::Toggle;
        let button = controls
            .layout
            .buttons(size, [0.0; 4])
            .into_iter()
            .find(|button| button.id == "CUSTOM_1")
            .unwrap();
        let point = [
            button.rect[0] + button.rect[2] / 2.0,
            button.rect[1] + button.rect[3] / 2.0,
        ];
        assert_eq!(
            controls.update(1, TouchPhase::Started, point, size),
            vec![Action::Button(Binding::Key(KeyCode::ShiftLeft), true)]
        );
        assert!(controls.custom_button_pressed("CUSTOM_1"));
        controls.update(1, TouchPhase::Ended, point, size);
        assert!(controls.pressed(Binding::Key(KeyCode::ShiftLeft)));
        assert_eq!(
            controls.update(2, TouchPhase::Started, point, size),
            vec![Action::Button(Binding::Key(KeyCode::ShiftLeft), false)]
        );
        assert!(!controls.custom_button_pressed("CUSTOM_1"));
    }

    #[test]
    fn tap_interacts_but_a_camera_swipe_does_not() {
        let mut c = Controls::default();
        c.layout.scheme = layout::Scheme::JoystickTap;
        let size = [1280.0, 575.0];
        let p = [700.0, 220.0];
        c.update(1, TouchPhase::Started, p, size);
        let actions = c.update(1, TouchPhase::Ended, p, size);
        assert!(matches!(actions.as_slice(), [Action::Tap(_)]));
        c.update(2, TouchPhase::Started, p, size);
        c.update(2, TouchPhase::Moved, [750.0, 220.0], size);
        // A swipe never interacts; it only says the camera finger lifted.
        assert_eq!(
            c.update(2, TouchPhase::Ended, [750.0, 220.0], size),
            vec![Action::LookReleased]
        );
    }
    #[test]
    fn long_hold_uses_food_and_cancel_releases_the_same_mouse_button() {
        let mut c = Controls::default();
        c.layout.scheme = layout::Scheme::JoystickTap;
        let size = [1280.0, 575.0];
        let p = [700.0, 220.0];
        c.update(1, TouchPhase::Started, p, size);
        if let Some(Finger::Look { since, .. }) = c.fingers.get_mut(&1) {
            *since = Instant::now() - Duration::from_secs(1);
        }
        assert_eq!(
            c.tick_gestures(true),
            vec![Action::Button(Binding::Mouse(MouseButton::Right), true)]
        );
        assert_eq!(
            c.clear(),
            vec![Action::Button(Binding::Mouse(MouseButton::Right), false)]
        );
    }
    #[test]
    fn a_rotating_control_finger_looks_without_taking_the_camera_finger() {
        let mut c = Controls::empty();
        c.camara_sola = true;
        let size = [1000.0, 500.0];
        let safe = [0.0; 4];
        // the free-area camera finger goes down first and keeps looking
        c.update_with_safe_area(1, TouchPhase::Started, [700.0, 250.0], size, safe);
        // a finger on a control that allows rotation (hit + look at once) is a look of its own
        c.girar_dedo(2, TouchPhase::Started, [900.0, 400.0], size);
        let a = c.girar_dedo(2, TouchPhase::Moved, [920.0, 400.0], size);
        assert!(matches!(a.as_slice(), [Action::Look([x, _])] if *x != 0.0));
        let b = c.update_with_safe_area(1, TouchPhase::Moved, [730.0, 250.0], size, safe);
        assert!(
            b.iter()
                .any(|a| matches!(a, Action::Look([x, _]) if *x != 0.0)),
            "the camera finger keeps its camera"
        );
        // lifting the control finger does not release the camera finger, and a lifted finger no longer looks
        c.girar_dedo(2, TouchPhase::Ended, [920.0, 400.0], size);
        assert!(
            c.girar_dedo(2, TouchPhase::Moved, [940.0, 400.0], size)
                .is_empty()
        );
        let d = c.update_with_safe_area(1, TouchPhase::Moved, [760.0, 250.0], size, safe);
        assert!(d.iter().any(|a| matches!(a, Action::Look(_))));
    }

    #[test]
    fn move_look_and_jump_have_independent_owners() {
        let mut c = Controls::empty();
        let size = [600.0, 300.0];
        let center = stick_center(size[1]);
        c.update(1, TouchPhase::Started, center, size);
        c.update(1, TouchPhase::Moved, [center[0], center[1] - 70.0], size);
        assert_eq!(c.movement(), Some([0.0, 1.0]));
        c.update(2, TouchPhase::Started, [300.0, 120.0], size);
        assert_eq!(
            c.update(2, TouchPhase::Moved, [310.0, 115.0], size),
            vec![Action::Look([10.0, -5.0])]
        );
        let jump = buttons(size[0], size[1])
            .into_iter()
            .find(|b| b.label == "JUMP")
            .unwrap();
        let p = [jump.rect[0] + 2.0, jump.rect[1] + 2.0];
        assert_eq!(
            c.update(3, TouchPhase::Started, p, size),
            vec![Action::Button(jump.binding, true)]
        );
        assert_eq!(
            c.update(3, TouchPhase::Ended, p, size),
            vec![Action::Button(jump.binding, false)]
        );
        assert_eq!(c.movement(), Some([0.0, 1.0]));
        c.clear();
        assert_eq!(c.movement(), None);
    }

    #[test]
    fn floating_stick_anchors_under_thumb_and_releases_cleanly() {
        let mut c = Controls::empty();
        c.layout.joystick_mode = Some(layout::JoystickMode::Floating);
        let size = [600.0, 300.0];
        let start = [180.0, 220.0];
        c.update(7, TouchPhase::Started, start, size);
        assert_eq!(c.movement_origin(), Some(start));
        c.update(7, TouchPhase::Moved, [180.0, 150.0], size);
        assert_eq!(c.movement(), Some([0.0, 1.0]));
        c.update(7, TouchPhase::Ended, [180.0, 150.0], size);
        assert_eq!(c.movement_origin(), None);
        assert_eq!(c.movement(), None);
    }

    #[test]
    fn cancelling_any_pointer_releases_the_whole_gesture() {
        let mut c = Controls::default();
        let size = [600.0, 300.0];
        let attack = c
            .layout
            .buttons(size, [0.0; 4])
            .into_iter()
            .find(|b| b.label == "HIT")
            .unwrap();
        let p = [attack.rect[0] + 2.0, attack.rect[1] + 2.0];
        c.update(1, TouchPhase::Started, p, size);
        c.update(2, TouchPhase::Started, [300.0, 120.0], size);
        let released = c.update(1, TouchPhase::Cancelled, p, size);
        assert!(released.contains(&Action::Button(Binding::Mouse(MouseButton::Left), false)));
        assert!(!c.pressed(Binding::Mouse(MouseButton::Left)));
        assert_eq!(c.movement_origin(), None);
    }
    #[test]
    fn ending_one_of_two_fingers_on_a_button_does_not_release_it() {
        let mut c = Controls::default();
        let s = [600.0, 300.0];
        let b = buttons(s[0], s[1])[3].clone();
        let p = [b.rect[0] + 1.0, b.rect[1] + 1.0];
        c.update(1, TouchPhase::Started, p, s);
        assert!(c.update(2, TouchPhase::Started, p, s).is_empty());
        assert!(c.update(1, TouchPhase::Ended, p, s).is_empty());
        assert_eq!(c.clear(), vec![Action::Button(b.binding, false)]);
    }
    #[test]
    fn reference_hud_positions_match_the_1280_by_575_capture() {
        let b = buttons(1280.0, 575.0);
        let jump = b.iter().find(|b| b.label == "JUMP").unwrap();
        assert_eq!(jump.rect, [1125.8, 421.0, 78.0, 78.0]);
        let run = b.iter().find(|b| b.label == "RUN").unwrap();
        assert_eq!(run.rect, [114.37904, 237.0, 78.0, 78.0]);
        assert_eq!(stick_center(575.0), [192.0, 318.0]);
        let inventory = b.iter().find(|b| b.label == "INV").unwrap();
        let [x, y, slot, h] = hotbar_rect(1280.0, 575.0, [0.0; 4]);
        assert_eq!(inventory.rect, [x + 9.0 * slot, y, slot, h]);
    }
    #[test]
    fn reference_controls_do_not_overlap_on_phone_or_tablet_safe_areas() {
        for (w, h, safe) in [
            (1280.0, 575.0, [0.0; 4]),
            (2712.0, 1220.0, [80.0, 0.0, 0.0, 20.0]),
            (1920.0, 1200.0, [0.0, 48.0, 0.0, 48.0]),
            (800.0, 360.0, [24.0, 12.0, 0.0, 12.0]),
        ] {
            let b = buttons_with_safe_area(w, h, safe);
            for (i, a) in b.iter().enumerate() {
                let [x, y, bw, bh] = a.rect;
                assert!(
                    x >= safe[0]
                        && y >= safe[1]
                        && x + bw <= w - safe[2] + 0.01
                        && y + bh <= h - safe[3] + 0.01,
                    "out of safe area: {a:?}"
                );
                for other in &b[i + 1..] {
                    let [ox, oy, ow, oh] = other.rect;
                    assert!(
                        x + bw <= ox + 0.01
                            || ox + ow <= x + 0.01
                            || y + bh <= oy + 0.01
                            || oy + oh <= y + 0.01,
                        "overlap: {a:?}, {other:?}"
                    );
                }
            }
        }
    }
    #[test]
    fn perspective_button_emits_one_f5_press_and_keeps_inventory_separate() {
        let size = [1280.0, 575.0];
        let b = buttons(size[0], size[1]);
        let perspective = b.iter().find(|b| b.label == "PERSPECTIVE").unwrap();
        let p = [perspective.rect[0] + 2.0, perspective.rect[1] + 2.0];
        let mut controls = Controls::default();
        assert_eq!(
            controls.update(1, TouchPhase::Started, p, size),
            vec![Action::Button(Binding::Key(KeyCode::F5), true)]
        );
        assert!(controls.update(1, TouchPhase::Moved, p, size).is_empty());
        assert_eq!(
            controls.update(1, TouchPhase::Ended, p, size),
            vec![Action::Button(Binding::Key(KeyCode::F5), false)]
        );
        assert_eq!(
            b.iter().find(|b| b.label == "INV").unwrap().binding,
            Binding::Key(KeyCode::KeyE)
        );
    }
}

#[cfg(test)]
mod mobile_context_tests {
    use super::*;
    #[test]
    fn vertical_icons_follow_flight_and_water_with_flight_taking_priority() {
        assert_eq!(
            vertical_control_sprites(false, false, false),
            ("jump", "sneak")
        );
        assert_eq!(
            vertical_control_sprites(false, true, false),
            ("waterascend", "waterdescend")
        );
        assert_eq!(
            vertical_control_sprites(true, true, true),
            ("flyingascend_pressed", "flyingdescend_pressed")
        );
    }
    #[test]
    fn interaction_circle_belongs_to_the_world_finger_and_stops_on_camera_drag() {
        let mut c = Controls::default();
        c.layout.scheme = layout::Scheme::JoystickTap;
        let size = [1280.0, 575.0];
        let p = [700.0, 220.0];
        c.update(1, TouchPhase::Started, p, size);
        assert_eq!(c.interaction_feedback().unwrap().0, p);
        let jump = buttons(size[0], size[1])
            .into_iter()
            .find(|b| b.label == "JUMP")
            .unwrap();
        let q = [jump.rect[0] + 2.0, jump.rect[1] + 2.0];
        c.update(2, TouchPhase::Started, q, size);
        c.update(2, TouchPhase::Ended, q, size);
        assert_eq!(c.interaction_feedback().unwrap().0, p);
        c.update(1, TouchPhase::Moved, [750.0, 220.0], size);
        assert!(c.interaction_feedback().is_none());
        c.clear();
        assert!(c.interaction_feedback().is_none());
    }
    #[test]
    fn legacy_partial_hud_layout_is_reflowed_once_without_losing_other_preferences() {
        let mut s = layout::Settings {
            schema: 3,
            ..layout::Settings::default()
        };
        let p = layout::Placement {
            center: [0.5, 0.03],
            scale: 1.0,
            width_scale: 1.0,
            height_scale: 1.0,
            opacity: 0.8,
            look_on_drag: true,
        };
        s.layouts[0].insert("PERSPECTIVE".into(), p.clone());
        s.layouts[0].insert("MOVE".into(), p.clone());
        assert!(s.upgrade_hud_layout([1280.0, 575.0], [0.0; 4]));
        assert!(!s.upgrade_hud_layout([1280.0, 575.0], [0.0; 4]));
        assert_eq!(s.layouts[0]["MOVE"].center, p.center);
        assert_eq!(s.layouts[0]["PERSPECTIVE"].opacity, 0.8);
        assert!(s.layouts[0]["PERSPECTIVE"].look_on_drag);
        let top: Vec<_> = s
            .buttons([1280.0, 575.0], [0.0; 4])
            .into_iter()
            .filter(|b| matches!(b.label, "PERSPECTIVE" | "CHAT" | "MENU"))
            .collect();
        for (i, a) in top.iter().enumerate() {
            for b in top.iter().skip(i + 1) {
                assert!(a.rect[0] + a.rect[2] <= b.rect[0] || b.rect[0] + b.rect[2] <= a.rect[0]);
            }
        }
    }
}

#[cfg(test)]
mod prompt02_context_and_pointer_tests {
    use super::*;

    #[test]
    fn virtual_mouse_relative_motion_and_hover() {
        let mut p = Pointer::default();
        p.set_virtual_mouse(true);
        p.set_viewport(1000.0, 1000.0);
        p.virtual_cursor = [500.0, 500.0];
        p.sensitivity = 1.0;

        let dev = winit::event::DeviceId::dummy();
        let touch_down = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Started,
            location: winit::dpi::PhysicalPosition::new(100.0, 100.0),
            force: None,
        };
        let evs = p.events(touch_down, 14.0);
        // Does not snap cursor to [100, 100]; stays at [500, 500]
        assert_eq!(p.virtual_cursor, [500.0, 500.0]);
        assert_eq!(evs.len(), 1);

        let touch_move = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Moved,
            location: winit::dpi::PhysicalPosition::new(150.0, 120.0),
            force: None,
        };
        let evs_move = p.events(touch_move, 14.0);
        // Relative delta is +50, +20
        assert_eq!(p.virtual_cursor, [550.0, 520.0]);
        assert_eq!(evs_move.len(), 1);
        if let WindowEvent::CursorMoved { position, .. } = evs_move[0] {
            assert_eq!(position.x, 550.0);
            assert_eq!(position.y, 520.0);
        } else {
            panic!("Expected CursorMoved");
        }
    }

    #[test]
    fn virtual_mouse_tap_emits_single_lmb_click() {
        let mut p = Pointer::default();
        p.set_virtual_mouse(true);
        p.set_viewport(1000.0, 1000.0);
        p.virtual_cursor = [300.0, 400.0];

        let dev = winit::event::DeviceId::dummy();
        let touch_down = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Started,
            location: winit::dpi::PhysicalPosition::new(50.0, 50.0),
            force: None,
        };
        p.events(touch_down, 14.0);

        let touch_up = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Ended,
            location: winit::dpi::PhysicalPosition::new(50.0, 50.0),
            force: None,
        };
        let evs = p.events(touch_up, 14.0);
        // Expect: CursorMoved, Left Pressed, Left Released
        assert_eq!(evs.len(), 3);
        assert!(matches!(
            evs[1],
            WindowEvent::MouseInput {
                button: MouseButton::Left,
                state: ElementState::Pressed,
                ..
            }
        ));
        assert!(matches!(
            evs[2],
            WindowEvent::MouseInput {
                button: MouseButton::Left,
                state: ElementState::Released,
                ..
            }
        ));
        assert!(p.finger.is_none());
    }

    #[test]
    fn virtual_mouse_hold_emits_rmb_click() {
        let mut p = Pointer::default();
        p.set_virtual_mouse(true);
        p.set_viewport(1000.0, 1000.0);
        p.virtual_cursor = [300.0, 400.0];

        let dev = winit::event::DeviceId::dummy();
        let touch_down = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Started,
            location: winit::dpi::PhysicalPosition::new(50.0, 50.0),
            force: None,
        };
        p.events(touch_down, 14.0);
        p.started = Some(Instant::now() - Duration::from_millis(400));

        let touch_up = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Ended,
            location: winit::dpi::PhysicalPosition::new(50.0, 50.0),
            force: None,
        };
        let evs = p.events(touch_up, 14.0);
        assert_eq!(evs.len(), 3);
        assert!(matches!(
            evs[1],
            WindowEvent::MouseInput {
                button: MouseButton::Right,
                state: ElementState::Pressed,
                ..
            }
        ));
        assert!(matches!(
            evs[2],
            WindowEvent::MouseInput {
                button: MouseButton::Right,
                state: ElementState::Released,
                ..
            }
        ));
    }

    #[test]
    fn dedicated_menu_buttons_emit_cursor_and_mouse_event() {
        let mut p = Pointer::default();
        p.set_virtual_mouse(true);
        p.set_viewport(1000.0, 1000.0);
        p.virtual_cursor = [250.0, 350.0];

        let dev = winit::event::DeviceId::dummy();
        let evs = p.dedicated_click(dev, MouseButton::Left, ElementState::Pressed);
        assert_eq!(evs.len(), 2);
        if let WindowEvent::CursorMoved { position, .. } = evs[0] {
            assert_eq!(position.x, 250.0);
            assert_eq!(position.y, 350.0);
        } else {
            panic!("Expected CursorMoved");
        }
        assert!(matches!(
            evs[1],
            WindowEvent::MouseInput {
                button: MouseButton::Left,
                state: ElementState::Pressed,
                ..
            }
        ));
    }

    #[test]
    fn touch_cancellation_releases_all_held_buttons_and_gestures() {
        let mut c = Controls::empty();
        let size = [600.0, 300.0];
        let jump = buttons(size[0], size[1])
            .into_iter()
            .find(|b| b.label == "JUMP")
            .unwrap();
        let p_jump = [jump.rect[0] + 2.0, jump.rect[1] + 2.0];

        // Finger 1 jumps
        let down = c.update(1, TouchPhase::Started, p_jump, size);
        assert_eq!(down, vec![Action::Button(jump.binding, true)]);
        assert!(c.pressed(jump.binding));

        // Finger 2 starts looking
        c.update(2, TouchPhase::Started, [300.0, 150.0], size);

        // System cancel arrives (e.g. Back pressed or focus lost)
        let cleared = c.clear();
        assert_eq!(cleared, vec![Action::Button(jump.binding, false)]);
        assert!(!c.pressed(jump.binding));
        assert!(c.fingers.is_empty());
        assert_eq!(c.movement(), None);
    }

    #[test]
    fn auto_sprint_hides_and_disables_run_touch_region() {
        let mut c = Controls::empty();
        let size = [600.0, 300.0];
        let run = buttons(size[0], size[1])
            .into_iter()
            .find(|b| b.label == "RUN")
            .unwrap();
        let p_run = [run.rect[0] + 2.0, run.rect[1] + 2.0];

        // With auto_sprint false, touching RUN presses ControlLeft
        let down = c.update(1, TouchPhase::Started, p_run, size);
        assert_eq!(down, vec![Action::Button(run.binding, true)]);
        assert!(c.pressed(run.binding));
        c.clear();

        // With auto_sprint true, touching RUN region does not register as RUN button
        c.auto_sprint = true;
        let down_auto = c.update(2, TouchPhase::Started, p_run, size);
        assert!(
            !down_auto
                .iter()
                .any(|a| matches!(a, Action::Button(b, _) if *b == run.binding))
        );
        assert!(!c.pressed(run.binding));
    }
    #[test]
    fn vertical_touch_swipe_scrolls_without_accidental_click() {
        let mut p = Pointer::default();
        let dev = winit::event::DeviceId::dummy();
        let down = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Started,
            location: winit::dpi::PhysicalPosition::new(200.0, 300.0),
            force: None,
        };
        let evs_down = p.events(down, 14.0);
        assert_eq!(evs_down.len(), 1); // cursor position
        assert!(!p.scrolling);
        assert!(!p.dragging);

        // Swipe up by 50px (vertical swipe)
        let mv = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Moved,
            location: winit::dpi::PhysicalPosition::new(202.0, 250.0),
            force: None,
        };
        let evs_mv = p.events(mv, 14.0);
        assert!(p.scrolling);
        assert!(!p.dragging);
        // A finger drag is collected as touch scroll and never synthesized as
        // a mouse-wheel event.
        assert!(
            !evs_mv
                .iter()
                .any(|e| matches!(e, WindowEvent::MouseWheel { .. }))
        );
        assert!((p.take_touch_scroll() - (-50.0 / 18.0 * 0.25)).abs() < 0.001);
        assert!(!evs_mv.iter().any(|e| matches!(
            e,
            WindowEvent::MouseInput {
                state: ElementState::Pressed,
                ..
            }
        )));

        // Lift finger
        let up = Touch {
            device_id: dev,
            id: 1,
            phase: TouchPhase::Ended,
            location: winit::dpi::PhysicalPosition::new(202.0, 250.0),
            force: None,
        };
        let evs_up = p.events(up, 14.0);
        // Expect NO button click on touch scroll release
        assert!(
            !evs_up
                .iter()
                .any(|e| matches!(e, WindowEvent::MouseInput { .. }))
        );
        assert!(!p.scrolling);
        assert!(p.finger.is_none());
    }

    #[test]
    fn debug_and_swap_buttons_are_not_in_touch_hud() {
        let b = buttons(1280.0, 575.0);
        assert!(!b.iter().any(|button| matches!(button.label, "SWAP" | "F3")));
        assert!(!layout::editable("SWAP"));
        assert!(!layout::editable("F3"));
        assert!(layout::CUSTOM_BUTTONS.iter().all(|id| layout::editable(id)));
    }
}

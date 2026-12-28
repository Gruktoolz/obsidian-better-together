//! Obsidian (module `entrada-fisica`): a physical keyboard, mouse or gamepad on a phone. The touch
//! controls give way to whatever was used last: a key, a mouse or a pad hides them, a finger on
//! the screen brings them back. A mouse turns the camera through Android's pointer capture, and
//! the gamepad (read by winit, `third_party/winit/.../obsidian_input.rs`) drives the game's own
//! controller support (`game/pad.rs`), menus included.
use super::*;

/// What the player used last.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(super) enum Fuente {
    #[default]
    Tactil,
    TecladoRaton,
    Mando,
}

/// Where the mouse points in a wheel it holds open (from the centre, at most 1 long).
static PUNTERO: std::sync::Mutex<[f32; 2]> = std::sync::Mutex::new([0.0; 2]);

/// The touch screen's device (from the last touch).
static TOQUE: std::sync::Mutex<Option<winit::event::DeviceId>> = std::sync::Mutex::new(None);

/// The gamepad events counted when the game last looked (`winit`'s `gamepad_state`).
static PAD_VISTO: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);

/// Pointer capture for `Window::set_cursor_grab(Locked)`: only with a mouse connected, so a phone
/// played by touch never holds it.
fn capturar(on: bool) -> bool {
    // A mouse the list of devices missed counts once it has moved (`mouse_seen`).
    if on && !obsidian_client::phone::inputs::mouse() && !winit::platform::android::mouse_seen() {
        return false;
    }
    crate::android::call_activity_string("setObsidianPointerCapture", if on { "1" } else { "0" })
}

/// Called once (the first frame): winit asks the activity for pointer capture through this.
fn init() {
    winit::platform::android::set_pointer_capture_handler(capturar);
}

/// The pad as `game/pad.rs` reads it: buttons and axes from winit, the triggers as buttons too
/// past half way, the hat as the D-pad.
pub(super) fn pad_state() -> obsidian_client::gamepad::PadState {
    let (buttons, axes, _) = winit::platform::android::gamepad_state();
    // Android counts a stick's y down from the centre; the game's pad (gilrs) counts it up.
    let right = curva_mando([axes[2], -axes[3]]);
    let mut state = obsidian_client::gamepad::PadState {
        buttons,
        left: [axes[0], -axes[1]],
        right,
        triggers: [axes[4], axes[5]],
    };
    use obsidian_client::gamepad::Button;
    state.set(Button::LeftTrigger, state.held(Button::LeftTrigger) || axes[4] > 0.5);
    state.set(Button::RightTrigger, state.held(Button::RightTrigger) || axes[5] > 0.5);
    state.set(Button::DPadLeft, state.held(Button::DPadLeft) || axes[6] < -0.5);
    state.set(Button::DPadRight, state.held(Button::DPadRight) || axes[6] > 0.5);
    state.set(Button::DPadUp, state.held(Button::DPadUp) || axes[7] < -0.5);
    state.set(Button::DPadDown, state.held(Button::DPadDown) || axes[7] > 0.5);
    state
}

/// The right stick through the player's turn profile (Controls › "Gamepad turn"), before the
/// game's own look curve: Fixed leaves it; Distance gives fine aim near the centre and all of it at
/// the edge; Speed starts a full push slower and speeds up while it is held (as phone shooters do).
fn curva_mando(stick: [f32; 2]) -> [f32; 2] {
    use obsidian_client::touch_camera::{self, Profile};
    static EMPUJE: std::sync::Mutex<Option<Instant>> = std::sync::Mutex::new(None);
    let tc = touch_camera::current();
    let m = stick[0].hypot(stick[1]);
    if m <= f32::EPSILON {
        return stick;
    }
    let a = tc.pad_accel.clamp(0.0, 1.0);
    let nueva = match tc.pad_profile {
        Profile::Fixed => m,
        Profile::Distance => m.min(1.0).powf(1.0 + 2.0 * a),
        Profile::Speed => {
            let Ok(mut desde) = EMPUJE.lock() else { return stick };
            let t = if m > 0.85 {
                desde.get_or_insert_with(Instant::now).elapsed().as_secs_f32()
            } else {
                *desde = None;
                0.0
            };
            m * (1.0 - 0.5 * a + 0.5 * a * (t / 0.4).min(1.0))
        }
    };
    stick.map(|v| v * nueva / m)
}

/// The mouse's travel and speed, for its turn profile.
static RATON: std::sync::Mutex<(Option<Instant>, f32, f32)> = std::sync::Mutex::new((None, 0.0, 0.0));

/// The gain for a mouse movement of `d` counts under the player's turn profile (Controls › "Mouse
/// turn"): Fixed one to one, as on a computer; Distance more the longer the movement goes on;
/// Speed more the faster it is.
fn ganancia_raton(d: f32, now: Instant) -> f32 {
    use obsidian_client::touch_camera::{self, Profile};
    let tc = touch_camera::current();
    let a = tc.mouse_accel.clamp(0.0, 1.0);
    let Ok(mut r) = RATON.lock() else { return 1.0 };
    let (desde, recorrido, velocidad) = &mut *r;
    let pausa = desde.is_none_or(|t| now.duration_since(t).as_millis() > 100);
    if pausa {
        *recorrido = 0.0;
        *velocidad = 0.0;
    } else if let Some(t) = *desde {
        let dt = now.duration_since(t).as_secs_f32().max(0.001);
        *velocidad = 0.7 * *velocidad + 0.3 * d / dt;
    }
    *desde = Some(now);
    *recorrido += d;
    let suave = |t: f32| {
        let t = t.clamp(0.0, 1.0);
        t * t * (3.0 - 2.0 * t)
    };
    match tc.mouse_profile {
        Profile::Fixed => 1.0,
        Profile::Distance => 1.0 + a * suave(*recorrido / 800.0),
        Profile::Speed => 1.0 + a * suave((*velocidad - 300.0) / 2700.0),
    }
}

impl Game<'_> {
    /// A captured mouse's movement (the camera): it counts as the mouse in use and goes through its
    /// turn profile. While R holds a wheel open, it points in the wheel instead of turning.
    pub(super) fn obs_raton(&mut self, x: f64, y: f64) -> (f64, f64) {
        self.obs_fuente(Fuente::TecladoRaton);
        if self.obs.rueda == Some(Fuente::TecladoRaton) {
            let Ok(mut d) = PUNTERO.lock() else { return (0.0, 0.0) };
            // 150 counts from the centre reach the ring; further on it stays on the ring.
            d[0] += x as f32 / 150.0;
            d[1] += y as f32 / 150.0;
            let largo = d[0].hypot(d[1]);
            if largo > 1.0 {
                *d = d.map(|v| v / largo);
            }
            let dir = *d;
            drop(d);
            let _ = self.perfiles_rueda_virtual(super::obsidian_perfiles::RuedaVirtual::Apuntar(dir));
            return (0.0, 0.0);
        }
        let gain = f64::from(ganancia_raton(x.hypot(y) as f32, Instant::now()));
        (x * gain, y * gain)
    }

    /// Notes what a window event came from (a touch, a key of a physical keyboard, the mouse), and
    /// drives the custom HUD's wheels from the keyboard and mouse: R held opens one, the mouse
    /// points, the wheel changes wheel, letting R go chooses. True: the event was the wheel's.
    pub(super) fn obs_entrada(&mut self, event: &WindowEvent) -> bool {
        if self.obs_rueda_teclado(event) {
            self.obs_fuente(Fuente::TecladoRaton);
            return true;
        }
        self.obs_entrada_fuente(event);
        false
    }

    fn obs_entrada_fuente(&mut self, event: &WindowEvent) {
        // The first physical key and the first mouse event go to the log with what the game believed
        // (a report of a keyboard or mouse that does nothing says whether the events arrived at all).
        static VISTOS: std::sync::atomic::AtomicU8 = std::sync::atomic::AtomicU8::new(0);
        let bit = match event {
            WindowEvent::KeyboardInput { is_synthetic: false, .. } => 1,
            WindowEvent::CursorMoved { .. } | WindowEvent::MouseInput { .. } | WindowEvent::MouseWheel { .. } => 2,
            _ => 0,
        };
        if bit != 0 && VISTOS.fetch_or(bit, std::sync::atomic::Ordering::Relaxed) & bit == 0 {
            log::info!(
                "Obsidian: first {} event arrives (keyboard flag {}, mouse flag {}, touch device {:?})",
                if bit == 1 { "keyboard" } else { "mouse" },
                obsidian_client::phone::inputs::keyboard(),
                obsidian_client::phone::inputs::mouse(),
                TOQUE.lock().ok().and_then(|d| *d),
            );
        }
        let fuente = match event {
            WindowEvent::Touch(touch) => {
                if let Ok(mut d) = TOQUE.lock() {
                    *d = Some(touch.device_id);
                }
                Fuente::Tactil
            }
            // The touch layer turns fingers into mouse events for menus (`touch_pointer`), with the
            // touch screen's device: only a mouse event from another device is a real mouse.
            WindowEvent::CursorMoved { device_id, .. }
            | WindowEvent::MouseInput { device_id, .. }
            | WindowEvent::MouseWheel { device_id, .. } => {
                if TOQUE.lock().is_ok_and(|d| *d == Some(*device_id)) {
                    return;
                }
                Fuente::TecladoRaton
            }
            // The on-screen keyboard sends some keys too (Enter, Delete): only a physical one counts.
            WindowEvent::KeyboardInput { is_synthetic: false, .. }
                if obsidian_client::phone::inputs::keyboard() || winit::platform::android::physical_keyboard_seen() =>
            {
                Fuente::TecladoRaton
            }
            _ => return,
        };
        self.obs_fuente(fuente);
    }

    /// Android's window system sends no `ModifiersChanged` (winit's backend): Shift, Ctrl, Alt and Super held on a
    /// physical keyboard are read from the keys held, so Ctrl+key shortcuts and the keys' modifiers work as on a computer.
    pub(super) fn obs_modificadores(&mut self) {
        use winit::keyboard::{KeyCode as K, ModifiersState as M};
        let held = |a: K, b: K| self.physical_keys.contains(&a) || self.physical_keys.contains(&b);
        let mut state = M::empty();
        state.set(M::SHIFT, held(K::ShiftLeft, K::ShiftRight));
        state.set(M::CONTROL, held(K::ControlLeft, K::ControlRight));
        state.set(M::ALT, held(K::AltLeft, K::AltRight));
        state.set(M::SUPER, held(K::SuperLeft, K::SuperRight));
        if state != self.modifiers {
            self.update_modifiers(state);
        }
    }

    /// R and the mouse wheel for the custom HUD's wheels (see `obs_entrada`).
    fn obs_rueda_teclado(&mut self, event: &WindowEvent) -> bool {
        use super::obsidian_perfiles::RuedaVirtual;
        use winit::keyboard::{KeyCode, PhysicalKey};
        let ruedas = self.perfiles_ruedas();
        match event {
            WindowEvent::KeyboardInput { event: k, is_synthetic: false, .. }
                if k.physical_key == PhysicalKey::Code(KeyCode::KeyR) && ruedas > 0 =>
            {
                if k.repeat {
                    return true;
                }
                if k.state == ElementState::Pressed {
                    if !self.touch_playing() || self.obs.rueda.is_some() {
                        return false;
                    }
                    if let Ok(mut d) = PUNTERO.lock() {
                        *d = [0.0; 2];
                    }
                    self.obs.rueda = Some(Fuente::TecladoRaton);
                    let _ = self.perfiles_rueda_virtual(RuedaVirtual::Abrir(self.obs.rueda_n));
                } else if self.obs.rueda == Some(Fuente::TecladoRaton) {
                    self.obs.rueda = None;
                    let _ = self.perfiles_rueda_virtual(RuedaVirtual::Soltar);
                }
                true
            }
            WindowEvent::MouseWheel { delta, .. } if self.obs.rueda == Some(Fuente::TecladoRaton) => {
                let y = match delta {
                    winit::event::MouseScrollDelta::LineDelta(_, y) => *y,
                    winit::event::MouseScrollDelta::PixelDelta(p) => p.y as f32,
                };
                if y != 0.0 {
                    self.obs_rueda_cambiar(y < 0.0);
                }
                true
            }
            _ => false,
        }
    }

    /// The next (or previous) wheel of the profile, kept open with the same pointer.
    fn obs_rueda_cambiar(&mut self, siguiente: bool) {
        let n = self.perfiles_ruedas();
        if n < 2 {
            return;
        }
        self.obs.rueda_n = if siguiente { (self.obs.rueda_n + 1) % n } else { (self.obs.rueda_n + n - 1) % n };
        let _ = self.perfiles_rueda_virtual(super::obsidian_perfiles::RuedaVirtual::Abrir(self.obs.rueda_n));
    }

    /// The pad's radial opener (Controls › Gamepad › "Radial menu"): on a phone it opens the custom
    /// HUD's wheels, held (or pressed twice in Toggle mode, as Obsidian's own); the stick the
    /// player chose for it points (right by default), bumpers change wheel, B cancels. Obsidian's
    /// own wheel doesn't open on a phone: one system of wheels for every input.
    pub(super) fn obs_rueda_mando(&mut self, down: bool) -> Result<()> {
        use super::obsidian_perfiles::RuedaVirtual;
        use obsidian_client::gamepad::RadialMode;
        let toggle = self.settings.controller.radial_mode == RadialMode::Toggle;
        let abierta = self.obs.rueda == Some(Fuente::Mando);
        if down && !abierta {
            if self.perfiles_ruedas() == 0 || !self.touch_playing() {
                return Ok(());
            }
            self.obs.rueda = Some(Fuente::Mando);
            self.perfiles_rueda_virtual(RuedaVirtual::Abrir(self.obs.rueda_n))?;
        } else if abierta && (toggle == down) {
            self.obs.rueda = None;
            self.perfiles_rueda_virtual(RuedaVirtual::Soltar)?;
        }
        Ok(())
    }

    /// A pad press while the pad holds a wheel open: bumpers change wheel, B and Start cancel; a
    /// trigger cancels and goes on to its own action; nothing else reaches a mapping. False: no
    /// wheel is open, the press goes on.
    pub(super) fn obs_rueda_boton(&mut self, button: obsidian_client::gamepad::Button) -> Result<bool> {
        use super::obsidian_perfiles::RuedaVirtual;
        use obsidian_client::gamepad::{Button, RADIAL};
        if self.obs.rueda != Some(Fuente::Mando) {
            return Ok(false);
        }
        if Some(button) == self.settings.controller.binding(RADIAL) {
            return Ok(false);
        }
        match button {
            Button::LeftBumper => self.obs_rueda_cambiar(false),
            Button::RightBumper => self.obs_rueda_cambiar(true),
            Button::East | Button::Start | Button::LeftTrigger | Button::RightTrigger => {
                self.perfiles_rueda_virtual(RuedaVirtual::Apuntar([0.0; 2]))?;
                self.obs.rueda = None;
                self.perfiles_rueda_virtual(RuedaVirtual::Soltar)?;
                return Ok(matches!(button, Button::East | Button::Start));
            }
            _ => {}
        }
        Ok(true)
    }

    /// Once a frame: a gamepad used since the last frame takes over.
    pub(super) fn obs_entrada_frame(&mut self) {
        // The pad points in the wheel it holds open with the stick chosen for the radial menu.
        if self.obs.rueda == Some(Fuente::Mando) {
            use obsidian_client::gamepad::RadialStick;
            let (l, r) = (self.pad.state.left, self.pad.state.right);
            let largo = |s: [f32; 2]| s[0].hypot(s[1]);
            let stick = match self.settings.controller.radial_stick {
                RadialStick::Left => l,
                RadialStick::Right => r,
                RadialStick::Either => if largo(l) > largo(r) { l } else { r },
            };
            // The pad's y counts up; the screen's down.
            let _ = self.perfiles_rueda_virtual(super::obsidian_perfiles::RuedaVirtual::Apuntar([stick[0], -stick[1]]));
        }
        static INIT: std::sync::Once = std::sync::Once::new();
        INIT.call_once(init);
        let (_, _, eventos) = winit::platform::android::gamepad_state();
        let visto = PAD_VISTO.swap(eventos, std::sync::atomic::Ordering::Relaxed);
        if eventos != visto {
            self.obs_fuente(Fuente::Mando);
        }
    }

    fn obs_fuente(&mut self, fuente: Fuente) {
        if self.obs.fuente == fuente {
            return;
        }
        log::info!("Obsidian: input from {fuente:?}");
        self.obs.fuente = fuente;
        // The settings menu follows the device the player actually uses, not every plugged device.
        obsidian_client::phone::inputs::set_active(match fuente {
            Fuente::Tactil => obsidian_client::phone::inputs::Active::Touch,
            Fuente::TecladoRaton => obsidian_client::phone::inputs::Active::Keys,
            Fuente::Mando => obsidian_client::phone::inputs::Active::Gamepad,
        });
        if !self.obs_tactil_visible() {
            // Whatever a finger held (the stick, a button) lets go as the controls hide.
            self.clear_touch();
        }
        // A mouse picked up in the middle of play takes the camera at once.
        if fuente == Fuente::TecladoRaton
            && self.screen == Screen::Playing
            && !self.captured
            && self.focused
        {
            self.capture(true);
        }
    }

    /// The button a control's action is on, in the control's lower right corner (as COD Mobile
    /// shows it): the pad's glyph while a pad is in use, else the keyboard's key or mouse button.
    /// Nothing with only the touch screen, and nothing for a device that is only listed: phones
    /// list their own built-in devices as keyboards, mice or pads, and drew their keys over the touch HUD.
    pub(super) fn obs_insignia(&self, batch: &mut HudBatch, accion: &str, cx: f32, cy: f32, r: f32) {
        let rueda = accion == "rueda";
        let Some(mapeo) = (if rueda { Some(obsidian_client::gamepad::RADIAL) } else { mapeo(accion) }) else { return };
        let mando = match self.obs.fuente {
            Fuente::Tactil => return,
            Fuente::Mando => true,
            Fuente::TecladoRaton => false,
        };
        let atlas = &self.gui.atlas;
        let (x, y) = (cx + r * 0.62, cy + r * 0.62);
        if mando {
            use obsidian_client::gamepad::{ACTIONS, GlyphOf};
            use obsidian_client::pad_glyph::{self, Glyph};
            if !ACTIONS.iter().any(|a| a.0 == mapeo) {
                return;
            }
            let Some(glyph) =
                Glyph::of(GlyphOf::Bound(mapeo), &self.settings.controller, self.ui.options.pad_glyphs)
            else {
                return;
            };
            let w = pad_glyph::width(atlas, glyph);
            pad_glyph::draw(batch, atlas, glyph, x - w / 2.0, y - pad_glyph::HEIGHT / 2.0);
        } else {
            let tecla = if rueda {
                "key.keyboard.r"
            } else if mapeo.starts_with("key.keyboard.") {
                mapeo
            } else {
                self.settings.keys.get(mapeo)
            };
            let Some(texto) = etiqueta_tecla(tecla) else { return };
            let w = atlas.font.width(&texto) + 4.0;
            batch.fill(atlas, x - w / 2.0, y - 5.0, w, 10.0, rgba(20, 20, 24, 210));
            batch.text(atlas, &texto, x - w / 2.0 + 2.0, y - 4.0, u32::MAX, false);
        }
    }

    /// Whether the touch controls are drawn: always by touch; with a pad or a keyboard and mouse,
    /// unless the player chose to keep them (Controls › "Hide HUD with ...").
    pub(super) fn obs_tactil_visible(&self) -> bool {
        let tc = obsidian_client::touch_camera::current();
        match self.obs.fuente {
            Fuente::Tactil => true,
            Fuente::Mando => !tc.hide_with_pad,
            Fuente::TecladoRaton => !tc.hide_with_keys,
        }
    }
}

/// The key mapping a profile action presses (`acciones::BASE`): `saltar` -> `key.jump`.
fn mapeo(accion: &str) -> Option<&'static str> {
    obsidian_client_input::perfiles::acciones::BASE
        .iter()
        .find(|(nombre, _)| *nombre == accion)
        .map(|(_, tecla)| *tecla)
}

/// A key or mouse button as a badge shows it: short and in capitals (`key.keyboard.space` ->
/// `ESPACIO`, `key.mouse.left` -> `M1`).
fn etiqueta_tecla(tecla: &str) -> Option<String> {
    if let Some(boton) = tecla.strip_prefix("key.mouse.") {
        return Some(match boton {
            "left" => "M1".to_owned(),
            "right" => "M2".to_owned(),
            "middle" => "M3".to_owned(),
            n => format!("M{}", n.parse::<u32>().map_or(4, |b| b + 1)),
        });
    }
    let nombre = tecla.strip_prefix("key.keyboard.")?;
    if nombre == "unknown" {
        return None;
    }
    let corto = match nombre {
        "space" => "ESPACIO",
        "left.shift" | "right.shift" => "SHIFT",
        "left.control" | "right.control" => "CTRL",
        "left.alt" | "right.alt" => "ALT",
        "escape" => "ESC",
        "tab" => "TAB",
        "enter" => "ENTER",
        "backspace" => "BORRAR",
        "caps.lock" => "BLOQ",
        otro => return Some(otro.replace('.', " ").to_uppercase()),
    };
    Some(corto.to_owned())
}

#[cfg(test)]
mod tests {
    #[test]
    fn etiquetas_de_teclas() {
        use super::etiqueta_tecla as e;
        assert_eq!(e("key.keyboard.space").as_deref(), Some("ESPACIO"));
        assert_eq!(e("key.keyboard.e").as_deref(), Some("E"));
        assert_eq!(e("key.keyboard.f3").as_deref(), Some("F3"));
        assert_eq!(e("key.mouse.left").as_deref(), Some("M1"));
        assert_eq!(e("key.keyboard.unknown"), None);
        assert_eq!(super::mapeo("saltar"), Some("key.jump"));
    }

    #[test]
    fn la_fuente_empieza_en_tactil() {
        assert_eq!(super::Fuente::default(), super::Fuente::Tactil);
    }
}

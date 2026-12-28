//! The contract with the game: what the controls ask of it. The game implements [`SalidaControles`] over its own
//! input (`Game::control_key_down/up`, `send_chat`, `send_command`); tests use [`Registro`].

/// How a key reaches the game.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Estado {
    /// Press and release.
    Tap,
    Down,
    Up,
}

/// The few sounds the controls make: only selections and switches sound (a click: inventory, chat, camera, a switch, an
/// inventory mode), and the wheels (a tick as the option changes, a bop as one is chosen). Hit, jump, sneak and place are silent.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Sonido {
    Clic,
    RadialCambia,
    RadialElige,
}

pub trait SalidaControles {
    /// A key or mouse button by its vanilla name (`key.keyboard.w`, `key.mouse.left`).
    fn tecla(&mut self, nombre: &str, estado: Estado);
    /// The camera turns by this much (touch pixels; `entrada-tactil` applies sensitivities).
    fn mirar(&mut self, dx: f32, dy: f32);
    /// A chat message sent WITHOUT opening the chat; a text starting with `/` is a command.
    fn chat(&mut self, texto: &str);
    fn nota(&mut self, _texto: &str) {}
    fn sonido(&mut self, _sonido: Sonido) {}
    /// Whether the game takes the joystick as an analog vector ([`mover`](Self::mover)) instead of W/A/S/D: walking speed follows the thumb.
    fn analogico(&self) -> bool {
        false
    }
    /// The joystick's move vector, each axis -1..1 (x right, y forward); `(0, 0)` when let go. Only called when [`analogico`](Self::analogico).
    fn mover(&mut self, _x: f32, _y: f32) {}
}

/// Records what was asked, in order (tests and the prototype's log).
#[derive(Default, Debug)]
pub struct Registro {
    pub lineas: Vec<String>,
}
impl SalidaControles for Registro {
    fn tecla(&mut self, nombre: &str, estado: Estado) {
        let e = match estado {
            Estado::Tap => "tap",
            Estado::Down => "down",
            Estado::Up => "up",
        };
        self.lineas.push(format!("{nombre} {e}"));
    }
    fn mirar(&mut self, dx: f32, dy: f32) {
        self.lineas.push(format!("mirar {dx:.1} {dy:.1}"));
    }
    fn chat(&mut self, texto: &str) {
        self.lineas.push(format!("chat {texto}"));
    }
    fn nota(&mut self, texto: &str) {
        self.lineas.push(format!("# {texto}"));
    }
}

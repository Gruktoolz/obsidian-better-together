use crate::gamepad::{Button, PadState};
use crate::keybinds;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashSet};
use std::io::{self, Write};
use std::path::Path;
use winit::keyboard::{Key, KeyCode, NamedKey, NativeKeyCode, PhysicalKey};

#[derive(Clone, Copy)]
pub struct Action {
    pub id: &'static str,
    pub label: &'static str,
    pub defaults: &'static [&'static str],
    movement: [i8; 2],
    look: [i8; 2],
    button: Option<Button>,
    trigger: Option<usize>,
}

macro_rules! action {
    ($id:literal, $label:literal, [$($key:literal),+], $movement:expr, $look:expr, $button:expr, $trigger:expr) => {
        Action {
            id: concat!("key.keypad.", $id),
            label: $label,
            defaults: &[$($key),+],
            movement: $movement,
            look: $look,
            button: $button,
            trigger: $trigger,
        }
    };
}

const ZERO: [i8; 2] = [0, 0];
pub const ACTIONS: [Action; 18] = [
    action!(
        "forward",
        "Forward",
        ["up", "keypad.8"],
        [0, 1],
        ZERO,
        None,
        None
    ),
    action!(
        "back",
        "Backward",
        ["down", "keypad.2"],
        [0, -1],
        ZERO,
        None,
        None
    ),
    action!(
        "left",
        "Left",
        ["left", "keypad.4"],
        [-1, 0],
        ZERO,
        None,
        None
    ),
    action!(
        "right",
        "Right",
        ["right", "keypad.6"],
        [1, 0],
        ZERO,
        None,
        None
    ),
    action!("look_up", "Look up", ["2"], ZERO, [0, 1], None, None),
    action!("look_down", "Look down", ["8"], ZERO, [0, -1], None, None),
    action!("look_left", "Look left", ["4"], ZERO, [-1, 0], None, None),
    action!("look_right", "Look right", ["6"], ZERO, [1, 0], None, None),
    action!("attack", "Attack", ["1"], ZERO, ZERO, None, Some(1)),
    action!("use", "Use", ["3"], ZERO, ZERO, None, Some(0)),
    action!(
        "jump",
        "Jump",
        ["5", "keypad.5", "enter", "keypad.enter"],
        ZERO,
        ZERO,
        Some(Button::South),
        None
    ),
    action!(
        "sneak",
        "Sneak",
        ["0", "keypad.0"],
        ZERO,
        ZERO,
        Some(Button::RightStick),
        None
    ),
    action!(
        "inventory",
        "Inventory",
        ["7"],
        ZERO,
        ZERO,
        Some(Button::North),
        None
    ),
    action!(
        "next_slot",
        "Next hotbar slot",
        ["9"],
        ZERO,
        ZERO,
        Some(Button::RightBumper),
        None
    ),
    action!(
        "forward_left",
        "Forward + left",
        ["keypad.7"],
        [-1, 1],
        ZERO,
        None,
        None
    ),
    action!(
        "forward_right",
        "Forward + right",
        ["keypad.9"],
        [1, 1],
        ZERO,
        None,
        None
    ),
    action!(
        "back_left",
        "Backward + left",
        ["keypad.1"],
        [-1, -1],
        ZERO,
        None,
        None
    ),
    action!(
        "back_right",
        "Backward + right",
        ["keypad.3"],
        [1, -1],
        ZERO,
        None,
        None
    ),
];

fn key_code(name: &str) -> Option<KeyCode> {
    keybinds::key_code(name).or_else(|| keybinds::key_code(&format!("key.keyboard.{name}")))
}

#[derive(Clone, Debug, Default, Eq, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    pub enabled: bool,
    pub bindings: BTreeMap<String, Vec<String>>,
}

impl Settings {
    pub fn keys(&self, action: &str) -> Vec<&str> {
        if let Some(keys) = self.bindings.get(action) {
            return keys.iter().map(String::as_str).collect();
        }
        ACTIONS
            .iter()
            .find(|entry| entry.id == action)
            .map_or_else(Vec::new, |entry| entry.defaults.to_vec())
    }

    pub fn set(&mut self, action: &str, key: &str) {
        self.bindings
            .insert(action.to_owned(), vec![key.to_owned()]);
    }

    pub fn reset(&mut self, action: &str) {
        self.bindings.remove(action);
    }

    pub fn menu_button(&self, key: KeyCode) -> Option<Button> {
        match key {
            KeyCode::ArrowUp => Some(Button::DPadUp),
            KeyCode::ArrowDown => Some(Button::DPadDown),
            KeyCode::ArrowLeft => Some(Button::DPadLeft),
            KeyCode::ArrowRight => Some(Button::DPadRight),
            KeyCode::Enter | KeyCode::NumpadEnter | KeyCode::Space => Some(Button::South),
            KeyCode::Escape => Some(Button::East),
            _ => ACTIONS.iter().find_map(|action| {
                action.button.filter(|_| {
                    self.keys(action.id)
                        .iter()
                        .any(|name| key_code(name) == Some(key))
                })
            }),
        }
    }

    pub fn load(path: &Path) -> io::Result<Self> {
        match std::fs::File::open(path) {
            Ok(file) => Ok(serde_json::from_reader(io::BufReader::new(file))?),
            Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(Self::default()),
            Err(error) => Err(error),
        }
    }

    pub fn save(&self, path: &Path) -> io::Result<()> {
        if Self::load(path).as_ref().is_ok_and(|saved| saved == self) {
            return Ok(());
        }
        let directory = path
            .parent()
            .filter(|parent| !parent.as_os_str().is_empty())
            .unwrap_or(Path::new("."));
        std::fs::create_dir_all(directory)?;
        use std::sync::atomic::{AtomicU64, Ordering};
        static SERIAL: AtomicU64 = AtomicU64::new(0);
        let (temporary, mut file) = loop {
            let serial = SERIAL.fetch_add(1, Ordering::Relaxed);
            let temporary = directory.join(format!(".keypad-{}-{serial}.tmp", std::process::id()));
            match std::fs::OpenOptions::new()
                .write(true)
                .create_new(true)
                .open(&temporary)
            {
                Ok(file) => break (temporary, file),
                Err(error) if error.kind() == io::ErrorKind::AlreadyExists => continue,
                Err(error) => return Err(error),
            }
        };
        let result = (|| {
            serde_json::to_writer_pretty(&mut file, self)?;
            file.write_all(b"\n")?;
            file.sync_all()?;
            drop(file);
            std::fs::rename(&temporary, path)
        })();
        if result.is_err() {
            let _ = std::fs::remove_file(temporary);
        }
        result
    }
}

#[derive(Default)]
pub struct Keypad {
    settings: Settings,
    mapped: [HashSet<KeyCode>; 18],
    held: HashSet<KeyCode>,
    pending: HashSet<KeyCode>,
}

impl Keypad {
    pub fn configure(&mut self, settings: Settings) {
        if self.settings != settings {
            self.clear();
            self.mapped = ACTIONS.map(|action| {
                settings
                    .keys(action.id)
                    .into_iter()
                    .filter_map(key_code)
                    .collect()
            });
            self.settings = settings;
        }
    }

    pub(crate) fn settings(&self) -> &Settings {
        &self.settings
    }

    pub fn clear(&mut self) {
        self.held.clear();
        self.pending.clear();
    }

    pub fn key(&mut self, key: KeyCode, down: bool) -> bool {
        if !self.settings.enabled || !self.mapped.iter().any(|keys| keys.contains(&key)) {
            return false;
        }
        if down {
            if self.held.insert(key) {
                self.pending.insert(key);
            }
        } else {
            self.held.remove(&key);
        }
        true
    }

    pub fn state(&self) -> PadState {
        self.snapshot(&HashSet::new())
    }

    pub fn poll(&mut self) -> PadState {
        let pending = std::mem::take(&mut self.pending);
        self.snapshot(&pending)
    }

    fn snapshot(&self, pending: &HashSet<KeyCode>) -> PadState {
        let mut pad = PadState::default();
        // Track each direction independently so aliases cannot outweigh an opposite direction.
        let mut positive = [false; 2];
        let mut negative = [false; 2];
        for (action, keys) in ACTIONS.iter().zip(&self.mapped) {
            if keys.is_disjoint(&self.held) && keys.is_disjoint(pending) {
                continue;
            }
            for axis in 0..2 {
                positive[axis] |= action.movement[axis] > 0;
                negative[axis] |= action.movement[axis] < 0;
                pad.right[axis] += f32::from(action.look[axis]);
            }
            if let Some(button) = action.button {
                pad.set(button, true);
            }
            if let Some(trigger) = action.trigger {
                pad.triggers[trigger] = 1.0;
            }
        }
        pad.left =
            std::array::from_fn(|axis| f32::from(positive[axis]) - f32::from(negative[axis]));
        let length = pad.left[0].hypot(pad.left[1]).max(1.0);
        pad.left = pad.left.map(|axis| axis / length);
        pad
    }
}

pub fn resolve_key(physical: PhysicalKey, logical: &Key) -> Option<KeyCode> {
    match physical {
        PhysicalKey::Code(code) => return Some(code),
        PhysicalKey::Unidentified(NativeKeyCode::Android(code)) => match code {
            23 => return Some(KeyCode::Enter),
            268 => return Some(KeyCode::Numpad7),
            269 => return Some(KeyCode::Numpad1),
            270 => return Some(KeyCode::Numpad9),
            271 => return Some(KeyCode::Numpad3),
            _ => {}
        },
        _ => {}
    }
    (*logical == Key::Named(NamedKey::Enter)).then_some(KeyCode::Enter)
}

pub use crate::android_gamepad::InputMode;
use crate::android_gamepad::{Devices, Selection};
use crate::gamepad::PadState;
use crate::keypad::{Keypad, Settings};
use std::sync::{LazyLock, Mutex, MutexGuard};
use winit::{event::DeviceEvent, keyboard::KeyCode};

#[derive(Default)]
struct Runtime {
    selection: Selection,
    devices: Devices,
    keypad: Keypad,
}

static RUNTIME: LazyLock<Mutex<Runtime>> = LazyLock::new(|| Mutex::new(Runtime::default()));

fn runtime() -> MutexGuard<'static, Runtime> {
    RUNTIME.lock().unwrap_or_else(|error| error.into_inner())
}

impl Runtime {
    fn note(&mut self, kind: InputMode) -> bool {
        let had_controller = self.selection.active() == InputMode::Controller;
        let accepted = self.selection.note(kind);
        if had_controller && self.selection.active() != InputMode::Controller {
            self.devices.clear();
        }
        accepted
    }

    fn gamepad(&mut self) -> PadState {
        if self.selection.active() == InputMode::Controller {
            self.devices.poll()
        } else {
            PadState::default()
        }
    }
}

pub fn input_mode() -> InputMode {
    runtime().selection.mode()
}

pub fn active_input() -> InputMode {
    runtime().selection.active()
}

pub fn configure_input(mode: InputMode) {
    let mut rt = runtime();
    if rt.selection.configure(mode) {
        rt.devices.clear();
        rt.keypad.clear();
    }
}

pub fn note_input(kind: InputMode) -> bool {
    runtime().note(kind)
}

pub fn gamepad_event(id: i32, event: &DeviceEvent) -> bool {
    let mut rt = runtime();
    let allowed = matches!(rt.selection.mode(), InputMode::Auto | InputMode::Controller);
    let activity = match *event {
        DeviceEvent::Motion { axis, value } => allowed && rt.devices.axis(id, axis, value),
        DeviceEvent::Button { button, state } => {
            allowed && rt.devices.key(id, button, state.is_pressed())
        }
        DeviceEvent::Removed => {
            rt.devices.clear();
            return false;
        }
        _ => return false,
    };
    if activity {
        rt.note(InputMode::Controller);
    }
    true
}

pub fn retain_gamepads(ids: &[i32]) {
    runtime().devices.retain(ids);
}

pub fn clear_gamepads() {
    runtime().devices.clear();
}

pub fn active_gamepad_id() -> Option<i32> {
    let rt = runtime();
    if rt.selection.active() == InputMode::Controller {
        rt.devices.active_id()
    } else {
        None
    }
}

pub fn gamepad_state() -> PadState {
    runtime().gamepad()
}

pub fn configure_keypad_settings(settings: Settings) {
    runtime().keypad.configure(settings);
}

pub fn configure_keypad(enabled: bool) {
    let mut rt = runtime();
    let mut settings = rt.keypad.settings().clone();
    settings.enabled = enabled;
    rt.keypad.configure(settings);
}

pub fn keypad_enabled() -> bool {
    runtime().keypad.settings().enabled
}

pub fn keypad_key(key: KeyCode, down: bool) -> bool {
    let mut rt = runtime();
    rt.selection.mode() != InputMode::Controller && rt.keypad.key(key, down)
}

pub fn clear_keypad() {
    runtime().keypad.clear();
}

pub fn keypad_state() -> PadState {
    runtime().keypad.poll()
}

pub fn pad_state() -> PadState {
    let mut rt = runtime();
    rt.keypad.poll().merge(&rt.gamepad())
}

#[cfg(test)]
#[path = "android_runtime/tests/mod.rs"]
mod tests;

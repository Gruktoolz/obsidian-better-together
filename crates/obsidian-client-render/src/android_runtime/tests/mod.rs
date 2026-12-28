use super::*;
use crate::gamepad::Button;
use crate::keypad::{ACTIONS, resolve_key};
use winit::event::ElementState::{Pressed, Released};
use winit::keyboard::{Key, NamedKey, NativeKeyCode, PhysicalKey};

#[test]
fn global_modes_and_frame_polling() {
    configure_input(InputMode::Controller);
    assert!(!note_input(InputMode::Touch));
    assert!(!note_input(InputMode::Auto));
    configure_input(InputMode::Auto);
    assert_eq!(active_input(), InputMode::Touch);
    assert!(note_input(InputMode::KeyboardMouse));

    for state in [Pressed, Released] {
        assert!(gamepad_event(
            10,
            &DeviceEvent::Button { button: 96, state }
        ));
    }
    assert_eq!(active_gamepad_id(), Some(10));
    assert!(gamepad_state().held(Button::South));
    assert_eq!(gamepad_state(), PadState::default());

    let press = DeviceEvent::Button {
        button: 96,
        state: Pressed,
    };
    assert!(gamepad_event(10, &press));
    assert!(note_input(InputMode::Touch));
    assert!(note_input(InputMode::Controller));
    assert_eq!(gamepad_state(), PadState::default());

    assert!(gamepad_event(10, &press));
    retain_gamepads(&[11]);
    assert_eq!(active_gamepad_id(), None);
    assert!(gamepad_event(11, &press));
    assert!(!gamepad_event(10, &DeviceEvent::Removed));
    assert_eq!(active_gamepad_id(), None);

    assert!(!keypad_key(KeyCode::Digit5, true));
    configure_keypad(true);
    assert!(!keypad_key(KeyCode::KeyQ, true));
    assert!(keypad_key(KeyCode::Digit5, true));
    assert!(keypad_key(KeyCode::Digit5, false));
    assert!(pad_state().held(Button::South));
    assert_eq!(pad_state(), PadState::default());

    assert!(keypad_key(KeyCode::Digit7, true));
    assert!(gamepad_event(10, &press));
    let combined = pad_state();
    assert!(combined.held(Button::North) && combined.held(Button::South));
    configure_input(InputMode::Auto);
    assert_eq!(pad_state(), combined);
    configure_input(InputMode::Touch);
    assert_eq!(pad_state(), PadState::default());
    assert!(gamepad_event(10, &press));
    assert_eq!(active_input(), InputMode::Touch);
    assert_eq!(pad_state(), PadState::default());
    configure_keypad(false);
    configure_input(InputMode::Auto);
}

#[test]
fn device_axes_and_short_reports() {
    let mut devices = Devices::default();
    assert!(!devices.axis(1, 24, 1.0));
    assert!(!devices.axis(1, 1, f64::NAN));
    assert_eq!(devices.active_id(), None);
    assert!(devices.axis(1, 1, -2.0));
    assert_eq!(devices.state().left, [0.0, 1.0]);
    assert!(!devices.axis(1, 1, -1.0));
    assert!(devices.key(1, 19, true));
    assert!(!devices.key(1, 19, true));
    assert!(devices.axis(1, 16, -1.0));
    assert!(!devices.axis(1, 16, 0.0));
    assert!(devices.state().held(Button::DPadUp));
    assert!(devices.axis(1, 23, 0.75));
    assert!(!devices.axis(1, 23, 0.0));
    assert!(devices.key(1, 105, true));
    assert!(!devices.key(1, 105, false));
    assert_eq!(devices.state().triggers, [0.0, 0.0]);
    assert_eq!(devices.poll().triggers, [0.75, 1.0]);
    assert_eq!(devices.poll().triggers, [0.0, 0.0]);
    devices.retain(&[]);
    assert_eq!(devices.poll(), PadState::default());
}

#[test]
fn keypad_aliases_and_independent_axes() {
    let mut keypad = Keypad::default();
    let mut settings = Settings {
        enabled: true,
        ..Settings::default()
    };
    settings.set("key.keypad.inventory", "q");
    keypad.configure(settings.clone());
    assert_eq!(settings.menu_button(KeyCode::KeyQ), Some(Button::North));
    assert_eq!(
        settings.menu_button(KeyCode::ArrowLeft),
        Some(Button::DPadLeft)
    );
    assert_eq!(settings.menu_button(KeyCode::Space), Some(Button::South));
    for (raw, expected) in [
        (23, KeyCode::Enter),
        (268, KeyCode::Numpad7),
        (269, KeyCode::Numpad1),
        (270, KeyCode::Numpad9),
        (271, KeyCode::Numpad3),
    ] {
        assert_eq!(
            resolve_key(
                PhysicalKey::Unidentified(NativeKeyCode::Android(raw)),
                &Key::Named(NamedKey::Tab)
            ),
            Some(expected)
        );
    }
    for key in [
        KeyCode::Numpad7,
        KeyCode::ArrowUp,
        KeyCode::Digit6,
        KeyCode::Digit2,
        KeyCode::Digit1,
        KeyCode::Digit3,
    ] {
        assert!(keypad.key(key, true));
    }
    let state = keypad.state();
    assert_eq!(
        state.left,
        [
            -std::f32::consts::FRAC_1_SQRT_2,
            std::f32::consts::FRAC_1_SQRT_2
        ]
    );
    assert_eq!(state.right, [1.0, 1.0]);
    assert_eq!(state.triggers, [1.0, 1.0]);
    keypad.configure(Settings::default());
    assert_eq!(keypad.poll(), PadState::default());
    keypad.configure(settings);
    keypad.key(KeyCode::ArrowUp, true);
    keypad.key(KeyCode::Numpad8, true);
    keypad.key(KeyCode::ArrowUp, false);
    assert_eq!(keypad.state().left, [0.0, 1.0]);
    keypad.clear();
    assert_eq!(keypad.poll(), PadState::default());

    let defaults = Settings {
        enabled: true,
        ..Settings::default()
    };
    for action in ACTIONS {
        keypad.configure(defaults.clone());
        for name in defaults.keys(action.id) {
            let code = crate::keybinds::key_code(&format!("key.keyboard.{name}")).unwrap();
            assert!(keypad.key(code, true), "{name}");
        }
        keypad.clear();
    }
}

#[test]
fn settings_roundtrip_and_no_write_for_unchanged() {
    let directory =
        std::env::temp_dir().join(format!("obsidian-input-settings-{}", std::process::id()));
    let path = directory.join("profile.json");
    let mut settings = Settings::default();
    settings.save(&path).unwrap();
    assert!(!path.exists());
    settings.enabled = true;
    settings.set("key.keypad.jump", "q");
    settings.save(&path).unwrap();
    assert_eq!(Settings::load(&path).unwrap(), settings);
    let compact = serde_json::to_vec(&settings).unwrap();
    std::fs::write(&path, &compact).unwrap();
    settings.save(&path).unwrap();
    assert_eq!(std::fs::read(&path).unwrap(), compact);
    std::fs::remove_file(path).unwrap();
    std::fs::remove_dir(directory).unwrap();
}

//! Obsidian (module `entrada-fisica`): a mouse, a captured mouse and a gamepad on Android. Upstream
//! winit turns every motion event into a touch, so a mouse click was a finger and a gamepad's
//! sticks were dropped. Here a mouse gives `CursorMoved`, `MouseInput` and `MouseWheel`; a mouse
//! the game captured (pointer capture) gives `DeviceEvent::MouseMotion`, as on a desktop; and a
//! gamepad's sticks, triggers and buttons are kept for the game to read each frame
//! (`gamepad_state`), as a desktop game reads its pad.
use std::sync::atomic::{AtomicU32, Ordering};

use android_activity::input::{
    Axis, Button, KeyEvent, Keycode, MotionAction, MotionEvent, Source, ToolType,
};

use crate::dpi::PhysicalPosition;
use crate::event::{DeviceEvent, ElementState, MouseButton, MouseScrollDelta, TouchPhase, WindowEvent};

/// What sent a motion event.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub(crate) enum Origin {
    Finger,
    Mouse,
    /// A mouse while the game holds pointer capture: its x and y are movements, not positions.
    CapturedMouse,
    Gamepad,
}

const SOURCE_CLASS_POINTER_MOUSE: u32 = 0x2002; // SOURCE_MOUSE
const SOURCE_MOUSE_RELATIVE: u32 = 0x0002_0004;
const SOURCE_GAMEPAD: u32 = 0x0401;

pub(crate) fn origin(event: &MotionEvent<'_>) -> Origin {
    let source = event.source();
    let bits: u32 = source.into();
    if bits & SOURCE_MOUSE_RELATIVE == SOURCE_MOUSE_RELATIVE {
        Origin::CapturedMouse
    } else if source.is_joystick_class() {
        Origin::Gamepad
    } else if bits & SOURCE_CLASS_POINTER_MOUSE == SOURCE_CLASS_POINTER_MOUSE
        || (event.pointer_count() > 0 && event.pointer_at_index(0).tool_type() == ToolType::Mouse)
    {
        Origin::Mouse
    } else {
        Origin::Finger
    }
}

/// What a mouse event becomes.
pub(crate) enum Out {
    Window(WindowEvent),
    Device(DeviceEvent),
}

fn button(button: Button) -> Option<MouseButton> {
    Some(match button {
        Button::Primary => MouseButton::Left,
        Button::Secondary => MouseButton::Right,
        Button::Tertiary => MouseButton::Middle,
        Button::Back => MouseButton::Back,
        Button::Forward => MouseButton::Forward,
        _ => return None,
    })
}

/// A mouse's (or a captured mouse's) event, in the window's pixels (`scale`: the buffer's size
/// over the screen's, as for touches).
pub(crate) fn mouse(
    event: &MotionEvent<'_>,
    origin: Origin,
    scale: (f64, f64),
    device_id: crate::event::DeviceId,
    emit: &mut dyn FnMut(Out),
) {
    let pointer = event.pointer_at_index(0);
    MOUSE_SEEN.store(true, Ordering::Relaxed);
    match event.action() {
        // The game holds the pointer but Android has not captured it (it comes a moment later and is lost
        // with the window's focus; some phones never grant it): the camera turns by the pointer's move.
        MotionAction::HoverMove | MotionAction::Move | MotionAction::HoverEnter
            if origin == Origin::Mouse && CAPTURE_WANTED.load(Ordering::Relaxed) =>
        {
            let relative = (pointer.axis_value(Axis::RelativeX), pointer.axis_value(Axis::RelativeY));
            let (dx, dy) = free_motion(relative, (pointer.x(), pointer.y()), event.action() == MotionAction::HoverEnter);
            if dx != 0.0 || dy != 0.0 {
                emit(Out::Device(DeviceEvent::MouseMotion { delta: (f64::from(dx), f64::from(dy)) }));
            }
        },
        MotionAction::HoverMove | MotionAction::Move | MotionAction::HoverEnter => {
            if origin == Origin::CapturedMouse {
                // Every movement of the batch: a fast flick spans several samples.
                for past in pointer.history() {
                    emit(Out::Device(DeviceEvent::MouseMotion {
                        delta: (f64::from(past.x()), f64::from(past.y())),
                    }));
                }
                emit(Out::Device(DeviceEvent::MouseMotion {
                    delta: (f64::from(pointer.x()), f64::from(pointer.y())),
                }));
            } else {
                emit(Out::Window(WindowEvent::CursorMoved {
                    device_id,
                    position: PhysicalPosition::new(
                        f64::from(pointer.x()) * scale.0,
                        f64::from(pointer.y()) * scale.1,
                    ),
                }));
            }
        },
        MotionAction::ButtonPress | MotionAction::ButtonRelease => {
            if let Some(b) = button(event.action_button()) {
                let state = if event.action() == MotionAction::ButtonPress {
                    ElementState::Pressed
                } else {
                    ElementState::Released
                };
                emit(Out::Window(WindowEvent::MouseInput { device_id, state, button: b }));
            }
        },
        MotionAction::Scroll => {
            let x = pointer.axis_value(Axis::Hscroll);
            let y = pointer.axis_value(Axis::Vscroll);
            emit(Out::Window(WindowEvent::MouseWheel {
                device_id,
                delta: MouseScrollDelta::LineDelta(-x, y),
                phase: TouchPhase::Moved,
            }));
        },
        MotionAction::HoverExit => {
            *LAST_POINT.lock().unwrap_or_else(|e| e.into_inner()) = None;
            emit(Out::Window(WindowEvent::CursorLeft { device_id }));
        },
        // Down and Up come with ButtonPress and ButtonRelease, which say which button.
        _ => {},
    }
}

// ------------------------------------------------------------------ what the player has plugged in

/// A key of a physical keyboard came (not the on-screen keyboard's, not a pad's): the engine's list of
/// connected devices (`reportInputDevices`) can be wrong or late, the events are not.
static PHYSICAL_KEY: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
/// A real mouse's event came.
static MOUSE_SEEN: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
/// The game holds the pointer (`capture(true)`): a mouse turns the camera, captured by Android or not.
static CAPTURE_WANTED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
/// Where a mouse Android has not captured was at its last event (for the move since).
static LAST_POINT: std::sync::Mutex<Option<(f32, f32)>> = std::sync::Mutex::new(None);

/// The keys of a keyboard: letters, digits, punctuation, Enter, Escape, the arrows, modifiers, F-keys, the keypad.
fn typing_key(code: u32) -> bool {
    matches!(code, 7..=16 | 19..=22 | 29..=62 | 66..=77 | 81 | 92 | 93 | 111..=124 | 131..=163)
}

/// Notes a key press that comes from a physical keyboard: a key of a keyboard, from a real device
/// (`-1` is the system's virtual keyboard: the on-screen one's Enter and Delete), with a scan code, not a pad's.
pub(crate) fn note_key(key: &KeyEvent<'_>) {
    let source: u32 = key.source().into();
    let from_pad = source & SOURCE_GAMEPAD == SOURCE_GAMEPAD || Source::from(source).is_joystick_class();
    if !from_pad && key.device_id() != -1 && key.scan_code() != 0 && typing_key(key.key_code().into()) {
        PHYSICAL_KEY.store(true, Ordering::Relaxed);
    }
}

/// A mouse's side button also comes as the Back or Forward KEY (Android's own reading of it). While the game holds the
/// mouse that key is the mouse's «button 4/5» (already given by the motion event's button state), not the phone's Back.
pub(crate) fn mouse_side_key(key: &KeyEvent<'_>) -> bool {
    let source: u32 = key.source().into();
    matches!(key.key_code(), Keycode::Back | Keycode::Forward)
        && source & SOURCE_CLASS_POINTER_MOUSE == SOURCE_CLASS_POINTER_MOUSE
        && CAPTURE_WANTED.load(Ordering::Relaxed)
}

/// Whether a physical keyboard's key has come since the game started.
pub fn physical_keyboard_seen() -> bool {
    PHYSICAL_KEY.load(Ordering::Relaxed)
}

/// Whether a real mouse's event has come since the game started.
pub fn mouse_seen() -> bool {
    MOUSE_SEEN.load(Ordering::Relaxed)
}

/// How far a mouse Android has not captured went: its relative axes when it has them, else the move of its
/// pointer since the last event (some phones' Bluetooth and OTG mice carry none).
fn free_motion(relative: (f32, f32), at: (f32, f32), reset: bool) -> (f32, f32) {
    let mut last = LAST_POINT.lock().unwrap_or_else(|e| e.into_inner());
    let before = if reset { None } else { *last };
    *last = Some(at);
    if relative != (0.0, 0.0) {
        return relative;
    }
    before.map_or((0.0, 0.0), |(x, y)| (at.0 - x, at.1 - y))
}

// ------------------------------------------------------------------ gamepad

/// The pad's buttons, in `obsidian_client::gamepad::Button`'s order: South, East, West, North,
/// left and right bumper, left and right trigger, Select, Start, left and right stick, D-pad up,
/// down, left and right.
static PAD_BUTTONS: AtomicU32 = AtomicU32::new(0);
/// Left stick x and y, right stick x and y, left and right trigger, hat x and y (f32 bits).
static PAD_AXES: [AtomicU32; 8] = [const { AtomicU32::new(0) }; 8];
/// Counts every gamepad event, so the game can tell a pad was used since it last looked.
static PAD_EVENTS: AtomicU32 = AtomicU32::new(0);

pub(crate) fn gamepad_motion(event: &MotionEvent<'_>) {
    let p = event.pointer_at_index(0);
    let axes = [
        p.axis_value(Axis::X),
        p.axis_value(Axis::Y),
        p.axis_value(Axis::Z),
        p.axis_value(Axis::Rz),
        p.axis_value(Axis::Ltrigger).max(p.axis_value(Axis::Brake)),
        p.axis_value(Axis::Rtrigger).max(p.axis_value(Axis::Gas)),
        p.axis_value(Axis::HatX),
        p.axis_value(Axis::HatY),
    ];
    for (slot, value) in PAD_AXES.iter().zip(axes) {
        slot.store(value.to_bits(), Ordering::Relaxed);
    }
    PAD_EVENTS.fetch_add(1, Ordering::Relaxed);
}

fn pad_bit(key: Keycode) -> Option<u32> {
    Some(match key {
        Keycode::ButtonA => 0,
        Keycode::ButtonB => 1,
        Keycode::ButtonX => 2,
        Keycode::ButtonY => 3,
        Keycode::ButtonL1 => 4,
        Keycode::ButtonR1 => 5,
        Keycode::ButtonL2 => 6,
        Keycode::ButtonR2 => 7,
        Keycode::ButtonSelect => 8,
        Keycode::ButtonStart | Keycode::ButtonMode => 9,
        Keycode::ButtonThumbl => 10,
        Keycode::ButtonThumbr => 11,
        Keycode::DpadUp => 12,
        Keycode::DpadDown => 13,
        Keycode::DpadLeft => 14,
        Keycode::DpadRight => 15,
        _ => return None,
    })
}

/// A gamepad's button: kept for the game and not passed on as a key. A keyboard's arrows also
/// send D-pad key codes, so only a key from a gamepad or joystick counts. False: not a pad's.
pub(crate) fn gamepad_key(key: &KeyEvent<'_>, down: bool) -> bool {
    let source: u32 = key.source().into();
    let from_pad =
        source & SOURCE_GAMEPAD == SOURCE_GAMEPAD || Source::from(source).is_joystick_class();
    let Some(bit) = pad_bit(key.key_code()).filter(|_| from_pad) else {
        return false;
    };
    if down {
        PAD_BUTTONS.fetch_or(1 << bit, Ordering::Relaxed);
    } else {
        PAD_BUTTONS.fetch_and(!(1 << bit), Ordering::Relaxed);
    }
    PAD_EVENTS.fetch_add(1, Ordering::Relaxed);
    true
}

/// The pad's buttons (see `PAD_BUTTONS`), axes (see `PAD_AXES`) and event count.
pub fn gamepad_state() -> (u32, [f32; 8], u32) {
    let axes = std::array::from_fn(|i| f32::from_bits(PAD_AXES[i].load(Ordering::Relaxed)));
    (PAD_BUTTONS.load(Ordering::Relaxed), axes, PAD_EVENTS.load(Ordering::Relaxed))
}

// ------------------------------------------------------------------ pointer capture

/// Set by the game: asks the activity for pointer capture (true) or to release it.
static CAPTURE_HANDLER: std::sync::OnceLock<fn(bool) -> bool> = std::sync::OnceLock::new();

pub fn set_pointer_capture_handler(handler: fn(bool) -> bool) {
    let _ = CAPTURE_HANDLER.set(handler);
}

/// `Window::set_cursor_grab`: Locked asks for pointer capture, None releases it.
pub(crate) fn capture(on: bool) -> bool {
    let done = CAPTURE_HANDLER.get().is_some_and(|handler| handler(on));
    // Wanted only when the game's grab went through (a phone played by touch is refused it).
    CAPTURE_WANTED.store(on && done, Ordering::Relaxed);
    *LAST_POINT.lock().unwrap_or_else(|e| e.into_inner()) = None;
    done
}

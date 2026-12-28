//! Compact Obsidian-owned touch artwork embedded in the Android renderer.
//!
//! The blank plate is used for user-added keys, while the original game
//! sprites remain responsible for built-in HUD actions. Only the joystick pieces are added to the native atlas.
pub const BUTTON_SOURCE: &[u8] =
    include_bytes!("../assets/android-ui/touch-v1/source/large_button.png");
#[cfg(target_os = "android")]
pub const JOYSTICK_FRAME: &[u8] =
    include_bytes!("../assets/android-ui/touch-v1/source/joystick_frame.png");
#[cfg(target_os = "android")]
pub const JOYSTICK_KNOB: &[u8] =
    include_bytes!("../assets/android-ui/touch-v1/source/joystick_knob.png");

//! The client's input layer, below gameplay and screens: key bindings and their
//! names, toggle keys, mouse settings, controllers, the clipboard and window
//! options. obsidian-client re-exports each module under its old path
//! (`obsidian_client::keybinds`, ...).
#![forbid(unsafe_code)]
pub mod actions;
pub mod clipboard;
pub mod gamepad;
pub mod gameplay_guide;
pub mod held;
pub mod input;
pub mod input_source;
pub mod interaction_input;
pub mod key_names;
pub mod keybinds;
pub mod keymapping;
pub mod modifiers;
pub mod mouse;
// obsidian:hook controles-perfiles
pub mod perfiles;
pub mod radial;
pub mod snap;
// obsidian:hook touch
pub mod touch;
pub mod window;

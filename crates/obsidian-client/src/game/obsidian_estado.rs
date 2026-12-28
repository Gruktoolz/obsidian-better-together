//! All of Obsidian's state inside `Game`, in one field (`Game::obs`): the profile controls' engine, the editor flag, the phone's automatic
//! quality and the inventory touch shift. One field means `game.rs` carries one declaration and one initializer for Obsidian, however
//! much state Obsidian adds (docs: obsidian/modulos/obsidian-estado.md).
use super::*;

#[derive(Default)]
pub(super) struct ObsEstado {
    /// The profile controls' engine (None: the classic touch HUD).
    #[cfg(target_os = "android")]
    pub perfiles: Option<obsidian_perfiles::Perfiles>,
    /// The editor was opened over the game: the profile files are read again when the game comes back.
    #[cfg(target_os = "android")]
    pub recargar: obsidian_perfiles::ObsEditor,
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    pub sobre_juego: bool,
    /// Obsidian's automatic quality (game/phone_perf.rs).
    pub phone_perf: phone_perf::PhonePerf,
    /// Obsidian Reborn's free camera (game/obsidian_camara_libre.rs).
    pub camara: obsidian_camara_libre::FreeCamera,
    /// The first-person body's vertices, drawn in the hand's pass (game/obsidian_cuerpo.rs).
    pub cuerpo: std::cell::RefCell<Vec<obsidian_client::mesher::Vertex>>,
    /// Tap-to-toggle Shift for inventory quick-move.
    #[cfg(target_os = "android")]
    pub inventory_shift: bool,
    /// What the player used last: the touch controls hide while it is a keyboard, mouse or pad.
    #[cfg(target_os = "android")]
    pub fuente: obsidian_entrada::Fuente,
    /// What holds a custom HUD wheel open (the keyboard and mouse, or the pad), and which wheel
    /// they open next (the last one used).
    #[cfg(target_os = "android")]
    pub rueda: Option<obsidian_entrada::Fuente>,
    #[cfg(target_os = "android")]
    pub rueda_n: usize,
}

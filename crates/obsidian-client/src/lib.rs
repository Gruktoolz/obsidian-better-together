//! Gameplay and startup, above the reusable client library.
// No `#![recursion_limit]` or other inner attribute obsidian-mixins doesn't know here: the
// launcher's obsidian-mixins then rejects every native mod targeting this crate (#8169).
// Unsafe only in the Android activity bridge (JNI, ADPF), allowed there alone.
#![deny(unsafe_code)]
extern crate self as obsidian_client;
pub use obsidian_client_lib::*;
#[cfg(target_os = "android")]
#[allow(unsafe_code)]
// obsidian:hook activity-bridge
pub mod android;
pub mod engine_contract;
pub mod entry;
pub mod game;
// obsidian:hook arranque-rapido
// obsidian:hook precarga
// obsidian:hook archivos
pub mod obsidian_files;
// obsidian:hook entrada-fluida
pub mod obsidian_latency;
// obsidian:hook precarga
pub mod obsidian_prewarm;
#[cfg(target_os = "android")]
// obsidian:hook entrada-tactil
pub mod obsidian_refresco; // obsidian:hook entrada-tactil
// obsidian:hook estabilidad
pub mod mod_api;
pub mod mojang_objects;
mod obsidian_look;
pub mod obsidian_stall;

#[cfg(test)]
mod brewing_speed_load_tests;
#[cfg(test)]
mod living_death_tests;

/// The game's command line: the process arguments, or on Android the activity's.
pub fn launch_args() -> std::vec::IntoIter<String> {
    #[cfg(target_os = "android")]
    return crate::android::arguments().into_iter();
    #[cfg(not(target_os = "android"))]
    std::env::args().skip(1).collect::<Vec<_>>().into_iter()
}

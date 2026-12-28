//! Obsidian (module `controles-perfiles`): touch controls driven by data. A profile is a JSON file; this module is the
//! whole logic (no window, no GPU), so it is tested without a phone. The game plugs in through [`salida::SalidaControles`].
//!
//! Spec: `controles-prototipo/ESPECIFICACION.md`. Plan: `controles-prototipo/INTEGRACION.md`. The Kotlin prototype
//! (`controles-prototipo/`) is the same system, file by file: `Modelo.kt` -> `modelo.rs`, `Acciones.kt` -> `acciones.rs`,
//! `Motor.kt` -> `motor.rs`, `Salida.kt` -> `salida.rs`.
pub mod acciones;
pub mod modelo;
pub mod motor;
pub mod salida;
pub mod uso;

/// The profiles that ship with the game (the same JSON as the prototype's `assets/perfiles`).
pub mod fabrica {
    /// The default: Minecraft Bedrock's touch layout, measured from a screenshot of Bedrock.
    pub const BEDROCK: &str = include_str!("fabrica/bedrock.json");
    pub const OBSIDIAN: &str = include_str!("fabrica/0_obsidian.json");
    pub const CASUAL: &str = include_str!("fabrica/casual.json");
    pub const PVP: &str = include_str!("fabrica/pvp.json");
    pub const TECNICO: &str = include_str!("fabrica/tecnico.json");
    /// The inventory is one for every profile.
    pub const INVENTARIO: &str = include_str!("fabrica/inventario.json");
    /// Actions of mods (a copy of the prototype's `acciones_mods.json`; a test keeps them equal).
    pub const ACCIONES_MODS: &str = include_str!("fabrica/acciones_mods.json");
}

#[cfg(test)]
mod pruebas;

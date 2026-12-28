// Every module of Obsidian's layer inside `game` (docs: obsidian/modulos/obsidian-estado.md). `game.rs` includes this file with one line
// instead of declaring each module, so a new Obsidian module never touches `game.rs` again. The state they share is `ObsEstado`.
mod obsidian_estado;
mod obsidian_prewarm;
// Obsidian Reborn's free camera (module camara-carrera).
mod obsidian_camara_libre;
// Obsidian Reborn's first-person body (module camara-carrera).
// obsidian:hook camara-carrera
mod obsidian_cuerpo;
#[cfg(target_os = "android")]
mod obsidian_touch;
mod obsidian_chat;
#[cfg(target_os = "android")]
mod obsidian_perfiles;
#[cfg(target_os = "android")]
mod obsidian_perfiles_draw;
mod obsidian_zona_segura;
mod obsidian_medicion;
#[cfg(target_os = "android")]
mod android_input;
mod phone_perf;
mod obsidian_gpu;
#[cfg(target_os = "android")]
mod obsidian_entrada;
mod obsidian_actualizaciones;
#[cfg(target_os = "android")]
mod obsidian_informe;

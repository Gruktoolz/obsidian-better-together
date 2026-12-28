//! Obsidian (actualizaciones): what the game leaves for the launcher when the installed resources
//! cannot be loaded (an update that changed their format, a file cut short). The launcher reads
//! `resources-invalid` in the game's folder, reinstalls the resources (only what changed) and
//! starts again, instead of the game closing on every Play until the app's data is cleared.

/// After the resources failed to load: on a phone, mark them for the launcher to repair.
pub(super) fn resources_failed(error: &str) {
    if cfg!(target_os = "android") {
        let file = obsidian_client::logging::game_home().join("resources-invalid");
        let _ = std::fs::write(file, error);
    }
}

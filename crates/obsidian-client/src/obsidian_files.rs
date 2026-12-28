//! Obsidian (module `archivos`): the game asking Android to show a folder or open a link. A desktop
//! opens them with a child process (`xdg-open`, `explorer`), which does not exist on Android, so
//! every "Open Folder" button and every link did nothing. The activity opens the folder in the
//! system file manager through the Obsidian documents provider (`ObsidianFilesProvider`, which
//! exposes the game's saves, settings, packs, shaders, mods, screenshots and logs) and links in the
//! browser. Off Android these functions do nothing and their callers keep the desktop code.

/// Shows `path` (a folder under the game's own folder; a relative one is from the game folder)
/// in the system file manager. True when the request was handed to Android.
/// Calls the activity's Java method `metodo(texto)`; there is no activity off Android.
#[cfg(target_os = "android")]
fn llamar(metodo: &'static str, texto: &str) -> bool {
    crate::android::call_activity_string(metodo, texto)
}
#[cfg(not(target_os = "android"))]
fn llamar(_: &'static str, _: &str) -> bool {
    false
}

pub fn open_path(path: &std::path::Path) -> bool {
    if !cfg!(target_os = "android") {
        return false;
    }
    let absolute = std::path::absolute(path).unwrap_or_else(|_| path.to_path_buf());
    // The folder may not exist yet (no screenshots taken): the provider creates the known ones.
    let _ = std::fs::create_dir_all(&absolute);
    llamar("openObsidianPath", &absolute.to_string_lossy())
}

/// Opens a web link in the system browser. True when handed to Android.
pub fn open_url(url: &str) -> bool {
    cfg!(target_os = "android") && llamar("openObsidianUrl", url)
}

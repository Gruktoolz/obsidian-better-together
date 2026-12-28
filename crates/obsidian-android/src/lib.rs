//! The single exported native entry point. Gameplay remains in obsidian-client.

#[cfg(target_os = "android")]
mod resource_import;

#[cfg(target_os = "android")]
mod back_bridge;

#[cfg(target_os = "android")]

#[cfg(target_os = "android")]
mod registry_bridge;

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
fn android_main(app: winit::platform::android::activity::AndroidApp) {
    let game_home = app.internal_data_path().map(|path| path.join("game"));
    if let Some(home) = &game_home {
        if let Err(error) = std::fs::create_dir_all(home) {
            eprintln!("Obsidian: cannot create game data folder: {error}");
        }
    }
    if let Some(home) = &game_home {
        if let Err(error) = resource_import::import_shared_zip(&app, home) {
            eprintln!("Obsidian: resource ZIP import failed: {error}");
        }
    }
    // Obsidian's own in-game parts, as its official executable registers them.
    // obsidian:hook activity-bridge
    obsidian_official::register();
    obsidian_client::android::run(app);
}

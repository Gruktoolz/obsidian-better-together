//! Obsidian (module `precarga`): work the first screens would wait for, done in the background as
//! soon as the resources it needs are ready, so that by the time the player gets there it is
//! already in the process-wide caches. Android only (a desktop start has the time and the cores).
use obsidian_world::registry::BlockRegistry;
use std::path::Path;

/// Loads the vanilla worldgen data (0.85 s on a Mali-class tablet, otherwise paid on opening
/// "Singleplayer") into `vanillagen`'s shared cache. Same arguments as the world list's own call
/// (`world_loading::preload_*`), so it is a cache hit there.
pub fn worldgen(root: &Path, registry: &'static BlockRegistry) {
    if !cfg!(target_os = "android") {
        return;
    }
    let dir = root.join("worldgen");
    let _ = std::thread::Builder::new()
        .name("prewarm-worldgen".into())
        .spawn(move || {
            // A phone with little memory has a slow CPU too: this loading competing with the renderer's start
            // (`build_renderer`, `load items`) made the game's thread stop 5-21 s on 3.6 GB phones (ANR reports of the
            // 0.7.0-beta.1), so it waits for the title (20 s at most).
            // obsidian:hook sin-aviso-anr
            if obsidian_client::phone::low_ram_device() {
                for _ in 0..200 {
                    if !obsidian_client::phone::startup_held() {
                        break;
                    }
                    std::thread::sleep(std::time::Duration::from_millis(100));
                }
            }
            let started = std::time::Instant::now();
            if crate::vanillagen::shared_data(&dir, registry).is_ok() {
                log::info!(
                    "Obsidian: worldgen data prewarmed in {} ms",
                    started.elapsed().as_millis()
                );
            }
        });
}

// ---- The game started hidden behind the launcher (module `precarga`) ----
//
// The launcher starts the game activity at its own start as a transparent window that takes
// neither focus nor touches (`ObsidianNativeActivity.hideWindow`): the engine loads, builds its
// renderer and draws its menu exactly as in a normal start, behind the launcher. Hidden, it
// draws nothing more than it must (`hidden`); Play makes the window opaque and calls `go`, and the
// launch options (account, skin) the launcher has written since are read once more.
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};

static HIDDEN: AtomicBool = AtomicBool::new(false);
static GO: AtomicBool = AtomicBool::new(false);
static REFRESHED: AtomicBool = AtomicBool::new(false);
static READY: AtomicBool = AtomicBool::new(false);

/// The hidden game has its menu drawn: it tells the launcher (`prewarm-ready` in the game home), whose
/// «Iniciar más rápido» switch turns from waiting to ready. Once per start.
pub fn mark_ready() {
    if HIDDEN.load(Relaxed) && !READY.swap(true, Relaxed) {
        let _ = std::fs::write(crate::logging::game_home().join("prewarm-ready"), "1");
    }
}

/// First thing in the process: the activity says by `OBSIDIAN_PREWARM=1` that this start is hidden.
pub fn init() {
    HIDDEN.store(
        cfg!(target_os = "android")
            && std::env::var_os("OBSIDIAN_PREWARM").is_some_and(|v| v == "1"),
        Relaxed,
    );
}

/// Hidden and still waiting for Play.
pub fn hidden() -> bool {
    HIDDEN.load(Relaxed) && !GO.load(Relaxed)
}

/// Play came (`NativeBridge.prewarmGo`, from the activity's thread).
pub fn go() {
    GO.store(true, Relaxed);
}

/// True once, after Play, for a start that was hidden: the options must be read again.
pub fn take_refresh() -> bool {
    HIDDEN.load(Relaxed) && GO.load(Relaxed) && !REFRESHED.swap(true, Relaxed)
}

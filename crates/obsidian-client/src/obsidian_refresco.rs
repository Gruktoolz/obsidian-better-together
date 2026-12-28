//! Obsidian (module `entrada-tactil`, refresh rate): tells Android which refresh rate the game wants, as its surface's own frame rate
//! (`ANativeWindow_setFrameRate`, Android 11+). Only a preferred rate on the window (`ObsidianNativeActivity.requestDisplayRefreshRate`)
//! leaves the system free to hold an adaptive panel at 60 Hz (its touch and power policies do), which the player feels as a hard
//! 60 FPS cap and a laggy touch. A frame rate asked of the surface itself is the signal games use, and it is asked again every
//! second because the system may drop it when the window loses and regains focus. The symbol is looked up at run time: the app
//! still runs on Android 8 to 10, where there is nothing to ask.
use std::{
    sync::atomic::{AtomicU64, Ordering::Relaxed},
    time::{SystemTime, UNIX_EPOCH},
};

/// What we ask for: more than any phone screen offers, so the system picks the highest rate the panel has.
const PEDIDO_HZ: f32 = 240.0;

static ULTIMA: AtomicU64 = AtomicU64::new(0);

/// Asks (at most once a second) for the highest refresh rate. Called by the loop.
pub fn mantener() {
    let ahora = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_secs());
    if ULTIMA.swap(ahora, Relaxed) == ahora {
        return;
    }
    crate::android::set_surface_frame_rate(PEDIDO_HZ);
}

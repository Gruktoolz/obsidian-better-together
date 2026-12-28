//! Obsidian (module `estabilidad`): finds the stalls of the main thread. The loop calls [`beat`]
//! each time it comes round; a watchdog thread logs a line when the gap passes [`LIMIT_MS`]
//! (what Android calls an unresponsive app starts at 5000 ms, and a player feels it from ~250):
//! `Obsidian: main thread stalled N ms (after <last startup step>)`, then `... resumed after N ms`.
//! `obsidian/medir_flujo.py` reads those lines. A loop that sleeps on purpose (the app in the
//! background) calls [`sleeping`] and is not counted.
use std::{
    sync::atomic::{AtomicBool, AtomicU64, Ordering::Relaxed},
    time::{Duration, Instant},
};

/// A gap between two beats longer than this is a stall.
const LIMIT_MS: u64 = 250;
/// A stall this long puts up the input shield (module `sin-aviso-anr`): Android shows "not
/// responding" when a touch waits 5 s in the game's queue, so while the loop is blocked the touches
/// are taken by a transparent window of the activity instead and none can be left waiting.
const SHIELD_MS: u64 = 200;
/// While the shield should stand, it is asked for again this often (the call is idempotent).
const REASK_MS: u64 = 500;
static START: std::sync::OnceLock<Instant> = std::sync::OnceLock::new();
static LAST_BEAT_MS: AtomicU64 = AtomicU64::new(0);
static SLEEPING: AtomicBool = AtomicBool::new(true);

fn now_ms() -> u64 {
    START.get_or_init(Instant::now).elapsed().as_millis() as u64
}

/// The loop is awake and has just come round.
pub fn beat() {
    LAST_BEAT_MS.store(now_ms(), Relaxed);
    SLEEPING.store(false, Relaxed);
}

/// The loop waits for the system on purpose (surface lost, app in the background).
pub fn sleeping() {
    SLEEPING.store(true, Relaxed);
}

/// Starts the watchdog thread (once, first thing).
pub fn watch() {
    let _ = START.get_or_init(Instant::now);
    // The start of the game and of a world hold the input shield (`phone::startup_hold`, called from `telemetry.rs`).
    obsidian_client_render::phone::set_startup_hold_handler(hold_busy);
    let _ = std::thread::Builder::new()
        .name("obsidian-stall".into())
        .spawn(|| {
            let mut stalled_at: Option<u64> = None;
            let mut shielded = false;
            let mut asked_at = 0u64;
            loop {
                std::thread::sleep(Duration::from_millis(50));
                let gap = now_ms().saturating_sub(LAST_BEAT_MS.load(Relaxed));
                let asleep = SLEEPING.load(Relaxed);
                // obsidian:hook sin-aviso-anr
                let want_shield = gap > SHIELD_MS && !asleep;
                // The activity answers "done" even when it could not add the panel (a window without its
                // token, a refused `addView`): while the loop stays blocked the shield is asked for again,
                // or the touches of a 15-20 s stall (3.6 GB phones) wait in the queue until Android says "not responding".
                let again =
                    want_shield && shielded && now_ms().saturating_sub(asked_at) >= REASK_MS;
                if (want_shield != shielded || again) && shield_busy(want_shield) {
                    shielded = want_shield;
                    asked_at = now_ms();
                }
                match (stalled_at, gap > LIMIT_MS && !asleep) {
                    (None, true) => {
                        stalled_at = Some(LAST_BEAT_MS.load(Relaxed));
                        log::warn!(
                            "Obsidian: main thread stalled {gap}+ ms (after {})",
                            obsidian_client_render::spans::startup::last()
                        );
                    }
                    (Some(from), false) => {
                        stalled_at = None;
                        let total = LAST_BEAT_MS.load(Relaxed).saturating_sub(from);
                        log::warn!(
                            "Obsidian: main thread resumed after {total} ms (now at {})",
                            obsidian_client_render::spans::startup::last()
                        );
                    }
                    _ => {}
                }
            }
        });
}

#[cfg(target_os = "android")]
fn hold_busy(on: bool) {
    crate::android::call_activity_bool("setObsidianStartupHold", on);
}
#[cfg(not(target_os = "android"))]
fn hold_busy(_: bool) {}

/// Asks the activity to put the input shield up or down; there is no activity off Android.
#[cfg(target_os = "android")]
fn shield_busy(on: bool) -> bool {
    crate::android::call_activity_bool("setObsidianInputBusy", on)
}
#[cfg(not(target_os = "android"))]
fn shield_busy(_: bool) -> bool {
    false
}

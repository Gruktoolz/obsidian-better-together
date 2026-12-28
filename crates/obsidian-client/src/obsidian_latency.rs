//! Obsidian (module `entrada-fluida`): how long a touch takes from the moment the game handles it
//! to the frame that shows it being handed to the display. `touched` stamps the first touch since the
//! last frame; `presented` closes the frame and, every 10 s while the player touches, logs
//! `Obsidian: touch-to-present p50 X ms p95 Y ms (N touches)`. It does not include the system's
//! delivery of the event (see `ObsidianNativeActivity.dispatchTouchEvent`, unbuffered dispatch) nor
//! the display's scan-out, so it is for comparing settings, not an absolute latency.
use std::{
    sync::Mutex,
    time::{Duration, Instant},
};

struct Probe {
    touched: Option<Instant>,
    samples: Vec<f32>,
    reported: Instant,
}
static PROBE: Mutex<Option<Probe>> = Mutex::new(None);

fn with(f: impl FnOnce(&mut Probe)) {
    let mut guard = PROBE
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    f(guard.get_or_insert_with(|| Probe {
        touched: None,
        samples: Vec::new(),
        reported: Instant::now(),
    }));
}

/// A touch event was handled (the first one since the last frame is the one measured).
pub fn touched() {
    with(|p| {
        p.touched.get_or_insert_with(Instant::now);
    });
}

/// The frame was presented.
pub fn presented() {
    with(|p| {
        if let Some(at) = p.touched.take() {
            p.samples.push(at.elapsed().as_secs_f32() * 1000.0);
        }
        if p.reported.elapsed() >= Duration::from_secs(10) && !p.samples.is_empty() {
            p.samples.sort_by(f32::total_cmp);
            let n = p.samples.len();
            log::info!(
                "Obsidian: touch-to-present p50 {:.1} ms p95 {:.1} ms ({} touches)",
                p.samples[n / 2],
                p.samples[(n * 95 / 100).min(n - 1)],
                n
            );
            p.samples.clear();
            p.reported = Instant::now();
        }
    });
}

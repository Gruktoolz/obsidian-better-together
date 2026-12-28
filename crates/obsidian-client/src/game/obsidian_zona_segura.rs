//! Obsidian (module `menu-semantico`): the safe zone of menus and of the F3 overlay. The
//! `Safe Zone` setting keeps that part of the picture inside a margin from the screen's edges
//! (notches, rounded corners); the in-play HUD and the controls are not touched.
use super::*;
use obsidian_client::hud::HudBatch;

/// The margin as a fraction of the screen at each edge (0 to 0.2).
fn inset(percent: u32) -> f32 {
    (percent.min(20) as f32) / 100.0
}

/// Shrinks what was drawn since `start` about the screen's centre so that it clears the margin.
/// Full-screen quads (a menu's dimming, its background) keep covering the whole screen.
fn fit(batch: &mut HudBatch, start: usize, inset: f32) {
    let k = 1.0 - 2.0 * inset;
    if inset <= 0.0 || k <= 0.0 {
        return;
    }
    let (w, h) = (batch.width, batch.height);
    let (cx, cy) = (w / 2.0, h / 2.0);
    let first = start - start % 6;
    let moving: Vec<(usize, bool)> = batch.vertices[first..]
        .chunks(6)
        .enumerate()
        .map(|(i, q)| {
            let (mut x0, mut x1, mut y0, mut y1) = (f32::MAX, f32::MIN, f32::MAX, f32::MIN);
            for v in q {
                x0 = x0.min(v.pos[0]);
                x1 = x1.max(v.pos[0]);
                y0 = y0.min(v.pos[1]);
                y1 = y1.max(v.pos[1]);
            }
            (first + i * 6, (x1 - x0) >= w * 0.98 && (y1 - y0) >= h * 0.98)
        })
        .collect();
    for (at, full) in moving {
        if full || at < start {
            continue;
        }
        let end = (at + 6).min(batch.vertices.len());
        for v in &mut batch.vertices[at..end] {
            v.pos[0] = cx + (v.pos[0] - cx) * k;
            v.pos[1] = cy + (v.pos[1] - cy) * k;
        }
    }
}

/// A touched point (GUI units) taken back to where the menu was drawn before `fit`.
#[cfg(target_os = "android")]
fn unfit(point: (f32, f32), size: (f32, f32), inset: f32) -> (f32, f32) {
    let k = 1.0 - 2.0 * inset;
    if inset <= 0.0 || k <= 0.0 {
        return point;
    }
    (
        size.0 / 2.0 + (point.0 - size.0 / 2.0) / k,
        size.1 / 2.0 + (point.1 - size.1 / 2.0) / k,
    )
}

impl Game<'_> {
    /// The margin the menus and F3 keep from the edges, as a fraction of the screen.
    pub(in crate::game) fn zona_segura(&self) -> f32 {
        inset(self.settings.obsidian.safe_zone)
    }
    /// `fit` for what was drawn since `start`.
    pub(in crate::game) fn zona_segura_ajustar(&self, batch: &mut HudBatch, start: usize) {
        fit(batch, start, self.zona_segura());
    }
    /// A touched point back to the menu's own coordinates.
    #[cfg(target_os = "android")]
    pub(in crate::game) fn zona_segura_punto(&self, batch: &HudBatch, point: (f32, f32)) -> (f32, f32) {
        unfit(point, (batch.width, batch.height), self.zona_segura())
    }
}

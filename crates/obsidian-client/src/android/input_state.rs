//! Insets and gyroscope state for the Android platform.

use std::sync::atomic::{AtomicI32, AtomicU32, Ordering};

// Safe display edges plus the changing soft-keyboard edge, in physical pixels.
static WINDOW_INSETS_PX: [AtomicU32; 6] = [
    AtomicU32::new(0),
    AtomicU32::new(0),
    AtomicU32::new(0),
    AtomicU32::new(0),
    AtomicU32::new(0),
    AtomicU32::new(0),
];

/// Publish the decor view's Android safe insets in physical pixels.
pub fn set_window_insets_px(
    left: u32,
    top: u32,
    right: u32,
    bottom: u32,
    ime_bottom: u32,
    ime_visible: bool,
) {
    for (slot, value) in WINDOW_INSETS_PX[..5]
        .iter()
        .zip([left, top, right, bottom, ime_bottom])
    {
        slot.store(value, Ordering::Relaxed);
    }
    WINDOW_INSETS_PX[5].store(u32::from(ime_visible), Ordering::Relaxed);
}

const GYRO_FIXED_SCALE: f32 = 1_000_000.0;
static GYRO_YAW: AtomicI32 = AtomicI32::new(0);
static GYRO_PITCH: AtomicI32 = AtomicI32::new(0);

/// Accumulate integrated camera-angle deltas (radians) from Android's sensor thread.
/// Fixed-point atomics preserve every sensor sample without locking the game loop.
pub fn report_gyroscope(yaw_delta_rad: f32, pitch_delta_rad: f32) {
    fn to_fixed(value: f32) -> i32 {
        if value.is_finite() {
            (value.clamp(-0.5, 0.5) * GYRO_FIXED_SCALE).round() as i32
        } else {
            0
        }
    }
    GYRO_YAW.fetch_add(to_fixed(yaw_delta_rad), Ordering::Relaxed);
    GYRO_PITCH.fetch_add(to_fixed(pitch_delta_rad), Ordering::Relaxed);
}

/// Take the current pending gyroscope delta and reset it to zero.
pub fn take_gyroscope_delta() -> Option<(f32, f32)> {
    let yaw = GYRO_YAW.swap(0, Ordering::Relaxed);
    let pitch = GYRO_PITCH.swap(0, Ordering::Relaxed);
    if yaw == 0 && pitch == 0 {
        None
    } else {
        Some((
            yaw as f32 / GYRO_FIXED_SCALE,
            pitch as f32 / GYRO_FIXED_SCALE,
        ))
    }
}

/// Drop pending camera movement when the game loses focus or gyro is disabled.
pub fn clear_gyroscope_delta() {
    GYRO_YAW.store(0, Ordering::Relaxed);
    GYRO_PITCH.store(0, Ordering::Relaxed);
}

/// Current safe insets: left, top and right, in physical pixels.
pub fn safe_insets_px() -> [u32; 3] {
    [
        WINDOW_INSETS_PX[0].load(Ordering::Relaxed),
        WINDOW_INSETS_PX[1].load(Ordering::Relaxed),
        WINDOW_INSETS_PX[2].load(Ordering::Relaxed),
    ]
}

/// Current left, top, right, bottom-safe, IME-bottom and IME-visible values.
pub fn window_insets_px() -> [u32; 6] {
    WINDOW_INSETS_PX
        .each_ref()
        .map(|inset| inset.load(Ordering::Relaxed))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn insets_set_and_read() {
        set_window_insets_px(10, 20, 30, 40, 50, true);
        assert_eq!(safe_insets_px(), [10, 20, 30]);
        assert_eq!(window_insets_px(), [10, 20, 30, 40, 50, 1]);

        set_window_insets_px(0, 0, 0, 0, 0, false);
        assert_eq!(safe_insets_px(), [0, 0, 0]);
        assert_eq!(window_insets_px(), [0, 0, 0, 0, 0, 0]);
    }

    #[test]
    fn gyro_accumulation_and_take() {
        clear_gyroscope_delta();
        assert_eq!(take_gyroscope_delta(), None);

        report_gyroscope(0.01, -0.02);
        let delta = take_gyroscope_delta().expect("expected gyro delta");
        assert!((delta.0 - 0.01).abs() < 1e-5);
        assert!((delta.1 - (-0.02)).abs() < 1e-5);

        // Subsequent take should return None because swap resets to 0
        assert_eq!(take_gyroscope_delta(), None);
    }

    #[test]
    fn gyro_clamp_and_non_finite() {
        clear_gyroscope_delta();
        report_gyroscope(1.0, -1.0); // clamped to 0.5 and -0.5
        let delta = take_gyroscope_delta().expect("clamped gyro delta");
        assert!((delta.0 - 0.5).abs() < 1e-5);
        assert!((delta.1 - (-0.5)).abs() < 1e-5);

        clear_gyroscope_delta();
        report_gyroscope(f32::NAN, f32::INFINITY);
        assert_eq!(take_gyroscope_delta(), None);
    }

    #[test]
    fn gyro_clear() {
        clear_gyroscope_delta();
        report_gyroscope(0.05, 0.05);
        clear_gyroscope_delta();
        assert_eq!(take_gyroscope_delta(), None);
    }
}

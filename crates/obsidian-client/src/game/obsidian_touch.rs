//! Obsidian (module `entrada-tactil`): the touch camera's settings and the gyroscope, applied to the
//! game. The values come from `touch_camera` (options.txt); the sensor's integrated angles come from
//! `ObsidianNativeActivity` through `android::take_gyroscope_delta` (filtered and mapped to the screen's
//! rotation there). Before this the sensor's angles were collected and never used.
use super::Game;
use obsidian_client::touch_camera::{self, Profile};
use obsidian_client_input::touch::layout::RotationMode;

/// `Entity.turn`'s unit: a drag of one pixel turns 0.15 degrees at 100 %.
const DEGREES_PER_UNIT: f32 = 0.15;

impl Game<'_> {
    /// The layout's rotation profile and acceleration follow the settings (every touch event).
    pub(super) fn sync_touch_camera(&mut self) {
        let tc = touch_camera::current();
        let layout = &mut self.touch.layout;
        layout.camera_rotation_mode = match tc.profile {
            Profile::Fixed => RotationMode::Fixed,
            Profile::Distance => RotationMode::Distance,
            Profile::Speed => RotationMode::Speed,
        };
        layout.camera_acceleration = tc.accel;
    }

    /// The camera turns with the device while playing; the sensor's pending angle is dropped otherwise.
    #[cfg(target_os = "android")]
    pub(super) fn apply_gyroscope(&mut self) {
        let tc = touch_camera::current();
        if !tc.gyro || !self.touch_playing() {
            crate::android::clear_gyroscope_delta();
            return;
        }
        use obsidian_client::touch_camera::GyroMode;
        use obsidian_client_input::touch::Binding;
        use winit::event::MouseButton;
        let active = match tc.gyro_mode {
            GyroMode::Always => true,
            GyroMode::WhileAttacking => self.touch.button_held(Binding::Mouse(MouseButton::Left)),
            GyroMode::WhileUsing => self.touch.button_held(Binding::Mouse(MouseButton::Right)),
        };
        if !active {
            crate::android::clear_gyroscope_delta();
            return;
        }
        if let Some((yaw, pitch)) = crate::android::take_gyroscope_delta() {
            // The zoom narrows the turn as it does for a finger (`Action::Look`).
            let zoom = self.zoom_turn_scale() as f32;
            let x = yaw.to_degrees() / DEGREES_PER_UNIT * tc.gyro_sens * tc.gyro_sens_x * zoom;
            let y = pitch.to_degrees() / DEGREES_PER_UNIT * tc.gyro_sens * tc.gyro_sens_y * zoom;
            let x = if self.settings.invert_x { -x } else { x };
            let y = if self.settings.invert_y { -y } else { y };
            self.turn_player(f64::from(x), f64::from(y));
        }
    }
}

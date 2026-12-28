//! Obsidian (module `entrada-tactil`): how the camera answers a finger and the gyroscope. The values
//! live in `obsidian-extras.txt` (`Extras::touch`, keys below; `options.txt` stays exactly vanilla's: it only
//! keeps keys of its own table and silently drops any other); the game reads them through [`current`],
//! refreshed by [`sync`] when settings load and whenever one changes.
//! Sensitivities are percentages (100 = unchanged) and multiply: general x axis.
use std::sync::RwLock;

pub const SENS: &str = "obsidianTouchSens";
pub const SENS_X: &str = "obsidianTouchSensX";
pub const SENS_Y: &str = "obsidianTouchSensY";
pub const PROFILE: &str = "obsidianTouchProfile";
pub const ACCEL: &str = "obsidianTouchAccel";
pub const GYRO: &str = "obsidianGyro";
pub const GYRO_SENS: &str = "obsidianGyroSens";
pub const GYRO_SENS_X: &str = "obsidianGyroSensX";
pub const GYRO_SENS_Y: &str = "obsidianGyroSensY";
pub const GYRO_MODE: &str = "obsidianGyroMode";
// obsidian:hook entrada-fisica - the touch HUD with a pad or a keyboard and mouse, and how they turn the camera.
pub const HIDE_PAD: &str = "obsidianHudHidePad";
pub const HIDE_KEYS: &str = "obsidianHudHideKeys";
pub const MOUSE_PROFILE: &str = "obsidianMouseProfile";
pub const MOUSE_ACCEL: &str = "obsidianMouseAccel";
pub const PAD_PROFILE: &str = "obsidianPadProfile";
pub const PAD_ACCEL: &str = "obsidianPadAccel";
/// Obsidian (controles-perfiles): the profile controls replace the classic touch HUD.
// obsidian:hook controles-perfiles
pub const PROFILES: &str = "obsidianProfiles";

/// Sensitivity range, in percent.
pub const MIN_PERCENT: i32 = 20;
pub const MAX_PERCENT: i32 = 300;

/// How the finger's drag turns into camera rotation (`layout::RotationMode`).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Profile {
    /// The camera turns by what the finger travels, one to one.
    Fixed,
    /// The longer the drag, the more the camera turns per pixel.
    Distance,
    /// The faster the swipe, the more the camera turns per pixel (what shooters on a phone do).
    Speed,
}
impl Profile {
    pub const ALL: [Profile; 3] = [Profile::Fixed, Profile::Distance, Profile::Speed];
    pub fn index(self) -> i32 {
        Self::ALL.iter().position(|p| *p == self).unwrap_or(0) as i32
    }
    pub fn from_index(i: i32) -> Self {
        Self::ALL[(i.rem_euclid(3)) as usize]
    }
    pub fn name(self) -> &'static str {
        match self {
            Profile::Fixed => "Fixed",
            Profile::Distance => "Distance",
            Profile::Speed => "Speed",
        }
    }
}

/// When the gyroscope turns the camera.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum GyroMode {
    /// Always while playing.
    Always,
    /// Only while the attack button is held (aiming a bow, a trident, a gun mod).
    WhileAttacking,
    /// Only while the use/place button is held (aiming and zooming in).
    WhileUsing,
}
impl GyroMode {
    pub const ALL: [GyroMode; 3] = [
        GyroMode::Always,
        GyroMode::WhileAttacking,
        GyroMode::WhileUsing,
    ];
    pub fn index(self) -> i32 {
        Self::ALL.iter().position(|m| *m == self).unwrap_or(0) as i32
    }
    pub fn from_index(i: i32) -> Self {
        Self::ALL[i.rem_euclid(3) as usize]
    }
    pub fn name(self) -> &'static str {
        match self {
            GyroMode::Always => "Always",
            GyroMode::WhileAttacking => "While Attacking",
            GyroMode::WhileUsing => "While Using",
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct TouchCamera {
    pub sens: f32,
    pub sens_x: f32,
    pub sens_y: f32,
    pub profile: Profile,
    /// 0 to 1: how strongly Distance and Speed profiles accelerate.
    pub accel: f32,
    pub gyro: bool,
    pub gyro_sens: f32,
    pub gyro_sens_x: f32,
    pub gyro_sens_y: f32,
    pub gyro_mode: GyroMode,
    /// Hide the touch HUD while a gamepad is in use.
    pub hide_with_pad: bool,
    /// Hide the touch HUD while a keyboard or mouse is in use.
    pub hide_with_keys: bool,
    /// How the mouse turns the camera, and how strongly Distance and Speed accelerate it.
    pub mouse_profile: Profile,
    pub mouse_accel: f32,
    /// How the right stick turns the camera, and how strongly.
    pub pad_profile: Profile,
    pub pad_accel: f32,
    /// Module `camara-carrera`: each view's field of view and auto-sprint, saved here too.
    pub camara: crate::obsidian_camara::CamaraCarrera,
}
impl Default for TouchCamera {
    fn default() -> Self {
        Self {
            sens: 1.0,
            sens_x: 1.0,
            sens_y: 1.0,
            profile: Profile::Speed,
            accel: 0.5,
            gyro: false,
            gyro_sens: 1.0,
            gyro_sens_x: 1.0,
            gyro_sens_y: 1.0,
            gyro_mode: GyroMode::Always,
            hide_with_pad: true,
            hide_with_keys: true,
            mouse_profile: Profile::Fixed,
            mouse_accel: 0.5,
            pad_profile: Profile::Distance,
            pad_accel: 0.5,
            camara: Default::default(),
        }
    }
}

impl TouchCamera {
    /// One `key:value` line of `obsidian-extras.txt`; false when the key isn't a touch one.
    pub fn parse_line(&mut self, key: &str, value: &str) -> bool {
        let value = value.trim();
        let pct = |v: &str| {
            v.parse::<i32>()
                .ok()
                .map(|p| p.clamp(MIN_PERCENT, MAX_PERCENT) as f32 / 100.0)
        };
        let idx = || value.parse::<i32>().ok();
        match key {
            SENS => self.sens = pct(value).unwrap_or(self.sens),
            SENS_X => self.sens_x = pct(value).unwrap_or(self.sens_x),
            SENS_Y => self.sens_y = pct(value).unwrap_or(self.sens_y),
            GYRO_SENS => self.gyro_sens = pct(value).unwrap_or(self.gyro_sens),
            GYRO_SENS_X => self.gyro_sens_x = pct(value).unwrap_or(self.gyro_sens_x),
            GYRO_SENS_Y => self.gyro_sens_y = pct(value).unwrap_or(self.gyro_sens_y),
            PROFILE => self.profile = idx().map_or(self.profile, Profile::from_index),
            ACCEL => self.accel = idx().map_or(self.accel, |a| a.clamp(0, 100) as f32 / 100.0),
            GYRO => self.gyro = value == "true",
            GYRO_MODE => self.gyro_mode = idx().map_or(self.gyro_mode, GyroMode::from_index),
            HIDE_PAD => self.hide_with_pad = value != "false",
            HIDE_KEYS => self.hide_with_keys = value != "false",
            MOUSE_PROFILE => {
                self.mouse_profile = idx().map_or(self.mouse_profile, Profile::from_index)
            }
            MOUSE_ACCEL => {
                self.mouse_accel =
                    idx().map_or(self.mouse_accel, |a| a.clamp(0, 100) as f32 / 100.0)
            }
            PAD_PROFILE => self.pad_profile = idx().map_or(self.pad_profile, Profile::from_index),
            PAD_ACCEL => {
                self.pad_accel = idx().map_or(self.pad_accel, |a| a.clamp(0, 100) as f32 / 100.0)
            }
            _ => return self.camara.parse_line(key, value),
        }
        true
    }
    /// The lines that differ from the defaults, for `obsidian-extras.txt`.
    pub fn serialize(&self, out: &mut String) {
        let d = Self::default();
        let p = |v: f32| (v * 100.0).round() as i32;
        let mut put = |same: bool, key: &str, value: String| {
            if !same {
                out.push_str(&format!("{key}:{value}\n"));
            }
        };
        put(self.sens == d.sens, SENS, p(self.sens).to_string());
        put(self.sens_x == d.sens_x, SENS_X, p(self.sens_x).to_string());
        put(self.sens_y == d.sens_y, SENS_Y, p(self.sens_y).to_string());
        put(
            self.profile == d.profile,
            PROFILE,
            self.profile.index().to_string(),
        );
        put(self.accel == d.accel, ACCEL, p(self.accel).to_string());
        put(self.gyro == d.gyro, GYRO, self.gyro.to_string());
        put(
            self.gyro_sens == d.gyro_sens,
            GYRO_SENS,
            p(self.gyro_sens).to_string(),
        );
        put(
            self.gyro_sens_x == d.gyro_sens_x,
            GYRO_SENS_X,
            p(self.gyro_sens_x).to_string(),
        );
        put(
            self.gyro_sens_y == d.gyro_sens_y,
            GYRO_SENS_Y,
            p(self.gyro_sens_y).to_string(),
        );
        put(
            self.gyro_mode == d.gyro_mode,
            GYRO_MODE,
            self.gyro_mode.index().to_string(),
        );
        put(
            self.hide_with_pad == d.hide_with_pad,
            HIDE_PAD,
            self.hide_with_pad.to_string(),
        );
        put(
            self.hide_with_keys == d.hide_with_keys,
            HIDE_KEYS,
            self.hide_with_keys.to_string(),
        );
        put(
            self.mouse_profile == d.mouse_profile,
            MOUSE_PROFILE,
            self.mouse_profile.index().to_string(),
        );
        put(
            self.mouse_accel == d.mouse_accel,
            MOUSE_ACCEL,
            p(self.mouse_accel).to_string(),
        );
        put(
            self.pad_profile == d.pad_profile,
            PAD_PROFILE,
            self.pad_profile.index().to_string(),
        );
        put(
            self.pad_accel == d.pad_accel,
            PAD_ACCEL,
            p(self.pad_accel).to_string(),
        );
        self.camara.serialize(out);
    }
}

static CURRENT: RwLock<Option<TouchCamera>> = RwLock::new(None);

/// Adopts the values (settings load, any change).
pub fn sync(touch: &TouchCamera) {
    *CURRENT
        .write()
        .unwrap_or_else(std::sync::PoisonError::into_inner) = Some(*touch);
}

/// What the game applies now.
pub fn current() -> TouchCamera {
    CURRENT
        .read()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .unwrap_or_default()
}

/// The sensitivity slider's position (0 to 1) for a percentage, and back.
pub fn percent_to_unit(percent: f32) -> f32 {
    ((percent - MIN_PERCENT as f32) / (MAX_PERCENT - MIN_PERCENT) as f32).clamp(0.0, 1.0)
}
pub fn unit_to_percent(unit: f32) -> i32 {
    (MIN_PERCENT as f32 + unit.clamp(0.0, 1.0) * (MAX_PERCENT - MIN_PERCENT) as f32).round() as i32
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The touch settings must survive the round trip through `obsidian-extras.txt`: they used to go to
    /// `options.txt`, whose table drops unknown keys, so no button or slider of the page ever kept a value.
    #[test]
    fn touch_settings_survive_obsidian_extras() {
        let mut t = TouchCamera::default();
        let mut out = String::new();
        t.serialize(&mut out);
        assert!(out.is_empty(), "defaults write nothing");
        for (k, v) in [
            (SENS, "150"),
            (PROFILE, "0"),
            (ACCEL, "80"),
            (GYRO, "true"),
            (GYRO_MODE, "2"),
            (GYRO_SENS_X, "250"),
        ] {
            assert!(t.parse_line(k, v));
        }
        assert_eq!(t.profile, Profile::Fixed);
        let e = crate::extras::Extras {
            touch: t,
            ..Default::default()
        };
        let back = crate::extras::Extras::parse(&e.serialize());
        assert_eq!(back.touch, t);
        assert!(
            !TouchCamera::default().parse_line("zoom", "true"),
            "other keys are not ours"
        );
    }
}

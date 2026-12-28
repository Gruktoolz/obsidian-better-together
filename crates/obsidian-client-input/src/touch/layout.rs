//! Saved, device-independent touch geometry. Drawing and hit tests use this model.

fn default_sensitivity() -> f32 {
    1.0
}
fn default_true() -> bool {
    true
}
fn default_scale() -> f32 {
    1.0
}
use super::{Binding, default_button_center};
use super::{Button, buttons_with_safe_area, stick_center_with_safe_area, stick_radius};
use serde::{Deserialize, Serialize};
use std::{
    collections::{BTreeMap, BTreeSet},
    path::Path,
};
pub const FILE: &str = "obsidian-touch.json";

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RotationMode {
    #[default]
    Fixed,
    Distance,
    Speed,
}
impl RotationMode {
    pub const ALL: [Self; 3] = [Self::Fixed, Self::Distance, Self::Speed];
}
fn default_acceleration() -> f32 {
    0.5
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum ActivationMode {
    Tap,
    #[default]
    Hold,
    Toggle,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct CustomButton {
    pub id: String,
    pub key: String,
    pub mode: ActivationMode,
}
impl CustomButton {
    pub fn preset(&self) -> Option<&'static super::keyboard::KeyPreset> {
        super::keyboard::key_preset(&self.key)
    }
    pub fn title(&self) -> &'static str {
        self.preset().map_or("?", |preset| preset.label)
    }
    pub(super) fn bindings(&self) -> Vec<Binding> {
        self.preset()
            .into_iter()
            .flat_map(|preset| preset.codes.iter().copied())
            .map(Binding::Key)
            .collect()
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum PresentationMode {
    #[default]
    Native,
    #[serde(rename = "letterbox_16_9")]
    Letterbox16By9,
    #[serde(rename = "stretch_16_9")]
    Stretch16By9,
    #[serde(rename = "letterbox_4_3")]
    Letterbox4By3,
    #[serde(rename = "letterbox_1_1")]
    Letterbox1By1,
}
impl PresentationMode {
    pub const ALL: [Self; 5] = [
        Self::Native,
        Self::Letterbox16By9,
        Self::Stretch16By9,
        Self::Letterbox4By3,
        Self::Letterbox1By1,
    ];
    pub fn label(self) -> &'static str {
        match self {
            Self::Native => "Nativo (pantalla completa)",
            Self::Letterbox16By9 => "16:9 (Letterbox con barras negras)",
            Self::Stretch16By9 => "16:9 (Estirado con deformación)",
            Self::Letterbox4By3 => "4:3 (Letterbox retro)",
            Self::Letterbox1By1 => "1:1 (Cuadrado centrado)",
        }
    }
    /// Projection aspect used to render the world before it is fitted to the
    /// physical display. `None` keeps the display's native aspect ratio.
    pub fn target_aspect(self) -> Option<f32> {
        match self {
            Self::Native => None,
            Self::Letterbox16By9 | Self::Stretch16By9 => Some(16.0 / 9.0),
            Self::Letterbox4By3 => Some(4.0 / 3.0),
            Self::Letterbox1By1 => Some(1.0),
        }
    }
    pub fn stretches(self) -> bool {
        self == Self::Stretch16By9
    }
    /// Calculate the visible content rectangle [offset_x, offset_y, width, height]
    /// within a screen of size [viewport_w, viewport_h].
    pub fn content_rect(self, viewport: [f32; 2]) -> [f32; 4] {
        let (vw, vh) = (viewport[0].max(1.0), viewport[1].max(1.0));
        let target_aspect = match self {
            Self::Native | Self::Stretch16By9 => return [0.0, 0.0, vw, vh],
            Self::Letterbox16By9 => 16.0 / 9.0,
            Self::Letterbox4By3 => 4.0 / 3.0,
            Self::Letterbox1By1 => 1.0,
        };
        let screen_aspect = vw / vh;
        if screen_aspect > target_aspect {
            let cw = vh * target_aspect;
            let ox = (vw - cw) / 2.0;
            [ox, 0.0, cw, vh]
        } else {
            let ch = vw / target_aspect;
            let oy = (vh - ch) / 2.0;
            [0.0, oy, vw, ch]
        }
    }
    /// Map a physical touch point into the content rectangle. Returns None if touched on letterbox bars.
    pub fn map_touch(self, p: [f32; 2], viewport: [f32; 2]) -> Option<[f32; 2]> {
        let [ox, oy, cw, ch] = self.content_rect(viewport);
        if p[0] < ox || p[0] > ox + cw || p[1] < oy || p[1] > oy + ch {
            None
        } else {
            Some([p[0] - ox, p[1] - oy])
        }
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum CutoutMode {
    #[default]
    #[serde(rename = "short_edges")]
    ShortEdges,
    #[serde(rename = "never")]
    Never,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum Scheme {
    #[default]
    JoystickCrosshair,
    JoystickTap,
    /// Retired D-pad profiles: still read from old saves, then moved to their joystick.
    DpadTap,
    DpadCrosshair,
}
impl Scheme {
    pub const ALL: [Self; 4] = [
        Self::JoystickCrosshair,
        Self::JoystickTap,
        Self::DpadTap,
        Self::DpadCrosshair,
    ];
    pub fn index(self) -> usize {
        Self::ALL.iter().position(|s| *s == self).unwrap_or(0)
    }
    pub fn label(self) -> &'static str {
        match self {
            Self::JoystickCrosshair => "Joystick y apuntar con la mira",
            Self::JoystickTap => "Joystick y pulsar para interactuar",
            Self::DpadTap => Self::JoystickTap.label(),
            Self::DpadCrosshair => Self::JoystickCrosshair.label(),
        }
    }
    pub fn tap(self) -> bool {
        matches!(self, Self::JoystickTap | Self::DpadTap)
    }
    pub fn crosshair(self) -> bool {
        matches!(self, Self::JoystickCrosshair | Self::DpadCrosshair)
    }
    /// The joystick profile a retired D-pad profile becomes.
    pub fn joystick(self) -> Self {
        match self {
            Self::DpadTap => Self::JoystickTap,
            Self::DpadCrosshair => Self::JoystickCrosshair,
            other => other,
        }
    }
}
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum JoystickMode {
    Fixed,
    #[default]
    Floating,
}
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Placement {
    pub center: [f32; 2],
    pub scale: f32,
    #[serde(default = "default_scale")]
    pub width_scale: f32,
    #[serde(default = "default_scale")]
    pub height_scale: f32,
    pub opacity: f32,
    /// When true, dragging this held control also moves the camera.
    #[serde(default)]
    pub look_on_drag: bool,
}
impl Placement {
    fn sanitize(&mut self) {
        for x in &mut self.center {
            *x = if x.is_finite() {
                x.clamp(0.0, 1.0)
            } else {
                0.5
            };
        }
        self.scale = if self.scale.is_finite() {
            self.scale.clamp(0.55, 1.8)
        } else {
            1.0
        };
        let width_scale = if self.width_scale.is_finite() {
            self.width_scale.clamp(0.55, 1.8)
        } else {
            1.0
        };
        let height_scale = if self.height_scale.is_finite() {
            self.height_scale.clamp(0.55, 1.8)
        } else {
            1.0
        };
        // Older layouts allowed non-proportional width/height. Fold that into
        // one scale once so the new editor always preserves each button's ratio.
        self.scale = (self.scale * (width_scale * height_scale).sqrt()).clamp(0.55, 1.8);
        self.width_scale = 1.0;
        self.height_scale = 1.0;
        self.opacity = if self.opacity.is_finite() {
            self.opacity.clamp(0.15, 1.0)
        } else {
            1.0
        };
    }
}

pub const CONTROL_PROFILE_COUNT: usize = 3;

fn profiles_empty(profiles: &[Option<ControlProfile>; CONTROL_PROFILE_COUNT]) -> bool {
    profiles.iter().all(Option::is_none)
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ControlProfile {
    pub layouts: [BTreeMap<String, Placement>; 4],
    pub hidden_buttons: [BTreeSet<String>; 4],
    pub custom_buttons: Vec<CustomButton>,
}

impl ControlProfile {
    fn from_settings(settings: &Settings) -> Self {
        Self {
            layouts: settings.layouts.clone(),
            hidden_buttons: settings.hidden_buttons.clone(),
            custom_buttons: settings.custom_buttons.clone(),
        }
    }

    fn apply(&self, settings: &mut Settings) {
        settings.layouts = self.layouts.clone();
        settings.hidden_buttons = self.hidden_buttons.clone();
        settings.custom_buttons = self.custom_buttons.clone();
    }

    fn sanitize(&mut self) {
        self.custom_buttons.retain(|button| {
            button.id.starts_with("CUSTOM_")
                && button.id.len() <= 24
                && super::keyboard::key_preset(&button.key).is_some()
        });
        self.custom_buttons.truncate(12);
        for hidden in &mut self.hidden_buttons {
            hidden.retain(|id| button_id_is_configurable(id));
        }
        for map in &mut self.layouts {
            map.retain(|key, placement| {
                let valid = key == "MOVE" || button_id_is_configurable(key);
                placement.sanitize();
                valid
            });
        }
    }
}

pub fn control_profile_name(index: usize) -> String {
    obsidian_client_core::lang::tr("obsidian.touch.layout.profile", &[&(index + 1)])
}
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    pub schema: u32,
    pub scheme: Scheme,
    pub layouts: [BTreeMap<String, Placement>; 4],
    /// Independent touch-control presets. The legacy fields above remain as
    /// the active profile's runtime view and migrate old saves on load.
    #[serde(default, skip_serializing_if = "profiles_empty")]
    pub profiles: [Option<ControlProfile>; CONTROL_PROFILE_COUNT],
    #[serde(default)]
    pub active_profile: usize,
    /// Hidden Bedrock-textured actions, saved separately for each scheme.
    #[serde(default)]
    pub hidden_buttons: [BTreeSet<String>; 4],
    /// User-added controls store one stable physical-key identity and its activation mode.
    #[serde(default)]
    pub custom_buttons: Vec<CustomButton>,
    /// `None` migrates old presets: saved MOVE placement means fixed; otherwise floating.
    pub joystick_mode: Option<JoystickMode>,
    /// When true, touch and hold always interact with the center crosshair in all schemes.
    #[serde(default)]
    pub crosshair_interaction: bool,
    /// When true, menus use relative touchpad-style cursor movement.
    #[serde(default)]
    pub virtual_mouse: bool,
    /// Virtual mouse movement sensitivity multiplier (1.0 default).
    #[serde(default = "default_sensitivity")]
    pub virtual_mouse_sensitivity: f32,
    /// Opt-in gyroscope camera aiming during gameplay.
    #[serde(default)]
    pub gyroscope: bool,
    /// Gyroscope sensitivity multiplier (1.0 default).
    #[serde(default = "default_sensitivity")]
    pub gyro_sensitivity: f32,
    /// Horizontal camera sensitivity multiplier (separate from the vanilla base slider).
    #[serde(default = "default_sensitivity")]
    pub camera_sensitivity_x: f32,
    /// Vertical camera sensitivity multiplier (separate from the horizontal axis).
    #[serde(default = "default_sensitivity")]
    pub camera_sensitivity_y: f32,
    /// Native touch rotation response, independent of mouse and gyroscope.
    #[serde(default)]
    pub camera_rotation_mode: RotationMode,
    /// Strength for distance/speed modes; fixed mode always ignores this.
    #[serde(default = "default_acceleration")]
    pub camera_acceleration: f32,
    /// Horizontal gyro sensitivity multiplier, independent of camera sensitivity.
    #[serde(default = "default_sensitivity")]
    pub gyro_sensitivity_x: f32,
    /// Vertical gyro sensitivity multiplier, independent of camera sensitivity.
    #[serde(default = "default_sensitivity")]
    pub gyro_sensitivity_y: f32,
    /// Presentation aspect ratio mode (Native, 16:9, 4:3, 1:1).
    #[serde(default)]
    pub presentation_mode: PresentationMode,
    /// Display camera cutout fitting mode.
    #[serde(default)]
    pub cutout_mode: CutoutMode,
    /// Whether fullscreen immersive mode is active (hides system bars).
    #[serde(default = "default_true")]
    pub immersive_mode: bool,
}
impl Default for Settings {
    fn default() -> Self {
        // Modern shooter layout (PUBG / CoD Mobile ergonomics):
        // Left hand controls locomotion and sprint (RUN placed directly above
        // the movement stick). Right hand controls the combat action arc
        // (HIT with look_on_drag, USE, JUMP, DUCK). Top sightlines remain
        // completely unobstructed with PERSPECTIVE at top-left and CHAT/MENU
        // safely placed at top-right. Existing obsidian-touch.json files remain intact.
        let mut primary = BTreeMap::new();
        primary.insert(
            "MOVE".into(),
            Placement {
                center: default_button_center("MOVE"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        primary.insert(
            "RUN".into(),
            Placement {
                center: default_button_center("RUN"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        primary.insert(
            "HIT".into(),
            Placement {
                center: default_button_center("HIT"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: true,
            },
        );
        primary.insert(
            "USE".into(),
            Placement {
                center: default_button_center("USE"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: true,
            },
        );
        primary.insert(
            "JUMP".into(),
            Placement {
                center: default_button_center("JUMP"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        primary.insert(
            "DUCK".into(),
            Placement {
                center: default_button_center("DUCK"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        primary.insert(
            "PERSPECTIVE".into(),
            Placement {
                center: default_button_center("PERSPECTIVE"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        primary.insert(
            "CHAT".into(),
            Placement {
                center: default_button_center("CHAT"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        primary.insert(
            "MENU".into(),
            Placement {
                center: default_button_center("MENU"),
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        let layouts = std::array::from_fn(|_| primary.clone());
        let mut settings = Self {
            schema: 8,
            scheme: Scheme::JoystickCrosshair,
            layouts,
            profiles: std::array::from_fn(|_| None),
            active_profile: 0,
            hidden_buttons: std::array::from_fn(|_| BTreeSet::new()),
            custom_buttons: Vec::new(),
            joystick_mode: Some(JoystickMode::Fixed),
            crosshair_interaction: false,
            virtual_mouse: false,
            virtual_mouse_sensitivity: 1.0,
            gyroscope: false,
            gyro_sensitivity: 1.0,
            camera_sensitivity_x: 1.0,
            camera_sensitivity_y: 1.0,
            // Speed-based touch acceleration is the native default for new
            // layouts; Fixed remains available as the explicit disabled mode.
            camera_rotation_mode: RotationMode::Speed,
            camera_acceleration: default_acceleration(),
            gyro_sensitivity_x: 1.0,
            gyro_sensitivity_y: 1.0,
            presentation_mode: PresentationMode::Native,
            cutout_mode: CutoutMode::ShortEdges,
            immersive_mode: true,
        };
        settings.initialize_profiles();
        settings
    }
}
impl Settings {
    fn initialize_profiles(&mut self) {
        let base = ControlProfile::from_settings(self);
        self.profiles = std::array::from_fn(|_| Some(base.clone()));
        self.active_profile = self.active_profile.min(CONTROL_PROFILE_COUNT - 1);
    }

    fn capture_active_profile(&mut self) {
        self.active_profile = self.active_profile.min(CONTROL_PROFILE_COUNT - 1);
        self.profiles[self.active_profile] = Some(ControlProfile::from_settings(self));
    }

    pub fn select_profile(&mut self, index: usize) -> bool {
        if index >= CONTROL_PROFILE_COUNT || index == self.active_profile {
            return false;
        }
        self.capture_active_profile();
        if let Some(profile) = self.profiles[index].clone() {
            profile.apply(self);
        }
        self.active_profile = index;
        true
    }

    pub fn reset_active_profile(&mut self) {
        let index = self.active_profile.min(CONTROL_PROFILE_COUNT - 1);
        let defaults = Self::default();
        if let Some(profile) = defaults.profiles[index].clone() {
            profile.apply(self);
            self.profiles[index] = Some(profile);
            self.active_profile = index;
        }
    }

    pub fn profile_name(&self) -> String {
        control_profile_name(self.active_profile)
    }

    pub fn effective_joystick_mode(&self) -> JoystickMode {
        self.joystick_mode.unwrap_or_else(|| {
            if self.layouts[self.scheme.index()].contains_key("MOVE") {
                JoystickMode::Fixed
            } else {
                JoystickMode::Floating
            }
        })
    }
    /// Keep action-button layout and visibility common to all movement
    /// profiles. The MOVE placement remains profile-specific for fixed sticks.
    pub fn sync_action_layouts(&mut self) {
        let source_index = self.scheme.index();
        let source = self.layouts[source_index].clone();
        let hidden = self.hidden_buttons[source_index].clone();
        for index in 0..self.layouts.len() {
            if index == source_index {
                continue;
            }
            let layout = &mut self.layouts[index];
            layout.retain(|id, _| id == "MOVE");
            for (id, placement) in &source {
                if id != "MOVE" {
                    layout.insert(id.clone(), placement.clone());
                }
            }
            self.hidden_buttons[index] = hidden.clone();
        }
    }
    fn migrate_old_key_buttons(value: &mut serde_json::Value) {
        fn migrate_object(object: &mut serde_json::Map<String, serde_json::Value>) {
            let Some(buttons) = object
                .get_mut("custom_buttons")
                .and_then(serde_json::Value::as_array_mut)
            else {
                return;
            };
            for button in buttons {
                let Some(fields) = button.as_object_mut() else {
                    continue;
                };
                if !fields.contains_key("key") {
                    let action = fields.get("action").and_then(serde_json::Value::as_u64);
                    if let Some(key) = action.and_then(|index| match index as usize {
                        0 | 25 => Some("especiales/SPACE"),
                        1 | 11 | 26 | 27 => Some("especiales/SHIFT"),
                        2 | 10 => Some("especiales/CTRL"),
                        5 => Some("letras/E"),
                        6 => Some("letras/Q"),
                        7 => Some("letras/F"),
                        8 => Some("funciones/F5"),
                        9 => Some("letras/T"),
                        12 => Some("letras/W"),
                        13 => Some("letras/S"),
                        14 => Some("letras/A"),
                        15 => Some("letras/D"),
                        16..=24 => Some(match index as usize {
                            16 => "numeros/1",
                            17 => "numeros/2",
                            18 => "numeros/3",
                            19 => "numeros/4",
                            20 => "numeros/5",
                            21 => "numeros/6",
                            22 => "numeros/7",
                            23 => "numeros/8",
                            _ => "numeros/9",
                        }),
                        28 => Some("especiales/ENTER"),
                        29 => Some("especiales/TAB"),
                        30 => Some("especiales/BACKSPACE"),
                        31 => Some("especiales/ESC"),
                        32..=43 => Some(match index as usize {
                            32 => "funciones/F1",
                            33 => "funciones/F2",
                            34 => "funciones/F3",
                            35 => "funciones/F4",
                            36 => "funciones/F5",
                            37 => "funciones/F6",
                            38 => "funciones/F7",
                            39 => "funciones/F8",
                            40 => "funciones/F9",
                            41 => "funciones/F10",
                            42 => "funciones/F11",
                            _ => "funciones/F12",
                        }),
                        _ => None,
                    }) {
                        fields.insert("key".into(), serde_json::Value::String(key.into()));
                    }
                }
                fields.remove("action");
                fields.remove("appearance");
            }
        }
        if let Some(object) = value.as_object_mut() {
            migrate_object(object);
            if let Some(profiles) = object
                .get_mut("profiles")
                .and_then(serde_json::Value::as_array_mut)
            {
                for profile in profiles
                    .iter_mut()
                    .filter_map(serde_json::Value::as_object_mut)
                {
                    migrate_object(profile);
                }
            }
        }
    }
    pub fn load(path: &Path) -> Self {
        std::fs::metadata(path)
            .ok()
            .filter(|m| m.len() <= 65536)
            .and_then(|_| std::fs::read(path).ok())
            .and_then(|b| {
                let mut json = serde_json::from_slice::<serde_json::Value>(&b).ok()?;
                let has_profiles = json.get("profiles").is_some();
                Self::migrate_old_key_buttons(&mut json);
                serde_json::from_value::<Self>(json)
                    .ok()
                    .map(|settings| (settings, has_profiles))
            })
            .map(|(mut s, has_profiles)| {
                s.camera_acceleration = s.camera_acceleration.clamp(0.0, 1.0);
                if s.schema > 8 {
                    return Self::default();
                };
                s.custom_buttons.retain(|button| {
                    button.id.starts_with("CUSTOM_")
                        && button.id.len() <= 24
                        && super::keyboard::key_preset(&button.key).is_some()
                });
                s.custom_buttons.truncate(12);
                for hidden in &mut s.hidden_buttons {
                    hidden.retain(|id| button_id_is_configurable(id));
                }
                for map in &mut s.layouts {
                    map.retain(|k, v| {
                        let valid = k == "MOVE" || button_id_is_configurable(k);
                        v.sanitize();
                        valid
                    });
                }
                s.retire_dpad();
                if !has_profiles || profiles_empty(&s.profiles) {
                    s.initialize_profiles();
                } else {
                    let base = ControlProfile::from_settings(&s);
                    for index in 0..CONTROL_PROFILE_COUNT {
                        if let Some(profile) = s.profiles[index].as_mut() {
                            profile.sanitize();
                        } else {
                            let profile = base.clone();
                            s.profiles[index] = Some(profile);
                        }
                    }
                    s.active_profile = s.active_profile.min(CONTROL_PROFILE_COUNT - 1);
                    if let Some(profile) = s.profiles[s.active_profile].clone() {
                        profile.apply(&mut s);
                    }
                }
                s
            })
            .unwrap_or_default()
    }
    /// A save on a retired D-pad profile moves to its joystick: the D-pad's placements (its
    /// MOVE spot included), scale, opacity and hidden buttons replace the joystick's.
    fn retire_dpad(&mut self) {
        let (from, to) = (self.scheme.index(), self.scheme.joystick().index());
        if from == to {
            return;
        }
        self.layouts[to] = self.layouts[from].clone();
        self.hidden_buttons[to] = self.hidden_buttons[from].clone();
        for profile in self.profiles.iter_mut().flatten() {
            profile.layouts[to] = profile.layouts[from].clone();
            profile.hidden_buttons[to] = profile.hidden_buttons[from].clone();
        }
        if self.layouts[to].contains_key("MOVE") {
            self.joystick_mode = Some(JoystickMode::Fixed);
        }
        self.scheme = self.scheme.joystick();
    }
    /// A stored top-row centre from the old small HUD can collide with the
    /// larger controls. Reflow only a colliding top row, once per saved layout;
    /// movement, action placements, opacity and camera preferences survive.
    pub fn upgrade_hud_layout(&mut self, size: [f32; 2], safe: [f32; 4]) -> bool {
        if self.schema >= 5 {
            return false;
        }
        let bases: Vec<_> = buttons_with_safe_area(size[0], size[1], safe)
            .into_iter()
            .filter(|b| matches!(b.label, "PERSPECTIVE" | "CHAT" | "MENU"))
            .collect();
        let usable = [
            (size[0] - safe[0] - safe[2]).max(1.0),
            (size[1] - safe[1] - safe[3]).max(1.0),
        ];
        for i in 0..self.layouts.len() {
            let rects: Vec<_> = bases
                .iter()
                .map(|b| {
                    let p = self.layouts[i].get(b.label);
                    let w = b.rect[2] * p.map_or(1.0, |p| p.scale);
                    let h = b.rect[3] * p.map_or(1.0, |p| p.scale);
                    let center = p.map_or([b.rect[0] + w / 2.0, b.rect[1] + h / 2.0], |p| {
                        [
                            safe[0] + p.center[0] * usable[0],
                            safe[1] + p.center[1] * usable[1],
                        ]
                    });
                    [center[0] - w / 2.0, center[1] - h / 2.0, w, h]
                })
                .collect();
            let overlap = rects.iter().enumerate().any(|(a, r)| {
                rects.iter().skip(a + 1).any(|s| {
                    r[0] < s[0] + s[2]
                        && s[0] < r[0] + r[2]
                        && r[1] < s[1] + s[3]
                        && s[1] < r[1] + r[3]
                })
            });
            if overlap {
                let unit = bases[0].rect[2] / 58.5;
                let gap = 2.0 * unit;
                let width: f32 = rects.iter().map(|r| r[2]).sum::<f32>() + gap * 2.0;
                let mut x = safe[0] + (usable[0] - width) / 2.0;
                for name in ["PERSPECTIVE", "CHAT", "MENU"] {
                    let index = bases.iter().position(|b| b.label == name).unwrap();
                    let [_, _, w, h] = rects[index];
                    let place = self.layouts[i].entry(name.into()).or_insert(Placement {
                        center: [0.5, 0.0],
                        scale: 1.0,
                        width_scale: 1.0,
                        height_scale: 1.0,
                        opacity: 1.0,
                        look_on_drag: false,
                    });
                    place.center = [
                        (x + w / 2.0 - safe[0]) / usable[0],
                        (2.0 * unit + h / 2.0) / usable[1],
                    ];
                    x += w + gap;
                }
            }
        }
        self.schema = 5;
        true
    }

    pub fn save(&self, path: &Path) -> std::io::Result<()> {
        if let Some(parent) = path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let mut value = self.clone();
        value.schema = 8;
        value.joystick_mode = Some(self.effective_joystick_mode());
        value.capture_active_profile();
        let tmp = path.with_extension("json.tmp");
        let bytes = serde_json::to_vec(&value).map_err(std::io::Error::other)?;
        use std::io::Write;
        let mut f = std::fs::File::create(&tmp)?;
        f.write_all(&bytes)?;
        f.sync_all()?;
        std::fs::rename(tmp, path)
    }
    pub fn opacity(&self, id: &str) -> f32 {
        self.layouts[self.scheme.index()]
            .get(id)
            .map_or(1.0, |p| p.opacity)
    }
    pub fn look_on_drag(&self, id: &str) -> bool {
        self.layouts[self.scheme.index()]
            .get(id)
            .is_some_and(|placement| placement.look_on_drag)
    }
    pub fn placement(&self, id: &str, base: [f32; 4], size: [f32; 2], safe: [f32; 4]) -> Placement {
        let usable = [
            (size[0] - safe[0] - safe[2]).max(1.0),
            (size[1] - safe[1] - safe[3]).max(1.0),
        ];
        self.layouts[self.scheme.index()]
            .get(id)
            .cloned()
            .unwrap_or(Placement {
                center: [
                    (base[0] + base[2] / 2.0 - safe[0]) / usable[0],
                    (base[1] + base[3] / 2.0 - safe[1]) / usable[1],
                ],
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            })
    }
    pub fn rect(&self, id: &str, base: [f32; 4], size: [f32; 2], safe: [f32; 4]) -> [f32; 4] {
        let p = self.placement(id, base, size, safe);
        let usable = [
            (size[0] - safe[0] - safe[2]).max(1.0),
            (size[1] - safe[1] - safe[3]).max(1.0),
        ];
        let w = (base[2] * p.scale * p.width_scale).min(usable[0]);
        let h = (base[3] * p.scale * p.height_scale).min(usable[1]);
        [
            (safe[0] + p.center[0] * usable[0] - w / 2.0).clamp(safe[0], safe[0] + usable[0] - w),
            (safe[1] + p.center[1] * usable[1] - h / 2.0).clamp(safe[1], safe[1] + usable[1] - h),
            w,
            h,
        ]
    }
    pub fn movement_base(size: [f32; 2], safe: [f32; 4]) -> [f32; 4] {
        let c = stick_center_with_safe_area(size[1], safe);
        let r = stick_radius(size[1] - safe[1] - safe[3]);
        [c[0] - r, c[1] - r, 2.0 * r, 2.0 * r]
    }
    pub fn movement_rect(&self, size: [f32; 2], safe: [f32; 4]) -> [f32; 4] {
        let base = Self::movement_base(size, safe);
        if self.effective_joystick_mode() == JoystickMode::Fixed {
            self.rect("MOVE", base, size, safe)
        } else {
            base
        }
    }
    pub fn buttons(&self, size: [f32; 2], safe: [f32; 4]) -> Vec<Button> {
        let hidden = &self.hidden_buttons[self.scheme.index()];
        let mut buttons: Vec<_> = buttons_with_safe_area(size[0], size[1], safe)
            .into_iter()
            .filter(|button| !hidden.contains(button.label))
            .collect();
        for button in &mut buttons {
            if editable(button.label) {
                button.rect = self.rect(&button.id, button.rect, size, safe);
            }
        }
        let usable = [
            (size[0] - safe[0] - safe[2]).max(1.0),
            (size[1] - safe[1] - safe[3]).max(1.0),
        ];
        for (index, custom) in self.custom_buttons.iter().enumerate() {
            let bindings = custom.bindings();
            let Some(binding) = bindings.first().copied() else {
                continue;
            };
            let side = stick_radius(usable[1]) * 0.82;
            let base = [
                safe[0] + usable[0] * (0.84 - (index % 2) as f32 * 0.12) - side / 2.0,
                safe[1] + usable[1] * (0.48 + (index / 2 % 3) as f32 * 0.11) - side / 2.0,
                side,
                side,
            ];
            buttons.push(Button {
                rect: self.rect(&custom.id, base, size, safe),
                label: "CUSTOM",
                id: custom.id.clone(),
                binding,
                bindings,
                toggle: custom.mode == ActivationMode::Toggle,
                // Custom controls use one shared touch plate and a font glyph.
                // Do not load a separate full-size keyboard keycap per button.
                sprite: None,
                fallback_glyph: Some(custom.title().to_owned()),
            });
        }
        buttons
    }

    pub fn add_custom_button(&mut self, key: &str, size: [f32; 2], safe: [f32; 4]) -> String {
        if self.custom_buttons.len() >= 12 || super::keyboard::key_preset(key).is_none() {
            return String::new();
        }
        let next = self
            .custom_buttons
            .iter()
            .filter_map(|button| button.id.strip_prefix("CUSTOM_")?.parse::<u32>().ok())
            .max()
            .unwrap_or(0)
            .saturating_add(1);
        let id = format!("CUSTOM_{next}");
        let existing = self.buttons(size, safe);
        let movement = Self::movement_base(size, safe);
        let usable = [
            (size[0] - safe[0] - safe[2]).max(1.0),
            (size[1] - safe[1] - safe[3]).max(1.0),
        ];
        let side = stick_radius(usable[1]) * 0.82;
        let overlaps = |a: [f32; 4], b: [f32; 4]| {
            a[0] + 2.0 < b[0] + b[2]
                && b[0] + 2.0 < a[0] + a[2]
                && a[1] + 2.0 < b[1] + b[3]
                && b[1] + 2.0 < a[1] + a[3]
        };
        let center = (0..5)
            .flat_map(|row| (0..5).map(move |column| (row, column)))
            .map(|(row, column)| [0.38 + column as f32 * 0.12, 0.22 + row as f32 * 0.14])
            .find(|center| {
                let base = [
                    safe[0] + center[0] * usable[0] - side / 2.0,
                    safe[1] + center[1] * usable[1] - side / 2.0,
                    side,
                    side,
                ];
                let rect = self.rect(&id, base, size, safe);
                !overlaps(rect, movement)
                    && existing
                        .iter()
                        .filter(|button| !button.label.is_empty())
                        .all(|button| !overlaps(rect, button.rect))
            })
            .unwrap_or([0.5, 0.4]);
        self.custom_buttons.push(CustomButton {
            id: id.clone(),
            key: key.to_owned(),
            mode: ActivationMode::Tap,
        });
        self.layouts[self.scheme.index()].insert(
            id.clone(),
            Placement {
                center,
                scale: 1.0,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 1.0,
                look_on_drag: false,
            },
        );
        id
    }

    pub fn custom_button_mut(&mut self, id: &str) -> Option<&mut CustomButton> {
        self.custom_buttons
            .iter_mut()
            .find(|button| button.id == id)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Adjustment {
    Size,
    Opacity,
}
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum PanelState {
    #[default]
    Expanded,
    Collapsed,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum EditResult {
    Continue,
    Feedback,
    Save,
    Cancel,
}
pub struct Editor {
    original: Settings,
    pub selected: Option<String>,
    pub adjustment: Adjustment,
    pub button_picker: bool,
    pub picker_page: usize,
    pub blocked: bool,
    pub panel_state: PanelState,
    pub profile_picker: bool,
    pub exit_confirmation: bool,
    drag: Option<(u64, [f32; 2], [f32; 2])>,
    slider: Option<u64>,
}
#[derive(Clone, Copy)]
pub struct EditorUi {
    pub cancel: [f32; 4],
    pub panel_toggle: [f32; 4],
    pub profile: [f32; 4],
    pub add: [f32; 4],
    pub opacity_label: [f32; 4],
    pub size_label: [f32; 4],
    pub action: [f32; 4],
    pub activation: [f32; 4],
    pub look_toggle: [f32; 4],
    pub remove: [f32; 4],
    pub slider: [f32; 4],
    pub size_slider: [f32; 4],
    pub opacity_slider: [f32; 4],
    pub collapse_bar: [f32; 4],
    pub panel: [f32; 4],
    pub exit_dialog: [f32; 4],
    pub exit_note: [f32; 4],
    pub exit_stay: [f32; 4],
    pub exit_discard: [f32; 4],
    pub exit_save: [f32; 4],
    pub reset: [f32; 4],
    pub done: [f32; 4],
    pub modal: [f32; 4],
    pub close: [f32; 4],
}
pub fn editable(id: &str) -> bool {
    id.starts_with("CUSTOM_")
        || matches!(
            id,
            "MOVE"
                | "MENU"
                | "PERSPECTIVE"
                | "CHAT"
                | "SHOULDER"
                | "JUMP"
                | "HIT"
                | "USE"
                | "RUN"
                | "DUCK"
        )
}
/// Limited picker: only controls with real bundled Bedrock textures and a
/// useful touch action. It intentionally excludes debug and raw mouse keys.
pub const CUSTOM_BUTTONS: [&str; 8] = [
    "JUMP",
    "DUCK",
    "HIT",
    "USE",
    "RUN",
    "PERSPECTIVE",
    "CHAT",
    "SHOULDER",
];
pub fn button_id_is_configurable(id: &str) -> bool {
    id == "MENU" || CUSTOM_BUTTONS.contains(&id) || id.starts_with("CUSTOM_")
}
pub fn button_title(id: &str) -> String {
    let key = match id {
        "JUMP" => "obsidian.touch.button.jump_mobile",
        "DUCK" => "obsidian.touch.button.sneak_mobile",
        "HIT" => "obsidian.touch.button.attack_mobile",
        "USE" => "obsidian.touch.button.place_use_mobile",
        _ => return String::new(),
    };
    obsidian_client_core::lang::tr(key, &[])
}
pub fn contains(r: [f32; 4], p: [f32; 2]) -> bool {
    p[0] >= r[0] && p[0] < r[0] + r[2] && p[1] >= r[1] && p[1] < r[1] + r[3]
}
impl EditorUi {
    pub fn new(
        size: [f32; 2],
        safe: [f32; 4],
        state: PanelState,
        extra_rows: Option<usize>,
        modal_rows: usize,
    ) -> Self {
        let width = (size[0] - safe[0] - safe[2]).max(1.0);
        let height = (size[1] - safe[1] - safe[3]).max(1.0);
        // HudBatch dimensions are GUI-scaled, not physical pixels. On a
        // 2712x1220 POCO screen the GUI canvas is only about 543x244 units;
        // fixed 250px minimums therefore expanded the editor to full height.
        let ui_scale = (height / 540.0).clamp(0.38, 0.58);
        // The profile/action row and slider value need a real right inset.
        // A wider centered panel also gives the proportional sliders more
        // travel on landscape phone screens without making them full-screen.
        let w = (width * 0.52).clamp(200.0, 520.0).min(width);
        let x = safe[0] + (width - w) / 2.0;
        let h = (30.0 * ui_scale).clamp(11.0, 26.0);
        let gap = (h * 0.20).clamp(3.0, 5.0);
        let has_selection = extra_rows.is_some();
        let extra_rows = extra_rows.unwrap_or_default().min(2);
        // Calculate the panel from the last visible control instead of a
        // nominal row count; that count left a conspicuous empty footer.
        let panel_y = safe[1] + (height * 0.10).max(2.0);
        let row_h = h;
        // Reserve a little more header space so the title does not sit on
        // the popup's top border.
        let row_y = panel_y + row_h + 8.0 + gap;
        let inner_w = w - 28.0;
        let profile_w = inner_w * 0.37;
        let add_w = inner_w * 0.18;
        let reset_w = inner_w * 0.23;
        let profile = [x + 14.0, row_y, profile_w, row_h];
        let add = [profile[0] + profile_w + gap, row_y, add_w, row_h];
        let reset = [add[0] + add_w + gap, row_y, reset_w, row_h];
        let done = [
            reset[0] + reset_w + gap,
            row_y,
            inner_w - profile_w - add_w - reset_w - gap * 3.0,
            row_h,
        ];
        let slider_y = row_y + row_h + gap;
        let opacity_y = slider_y + row_h + gap * 0.70;
        let extra_y = opacity_y + row_h + gap;
        let half = (w - 24.0) / 2.0;
        let slider_x = x + w * 0.27;
        // Keep the percentage inside the popup with a comfortable right
        // inset. The previous reservation let "100%" spill past the frame.
        let slider_w = (w - (slider_x - x) - 52.0).max(44.0);
        let action_gap = (row_h * 0.30).max(3.0);
        let last_content_bottom = if !has_selection {
            row_y + row_h
        } else if extra_rows >= 2 {
            (extra_y + row_h + action_gap + row_h).max(opacity_y + row_h)
        } else if extra_rows > 0 {
            (extra_y + row_h).max(opacity_y + row_h)
        } else {
            opacity_y + row_h
        };
        let panel_height = if state == PanelState::Expanded {
            (last_content_bottom - panel_y + (gap * 1.8).max(4.0)).min((height - 4.0).max(1.0))
        } else {
            0.0
        };
        let panel = [x, panel_y, w, panel_height];
        let toggle_size = (row_h * 0.86).clamp(10.0, 20.0);
        let dialog_w = (width * 0.62).clamp(220.0, 420.0).min(width - 8.0);
        let dialog_h = row_h * 5.0 + gap * 6.0 + 12.0;
        let dialog_x = safe[0] + (width - dialog_w) / 2.0;
        let dialog_y = safe[1] + (height - dialog_h) / 2.0;
        let mut ui = Self {
            cancel: [safe[0] + 4.0, safe[1] + 4.0, 60.0, h],
            panel_toggle: [
                panel[0] + panel[2] - toggle_size - gap,
                panel[1] + gap * 0.5,
                toggle_size,
                toggle_size,
            ],
            profile,
            add,
            size_label: [x + 14.0, slider_y, w * 0.22, row_h],
            opacity_label: [x + 14.0, opacity_y, w * 0.22, row_h],
            look_toggle: [x + 10.0, extra_y, half, row_h],
            remove: [x + 14.0 + half, extra_y, half, row_h],
            action: [x + 10.0, extra_y, half, row_h],
            activation: [x + 10.0, extra_y + row_h + action_gap, w - 20.0, row_h],
            slider: [slider_x, slider_y, slider_w, row_h],
            size_slider: [slider_x, slider_y, slider_w, row_h],
            opacity_slider: [slider_x, opacity_y, slider_w, row_h],
            // The reopen affordance stays attached to the panel, not the
            // device's unrelated top-right corner.
            collapse_bar: [
                x + w - (row_h * 0.9).clamp(14.0, 22.0) - gap,
                panel[1] + gap,
                (row_h * 0.9).clamp(14.0, 22.0),
                (row_h * 0.9).clamp(14.0, 22.0),
            ],
            panel,
            exit_dialog: [dialog_x, dialog_y, dialog_w, dialog_h],
            exit_note: [
                dialog_x + gap + 4.0,
                dialog_y + row_h + gap * 2.0,
                dialog_w - 2.0 * (gap + 4.0),
                row_h,
            ],
            exit_stay: [
                dialog_x + gap + 4.0,
                dialog_y + 2.0 * row_h + gap * 3.0,
                dialog_w - 2.0 * (gap + 4.0),
                row_h,
            ],
            exit_discard: [
                dialog_x + gap + 4.0,
                dialog_y + 3.0 * row_h + gap * 4.0,
                dialog_w - 2.0 * (gap + 4.0),
                row_h,
            ],
            exit_save: [
                dialog_x + gap + 4.0,
                dialog_y + 4.0 * row_h + gap * 5.0,
                dialog_w - 2.0 * (gap + 4.0),
                row_h,
            ],
            reset,
            done,
            modal: [
                safe[0] + (width - w) / 2.0,
                safe[1]
                    + (height
                        - (row_h * (modal_rows as f32 + 1.0)
                            + gap * (modal_rows as f32 + 3.0)
                            + 12.0)
                            .min(height - 8.0))
                        / 2.0,
                w,
                (row_h * (modal_rows as f32 + 1.0) + gap * (modal_rows as f32 + 3.0) + 12.0)
                    .min(height - 8.0),
            ],
            close: [
                safe[0] + (width - w) / 2.0 + w - row_h - 4.0,
                safe[1]
                    + (height
                        - (row_h * (modal_rows as f32 + 1.0)
                            + gap * (modal_rows as f32 + 3.0)
                            + 12.0)
                            .min(height - 8.0))
                        / 2.0
                    + 2.0,
                row_h,
                row_h,
            ],
        };
        if state == PanelState::Collapsed {
            let hidden = [0.0; 4];
            ui.panel = hidden;
            ui.panel_toggle = hidden;
            ui.profile = hidden;
            ui.add = hidden;
            ui.opacity_label = hidden;
            ui.size_label = hidden;
            ui.look_toggle = hidden;
            ui.remove = hidden;
            ui.action = hidden;
            ui.activation = hidden;
            ui.slider = hidden;
            ui.size_slider = hidden;
            ui.opacity_slider = hidden;
            ui.reset = hidden;
            ui.done = hidden;
        }
        ui
    }
}
impl EditorUi {
    pub fn mode_row(&self, i: usize) -> [f32; 4] {
        [
            self.modal[0] + 6.0,
            self.modal[1] + self.close[3] + 12.0 + i as f32 * (self.close[3] + 3.0),
            self.modal[2] - 12.0,
            self.close[3],
        ]
    }
    pub fn button_row(&self, row: usize, column: usize) -> [f32; 4] {
        let x = self.modal[0] + 6.0;
        let y = self.modal[1] + self.close[3] + 12.0 + row as f32 * (self.close[3] + 3.0);
        let half = (self.modal[2] - 10.0) / 2.0;
        [x + column as f32 * (half + 2.0), y, half, self.close[3]]
    }
}
impl Editor {
    pub fn new(settings: &Settings) -> Self {
        Self {
            original: settings.clone(),
            selected: None,
            adjustment: Adjustment::Size,
            button_picker: false,
            picker_page: 0,
            blocked: false,
            panel_state: PanelState::Expanded,
            profile_picker: false,
            exit_confirmation: false,
            drag: None,
            slider: None,
        }
    }
    pub fn cancel(self, settings: &mut Settings) {
        *settings = self.original;
    }
    pub fn input(
        &mut self,
        settings: &mut Settings,
        id: u64,
        phase: winit::event::TouchPhase,
        p: [f32; 2],
        size: [f32; 2],
        safe: [f32; 4],
    ) -> EditResult {
        use winit::event::TouchPhase::*;
        let extra_rows = self.selected.as_ref().map(|name| {
            if name.starts_with("CUSTOM_") {
                2
            } else if name == "MOVE" {
                0
            } else {
                1
            }
        });
        let modal_rows = if self.profile_picker {
            3
        } else if self.button_picker {
            7
        } else {
            0
        };
        let ui = EditorUi::new(size, safe, self.panel_state, extra_rows, modal_rows);
        let before = settings.clone();
        if phase == Cancelled {
            self.drag = None;
            self.slider = None;
            return EditResult::Continue;
        }
        if phase == Started {
            if self.exit_confirmation {
                if contains(ui.exit_stay, p) {
                    self.exit_confirmation = false;
                } else if contains(ui.exit_discard, p) {
                    return EditResult::Cancel;
                } else if contains(ui.exit_save, p) {
                    return EditResult::Save;
                }
                return EditResult::Continue;
            }
            if self.panel_state == PanelState::Collapsed {
                if contains(ui.collapse_bar, p) {
                    self.panel_state = PanelState::Expanded;
                }
                // The collapsed bar is the only editor hit target; all other
                // touches continue to select and move the in-game controls.
                if contains(ui.collapse_bar, p) {
                    return EditResult::Continue;
                }
            }
            if self.profile_picker {
                if contains(ui.close, p) {
                    self.profile_picker = false;
                    return EditResult::Feedback;
                }
                for index in 0..CONTROL_PROFILE_COUNT {
                    if contains(ui.mode_row(index), p) {
                        settings.select_profile(index);
                        self.selected = None;
                        self.drag = None;
                        self.slider = None;
                        self.profile_picker = false;
                        return EditResult::Feedback;
                    }
                }
                self.profile_picker = false;
                return EditResult::Continue;
            }
            if self.button_picker {
                if contains(ui.close, p) {
                    self.button_picker = false;
                    return EditResult::Feedback;
                }
                if contains(ui.button_row(6, 0), p) {
                    self.picker_page = self.picker_page.saturating_sub(1);
                    return EditResult::Feedback;
                }
                if contains(ui.button_row(6, 1), p) {
                    self.picker_page = (self.picker_page + 1)
                        .min(super::keyboard::KEY_PRESETS.len().saturating_sub(1) / 12);
                    return EditResult::Feedback;
                }
                let first = self.picker_page * 12;
                for (visible, preset) in super::keyboard::KEY_PRESETS
                    .iter()
                    .skip(first)
                    .take(12)
                    .enumerate()
                {
                    if contains(ui.button_row(visible / 2, visible % 2), p) {
                        let id = settings.add_custom_button(preset.id, size, safe);
                        if id.is_empty() {
                            self.button_picker = false;
                            return EditResult::Continue;
                        }
                        self.selected = Some(id);
                        self.button_picker = false;
                        self.drag = None;
                        return EditResult::Feedback;
                    }
                }
                self.button_picker = false;
                return EditResult::Continue;
            }
            if contains(ui.cancel, p) {
                if settings == &self.original {
                    return EditResult::Cancel;
                }
                self.exit_confirmation = true;
                return EditResult::Continue;
            }
            if contains(ui.panel_toggle, p) {
                self.panel_state = match self.panel_state {
                    PanelState::Expanded => PanelState::Collapsed,
                    PanelState::Collapsed => PanelState::Expanded,
                };
                return EditResult::Feedback;
            }
            if self.panel_state != PanelState::Collapsed && contains(ui.profile, p) {
                self.profile_picker = true;
                return EditResult::Feedback;
            }
            if contains(ui.done, p) {
                return EditResult::Save;
            }
            if contains(ui.reset, p) {
                settings.reset_active_profile();
                self.selected = None;
                self.drag = None;
                return EditResult::Feedback;
            }
            if self.panel_state != PanelState::Collapsed && contains(ui.add, p) {
                self.button_picker = true;
                self.picker_page = 0;
                return EditResult::Feedback;
            }
            if self.selected.is_some() {
                if contains(ui.activation, p) {
                    if let Some(name) = &self.selected
                        && let Some(button) = settings.custom_button_mut(name)
                    {
                        button.mode = match button.mode {
                            ActivationMode::Tap => ActivationMode::Hold,
                            ActivationMode::Hold => ActivationMode::Toggle,
                            ActivationMode::Toggle => ActivationMode::Tap,
                        };
                    }
                    return EditResult::Feedback;
                }
                if contains(ui.look_toggle, p) {
                    if let Some(name) = &self.selected {
                        if let Some(button) = settings.custom_button_mut(name) {
                            // Camera drag is not currently configurable for a
                            // custom input because it would compete with the
                            // button's held action.
                            let _ = button;
                        } else if name != "MOVE"
                            && let Some(place) =
                                settings.layouts[settings.scheme.index()].get_mut(name)
                        {
                            place.look_on_drag = !place.look_on_drag;
                        }
                    }
                    return EditResult::Feedback;
                }
                if contains(ui.remove, p) {
                    if let Some(name) = &self.selected {
                        if name.starts_with("CUSTOM_") {
                            settings.custom_buttons.retain(|button| button.id != *name);
                            settings.layouts[settings.scheme.index()].remove(name);
                            self.selected = None;
                            self.drag = None;
                        } else if name != "MOVE" && name != "MENU" {
                            settings.hidden_buttons[settings.scheme.index()].insert(name.clone());
                            settings.layouts[settings.scheme.index()].remove(name);
                            self.selected = None;
                            self.drag = None;
                        }
                    }
                    return EditResult::Feedback;
                }
                if contains(ui.size_slider, p) {
                    self.adjustment = Adjustment::Size;
                    self.slider = Some(id);
                } else if contains(ui.opacity_slider, p) {
                    self.adjustment = Adjustment::Opacity;
                    self.slider = Some(id);
                }
            }
            if self.slider.is_none() {
                let mut controls: Vec<_> = settings
                    .buttons(size, safe)
                    .into_iter()
                    .filter(|b| editable(&b.id))
                    .map(|b| (b.id, b.rect))
                    .collect();
                controls.push(("MOVE".to_owned(), Settings::movement_base(size, safe)));
                self.selected = controls
                    .into_iter()
                    .rev()
                    .find(|(name, base)| contains(settings.rect(name, *base, size, safe), p))
                    .map(|(name, base)| {
                        if name == "MOVE" {
                            settings.joystick_mode = Some(JoystickMode::Fixed);
                        }
                        let place = settings.placement(&name, base, size, safe);
                        self.drag = Some((id, p, place.center));
                        settings.layouts[settings.scheme.index()]
                            .entry(name.clone())
                            .or_insert(place);
                        name
                    });
            }
        }
        if self.slider == Some(id) && matches!(phase, Started | Moved) {
            if let Some(name) = &self.selected
                && let Some(place) = settings.layouts[settings.scheme.index()].get_mut(name)
            {
                let slider = if self.adjustment == Adjustment::Opacity {
                    ui.opacity_slider
                } else {
                    ui.size_slider
                };
                // Keep hit testing aligned with the Java vanilla handle
                // drawn by the editor (gui/sprites/widget/slider_handle).
                let thumb_width = 8.0;
                let value = ((p[0] - slider[0] - thumb_width * 0.5)
                    / (slider[2] - thumb_width).max(1.0))
                .clamp(0.0, 1.0);
                match self.adjustment {
                    Adjustment::Size => place.scale = 0.55 + value * 1.25,
                    Adjustment::Opacity => place.opacity = 0.15 + value * 0.85,
                }
            }
        } else if phase == Moved
            && let Some((owner, start, center)) = self.drag
            && owner == id
            && let Some(name) = &self.selected
            && let Some(place) = settings.layouts[settings.scheme.index()].get_mut(name)
        {
            place.center = [
                (center[0] + (p[0] - start[0]) / (size[0] - safe[0] - safe[2]).max(1.0))
                    .clamp(0.0, 1.0),
                (center[1] + (p[1] - start[1]) / (size[1] - safe[1] - safe[3]).max(1.0))
                    .clamp(0.0, 1.0),
            ];
        }
        if matches!(phase, Started | Moved)
            && let Some(name) = &self.selected
        {
            let get_rect = |settings: &Settings| {
                if name == "MOVE" {
                    Some(settings.movement_rect(size, safe))
                } else {
                    settings
                        .buttons(size, safe)
                        .into_iter()
                        .find(|b| b.id == *name)
                        .map(|b| b.rect)
                }
            };
            if let Some(rect) = get_rect(settings) {
                let intersects = |b: [f32; 4]| {
                    rect[0] + 1.0 < b[0] + b[2]
                        && b[0] + 1.0 < rect[0] + rect[2]
                        && rect[1] + 1.0 < b[1] + b[3]
                        && b[1] + 1.0 < rect[1] + rect[3]
                };
                let collision = settings
                    .buttons(size, safe)
                    .iter()
                    .any(|b| b.id != *name && intersects(b.rect))
                    || (name != "MOVE" && intersects(settings.movement_rect(size, safe)));
                self.blocked = collision;
                if collision {
                    *settings = before;
                }
            }
        }
        if phase == Ended {
            if self.drag.is_some_and(|d| d.0 == id) {
                self.drag = None;
            }
            if self.slider == Some(id) {
                self.slider = None;
            }
        }
        EditResult::Continue
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn obsolete_sprint_fields_do_not_break_touch_settings_loading() {
        let raw_json = serde_json::json!({
            "schema": 8,
            "active_profile": 0,
            "sprint_lock_enabled": true,
            "sprint_sensitivity": 0.85,
            "sprint_mode": "auto_sprint",
            "profiles": [
                {
                    "layouts": [{}, {}, {}, {}],
                    "hidden_buttons": [[], [], [], []],
                    "custom_buttons": [],
                    "sprint_lock_enabled": true,
                    "sprint_sensitivity": 0.85,
                    "sprint_mode": "auto_sprint"
                },
                null,
                null
            ]
        });
        let path = std::env::temp_dir().join(format!(
            "obsidian-obsolete-sprint-{}.json",
            std::process::id()
        ));
        std::fs::write(&path, serde_json::to_vec(&raw_json).unwrap()).unwrap();
        let loaded = Settings::load(&path);
        let _ = std::fs::remove_file(&path);
        assert_eq!(loaded.active_profile, 0);
        assert!(loaded.profiles[0].is_some());
    }
    #[test]
    fn saved_positions_stay_in_safe_bounds_after_rotation() {
        let mut s = Settings::default();
        s.layouts[0].insert(
            "JUMP".into(),
            Placement {
                center: [1.0, 0.0],
                scale: 1.8,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 0.5,
                look_on_drag: false,
            },
        );
        for size in [[1280.0, 575.0], [600.0, 960.0], [800.0, 480.0]] {
            for b in s
                .buttons(size, [30.0, 20.0, 30.0, 15.0])
                .into_iter()
                .filter(|b| b.label == "JUMP")
            {
                assert!(b.rect[0] >= 30.0 && b.rect[1] >= 20.0);
                assert!(b.rect[0] + b.rect[2] <= size[0] - 30.0 + 0.01);
                assert!(b.rect[1] + b.rect[3] <= size[1] - 15.0 + 0.01);
            }
        }
    }
    #[test]
    fn custom_key_and_mode_survive_save_and_reload() {
        let path = std::env::temp_dir().join(format!(
            "obsidian-touch-key-{}-{}.json",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let mut settings = Settings::default();
        settings.add_custom_button("funciones/F3", [1280.0, 575.0], [0.0; 4]);
        settings.custom_button_mut("CUSTOM_1").unwrap().mode = ActivationMode::Toggle;
        settings.save(&path).unwrap();
        let loaded = Settings::load(&path);
        let button = loaded
            .custom_buttons
            .iter()
            .find(|button| button.id == "CUSTOM_1")
            .unwrap();
        assert_eq!(button.key, "funciones/F3");
        assert_eq!(button.mode, ActivationMode::Toggle);
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn custom_key_uses_shared_plate_and_font_label_not_a_keycap_sprite() {
        let mut settings = Settings::default();
        settings.add_custom_button("letras/B", [1280.0, 575.0], [0.0; 4]);
        let button = settings
            .buttons([1280.0, 575.0], [0.0; 4])
            .into_iter()
            .find(|button| button.id == "CUSTOM_1")
            .unwrap();
        assert!(button.sprite.is_none());
        assert_eq!(button.fallback_glyph.as_deref(), Some("B"));
    }

    #[test]
    fn old_action_and_icon_custom_button_migrates_to_one_key_identity() {
        let path = std::env::temp_dir().join(format!(
            "obsidian-touch-migrate-{}-{}.json",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        std::fs::write(
            &path,
            r#"{"schema":7,"custom_buttons":[{"id":"CUSTOM_1","action":34,"appearance":3,"mode":"hold"}]}"#,
        ).unwrap();
        let loaded = Settings::load(&path);
        let button = loaded
            .custom_buttons
            .iter()
            .find(|button| button.id == "CUSTOM_1")
            .unwrap();
        assert_eq!(button.key, "funciones/F3");
        assert_eq!(button.mode, ActivationMode::Hold);
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn cancel_restores_entire_edit_session() {
        let mut s = Settings::default();
        s.layouts[0].clear();
        let e = Editor::new(&s);
        s.scheme = Scheme::JoystickTap;
        s.layouts[0].insert(
            "JUMP".into(),
            Placement {
                center: [0.5, 0.5],
                scale: 1.4,
                width_scale: 1.0,
                height_scale: 1.0,
                opacity: 0.4,
                look_on_drag: false,
            },
        );
        e.cancel(&mut s);
        assert_eq!(s.scheme, Scheme::JoystickCrosshair);
        assert!(s.layouts[0].is_empty());
    }

    #[test]
    fn a_dpad_save_moves_to_its_joystick_keeping_placements() {
        let path = std::env::temp_dir().join(format!("touch-dpad-{}.json", std::process::id()));
        let mut old = Settings::default();
        let dpad = Scheme::DpadCrosshair.index();
        old.scheme = Scheme::DpadCrosshair;
        let moved = Placement {
            center: [0.2, 0.7],
            scale: 1.3,
            width_scale: 1.0,
            height_scale: 1.0,
            opacity: 0.5,
            look_on_drag: false,
        };
        old.layouts[dpad].insert("MOVE".into(), moved.clone());
        old.layouts[dpad].insert(
            "JUMP".into(),
            Placement {
                opacity: 0.3,
                ..moved.clone()
            },
        );
        old.hidden_buttons[dpad].insert("CHAT".into());
        old.save(&path).unwrap();
        let s = Settings::load(&path);
        std::fs::remove_file(&path).unwrap();
        let stick = Scheme::JoystickCrosshair.index();
        assert_eq!(s.scheme, Scheme::JoystickCrosshair);
        assert_eq!(s.layouts[stick]["MOVE"], moved);
        assert_eq!(s.layouts[stick]["JUMP"].opacity, 0.3);
        assert!(s.hidden_buttons[stick].contains("CHAT"));
        assert_eq!(s.effective_joystick_mode(), JoystickMode::Fixed);
    }
}

#[cfg(test)]
mod modal_tests {
    use super::*;
    #[test]
    fn top_hud_buttons_are_editable_in_every_scheme() {
        let mut settings = Settings::default();
        for scheme in Scheme::ALL {
            settings.scheme = scheme;
            let b = settings.buttons([678.0, 305.0], [0.0; 4]);
            assert!(b.iter().any(|b| b.label == "PERSPECTIVE"));
            assert!(!b.iter().any(|b| b.label == "EDIT"));
            assert!(editable("MENU"));
            assert!(editable("PERSPECTIVE"));
            assert!(editable("CHAT"));
        }
    }
}

#[cfg(test)]
mod prompt03_presentation_tests {
    use super::*;

    #[test]
    fn test_presentation_native_covers_entire_viewport() {
        let size = [2712.0, 1220.0];
        let rect = PresentationMode::Native.content_rect(size);
        assert_eq!(rect, [0.0, 0.0, 2712.0, 1220.0]);
        let mapped = PresentationMode::Native.map_touch([500.0, 600.0], size);
        assert_eq!(mapped, Some([500.0, 600.0]));
    }

    #[test]
    fn test_presentation_16_by_9_pillarbox_and_touch_mapping() {
        // Screen aspect 2712 / 1220 = 2.22 (wider than 16:9 = 1.777)
        let size = [2712.0, 1220.0];
        let rect = PresentationMode::Letterbox16By9.content_rect(size);
        let expected_w = 1220.0 * (16.0 / 9.0);
        let expected_ox = (2712.0 - expected_w) / 2.0;
        assert!((rect[0] - expected_ox).abs() < 0.01);
        assert_eq!(rect[1], 0.0);
        assert!((rect[2] - expected_w).abs() < 0.01);
        assert_eq!(rect[3], 1220.0);

        // Touch on left black bar is rejected
        assert_eq!(
            PresentationMode::Letterbox16By9.map_touch([expected_ox - 10.0, 500.0], size),
            None
        );
        // Touch on right black bar is rejected
        assert_eq!(
            PresentationMode::Letterbox16By9
                .map_touch([expected_ox + expected_w + 10.0, 500.0], size),
            None
        );
        // Touch inside content is remapped to content origin
        let mapped = PresentationMode::Letterbox16By9
            .map_touch([expected_ox + 100.0, 300.0], size)
            .unwrap();
        assert!((mapped[0] - 100.0).abs() < 0.01);
        assert!((mapped[1] - 300.0).abs() < 0.01);
    }

    #[test]
    fn test_presentation_4_by_3_letterbox_and_black_bar_rejection() {
        let size = [1920.0, 1080.0];
        let rect = PresentationMode::Letterbox4By3.content_rect(size);
        let _expected_w = 1080.0 * (4.0 / 3.0); // 1440.0
        let _expected_ox = (1920.0 - 1440.0) / 2.0; // 240.0
        assert_eq!(rect, [240.0, 0.0, 1440.0, 1080.0]);

        assert_eq!(
            PresentationMode::Letterbox4By3.map_touch([50.0, 500.0], size),
            None
        );
        assert_eq!(
            PresentationMode::Letterbox4By3.map_touch([1900.0, 500.0], size),
            None
        );
        assert_eq!(
            PresentationMode::Letterbox4By3.map_touch([240.0, 0.0], size),
            Some([0.0, 0.0])
        );
    }

    #[test]
    fn test_presentation_1_by_1_square_centering() {
        let size = [2000.0, 1000.0];
        let rect = PresentationMode::Letterbox1By1.content_rect(size);
        // Square 1000x1000 centered in 2000x1000 -> offset x = 500.0
        assert_eq!(rect, [500.0, 0.0, 1000.0, 1000.0]);
        assert_eq!(
            PresentationMode::Letterbox1By1.map_touch([200.0, 500.0], size),
            None
        );
        assert_eq!(
            PresentationMode::Letterbox1By1.map_touch([1600.0, 500.0], size),
            None
        );
        assert_eq!(
            PresentationMode::Letterbox1By1.map_touch([700.0, 600.0], size),
            Some([200.0, 600.0])
        );
    }
}

//! Obsidian (module `camara-carrera`): the camera of Obsidian Reborn 0.4.0-alpha.45 (the build on
//! the LG, commit `a33c415d46` of the `jolly-cabin` checkout), ported to this engine: each view's
//! field of view, the camera behind the player over the shoulder (fixed, dynamic or by a button),
//! the body in first person, and sprint. The camera turns the frame the finger moves: no smoothing,
//! glide or lead (they added input lag and were removed on 2026-11-22).
//!
//! This file holds the options (kept in `obsidian-extras.txt` next to the touch camera's, so
//! `options.txt` stays vanilla's) and the view placement of the new camera
//! (`camera.rs::align_with_entity` there). The free camera's behaviour is the game's side,
//! `game/obsidian_camara_libre.rs`. Obsidian code is MIT.

use crate::camera::{Camera, CameraType};

// The keys, as the LG build saved them, with Obsidian's prefix.
pub const FIRST_PERSON_BODY: &str = "obsidianFirstPersonBody";
pub const OVER_SHOULDER: &str = "obsidianOverShoulder";
pub const SHOULDER_MODE: &str = "obsidianShoulderMode";
pub const FIRST_PERSON_FOV: &str = "obsidianFirstPersonFov";
pub const THIRD_PERSON_FOV: &str = "obsidianThirdPersonFov";
pub const FOV_LINKED: &str = "obsidianFovLinked";
pub const AUTO_SPRINT: &str = "obsidianAutoSprint";
/// beta.27's own shoulder option (0 off, 1 right, 2 left): read once as "over the shoulder".
const OLD_SHOULDER: &str = "obsidianShoulder";

/// How far the camera moves to the right of the eye (the player sits left of centre), how far
/// above the eye it rides, and how far back it sits at 70° (vanilla: 4).
pub const OVER_SHOULDER_OFFSET: f32 = 0.55;
pub const OVER_SHOULDER_LIFT: f32 = 0.25;
pub const NEW_CAMERA_DISTANCE: f64 = 2.6;

const ANDROID: bool = cfg!(target_os = "android");

/// Which shoulder the new camera takes: fixed (player on the left), dynamic (it follows a
/// sustained sideways run), or a touch button swaps it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ShoulderMode {
    Fixed,
    Dynamic,
    Button,
}

impl ShoulderMode {
    pub fn index(self) -> u32 {
        match self {
            Self::Fixed => 0,
            Self::Dynamic => 1,
            Self::Button => 2,
        }
    }
    pub fn from_index(i: u32) -> Self {
        match i {
            1 => Self::Dynamic,
            2 => Self::Button,
            _ => Self::Fixed,
        }
    }
    pub fn cycled(self, back: bool) -> Self {
        Self::from_index((self.index() + if back { 2 } else { 1 }) % 3)
    }
    pub fn key(self) -> &'static str {
        match self {
            Self::Fixed => "obsidian.camera.shoulder_mode.fixed",
            Self::Dynamic => "obsidian.camera.shoulder_mode.dynamic",
            Self::Button => "obsidian.camera.shoulder_mode.button",
        }
    }
}

/// The camera options. Defaults are the LG build's: its owner's tuning on Android, vanilla on PC.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct CamaraCarrera {
    /// First person shows the body (no head), with vanilla hands for items in use, maps and
    /// crossbows.
    pub first_person_body: bool,
    /// The camera behind the player goes over the shoulder and orbits freely (the new camera).
    pub over_shoulder: bool,
    pub shoulder_mode: ShoulderMode,
    /// Degrees (30..110), or 0 for the general Field of View.
    pub first_person_fov: u32,
    /// Degrees on the slider (30..120; the new camera spreads them over 30..60), or 0.
    pub third_person_fov: u32,
    /// "Sync FOV": both views use the general Field of View.
    pub fov_linked: bool,
    /// Moving forward sprints (the "Sprint: Always" value).
    pub auto_sprint: bool,
}

impl Default for CamaraCarrera {
    fn default() -> Self {
        Self {
            first_person_body: ANDROID,
            over_shoulder: ANDROID,
            shoulder_mode: if ANDROID {
                ShoulderMode::Dynamic
            } else {
                ShoulderMode::Fixed
            },
            first_person_fov: if ANDROID { 90 } else { 0 },
            third_person_fov: if ANDROID { 80 } else { 0 },
            fov_linked: !ANDROID,
            auto_sprint: false,
        }
    }
}

impl CamaraCarrera {
    fn flags(&mut self) -> [(&'static str, &mut bool); 4] {
        [
            (FIRST_PERSON_BODY, &mut self.first_person_body),
            (OVER_SHOULDER, &mut self.over_shoulder),
            (FOV_LINKED, &mut self.fov_linked),
            (AUTO_SPRINT, &mut self.auto_sprint),
        ]
    }

    /// One `key:value` line of `obsidian-extras.txt`; false when the key isn't one of these.
    pub fn parse_line(&mut self, key: &str, value: &str) -> bool {
        let value = value.trim();
        let number = |v: &str| v.parse::<u32>().ok();
        match key {
            SHOULDER_MODE => {
                self.shoulder_mode =
                    number(value).map_or(self.shoulder_mode, |m| ShoulderMode::from_index(m.min(2)))
            }
            FIRST_PERSON_FOV => {
                self.first_person_fov =
                    number(value).map_or(self.first_person_fov, clamp_custom_fov)
            }
            THIRD_PERSON_FOV => {
                self.third_person_fov = number(value).map_or(self.third_person_fov, |v| {
                    if v == 0 { 0 } else { v.clamp(30, 120) }
                })
            }
            OLD_SHOULDER => {
                if number(value).unwrap_or(0) > 0 {
                    self.over_shoulder = true;
                }
            }
            _ => {
                for (k, flag) in self.flags() {
                    if k == key {
                        *flag = value == "true";
                        return true;
                    }
                }
                return false;
            }
        }
        true
    }

    /// The lines that differ from the defaults, for `obsidian-extras.txt`.
    pub fn serialize(&self, out: &mut String) {
        let d = Self::default();
        let mut me = *self;
        let mut def = d;
        for ((key, value), (_, default)) in me.flags().into_iter().zip(def.flags()) {
            if *value != *default {
                out.push_str(&format!("{key}:{value}\n"));
            }
        }
        if self.shoulder_mode != d.shoulder_mode {
            out.push_str(&format!("{SHOULDER_MODE}:{}\n", self.shoulder_mode.index()));
        }
        if self.first_person_fov != d.first_person_fov {
            out.push_str(&format!("{FIRST_PERSON_FOV}:{}\n", self.first_person_fov));
        }
        if self.third_person_fov != d.third_person_fov {
            out.push_str(&format!("{THIRD_PERSON_FOV}:{}\n", self.third_person_fov));
        }
    }

    /// The field of view a view uses (`Graphics::view_fov` on the LG): the general one while
    /// synced or when the view has no value of its own (0), otherwise the view's.
    pub fn view_fov(&self, general: f32, own: u32) -> f32 {
        if self.fov_linked || own == 0 {
            general
        } else {
            own as f32
        }
    }

    /// The Field of View the camera uses for a view (`Game::fov_option` on the LG): first person's
    /// own, or the third-person views' only with Over shoulder on; the new camera spreads its
    /// slider over 30..60.
    pub fn fov_option(&self, general: f32, first_person: bool, new_camera: bool) -> i32 {
        let own = if first_person || !self.over_shoulder {
            self.first_person_fov
        } else {
            self.third_person_fov
        };
        let fov = self.view_fov(general, own);
        if new_camera {
            return new_camera_fov(fov).round() as i32;
        }
        fov.round() as i32
    }

    /// "Sync FOV" turned off: a view without its own value starts from the general one.
    pub fn unlink_fov(&mut self, general: f32) {
        if !self.fov_linked {
            return;
        }
        let general = general.round().clamp(30.0, 110.0) as u32;
        self.fov_linked = false;
        if self.first_person_fov == 0 {
            self.first_person_fov = general;
        }
        if self.third_person_fov == 0 {
            self.third_person_fov = general;
        }
    }
}

/// A custom field of view: 0 keeps the general one, anything else is 30 to 110.
pub fn clamp_custom_fov(v: u32) -> u32 {
    if v == 0 { 0 } else { v.clamp(30, 110) }
}
/// The first-person slider (0..=1): 30 to 110 in steps of one, like vanilla's.
pub fn custom_fov_to_slider(fov: u32) -> f32 {
    (fov.clamp(30, 110) as f32 - 30.0) / 80.0
}
pub fn custom_fov_from_slider(v: f32) -> u32 {
    30 + (v.clamp(0.0, 1.0) * 80.0).round() as u32
}
/// The third-person slider: 30 to 120.
pub fn third_fov_to_slider(fov: u32) -> f32 {
    (fov.clamp(30, 120) as f32 - 30.0) / 90.0
}
pub fn third_fov_from_slider(v: f32) -> u32 {
    30 + (v.clamp(0.0, 1.0) * 90.0).round() as u32
}
/// The field of view the new camera really uses for the slider's `shown` degrees: 30..120
/// spread over 30..60, so the player keeps a steady size on screen.
pub fn new_camera_fov(shown: f32) -> f32 {
    30.0 + (shown.clamp(30.0, 120.0) - 30.0) / 3.0
}
/// How far back the new camera sits for a field of view: `NEW_CAMERA_DISTANCE` at 70°, a wider
/// view brings it in, never closer than 2 blocks nor further than 3.4.
pub fn new_camera_distance(fov: i32) -> f64 {
    let half = |degrees: f64| (degrees.clamp(30.0, 170.0) / 2.0).to_radians().tan();
    let full = half(70.0) / half(f64::from(fov));
    (NEW_CAMERA_DISTANCE * full.sqrt()).clamp(2.0, 3.4)
}

/// The "Sprint" option of Movement and actions: vanilla's Hold and Toggle, and Always
/// (auto-sprint). Always keeps the key itself on Hold, so the two never stack.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum SprintMode {
    Hold,
    Toggle,
    Always,
}

impl SprintMode {
    pub fn of(toggle_sprint: bool, auto_sprint: bool) -> Self {
        match (auto_sprint, toggle_sprint) {
            (true, _) => Self::Always,
            (false, true) => Self::Toggle,
            (false, false) => Self::Hold,
        }
    }
    pub fn cycled(self, back: bool) -> Self {
        match (self, back) {
            (Self::Hold, false) | (Self::Always, true) => Self::Toggle,
            (Self::Toggle, false) | (Self::Hold, true) => Self::Always,
            (Self::Always, false) | (Self::Toggle, true) => Self::Hold,
        }
    }
    /// `(toggle_sprint, auto_sprint)`.
    pub fn settings(self) -> (bool, bool) {
        match self {
            Self::Hold => (false, false),
            Self::Toggle => (true, false),
            Self::Always => (false, true),
        }
    }
    pub fn key(self) -> &'static str {
        match self {
            Self::Hold => "options.key.hold",
            Self::Toggle => "options.key.toggle",
            Self::Always => "obsidian.sprint.always",
        }
    }
}

/// The "Sprint" option pressed: the next mode, written to vanilla's `toggleSprint` and to
/// auto-sprint, and adopted at once.
pub fn cycle_sprint(s: &mut crate::settings::Settings, back: bool) {
    let mode = SprintMode::of(s.toggle_sprint, s.extras.touch.camara.auto_sprint).cycled(back);
    (s.toggle_sprint, s.extras.touch.camara.auto_sprint) = mode.settings();
    crate::touch_camera::sync(&s.extras.touch);
}

/// Whether the sprint key counts as held this tick: held for real, or auto-sprint while moving
/// forward. Whether the player may sprint stays the engine's (`sprint.rs`).
pub fn sprint_key(held: bool, forward: bool, auto_sprint: bool) -> bool {
    held || (auto_sprint && forward)
}

/// The menu: each camera option's text key (`options_ui.rs` asks through one line per match).
pub fn caption(opt: crate::settings::Opt) -> &'static str {
    use crate::settings::Opt::*;
    match opt {
        ObsFov => "obsidian.camera.fov",
        ObsFirstPersonFov => "obsidian.camera.first_fov",
        ObsThirdPersonFov => "obsidian.camera.third_fov",
        ObsFirstPersonBody => "obsidian.camera.first_person_body",
        ObsOverShoulder => "obsidian.camera.over_shoulder",
        ObsShoulderMode => "obsidian.camera.shoulder_mode",
        _ => "",
    }
}

/// A FOV slider's position: the degrees the view uses (synced or its own).
pub fn slider(opt: crate::settings::Opt, s: &crate::settings::Settings) -> f32 {
    let c = s.extras.touch.camara;
    match opt {
        crate::settings::Opt::ObsFirstPersonFov | crate::settings::Opt::ObsFov => {
            custom_fov_to_slider(c.view_fov(s.fov, c.first_person_fov).round() as u32)
        }
        crate::settings::Opt::ObsThirdPersonFov => {
            third_fov_to_slider(c.view_fov(s.fov, c.third_person_fov).round() as u32)
        }
        _ => 0.0,
    }
}

/// A FOV slider's steps: one degree.
pub fn steps(opt: crate::settings::Opt) -> u32 {
    match opt {
        crate::settings::Opt::ObsFirstPersonFov | crate::settings::Opt::ObsFov => 80,
        crate::settings::Opt::ObsThirdPersonFov => 90,
        _ => 0,
    }
}

/// An option's value: a text key to translate, or the degrees.
pub enum Value {
    Key(&'static str),
    Degrees(u32),
}

pub fn value(opt: crate::settings::Opt, s: &crate::settings::Settings) -> Value {
    use crate::settings::Opt::*;
    let c = s.extras.touch.camara;
    let on = |b: bool| Value::Key(if b { "options.on" } else { "options.off" });
    match opt {
        ObsFirstPersonFov | ObsFov => {
            Value::Degrees(c.view_fov(s.fov, c.first_person_fov).round() as u32)
        }
        ObsThirdPersonFov => Value::Degrees(c.view_fov(s.fov, c.third_person_fov).round() as u32),
        ObsShoulderMode => Value::Key(c.shoulder_mode.key()),
        ObsFirstPersonBody => on(c.first_person_body),
        ObsOverShoulder => on(c.over_shoulder),
        _ => Value::Key(""),
    }
}

/// A FOV slider moved: that view gets its own value and Sync turns off (the other view keeps
/// what it showed); first person also moves the general Field of View, as on the LG.
pub fn set_slider(opt: crate::settings::Opt, s: &mut crate::settings::Settings, v: f32) {
    let general = s.fov;
    let c = &mut s.extras.touch.camara;
    c.unlink_fov(general);
    if matches!(
        opt,
        crate::settings::Opt::ObsFirstPersonFov | crate::settings::Opt::ObsFov
    ) {
        c.first_person_fov = custom_fov_from_slider(v);
        s.fov = c.first_person_fov as f32;
    } else {
        c.third_person_fov = third_fov_from_slider(v);
    }
    crate::touch_camera::sync(&s.extras.touch);
}

/// A switch (or the shoulder mode) pressed.
pub fn cycle(opt: crate::settings::Opt, s: &mut crate::settings::Settings, back: bool) {
    use crate::settings::Opt::*;
    let c = &mut s.extras.touch.camara;
    match opt {
        ObsShoulderMode => c.shoulder_mode = c.shoulder_mode.cycled(back),
        ObsFirstPersonBody => c.first_person_body = !c.first_person_body,
        ObsOverShoulder => c.over_shoulder = !c.over_shoulder,
        _ => return,
    }
    crate::touch_camera::sync(&s.extras.touch);
}

/// What the game applies now (adopted with the touch camera's values, `touch_camera::sync`).
pub fn current() -> CamaraCarrera {
    crate::touch_camera::current().camara
}

thread_local! {
    static HEAD_HIDDEN: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
}

/// Whether the player's head and hat are hidden now (the first-person body, `mobs/anim.rs`).
pub fn head_hidden() -> bool {
    HEAD_HIDDEN.with(std::cell::Cell::get)
}

/// Runs `f` with the head and hat hidden (`hide`), then puts the flag back.
pub fn with_head_hidden<R>(hide: bool, f: impl FnOnce() -> R) -> R {
    let was = HEAD_HIDDEN.with(|c| c.replace(hide));
    let out = f();
    HEAD_HIDDEN.with(|c| c.set(was));
    out
}

/// The new camera's own state for the view placement (the fields the LG build added to
/// `Camera`): set by the game each frame, measured by [`align_new_camera`].
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct NewView {
    /// Blocks to the right of the eye (negative: left); 0 leaves the camera on the eye's line.
    pub over_shoulder: f32,
    /// How far the camera sits below its place after a landing (above it in a jump).
    pub dip: f32,
    /// Early collision: a wider probe brings the camera in before it touches a wall.
    pub predictive: bool,
    pub frame_seconds: f32,
    /// The distance it backed off last frame, eased back out when a wall clears.
    pub eased_zoom: Option<f32>,
    /// Measured: the room beside the eye to the right and left, and how much of its shoulder
    /// offset the camera reached (0 squeezed behind the player, 1 all of it).
    pub room: [f32; 2],
    pub shoulder_reached: f32,
}

impl Default for NewView {
    fn default() -> Self {
        Self {
            over_shoulder: 0.0,
            dip: 0.0,
            predictive: false,
            frame_seconds: 0.0,
            eased_zoom: None,
            room: [OVER_SHOULDER_OFFSET; 2],
            shoulder_reached: 1.0,
        }
    }
}

/// The new camera's placement (the LG's `align_with_entity` past the rotation): after vanilla
/// placed the view, the camera starts again from the eye, rises, follows a landing's dip, slides
/// to the shoulder (measuring the room on both sides), and backs off `full` blocks, each step
/// stopped at a wall by vanilla's eight rays; with early collision a box three times as wide
/// brings it in before it touches, and the zoom eases back out when a wall clears.
pub fn align_new_camera(
    view: &mut Camera,
    extra: &mut NewView,
    kind: CameraType,
    full: f32,
    mut clip: impl FnMut([f64; 3], [f64; 3]) -> Option<[f64; 3]>,
) {
    let shoulder = extra.over_shoulder != 0.0 && !kind.is_mirrored() && !kind.is_first_person();
    if !shoulder || !full.is_finite() {
        extra.eased_zoom = None;
        return;
    }
    view.position = view.eye;
    let clip = &mut clip;
    let lift = clear_distance_box(
        view.position,
        [0.0, 1.0, 0.0],
        OVER_SHOULDER_LIFT,
        0.1,
        0.0,
        clip,
    );
    view.position[1] += f64::from((lift - 0.1).max(0.0));
    if extra.dip != 0.0 {
        let sign = extra.dip.signum();
        let room = clear_distance_box(
            view.position,
            [0.0, -sign, 0.0],
            extra.dip.abs() + 0.1,
            0.1,
            0.0,
            clip,
        );
        let by = (room - 0.1).clamp(0.0, extra.dip.abs());
        view.position[1] -= f64::from(sign * by);
    }
    let right = view.left.map(|v| -v);
    extra.room = [
        clear_distance_box(view.position, right, OVER_SHOULDER_OFFSET, 0.1, 0.0, clip),
        clear_distance_box(
            view.position,
            view.left,
            OVER_SHOULDER_OFFSET,
            0.1,
            0.0,
            clip,
        ),
    ];
    let sign = extra.over_shoulder.signum();
    let toward = view.left.map(|v| -v * sign);
    let side = clear_distance_box(
        view.position,
        toward,
        extra.over_shoulder.abs(),
        0.1,
        0.0,
        clip,
    );
    let moved = (side - 0.1).max(0.0);
    // Only a wall counts: crossing the middle between shoulders is not a squeeze.
    extra.shoulder_reached = if side >= extra.over_shoulder.abs() {
        1.0
    } else {
        (moved / (extra.over_shoulder.abs() - 0.1).max(0.05)).min(1.0)
    };
    view.move_by(0.0, 0.0, moved * sign);
    let back = view.forwards.map(|v| -v);
    let mut zoom = clear_distance_box(view.position, back, full, 0.1, 0.0, clip);
    let near = if extra.predictive {
        clear_distance_box(view.position, back, full, 0.3, 0.6, clip).min(zoom)
    } else {
        zoom
    };
    let dt = extra.frame_seconds;
    let eased = extra.eased_zoom.map_or(zoom, |last| {
        if zoom < last {
            zoom
        } else if near < last {
            last + (near - last) * (1.0 - (-14.0 * dt).exp())
        } else {
            last + (near - last) * (1.0 - (-8.0 * dt).exp())
        }
    });
    extra.eased_zoom = Some(eased);
    zoom = eased;
    view.move_by(-zoom, 0.0, 0.0);
}

/// How far a box of half-size `half` about `at` moves along `dir` before one of its corners'
/// rays hits, ignoring hits nearer than `skip` (`Camera::clear_distance_box` on the LG).
fn clear_distance_box(
    at: [f64; 3],
    dir: [f32; 3],
    mut distance: f32,
    half: f32,
    skip: f32,
    clip: &mut impl FnMut([f64; 3], [f64; 3]) -> Option<[f64; 3]>,
) -> f32 {
    for i in 0..8 {
        let corner = [
            ((i & 1) * 2 - 1) as f32,
            ((i >> 1 & 1) * 2 - 1) as f32,
            ((i >> 2 & 1) * 2 - 1) as f32,
        ];
        let from: [f64; 3] = std::array::from_fn(|a| at[a] + f64::from(corner[a] * half));
        let to: [f64; 3] = std::array::from_fn(|a| from[a] + f64::from(dir[a] * distance));
        if let Some(hit) = clip(from, to) {
            let d = [hit[0] - at[0], hit[1] - at[1], hit[2] - at[2]];
            let dist_sq = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]) as f32;
            if dist_sq < distance * distance && dist_sq >= skip * skip {
                distance = dist_sq.sqrt();
            }
        }
    }
    distance
}

#[cfg(test)]
mod tests {
    use super::*;

    fn looking_south_from(eye: [f64; 3]) -> Camera {
        let mut view = Camera::default();
        view.set_rotation(0.0, 0.0);
        view.eye = eye;
        view.position = eye;
        view
    }

    #[test]
    fn saved_values_come_back() {
        let c = CamaraCarrera {
            first_person_body: !ANDROID,
            shoulder_mode: ShoulderMode::Button,
            first_person_fov: 95,
            third_person_fov: 100,
            auto_sprint: true,
            ..Default::default()
        };
        let mut out = String::new();
        c.serialize(&mut out);
        let mut back = CamaraCarrera::default();
        for line in out.lines() {
            let (k, v) = line.split_once(':').unwrap();
            assert!(back.parse_line(k, v), "{k}");
        }
        assert_eq!(back, c);
        assert!(!back.parse_line("obsidianTouchSens", "100"));
        let mut d = String::new();
        CamaraCarrera::default().serialize(&mut d);
        assert!(d.is_empty(), "the defaults write nothing");
    }

    #[test]
    fn beta_27s_shoulder_option_turns_the_new_camera_on() {
        let mut c = CamaraCarrera {
            over_shoulder: false,
            ..Default::default()
        };
        c.parse_line("obsidianShoulder", "2");
        assert!(c.over_shoulder);
    }

    #[test]
    fn sync_uses_the_general_fov_and_unlinking_keeps_what_the_views_showed() {
        let mut c = CamaraCarrera {
            fov_linked: true,
            first_person_fov: 0,
            third_person_fov: 0,
            ..Default::default()
        };
        assert_eq!(c.fov_option(75.0, true, false), 75);
        c.unlink_fov(75.0);
        assert!(!c.fov_linked);
        assert_eq!((c.first_person_fov, c.third_person_fov), (75, 75));
        c.third_person_fov = 120;
        c.over_shoulder = true;
        // The new camera spreads 30..120 over 30..60.
        assert_eq!(c.fov_option(75.0, false, true), 60);
        assert_eq!(c.fov_option(75.0, false, false), 120);
    }

    #[test]
    fn without_the_shoulder_both_views_share_the_first_person_fov() {
        let c = CamaraCarrera {
            fov_linked: false,
            first_person_fov: 90,
            third_person_fov: 50,
            over_shoulder: false,
            ..Default::default()
        };
        assert_eq!(c.fov_option(70.0, true, false), 90);
        assert_eq!(c.fov_option(70.0, false, false), 90);
        let c = CamaraCarrera {
            over_shoulder: true,
            ..c
        };
        assert_eq!(c.fov_option(70.0, false, false), 50);
    }

    #[test]
    fn the_new_camera_keeps_its_distance_within_two_and_three_and_a_half_blocks() {
        assert!(new_camera_distance(90) < new_camera_distance(70));
        assert!(new_camera_distance(70) < new_camera_distance(50));
        assert!((new_camera_distance(70) - NEW_CAMERA_DISTANCE).abs() < 1e-9);
        assert!(new_camera_distance(110) >= 2.0);
    }

    #[test]
    fn in_open_air_the_new_camera_rises_slides_and_backs_off() {
        let mut view = looking_south_from([0.0, 64.0, 0.0]);
        let mut extra = NewView {
            over_shoulder: OVER_SHOULDER_OFFSET,
            ..Default::default()
        };
        let right_x = -view.left[0];
        align_new_camera(
            &mut view,
            &mut extra,
            CameraType::ThirdPersonBack,
            2.6,
            |_, _| None,
        );
        let [x, y, z] = view.position;
        assert!((y - 64.15).abs() < 1e-4, "{y}");
        assert!((x - f64::from(right_x * 0.45)).abs() < 1e-4, "{x}");
        assert!((z + 2.6).abs() < 1e-4, "{z}");
        assert_eq!(extra.shoulder_reached, 1.0);
    }

    #[test]
    fn a_wall_beside_the_player_squeezes_the_shoulder() {
        let mut view = looking_south_from([0.0, 64.0, 0.0]);
        let right_x = -view.left[0];
        let mut extra = NewView {
            over_shoulder: OVER_SHOULDER_OFFSET,
            ..Default::default()
        };
        // A wall 0.25 blocks to the right of the eye.
        let wall = right_x as f64 * 0.25;
        let mut clip = |from: [f64; 3], to: [f64; 3]| {
            let crosses = (from[0] - wall) * (to[0] - wall) < 0.0;
            crosses.then(|| {
                let t = (wall - from[0]) / (to[0] - from[0]);
                [
                    wall,
                    from[1] + (to[1] - from[1]) * t,
                    from[2] + (to[2] - from[2]) * t,
                ]
            })
        };
        align_new_camera(
            &mut view,
            &mut extra,
            CameraType::ThirdPersonBack,
            2.6,
            &mut clip,
        );
        assert!(extra.shoulder_reached < 1.0, "{}", extra.shoulder_reached);
        assert!(
            (view.position[0] * f64::from(right_x)) < 0.25,
            "never through the wall"
        );
    }

    #[test]
    fn the_front_view_and_first_person_stay_vanillas() {
        let mut view = looking_south_from([0.0, 64.0, 0.0]);
        view.position = [1.0, 2.0, 3.0];
        let mut extra = NewView {
            over_shoulder: OVER_SHOULDER_OFFSET,
            ..Default::default()
        };
        align_new_camera(
            &mut view,
            &mut extra,
            CameraType::ThirdPersonFront,
            2.6,
            |_, _| None,
        );
        assert_eq!(view.position, [1.0, 2.0, 3.0]);
    }

    #[test]
    fn sprint_goes_hold_toggle_always_and_back() {
        let mut mode = SprintMode::of(false, false);
        let mut seen = Vec::new();
        for _ in 0..3 {
            seen.push(mode);
            let (toggle, auto) = mode.cycled(false).settings();
            mode = SprintMode::of(toggle, auto);
        }
        assert_eq!(
            seen,
            [SprintMode::Hold, SprintMode::Toggle, SprintMode::Always]
        );
        assert_eq!(mode, SprintMode::Hold);
        assert_eq!(SprintMode::Always.settings(), (false, true));
        assert_eq!(SprintMode::of(true, true), SprintMode::Always);
    }

    #[test]
    fn auto_sprint_needs_forward() {
        assert!(sprint_key(false, true, true));
        assert!(!sprint_key(false, false, true));
        assert!(sprint_key(true, false, false));
    }
}

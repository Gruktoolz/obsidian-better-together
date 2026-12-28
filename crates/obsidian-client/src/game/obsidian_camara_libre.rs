//! Obsidian (module `camara-carrera`): Obsidian Reborn's free third-person camera, ported from
//! `game/free_camera.rs` of the LG build (0.4.0-alpha.45, commit `a33c415d46`, MIT): with "Over
//! the Shoulder" on and the camera behind the player, looking turns the camera around the player
//! instead of the player, movement follows the camera's heading, and the body turns toward where
//! it walks or what it acts on at a limited rate. Hitting, using or shooting turns the player to
//! the crosshair's point (traced from the camera) for a moment, so arrows, hits and placement go
//! where the crosshair is and nothing is reached behind the body. The head follows the crosshair
//! on a spring within a 60° neck, the torso taking a share.
//!
//! The settings are `obsidian_client::obsidian_camara` (the menu), the view placement is
//! `obsidian_camara::align_new_camera`. Hooks (one line each, `obsidian:hook camara-carrera`):
//! `perspective.rs` (`turn_player`, `camera_view`, `tick_player_model`), `game.rs` (`aim`),
//! `remote.rs` (the tick's keys), `fov.rs` and `window_handler.rs` (once a frame).
use super::{Game, perspective::CameraType};
use obsidian_client::obsidian_camara::{self as cfg, NewView};
use obsidian_client::sprint::Keys;
use std::time::{Duration, Instant};

/// How long after a press the body keeps facing the crosshair.
const ACT_HOLD: Duration = Duration::from_millis(600);
const PITCH_LIMIT: f32 = 80.0;
/// How far the head turns from the body, at most (the launcher's model's neck).
const NECK_LIMIT: f32 = 60.0;
/// The torso's share of the head's turn.
const TORSO_SHARE: f32 = 0.3;

#[derive(Default)]
pub(super) struct FreeCamera {
    pub(super) on: bool,
    pub(super) yaw: f32,
    pub(super) pitch: f32,
    acted_at: Option<Instant>,
    last_frame: Option<Instant>,
    dt: f32,
    /// The shoulder the camera sits over: 1 right (player left of centre), -1 left, eased.
    side: f32,
    /// The Button mode's chosen side.
    button_left: bool,
    side_speed: f32,
    /// The stick's leftward lean, smoothed, and the lean the dynamic shoulder remembers.
    lean: f32,
    lean_held: f32,
    /// The dynamic shoulder's choice: over the left shoulder until the stick lets it go.
    dynamic_left: bool,
    /// The camera's distance and shoulder as a fraction of the usual, on a spring.
    framing: f32,
    framing_speed: f32,
    /// The height the camera follows the eye at, on a spring that gives a little.
    follow: Option<(f64, f64)>,
    dip: f32,
    body_yaw_speed: f32,
    body_pitch_speed: f32,
    /// The model's yaw and pitch: they turn toward the player's real look at a limited rate.
    body_yaw: f32,
    body_pitch: f32,
    /// The head's turn from the facing toward the crosshair, its pitch, and the torso's share.
    head_turn: f32,
    head_turn_speed: f32,
    head_pitch: f32,
    head_pitch_speed: f32,
    torso_turn: f32,
    torso_turn_speed: f32,
    /// The crosshair is behind the player: the head faces front instead of twisting.
    looking_back: bool,
    /// This tick's movement input as pressed, before it turns toward the camera.
    raw_input: [f32; 2],
    /// The view placement's own state (`obsidian_camara::NewView`).
    pub(super) view: NewView,
}

/// What the third-person model shows: the facing, the head's absolute yaw and pitch, and how
/// far the torso turns toward the head.
pub(super) struct ModelLook {
    pub facing: f32,
    pub head_yaw: f32,
    pub head_pitch: f32,
    pub torso: f32,
}

impl FreeCamera {
    /// The stick's sideways push this frame: smoothed, remembered, and (`dynamic`) the side
    /// the dynamic shoulder picks.
    fn read_stick(&mut self, push: f32, dt: f32, dynamic: bool) {
        let c = self;
        c.lean += (push - c.lean) * (1.0 - (-16.0 * dt).exp());
        c.lean_held = if c.lean > c.lean_held { c.lean } else { (c.lean_held - 0.6 * dt).max(c.lean) };
        if dynamic {
            if c.lean < -0.25 {
                c.lean_held = c.lean;
                c.dynamic_left = false;
            } else if c.lean_held > 0.35 {
                c.dynamic_left = true;
            } else if c.lean_held < 0.1 {
                c.dynamic_left = false;
            }
        }
    }
    /// The camera's sideways offset, in units of the shoulder offset.
    pub(super) fn shoulder(&self) -> f32 {
        if self.on {
            // Closer while acting, but further over the shoulder: the crosshair stays clear.
            self.side * (1.0 + 0.6 * (1.0 - self.framing).max(0.0))
        } else {
            1.0
        }
    }
    /// How far the camera sits below its place after a landing.
    pub(super) fn dip(&self) -> f32 {
        if self.on { self.dip } else { 0.0 }
    }
    /// Follow the eye's height this frame; the camera's offset below it comes out in `dip`.
    pub(super) fn follow_height(&mut self, eye_y: f64) {
        let dt = f64::from(self.dt);
        let (mut y, mut v) = match self.follow {
            Some(f) if self.on && (f.0 - eye_y).abs() < 4.0 => f,
            _ => (eye_y, 0.0),
        };
        let (w, zeta) = if eye_y > y { (30.0, 1.0) } else { (18.0, 0.85) };
        let steps = (dt / 0.008).ceil().max(1.0);
        let h = dt / steps;
        for _ in 0..steps as u32 {
            v += (w * w * (eye_y - y) - 2.0 * zeta * w * v) * h;
            y += v * h;
        }
        self.follow = Some((y, v));
        let raw = (eye_y - y) as f32;
        self.dip = 0.25 * (raw / 0.25).tanh();
    }
    /// The camera's distance as a fraction of the usual.
    pub(super) fn framing(&self) -> f32 {
        if self.on { self.framing } else { 1.0 }
    }
    /// What the player's model shows while the free camera runs.
    pub(super) fn model_look(&self) -> Option<ModelLook> {
        self.on.then_some(ModelLook {
            facing: self.body_yaw,
            head_yaw: self.body_yaw + self.head_turn,
            head_pitch: self.head_pitch,
            torso: self.torso_turn,
        })
    }
}

/// `[left, forward]` given against a camera heading, expressed against the body's heading.
pub(super) fn relative_to_body(input: [f32; 2], camera_yaw: f32, body_yaw: f32) -> [f32; 2] {
    let d = (camera_yaw - body_yaw).to_radians();
    let (s, c) = d.sin_cos();
    [input[0] * c - input[1] * s, input[1] * c + input[0] * s]
}

/// The heading `[left, forward]` input walks toward when given against `camera_yaw`.
pub(super) fn walk_heading(input: [f32; 2], camera_yaw: f32) -> f32 {
    let c = camera_yaw.to_radians();
    let (s, k) = c.sin_cos();
    let x = input[0] * k - input[1] * s;
    let z = input[0] * s + input[1] * k;
    (-x).atan2(z).to_degrees()
}

/// A critically damped spring at angular frequency `w`, one frame of `dt` seconds.
fn spring(x: &mut f32, v: &mut f32, target: f32, w: f32, dt: f32) {
    let steps = (dt / 0.008).ceil().max(1.0);
    let h = dt / steps;
    for _ in 0..steps as u32 {
        *v += (w * w * (target - *x) - 2.0 * w * *v) * h;
        *x += *v * h;
    }
}

/// Moves `x` to `target` with acceleration `accel` up to `top` units a second, braking so it
/// arrives without overshoot; a new target mid-way keeps the speed it has.
fn seek(x: &mut f32, v: &mut f32, target: f32, accel: f32, top: f32, dt: f32) {
    let steps = (dt / 0.004).ceil().max(1.0);
    let h = dt / steps;
    for _ in 0..steps as u32 {
        let d = target - *x;
        if d.abs() < 1.0e-4 && v.abs() < 0.05 {
            *x = target;
            *v = 0.0;
            return;
        }
        let want = d.signum() * (2.0 * accel * d.abs()).sqrt().min(top);
        *v += (want - *v).clamp(-accel * h, accel * h);
        let before = d;
        *x += *v * h;
        if (target - *x) * before < 0.0 {
            *x = target;
            *v = 0.0;
            return;
        }
    }
}

/// The short way from `from` to `to`, in degrees.
pub(super) fn angle_diff(from: f32, to: f32) -> f32 {
    (to - from + 540.0).rem_euclid(360.0) - 180.0
}

impl Game<'_> {
    /// The new camera behind the player is in use: over the shoulder, crosshair aim.
    pub(super) fn obs_new_camera(&self) -> bool {
        cfg::current().over_shoulder && self.camera_type == CameraType::ThirdPersonBack
    }

    /// The Field of View the camera uses now (the LG's `fov_option`).
    pub(super) fn obs_fov_option(&self) -> i32 {
        cfg::current().fov_option(self.settings.fov, self.camera_type.first_person(), self.obs_new_camera())
    }

    /// `turn_player`'s first step: while the free camera runs, a look turn (touch, mouse, pad,
    /// gyroscope) turns the camera at once, not the player (true: handled). Otherwise the player
    /// turns as always.
    pub(super) fn obs_libre_turn(&mut self, dx: f64, dy: f64) -> bool {
        let c = &mut self.obs.camara;
        if c.on {
            c.yaw += (dx * 0.15) as f32;
            c.pitch = (c.pitch + (dy * 0.15) as f32).clamp(-PITCH_LIMIT, PITCH_LIMIT);
            return true;
        }
        false
    }

    /// The shoulder-swap touch button is in use (shoulder mode Button).
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    pub(super) fn obs_shoulder_button_shown(&self) -> bool {
        self.obs_new_camera() && cfg::current().shoulder_mode == cfg::ShoulderMode::Button
    }
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    pub(super) fn obs_swap_shoulder(&mut self) {
        self.obs.camara.button_left = !self.obs.camara.button_left;
    }

    /// While the free camera runs and the body has not yet turned within 50 degrees of the
    /// crosshair, the look it really has: nothing is reached behind or beside the player.
    fn obs_body_look(&self) -> Option<(f32, f32)> {
        if !self.obs.camara.on {
            return None;
        }
        let (yaw, _) = self.obs_aim_angles(self.eye_position()?);
        let c = &self.obs.camara;
        let off = angle_diff(c.body_yaw, yaw).abs();
        (off > 50.0).then_some((c.body_yaw, c.body_pitch))
    }

    /// Attacking, using, or within `ACT_HOLD` of a press.
    pub(super) fn obs_libre_acting(&self) -> bool {
        self.left || self.right || self.using.is_some() || self.obs.camara.acted_at.is_some_and(|t| t.elapsed() < ACT_HOLD)
    }

    /// The point the crosshair marks while the new camera is on: the nearest block or mob on the
    /// camera ray, starting where the ray passes the player (what lies between the camera and the
    /// player is never the target). Actions still start at the eye.
    fn obs_aim_point(&self) -> Option<[f64; 3]> {
        if !self.obs_new_camera() {
            return None;
        }
        let f = self.view.forwards.map(f64::from);
        let len = (f[0] * f[0] + f[1] * f[1] + f[2] * f[2]).sqrt();
        if len < 1e-9 {
            return None;
        }
        let dir = f.map(|v| v / len);
        let mut cam = self.view.position;
        if let Some(eye) = self.eye_position() {
            let along = (0..3).map(|i| (eye[i] - cam[i]) * dir[i]).sum::<f64>().max(0.0);
            cam = [0, 1, 2].map(|i| cam[i] + dir[i] * along);
        }
        const FAR: f64 = 128.0;
        let block = self.clip_ray(cam, dir, FAR).map(|hit| {
            let d = [0, 1, 2].map(|i| hit.point[i] - cam[i]);
            (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt()
        });
        let mobs = self
            .mobs
            .iter()
            .filter(|m| m.alive() && Some(m.id) != self.riding)
            .filter_map(|m| super::ray_box(cam, dir, FAR, m.bounds()));
        let distance = camera_aim_distance(block, mobs, FAR);
        Some([0, 1, 2].map(|i| cam[i] + dir[i] * distance))
    }

    /// The angles from `origin` to the crosshair's point (the player's own look without one).
    pub(super) fn obs_aim_angles(&self, origin: [f64; 3]) -> (f32, f32) {
        let Some(target) = self.obs_aim_point() else {
            return (self.yaw, self.pitch);
        };
        let d = [0, 1, 2].map(|i| target[i] - origin[i]);
        let len = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt();
        if len < 1e-9 {
            return (self.yaw, self.pitch);
        }
        let yaw = (-d[0]).atan2(d[2]).to_degrees() as f32;
        let pitch = (-d[1] / len).asin().to_degrees() as f32;
        (yaw, pitch)
    }

    /// `aim`'s direction with the new camera (the LG's `interaction_direction`): the body's look
    /// while it has not turned to the crosshair, else from the eye to the crosshair's point, so
    /// the eye ray and the crosshair meet on the same block or entity. `None`: the usual look.
    pub(super) fn obs_aim_dir(&self) -> Option<[f64; 3]> {
        if let Some((yaw, pitch)) = self.obs_body_look() {
            return Some(super::view_vector(yaw, pitch));
        }
        let (target, eye) = (self.obs_aim_point()?, self.eye_position()?);
        let d = [0, 1, 2].map(|i| target[i] - eye[i]);
        let len = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt();
        (len > 1e-9).then(|| d.map(|v| v / len))
    }

    /// The tick's movement keys (`remote.rs`): noted as pressed, then, with the free camera, the
    /// direction is the camera's, given to the physics against the body's heading.
    pub(super) fn obs_libre_keys(&mut self, keys: Keys) -> Keys {
        self.obs.camara.raw_input = keys.direction();
        if !self.obs.camara.on {
            return keys;
        }
        let input = keys.direction();
        if input[0] == 0.0 && input[1] == 0.0 {
            return keys;
        }
        let moved = relative_to_body(input, self.obs.camara.yaw, self.yaw);
        Keys { forward: false, backward: false, left: false, right: false, analog: None, ..keys }.with_stick(Some(moved))
    }

    /// The camera's shoulder and framing, each on a critically damped spring.
    fn obs_tick_shoulder(&mut self, input: [f32; 2], dt: f32) {
        let acting = self.obs_libre_acting();
        // Drawing a bow, crossbow or trident: the camera commits to a shoulder, never the middle.
        let drawing = self.using.is_some();
        let sprinting = self.player.as_ref().is_some_and(|p| p.sprinting);
        let mode = cfg::current().shoulder_mode;
        let c = &mut self.obs.camara;
        let push = if input[0].abs() > input[1].abs() * 0.7 { input[0] } else { 0.0 };
        c.read_stick(push, dt, mode == cfg::ShoulderMode::Dynamic);
        let target = match mode {
            cfg::ShoulderMode::Dynamic => {
                if c.dynamic_left {
                    -1.0
                } else {
                    1.0
                }
            }
            cfg::ShoulderMode::Button if c.button_left => -1.0,
            _ => 1.0,
        };
        let target = if drawing { if c.side < 0.0 { -1.0 } else { 1.0 } } else { target };
        let (accel, top) = if drawing { (110.0, 14.0) } else { (90.0, 12.0) };
        seek(&mut c.side, &mut c.side_speed, target, accel, top, dt);
        let framing = if drawing {
            0.8
        } else if acting {
            0.85
        } else if sprinting {
            1.08
        } else {
            1.0
        };
        spring(&mut c.framing, &mut c.framing_speed, framing, 7.0, dt);
    }

    /// Once a frame (`window_handler.rs`): start or stop the free camera, and turn the body
    /// toward where it walks or, while acting, toward the crosshair's point.
    pub(super) fn obs_libre_frame(&mut self) {
        let now = Instant::now();
        let dt = self.obs.camara.last_frame.replace(now).map_or(0.0, |t| now.duration_since(t).as_secs_f32().min(0.1));
        self.obs.camara.dt = dt;
        // A press (attack or use) holds the facing for a moment after it lets go.
        if self.left || self.right {
            self.obs.camara.acted_at = Some(now);
        }
        let want = self.obs_new_camera() && self.player.is_some() && self.riding.is_none() && self.sleeping.is_none();
        if want != self.obs.camara.on {
            let c = &mut self.obs.camara;
            if want {
                c.yaw = self.yaw;
                c.pitch = self.pitch.clamp(-PITCH_LIMIT, PITCH_LIMIT);
                c.body_yaw = self.yaw;
                c.side = 1.0;
                c.side_speed = 0.0;
                c.framing = 1.0;
                c.framing_speed = 0.0;
                c.body_pitch = self.pitch;
            } else {
                // Leaving it, the player looks where the camera looked.
                self.yaw = c.yaw;
                self.pitch = c.pitch;
            }
            c.on = want;
        }
        if !want {
            return;
        }
        let acting = self.obs_libre_acting();
        let input = self.obs.camara.raw_input;
        self.obs_tick_shoulder(input, dt);
        if acting && let Some(eye) = self.eye_position() {
            // Acting, the player's real look is the line from its eye to the crosshair's point,
            // at once: arrows, hits and placement go there (and the server hears that look).
            (self.yaw, self.pitch) = self.obs_aim_angles(eye);
        } else if input[0].hypot(input[1]) > 0.05 {
            let heading = walk_heading(input, self.obs.camara.yaw);
            let ease = 1.0 - (-10.0 * dt).exp();
            self.yaw += angle_diff(self.yaw, heading) * ease;
            self.pitch += -self.pitch * (1.0 - (-4.0 * dt).exp());
        }
        let w = if acting { 24.0 } else { 18.0 };
        let (yaw, pitch) = (self.yaw, self.pitch);
        let aim = self.eye_position().map(|eye| self.obs_aim_angles(eye)).unwrap_or((self.obs.camara.yaw, self.obs.camara.pitch));
        let c = &mut self.obs.camara;
        let mut yaw_off = -angle_diff(c.body_yaw, yaw);
        spring(&mut yaw_off, &mut c.body_yaw_speed, 0.0, w, dt);
        c.body_yaw = yaw + yaw_off;
        spring(&mut c.body_pitch, &mut c.body_pitch_speed, pitch, w, dt);
        c.body_pitch = c.body_pitch.clamp(-90.0, 90.0);
        // The head follows the crosshair within the neck's reach, the torso a little of the way;
        // with the crosshair behind, the head faces front. Hysteresis keeps it from flicking.
        let turn = angle_diff(c.body_yaw, aim.0);
        c.looking_back = if c.looking_back { turn.abs() > 100.0 } else { turn.abs() > 120.0 };
        let (want_turn, want_pitch) =
            if c.looking_back { (0.0, 0.0) } else { (turn.clamp(-NECK_LIMIT, NECK_LIMIT), aim.1.clamp(-50.0, 45.0)) };
        spring(&mut c.head_turn, &mut c.head_turn_speed, want_turn, 12.0, dt);
        spring(&mut c.head_pitch, &mut c.head_pitch_speed, want_pitch, 10.0, dt);
        spring(&mut c.torso_turn, &mut c.torso_turn_speed, want_turn * TORSO_SHARE, 8.0, dt);
    }

    /// `camera_view`'s player as the camera sees it: the free camera's look, the follow weight
    /// along the ground, and the new camera's distance for its field of view and framing.
    pub(super) fn obs_libre_entity(&mut self, entity: &mut obsidian_client::camera::CameraEntity, _partial: f32) {
        let new = self.obs_new_camera();
        let c = &mut self.obs.camara;
        if c.on {
            entity.x_rot = c.pitch;
            entity.y_rot = c.yaw;
            entity.x_rot_o = c.pitch;
            entity.y_rot_o = c.yaw;
        }
        if new && let Some(living) = entity.living.as_mut() {
            let framing = f64::from(self.obs.camara.framing());
            living.camera_distance = living.camera_distance / 4.0 * cfg::new_camera_distance(self.obs_fov_option()) * framing;
        }
    }

    /// `camera_view`, before the rays: the new camera's view state for this frame.
    pub(super) fn obs_libre_view(&mut self, partial: f32) -> NewView {
        let new = self.obs_new_camera();
        let eye_y = self.player.as_ref().map(|p| {
            self.previous_position.y + (p.position.y - self.previous_position.y) * f64::from(partial) + f64::from(p.dimensions.eye_height)
        });
        let c = &mut self.obs.camara;
        if let Some(eye_y) = eye_y {
            c.follow_height(eye_y);
        }
        let mut view = c.view;
        view.frame_seconds = c.dt;
        view.dip = c.dip();
        view.over_shoulder = if new { cfg::OVER_SHOULDER_OFFSET * c.shoulder() } else { 0.0 };
        view
    }

    /// `tick_player_model`: whether the body turns to the crosshair as in a swing, and the model's
    /// facing, pitch, head yaw and torso share (the player's own look without the free camera).
    pub(super) fn obs_libre_acting_model(&self) -> bool {
        self.obs.camara.on && self.obs_libre_acting()
    }
    pub(super) fn obs_libre_model_look(&self) -> (f32, f32, f32, f32) {
        self.obs.camara.model_look().map_or((self.yaw, self.pitch, self.yaw, 0.0), |l| (l.facing, l.head_pitch, l.head_yaw, l.torso))
    }
}

/// The nearest point on the camera ray: blocks win ties.
fn camera_aim_distance(block: Option<f64>, entities: impl IntoIterator<Item = f64>, far: f64) -> f64 {
    entities.into_iter().filter(|d| d.is_finite() && *d >= 0.0 && *d < far).fold(block.unwrap_or(far), f64::min)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn near(a: f32, b: f32) -> bool {
        angle_diff(a, b).abs() < 1e-3
    }

    #[test]
    fn back_on_the_stick_walks_toward_the_camera() {
        assert!(near(walk_heading([0.0, -1.0], 0.0), 180.0));
        assert!(near(walk_heading([0.0, 1.0], 90.0), 90.0));
        assert!(near(walk_heading([1.0, 0.0], 0.0), -90.0));
    }

    #[test]
    fn the_input_is_rotated_into_the_bodys_frame() {
        let same = relative_to_body([0.3, 0.8], 45.0, 45.0);
        assert!((same[0] - 0.3).abs() < 1e-5 && (same[1] - 0.8).abs() < 1e-5);
        let heading = walk_heading([0.0, -1.0], 0.0);
        let body = relative_to_body([0.0, -1.0], 0.0, heading);
        assert!(body[0].abs() < 1e-5 && (body[1] - 1.0).abs() < 1e-5);
    }

    #[test]
    fn a_shoulder_swap_is_fastest_behind_the_player_and_lands_without_overshoot() {
        let (mut x, mut v) = (1.0f32, 0.0f32);
        let mut t = 0.0;
        let mut speed_at_middle = 0.0;
        while x > -1.0 && t < 1.0 {
            seek(&mut x, &mut v, -1.0, 90.0, 12.0, 1.0 / 120.0);
            if x.abs() < 0.15 {
                speed_at_middle = v.abs();
            }
            assert!(x >= -1.0);
            t += 1.0 / 120.0;
        }
        assert!(t < 0.4, "the swap took {t} s");
        assert!(speed_at_middle > 10.0, "it slowed behind the player: {speed_at_middle}");
    }

    #[test]
    fn the_dynamic_shoulder_comes_back_as_fast_as_it_leaves() {
        let mut c = FreeCamera::default();
        let frame = |c: &mut FreeCamera, push: f32| c.read_stick(push, 1.0 / 60.0, true);
        let frames_to = |c: &mut FreeCamera, push: f32, left: bool| {
            (1..60).find(|_| {
                frame(c, push);
                c.dynamic_left == left
            })
        };
        let leave = frames_to(&mut c, 1.0, true).expect("left");
        let back = frames_to(&mut c, -1.0, false).expect("right");
        assert!(leave <= 3 && back <= 3, "left in {leave} frames, back in {back}");
    }

    #[test]
    fn the_crosshair_takes_the_nearest_thing_and_blocks_win_ties() {
        assert_eq!(camera_aim_distance(Some(5.0), [7.0, 3.0], 128.0), 3.0);
        assert_eq!(camera_aim_distance(Some(5.0), [5.0], 128.0), 5.0);
        assert_eq!(camera_aim_distance(None, [], 128.0), 128.0);
    }

    #[test]
    fn angles_take_the_short_way() {
        assert!(near(angle_diff(170.0, -170.0), 20.0));
        assert!(near(angle_diff(0.0, 270.0), -90.0));
    }
}

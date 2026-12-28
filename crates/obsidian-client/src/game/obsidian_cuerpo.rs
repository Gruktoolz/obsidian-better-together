//! Obsidian (module `camara-carrera`): the body in first person, ported from the LG build
//! (`game/perspective.rs`, 0.4.0-alpha.45, commit `a33c415d46`, MIT).
//!
//! In first person the player's body draws without its head and hat, set back from the camera
//! (0.2 blocks; 0.75 back and 0.2 down while swimming) and breathing. It draws in the hand's
//! pass (`hand_geometry`), so it sits in the view like the hand does. Items that the vanilla
//! hands show better (food or a potion in use, a map, a crossbow) keep the vanilla hands. A
//! shader pack's shadow keeps the head. Over the shoulder, the body fades as the camera comes
//! close to it.
//!
//! The hooks (one line each, `obsidian:hook camara-carrera`): `perspective.rs` (`own_body_in_view`,
//! the renamed `player_model_geometry_at`), `frame_geometry.rs` (`hand_geometry`), `mobs/anim.rs`
//! (the head and hat), and `obsidian_mods.rs` (this module).
use super::Game;
use obsidian_client::mesher::Vertex;
use obsidian_client::obsidian_camara as cfg;
use obsidian_client::pose::Pose;

/// How far back the body sits from the camera, in blocks.
const BODY_BACK: f64 = 0.2;
/// While swimming the body lies along the view: further back and a little down.
const SWIM_BACK: f64 = 0.75;
const SWIM_DOWN: f64 = 0.2;

impl Game<'_> {
    /// The first-person body is drawn now: the setting is on, the camera is in first person, the
    /// player is not asleep, in a pose the body fits, and no vanilla hands are needed.
    pub(super) fn first_person_body(&self) -> bool {
        cfg::current().first_person_body
            && self.camera_type.first_person()
            && self.sleeping.is_none()
            && !self.obs_needs_vanilla_hands()
            && self.player.as_ref().is_some_and(|p| {
                matches!(p.pose, Pose::Standing | Pose::Crouching | Pose::Swimming)
            })
    }

    /// What only the vanilla first-person hands show well: an item in use (a drawn bow, food, a
    /// potion, a raised shield), a map to read, a crossbow in the main or the off hand.
    fn obs_needs_vanilla_hands(&self) -> bool {
        const HELD: [&str; 3] = ["minecraft:filled_map", "minecraft:map", "minecraft:crossbow"];
        self.using.is_some()
            || [self.inventory[self.selected].as_ref(), self.offhand.as_ref()]
                .into_iter()
                .flatten()
                .any(|s| HELD.contains(&&*s.item))
    }

    /// The player's own model: in first person it goes to the hand's pass (without the head,
    /// set back from the camera), otherwise it draws as before and fades when the over-the-shoulder
    /// camera comes close to it.
    pub(super) fn player_model_geometry(
        &self,
        camera: glam::DVec3,
        alpha: f64,
        out: &mut Vec<Vertex>,
    ) {
        if !self.first_person_body() {
            let start = out.len();
            self.player_model_geometry_at(camera, alpha, out);
            self.obs_fade_close_player(&mut out[start..]);
            return;
        }
        let back = self.obs_body_back(alpha);
        let mut body = Vec::new();
        cfg::with_head_hidden(true, || {
            self.player_model_geometry_at(camera - back, alpha, &mut body);
        });
        *self.obs.cuerpo.borrow_mut() = body;
    }

    /// The body's place behind the camera: along the view's opposite, with the breath.
    fn obs_body_back(&self, alpha: f64) -> glam::DVec3 {
        let yaw = f64::from(self.view.y_rot).to_radians();
        let swimming = self
            .player
            .as_ref()
            .is_some_and(|p| p.pose == Pose::Swimming);
        let (away, down) = if swimming {
            (SWIM_BACK, SWIM_DOWN)
        } else {
            (BODY_BACK, 0.0)
        };
        // A slow breath: the body rises and falls by under a centimetre.
        let age = self.player_model.as_ref().map_or(0.0, |m| f64::from(m.age));
        let breath = ((age + alpha) * 0.1).sin() * 0.008;
        glam::DVec3::new(yaw.sin(), 0.0, -yaw.cos()) * away
            + glam::DVec3::new(0.0, breath - down, 0.0)
    }

    /// The first-person body as the hand's picture (empty until a frame has drawn it).
    pub(super) fn obs_body_hand(&self) -> Vec<Vertex> {
        self.obs.cuerpo.borrow().clone()
    }

    /// Obsidian's camera close to the body (over the shoulder): the body fades as the camera comes
    /// within reach, so the view stays clear.
    fn obs_fade_close_player(&self, vertices: &mut [Vertex]) {
        if !self.obs_new_camera() {
            return;
        }
        let Some(eye) = self.eye_position() else {
            return;
        };
        let d = (0..3)
            .map(|i| (self.view.position[i] - eye[i]).powi(2))
            .sum::<f64>()
            .sqrt();
        let opacity = f64::from((((d - 0.5) / 1.0) as f32).clamp(0.25, 1.0));
        if opacity >= 1.0 {
            return;
        }
        for v in vertices {
            let a = ((v.color >> 24) as f64 * opacity) as u32;
            v.color = (v.color & 0x00FF_FFFF) | (a << 24);
            // The body keeps its own layer (skin, light tier) and is drawn as a translucent entity body, like the
            // allay's. The item overlay it had samples the item sheet: the body came out flat white, drawn over
            // the mobs behind it and through the pack's heavy item pass.
            v.layer |= obsidian_client::gfx::OIT_ENTITY;
        }
    }
}

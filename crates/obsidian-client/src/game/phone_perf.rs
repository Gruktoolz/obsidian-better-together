//! Obsidian's automatic quality (docs/obsidian-layer.md): while the frame rate stays under its
//! target the world drops one step of resolution or distance, and climbs back when there is
//! room. The player's own settings are the ceiling. Stability over peaks: a step up waits ten
//! good seconds, and a drop right after a raise holds that step off for a while.
use super::{Game, Screen};
use obsidian_client::phone::{CHASE_FLOOR, GOALS, STEPS, switches};
use std::sync::atomic::Ordering::Relaxed;
use std::time::{Duration, Instant};

const MIN_DISTANCE: i32 = 4;

pub(super) struct PhonePerf {
    last: Option<f32>,
    changed_at: Instant,
    good_seconds: u32,
    raised_at: Option<Instant>,
    hold_raise_until: Option<Instant>,
    /// Index into `GOALS`: the frame rate being held. Starts at the first (30).
    goal: usize,
    easy_seconds: u32,
    hold_goal_until: Option<Instant>,
    goal_failures: u32,
    /// The screen size last asked of the launcher (`None`: not yet): re-asked when the settings change.
    #[cfg(target_os = "android")]
    buffer_asked: Option<Option<(u32, u32)>>,
}

impl Default for PhonePerf {
    fn default() -> Self {
        Self {
            last: None,
            changed_at: Instant::now(),
            good_seconds: 0,
            raised_at: None,
            hold_raise_until: None,
            goal: saved_goal(),
            easy_seconds: 0,
            hold_goal_until: None,
            goal_failures: 0,
            #[cfg(target_os = "android")]
            buffer_asked: None,
        }
    }
}

/// The goal the last session settled on (its index in `GOALS`), kept in the game folder: a
/// device that held 90 FPS starts there instead of climbing from 30 each time.
fn saved_goal() -> usize {
    std::fs::read_to_string(obsidian_client::logging::game_home().join("auto-goal"))
        .ok()
        .and_then(|t| t.trim().parse::<usize>().ok())
        .map_or(0, |g| g.min(GOALS.len() - 1))
}
fn save_goal(goal: usize) {
    let _ = std::fs::write(obsidian_client::logging::game_home().join("auto-goal"), goal.to_string());
}

fn step(level: u32) -> (f32, i32) {
    STEPS[(level as usize).min(STEPS.len() - 1)]
}

impl Game<'_> {
    fn auto_level(&self) -> u32 {
        if switches::AUTO_QUALITY.load(Relaxed) {
            switches::AUTO_LEVEL.load(Relaxed).min(STEPS.len() as u32 - 1)
        } else {
            0
        }
    }
    /// The frame rate to hold: the player's limit, no higher than the display shows.
    fn auto_target_fps(&self) -> f32 {
        let refresh = self
            .window
            .as_ref()
            .and_then(|w| w.current_monitor())
            .and_then(|m| m.refresh_rate_millihertz())
            .map(|r| r.div_ceil(1000));
        let limit = if self.settings.max_fps >= 260 {
            refresh.unwrap_or(60)
        } else {
            refresh.map_or(self.settings.max_fps, |r| self.settings.max_fps.min(r))
        };
        limit.clamp(10, 240) as f32
    }
    /// Once a second, with the new frame rate.
    /// The screen resolution the settings name, applied the first time and whenever it changes: the
    /// window reports that size (winit's override), the renderer's swapchain is made that size and
    /// Android stretches it to the screen, with the touches scaled to it: picking another acts at once.
    fn sync_screen_buffer(&mut self) {
        #[cfg(target_os = "android")]
        {
            let g = &self.settings.obsidian;
            let wanted = obsidian_client::phone::buffer_size(g.buffer_aspect, g.buffer_resolution);
            if self.obs.phone_perf.buffer_asked != Some(wanted) {
                self.obs.phone_perf.buffer_asked = Some(wanted);
                winit::platform::android::set_surface_size_override(wanted);
                if let (Some(window), Some(renderer)) = (self.window.as_ref(), self.renderer.as_mut()) {
                    let size = window.inner_size();
                    renderer.resize(size.width, size.height);
                }
                log::info!("Obsidian: screen resolution {wanted:?} (none: the screen's own)");
            }
        }
    }
    pub(super) fn tick_phone_perf(&mut self) {
        // obsidian:hook reportes - the launcher's reports read this second's frame rate.
        #[cfg(target_os = "android")]
        self.obs_informe_segundo();
        // obsidian:hook shaders-moviles
        self.sync_screen_buffer();
        // obsidian:hook herramientas - GPU pass times in the log, when asked for.
        self.medicion_tick();
        // obsidian:hook shaders-moviles - the shadow update rate follows the setting.
        obsidian_client::phone::set_shadow_rate(obsidian_client::phone::auto_shadow_rate(
            self.settings.obsidian.shadow_rate,
            self.settings.obsidian.auto_quality,
            self.auto_level(),
        ));
        // obsidian:hook phone-graphics
        obsidian_client::phone::set_ram_limit(self.settings.obsidian.ram_limit);
        // obsidian:hook autorreparacion
        // obsidian:hook autorreparacion - a world that has run 20 s in play is not a failed opening.
        {
            static SECS: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
            if self.player.is_some() && self.screen == Screen::Playing {
                // obsidian:hook estabilidad - at 20 s the allocator gives back what loading left free (a 4 GB phone's game held 1.8 GB).
                if SECS.fetch_add(1, Relaxed) + 1 == 20 {
                    obsidian_client::phone::world_stable();
                    obsidian_threads::trim_heap();
                }
            } else {
                SECS.store(0, Relaxed);
            }
        }
        // Short of memory: free pages go back at most every 10 s, whatever the switches say (it lowers nothing).
        {
            static LAST: std::sync::Mutex<Option<Instant>> = std::sync::Mutex::new(None);
            // obsidian:hook estabilidad
            if let Ok(mut at) = LAST.lock()
                && at.is_none_or(|t| t.elapsed() >= Duration::from_secs(10))
                && obsidian_client::phone::memory_pressure()
            {
                *at = Some(Instant::now());
                obsidian_threads::trim_heap();
            }
        }
        // obsidian:hook entrada-fluida - the display's period is the frame the performance hint aims at.
        if let Some(hz) = self
            .window
            .as_ref()
            .and_then(|w| w.current_monitor())
            .and_then(|m| m.refresh_rate_millihertz())
            .filter(|hz| *hz > 0)
        {
            // obsidian:hook entrada-fluida
            obsidian_threads::frame_target(std::time::Duration::from_secs_f64(1000.0 / f64::from(hz)));
        }
        // The two switches follow the graphics settings (Performance page).
        // obsidian:hook shaders-moviles
        switches::AUTO_QUALITY.store(self.settings.obsidian.auto_quality, Relaxed);
        switches::THERMAL_GUARD.store(self.settings.obsidian.thermal_guard, Relaxed);
        switches::LOW_POWER.store(
            self.settings.obsidian.low_power || self.settings.obsidian.ram_limit > 0,
            Relaxed,
        );
        if !switches::AUTO_QUALITY.load(Relaxed)
            || self.screen != Screen::Playing
            || self.player.is_none()
        {
            self.obs.phone_perf.last = None;
            return;
        }
        let low_power = switches::LOW_POWER.load(Relaxed);
        let ceiling = self.auto_target_fps();
        // The goals the display and the player's limit allow; under 30 the ceiling itself.
        let goals = GOALS.iter().filter(|g| **g as f32 <= ceiling).count().max(1);
        self.obs.phone_perf.goal = self.obs.phone_perf.goal.min(goals - 1);
        let goal = self.obs.phone_perf.goal;
        let target = (GOALS[goal] as f32).min(ceiling);
        let fps = self.fps;
        let avg = self.obs.phone_perf.last.map_or(fps, |l| (l + fps) / 2.0);
        self.obs.phone_perf.last = Some(fps);
        let level = self.auto_level();
        let since = self.obs.phone_perf.changed_at.elapsed();
        let now = Instant::now();
        let warm = if switches::THERMAL_GUARD.load(Relaxed) {
            thermal_headroom()
        } else {
            None
        }
        .unwrap_or(0.0);
        let top = STEPS.len() as u32 - 1;
        if low_power && obsidian_client::phone::memory_pressure() {
            // Android is about to kill apps (and freeze the game): the allocator gives its free pages back,
            // then one step down, none up for a while.
            // obsidian:hook estabilidad
            obsidian_threads::trim_heap();
            if level < top && since >= Duration::from_secs(5) {
                self.set_auto_level(level + 1);
                log::info!("Obsidian low-power: memory pressure, step {}", level + 1);
            }
            self.obs.phone_perf.hold_raise_until = Some(now + Duration::from_secs(60));
            self.obs.phone_perf.good_seconds = 0;
            return;
        }
        if warm >= 0.95 {
            // Close to throttling: one step down before the clocks drop, none up while warm.
            if level < top && since >= Duration::from_secs(10) {
                self.set_auto_level(level + 1);
                self.obs.phone_perf.hold_raise_until = Some(now + Duration::from_secs(60));
            }
            self.obs.phone_perf.good_seconds = 0;
            return;
        }
        if avg < target * 0.92 {
            self.obs.phone_perf.good_seconds = 0;
            // A distance step reloads chunks: wait longer before the next.
            let wait = if step(level).1 != step(level + 1).1 { 6 } else { 3 };
            let deepest = if goal > 0 { CHASE_FLOOR.min(top) } else { top };
            if goal > 0 && level >= deepest && since >= Duration::from_secs(8) {
                // The goal costs more than the quality it may spend: back to the one before.
                let failures = self.obs.phone_perf.goal_failures + 1;
                self.obs.phone_perf.goal_failures = failures;
                self.obs.phone_perf.goal = goal - 1;
                save_goal(goal - 1);
                self.obs.phone_perf.easy_seconds = 0;
                self.obs.phone_perf.hold_goal_until =
                    Some(now + Duration::from_secs(120 * 2u64.pow(failures.min(4))));
                self.obs.phone_perf.changed_at = now;
                log::info!("Obsidian automatic quality: goal back to {} FPS", GOALS[goal - 1]);
            } else if level < deepest && since >= Duration::from_secs(wait) {
                if self
                    .obs.phone_perf
                    .raised_at
                    .is_some_and(|t| t.elapsed() < Duration::from_secs(12))
                {
                    self.obs.phone_perf.hold_raise_until = Some(now + Duration::from_secs(90));
                }
                self.set_auto_level(level + 1);
            }
        } else if avg >= target * 0.975 && warm < 0.85 {
            let easy = level == 0 && avg >= target * 1.12;
            let held = self.obs.phone_perf.hold_goal_until.is_some_and(|t| now < t);
            self.obs.phone_perf.easy_seconds = if easy && !held {
                self.obs.phone_perf.easy_seconds + 1
            } else {
                0
            };
            if self.obs.phone_perf.easy_seconds >= 10 && goal + 1 < goals {
                self.obs.phone_perf.goal = goal + 1;
                save_goal(goal + 1);
                self.obs.phone_perf.easy_seconds = 0;
                self.obs.phone_perf.changed_at = now;
                log::info!("Obsidian automatic quality: reaching for {} FPS", GOALS[goal + 1]);
                return;
            }
            self.obs.phone_perf.good_seconds += 1;
            let held = self.obs.phone_perf.hold_raise_until.is_some_and(|t| now < t);
            if level > 0 && !held && self.obs.phone_perf.good_seconds >= 10 {
                self.set_auto_level(level - 1);
                self.obs.phone_perf.raised_at = Some(now);
                self.obs.phone_perf.good_seconds = 0;
            }
        } else {
            self.obs.phone_perf.good_seconds = 0;
        }
    }
    /// After the graphics device was lost: three steps down in automatic quality at once (when it
    /// is on), applied to the new renderer, and no step up for a while.
    pub(super) fn lighten_after_device_loss(&mut self) {
        if !switches::AUTO_QUALITY.load(Relaxed) {
            return;
        }
        let top = STEPS.len() as u32 - 1;
        let level = (self.auto_level() + 3).min(top);
        self.set_auto_level(level);
        self.obs.phone_perf.hold_raise_until = Some(Instant::now() + Duration::from_secs(300));
    }
    fn set_auto_level(&mut self, level: u32) {
        let distance_changes = step(self.auto_level()).1 != step(level).1;
        switches::AUTO_LEVEL.store(level, Relaxed);
        self.obs.phone_perf.changed_at = Instant::now();
        self.obs.phone_perf.last = None;
        let (fraction, fewer) = step(level);
        let s = &self.settings;
        // obsidian:hook shaders-moviles
        let scale = s.obsidian.world_scale(!s.obsidian.shader_pack.is_empty()) * fraction;
        let (fxaa, taa) = (s.obsidian.fxaa, s.obsidian.taa);
        let (upscale, sharpness) = (
            s.obsidian.upscaling.ratio(),
            s.obsidian.upscaling_sharpness as f32 / 100.0,
        );
        if let Some(r) = self.renderer.as_mut() {
            r.set_world_post(scale, fxaa, taa, upscale, sharpness);
        }
        if distance_changes {
            let set = self.settings.render_distance;
            self.streaming.radius = (set - fewer).max(MIN_DISTANCE.min(set));
        }
        log::info!("Obsidian automatic quality: step {level} {:?}", step(level));
    }
}

/// How close the phone is to throttling (1.0: at the limit); none off Android or before 12.
fn thermal_headroom() -> Option<f32> {
    #[cfg(target_os = "android")]
    {
        obsidian_client::android::thermal_headroom()
    }
    #[cfg(not(target_os = "android"))]
    {
        None
    }
}

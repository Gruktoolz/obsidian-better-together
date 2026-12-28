//! Obsidian (module `herramientas`): GPU pass times in the log, for finding what limits a frame
//! on a phone. `adb shell setprop debug.obsidian.env "OBSIDIAN_GPU_PASSES=1"` and restart: every 10 s
//! the median GPU time of each pass (the engine's own and the shader pack's) goes to the log as
//! `Obsidian gpu passes: <pass> <ms> ...`, largest first. It costs the timestamp queries.
use super::*;

impl Game<'_> {
    pub(in crate::game) fn medicion_tick(&mut self) {
        self.obs_en_vivo();
        static ON: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
        static LAST: std::sync::Mutex<Option<Instant>> = std::sync::Mutex::new(None);
        // The profile of an instrumented build (PGO) is written every 30 s: a kill skips the exit hook.
        static PGO: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
        static PGO_LAST: std::sync::Mutex<Option<Instant>> = std::sync::Mutex::new(None);
        if *PGO.get_or_init(|| std::env::var("OBSIDIAN_PGO_DUMP").is_ok_and(|v| v == "1")) {
            let mut at = PGO_LAST.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
            if at.is_none_or(|t| t.elapsed() >= Duration::from_secs(30)) {
                *at = Some(Instant::now());
                let ok = obsidian_threads::pgo_dump();
                log::info!("Obsidian: PGO profile written: {ok}");
            }
        }
        // obsidian:hook reportes
        // obsidian:hook reportes - three measured windows a session for the GPU profile: 20 s in the menu, then 30 s and 120 s
        // into a world (only 12 of 165 shader reports reached the old 90 s). Each runs 12 s with the timestamp queries on (they
        // cost a little each frame) and notes the frame percentiles, draw calls, video memory and the median GPU time of every
        // pass; then the queries stop.
        #[cfg(target_os = "android")]
        const PLAN: [(&str, bool, u64); 3] = [("menu", false, 20), ("world", true, 30), ("world_late", true, 120)];
        #[cfg(target_os = "android")]
        static VENTANA: std::sync::Mutex<(usize, Option<Instant>, Option<Instant>)> = std::sync::Mutex::new((0, None, None));
        let env_on = *ON.get_or_init(|| std::env::var("OBSIDIAN_GPU_PASSES").is_ok_and(|v| v == "1"));
        #[cfg(target_os = "android")]
        if let Ok(mut st) = VENTANA.lock()
            && st.0 < PLAN.len()
        {
            let (stage, needs_world, delay) = PLAN[st.0];
            let in_world = self.screen == Screen::Playing && self.player.is_some();
            let holds = in_world == needs_world;
            if st.2.is_none() {
                // Waiting: the condition must hold without a break for `delay` seconds.
                if !holds {
                    st.1 = None;
                } else if st.1.get_or_insert_with(Instant::now).elapsed() >= Duration::from_secs(delay) {
                    st.2 = Some(Instant::now());
                    self.gpu_passes = true;
                    let _ = super::obsidian_informe::ventana(true);
                }
            } else if st.2.is_some_and(|t| t.elapsed() >= Duration::from_secs(12)) {
                let mut times = super::obsidian_informe::ventana(false);
                if holds
                    && let Some(renderer) = self.renderer.as_ref()
                    && let Some([p50, p95, p99]) = super::obsidian_informe::percentiles(&mut times)
                {
                    let mut passes = renderer.own_pass_times();
                    passes.extend(renderer.shader_pass_times());
                    passes.sort_by(|a, b| b.1.total_cmp(&a.1));
                    let gpu_sum: f32 = passes.iter().map(|p| p.1).sum();
                    let mean = times.iter().sum::<f32>() / times.len() as f32;
                    let memory = renderer.gpu_memory_by_label();
                    let mb = |bytes: u64| bytes / (1024 * 1024);
                    obsidian_client::phone::note_sample(serde_json::json!({
                        "stage": stage, "pack": self.settings.obsidian.shader_pack,
                        "fps": (1000.0 / mean * 10.0).round() / 10.0,
                        "p50_ms": p50, "p95_ms": p95, "p99_ms": p99,
                        "draw_calls": renderer.section_draw_calls,
                        "vram_mb": memory.as_ref().map(|(alloc, _, _)| mb(*alloc)),
                        // Where the memory goes: the allocator's largest labels, the renderer's named resources
                        // (only those over 1 MiB) and this process's resident memory.
                        "vram_top": memory.as_ref().map(|(_, _, labels)| labels.iter().take(12)
                            .map(|(name, bytes)| serde_json::json!({ "label": name, "mb": mb(*bytes) })).collect::<Vec<_>>()),
                        "gpu_census": renderer.gpu_census().into_iter().filter(|(_, b)| *b >= 1 << 20)
                            .map(|(name, bytes)| serde_json::json!({ "name": name, "mb": mb(bytes) })).collect::<Vec<_>>(),
                        "rss_mb": obsidian_client::phone::own_rss_kib().map(|k| k / 1024),
                        "render_distance": self.settings.render_distance,
                        // The GPU passes fill most of the frame: the GPU limits it; otherwise the CPU or the wait for the screen.
                        "bottleneck": if gpu_sum >= 0.75 * p50 { "gpu" } else { "cpu_or_sync" },
                        "gpu_sum_ms": (gpu_sum * 100.0).round() / 100.0,
                        "gpu_groups": pass_groups(&passes),
                        "passes": passes.iter().take(40)
                            .map(|(n, ms)| serde_json::json!({ "pass": n, "ms": (ms * 100.0).round() / 100.0 }))
                            .collect::<Vec<_>>(),
                    }));
                }
                self.gpu_passes = env_on;
                *st = (st.0 + 1, None, None);
            }
        }
        if !env_on {
            return;
        }
        self.gpu_passes = true;
        let mut last = LAST.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        if last.is_some_and(|t| t.elapsed() < Duration::from_secs(10)) {
            return;
        }
        *last = Some(Instant::now());
        let Some(renderer) = self.renderer.as_ref() else { return };
        let mut passes = renderer.own_pass_times();
        passes.extend(renderer.shader_pass_times());
        passes.sort_by(|a, b| b.1.total_cmp(&a.1));
        if !passes.is_empty() {
            let total: f32 = passes.iter().map(|p| p.1).sum();
            let list: Vec<String> = passes.iter().take(14).map(|(n, ms)| format!("{n}={ms:.2}")).collect();
            // How many frames drew the pack's shadow map and how many kept the last one (Shadow Updates).
            let (drawn, reused) = obsidian_client::phone::take_shadow_counts();
            log::info!(
                "Obsidian gpu passes (sum {total:.1} ms): {} | shadow maps drawn {drawn}, reused {reused}",
                list.join(" ")
            );
        }
    }
}

/// The GPU passes added up by what they draw, in milliseconds: the terrain, the shadow map, water, sky and
/// clouds, and the pack's screen passes (`deferred*`, `composite*`, `final`); the rest (entities, the hand,
/// particles, the engine's own passes) as `other`. A report reads where a frame goes without the whole list.
#[cfg(any(target_os = "android", test))]
fn pass_groups(passes: &[(String, f32)]) -> serde_json::Value {
    let mut sums = [0.0f32; 5];
    let mut total = 0.0f32;
    for (name, ms) in passes {
        total += ms;
        let slot = if name.starts_with("gbuffers_terrain") {
            0
        } else if name.starts_with("shadow") {
            1
        } else if name.starts_with("gbuffers_water") {
            2
        } else if name.starts_with("gbuffers_sky") || name.starts_with("gbuffers_clouds") {
            3
        } else if ["deferred", "composite", "final", "prepare", "begin"].iter().any(|p| name.starts_with(p)) {
            4
        } else {
            continue;
        };
        sums[slot] += ms;
    }
    let round = |v: f32| (v * 100.0).round() / 100.0;
    serde_json::json!({
        "terrain": round(sums[0]), "shadow": round(sums[1]), "water": round(sums[2]),
        "sky": round(sums[3]), "post": round(sums[4]), "other": round(total - sums.iter().sum::<f32>()),
    })
}

#[cfg(test)]
mod pass_groups_tests {
    use super::pass_groups;

    #[test]
    fn passes_are_added_up_by_what_they_draw() {
        let passes: Vec<(String, f32)> = [
            ("gbuffers_terrain", 10.0), ("gbuffers_terrain (cutout)", 5.0), ("shadow", 6.0), ("shadowcomp", 1.0),
            ("gbuffers_water", 4.0), ("gbuffers_skybasic", 2.0), ("deferred1", 8.0), ("composite", 5.0),
            ("final", 1.0), ("HUD", 0.5), ("World", 3.0),
        ]
        .into_iter()
        .map(|(n, ms)| (n.to_string(), ms))
        .collect();
        let g = pass_groups(&passes);
        assert_eq!(g["terrain"], 15.0);
        assert_eq!(g["shadow"], 7.0);
        assert_eq!(g["water"], 4.0);
        assert_eq!(g["sky"], 2.0);
        assert_eq!(g["post"], 14.0);
        assert_eq!(g["other"], 3.5);
        assert_eq!(pass_groups(&[])["terrain"], 0.0);
    }
}

/// Applies a live command (`shadow_rate=5 auto_quality=0 thermal_guard=1 shader_auto=1`, separated by
/// spaces) to the settings in memory; the saved settings are not touched. Returns what it applied.
fn apply_live_command(h: &mut obsidian_client::graphics::Graphics, command: &str) -> Vec<String> {
    let mut applied = Vec::new();
    for part in command.split_whitespace() {
        let Some((key, value)) = part.split_once('=') else { continue };
        let on = value == "1";
        match key {
            "shadow_rate" => match value.parse::<u32>() {
                Ok(n) => h.shadow_rate = n.min(240),
                Err(_) => continue,
            },
            "auto_quality" => h.auto_quality = on,
            "thermal_guard" => h.thermal_guard = on,
            "shader_auto" => h.shader_auto = on,
            _ => continue,
        }
        applied.push(part.to_owned());
    }
    applied
}

impl Game<'_> {
    /// Live reading and settings of a running game (module `herramientas`), on only when the game was
    /// started with `OBSIDIAN_LIVE=1` (`adb shell setprop debug.obsidian.env "OBSIDIAN_LIVE=1"`, then
    /// restart): every 5 s a line `Obsidian live: ...` in the log with what is in force, and every 3 s
    /// the property `debug.obsidian.cmd` is read; a new value is applied (see `apply_live_command`).
    fn obs_en_vivo(&mut self) {
        use std::sync::atomic::{AtomicU32, Ordering::Relaxed};
        static ON: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
        static SECONDS: AtomicU32 = AtomicU32::new(0);
        static LAST: std::sync::Mutex<String> = std::sync::Mutex::new(String::new());
        if !cfg!(target_os = "android") || !*ON.get_or_init(|| std::env::var("OBSIDIAN_LIVE").is_ok_and(|v| v == "1")) {
            return;
        }
        let n = SECONDS.fetch_add(1, Relaxed);
        if n.is_multiple_of(3)
            && let Ok(out) = std::process::Command::new("getprop").arg("debug.obsidian.cmd").output()
        {
            let command = String::from_utf8_lossy(&out.stdout).trim().to_owned();
            let mut last = LAST.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
            if !command.is_empty() && *last != command {
                last.clone_from(&command);
                let applied = apply_live_command(&mut self.settings.obsidian, &command);
                log::info!("Obsidian live: command `{command}` applied: {}", applied.join(" "));
            }
        }
        if n.is_multiple_of(5) {
            use obsidian_client::phone::switches;
            let h = &self.settings.obsidian;
            let level = switches::AUTO_LEVEL.load(Relaxed);
            let effective = obsidian_client::phone::auto_shadow_rate(h.shadow_rate, h.auto_quality, level);
            log::info!(
                "Obsidian live: pack={} fps={:.1} shadow_rate={} (in force {effective}) auto_quality={} level={level} \
                 thermal_guard={} shader_auto={} shader_scale={} render_distance={}",
                h.shader_pack, self.fps, h.shadow_rate, h.auto_quality, h.thermal_guard, h.shader_auto,
                h.shader_resolution_scale, self.settings.render_distance
            );
        }
    }
}

#[cfg(test)]
mod live_command_tests {
    use super::apply_live_command;
    use obsidian_client::graphics::Graphics;

    #[test]
    fn a_live_command_changes_only_what_it_names() {
        let mut g = Graphics::default();
        let applied = apply_live_command(&mut g, "shadow_rate=5 auto_quality=1 nonsense=3 shadow_rate=x thermal_guard");
        assert_eq!(applied, ["shadow_rate=5", "auto_quality=1"]);
        assert_eq!(g.shadow_rate, 5);
        assert!(g.auto_quality);
        assert!(!g.shader_auto);
        assert_eq!(apply_live_command(&mut g, "shadow_rate=999"), ["shadow_rate=999"]);
        assert_eq!(g.shadow_rate, 240);
    }
}

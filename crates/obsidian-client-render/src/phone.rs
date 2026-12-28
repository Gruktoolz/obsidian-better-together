//! Obsidian's phone layer for graphics (a module of the Obsidian layer, docs/obsidian-layer.md):
//! the one minimal profile a phone starts with, and the memory guards. Saved
//! settings are never changed here; the player's own choices always win.

use crate::settings::Settings;

/// This phone's memory in GiB (`MemTotal`), read once; 8 where it cannot be read or off Android.
/// What guards memory (the PBR map cap, the arena grow step) goes by this and by the GPU's own
/// limits, never by a "class" of phone: the settings are the same minimal profile for everyone.
pub fn total_ram_gib() -> f64 {
    static GIB: std::sync::OnceLock<f64> = std::sync::OnceLock::new();
    *GIB.get_or_init(|| {
        if !cfg!(target_os = "android") {
            return 8.0;
        }
        // A test aid (`adb shell setprop debug.obsidian.ram_gib 2`): a phone with that memory, to try
        // the low-memory paths on a bigger one. Nothing reads it unless it is set.
        // obsidian:hook phone-graphics
        if let Some(gib) = simulated_ram_gib() {
            log::info!("Obsidian: simulating a phone with {gib} GiB of memory");
            return gib;
        }
        std::fs::read_to_string("/proc/meminfo")
            .ok()
            .and_then(|m| {
                m.lines()
                    .find(|l| l.starts_with("MemTotal:"))
                    .and_then(|l| l.split_whitespace().nth(1)?.parse::<f64>().ok())
            })
            .map_or(8.0, |kib| kib / 1024.0 / 1024.0)
    })
}

/// The memory `debug.obsidian.ram_gib` names, if it is set (Android's property store).
#[cfg(target_os = "android")]
fn simulated_ram_gib() -> Option<f64> {
    let out = std::process::Command::new("getprop")
        .arg("debug.obsidian.ram_gib")
        .output()
        .ok()?;
    String::from_utf8_lossy(&out.stdout)
        .trim()
        .parse()
        .ok()
        .filter(|g: &f64| *g > 0.0)
}
#[cfg(not(target_os = "android"))]
fn simulated_ram_gib() -> Option<f64> {
    None
}

// ------------------------------------------------------------------ RAM limit
// `Graphics::ram_limit` (MiB, 0 = none): the player's ceiling for the game's memory. The guards
// below go by the smaller of the phone's memory and the limit, as if the phone had only that much
// (the PBR map cap, the arenas' growth step, LOD, the lean first-start profile, one-pass terrain);
// the block textures' budget shrinks with it; and the game counts as short of memory when its own
// resident size passes 85% of the limit (the memory guard steps quality down then, through
// automatic quality, which choosing a limit turns on).

static RAM_LIMIT_MIB: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);

/// The limit the settings name (0: none).
// obsidian:hook phone-graphics
pub fn set_ram_limit(mib: u32) {
    RAM_LIMIT_MIB.store(mib, std::sync::atomic::Ordering::Relaxed);
}

/// The memory the guards go by, in GiB: the phone's, or the limit when that is lower.
pub fn effective_ram_gib() -> f64 {
    let limit = RAM_LIMIT_MIB.load(std::sync::atomic::Ordering::Relaxed);
    let real = total_ram_gib();
    if limit > 0 {
        real.min(f64::from(limit) / 1024.0)
    } else {
        real
    }
}

/// The block-texture budget (MiB, 0 = the default) under the RAM limit: smaller as the limit is.
// obsidian:hook phone-graphics
pub fn limited_texture_budget(setting: u32) -> u32 {
    // The limit's, or the phone's own memory when no limit is set.
    let gib = effective_ram_gib();
    let cap = if !cfg!(target_os = "android") || gib >= LOW_RAM_GIB {
        return setting;
    } else if gib <= 1.5 {
        96
    } else if gib <= 2.5 {
        128
    } else {
        192
    };
    if setting == 0 { cap } else { setting.min(cap) }
}

/// A render distance (chunks) under what the memory allows: a phone with less than 2.5 GiB (its
/// own, or the RAM limit's) draws up to 6, under 4 GiB up to 8, the rest as asked. The saved
/// setting is untouched: raise the RAM limit, or use a phone with more, to go farther.
// obsidian:hook phone-graphics
pub fn capped_distance(distance: i32) -> i32 {
    if !cfg!(target_os = "android") {
        return distance;
    }
    let gib = effective_ram_gib();
    if gib < 2.5 {
        distance.min(6)
    } else if gib < LOW_RAM_GIB {
        distance.min(8)
    } else {
        distance
    }
}

/// Whether shader packs stay off: a phone with under 2.5 GiB (its own, or the RAM limit's) cannot
/// hold a pack's extra targets and passes. The saved pick stays; raise the limit to use it.
// obsidian:hook phone-graphics
pub fn no_shader_packs() -> bool {
    cfg!(target_os = "android") && effective_ram_gib() < 2.5
}

/// This process's resident memory in KiB (`/proc/self/statm`).
pub fn own_rss_kib() -> Option<u64> {
    let text = std::fs::read_to_string("/proc/self/statm").ok()?;
    Some(text.split_whitespace().nth(1)?.parse::<u64>().ok()? * 4)
}

/// Memory guards apply under this: a "4 GB" phone has 3.5-3.9 GiB, and 17% of those (70 of 403 reports) were
/// killed by Android for lack of memory, against 3% of the 7 GB ones.
const LOW_RAM_GIB: f64 = 4.0;

/// Under `LOW_RAM_GIB`: where memory guards apply.
fn low_ram() -> bool {
    effective_ram_gib() < LOW_RAM_GIB
}

/// A phone with little memory (under 4 GiB; Android 10 and 2 GB included): it keeps the lean
/// profile and the automatic switches, which only act when the phone cannot hold the rate.
pub fn low_ram_device() -> bool {
    cfg!(target_os = "android") && low_ram()
}

/// What a low-memory phone starts with instead of the full-quality defaults: shorter distances,
/// fewer particles, no clouds or entity shadows, opaque leaves, few mip levels.
fn lean_visuals(s: &mut Settings) {
    s.render_distance = 6;
    s.simulation_distance = 5;
    s.particles = 1;
    s.entity_distance = 0.75;
    s.weather_radius = 6;
    s.clouds = "false".into();
    s.biome_blend = 0;
    s.entity_shadows = false;
    s.mipmap_levels = 2;
    s.cutout_leaves = false;
}

/// The one profile every phone starts with, and what "Reset to Recommended" applies: the least that
/// holds 120 FPS on almost any phone, everything optional off so that each player turns on what
/// their phone can carry. No presets: a short distance, no clouds, no entity shadows, opaque
/// leaves, few mip levels, the mobile upload limits and the automatic switches on (they climb from
/// 30 FPS toward the screen's rate, and back down when the phone cannot hold it).
pub fn minimal_profile(s: &mut Settings) {
    s.fov = 90.0;
    s.render_distance = 8;
    s.simulation_distance = 6;
    // Nothing here lowers the picture or holds the frame rate: the player lowers what they want.
    let d = Settings::default();
    s.particles = d.particles;
    s.entity_distance = d.entity_distance;
    s.weather_radius = d.weather_radius;
    s.clouds = d.clouds;
    s.biome_blend = d.biome_blend;
    s.entity_shadows = d.entity_shadows;
    s.mipmap_levels = d.mipmap_levels;
    s.cutout_leaves = d.cutout_leaves;
    if low_ram_device() {
        lean_visuals(s);
    }
    s.menu_blur = 0;
    s.toggle_crouch = false;
    // Uncapped, no VSync.
    s.max_fps = 260;
    s.vsync = false;
    s.auto_jump = true;
    let g = &mut s.obsidian;
    g.preset = crate::graphics::Preset::Custom;
    let (updates, budget) = mobile_upload_budget();
    g.chunk_updates = updates;
    g.upload_budget_kib = budget;
    balanced_automatics(g);
    cull_what_is_hidden(g);
    g.frame_generation = crate::graphics::FrameGeneration::Off;
}

/// What holds the frame rate on a phone without the player having to set it up (0.7.0-beta.5; the
/// 2026-11-15 rule "nothing lowers the picture unless asked" gave shader packs 6 to 30 FPS on
/// middle phones): automatic quality (resolution first, then distance, and only while the rate is
/// under its goal), the thermal guard, and for shader packs their lighter profile with a smaller
/// shadow map and the world at 70 %. The player can turn each one off. Low-power mode (memory
/// guard and PBR map cap) stays for low-memory phones, where it is what holds them up.
fn balanced_automatics(g: &mut crate::graphics::Graphics) {
    g.auto_quality = true;
    g.thermal_guard = true;
    g.shader_auto = true;
    g.shader_resolution_scale = 70;
    g.low_power = low_ram_device();
}

/// Culling that costs the picture nothing (all off by default in the engine): leaf faces that only
/// show through two cutout layers, and entities and particles out of sight, found off the render
/// thread. Fewer faces and draws for the GPU and the CPU, the same image.
fn cull_what_is_hidden(g: &mut crate::graphics::Graphics) {
    g.leaf_culling = crate::graphics::LeafCullingMode::Hidden;
    g.entity_culling = crate::graphics::EntityCullingMode::Asynchronous;
    g.particle_culling = crate::graphics::ParticleCullingMode::Asynchronous;
}

/// A first start's settings on a phone (no options.txt yet): the minimal profile.
pub fn first_start(s: &mut Settings) {
    minimal_profile(s);
}

/// What the "Reset to Recommended" button of Graphics applies (module `perfiles-moviles`): the
/// minimal profile, the same on every tier.
pub fn apply_recommended(s: &mut Settings) {
    minimal_profile(s);
}

/// Saved settings made before the automatic switches were on by default keep them off for good:
/// once per install (a marker in the game folder) they are turned on. Nothing else changes; a
/// player who turns them off afterwards keeps it off.
pub fn migrate_profile(s: &mut Settings) {
    if !cfg!(target_os = "android") {
        return;
    }
    // obsidian:hook autorreparacion
    repair_after_failed_opening(s);
    let home = crate::logging::game_home();
    let marker = home.join("phone-profile-1");
    if !marker.exists() {
        s.obsidian.auto_quality = true;
        s.obsidian.thermal_guard = true;
        s.obsidian.shader_auto = true;
        let _ = std::fs::write(marker, "1");
    }
    // Settings saved while the mobile upload limits were not the default (0 = unbounded: a whole
    // burst of meshes in one frame, a visible hitch on a phone) get them once. A value the player
    // set is never zero by accident, so only zeros change.
    let marker = home.join("phone-profile-3");
    if !marker.exists() {
        // Saved settings from before the minimal profile (presets such as Ultra at 16 to 20 chunks
        // were the recommendation) get it once; whatever the player changes afterwards stays.
        minimal_profile(s);
        let _ = std::fs::write(marker, "1");
    }
    // Installs that already got the minimal profile get the culling it gained afterwards, once.
    let marker = home.join("phone-profile-4");
    if !marker.exists() {
        cull_what_is_hidden(&mut s.obsidian);
        let _ = std::fs::write(marker, "1");
    }
    let marker = home.join("phone-profile-5");
    if !marker.exists() {
        s.obsidian.frame_generation = crate::graphics::FrameGeneration::Off;
        let _ = std::fs::write(marker, "1");
    }
    // VSync held every phone to the screen's rate and queued frames (the camera lagged the finger):
    // off once, for installs that still have it from before; the player turns it on if they want it.
    let marker = home.join("phone-profile-6");
    if !marker.exists() {
        s.vsync = false;
        s.max_fps = 260;
        s.menu_blur = 0;
        s.auto_jump = true;
        s.obsidian.present_mode = crate::graphics::PresentMode::Auto;
        let _ = std::fs::write(marker, "1");
    }
    // The philosophy changed: nothing lowers the picture or the rate unless the player asks. The
    // automatic switches and the visual cuts of the old minimal profile are undone once.
    let marker = home.join("phone-profile-7");
    if !marker.exists() {
        if !low_ram_device() {
            let d = Settings::default();
            s.particles = d.particles;
            s.entity_distance = d.entity_distance;
            s.weather_radius = d.weather_radius;
            s.clouds = d.clouds;
            s.biome_blend = d.biome_blend;
            s.entity_shadows = d.entity_shadows;
            s.mipmap_levels = d.mipmap_levels;
            s.cutout_leaves = d.cutout_leaves;
        }
        balanced_automatics(&mut s.obsidian);
        let _ = std::fs::write(marker, "1");
    }
    // The memory guards now reach the 3.5-4 GiB phones: their installs get the automatic switches that answer a memory
    // warning (a phone under 3.5 GiB had them already).
    let marker = home.join("phone-profile-8");
    if !marker.exists() {
        if low_ram_device() && effective_ram_gib() >= 3.5 {
            balanced_automatics(&mut s.obsidian);
        }
        let _ = std::fs::write(marker, "1");
    }
    // 0.7.0-beta.5: the default holds the frame rate again (see `balanced_automatics`). Installs
    // made under the 2026-11-15 rule get it once; whoever turns a switch off afterwards keeps it off.
    let marker = home.join("phone-profile-9");
    if !marker.exists() {
        balanced_automatics(&mut s.obsidian);
        let _ = std::fs::write(marker, "1");
    }
    let marker = home.join("phone-profile-2");
    if !marker.exists() {
        let (updates, budget) = mobile_upload_budget();
        if s.obsidian.chunk_updates == 0 {
            s.obsidian.chunk_updates = updates;
        }
        if s.obsidian.upload_budget_kib == 0 {
            s.obsidian.upload_budget_kib = budget;
        }
        let _ = std::fs::write(marker, "1");
    }
}

/// Sections meshed per frame and KiB of mesh uploaded per frame on a phone: a whole burst of
/// meshes in one frame is a visible hitch (the 1% low); unbounded elsewhere (0). What Obsidian
/// Android's first version always defaulted to; `Chunk Updates` and `Upload Budget` change them.
pub fn mobile_upload_budget() -> (u32, u32) {
    if cfg!(target_os = "android") {
        (24, 4096)
    } else {
        (0, 0)
    }
}

/// Frames the swapchain may hold ahead of the display (module `entrada-fluida`): one on Android,
/// where every queued frame is 16 ms between the touch and the picture; wgpu's default (2) elsewhere.
/// `<game folder>/frame-latency` (a number 1 to 3) overrides it, to compare settings.
// obsidian:hook entrada-fluida
pub fn frame_latency() -> u32 {
    if !cfg!(target_os = "android") {
        return 2;
    }
    std::fs::read_to_string(crate::logging::game_home().join("frame-latency"))
        .ok()
        .and_then(|t| t.trim().parse::<u32>().ok())
        .map_or(1, |n| n.clamp(1, 3))
}

// ------------------------------------------------------------ shadow update rate
// A shader pack's shadow map (a classic pack's or one of Obsidian's own) drawn only `rate` times a
// second: the frames between reuse the last map, and the sun and the camera the shadow is looked up
// with stay those it was drawn with, so the shadows lag a little instead of sliding. 0 draws it
// every frame. Entities' shadows lag with it.

static SHADOW_RATE: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);

struct ShadowClock {
    at: Option<std::time::Instant>,
    camera: glam::DVec3,
    sun: f32,
    moon: f32,
    reuse: bool,
}
static SHADOW_CLOCK: std::sync::Mutex<ShadowClock> = std::sync::Mutex::new(ShadowClock {
    at: None,
    camera: glam::DVec3::ZERO,
    sun: 0.0,
    moon: 0.0,
    reuse: false,
});

/// The shadow updates a second the player chose (0: every frame).
// obsidian:hook shaders-moviles
pub fn set_shadow_rate(hz: u32) {
    SHADOW_RATE.store(hz, std::sync::atomic::Ordering::Relaxed);
}

/// The shadow updates a second to use: the player's own choice when they made one, else (automatic
/// quality on) fewer the deeper it had to step down to hold the frame rate. The sun and the camera
/// move little in a tenth of a second; what lags is entities' shadows. 0: every frame.
// obsidian:hook shaders-moviles
pub fn auto_shadow_rate(chosen: u32, auto_quality: bool, level: u32) -> u32 {
    match (chosen, auto_quality, level) {
        (0, true, 9..) => 10,
        (0, true, 6..) => 15,
        (0, true, 3..) => 20,
        _ => chosen,
    }
}

/// Once a frame, before the shadow passes, with the frame's camera and sky angles: whether this frame
/// reuses the last shadow map. When it does not, the shadow is drawn from these values.
// obsidian:hook shaders-moviles
pub fn shadow_begin(camera: glam::DVec3, sun: f32, moon: f32) -> bool {
    let hz = SHADOW_RATE.load(std::sync::atomic::Ordering::Relaxed);
    let mut c = SHADOW_CLOCK
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if hz == 0 {
        c.at = None;
        c.reuse = false;
        return false;
    }
    let due =
        c.at.is_none_or(|t| t.elapsed().as_secs_f32() >= 1.0 / hz as f32);
    if due {
        *c = ShadowClock {
            at: Some(std::time::Instant::now()),
            camera,
            sun,
            moon,
            reuse: false,
        };
    } else {
        c.reuse = true;
    }
    c.reuse
}

/// The camera and sky angles the shadow was drawn with, while frames reuse it.
// obsidian:hook shaders-moviles
pub fn shadow_frozen() -> Option<(glam::DVec3, f32, f32)> {
    let c = SHADOW_CLOCK
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    c.reuse.then_some((c.camera, c.sun, c.moon))
}

static SHADOW_DRAWN: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
static SHADOW_REUSED: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);

/// A pack's shadow stage ran this frame: it drew the map (`reused` false) or kept the last one.
// obsidian:hook shaders-moviles
pub fn note_shadow_pass(reused: bool) {
    let counter = if reused {
        &SHADOW_REUSED
    } else {
        &SHADOW_DRAWN
    };
    counter.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
}

/// The shadow maps drawn and reused since the last call, for the measurement log.
pub fn take_shadow_counts() -> (u32, u32) {
    let take = |c: &std::sync::atomic::AtomicU32| c.swap(0, std::sync::atomic::Ordering::Relaxed);
    (take(&SHADOW_DRAWN), take(&SHADOW_REUSED))
}

/// Whether this frame reuses the last shadow map.
pub fn shadow_reusing() -> bool {
    SHADOW_CLOCK
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .reuse
}

// ------------------------------------------------------------------ self-repair
// A world that dies while it opens (a shader pack that crashes the driver, a setting a phone cannot
// carry) would do it again on every start. `world_opening` writes a marker when a world starts to
// open; `world_stable` removes it once the world has run 20 s or the player is back at the title.
// A marker found at the next start means the last opening did not survive: `repair` undoes what
// can cause that, one step further each consecutive time, and says so (`repair-notice`).

/// Set when the settings were repaired at this start: `Settings::load` saves them then.
static REPAIRED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// Whether this start repaired the settings (once).
pub fn repaired_now() -> bool {
    REPAIRED.swap(false, std::sync::atomic::Ordering::Relaxed)
}

fn marker(name: &str) -> std::path::PathBuf {
    crate::logging::game_home().join(name)
}

/// The 2D texture limit the last graphics device reported (`gpu-texture-limit` in the game's
/// folder), for an atlas laid out before this run's device opens.
pub fn remembered_texture_limit() -> Option<u32> {
    std::fs::read_to_string(marker("gpu-texture-limit"))
        .ok()?
        .trim()
        .parse()
        .ok()
}
/// Kept for the next start (`remembered_texture_limit`); written only when it changes. The smallest
/// side seen stays: a PowerVR GE8320 reports 8192 on OpenGL ES and 4096 on Vulkan, and an atlas laid out
/// for the larger one failed on the smaller ("the shared atlas is 4096x6144; this GPU allows 4096x4096").
pub fn remember_texture_limit(side: u32) {
    let side = remembered_texture_limit().map_or(side, |old| old.min(side));
    if cfg!(target_os = "android") && remembered_texture_limit() != Some(side) {
        let _ = std::fs::write(marker("gpu-texture-limit"), side.to_string());
    }
}

static COMPILING: std::sync::Mutex<Vec<String>> = std::sync::Mutex::new(Vec::new());

/// A shader program the driver is compiling; noted in `shader-compiling` until it is done, so a compiler
/// that kills the game leaves the name behind (read by `repair_after_failed_opening`).
pub struct Compiling(String);

// obsidian:hook compat-gpu
pub fn compiling(label: &str) -> Compiling {
    note_compiling(|names| names.push(label.to_owned()));
    Compiling(label.to_owned())
}

impl Drop for Compiling {
    fn drop(&mut self) {
        note_compiling(|names| {
            if let Some(i) = names.iter().position(|n| *n == self.0) {
                names.remove(i);
            }
        });
    }
}

fn note_compiling(change: impl FnOnce(&mut Vec<String>)) {
    let mut names = COMPILING
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    change(&mut names);
    if cfg!(target_os = "android") {
        let file = marker("shader-compiling");
        if names.is_empty() {
            let _ = std::fs::remove_file(file);
        } else {
            let _ = std::fs::write(file, names.join("\n"));
        }
    }
}

/// What identifies this phone's driver build for the compiler crashes noted: Android's build number, which changes
/// with the system updates that bring a new GPU driver.
fn driver_key() -> String {
    std::process::Command::new("getprop")
        .arg("ro.build.version.incremental")
        .output()
        .map(|o| String::from_utf8_lossy(&o.stdout).trim().to_owned())
        .unwrap_or_default()
}

/// Notes that the game died while the driver compiled `labels` of `pack` (`shader-crashes.txt`:
/// build, pack, programs separated by commas).
// obsidian:hook compat-gpu
fn record_compiler_crash(pack: &str, labels: &[&str]) {
    use std::io::Write;
    let line = format!("{}\t{pack}\t{}\n", driver_key(), labels.join(","));
    if let Ok(mut file) = std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(marker("shader-crashes.txt"))
    {
        let _ = file.write_all(line.as_bytes());
    }
}

/// What to do with the programs of `pack` after the compiler killed the game on them: those that crashed
/// it once are built without the driver's optimizations (`careful_program`); those that crashed it twice, alone,
/// are left out. Returns the ones to leave out. Called when a pack loads.
// obsidian:hook compat-gpu
pub fn programs_to_skip(pack: &str) -> Vec<String> {
    let text = std::fs::read_to_string(marker("shader-crashes.txt")).unwrap_or_default();
    let (careful, skipped) = crash_plan(&text, pack, &driver_key());
    // From the first crash of a pack the programs build one at a time, so the next crash names exactly one.
    SERIAL_BUILD.store(
        !careful.is_empty() || !skipped.is_empty(),
        std::sync::atomic::Ordering::Relaxed,
    );
    *CAREFUL
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner) = careful;
    skipped
}

static CAREFUL: std::sync::Mutex<Vec<String>> = std::sync::Mutex::new(Vec::new());

/// Whether the program `label` crashed this phone's compiler before and is now built without its optimizations.
pub fn careful_program(label: &str) -> bool {
    CAREFUL
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .iter()
        .any(|c| c == label)
}

/// Asks the driver, for the pipelines made from now on, not to optimize them (Vulkan only).
pub fn optimization_off(off: bool) {
    #[cfg(any(target_os = "android", target_os = "linux", target_os = "windows"))]
    wgpu::hal::vulkan::set_disable_optimization(off);
    #[cfg(not(any(target_os = "android", target_os = "linux", target_os = "windows")))]
    let _ = off;
}

/// `(careful, skipped)` from the crash records: a crash with one program compiling names it; a program named
/// twice that way is skipped, once it is built without optimizations. A crash with several names them all
/// as careful, until another crash narrows it down to the ones in every such crash that no single crash explains.
fn crash_plan(records: &str, pack: &str, key: &str) -> (Vec<String>, Vec<String>) {
    let crashes: Vec<Vec<&str>> = records
        .lines()
        .filter_map(|l| {
            let mut parts = l.splitn(3, '\t');
            (parts.next()? == key && parts.next()? == pack).then(|| {
                parts
                    .next()
                    .unwrap_or("")
                    .split(',')
                    .filter(|p| !p.is_empty())
                    .collect()
            })
        })
        .collect();
    let single: Vec<&str> = crashes
        .iter()
        .filter(|c| c.len() == 1)
        .map(|c| c[0])
        .collect();
    let mut skipped: Vec<&str> = single
        .iter()
        .copied()
        .filter(|p| single.iter().filter(|q| *q == p).count() >= 2)
        .collect();
    let mut careful: Vec<&str> = single.clone();
    let open: Vec<&Vec<&str>> = crashes
        .iter()
        .filter(|c| c.len() > 1 && !c.iter().any(|p| single.contains(p)))
        .collect();
    if let Some(last) = open.last() {
        let common: Vec<&str> = last
            .iter()
            .copied()
            .filter(|p| open.iter().all(|c| c.contains(p)))
            .collect();
        careful.extend(if common.is_empty() {
            last.as_slice()
        } else {
            common.as_slice()
        });
    }
    skipped.sort_unstable();
    skipped.dedup();
    careful.retain(|p| !skipped.contains(p));
    careful.sort_unstable();
    careful.dedup();
    let owned = |v: Vec<&str>| v.into_iter().map(str::to_owned).collect();
    (owned(careful), owned(skipped))
}

/// The pack being loaded has crashed the compiler before: build its programs one at a time.
static SERIAL_BUILD: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

#[cfg(target_os = "android")]
fn skipped_programs(records: &str, pack: &str, key: &str) -> Vec<String> {
    let crashes: Vec<Vec<&str>> = records
        .lines()
        .filter_map(|l| {
            let mut parts = l.splitn(3, '\t');
            (parts.next()? == key && parts.next()? == pack).then(|| {
                parts
                    .next()
                    .unwrap_or("")
                    .split(',')
                    .filter(|p| !p.is_empty())
                    .collect()
            })
        })
        .collect();
    // A crash with one program compiling names it. A crash with several names them all, until another crash
    // narrows it down: the ones in every such crash that no single-program crash already explains.
    let mut out: Vec<&str> = crashes
        .iter()
        .filter(|c| c.len() == 1)
        .map(|c| c[0])
        .collect();
    let open: Vec<&Vec<&str>> = crashes
        .iter()
        .filter(|c| c.len() > 1 && !c.iter().any(|p| out.contains(p)))
        .collect();
    if let Some(last) = open.last() {
        let common: Vec<&str> = last
            .iter()
            .copied()
            .filter(|p| open.iter().all(|c| c.contains(p)))
            .collect();
        out.extend(if common.is_empty() {
            last.as_slice()
        } else {
            common.as_slice()
        });
    }
    out.sort_unstable();
    out.dedup();
    out.into_iter().map(str::to_owned).collect()
}

/// A world starts to open: from here until `world_stable`, a death counts as a failed opening.
// obsidian:hook autorreparacion
pub fn world_opening() {
    if cfg!(target_os = "android") {
        let _ = std::fs::write(marker("world-opening"), "1");
    }
}

/// The world survived (or the player left it): nothing to repair.
// obsidian:hook autorreparacion
pub fn world_stable() {
    if marker("world-opening").exists() {
        let _ = std::fs::remove_file(marker("world-opening"));
        let _ = std::fs::remove_file(marker("repairs"));
    }
}

/// What makes a world or the game fail to start, undone: the shader pack, the extra passes and
/// the experimental or heavy switches. `step` 2 and later also shorten the distances and clear the
/// driver's pipeline cache. The player's other settings stay.
pub fn repair(s: &mut Settings, step: u32) {
    let g = &mut s.obsidian;
    g.shader_pack.clear();
    g.frame_generation = crate::graphics::FrameGeneration::Off;
    g.hdr = crate::graphics::HdrMode::Off;
    g.api = crate::graphics::GraphicsApi::Auto;
    g.gpu_culling = crate::graphics::GpuCullingMode::Off;
    g.upscaling = crate::graphics::Upscaling::Native;
    g.fxaa = false;
    g.taa = false;
    g.resolution_scale = 100;
    g.shader_resolution_scale = 100;
    g.buffer_aspect = 0;
    g.buffer_resolution = 0;
    g.present_mode = crate::graphics::PresentMode::Auto;
    g.shadow_cache = false;
    balanced_automatics(g);
    if step >= 2 {
        s.render_distance = s.render_distance.min(8);
        s.simulation_distance = s.simulation_distance.min(6);
        g.lod_distance = 0;
        g.translucent_batching = false;
        if let Ok(files) = std::fs::read_dir(marker("cache")) {
            for f in files
                .flatten()
                .filter(|f| f.path().extension().is_some_and(|e| e == "bin"))
            {
                let _ = std::fs::remove_file(f.path());
            }
        }
    }
}

/// At start: a marker left by the last opening means it died. Repair, and leave a notice for the
/// launcher to show.
// obsidian:hook autorreparacion
pub fn repair_after_failed_opening(s: &mut Settings) {
    if !cfg!(target_os = "android") || !marker("world-opening").exists() {
        return;
    }
    let step = std::fs::read_to_string(marker("repairs"))
        .ok()
        .and_then(|t| t.trim().parse::<u32>().ok())
        .unwrap_or(0)
        + 1;
    // obsidian:hook autorreparacion
    let pack = s.obsidian.shader_pack.clone();
    // Which programs the driver's compiler was working on when the game died, if it was compiling.
    let compiling = std::fs::read_to_string(marker("shader-compiling")).unwrap_or_default();
    let _ = std::fs::remove_file(marker("shader-compiling"));
    if !compiling.trim().is_empty() {
        let programs = compiling.trim().replace('\n', ", ");
        log::warn!("Obsidian: the game died while the driver compiled: {programs}");
        record_compiler_crash(&pack, &compiling.trim().lines().collect::<Vec<_>>());
        note_fallback(&format!(
            "the game died while the GPU compiler worked on {programs} (pack {pack})"
        ));
    }
    repair(s, step);
    let _ = std::fs::remove_file(marker("world-opening"));
    let _ = std::fs::write(marker("repairs"), step.to_string());
    // The notice names the shader pack that was on, so the player knows which one to leave alone (and the report does).
    let _ = std::fs::write(marker("repair-notice"), format!("{step}\n{pack}"));
    if !pack.is_empty() {
        note_fallback(&format!(
            "the last world did not open with the shader pack {pack}: it was turned off (step {step})"
        ));
    }
    REPAIRED.store(true, std::sync::atomic::Ordering::Relaxed);
    log::warn!("Obsidian: the last world did not open; settings repaired (step {step})");
}

/// Whether solid terrain is drawn in two passes, the opaque quads through a shader that never
/// discards and then the cutout ones (module `shaders-moviles`): a tiled GPU (every phone's) keeps
/// hiding the pixels behind opaque terrain only while no discard is in the way. The engine does it
/// on Metal; here on Android, where `<game folder>/terrain-split` set to `0` turns it off (to compare).
// obsidian:hook shaders-moviles
pub fn split_terrain() -> bool {
    static ON: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ON.get_or_init(|| {
        // Not on a low-memory phone: its CPU is what the second pass's extra draw calls would cost.
        cfg!(target_os = "android")
            && !low_ram()
            && std::fs::read_to_string(crate::logging::game_home().join("terrain-split"))
                .map_or(true, |t| t.trim() != "0")
    })
}

/// How the platform shows a folder to the player (module `archivos`): registered by the game
/// crate on Android, where the desktop's `xdg-open` does not exist; code in crates that cannot see
/// the activity (the world list) calls it through here.
static OPEN_PATH: std::sync::OnceLock<fn(&std::path::Path) -> bool> = std::sync::OnceLock::new();
// obsidian:hook archivos
pub fn set_open_path(open: fn(&std::path::Path) -> bool) {
    let _ = OPEN_PATH.set(open);
}
/// True when the platform took the folder (the caller then skips the desktop opener).
pub fn open_path(path: &std::path::Path) -> bool {
    OPEN_PATH.get().is_some_and(|open| open(path))
}

/// Obsidian's optimization switches. The Obsidian layer loads, saves and shows them (its page in
/// the settings); the game reads them each second. On by default on a phone.
pub mod switches {
    use std::sync::atomic::{AtomicBool, AtomicU32};
    const PHONE: bool = cfg!(target_os = "android");
    /// Automatic quality: hold the frame rate by stepping resolution, then distance.
    pub static AUTO_QUALITY: AtomicBool = AtomicBool::new(PHONE);
    /// Step down before the phone throttles (Android 12+ thermal headroom).
    pub static THERMAL_GUARD: AtomicBool = AtomicBool::new(PHONE);
    /// Android's performance hints (ADPF): the CPU clocks to each frame's real work.
    pub static PERFORMANCE_HINTS: AtomicBool = AtomicBool::new(PHONE);
    /// Low-power mode (`Graphics::low_power`): memory pressure guard and the PBR map cap.
    pub static LOW_POWER: AtomicBool = AtomicBool::new(PHONE);
    /// The step automatic quality reached, kept for the next session.
    pub static AUTO_LEVEL: AtomicU32 = AtomicU32::new(0);
}

/// Automatic quality's steps: the world's resolution as a fraction of the player's own, and
/// chunks taken off the render distance. Resolution goes first, but never under 70%: below that
/// the picture turns to mush, so the distance gives way instead.
pub const STEPS: [(f32, i32); 11] = [
    (1.0, 0),
    (0.9, 0),
    (0.8, 0),
    (0.75, 0),
    (0.75, 2),
    (0.75, 4),
    (0.7, 4),
    (0.7, 6),
    (0.7, 8),
    (0.7, 10),
    (0.7, 12),
];

/// The frame rates automatic quality aims at, in order: it starts at the first and only climbs
/// when the one it holds is reached with room to spare. Between quality and smoothness.
pub const GOALS: [u32; 6] = [30, 40, 45, 60, 90, 120];

/// The deepest step automatic quality takes to chase a goal above the first one: resolution only,
/// no distance lost. Reaching below the first goal may use every step.
pub const CHASE_FLOOR: u32 = 3;

/// The physical input devices connected (Android reports them: `reportInputDevices`). The touch
/// screen and the on-screen keyboard are not among them. Settings for a device show only while it
/// is connected; the saved values are never touched. Off Android every device counts as present.
pub mod inputs {
    use std::sync::atomic::{AtomicBool, AtomicU8, Ordering::Relaxed};

    static KEYBOARD: AtomicBool = AtomicBool::new(!cfg!(target_os = "android"));
    static MOUSE: AtomicBool = AtomicBool::new(!cfg!(target_os = "android"));
    static GAMEPAD: AtomicBool = AtomicBool::new(!cfg!(target_os = "android"));

    /// Which device is actually driving the game: the settings menu changes with it, not with
    /// every device that happens to be plugged in. Touch is the phone's own context.
    #[derive(Clone, Copy, Debug, PartialEq, Eq)]
    pub enum Active {
        Touch,
        Keys,
        Gamepad,
    }

    const ACTIVE_TOUCH: u8 = 0;
    const ACTIVE_KEYS: u8 = 1;
    const ACTIVE_GAMEPAD: u8 = 2;
    static ACTIVE: AtomicU8 = AtomicU8::new(if cfg!(target_os = "android") {
        ACTIVE_TOUCH
    } else {
        ACTIVE_KEYS
    });

    pub fn active() -> Active {
        match ACTIVE.load(Relaxed) {
            ACTIVE_GAMEPAD => Active::Gamepad,
            ACTIVE_KEYS => Active::Keys,
            _ => Active::Touch,
        }
    }
    pub fn set_active(active: Active) {
        ACTIVE.store(
            match active {
                Active::Touch => ACTIVE_TOUCH,
                Active::Keys => ACTIVE_KEYS,
                Active::Gamepad => ACTIVE_GAMEPAD,
            },
            Relaxed,
        );
    }

    pub fn set(keyboard: bool, mouse: bool, gamepad: bool) {
        // obsidian:hook entrada-fisica
        log::info!(
            "Obsidian: physical devices reported: keyboard={keyboard} mouse={mouse} gamepad={gamepad}"
        );
        KEYBOARD.store(keyboard, Relaxed);
        MOUSE.store(mouse, Relaxed);
        GAMEPAD.store(gamepad, Relaxed);
        // On a phone, connecting a device changes the context; on a desktop the keys are always there.
        if cfg!(target_os = "android") {
            set_active(if gamepad {
                Active::Gamepad
            } else if keyboard || mouse {
                Active::Keys
            } else {
                Active::Touch
            });
        }
    }
    pub fn keyboard() -> bool {
        KEYBOARD.load(Relaxed)
    }
    pub fn mouse() -> bool {
        MOUSE.load(Relaxed)
    }
    pub fn gamepad() -> bool {
        GAMEPAD.load(Relaxed)
    }
}

/// Memory the system still has for apps and the whole of it, in KiB (`MemAvailable`, `MemTotal`);
/// none off Android or when /proc/meminfo cannot be read.
pub fn memory_kib() -> Option<(u64, u64)> {
    if !cfg!(target_os = "android") {
        return None;
    }
    let text = std::fs::read_to_string("/proc/meminfo").ok()?;
    let field = |name: &str| -> Option<u64> {
        text.lines()
            .find(|l| l.starts_with(name))?
            .split_whitespace()
            .nth(1)?
            .parse()
            .ok()
    };
    Some((field("MemAvailable:")?, field("MemTotal:")?))
}

/// Whether the phone is short of memory: under 8% of it available, or under 350 MiB. Android
/// starts killing apps (and freezing the game) about there.
pub fn memory_pressure() -> bool {
    // obsidian:hook phone-graphics
    // A system warning (`report_trim`) counts for 30 s.
    if TRIM_UNTIL
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .is_some_and(|t| t > std::time::Instant::now())
    {
        return true;
    }
    // obsidian:hook phone-graphics
    // The RAM limit: the game's own size past 85% of it.
    // obsidian:hook phone-graphics
    let limit = RAM_LIMIT_MIB.load(std::sync::atomic::Ordering::Relaxed);
    if limit > 0 && own_rss_kib().is_some_and(|rss| rss * 100 > u64::from(limit) * 1024 * 85) {
        return true;
    }
    memory_kib().is_some_and(|(free, total)| free < (total / 12).max(350 * 1024))
}

/// Android's `onTrimMemory` level reaches the game (`NativeBridge.reportTrimMemory`): from
/// RUNNING_LOW (10) up, or once the app is in the background (40 and up), the allocator gives its
/// free pages back at once and the game counts as short of memory for 30 s (`memory_pressure`).
// obsidian:hook estabilidad
pub fn report_trim(level: i32) {
    if level >= 10 {
        log::info!(
            "Obsidian: system memory warning (level {level}): the allocator gives its free pages back"
        );
        obsidian_threads::trim_heap();
        *TRIM_UNTIL
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner) =
            Some(std::time::Instant::now() + std::time::Duration::from_secs(30));
    }
}
static TRIM_UNTIL: std::sync::Mutex<Option<std::time::Instant>> = std::sync::Mutex::new(None);

/// The most bytes the shared atlas's LabPBR maps may take on a low tier in low-power mode (they
/// are left out when over it, as for a GPU's size limit; the atlas itself is never resized);
/// no cap on the other tiers.
pub fn shared_map_cap() -> u64 {
    // By RAM alone (a 2 GB phone is killed by Android otherwise), whatever the switch says.
    if low_ram() { 96 << 20 } else { u64::MAX }
}

/// The most bytes a GPU arena page grows by at once in low-power mode on a low tier: a grow holds
/// the old and the new page together while it copies, a spike a 2 GB phone cannot afford. No cap
/// elsewhere (same approach on 32-bit phones, in steps of 8 MiB).
pub fn grow_step_cap() -> u64 {
    if low_ram() { 32 << 20 } else { u64::MAX }
}

/// Screen sizes the player can pick, by aspect ratio: the window's buffer is made this size and
/// Android stretches it to fill the screen (a stretched resolution: the picture is drawn for this
/// aspect and fills a screen of another).
pub const ASPECTS: [(&str, &[(u32, u32)]); 11] = [
    ("1:1", &[(800, 800), (1000, 1000), (1200, 1200)]),
    ("5:4", &[(1000, 800), (1280, 1024), (1500, 1200)]),
    (
        "4:3",
        &[
            (800, 600),
            (1024, 768),
            (1280, 960),
            (1440, 1080),
            (1600, 1200),
        ],
    ),
    (
        "3:2",
        &[(1200, 800), (1440, 960), (1620, 1080), (1800, 1200)],
    ),
    (
        "16:10",
        &[(960, 600), (1280, 800), (1600, 1000), (1920, 1200)],
    ),
    (
        "16:9",
        &[(960, 540), (1280, 720), (1600, 900), (1920, 1080)],
    ),
    (
        "18:9",
        &[(1280, 640), (1600, 800), (1920, 960), (2160, 1080)],
    ),
    ("19.5:9", &[(1560, 720), (1950, 900), (2340, 1080)]),
    (
        "20:9",
        &[(1280, 576), (1600, 720), (1920, 864), (2400, 1080)],
    ),
    ("21:9", &[(1680, 720), (2100, 900), (2520, 1080)]),
    ("32:9", &[(1920, 540), (2560, 720)]),
];

/// The buffer size picked: `aspect` 0 is the screen's own (none), 1 to 11 index `ASPECTS`;
/// `resolution` indexes that ratio's sizes (clamped).
pub fn buffer_size(aspect: u8, resolution: u8) -> Option<(u32, u32)> {
    let (_, sizes) = ASPECTS.get(usize::from(aspect).checked_sub(1)?)?;
    sizes
        .get(usize::from(resolution).min(sizes.len() - 1))
        .copied()
}

/// Graphics device losses in a row (each within a minute of the one before): 1 for the first.
/// The game rebuilds its renderer after each, lighter every time, and gives up at the third.
pub fn note_device_loss(again: bool) -> u32 {
    static LOSSES: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);
    use std::sync::atomic::Ordering::Relaxed;
    if again {
        LOSSES.fetch_add(1, Relaxed) + 1
    } else {
        LOSSES.store(1, Relaxed);
        1
    }
}

// ------------------------------------------------------------------ reports (module `reportes`)

/// The graphics backend, GPU and driver the renderer last opened (for the reports).
static ADAPTER: std::sync::Mutex<Option<(String, String, String)>> = std::sync::Mutex::new(None);

pub fn note_adapter(backend: &str, gpu: &str, driver: &str) {
    if let Ok(mut a) = ADAPTER.lock() {
        *a = Some((backend.to_owned(), gpu.to_owned(), driver.to_owned()));
    }
}

/// Flat section draws (vertex pulling from storage buffers) are off for this run: OpenGL ES failed to open the
/// renderer with them and `obsidian_gpu::open_renderer` tried again without (module `compat-gpu`).
static FLAT_FORBIDDEN: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
pub fn forbid_flat() {
    FLAT_FORBIDDEN.store(true, std::sync::atomic::Ordering::Relaxed);
}
pub fn flat_forbidden() -> bool {
    // A rule of the compatibility list may forbid them.
    compat().no_flat || FLAT_FORBIDDEN.load(std::sync::atomic::Ordering::Relaxed)
}

/// What the remote compatibility list asks for this phone (module `usuarios`): the launcher keeps the rules that fit in
/// `compat-active.json` in the game's folder (`announcements/CompatRules.kt`); a rule applies without a new APK.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Compat {
    /// Names of the rules that fit (for the report).
    pub rules: Vec<String>,
    /// `gl` or `vulkan`: the graphics API to try first (empty: the game's own choice).
    pub api_first: String,
    /// No flat draws (the pulled terrain programs read storage buffers in the vertex shader).
    pub no_flat: bool,
    /// At most this many threads building a shader pack (0: no limit from a rule).
    pub pack_threads: usize,
}

/// `compat-active.json` as text. Anything it does not understand is left out, not an error.
pub fn parse_compat(text: &str) -> Compat {
    let Ok(v) = serde_json::from_str::<serde_json::Value>(text) else {
        return Compat::default();
    };
    Compat {
        rules: v["rules"]
            .as_array()
            .map(|a| {
                a.iter()
                    .filter_map(|r| r.as_str().map(str::to_owned))
                    .collect()
            })
            .unwrap_or_default(),
        api_first: v["api_first"]
            .as_str()
            .filter(|a| matches!(*a, "gl" | "vulkan"))
            .unwrap_or("")
            .to_owned(),
        no_flat: v["no_flat"].as_bool().unwrap_or(false),
        pack_threads: v["pack_threads"].as_u64().unwrap_or(0).min(8) as usize,
    }
}

/// The rules for this phone, read once at the first ask (Android only). A rule is said in the report.
// obsidian:hook usuarios
pub fn compat() -> &'static Compat {
    static COMPAT: std::sync::OnceLock<Compat> = std::sync::OnceLock::new();
    COMPAT.get_or_init(|| {
        if !cfg!(target_os = "android") {
            return Compat::default();
        }
        let compat =
            std::fs::read_to_string(crate::logging::game_home().join("compat-active.json"))
                .map(|t| parse_compat(&t))
                .unwrap_or_default();
        if !compat.rules.is_empty() {
            log::info!(
                "Obsidian: compatibility rules for this phone: {}",
                compat.rules.join(" | ")
            );
            note_fallback(&format!(
                "compatibility rules: {} (api first: {}, no flat: {}, pack threads: {})",
                compat.rules.join(" | "),
                if compat.api_first.is_empty() {
                    "-"
                } else {
                    &compat.api_first
                },
                compat.no_flat,
                compat.pack_threads
            ));
        }
        compat
    })
}

/// How many threads may build a shader pack's programs at once (module `shaders-moviles`). The pack builder used
/// every core up to 8; on a phone each driver compile holds hundreds of MB (a Mali-G615 reached 4.2 GB of native
/// heap and Android's allocator aborted it) and Mali's compiler (`cmpbe_v2_compile_multiple_shaders`) crashed with
/// a null pointer on a Mali-G57, both in the «Shader pack» thread; on OpenGL ES only one at a time can compile. Fewer at once builds the same pack, a little slower.
// obsidian:hook shaders-moviles
pub fn pack_compile_threads(cores: usize) -> usize {
    if !cfg!(target_os = "android") {
        return cores;
    }
    if SERIAL_BUILD.load(std::sync::atomic::Ordering::Relaxed) {
        return 1;
    }
    let (backend, gpu, _) = adapter().unwrap_or_default();
    // OpenGL ES has one context: a program compiling holds it, and wgpu panics in any thread that waits for it
    // more than 6 s (PowerVR GM9446 with Bliss: programs of 11-13 s, «Could not lock adapter context», the pack off).
    if backend == "Gl" {
        return 1;
    }
    let cap = cores.min(if gpu.to_ascii_lowercase().contains("mali") || low_ram() {
        2
    } else {
        4
    });
    // A rule of the compatibility list may ask for fewer.
    match compat().pack_threads {
        0 => cap,
        n => cap.min(n),
    }
}

/// Whether the activity holds the input shield for a start (it does from `onCreate`; a world opening asks for it).
static STARTUP_HELD: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(true);
static STARTUP_HOLD_HANDLER: std::sync::OnceLock<fn(bool)> = std::sync::OnceLock::new();

/// The game crate says how the shield is held (`obsidian_stall::watch`): the activity's `setObsidianStartupHold`.
pub fn set_startup_hold_handler(handler: fn(bool)) {
    let _ = STARTUP_HOLD_HANDLER.set(handler);
}

/// Whether the start of the game (or of a world) is still under way: the title has not been drawn yet.
pub fn startup_held() -> bool {
    STARTUP_HELD.load(std::sync::atomic::Ordering::Relaxed)
}

/// The start of the game or of a world holds the input shield until `startup_hold(false)` (the title drawn, the
/// world's first frame): the stall watchdog notices a blocked loop only after `SHIELD_MS`, too late for the touch
/// that came just before it (module `sin-aviso-anr`).
pub fn startup_hold(on: bool) {
    if STARTUP_HELD.swap(on, std::sync::atomic::Ordering::Relaxed) != on
        && let Some(handler) = STARTUP_HOLD_HANDLER.get()
    {
        handler(on);
    }
}

/// (backend, GPU, driver) of the renderer last opened.
pub fn adapter() -> Option<(String, String, String)> {
    ADAPTER.lock().ok()?.clone()
}

// obsidian:hook reportes - the GPU profile (`diagnostics/gpu-profile.json`, schema 2): what a report needs to tell one
// device, driver, shader pack and error from another. The game notes each piece here; `game/obsidian_informe.rs` writes it.
static GPU_CAPS: std::sync::Mutex<Option<serde_json::Value>> = std::sync::Mutex::new(None);
static SHADER_PACK: std::sync::Mutex<Option<serde_json::Value>> = std::sync::Mutex::new(None);
static RESOURCES: std::sync::Mutex<Option<serde_json::Value>> = std::sync::Mutex::new(None);
static SAMPLES: std::sync::Mutex<Vec<serde_json::Value>> = std::sync::Mutex::new(Vec::new());
static SHADER_BUILDS: std::sync::Mutex<Vec<serde_json::Value>> = std::sync::Mutex::new(Vec::new());
static SHADER_FAILS: std::sync::Mutex<Vec<(String, String)>> = std::sync::Mutex::new(Vec::new());
static FALLBACKS: std::sync::Mutex<Vec<String>> = std::sync::Mutex::new(Vec::new());

fn keep<T>(list: &std::sync::Mutex<Vec<T>>, item: T, max: usize) {
    if let Ok(mut l) = list.lock()
        && l.len() < max
    {
        l.push(item);
    }
}

fn set(slot: &std::sync::Mutex<Option<serde_json::Value>>, value: serde_json::Value) {
    if let Ok(mut s) = slot.lock() {
        *s = Some(value);
    }
}

pub fn note_gpu_caps(caps: serde_json::Value) {
    set(&GPU_CAPS, caps);
}

/// Which shader pack is active: name, content hash, size, manifest and the options the player chose.
pub fn note_shader_pack(identity: serde_json::Value) {
    set(&SHADER_PACK, identity);
}

/// The settings that change what a report means: resource packs, upscaling, anti-aliasing, the automatic profile.
pub fn note_resources(resources: serde_json::Value) {
    set(&RESOURCES, resources);
}

/// One measured window (menu, world, world late): frame percentiles, draw calls, video memory, pass times.
pub fn note_sample(sample: serde_json::Value) {
    keep(&SAMPLES, sample, 8);
}

/// A shader pack that built: its programs, how long and the notes the compiler gave.
pub fn note_shader_build(build: serde_json::Value) {
    keep(&SHADER_BUILDS, build, 20);
}

/// A shader pack that did not load; at most 50 are kept, the error cut to 2000 characters.
pub fn note_shader_failure(pack: &str, error: &str) {
    keep(
        &SHADER_FAILS,
        (pack.to_owned(), error.chars().take(2000).collect()),
        50,
    );
}

/// The engine fell back to a lesser mode (no Vulkan, a driver unsupported...), with why.
pub fn note_fallback(reason: &str) {
    keep(&FALLBACKS, reason.chars().take(1000).collect(), 20);
}

/// The GPU profile as one JSON object (what `diagnostics/gpu-profile.json` holds).
pub fn gpu_profile() -> serde_json::Value {
    fn slot(s: &std::sync::Mutex<Option<serde_json::Value>>) -> serde_json::Value {
        s.lock()
            .ok()
            .and_then(|v| v.clone())
            .unwrap_or(serde_json::Value::Null)
    }
    fn list<T: Clone>(l: &std::sync::Mutex<Vec<T>>) -> Vec<T> {
        l.lock().map(|v| v.clone()).unwrap_or_default()
    }
    let (backend, gpu, driver) = adapter().unwrap_or_default();
    let fails: Vec<serde_json::Value> = list(&SHADER_FAILS)
        .into_iter()
        .map(|(p, e)| serde_json::json!({ "pack": p, "error": e }))
        .collect();
    serde_json::json!({
        "schema": 2,
        "backend": backend, "gpu": gpu, "driver": driver,
        "caps": slot(&GPU_CAPS), "shader_pack": slot(&SHADER_PACK), "resources": slot(&RESOURCES),
        "samples": list(&SAMPLES), "shader_builds": list(&SHADER_BUILDS),
        "shader_failures": fails, "fallbacks": list(&FALLBACKS),
    })
}

#[cfg(test)]
mod compiler_crash_tests {
    use super::crash_plan;

    fn plan(records: &str) -> (Vec<String>, Vec<String>) {
        crash_plan(records, "photon.zip", "b1")
    }

    #[test]
    fn a_crashed_program_is_built_without_optimizations_and_skipped_if_it_crashes_again() {
        // One crash with several programs compiling: all of them, built carefully.
        let one = "b1\tphoton.zip\tgbuffers_water,deferred1\n";
        assert_eq!(
            plan(one),
            (vec!["deferred1".into(), "gbuffers_water".into()], vec![])
        );
        // Another pack or another system build: nothing.
        assert_eq!(crash_plan(one, "bsl.zip", "b1"), (vec![], vec![]));
        assert_eq!(crash_plan(one, "photon.zip", "b2"), (vec![], vec![]));
        // A second crash with another companion narrows it to the program in both.
        let two = format!("{one}b1\tphoton.zip\tgbuffers_water,deferred\n");
        assert_eq!(plan(&two), (vec!["gbuffers_water".into()], vec![]));
        // A crash with one program names it for good; the first time it is built carefully.
        let solo = format!("{two}b1\tphoton.zip\tdeferred4\n");
        assert_eq!(
            plan(&solo),
            (vec!["deferred4".into(), "gbuffers_water".into()], vec![])
        );
        // The same program alone twice: it is left out.
        let again = format!("{solo}b1\tphoton.zip\tdeferred4\n");
        assert_eq!(
            plan(&again),
            (vec!["gbuffers_water".into()], vec!["deferred4".into()])
        );
    }
}

#[cfg(test)]
mod shadow_rate_tests {
    use super::auto_shadow_rate;

    #[test]
    fn automatic_quality_reuses_shadows_only_when_it_had_to_step_down() {
        // The player's own choice always stands.
        assert_eq!(auto_shadow_rate(5, true, 10), 5);
        assert_eq!(auto_shadow_rate(30, false, 0), 30);
        // Automatic quality off, or not stepped down: every frame.
        assert_eq!(auto_shadow_rate(0, false, 10), 0);
        assert_eq!(auto_shadow_rate(0, true, 2), 0);
        // The deeper it stepped, the fewer updates.
        assert_eq!(auto_shadow_rate(0, true, 3), 20);
        assert_eq!(auto_shadow_rate(0, true, 6), 15);
        assert_eq!(auto_shadow_rate(0, true, 10), 10);
    }
}

#[cfg(test)]
mod compat_tests {
    use super::{Compat, parse_compat};

    #[test]
    fn a_rule_file_is_read_and_what_is_off_the_scale_is_left_out() {
        let c = parse_compat(
            r#"{"rules":["a","b"],"api_first":"vulkan","no_flat":true,"pack_threads":99}"#,
        );
        assert_eq!(
            c,
            Compat {
                rules: vec!["a".into(), "b".into()],
                api_first: "vulkan".into(),
                no_flat: true,
                pack_threads: 8
            }
        );
        let odd = parse_compat(r#"{"api_first":"directx","pack_threads":-3,"no_flat":"yes"}"#);
        assert_eq!(odd, Compat::default());
        assert_eq!(parse_compat("not json"), Compat::default());
        assert_eq!(parse_compat("{}"), Compat::default());
    }
}

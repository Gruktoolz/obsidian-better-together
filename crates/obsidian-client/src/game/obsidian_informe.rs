//! Obsidian (module `reportes`): the frame rate the launcher's reports carry. Each second the game
//! writes `diagnostics/performance.json` in its folder (frames per second, the 95th percentile of
//! the frame times, what was on screen, the backend and GPU); the launcher reads the last one of
//! the attempt. Before this nothing wrote it, and the 200 beta.2 reports had no FPS at all.
use super::*;

/// The frame times (ms) of the current second.
static TIEMPOS: std::sync::Mutex<Vec<f32>> = std::sync::Mutex::new(Vec::new());
static ULTIMO: std::sync::Mutex<Option<Instant>> = std::sync::Mutex::new(None);

/// The frame times (ms) of the measured window (`obsidian_medicion.rs`), while it is open.
static VENTANA: std::sync::Mutex<Option<Vec<f32>>> = std::sync::Mutex::new(None);

/// Opens (`true`) or closes (`false`) the measured window; closing returns its frame times.
pub(super) fn ventana(abrir: bool) -> Vec<f32> {
    let Ok(mut w) = VENTANA.lock() else { return Vec::new() };
    if abrir {
        *w = Some(Vec::new());
        Vec::new()
    } else {
        w.take().unwrap_or_default()
    }
}

/// p50, p95 and p99 of `times` (ms); none for an empty window.
pub(super) fn percentiles(times: &mut [f32]) -> Option<[f32; 3]> {
    if times.is_empty() {
        return None;
    }
    times.sort_by(f32::total_cmp);
    let at = |q: f32| times[((times.len() as f32 * q).ceil() as usize).clamp(1, times.len()) - 1];
    Some([at(0.5), at(0.95), at(0.99)])
}

/// Once a frame.
pub(super) fn fotograma() {
    let now = Instant::now();
    let Ok(mut last) = ULTIMO.lock() else { return };
    if let Some(before) = last.replace(now) {
        let ms = now.duration_since(before).as_secs_f32() * 1000.0;
        if let Ok(mut times) = TIEMPOS.lock()
            && times.len() < 2000
        {
            times.push(ms);
        }
        if let Ok(mut w) = VENTANA.lock()
            && let Some(w) = w.as_mut()
            && w.len() < 5000
        {
            w.push(ms);
        }
    }
}

/// The 95th percentile of `times` (ms); none for an empty second.
fn p95(times: &mut [f32]) -> Option<f32> {
    if times.is_empty() {
        return None;
    }
    times.sort_by(f32::total_cmp);
    let i = ((times.len() as f32 * 0.95).ceil() as usize).clamp(1, times.len()) - 1;
    Some(times[i])
}

/// A pack's identity from its contents (not its dates, which differ on every phone): the SHA-256 of the file, or of the
/// folder's files by sorted relative path and bytes. Capped at 256 MiB; a bigger pack is named without a hash.
fn identidad_pack(name: &str) -> serde_json::Value {
    use sha2::{Digest, Sha256};
    fn archivos(dir: &std::path::Path, out: &mut Vec<std::path::PathBuf>) {
        let Ok(rd) = std::fs::read_dir(dir) else { return };
        for e in rd.flatten() {
            let p = e.path();
            if p.is_dir() {
                archivos(&p, out);
            } else {
                out.push(p);
            }
        }
    }
    let path = Game::shader_packs_dir().join(name);
    let mut files = Vec::new();
    let kind = if path.is_dir() {
        archivos(&path, &mut files);
        files.sort();
        "dir"
    } else {
        files.push(path.clone());
        "file"
    };
    let bytes: u64 = files.iter().filter_map(|f| std::fs::metadata(f).ok()).map(|m| m.len()).sum();
    let sha256 = (bytes <= 256 * 1024 * 1024).then(|| {
        let mut hasher = Sha256::new();
        for f in &files {
            if kind == "dir" {
                hasher.update(f.strip_prefix(&path).unwrap_or(f).to_string_lossy().as_bytes());
            }
            if let Ok(data) = std::fs::read(f) {
                hasher.update(&data);
            }
        }
        hasher.finalize().iter().map(|b| format!("{b:02x}")).collect::<String>()
    });
    let manifest = obsidian_shader_api::Pack::read_manifest(&path).ok();
    serde_json::json!({
        "name": name, "kind": kind, "files": files.len(), "bytes": bytes, "sha256": sha256,
        "manifest_id": manifest.as_ref().map(|m| m.id.clone()),
        "manifest_version": manifest.as_ref().map(|m| m.version.clone()),
        "options": super::shader_packs::chosen_shader_options(name),
    })
}

impl Game<'_> {
    /// Once a second (with the FPS counter).
    pub(super) fn obs_informe_segundo(&self) {
        let mut times = TIEMPOS.lock().map(|mut t| std::mem::take(&mut *t)).unwrap_or_default();
        let stage = if self.screen == Screen::Playing && self.player.is_some() {
            "playing"
        } else {
            "menu"
        };
        // obsidian:hook reportes
        // obsidian:hook reportes - which shader pack is active: hashed once per pack, in its own thread.
        static PACK: std::sync::Mutex<Option<String>> = std::sync::Mutex::new(None);
        let pack = self.settings.obsidian.shader_pack.clone();
        if !pack.is_empty()
            && let Ok(mut seen) = PACK.lock()
            && seen.as_deref() != Some(pack.as_str())
        {
            *seen = Some(pack.clone());
            let h = &self.settings.obsidian;
            obsidian_client::phone::note_resources(serde_json::json!({
                "resource_packs": self.settings.resource_packs, "shader_auto": h.shader_auto,
                "fxaa": h.fxaa, "taa": h.taa, "upscaling": h.upscaling.ratio(),
            }));
            let _ = std::thread::Builder::new().name("obsidian-pack-id".into()).spawn(move || {
                obsidian_client::phone::note_shader_pack(identidad_pack(&pack));
            });
        }
        let (backend, gpu, driver) = obsidian_client::phone::adapter().unwrap_or_default();
        let now_ms = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map_or(0, |d| d.as_millis() as u64);
        let record = serde_json::json!({
            "timestamp_ms": now_ms,
            "window_ms": 1000,
            "fps": format!("{:.1}", self.fps),
            "p95_frame_ms": p95(&mut times).map(|v| format!("{v:.1}")),
            "stage": stage,
            "shader_pack": self.settings.obsidian.shader_pack,
            "render_distance": self.settings.render_distance,
            "context": { "backend": backend, "gpu": gpu, "driver": driver },
        });
        let dir = obsidian_client::logging::game_home().join("diagnostics");
        let _ = std::fs::create_dir_all(&dir);
        let tmp = dir.join("performance.json.tmp");
        if std::fs::write(&tmp, record.to_string()).is_ok() {
            let _ = std::fs::rename(&tmp, dir.join("performance.json"));
        }
        // The GPU profile changes rarely (a pass sample, a failed pack): written every 10 s.
        static PERFIL: std::sync::Mutex<Option<Instant>> = std::sync::Mutex::new(None);
        if let Ok(mut at) = PERFIL.lock()
            && at.is_none_or(|t| t.elapsed() >= Duration::from_secs(10))
        {
            *at = Some(Instant::now());
            let tmp = dir.join("gpu-profile.json.tmp");
            if std::fs::write(&tmp, obsidian_client::phone::gpu_profile().to_string()).is_ok() {
                let _ = std::fs::rename(&tmp, dir.join("gpu-profile.json"));
                // With the measurement on (`OBSIDIAN_GPU_PASSES=1`, a debug switch) a copy goes where adb can read it.
                #[cfg(target_os = "android")]
                if std::env::var("OBSIDIAN_GPU_PASSES").is_ok_and(|v| v == "1")
                    && let Some(ext) = obsidian_client::android::external_files_dir()
                {
                    let _ = std::fs::copy(dir.join("gpu-profile.json"), ext.join("gpu-profile.json"));
                    let _ = std::fs::copy(dir.join("performance.json"), ext.join("performance.json"));
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn p95_de_un_segundo() {
        let mut t: Vec<f32> = (1..=100).map(|v| v as f32).collect();
        assert_eq!(super::p95(&mut t), Some(95.0));
        assert_eq!(super::p95(&mut []), None);
        assert_eq!(super::p95(&mut [16.0]), Some(16.0));
    }
}

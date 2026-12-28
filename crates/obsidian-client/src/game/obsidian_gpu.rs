//! Obsidian (compat-gpu): on a phone, when Vulkan cannot open the renderer, the game retries on
//! OpenGL ES in the same session instead of closing. A driver that fails to link a pipeline loses
//! the device, and wgpu panics on the next buffer it fills (beta.2: Adreno 720 and 740, the same
//! phone five times in a row). The choice is remembered in `vulkan-failed` in the game's folder;
//! the launcher removes it after an update, so a newer build or driver tries Vulkan again.
use super::Result;
use obsidian_client::graphics::GraphicsApi;

/// The marker that sends the next starts to OpenGL ES.
fn marker() -> std::path::PathBuf {
    obsidian_client::logging::game_home().join("vulkan-failed")
}

/// The marker that keeps flat draws off on OpenGL ES (it opened only without them).
fn flat_marker() -> std::path::PathBuf {
    obsidian_client::logging::game_home().join("gl-no-flat")
}

/// Whether an error opening the renderer is the driver's (a lost device, a failed pipeline),
/// which another API can get past, rather than the resources' (an atlas too large, a missing file).
fn driver_failure(message: &str) -> bool {
    let m = message.to_ascii_lowercase();
    m.contains("lost") || m.contains("pipeline") || m.contains("mapped range") || m.contains("vulkan")
}

/// GPUs whose Vulkan driver is known broken: PowerVR Rogue (GE8300/GE8320/GE8322 and the rest of
/// Series 8XE), whose driver Imagination's own forum calls incomplete and on which Unreal never
/// enables Vulkan. The newer PowerVR (B-Series "BXM", D-Series) keep Vulkan.
fn vulkan_unsupported(name: &str) -> bool {
    let n = name.to_ascii_lowercase();
    n.contains("powervr rogue") || (n.contains("powervr") && n.contains(" ge8"))
}

/// The name of the phone's Vulkan GPU, asked once and kept in `vulkan-gpu` in the game's folder
/// (an instance alone, no device: a few milliseconds the first time).
fn vulkan_gpu() -> Option<String> {
    let file = obsidian_client::logging::game_home().join("vulkan-gpu");
    if let Ok(name) = std::fs::read_to_string(&file) {
        return Some(name.trim().to_owned()).filter(|n| !n.is_empty());
    }
    let mut descriptor = wgpu::InstanceDescriptor::new_without_display_handle();
    descriptor.backends = wgpu::Backends::VULKAN;
    let instance = wgpu::Instance::new(descriptor);
    let adapters = pollster::block_on(instance.enumerate_adapters(wgpu::Backends::VULKAN));
    let name = adapters.first()?.get_info().name;
    let _ = std::fs::write(&file, &name);
    Some(name)
}

/// `open` with `api`; on Android a driver failure retries on the other API (Vulkan on OpenGL ES, OpenGL ES on Vulkan).
pub(super) fn open_renderer<T>(
    api: GraphicsApi,
    mut open: impl FnMut(GraphicsApi) -> Result<T>,
) -> Result<T> {
    if !cfg!(target_os = "android") || api == GraphicsApi::Vulkan {
        return open(api);
    }
    // A rule of the remote compatibility list (`phone::compat`, from `compat-active.json`) may say which API goes first.
    // obsidian:hook usuarios
    let rule_api = obsidian_client::phone::compat().api_first.as_str();
    let vulkan_gpu = vulkan_gpu();
    let powervr_rogue = vulkan_gpu.as_deref().is_some_and(vulkan_unsupported);
    if powervr_rogue && api == GraphicsApi::Auto && !marker().exists() {
        let name = vulkan_gpu.unwrap_or_default();
        log::info!("Obsidian: {name} runs on OpenGL ES (its Vulkan driver is incomplete)");
        // obsidian:hook reportes
        obsidian_client::phone::note_fallback(&format!("{name}: OpenGL ES, its Vulkan driver is incomplete")); // obsidian:hook reportes
    }
    // Which API goes first, and why (the report says it: a phone that is on OpenGL ES with no word of why
    // is one whose Vulkan failed in an earlier session, or whose player chose it).
    let why = match api {
        GraphicsApi::OpenGl => Some("the API is set to OpenGL ES".to_owned()),
        GraphicsApi::Auto if rule_api == "gl" => Some("a compatibility rule asks for OpenGL ES first".to_owned()),
        // A rule that asks for Vulkan first outranks the marker an earlier start left: the Auto path below tries Vulkan.
        GraphicsApi::Auto if rule_api == "vulkan" && !powervr_rogue => None,
        GraphicsApi::Auto if marker().exists() => Some(format!(
            "an earlier start left `vulkan-failed`: {}",
            std::fs::read_to_string(marker()).unwrap_or_default().trim()
        )),
        GraphicsApi::Auto if powervr_rogue => Some("PowerVR Rogue has no usable Vulkan".to_owned()),
        _ => None,
    };
    if let Some(why) = why {
        obsidian_client::phone::note_fallback(&format!("OpenGL ES first: {why}")); // obsidian:hook reportes
        if powervr_rogue {
            return open(GraphicsApi::OpenGl);
        }
        // A phone that opened only without flat draws keeps doing so (`gl-no-flat`, removed by the launcher on an update).
        if flat_marker().exists() {
            obsidian_client::phone::forbid_flat();
        }
        // OpenGL ES can fail too (Adreno 642L: the terrain program does not link): first again without flat draws
        // (the pulled terrain programs read storage buffers in the vertex shader), then the other API.
        let first = match crate::crash::contain(|| open(GraphicsApi::OpenGl)) {
            Ok(Ok(renderer)) => return Ok(renderer),
            Ok(Err(e)) if !driver_failure(&e.to_string()) => return Err(e),
            Ok(Err(e)) => e.to_string(),
            Err(panic) => panic,
        };
        let mut reason = first.clone();
        if !obsidian_client::phone::flat_forbidden() {
            log::warn!("Obsidian: OpenGL ES could not open the renderer ({first}); retrying without flat draws");
            obsidian_client::phone::forbid_flat();
            match crate::crash::contain(|| open(GraphicsApi::OpenGl)) {
                Ok(Ok(renderer)) => {
                    obsidian_client::phone::note_fallback(&format!("OpenGL ES opened only without flat draws; first try: {first}")); // obsidian:hook reportes
                    let _ = std::fs::write(flat_marker(), &first);
                    return Ok(renderer);
                }
                Ok(Err(e)) if !driver_failure(&e.to_string()) => return Err(e),
                Ok(Err(e)) => reason = e.to_string(),
                Err(panic) => reason = panic,
            }
        }
        log::warn!("Obsidian: OpenGL ES could not open the renderer ({reason}); retrying on Vulkan");
        obsidian_client::phone::note_fallback(&format!("OpenGL ES failed, Vulkan: {reason}")); // obsidian:hook reportes
        return open(GraphicsApi::Vulkan);
    }
    let reason = match crate::crash::contain(|| open(GraphicsApi::Auto)) {
        Ok(Ok(renderer)) => return Ok(renderer),
        Ok(Err(e)) if !driver_failure(&e.to_string()) => return Err(e),
        Ok(Err(e)) => e.to_string(),
        Err(panic) => panic,
    };
    log::warn!("Obsidian: Vulkan could not open the renderer ({reason}); retrying on OpenGL ES");
    obsidian_client::phone::note_fallback(&format!("Vulkan failed, OpenGL ES: {reason}")); // obsidian:hook reportes
    let _ = std::fs::write(marker(), &reason);
    open(GraphicsApi::OpenGl)
}

#[cfg(test)]
mod tests {
    use super::driver_failure;

    #[test]
    fn only_driver_failures_switch_api() {
        assert!(driver_failure("the graphics device was lost"));
        assert!(driver_failure(
            "Failed to get mapped range for buffer created with mapped_at_creation"
        ));
        assert!(!driver_failure(
            "the shared atlas is 4096x6144; this GPU allows 4096x4096"
        ));
        assert!(!driver_failure("missing facts.json"));
    }

    #[test]
    fn old_powervr_skips_vulkan() {
        use super::vulkan_unsupported;
        assert!(vulkan_unsupported("PowerVR Rogue GE8320"));
        assert!(vulkan_unsupported("PowerVR GE8322"));
        assert!(!vulkan_unsupported("PowerVR B-Series BXM-8-256"));
        assert!(!vulkan_unsupported("Mali-G52 MC2"));
        assert!(!vulkan_unsupported("Adreno (TM) 610"));
    }
}

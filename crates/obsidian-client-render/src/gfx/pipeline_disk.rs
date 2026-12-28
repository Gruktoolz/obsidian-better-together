//! Obsidian (module `arranque-rapido`): the driver's compiled pipelines kept on disk between
//! runs. On a phone's Vulkan driver the first renderer compiles every pipeline from scratch
//! (4 s on a Mali-G57, each start); with the driver's own cache saved to a file the next start
//! reads them back. Android only; where the device lacks `PIPELINE_CACHE` nothing changes.
use std::path::PathBuf;

/// The feature to request on `adapter`, if this build uses the disk cache there.
pub(super) fn features(adapter: &wgpu::Adapter) -> wgpu::Features {
    if cfg!(target_os = "android")
        && adapter.get_info().backend == wgpu::Backend::Vulkan
        && !unreliable_cache(adapter.get_info().vendor, &adapter.get_info().name)
    {
        adapter.features() & wgpu::Features::PIPELINE_CACHE
    } else {
        wgpu::Features::empty()
    }
}

/// The open cache, its file and the bytes it held when read or last saved, for the pipelines
/// that are not made through `Reuse` (a native shader pack's).
static SHARED: std::sync::Mutex<Option<(wgpu::PipelineCache, PathBuf, usize)>> =
    std::sync::Mutex::new(None);

/// The driver's pipeline cache for a pipeline made outside `Reuse` (`None` where there is none).
pub(super) fn shared() -> Option<wgpu::PipelineCache> {
    SHARED
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .as_ref()
        .map(|(cache, _, _)| cache.clone())
}

/// Saves the shared cache when it grew: call it after a shader pack built its pipelines, so
/// the next start reads them instead of compiling them again.
pub(super) fn save_shared() {
    let mut shared = SHARED
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    let Some((cache, path, loaded)) = shared.as_mut() else {
        return;
    };
    let Some(data) = cache.get_data() else {
        return;
    };
    if data.len() <= *loaded {
        return;
    }
    let tmp = path.with_extension("tmp");
    let written = path
        .parent()
        .map_or(Ok(()), std::fs::create_dir_all)
        .and_then(|()| std::fs::write(&tmp, &data))
        .and_then(|()| std::fs::rename(&tmp, &*path));
    match written {
        Ok(()) => {
            *loaded = data.len();
            log::info!(
                "Obsidian renderer: pipeline cache saved ({} bytes, shader pack)",
                data.len()
            );
        }
        Err(e) => log::warn!("Obsidian renderer: pipeline cache not saved: {e}"),
    }
}

/// A device's pipeline cache and the file it is saved to.
pub(super) struct Disk {
    cache: wgpu::PipelineCache,
    path: PathBuf,
    loaded: usize,
}

impl Disk {
    /// The cache of `device`, loaded from its file when the driver still accepts that.
    pub(super) fn open(device: &wgpu::Device, info: &wgpu::AdapterInfo) -> Option<Self> {
        if !device.features().contains(wgpu::Features::PIPELINE_CACHE) {
            return None;
        }
        let key = wgpu::util::pipeline_cache_key(info)?;
        let path = crate::logging::game_home()
            .join("cache")
            .join(format!("{key}.bin"));
        let data = std::fs::read(&path).ok();
        let started = std::time::Instant::now();
        let cache = obsidian_hdr::pipeline_cache(device, data.as_deref());
        log::info!(
            "Obsidian renderer: pipeline cache {} ({} bytes read in {} ms)",
            if data.is_some() { "loaded" } else { "empty" },
            data.as_ref().map_or(0, Vec::len),
            started.elapsed().as_millis()
        );
        let loaded = data.map_or(0, |d| d.len());
        // obsidian:hook arranque-rapido — shader packs' pipelines (native_*.rs) share this cache.
        *SHARED
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner) =
            Some((cache.clone(), path.clone(), loaded));
        Some(Self {
            cache,
            path,
            loaded,
        })
    }

    pub(super) fn cache(&self) -> &wgpu::PipelineCache {
        &self.cache
    }

    /// Writes the cache when it grew since it was loaded or last saved.
    pub(super) fn save(&mut self) {
        let Some(data) = self.cache.get_data() else {
            return;
        };
        if data.len() <= self.loaded {
            return;
        }
        let started = std::time::Instant::now();
        let written = self
            .path
            .parent()
            .map_or(Ok(()), std::fs::create_dir_all)
            .and_then(|()| {
                let tmp = self.path.with_extension("tmp");
                std::fs::write(&tmp, &data)?;
                std::fs::rename(&tmp, &self.path)
            });
        match written {
            Ok(()) => {
                self.loaded = data.len();
                log::info!(
                    "Obsidian renderer: pipeline cache saved ({} bytes in {} ms)",
                    data.len(),
                    started.elapsed().as_millis()
                );
            }
            Err(e) => log::warn!("Obsidian renderer: pipeline cache not saved: {e}"),
        }
    }
}

/// Samsung's Xclipse (AMD RDNA in Exynos phones) returns incomplete data from
/// `vkGetPipelineCacheData`; reading it back at the next start can fail inside the driver. Dawn
/// turns the cache off there too. Those phones compile their pipelines each start instead.
fn unreliable_cache(vendor: u32, name: &str) -> bool {
    vendor == 0x144d || name.to_ascii_lowercase().contains("xclipse")
}

#[cfg(test)]
mod tests {
    #[test]
    fn xclipse_keeps_no_cache() {
        assert!(super::unreliable_cache(0x144d, "Samsung Xclipse 940"));
        assert!(super::unreliable_cache(0, "Xclipse 920"));
        assert!(!super::unreliable_cache(0x5143, "Adreno (TM) 740"));
        assert!(!super::unreliable_cache(0x13b5, "Mali-G57 MC2"));
    }
}

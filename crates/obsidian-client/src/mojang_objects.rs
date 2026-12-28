//! Mojang's asset objects fetched the first time the game needs them.
//!
//! The Android install downloads only what a first session uses; music, jukebox
//! songs and languages other than the chosen one are listed in the resource
//! root's `asset-index.json` (Mojang's own index) but left on Mojang's servers.
//! When a listed file is missing, it is fetched from
//! `resources.download.minecraft.net` by its SHA-1, checked, stored once in the
//! shared object store (`<root>/.objects`, the `assets/objects` folder the
//! launcher shares with the 1.8.9 engine) and linked into place. Without that
//! store the file is written in place. Desktop resource folders are complete,
//! so this only ever runs on Android.
use std::{
    collections::HashMap,
    path::{Path, PathBuf},
    sync::{Arc, Mutex, OnceLock},
};

type Index = Arc<HashMap<String, (String, u64)>>;

/// One parsed index per resource root (normally exactly one).
fn index(root: &Path) -> Option<Index> {
    static CACHE: OnceLock<Mutex<HashMap<PathBuf, Option<Index>>>> = OnceLock::new();
    let mut cache = CACHE
        .get_or_init(Default::default)
        .lock()
        .unwrap_or_else(|e| e.into_inner());
    cache
        .entry(root.to_path_buf())
        .or_insert_with(|| {
            let bytes = std::fs::read(root.join("asset-index.json")).ok()?;
            let value: serde_json::Value = serde_json::from_slice(&bytes).ok()?;
            let objects = value["objects"].as_object()?;
            let map = objects
                .iter()
                .filter_map(|(name, object)| {
                    let hash = object["hash"].as_str()?;
                    let valid = hash.len() == 40 && hash.bytes().all(|b| b.is_ascii_hexdigit());
                    let size = object["size"].as_u64()?;
                    valid.then(|| (name.clone(), (hash.to_owned(), size)))
                })
                .collect();
            Some(Arc::new(map))
        })
        .clone()
}

/// Whether `name` (an index key such as `minecraft/lang/fr_fr.json`, the path
/// under `assets/`) can be fetched on demand for this root.
pub fn listed(root: &Path, name: &str) -> bool {
    cfg!(target_os = "android") && index(root).is_some_and(|index| index.contains_key(name))
}

/// Makes `<root>/assets/<name>` present, downloading it when the index lists it.
/// Blocks the calling thread for the download; returns whether the file exists.
pub fn ensure(root: &Path, name: &str) -> bool {
    let target = root.join("assets").join(name);
    if target.is_file() {
        return true;
    }
    if !listed(root, name) || name.split('/').any(|part| part.is_empty() || part == "..") {
        return false;
    }
    // One download at a time: these are rare (a new song, a new language).
    static BUSY: Mutex<()> = Mutex::new(());
    let _busy = BUSY.lock().unwrap_or_else(|e| e.into_inner());
    if target.is_file() {
        return true;
    }
    match fetch(root, name, &target) {
        Ok(()) => true,
        Err(error) => {
            eprintln!("Obsidian: no se pudo descargar {name} de Mojang: {error}");
            false
        }
    }
}

fn fetch(root: &Path, name: &str, target: &Path) -> Result<(), String> {
    let (hash, size) = index(root)
        .and_then(|index| index.get(name).cloned())
        .ok_or("not listed")?;
    let store = root.join(".objects");
    let object = if store.is_dir() {
        store.join(&hash[..2]).join(&hash)
    } else {
        target.to_path_buf()
    };
    if !object.is_file() || !matches_hash(&object, &hash, size) {
        let url = format!(
            "https://resources.download.minecraft.net/{}/{hash}",
            &hash[..2]
        );
        let response = ureq::get(&url)
            .timeout(std::time::Duration::from_secs(60))
            .call()
            .map_err(|e| e.to_string())?;
        let mut bytes = Vec::with_capacity(size as usize);
        std::io::Read::read_to_end(
            &mut std::io::Read::take(response.into_reader(), size + 1),
            &mut bytes,
        )
        .map_err(|e| e.to_string())?;
        if bytes.len() as u64 != size || sha1_hex(&bytes) != hash {
            return Err("el archivo no coincide con el índice de Mojang".into());
        }
        let parent = object.parent().ok_or("bad path")?;
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        let partial = object.with_extension("part");
        std::fs::write(&partial, &bytes).map_err(|e| e.to_string())?;
        std::fs::rename(&partial, &object).map_err(|e| e.to_string())?;
    }
    if object != target {
        std::fs::create_dir_all(target.parent().ok_or("bad path")?).map_err(|e| e.to_string())?;
        link(&object, target).map_err(|e| e.to_string())?;
    }
    Ok(())
}

fn matches_hash(path: &Path, hash: &str, size: u64) -> bool {
    std::fs::read(path).is_ok_and(|bytes| bytes.len() as u64 == size && sha1_hex(&bytes) == hash)
}

fn sha1_hex(bytes: &[u8]) -> String {
    use sha1::Digest;
    sha1::Sha1::digest(bytes)
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect()
}

#[cfg(unix)]
fn link(object: &Path, target: &Path) -> std::io::Result<()> {
    let _ = std::fs::remove_file(target);
    std::os::unix::fs::symlink(object, target)
}
#[cfg(not(unix))]
fn link(object: &Path, target: &Path) -> std::io::Result<()> {
    std::fs::copy(object, target).map(drop)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn present_files_need_no_index_and_unlisted_ones_are_never_fetched() {
        let root = std::env::temp_dir().join(format!("mojang-objects-{}", std::process::id()));
        std::fs::create_dir_all(root.join("assets/minecraft/lang")).unwrap();
        std::fs::write(root.join("assets/minecraft/lang/en_us.json"), "{}").unwrap();
        assert!(ensure(&root, "minecraft/lang/en_us.json"));
        // No asset-index.json: nothing is listed, nothing downloads.
        assert!(!ensure(&root, "minecraft/lang/fr_fr.json"));
        assert!(!listed(&root, "minecraft/lang/fr_fr.json"));
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn sha1_matches_mojangs_hex_form() {
        assert_eq!(sha1_hex(b"abc"), "a9993e364706816aba3e25717850c26c9cd0d89d");
    }
}

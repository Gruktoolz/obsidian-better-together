//! Android storage and instance root resolution.
//!
//! Preserves the contract for launcher instance isolation:
//! - `active-instance.json` schema 1 pointer
//! - Fallback to `app_data/game` on missing pointer, corrupt JSON, invalid schema/UUID, or symlinks
//! - Valid UUID maps to `app_data/game-instances/<id>`

use std::path::{Path, PathBuf};

/// Resolve the launcher-selected ID to a private root. The pointer never
/// supplies a path, so corrupted metadata cannot redirect the native process.
pub(super) fn selected_instance_home(app_data: &Path) -> PathBuf {
    let default_home = app_data.join("game");
    let pointer = app_data.join("active-instance.json");
    let id = std::fs::read(pointer)
        .ok()
        .and_then(|bytes| serde_json::from_slice::<serde_json::Value>(&bytes).ok())
        .filter(|json| json.get("schema").and_then(serde_json::Value::as_u64) == Some(1))
        .and_then(|json| {
            json.get("id")
                .and_then(serde_json::Value::as_str)
                .map(str::to_owned)
        });
    let Some(id) = id else {
        return default_home;
    };
    if id == "default" {
        return default_home;
    }
    if !valid_instance_id(&id) {
        log::warn!("Obsidian: instancia activa inválida; se conserva la predeterminada");
        return default_home;
    }
    let instances_root = app_data.join("game-instances");
    if std::fs::symlink_metadata(&instances_root)
        .is_ok_and(|metadata| metadata.file_type().is_symlink())
    {
        log::warn!("Obsidian: la raíz de instancias es un enlace; se conserva la predeterminada");
        return default_home;
    }
    let home = instances_root.join(id);
    if std::fs::symlink_metadata(&home).is_ok_and(|metadata| metadata.file_type().is_symlink()) {
        log::warn!("Obsidian: la instancia activa es un enlace; se conserva la predeterminada");
        return default_home;
    }
    home
}

fn valid_instance_id(id: &str) -> bool {
    let bytes = id.as_bytes();
    bytes.len() == 36
        && [8, 13, 18, 23]
            .into_iter()
            .all(|index| bytes[index] == b'-')
        && bytes.iter().enumerate().all(|(index, byte)| {
            [8, 13, 18, 23].contains(&index)
                || byte.is_ascii_digit()
                || (b'a'..=b'f').contains(byte)
        })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_valid_instance_id() {
        assert!(valid_instance_id("550e8400-e29b-41d4-a716-446655440000"));
        assert!(!valid_instance_id("default"));
        assert!(!valid_instance_id("550e8400-e29b-41d4-a716-44665544000g")); // non-hex
        assert!(!valid_instance_id("550e8400-e29b-41d4-a716")); // too short
        assert!(!valid_instance_id("550e8400e29b41d4a7164466554400001234")); // missing dashes
        assert!(!valid_instance_id("../../../etc/passwd"));
    }

    #[test]
    fn test_selected_instance_home_default_when_missing() {
        let temp = std::env::temp_dir().join(format!("obsidian-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&temp);
        std::fs::create_dir_all(&temp).unwrap();
        let home = selected_instance_home(&temp);
        assert_eq!(home, temp.join("game"));
        let _ = std::fs::remove_dir_all(&temp);
    }

    #[test]
    fn test_selected_instance_home_valid_uuid() {
        let temp = std::env::temp_dir().join(format!("obsidian-test-valid-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&temp);
        std::fs::create_dir_all(&temp).unwrap();
        let active_instance = temp.join("active-instance.json");
        std::fs::write(
            &active_instance,
            r#"{"schema":1,"id":"550e8400-e29b-41d4-a716-446655440000"}"#,
        )
        .unwrap();
        let home = selected_instance_home(&temp);
        assert_eq!(
            home,
            temp.join("game-instances/550e8400-e29b-41d4-a716-446655440000")
        );
        let _ = std::fs::remove_dir_all(&temp);
    }

    #[test]
    fn test_selected_instance_home_invalid_schema() {
        let temp =
            std::env::temp_dir().join(format!("obsidian-test-schema-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&temp);
        std::fs::create_dir_all(&temp).unwrap();
        let active_instance = temp.join("active-instance.json");
        std::fs::write(
            &active_instance,
            r#"{"schema":2,"id":"550e8400-e29b-41d4-a716-446655440000"}"#,
        )
        .unwrap();
        let home = selected_instance_home(&temp);
        assert_eq!(home, temp.join("game"));
        let _ = std::fs::remove_dir_all(&temp);
    }
}

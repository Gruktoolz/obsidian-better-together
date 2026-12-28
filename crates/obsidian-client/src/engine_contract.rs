//! Metadata for the one engine bundled in this build, not a version loader.
use obsidian_core::version;
use serde_json::{Value, json};

/// obsidian-prepare's `SCHEMA` and `OUTPUT_VERSION` (crates/obsidian-prepare/src/lib.rs); keep in step.
pub const PREPARED_SCHEMA: u32 = 7;
pub const PREPARER_OUTPUT_VERSION: u32 = 4;
pub const MINECRAFT_VERSION: &str = version::VERSION_ID;
const CONTRACT_SCHEMA: u32 = 1;

/// Build identity is diagnostic, not a compatibility promise or a source hash.
pub fn current() -> Value {
    json!({
        "schema": CONTRACT_SCHEMA,
        "engine_build": option_env!("OBSIDIAN_BUILD_ID").unwrap_or("unidentified"),
        "minecraft": version::VERSION_ID,
        "protocol": version::PROTOCOL_VERSION,
        "data_version": version::DATA_VERSION,
        "resource_pack_format": [version::RESOURCE_PACK_FORMAT.0, version::RESOURCE_PACK_FORMAT.1],
        "data_pack_format": [version::DATA_PACK_FORMAT.0, version::DATA_PACK_FORMAT.1],
        "prepared_schema": PREPARED_SCHEMA,
        "preparer_output_version": PREPARER_OUTPUT_VERSION,
        "mod_format": "content-and-native",
        "mod_api_level": obsidian_mods::api_level::LEVEL,
        "mod_runtime": true,
        "shader_manifest_schema": obsidian_shader_api::manifest::SCHEMA,
        "shader_api": obsidian_shader_api::manifest::API,
    })
}

/// An explicit requirement must be understood in full. Older instances with no
/// engine metadata are checked against their existing Minecraft version instead.
pub fn validate_requirements(required: &Value) -> Result<(), String> {
    let expected = current();
    let object = required
        .as_object()
        .ok_or("El contrato del motor no es un objeto válido.")?;
    if object.keys().any(|key| expected.get(key).is_none()) {
        return Err("El contrato solicita capacidades de motor desconocidas.".into());
    }
    for (key, value) in expected.as_object().expect("engine object") {
        let provided = required
            .get(key)
            .ok_or_else(|| format!("Falta {key} en el contrato del motor."))?;
        let compatible = match key.as_str() {
            // Output/build identity changes need not change simulation or instance compatibility.
            "engine_build" => provided.is_string(),
            "preparer_output_version" => provided.as_u64().is_some(),
            "mod_api_level" => provided
                .as_u64()
                .zip(value.as_u64())
                .is_some_and(|(need, have)| need <= have),
            "mod_runtime" => provided
                .as_bool()
                .is_some_and(|need| !need || value.as_bool() == Some(true)),
            _ => provided == value,
        };
        if !compatible {
            return Err(format!(
                "La instancia requiere un contrato incompatible: {key}."
            ));
        }
    }
    Ok(())
}

pub fn validate_resources(manifest: &Value) -> Result<(), String> {
    if manifest.get("schema").and_then(Value::as_u64) != Some(u64::from(PREPARED_SCHEMA)) {
        return Err("La versión del formato de recursos no es compatible con este motor.".into());
    }
    if manifest.get("minecraft").and_then(Value::as_str) != Some(MINECRAFT_VERSION) {
        return Err(format!(
            "Este motor necesita recursos de Minecraft {MINECRAFT_VERSION}."
        ));
    }
    // Existing schema-7 manifests do not carry output_version. Preserve that legacy contract.
    if let Some(output) = manifest.get("output_version")
        && output.as_u64() != Some(u64::from(PREPARER_OUTPUT_VERSION))
    {
        return Err("La salida del preparador de recursos no es compatible.".into());
    }
    Ok(())
}

/// Shared by the JNI preflight and tests; never writes resources or instance data.
pub fn evaluate(request: &Value) -> Value {
    let check = || -> Result<(), String> {
        let instance = request
            .get("instance")
            .ok_or("Faltan los metadatos de instancia.")?;
        if instance.get("minecraft").and_then(Value::as_str) != Some(MINECRAFT_VERSION) {
            return Err(format!(
                "La instancia no corresponde a Minecraft {MINECRAFT_VERSION}."
            ));
        }
        if let Some(required) = instance.get("engine") {
            validate_requirements(required)?;
        }
        validate_resources(
            request
                .get("resources")
                .ok_or("Falta el manifiesto de recursos.")?,
        )
    };
    match check() {
        Ok(()) => json!({"engine": current()}),
        Err(error) => json!({"error": error}),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn legacy() -> Value {
        json!({"instance": {"minecraft": MINECRAFT_VERSION},
            "resources": {"schema": PREPARED_SCHEMA, "minecraft": MINECRAFT_VERSION}})
    }

    #[test]
    fn descriptor_uses_live_engine_and_api_constants() {
        let value = current();
        assert_eq!(value["minecraft"], version::VERSION_ID);
        assert_eq!(value["protocol"], version::PROTOCOL_VERSION);
        assert_eq!(value["data_version"], version::DATA_VERSION);
        assert_eq!(value["mod_api_level"], obsidian_mods::api_level::LEVEL);
        assert_eq!(value["mod_runtime"], cfg!(feature = "mods"));
        assert_eq!(value["shader_api"], obsidian_shader_api::manifest::API);
        let source = include_str!("../../obsidian-prepare/src/lib.rs");
        assert!(
            source
                .lines()
                .any(|line| line == format!("pub const SCHEMA: i64 = {PREPARED_SCHEMA};"))
        );
        assert!(
            source.lines().any(|line| line
                == format!("pub const OUTPUT_VERSION: u32 = {PREPARER_OUTPUT_VERSION};"))
        );
    }

    #[test]
    fn legacy_and_explicit_current_instance_are_accepted_without_mutation() {
        let mut request = legacy();
        let before = request.clone();
        assert!(evaluate(&request).get("error").is_none());
        assert_eq!(request, before);
        request["instance"]["engine"] = current();
        assert!(evaluate(&request).get("error").is_none());
    }

    #[test]
    fn rejects_each_incompatible_contract_field_and_unknown_capabilities() {
        for field in [
            "schema",
            "minecraft",
            "protocol",
            "data_version",
            "resource_pack_format",
            "data_pack_format",
            "prepared_schema",
            "mod_format",
            "shader_manifest_schema",
            "shader_api",
        ] {
            let mut required = current();
            required[field] = json!("unsupported");
            assert!(validate_requirements(&required).is_err(), "{field}");
        }
        let mut required = current();
        required["unknown_capability"] = json!(true);
        assert!(validate_requirements(&required).is_err());
        assert!(validate_requirements(&Value::Null).is_err());
        assert!(validate_requirements(&json!({"schema": 1})).is_err());
    }

    #[test]
    fn compatible_build_updates_and_older_mod_api_are_not_version_loaders() {
        let mut required = current();
        required["engine_build"] = json!("previous-build");
        required["mod_api_level"] = json!(0);
        required["mod_runtime"] = json!(false);
        assert!(validate_requirements(&required).is_ok());
        required["mod_api_level"] = json!(u64::from(obsidian_mods::api_level::LEVEL) + 1);
        assert!(validate_requirements(&required).is_err());
    }

    #[test]
    fn wrong_resources_or_instance_are_rejected_without_mutation() {
        for (group, key) in [
            ("instance", "minecraft"),
            ("resources", "schema"),
            ("resources", "minecraft"),
        ] {
            let mut request = legacy();
            request[group][key] = json!("unsupported");
            let before = request.clone();
            assert!(evaluate(&request).get("error").is_some());
            assert_eq!(request, before);
        }
        let mut request = legacy();
        request["resources"]["output_version"] = json!(PREPARER_OUTPUT_VERSION + 1);
        assert!(evaluate(&request).get("error").is_some());
    }
}

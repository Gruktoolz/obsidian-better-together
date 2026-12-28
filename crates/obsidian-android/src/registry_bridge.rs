use jni::{
    EnvUnowned,
    objects::{JClass, JString},
};
use std::path::Path;

/// Inspect and carry only the data in a Java mod jar. Its JVM bytecode is analyzed, never run.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_checkJavaModJar<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    jar_path: JString<'caller>,
    output_dir: JString<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<JString<'caller>> {
            let result = (|| -> Result<String, String> {
                let jar_path = jar_path.try_to_string(env).map_err(|e| e.to_string())?;
                let output_dir = output_dir.try_to_string(env).map_err(|e| e.to_string())?;
                let check =
                    obsidian_port_pack::check::check(Path::new(&jar_path), Path::new(&output_dir))?;
                serde_json::to_string(&check).map_err(|e| e.to_string())
            })();
            let value = result.unwrap_or_else(|error| {
                format!(
                    "{{\"error\":{}}}",
                    serde_json::to_string(&error).unwrap_or_else(|_| "\"analysis failed\"".into())
                )
            });
            env.new_string(&value)
        })
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_obsidianModApiLevel(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) -> i32 {
    obsidian_mods::api_level::LEVEL as i32
}

/// Verify registry content with the same parser, SHA-256, revocation,
/// manifest and minisign checks used by Obsidian's desktop launcher.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_verifyRegistryFile<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    index_json: JString<'caller>,
    project_id: JString<'caller>,
    version_name: JString<'caller>,
    file_path: JString<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<JString<'caller>> {
            let result = (|| -> Result<&'static str, String> {
                let index_json = index_json.try_to_string(env).map_err(|e| e.to_string())?;
                let project_id = project_id.try_to_string(env).map_err(|e| e.to_string())?;
                let version_name = version_name.try_to_string(env).map_err(|e| e.to_string())?;
                let file_path = file_path.try_to_string(env).map_err(|e| e.to_string())?;
                let index = obsidian_mods::index::Index::parse(&index_json)?;
                let project = index
                    .project(&project_id)
                    .ok_or("project disappeared from registry".to_string())?;
                let version = project
                    .versions
                    .iter()
                    .find(|v| v.version == version_name)
                    .ok_or("version disappeared from registry".to_string())?;
                match obsidian_mods::index::check_file(
                    &index,
                    project,
                    version,
                    Path::new(&file_path),
                )? {
                    obsidian_mods::index::Trust::Verified => Ok("verified"),
                    obsidian_mods::index::Trust::Unsigned => Ok("unsigned"),
                }
            })();
            let value = result
                .map(str::to_owned)
                .unwrap_or_else(|error| format!("error:{error}"));
            env.new_string(&value)
        })
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Describe and validate against the actual compiled engine, not launcher guesses.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_engineContract<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    request: JString<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<JString<'caller>> {
            let result = request
                .try_to_string(env)
                .map_err(|error| error.to_string())
                .and_then(|text| {
                    serde_json::from_str::<serde_json::Value>(&text)
                        .map_err(|error| error.to_string())
                })
                .map(|value| obsidian_client::engine_contract::evaluate(&value))
                .unwrap_or_else(|error| serde_json::json!({"error": error}));
            env.new_string(result.to_string())
        })
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

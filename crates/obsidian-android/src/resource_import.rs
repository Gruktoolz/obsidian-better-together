//! Import a user's prepared resources when Android opens a ZIP with Obsidian.

use std::{
    collections::HashSet,
    ffi::CString,
    fs::{self, File},
    io::{self, Read, Write},
    mem::MaybeUninit,
    os::unix::ffi::OsStrExt,
    path::{Component, Path},
    thread,
    time::{SystemTime, UNIX_EPOCH},
};

use jni::{
    JavaVM,
    objects::{JByteArray, JClass, JObject, JString},
};
use winit::platform::android::activity::AndroidApp;
use zip::ZipArchive;
const MAX_ARCHIVE_BYTES: u64 = 2 * 1024 * 1024 * 1024;
const MAX_EXPANDED_BYTES: u64 = 2 * 1024 * 1024 * 1024;
const MAX_FILES: usize = 100_000;
const CHUNK_BYTES: usize = 512 * 1024;

/// Returns `Ok(false)` for an ordinary launcher start and imports a selected ZIP otherwise.
pub(super) fn import_shared_zip(app: &AndroidApp, game_home: &Path) -> anyhow::Result<bool> {
    let archive_path = game_home.join("resource-import.zip");
    let vm = unsafe { JavaVM::from_raw(app.vm_as_ptr().cast()) };
    let activity = app.activity_as_ptr() as jni::sys::jobject;
    let copied = vm.attach_current_thread(|env| -> anyhow::Result<bool> {
        // SAFETY: AndroidApp owns this global Activity reference for its lifetime.
        let activity = unsafe { env.as_cast_raw::<JObject>(&activity)? };
        let intent = env
            .call_method(
                &activity,
                jni::jni_str!("getIntent"),
                jni::jni_sig!("()Landroid/content/Intent;"),
                &[],
            )?
            .l()?;
        let uri = env
            .call_method(
                &intent,
                jni::jni_str!("getData"),
                jni::jni_sig!("()Landroid/net/Uri;"),
                &[],
            )?
            .l()?;
        if uri.is_null() {
            return Ok(false);
        }
        let resolver = env
            .call_method(
                &activity,
                jni::jni_str!("getContentResolver"),
                jni::jni_sig!("()Landroid/content/ContentResolver;"),
                &[],
            )?
            .l()?;
        let stream = env
            .call_method(
                &resolver,
                jni::jni_str!("openInputStream"),
                jni::jni_sig!("(Landroid/net/Uri;)Ljava/io/InputStream;"),
                &[jni::objects::JValue::Object(&uri)],
            )?
            .l()?;
        if stream.is_null() {
            anyhow::bail!("Android no pudo abrir el archivo seleccionado");
        }
        let buffer: JByteArray = env.new_byte_array(CHUNK_BYTES)?;
        let mut output = File::create(&archive_path)?;
        let mut total = 0u64;
        loop {
            let read = env
                .call_method(
                    &stream,
                    jni::jni_str!("read"),
                    jni::jni_sig!("([B)I"),
                    &[jni::objects::JValue::Object(buffer.as_ref())],
                )?
                .i()?;
            if read < 0 {
                break;
            }
            total = total.saturating_add(read as u64);
            anyhow::ensure!(
                total <= MAX_ARCHIVE_BYTES,
                "el ZIP supera el límite de 2 GiB"
            );
            let mut chunk = vec![0i8; read as usize];
            buffer.get_region(env, 0, &mut chunk)?;
            let chunk = chunk.into_iter().map(|byte| byte as u8).collect::<Vec<_>>();
            output.write_all(&chunk)?;
        }
        env.call_method(&stream, jni::jni_str!("close"), jni::jni_sig!("()V"), &[])?;
        output.sync_all()?;
        Ok(true)
    })?;

    if !copied {
        let _ = fs::remove_file(archive_path);
        return Ok(false);
    }
    let result = install_resource_zip(&archive_path, game_home);
    let _ = fs::remove_file(&archive_path);
    result?;
    eprintln!("Obsidian: recursos importados desde el ZIP seleccionado");
    Ok(true)
}

/// Installs a ZIP copied into app-private storage by the launcher's document picker.
pub(super) fn install_resource_zip(archive_path: &Path, game_home: &Path) -> anyhow::Result<()> {
    install_archive(archive_path, game_home)
}

/// JNI bridge used by the Android launcher's system file picker.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_importResourceZip<'caller>(
    mut unowned_env: jni::EnvUnowned<'caller>,
    _class: JClass<'caller>,
    archive_path: JString<'caller>,
    game_home: JString<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<JString<'caller>> {
            let result = (|| -> anyhow::Result<()> {
                let archive_path = archive_path.try_to_string(env)?;
                let game_home = game_home.try_to_string(env)?;
                install_resource_zip(Path::new(&archive_path), Path::new(&game_home))
            })();
            let message = result
                .err()
                .map(|error| error.to_string())
                .unwrap_or_default();
            env.new_string(message)
        })
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// JNI bridge for the launcher's Mojang installer: it lays the resources out in
/// `staging` (inside `versions/<version>/`) from Mojang's servers and the APK;
/// this validates them like an imported ZIP and swaps them in atomically.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_installPreparedResources<
    'caller,
>(
    mut unowned_env: jni::EnvUnowned<'caller>,
    _class: JClass<'caller>,
    staging: JString<'caller>,
    game_home: JString<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<JString<'caller>> {
            let result = (|| -> anyhow::Result<()> {
                let staging = staging.try_to_string(env)?;
                let game_home = game_home.try_to_string(env)?;
                install_staged(Path::new(&staging), Path::new(&game_home))
            })();
            let message = result
                .err()
                .map(|error| error.to_string())
                .unwrap_or_default();
            env.new_string(message)
        })
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

fn install_staged(staging: &Path, game_home: &Path) -> anyhow::Result<()> {
    let version_dir = game_home
        .join("versions")
        .join(obsidian_client::engine_contract::MINECRAFT_VERSION);
    let resources = version_dir.join("resources");
    anyhow::ensure!(
        staging.parent() == Some(version_dir.as_path()),
        "la carpeta preparada no está junto a los recursos"
    );
    validate_layout(staging)?;
    replace_directory(staging, &resources, &version_dir)
}

/// Forward changing system-bar, display-cutout and IME insets from NativeActivity.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportSafeInsets(
    _env: jni::EnvUnowned<'_>,
    _class: JClass<'_>,
    left: i32,
    top: i32,
    right: i32,
    bottom: i32,
    ime_bottom: i32,
    ime_visible: jni::sys::jboolean,
) {
    obsidian_client::android::set_window_insets_px(
        left.max(0) as u32,
        top.max(0) as u32,
        right.max(0) as u32,
        bottom.max(0) as u32,
        ime_bottom.max(0) as u32,
        ime_visible,
    );
}

fn install_archive(archive_path: &Path, game_home: &Path) -> anyhow::Result<()> {
    let resources = game_home
        .join("versions")
        .join(obsidian_client::engine_contract::MINECRAFT_VERSION)
        .join("resources");
    let version_dir = game_home
        .join("versions")
        .join(obsidian_client::engine_contract::MINECRAFT_VERSION);
    fs::create_dir_all(&version_dir)?;
    let staging = version_dir.join("resources.importing");
    let progress = version_dir.join("resources.import.progress");
    let mut previous = previous_resource_dirs(&version_dir)?;
    let recovered = if !resources.exists() {
        previous
            .pop()
            .map(|backup| {
                fs::rename(&backup, &resources)?;
                Ok::<_, io::Error>(backup)
            })
            .transpose()?
    } else {
        None
    };
    for backup in previous {
        if recovered.as_ref() != Some(&backup) {
            remove_directory_in_background(backup);
        }
    }
    if staging.exists() {
        let stale = unique_path(&version_dir, "resources.stale");
        fs::rename(&staging, &stale)?;
        remove_directory_in_background(stale);
    }
    fs::create_dir_all(&staging)?;

    let result = extract_and_validate(archive_path, &staging, &progress)
        .and_then(|()| replace_directory(&staging, &resources, &version_dir));
    let _ = fs::remove_file(progress);
    if result.is_err() {
        if staging.exists() {
            let stale = unique_path(&version_dir, "resources.stale");
            if fs::rename(&staging, &stale).is_ok() {
                remove_directory_in_background(stale);
            }
        }
    }
    result
}

fn previous_resource_dirs(version_dir: &Path) -> io::Result<Vec<std::path::PathBuf>> {
    let mut backups = fs::read_dir(version_dir)?
        .filter_map(Result::ok)
        .map(|entry| entry.path())
        .filter(|path| {
            path.file_name().is_some_and(|name| {
                let name = name.to_string_lossy();
                name == "resources.previous" || name.starts_with("resources.previous-")
            })
        })
        .collect::<Vec<_>>();
    backups.sort();
    Ok(backups)
}

fn unique_path(parent: &Path, prefix: &str) -> std::path::PathBuf {
    let stamp = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    parent.join(format!("{prefix}-{stamp}"))
}

fn remove_directory_in_background(path: std::path::PathBuf) {
    let _ = thread::Builder::new()
        .name("obsidian-resource-cleanup".into())
        .spawn(move || {
            let _ = fs::remove_dir_all(path);
        });
}

fn extract_and_validate(
    archive_path: &Path,
    staging: &Path,
    progress_path: &Path,
) -> anyhow::Result<()> {
    let file = File::open(archive_path)?;
    anyhow::ensure!(
        file.metadata()?.len() <= MAX_ARCHIVE_BYTES,
        "el ZIP supera el límite de 2 GiB"
    );
    let mut archive = ZipArchive::new(file)?;
    anyhow::ensure!(
        archive.len() <= MAX_FILES,
        "el ZIP contiene demasiados archivos"
    );
    let total_bytes = (0..archive.len()).try_fold(0u64, |total, index| {
        let entry = archive.by_index(index)?;
        total
            .checked_add(entry.size())
            .ok_or_else(|| anyhow::anyhow!("tamaño total inválido en el ZIP"))
    })?;
    anyhow::ensure!(
        total_bytes <= MAX_EXPANDED_BYTES,
        "los recursos descomprimidos superan 2 GiB"
    );
    // The source ZIP is already copied into app storage by the launcher. Keep
    // a reserve for metadata and filesystem overhead before expanding it.
    const DISK_RESERVE_BYTES: u64 = 64 * 1024 * 1024;
    let required = total_bytes.saturating_add(DISK_RESERVE_BYTES);
    let available = available_bytes(staging)?;
    anyhow::ensure!(
        available >= required,
        "espacio insuficiente: se necesitan aproximadamente {} MiB libres para instalar; hay {} MiB",
        required.div_ceil(1024 * 1024),
        available / (1024 * 1024)
    );
    write_import_progress(progress_path, 0, total_bytes)?;
    let mut seen = HashSet::with_capacity(archive.len());
    let mut expanded = 0u64;
    let mut last_progress = 0u64;
    for index in 0..archive.len() {
        let mut entry = archive.by_index(index)?;
        let name = entry.name().to_owned();
        anyhow::ensure!(
            !name.contains('\\') && !name.contains('\0'),
            "ruta inválida en el ZIP"
        );
        let relative = entry
            .enclosed_name()
            .ok_or_else(|| {
                anyhow::anyhow!("el ZIP contiene una ruta fuera de la carpeta de recursos")
            })?
            .to_path_buf();
        anyhow::ensure!(
            relative
                .components()
                .all(|part| matches!(part, Component::Normal(_))),
            "el ZIP contiene una ruta no permitida"
        );
        anyhow::ensure!(
            seen.insert(relative.clone()),
            "el ZIP contiene rutas duplicadas"
        );
        if entry
            .unix_mode()
            .is_some_and(|mode| mode & 0o170000 == 0o120000)
        {
            anyhow::bail!("el ZIP contiene enlaces simbólicos");
        }
        let destination = staging.join(relative);
        if entry.is_dir() {
            fs::create_dir_all(destination)?;
            continue;
        }
        if let Some(parent) = destination.parent() {
            fs::create_dir_all(parent)?;
        }
        let mut output = File::create(destination)?;
        let declared_size = entry.size();
        let mut entry_written = 0u64;
        let mut buffer = [0u8; CHUNK_BYTES];
        loop {
            let count = entry.read(&mut buffer)?;
            if count == 0 {
                break;
            }
            entry_written = entry_written.saturating_add(count as u64);
            expanded = expanded.saturating_add(count as u64);
            anyhow::ensure!(
                entry_written <= declared_size && expanded <= MAX_EXPANDED_BYTES,
                "los datos descomprimidos exceden el tamaño declarado o el límite de 2 GiB"
            );
            output.write_all(&buffer[..count])?;
            if expanded.saturating_sub(last_progress) >= 8 * 1024 * 1024 {
                write_import_progress(progress_path, expanded, total_bytes)?;
                last_progress = expanded;
            }
        }
        anyhow::ensure!(
            entry_written == declared_size,
            "un archivo del ZIP terminó antes de completar su tamaño declarado"
        );
        drop(output);
    }

    validate_layout(staging)?;
    write_import_progress(progress_path, total_bytes, total_bytes)?;
    Ok(())
}

fn validate_layout(staging: &Path) -> anyhow::Result<()> {
    let manifest = fs::read(staging.join("obsidian-resources.json"))?;
    let manifest: serde_json::Value = serde_json::from_slice(&manifest)?;
    obsidian_client::engine_contract::validate_resources(&manifest).map_err(anyhow::Error::msg)?;
    anyhow::ensure!(
        staging.join("assets").is_dir() && staging.join("data").is_dir(),
        "faltan carpetas de recursos requeridas"
    );
    Ok(())
}

fn available_bytes(path: &Path) -> anyhow::Result<u64> {
    let path = CString::new(path.as_os_str().as_bytes())?;
    let mut stats = MaybeUninit::<libc::statvfs>::zeroed();
    // SAFETY: statvfs initializes the output structure on success and reads a
    // NUL-terminated path whose CString remains alive for the call.
    let result = unsafe { libc::statvfs(path.as_ptr(), stats.as_mut_ptr()) };
    anyhow::ensure!(
        result == 0,
        "no se pudo consultar el espacio libre del dispositivo: {}",
        io::Error::last_os_error()
    );
    // SAFETY: statvfs returned success and initialized the structure.
    let stats = unsafe { stats.assume_init() };
    Ok((stats.f_bavail as u64).saturating_mul(stats.f_frsize as u64))
}

fn write_import_progress(path: &Path, completed: u64, total: u64) -> io::Result<()> {
    let mut file = File::create(path)?;
    writeln!(file, "{completed}/{total}")
}

fn replace_directory(staging: &Path, resources: &Path, version_dir: &Path) -> anyhow::Result<()> {
    let backup = unique_path(version_dir, "resources.previous");
    if resources.exists() {
        fs::rename(resources, &backup)?;
    }
    if let Err(error) = fs::rename(staging, resources) {
        if backup.exists() {
            let _ = fs::rename(&backup, resources);
        }
        return Err(error.into());
    }
    if backup.exists() {
        remove_directory_in_background(backup);
    }
    Ok(())
}

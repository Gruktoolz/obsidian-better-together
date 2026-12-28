use jni::{EnvUnowned, objects::JClass, objects::JString};

/// The system clipboard's text, reported by the activity when it changes and on focus.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportClipboardText<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    text: JString<'caller>,
) {
    unowned_env
        .with_env(|env| -> jni::errors::Result<()> {
            let text = text.try_to_string(env)?;
            let _ = text;
            Ok(())
        })
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Text committed by Android's real InputConnection (including Gboard paste).
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportImeText<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    text: JString<'caller>,
) {
    unowned_env
        .with_env(|env| -> jni::errors::Result<()> {
            let text = text.try_to_string(env)?;
            obsidian_client::android::report_ime_input(obsidian_client::android::ImeInput::Commit(
                text,
            ));
            Ok(())
        })
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

/// Deletion requested by the IME relative to its current selection.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportImeDelete(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    before: i32,
    after: i32,
) {
    obsidian_client::android::report_ime_input(obsidian_client::android::ImeInput::Delete {
        before: before.max(0) as u32,
        after: after.max(0) as u32,
    });
}

/// The IME action button (Done, Send, Search, and similar).
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportImeAction(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    action: i32,
) {
    obsidian_client::android::report_ime_input(obsidian_client::android::ImeInput::Action(action));
}

/// Wake Winit's event loop so Escape is handled on the game thread.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_requestGameBack(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) {
    obsidian_client::android::request_game_back();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportGyroscope(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    yaw_delta_rad: f32,
    pitch_delta_rad: f32,
) {
    obsidian_client::android::report_gyroscope(yaw_delta_rad, pitch_delta_rad);
}

/// The physical keyboard, mouse and gamepad now connected (the touch screen is not one).
#[unsafe(no_mangle)]
// obsidian:hook menu-semantico
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportInputDevices(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    keyboard: bool,
    mouse: bool,
    gamepad: bool,
) {
    obsidian_client::phone::inputs::set(keyboard, mouse, gamepad);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_clearGyroscope(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) {
    obsidian_client::android::clear_gyroscope_delta();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportThermalStatus(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    status: i32,
) {
    obsidian_client::android::report_thermal_status(status);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_triggerDebugCrash(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) {
    eprintln!("Obsidian: triggering controlled debug SIGSEGV crash for testing tombstone capture");
    unsafe {
        let null_ptr = std::ptr::null_mut::<u32>();
        std::ptr::write_volatile(null_ptr, 0xDEADBEEF);
    }
}

/// Actual panel refresh rate, supplied by Android's display-change callback.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportDisplayRefreshRate(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    rate: f32,
) {
    let _ = rate;
}

// obsidian:hook estabilidad
/// Obsidian (module `estabilidad`): Android's `onTrimMemory` level, from `ObsidianNativeActivity`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_reportTrimMemory(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
    level: i32,
) {
    obsidian_client::phone::report_trim(level);
}

// obsidian:hook precarga
/// Obsidian (module `precarga`): Play has reached the hidden game (`ObsidianNativeActivity.completePrewarm`).
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_obsidianreborn_android_NativeBridge_prewarmGo(
    _env: EnvUnowned<'_>,
    _class: JClass<'_>,
) {
    obsidian_client::obsidian_prewarm::go();
}

//! Android's activity and sandbox, shared by the loading screen and the game.

mod input_state;
mod storage;

pub use input_state::{
    clear_gyroscope_delta, report_gyroscope, safe_insets_px, set_window_insets_px,
    take_gyroscope_delta, window_insets_px,
};
use std::collections::VecDeque;
use std::sync::{
    Mutex, OnceLock,
    atomic::{AtomicU32, Ordering},
};
use storage::selected_instance_home;
use winit::{
    event_loop::{EventLoop, EventLoopProxy},
    platform::android::{EventLoopBuilderExtAndroid, activity::AndroidApp},
};

/// Text-editing operations delivered through Android's real InputConnection, and Android's Back:
/// one ordered queue, so the game answers what the activity reported in the order it reported it.
#[derive(Debug)]
pub enum ImeInput {
    Commit(String),
    Delete {
        before: u32,
        after: u32,
    },
    Action(i32),
    /// Back, the button or the gesture.
    Back,
}

static IME_INPUT: OnceLock<Mutex<VecDeque<ImeInput>>> = OnceLock::new();

/// Queue IME input from JNI and wake the winit event loop. No text is logged.
pub fn report_ime_input(input: ImeInput) {
    if let Ok(mut pending) = IME_INPUT.get_or_init(Default::default).lock() {
        if pending.len() < 256 {
            pending.push_back(input);
        }
    }
    wake_game_loop();
}

/// Drain IME operations on the game thread, preserving their Android order.
pub fn take_ime_input() -> Vec<ImeInput> {
    IME_INPUT
        .get_or_init(Default::default)
        .lock()
        .map(|mut pending| pending.drain(..).collect())
        .unwrap_or_default()
}

fn call_activity_text_method(method: &str) {
    let Some(app) = APP.get() else { return };
    let vm = unsafe { jni::JavaVM::from_raw(app.vm_as_ptr().cast()) };
    let activity_ptr = app.activity_as_ptr() as jni::sys::jobject;
    if let Err(error) = vm.attach_current_thread(|env| -> jni::errors::Result<()> {
        // SAFETY: AndroidApp owns this global activity reference for its lifetime.
        let activity = unsafe { env.as_cast_raw::<jni::objects::JObject>(&activity_ptr)? };
        match method {
            "requestObsidianTextInput" => env.call_method(
                &activity,
                jni::jni_str!("requestObsidianTextInput"),
                jni::jni_sig!("()V"),
                &[],
            )?,
            // obsidian:hook controles-perfiles
            "openControlsEditor" => env.call_method(
                &activity,
                jni::jni_str!("openControlsEditor"),
                jni::jni_sig!("(ZZ)V"),
                &[
                    jni::JValue::Bool(
                        OPEN_EDITOR_ARGS.load(std::sync::atomic::Ordering::Relaxed) & 1 != 0,
                    ),
                    jni::JValue::Bool(
                        OPEN_EDITOR_ARGS.load(std::sync::atomic::Ordering::Relaxed) & 2 != 0,
                    ),
                ],
            )?,
            "hideObsidianTextInput" => env.call_method(
                &activity,
                jni::jni_str!("hideObsidianTextInput"),
                jni::jni_sig!("()V"),
                &[],
            )?,
            _ => return Ok(()),
        };
        Ok(())
    }) {
        log::warn!("Obsidian: Android text input callback {method} failed: {error:?}");
    }
}

/// Calls a `void method(String)` of the native activity from any thread (module `archivos`).
// obsidian:hook archivos
pub(crate) fn call_activity_string(method: &'static str, argument: &str) -> bool {
    let Some(app) = APP.get() else { return false };
    let vm = unsafe { jni::JavaVM::from_raw(app.vm_as_ptr().cast()) };
    let activity_ptr = app.activity_as_ptr() as jni::sys::jobject;
    let result = vm.attach_current_thread(|env| -> jni::errors::Result<()> {
        // SAFETY: AndroidApp owns this global activity reference for its lifetime.
        let activity = unsafe { env.as_cast_raw::<jni::objects::JObject>(&activity_ptr)? };
        let text = env.new_string(argument)?;
        let name = jni::strings::JNIString::from(method);
        env.call_method(
            &activity,
            &name,
            jni::jni_sig!("(Ljava/lang/String;)V"),
            &[jni::objects::JValue::Object(&text)],
        )?;
        Ok(())
    });
    if let Err(error) = &result {
        log::warn!("Obsidian: Android call {method} failed: {error:?}");
    }
    result.is_ok()
}

/// Obsidian (portapapeles): text copied in the game goes to Android's clipboard (`ObsidianNativeActivity.setClipboardText`).
pub fn register_clipboard() {
    let _ = obsidian_client_input::clipboard::ANDROID_SET.set(|text| {
        call_activity_string("setClipboardText", text);
    });
}

/// How much Android stretches the game's buffer to the screen, per axis (1, 1: not stretched):
/// the screen's size over the size the player picked (module `shaders-moviles`).
pub fn surface_stretch() -> (f64, f64) {
    let (Some(app), Some((w, h))) = (APP.get(), winit::platform::android::surface_size_override())
    else {
        return (1.0, 1.0);
    };
    match app.native_window() {
        Some(window) if w > 0 && h > 0 => (
            f64::from(window.width()) / f64::from(w),
            f64::from(window.height()) / f64::from(h),
        ),
        _ => (1.0, 1.0),
    }
}

/// Calls a `void method(boolean)` of the native activity from any thread (module `sin-aviso-anr`).
// obsidian:hook sin-aviso-anr
pub(crate) fn call_activity_bool(method: &'static str, value: bool) -> bool {
    let Some(app) = APP.get() else { return false };
    let vm = unsafe { jni::JavaVM::from_raw(app.vm_as_ptr().cast()) };
    let activity_ptr = app.activity_as_ptr() as jni::sys::jobject;
    vm.attach_current_thread(|env| -> jni::errors::Result<()> {
        // SAFETY: AndroidApp owns this global activity reference for its lifetime.
        let activity = unsafe { env.as_cast_raw::<jni::objects::JObject>(&activity_ptr)? };
        let name = jni::strings::JNIString::from(method);
        env.call_method(
            &activity,
            &name,
            jni::jni_sig!("(Z)V"),
            &[jni::objects::JValue::Bool(value)],
        )?;
        Ok(())
    })
    .is_ok()
}

/// Focus the hidden native editor and show Android's IME for it.
pub fn request_text_input() {
    call_activity_text_method("requestObsidianTextInput");
}

static APP: OnceLock<AndroidApp> = OnceLock::new();
/// The launcher and native activity have separate processes. A revision file
/// explicitly signals changes; resuming the activity alone does not reload it.
pub(crate) fn take_launcher_change(category: &'static str) -> bool {
    use std::{
        collections::BTreeMap,
        sync::Mutex,
        time::{Duration, Instant},
    };
    #[derive(Default)]
    struct Watch {
        checked: Option<Instant>,
        initialized: bool,
        revision: Option<String>,
    }
    static WATCHES: OnceLock<Mutex<BTreeMap<&'static str, Watch>>> = OnceLock::new();
    let Ok(mut watches) = WATCHES.get_or_init(Default::default).lock() else {
        return false;
    };
    let watch = watches.entry(category).or_default();
    if watch
        .checked
        .is_some_and(|at| at.elapsed() < Duration::from_millis(300))
    {
        return false;
    }
    watch.checked = Some(Instant::now());
    let revision = std::fs::read_to_string(
        crate::logging::game_home().join(format!("launcher-{category}.revision")),
    )
    .ok();
    let changed = watch.initialized && watch.revision != revision;
    watch.revision = revision;
    watch.initialized = true;
    changed
}
static EVENT_LOOP_PROXY: OnceLock<EventLoopProxy<()>> = OnceLock::new();

/// Obsidian (entrada-tactil): asks Android for `hz` as the frame rate of the game's own surface (`ANativeWindow_setFrameRate`,
/// Android 11+; `...WithChangeStrategy` when there is one, so a panel that must blink to change mode may). The symbols are looked up
/// at run time: on Android 8 to 10 there is nothing to ask. See `obsidian_refresco.rs`.
pub fn set_surface_frame_rate(hz: f32) {
    let Some(window) = APP.get().and_then(|app| app.native_window()) else {
        return;
    };
    let ptr: *mut std::ffi::c_void = window.ptr().as_ptr().cast();
    // SAFETY: the symbols are libandroid's and the pointer is the live surface's, valid while `window` is held.
    unsafe {
        let with_strategy = dlsym(
            std::ptr::null_mut(),
            c"ANativeWindow_setFrameRateWithChangeStrategy".as_ptr(),
        );
        if !with_strategy.is_null() {
            // compatibility DEFAULT (0), strategy ALWAYS (1)
            let f: unsafe extern "C" fn(*mut std::ffi::c_void, f32, i8, i8) -> i32 =
                std::mem::transmute(with_strategy);
            f(ptr, hz, 0, 1);
            return;
        }
        let plain = dlsym(std::ptr::null_mut(), c"ANativeWindow_setFrameRate".as_ptr());
        if !plain.is_null() {
            let f: unsafe extern "C" fn(*mut std::ffi::c_void, f32, i8) -> i32 =
                std::mem::transmute(plain);
            f(ptr, hz, 0);
        }
    }
}

/// Hide the active Android input method after the game explicitly leaves a
/// text field. Unlike winit's implicit-only request, this also dismisses an
/// IME that the system considers explicitly shown.
/// Obsidian (controles-perfiles): opens the profile controls' editor (the launcher's own) over the game.
/// `overlay`: over the running game (the game shows behind it); `inventory`: opens on the inventory's controls.
pub fn open_controls_editor(overlay: bool, inventory: bool) {
    OPEN_EDITOR_ARGS.store(
        u8::from(overlay) | (u8::from(inventory) << 1),
        std::sync::atomic::Ordering::Relaxed,
    );
    call_activity_text_method("openControlsEditor");
}
static OPEN_EDITOR_ARGS: std::sync::atomic::AtomicU8 = std::sync::atomic::AtomicU8::new(0);

/// Obsidian (reportes): the app's folder on shared storage (`Android/data/<package>/files`), which `adb` can read;
/// the game's own home is private. Only used by the debug copy of the GPU profile.
// obsidian:hook reportes
pub fn external_files_dir() -> Option<std::path::PathBuf> {
    APP.get()?.external_data_path()
}

pub fn hide_soft_input() {
    if let Some(app) = APP.get() {
        app.hide_soft_input(false);
    }
    call_activity_text_method("hideObsidianTextInput");
}

pub(crate) fn event_loop() -> Result<EventLoop<()>, winit::error::EventLoopError> {
    let mut builder = EventLoop::builder();
    builder.with_android_app(APP.get().expect("activity initialized").clone());
    let event_loop = builder.build()?;
    let _ = EVENT_LOOP_PROXY.set(event_loop.create_proxy());
    Ok(event_loop)
}

/// Wake the game's event loop: each report wakes it once, and one wake takes everything queued, so
/// a wake may find the queue empty and then means nothing (a burst of spaces once read the empty
/// ones as Back and closed the chat with the text in it).
fn wake_game_loop() {
    if let Some(proxy) = EVENT_LOOP_PROXY.get() {
        let _ = proxy.send_event(());
    }
}

/// Android's UI-thread Back callback: Back joins the queue the keyboard's text is in.
pub fn request_game_back() {
    report_ime_input(ImeInput::Back);
}

pub(crate) fn arguments() -> Vec<String> {
    // Keep required game assets beside saves and logs in app-private storage.
    // External app-specific storage can be absent or mounted with ownership
    // that makes files staged by adb unreadable to the application UID.
    // Immutable version assets stay in the original shared installation; the
    // selected instance owns mutable data such as saves, options and packs.
    let shared_home = APP
        .get()
        .and_then(|app| app.internal_data_path())
        .map(|path| path.join("game"))
        .unwrap_or_else(|| crate::logging::game_home());
    let versioned_resources = shared_home
        .join("versions")
        .join(crate::engine_contract::MINECRAFT_VERSION)
        .join("resources");
    let legacy_resources = shared_home.join("resources");
    let resources = if versioned_resources.is_dir() || !legacy_resources.is_dir() {
        versioned_resources
    } else {
        legacy_resources
    };
    let mut args = vec![
        "--resources".into(),
        resources.to_string_lossy().into_owned(),
    ];
    // Development launches can select worlds, capture reports and drive the
    // existing agent socket without changing Android's process environment.
    let config = crate::logging::game_home().join("launch.json");
    if let Ok(bytes) = std::fs::read(config) {
        match serde_json::from_slice::<Vec<String>>(&bytes) {
            Ok(extra) => args.extend(extra),
            Err(error) => log::warn!("Obsidian: invalid launch.json: {error}"),
        }
    }
    // Keep the reversible launcher profile separate from persistent developer
    // launch arguments; its explicit distance wins only while it is enabled.
    if std::fs::read_to_string(crate::logging::game_home().join("android-lightweight-profile"))
        .is_ok_and(|value| value.trim() == "1")
    {
        args.extend(["--render-distance".into(), "4".into()]);
    }

    args
}

/// Called once by NativeActivity, on its native app thread.
pub fn run(app: AndroidApp) {
    let Some(app_data) = app.internal_data_path() else {
        eprintln!("Obsidian: Android did not provide an application data folder");
        return;
    };
    let home = selected_instance_home(&app_data);
    if let Err(error) =
        std::fs::create_dir_all(&home).and_then(|()| std::env::set_current_dir(&home))
    {
        eprintln!("Obsidian: cannot open application data: {error}");
        return;
    }
    if APP.set(app).is_err() || crate::logging::set_android_home(home.clone()).is_err() {
        eprintln!("Obsidian: activity already running");
        return;
    }
    // obsidian:hook portapapeles
    register_clipboard(); // obsidian:hook portapapeles
    // The audio service warms up beside the rest of the start (`audio::prewarm`).
    crate::audio::prewarm();
    // obsidian:hook estabilidad
    crate::obsidian_stall::watch();
    // obsidian:hook precarga
    crate::obsidian_prewarm::init();
    // obsidian:hook archivos
    obsidian_client::phone::set_open_path(crate::obsidian_files::open_path); // obsidian:hook archivos
    // The same start as the desktop executable: logging, crash reports, hooks, then the game.
    crate::entry::main();
}

static THERMAL_STATUS: AtomicU32 = AtomicU32::new(0);

/// Report the current Android OS thermal status (0 = normal, up to 6 = shutdown).
pub fn report_thermal_status(status: i32) {
    THERMAL_STATUS.store(status.max(0) as u32, Ordering::Relaxed);
}

/// Current Android thermal status (0 = none, 3 = severe throttling).
pub fn current_thermal_status() -> u32 {
    THERMAL_STATUS.load(Ordering::Relaxed)
}

/// The phone's heat and memory as the game sees them, for the performance recording: read from
/// `/proc` (two small files) once per recorded window, never per frame.
pub fn device_snapshot() -> serde_json::Value {
    fn kib(text: &str, key: &str) -> Option<u64> {
        text.lines()
            .find_map(|line| line.strip_prefix(key))?
            .split_whitespace()
            .next()?
            .parse()
            .ok()
    }
    let status = std::fs::read_to_string("/proc/self/status").unwrap_or_default();
    let meminfo = std::fs::read_to_string("/proc/meminfo").unwrap_or_default();
    serde_json::json!({
        "thermal_status": current_thermal_status(),
        "thermal_headroom": thermal_headroom(),
        "rss_kib": kib(&status, "VmRSS:"),
        "swap_kib": kib(&status, "VmSwap:"),
        "threads": kib(&status, "Threads:"),
        "mem_available_kib": kib(&meminfo, "MemAvailable:"),
        "mem_total_kib": kib(&meminfo, "MemTotal:"),
    })
}

unsafe extern "C" {
    fn dlopen(filename: *const std::ffi::c_char, flags: std::ffi::c_int) -> *mut std::ffi::c_void;
    fn dlsym(
        handle: *mut std::ffi::c_void,
        symbol: *const std::ffi::c_char,
    ) -> *mut std::ffi::c_void;
}

/// Reports the estimated thermal headroom ten seconds ahead.
/// A reading of 1.0 marks the onset of severe throttling.
pub fn thermal_headroom() -> Option<f32> {
    thermal_api::headroom()
}

mod thermal_api {
    use std::ffi::{CStr, c_char, c_int, c_void};
    use std::ptr::NonNull;
    use std::sync::{Mutex, OnceLock};

    type Acquire = unsafe extern "C" fn() -> *mut c_void;
    type Forecast = unsafe extern "C" fn(*mut c_void, c_int) -> f32;

    struct Manager {
        handle: NonNull<c_void>,
        forecast: Forecast,
    }

    // SAFETY: the NDK handle has process lifetime. All access is serialized by the mutex.
    unsafe impl Send for Manager {}

    type Cache = OnceLock<Option<Mutex<Manager>>>;
    static CACHE: Cache = OnceLock::new();

    #[link(name = "dl")]
    unsafe extern "C" {
        fn dlopen(filename: *const c_char, flags: c_int) -> *mut c_void;
        fn dlsym(library: *mut c_void, symbol: *const c_char) -> *mut c_void;
        fn dlclose(library: *mut c_void) -> c_int;
    }

    // Bionic exposes a different RTLD_NOW constant for its 32-bit ABI.
    #[cfg(all(target_os = "android", target_pointer_width = "32"))]
    const RTLD_NOW: c_int = 0;
    #[cfg(not(all(target_os = "android", target_pointer_width = "32")))]
    const RTLD_NOW: c_int = 2;

    pub(super) fn headroom() -> Option<f32> {
        read(&CACHE, open_manager)
    }

    fn read(cache: &Cache, open: impl FnOnce() -> Option<Manager>) -> Option<f32> {
        let manager = cache.get_or_init(|| open().map(Mutex::new)).as_ref()?;
        let manager = manager.lock().ok()?;
        // SAFETY: initialization acquired this manager and kept its library loaded.
        let value = unsafe { (manager.forecast)(manager.handle.as_ptr(), 10) };
        value.is_finite().then_some(value)
    }

    fn open_manager() -> Option<Manager> {
        // SAFETY: the name is NUL-terminated and the flags match the target ABI.
        let library = NonNull::new(unsafe { dlopen(c"libandroid.so".as_ptr(), RTLD_NOW) })?;
        // SAFETY: the library is open and the symbols use the signatures from android/thermal.h.
        let manager = unsafe { from_symbols(|symbol| dlsym(library.as_ptr(), symbol.as_ptr())) };
        if manager.is_none() {
            // SAFETY: this balances the successful open. No manager uses these symbols.
            unsafe { dlclose(library.as_ptr()) };
        }
        // On success the process-wide cache owns the manager and keeps the library loaded.
        manager
    }

    // SAFETY: non-null results must point to the corresponding functions declared by the NDK,
    // and they must remain callable for the lifetime of the returned Manager.
    unsafe fn from_symbols(lookup: impl Fn(&CStr) -> *mut c_void) -> Option<Manager> {
        let acquire = NonNull::new(lookup(c"AThermal_acquireManager"))?;
        let forecast = NonNull::new(lookup(c"AThermal_getThermalHeadroom"))?;
        // SAFETY: both symbols were checked for null and match their respective C signatures.
        let acquire = unsafe { std::mem::transmute::<*mut c_void, Acquire>(acquire.as_ptr()) };
        let forecast = unsafe { std::mem::transmute::<*mut c_void, Forecast>(forecast.as_ptr()) };
        // SAFETY: the acquisition function takes no arguments.
        let handle = NonNull::new(unsafe { acquire() })?;
        Some(Manager { handle, forecast })
    }

    #[cfg(test)]
    mod tests {
        use super::*;
        use std::ptr::{dangling_mut, null_mut};
        use std::sync::atomic::{AtomicUsize, Ordering};

        unsafe extern "C" fn acquire() -> *mut c_void {
            dangling_mut::<u32>().cast()
        }

        unsafe extern "C" fn no_manager() -> *mut c_void {
            null_mut()
        }

        unsafe extern "C" fn forecast(manager: *mut c_void, seconds: c_int) -> f32 {
            if manager == dangling_mut::<u32>().cast() && seconds == 10 {
                1.25
            } else {
                f32::NAN
            }
        }

        unsafe extern "C" fn nan(_: *mut c_void, _: c_int) -> f32 {
            f32::NAN
        }

        unsafe extern "C" fn infinity(_: *mut c_void, _: c_int) -> f32 {
            f32::INFINITY
        }

        fn fake(acquire: Option<Acquire>, forecast: Option<Forecast>) -> Option<Manager> {
            // SAFETY: the stubs have the requested signatures and are callable for the whole test.
            unsafe {
                from_symbols(|symbol| {
                    if symbol == c"AThermal_acquireManager" {
                        acquire.map_or(null_mut(), |f| f as *mut c_void)
                    } else if symbol == c"AThermal_getThermalHeadroom" {
                        forecast.map_or(null_mut(), |f| f as *mut c_void)
                    } else {
                        null_mut()
                    }
                })
            }
        }

        #[test]
        fn missing_symbols_are_unavailable() {
            assert_eq!(read(&Cache::new(), || fake(None, Some(forecast))), None);
            assert_eq!(read(&Cache::new(), || fake(Some(acquire), None)), None);
        }

        #[test]
        fn a_null_manager_is_unavailable() {
            assert_eq!(
                read(&Cache::new(), || fake(Some(no_manager), Some(forecast))),
                None
            );
        }

        #[test]
        fn failed_initialization_is_cached() {
            let cache = Cache::new();
            assert_eq!(read(&cache, || fake(None, None)), None);
            assert_eq!(read(&cache, || fake(Some(acquire), Some(forecast))), None);
        }

        #[test]
        fn forecasts_ten_seconds_and_preserves_the_finite_reading() {
            let cache = Cache::new();
            assert_eq!(
                read(&cache, || fake(Some(acquire), Some(forecast))),
                Some(1.25)
            );
            assert_eq!(read(&cache, || fake(None, None)), Some(1.25));
        }

        #[test]
        fn a_nonfinite_sample_does_not_disable_future_queries() {
            unsafe extern "C" fn changing(_: *mut c_void, _: c_int) -> f32 {
                static CALLS: AtomicUsize = AtomicUsize::new(0);
                [0.5, f32::NAN, 1.5]
                    .get(CALLS.fetch_add(1, Ordering::Relaxed))
                    .copied()
                    .unwrap_or(f32::NAN)
            }

            let cache = Cache::new();
            let query = || read(&cache, || fake(Some(acquire), Some(changing)));
            assert_eq!(query(), Some(0.5));
            assert_eq!(query(), None);
            assert_eq!(query(), Some(1.5));
        }

        #[test]
        fn nan_and_infinity_are_unavailable() {
            for forecast in [nan as Forecast, infinity] {
                assert_eq!(
                    read(&Cache::new(), || fake(Some(acquire), Some(forecast))),
                    None
                );
            }
        }
    }
}

//! Obsidian (module `entrada-fluida`): where the game's threads run on a phone, and what the
//! system is told of the frame. On Android the render and server threads keep to the big cores
//! (`pin_big`); the helpers that mesh and generate (`pin_helper`) stay off the fastest core so the
//! render thread has it; and each frame's CPU time goes to the system's performance hint
//! session (`frame_work`, ADPF), so it raises the cores before a frame misses rather than after.
//! Nothing elsewhere. `<game folder>/cpu-affinity` set to `0` turns the pinning off.

#[cfg(target_os = "android")]
mod imp {
    use std::sync::{
        OnceLock,
        atomic::{AtomicI64, AtomicPtr, Ordering},
    };
    use std::time::Duration;

    /// The cores by speed: every core at least 85% as fast as the fastest, and the cores below the
    /// fastest cluster. `None` where the machine is small (4 cores or fewer) or does not say.
    struct Topology {
        big: Vec<usize>,
        not_fastest: Vec<usize>,
    }

    fn read(path: String) -> Option<u64> {
        std::fs::read_to_string(path).ok()?.trim().parse().ok()
    }

    fn topology() -> Option<&'static Topology> {
        static T: OnceLock<Option<Topology>> = OnceLock::new();
        T.get_or_init(|| {
            let off = std::env::var("OBSIDIAN_CPU_AFFINITY").is_ok_and(|v| v == "0");
            if off {
                return None;
            }
            let caps: Vec<(usize, u64)> = (0..64)
                .map_while(|n| {
                    let base = format!("/sys/devices/system/cpu/cpu{n}");
                    std::path::Path::new(&base).exists().then(|| {
                        let cap = read(format!("{base}/cpu_capacity"))
                            .or_else(|| read(format!("{base}/cpufreq/cpuinfo_max_freq")))
                            .unwrap_or(0);
                        (n, cap)
                    })
                })
                .collect();
            let max = caps.iter().map(|c| c.1).max().unwrap_or(0);
            if caps.len() <= 4 || max == 0 || caps.iter().any(|c| c.1 == 0) {
                return None;
            }
            let big: Vec<usize> = caps
                .iter()
                .filter(|c| c.1 * 100 >= max * 85)
                .map(|c| c.0)
                .collect();
            let not_fastest: Vec<usize> = caps
                .iter()
                .filter(|c| c.1 * 100 < max * 95)
                .map(|c| c.0)
                .collect();
            // Every core alike, or nothing left for the helpers: leave it to the scheduler.
            if big.len() == caps.len() || not_fastest.is_empty() {
                return None;
            }
            log::info!("Obsidian cores: big {big:?}, helpers {not_fastest:?} (capacity max {max})");
            Some(Topology { big, not_fastest })
        })
        .as_ref()
    }

    fn pin(cpus: &[usize]) -> bool {
        // SAFETY: `set` is a plain bit set that lives across the call; pid 0 is the calling thread.
        unsafe {
            let mut set: libc::cpu_set_t = std::mem::zeroed();
            for &c in cpus {
                libc::CPU_SET(c, &mut set);
            }
            libc::sched_setaffinity(0, std::mem::size_of::<libc::cpu_set_t>(), &set) == 0
        }
    }

    pub fn pin_big() -> bool {
        topology().is_some_and(|t| pin(&t.big))
    }

    pub fn pin_helper() -> bool {
        topology().is_some_and(|t| pin(&t.not_fastest))
    }

    type GetManager = unsafe extern "C" fn() -> *mut libc::c_void;
    type CreateSession =
        unsafe extern "C" fn(*mut libc::c_void, *const i32, usize, i64) -> *mut libc::c_void;
    type Report = unsafe extern "C" fn(*mut libc::c_void, i64) -> i32;

    struct Hint {
        report: Report,
        update: Report,
    }
    static SESSION: AtomicPtr<libc::c_void> = AtomicPtr::new(std::ptr::null_mut());
    static TARGET: AtomicI64 = AtomicI64::new(0);
    static SET_TARGET: AtomicI64 = AtomicI64::new(0);
    static HINT: OnceLock<Option<Hint>> = OnceLock::new();

    /// The system's performance hint calls (Android 13 and later: `libandroid.so`), or none.
    fn hint() -> Option<&'static Hint> {
        HINT.get_or_init(|| {
            // SAFETY: looks symbols up by name in the system's own library and casts them to the
            // signatures the NDK declares (`APerformanceHint_*`); a missing one gives `None`.
            unsafe {
                let lib = libc::dlopen(c"libandroid.so".as_ptr(), libc::RTLD_NOW);
                if lib.is_null() {
                    return None;
                }
                let sym = |name: &std::ffi::CStr| {
                    let p = libc::dlsym(lib, name.as_ptr());
                    (!p.is_null()).then_some(p)
                };
                let get: GetManager = std::mem::transmute(sym(c"APerformanceHint_getManager")?);
                let create: CreateSession =
                    std::mem::transmute(sym(c"APerformanceHint_createSession")?);
                let report: Report =
                    std::mem::transmute(sym(c"APerformanceHint_reportActualWorkDuration")?);
                let update: Report =
                    std::mem::transmute(sym(c"APerformanceHint_updateTargetWorkDuration")?);
                let manager = get();
                if manager.is_null() {
                    return None;
                }
                let tid = libc::gettid();
                let session = create(
                    manager,
                    &tid,
                    1,
                    TARGET.load(Ordering::Relaxed).max(4_000_000),
                );
                if session.is_null() {
                    return None;
                }
                SESSION.store(session, Ordering::Release);
                log::info!("Obsidian: performance hint session started for thread {tid}");
                Some(Hint { report, update })
            }
        })
        .as_ref()
    }

    /// The frame time to hold (the display's period). The session is made by the first frame.
    pub fn frame_target(period: Duration) {
        TARGET.store(period.as_nanos() as i64, Ordering::Relaxed);
    }

    /// One frame's CPU time, from the render thread.
    pub fn frame_work(work: Duration) {
        let Some(h) = hint() else { return };
        let session = SESSION.load(Ordering::Acquire);
        if session.is_null() {
            return;
        }
        let target = TARGET.load(Ordering::Relaxed);
        // SAFETY: the session pointer came from `createSession` and lives as long as the process.
        unsafe {
            if target > 0 && SET_TARGET.swap(target, Ordering::Relaxed) != target {
                (h.update)(session, target);
            }
            (h.report)(session, work.as_nanos() as i64);
        }
    }
}

#[cfg(not(target_os = "android"))]
mod imp {
    use std::time::Duration;
    pub fn pin_big() -> bool {
        false
    }
    pub fn pin_helper() -> bool {
        false
    }
    pub fn frame_target(_: Duration) {}
    pub fn frame_work(_: Duration) {}
}

/// Gives the allocator's free pages back to the system now (mimalloc's forced collect): what a
/// low-memory warning asks for. Safe from any thread.
pub fn trim_heap() {
    // SAFETY: `mi_collect` takes no pointers and may be called from any thread at any time.
    unsafe { libmimalloc_sys::mi_collect(true) }
}

/// Writes the profile an instrumented build (`-Cprofile-generate --cfg obsidian_pgo`, for PGO) has
/// gathered so far. Android ends the game with a kill, which skips the profiler's exit hook, so the
/// game calls this now and then (`OBSIDIAN_PGO_DUMP=1`). Nothing in a normal build.
#[cfg(obsidian_pgo)]
pub fn pgo_dump() -> bool {
    unsafe extern "C" {
        fn __llvm_profile_write_file() -> i32;
    }
    // SAFETY: the profiler runtime linked into an instrumented build; takes no arguments.
    unsafe { __llvm_profile_write_file() == 0 }
}
#[cfg(not(obsidian_pgo))]
pub fn pgo_dump() -> bool {
    false
}

/// The display's frame period, for the performance hint's target.
pub use imp::frame_target;
/// One frame's CPU time, to the performance hint session.
pub use imp::frame_work;
/// The calling thread to the big cores (render and server threads). Whether it was pinned.
pub use imp::pin_big;
/// The calling helper thread to the cores but the fastest ones. Whether it was pinned.
pub use imp::pin_helper;

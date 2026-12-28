# Android port

This Obsidian fork runs an experimental Android build. It is **not yet a complete or polished mobile release**.
The target is the full Obsidian game with comfortable mobile controls, safe
world saving and measured performance on real hardware. The desktop launcher
is not part of the Android build. Game logic, the integrated server, worlds,
networking and wgpu rendering remain shared with the desktop client.

Upstream starting revision: `8f69fb313f186107a40204512564208d05504ba7`.

## Build and deploy

Install current stable Rust, its `aarch64-linux-android` target, `cargo-apk`,
Android SDK platform/build-tools 36, and NDK r30. Set `ANDROID_HOME` and, if
needed, `ANDROID_NDK_HOME`. The build script uses a local debug signing key
under `.local/`; it is not a production signing key. `ANDROID_SERIAL` chooses
the device when more than one is attached.

```sh
rustup target add aarch64-linux-android
cargo install cargo-apk --locked
bash tools/android.sh check
bash tools/android.sh build
bash tools/android.sh install
bash tools/android.sh run
```

The APK is `target/fast/apk/obsidian-android.apk`. Its separate application ID
is `dev.obsidian.android`; minimum API 29, target API 36, ARM64. Development
builds are debuggable so reports and saves can be inspected with `adb run-as`.

The activity stores saves, settings, logs and prepared resources in its
private `files/game/`. Android's app-private storage avoids external-volume
availability and file-ownership problems when importing resources:

```sh
bash tools/android.sh resources /absolute/path/to/prepared/26.3
bash tools/android.sh logs
```

For a private build, Bedrock touch-control sprites can be extracted from the
resource split of a locally installed Bedrock APK. With Play Asset Delivery
this is `split_install_pack.apk`, not `base.apk`:

```sh
adb shell pm path com.mojang.minecraftpe
adb pull /path/printed/for/split_install_pack.apk .local/mcpe-resources.apk
python3 tools/extract_bedrock_controls.py .local/mcpe-resources.apk
bash tools/android.sh resources /absolute/path/to/prepared/26.3
```

The extractor reads only Bedrock's GUI-control and UI archives and writes PNGs
under ignored `.local/`. Resource deployment overlays them into the app-private
resource tree. They provide the joystick frame/knob and attack, interact, jump,
sneak and sprint graphics. Keep the APKs and extracted assets out of source
control and public APK builds.

No Minecraft resources, jars, credentials or generated tables belong in a
public source archive or APK. Preparation currently uses the original desktop
launcher and the player's signed-in account, in an isolated working folder.
An independent first-run download/preparation flow is still required.

A JSON array of normal game arguments in private `files/game/launch.json`
can select a test world, enable the existing control socket and write reports.
It avoids modifying Android's shared process environment.

## Acceptance evidence still required

- [x] Build, install and present a Vulkan frame on Ángel's POCO (Mali-G720 MC7).
- [x] Load a normal world and move with the virtual joystick.
- [x] Confirm Bedrock sprites and floating-joystick hit area on the POCO.
- [ ] Verify touch look, jump, mine, place and craft.
- [ ] Inventory, containers, hotbar, chat, text input and options usable by touch.
- [ ] Save and reopen a world without lost progress.
- [ ] Background/resume, screen changes and activity recreation preserve state.
- [ ] Sound and physical controllers work on Android.
- [ ] Account sign-in, resource preparation and updates work from the app.
- [ ] Java multiplayer and resource packs work on a compatible server.
- [ ] Measure frame times, memory, sustained performance and thermal behavior
      during actual gameplay on the POCO; reduce bottlenecks shown by those results.
- [ ] Produce a release package with production signing and documented device coverage.

Compilation and synthetic touch tests do not establish these requirements.

Initial POCO baseline (2026-10-28): F3 showed 58 FPS in a generated world
and 32 FPS later with a screen open over the world. `dumpsys meminfo` at that
time reported 3,115,403 KB PSS and 2,266,408 KB RSS for the app. The active
settings read as 24 chunks render distance, 12 simulation distance, unlimited
FPS and VSync off. These are snapshots, not a controlled A/B benchmark or a
sustained thermal run; the performance profile still needs longer measurement.

## Research record — consulted 2026-10-28

| Exact title | Source and direct URL | Supports | Does not demonstrate |
|---|---|---|---|
| `*-linux-android and *-linux-androideabi` | The rustc book — https://doc.rust-lang.org/rustc/platform-support/android.html | ARM64 Android cross compilation and std support | Compatibility of Obsidian's dependency graph or runtime |
| `Module android` | winit — https://docs.rs/winit/0.30.13/winit/platform/android/ | NativeActivity/GameActivity, matching android-activity 0.6, shared-library entry and event-loop setup | That this game renders or survives suspension |
| `Trait ApplicationHandler` | winit — https://docs.rs/winit/0.30.13/winit/application/trait.ApplicationHandler.html | Android render surfaces must be dropped before suspended returns and recreated after resume | Preservation of this game's player/world state |
| `Issue 2293: Evolution of the Android backend` | rust-windowing/winit — https://github.com/rust-windowing/winit/issues/2293 | Known Android event-ordering and native-window lifetime gaps: a surface can be gone by the time its destruction event is handled | This discussion does not prove the specific 0.30.13 POCO failure has the same cause |
| `NativeActivity` | Android Developers — https://developer.android.com/reference/android/app/NativeActivity | Native window lifecycle callbacks and the distinction between activity lifecycle and drawing-surface lifetime | Does not prove winit delivers every callback before a redraw on every device |
| `cargo-apk` | Rust Mobile — https://github.com/rust-mobile/cargo-apk/blob/main/cargo-apk/README.md | Native Rust APK packaging and metadata | Successful installation, signing policy or store readiness of this APK |
| `Native and proprietary engines` | Android Developers — https://developer.android.com/games/develop/vulkan/native-engine-support | Vulkan capability checks and mobile driver limitations | Any GPU compatibility or performance result for Obsidian |
| `Support 16 KB page sizes` | Android Developers — https://developer.android.com/guide/practices/page-sizes | Native library/ZIP alignment, NDK r28+ defaults and verification commands | Runtime correctness on 16 KB devices |
| `Preparing a version without Java on the player's machine: publish the computed tables, assemble locally` | Obsidian issue #1750 — https://github.com/Gruktoolz/obsidian-better-together/issues/1750 | Existing contributor's proposed split of preparation; an alternative to shipping a mobile JVM | Available public Android implementation, safe redistribution of every table, or a verified port |
| `Access app-specific files` | Android Developers — https://developer.android.com/training/data-storage/app-specific?hl=es-419 | Internal `filesDir` is app-private and permission-free; external app-specific storage can be unavailable | Does not explain the observed ownership mismatch from adb-created files on this particular device |

Decision: retain Obsidian's winit/wgpu application through a NativeActivity and
a tiny exported-entry crate. This matches its existing Rust architecture and
the native toolchain. A GameActivity or minimal platform bridge remains an
alternative if real-device text input or lifecycle evidence requires it.
The touch mapper assigns stable roles to simultaneous fingers and releases
held actions when Android cancels a gesture. The current iteration adds
Bedrock control sprites extracted locally from the owner's installed game and
floating-joystick activation. Editable layouts, user-adjustable joystick
deadzone/sensitivity, and physical controller mapping remain follow-up work.

Real-device lifecycle finding: POCO logs captured `no offscreen target` after
the Android window disappeared. The error came from a redraw reaching
`draw_frame` with both `surface` and `offscreen` absent. The renderer now skips
that frame and waits for the resumed callback to recreate the surface. This
addresses the observed error path. After installing the fix, the Android
process remained alive while the activity was not visible, no new Obsidian
crash report appeared, and the existing `New World/level.dat` remained
present. Returning to the visible world and verifying the saved position is
still required to confirm lifecycle recovery end to end.

## Follow-up research — controls and sustained performance (2026-10-29)

| Exact title | Source and direct URL | Supports | Does not demonstrate |
|---|---|---|---|
| `Handle multi-touch gestures` | Android Developers — https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi | Pointer IDs are stable per contact, pointer indices may change, and cancellation ends all active pointers | That winit produces or orders all native events identically on every Android device |
| `Frame Pacing library` | Android Developers — https://developer.android.com/games/sdk/frame-pacing/ | Queue stuffing and uneven frame delivery can increase latency; Swappy is the recommended Android game pacing library | That Swappy can be plugged into this wgpu renderer without a backend integration and measurements |
| `Configure system tracing` | Android Developers — https://developer.android.com/games/optimize | Thermal throttling, touch-to-display latency and memory/thread pressure need long-run profiling | A diagnosis or measured fix for this game on the POCO |
| `Integrate Android Frame Pacing into your Vulkan renderer` | Android Developers — https://developer.android.com/games/sdk/frame-pacing/vulkan | A reference Vulkan integration and validation procedure for Swappy | Direct compatibility with wgpu-hal's Vulkan backend or improved FPS on this device |

This iteration's immediate control changes are Bedrock pressed/unpressed
sprites and a floating lower-left joystick. The exact
`split_install_pack.apk` installed on the POCO contains Mojang's
`textures/gui/controls.brarchive` and `textures/ui.brarchive`; a local extractor
puts the selected PNGs under ignored `.local/` and the deploy script overlays
them into app-private game resources. A one-second lower-left swipe moved the
player, and the F3 snapshots around 96–98 FPS showed the new controls in a live
world. After reinstalling and reopening the saved world, a later F3 snapshot
read 120 FPS. These are interaction and instantaneous-FPS checks, not an
input-latency, frame-time or sustained-thermal benchmark. The Bedrock APK/PNG files remain
private and must not be included in a public repository or distributed APK.

Next control milestones: introduce a versioned, per-profile settings model;
three or four tested presets (two-thumb, floating-stick, D-pad and left-handed);
a drag editor for position, hit area, opacity and scale; per-mode camera
sensitivity/deadzone; a tap-to-target mode with hold-to-mine/use; and custom
buttons/sprint toggle. Then improve inventory dragging and hardware mouse/pad
input. Stability work should add a
reproducible suspend/resume/save-reopen loop and guarantee every touch/key is
released after cancellation. Smoothness work should measure frame-time percentiles,
memory and device thermal state over a 15-minute POCO session before choosing
frame pacing, resolution, chunk or worker-budget changes. Swappy's Android
guidance is a useful lead; wgpu compatibility and benefit remain unproven.

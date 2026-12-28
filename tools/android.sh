#!/usr/bin/env bash
# Build/deploy the same Rust client as the desktop game, in its own Android app.
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
cd "$root"
export PATH="${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
unset ANDROID_SDK_ROOT
if [[ -z ${ANDROID_NDK_HOME:-} ]]; then
    ANDROID_NDK_HOME=$(find "$ANDROID_HOME/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
    export ANDROID_NDK_HOME
fi
if [[ ! -d ${ANDROID_NDK_HOME:-}/toolchains ]]; then
    echo 'Install the Android NDK with android sdk install ndk/VERSION.' >&2
    exit 1
fi
export CARGO_BUILD_JOBS="${CARGO_BUILD_JOBS:-3}"
# Keep Kotlin and native minima identical. AAudio requires API 26.
android_api=${OBSIDIAN_ANDROID_MIN_SDK:-26}
if (( android_api < 26 )); then
    echo 'Android builds require API 26 (AAudio).' >&2
    exit 2
fi
export OBSIDIAN_ANDROID_MIN_SDK="$android_api"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android${android_api}-clang"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/x86_64-linux-android${android_api}-clang"
export CC_x86_64_linux_android="$CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER"
export AR_x86_64_linux_android="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-ar"
case ${OBSIDIAN_ANDROID_ABI:-arm64-v8a} in
    arm64-v8a) rust_target=aarch64-linux-android; native_features=() ;;
    x86_64) rust_target=x86_64-linux-android; native_features=() ;;
    *) echo 'Supported Android build ABIs: arm64-v8a, x86_64 (emulator)' >&2; exit 1 ;;
esac
export OBSIDIAN_BUILD_ID="$(git rev-parse --short HEAD)-$(date -u +%Y%m%dT%H%M%SZ)"
export CC_aarch64_linux_android="$CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"
export AR_aarch64_linux_android="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-ar"
adb=("$ANDROID_HOME/platform-tools/adb")
if [[ -n ${ANDROID_SERIAL:-} ]]; then adb+=(-s "$ANDROID_SERIAL"); fi
apk="$root/android-launcher/app/build/outputs/apk/debug/app-debug.apk"
package="dev.obsidian.android${OBSIDIAN_ANDROID_DEBUG_SUFFIX:-.debug}"
private_ui="$root/.local/android/assets/assets/minecraft/textures/gui/bedrock"
check_private_ui() {
    local name
    for name in StoreTopBar gear chevron_left edit_box_indent chat_send button_borderless_light; do
        if [[ ! -s "$private_ui/ui/$name.png" ]]; then
            echo "Missing private UI resource: $name.png. Run tools/prepare_private_bedrock_assets.py with the owner's Bedrock resources." >&2
            return 1
        fi
    done
    if [[ -L "$private_ui" ]] || [[ -n $(find "$private_ui" -type l -print -quit) ]]; then
        echo 'Private UI resources must not contain symbolic links.' >&2
        return 1
    fi
}
install_private_ui() {
    check_private_ui
    # Replacing resources under a live shader renderer may trigger unsafe hot reloads.
    if "${adb[@]}" shell pidof "$package:game" >/dev/null 2>&1; then
        echo 'Save and close the game before repairing its UI resources.' >&2
        return 1
    fi
    local target="files/game/versions/26.3/resources/assets/minecraft/textures/gui/bedrock"
    "${adb[@]}" shell run-as "$package" mkdir -p "$target"
    tar -C "$private_ui" -cf - . | "${adb[@]}" shell -T run-as "$package" tar -xf - -C "$target"
    echo 'Installed the complete private UI overlay; worlds, settings and pack archives were preserved.'
}
case ${1:-build} in
    ui-resources-check) check_private_ui; echo 'Private chat/UI resources are present.' ;;
    ui-resources) install_private_ui ;;
    check) cargo check -p obsidian-android --target "$rust_target" "${native_features[@]}" ;;
    build)
        mkdir -p .local
        if [[ ! -f .local/android-debug.keystore ]]; then
            keytool -genkeypair -keystore .local/android-debug.keystore -storepass android \
                -keypass android -alias androiddebugkey -dname 'CN=Android Debug,O=Android,C=US' \
                -keyalg RSA -keysize 2048 -validity 10000
        fi
        # The incremental packager leaves the replaced library and dex as dead space
        # inside the old APK (tens of MB); start from a fresh file every time.
        rm -f "$apk"
        "$root/android-launcher/gradlew" --project-dir "$root/android-launcher" assembleDebug
        "$ANDROID_HOME/build-tools/36.0.0/zipalign" -c -P 16 4 "$apk"
        ;;
    native-lib)
        native_dir=${2:?Usage: tools/android.sh native-lib OUTPUT_DIRECTORY}
        cargo build --profile "${OBSIDIAN_RUST_PROFILE:-fast}" -p obsidian-android --target "$rust_target" "${native_features[@]}"
        mkdir -p "$native_dir"
        # The APK carries the library without its symbol table; target/ keeps the full one for crash traces.
        "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
            -o "$native_dir/libobsidian_android.so" "$root/target/$rust_target/${OBSIDIAN_RUST_PROFILE:-fast}/libobsidian_android.so"
        ;;
    install) "${adb[@]}" install -r "$apk" ;;
    run) "${adb[@]}" shell am start -W -n "$package/dev.obsidianreborn.android.MainActivity" ;;
    resources)
        source_dir=${2:?Usage: tools/android.sh resources PREPARED_RESOURCE_FOLDER}
        [[ -f "$source_dir/obsidian-resources.json" ]] || { echo 'Not a prepared Obsidian resource folder.' >&2; exit 1; }
        if [[ -d "$private_ui" ]]; then check_private_ui; fi
        if "${adb[@]}" shell pidof "$package:game" >/dev/null 2>&1; then
            echo 'Save and close the game before replacing its resources.' >&2
            exit 1
        fi
        app_home="files/game"
        "${adb[@]}" shell run-as "$package" mkdir -p "$app_home/versions/26.3/resources"
        # Base resources are shared and remain in legacyGameHome()/files/game;
        # mutable saves, options and add-ons follow the selected instance.
        tar -C "$source_dir" -cf - . | "${adb[@]}" shell -T run-as "$package" tar -xf - -C "$app_home/versions/26.3/resources"
        if [[ -d "$private_ui" ]]; then
            install_private_ui
        elif [[ -d "$root/.local/android/bedrock-controls/assets/minecraft/textures/gui/bedrock/controls" ]]; then
            tar -C "$root/.local/android/bedrock-controls" -cf - . | "${adb[@]}" shell -T run-as "$package" tar -xf - -C "$app_home/versions/26.3/resources"
            echo 'Installed the legacy private touch overlay (complete UI overlay unavailable).'
        fi
        ;;
    logs) "${adb[@]}" shell run-as "$package" cat "files/game/logs/latest.log" ;;
    *) echo 'Usage: tools/android.sh check|build|install|run|resources DIR|ui-resources|ui-resources-check|logs|native-lib OUTPUT_DIRECTORY' >&2; exit 2 ;;
esac

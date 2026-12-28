#!/usr/bin/env bash
# The release APK: ARM64, Android 8 (API 26) and newer.
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
cd "$root"
target=${1:-all}
obsidian_version=$(sed -n 's/^[[:space:]]*versionName = "\([^"]*\)".*/\1/p' "$root/android-launcher/app/build.gradle.kts")
[[ -n $obsidian_version ]] || { echo 'Cannot read the application version.' >&2; exit 2; }
case "$target" in
  arm64|all) ;;
  *) echo 'Usage: tools/build-obsidian-apk.sh [arm64]' >&2; exit 2 ;;
esac
mkdir -p "$root/.local/artifacts"
exec 9>"$root/.local/artifacts/.unified-build.lock"
flock -n 9 || { echo 'An Obsidian build is already running.' >&2; exit 3; }

build_apk() {
  local name=$1 abi=$2 api=$3
  OBSIDIAN_ANDROID_ABI="$abi" OBSIDIAN_ANDROID_MIN_SDK="$api" bash "$root/tools/android.sh" build
  local output="$root/.local/artifacts/Obsidian-${obsidian_version}-${name}.apk"
  local staged="${output}.tmp.$$"
  cp "$root/android-launcher/app/build/outputs/apk/debug/app-debug.apk" "$staged"
  mv -f "$staged" "$output"
  sha256sum "$output"
}

if [[ $target == arm64 || $target == all ]]; then
  build_apk arm64-v8a-api26 arm64-v8a 26
fi

#!/usr/bin/env bash
# Prepares the Java engine (Minecraft Java 1.8.9 inside Obsidian) from a Zalith Launcher 2
# checkout and its built APK. Everything lands in .local/android/java-engine/ (never in git):
#   assets/java-engine/natives.tar.xz  the native bridge, gl4es, OpenAL, hooks, libc++ (extracted
#     to files/ on first use: the APK keeps its own libraries unextracted)
#   assets/java-engine/  Java 8 for Android, LWJGL 3.3.3 with its LWJGL 2 layer, Cacio, log4j fix
# Usage: tools/prepare_java_engine.sh [zalith-checkout] [zalith-apk]
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
zalith="${1:-$root/../mc189-launcher-ref/zalith2}"
apk="${2:-$zalith/ZalithLauncher/build/outputs/apk/debug/ZalithLauncher-Debug-2.8.2.apk}"
out="$root/.local/android/java-engine"
src="$zalith/ZalithLauncher/src/main/assets"
[[ -f "$apk" ]] || { echo "No Zalith APK at $apk" >&2; exit 1; }
[[ -d "$src/runtimes/jre-8" ]] || { echo "No Zalith checkout at $zalith" >&2; exit 1; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
rm -rf "$out"
mkdir -p "$work/natives" "$out/assets/java-engine"

# ByteHook is not here: its Gradle dependency already puts it in the APK (one copy).
libs=(pojavexec pojavexec_awt exithook linkerhook gl4es_114 openal jnidispatch
      awt_headless awt_xawt jsound driver_helper cutils c++_shared unpack200)
unzip -q "$apk" 'lib/arm64-v8a/*' 'assets/app_runtime/lwjgl/3.3.3/*' -d "$work"
for l in "${libs[@]}"; do cp "$work/lib/arm64-v8a/lib$l.so" "$work/natives/"; done

engine="$out/assets/java-engine"
mkdir -p "$engine/jre-8"
tar -xJf "$src/runtimes/jre-8/universal.tar.xz" -C "$engine/jre-8"
tar -xJf "$src/runtimes/jre-8/bin-arm64.tar.xz" -C "$engine/jre-8"
# Android assets keep no symlinks: replace each by what it points to.
find "$engine/jre-8" -type l | while read -r link; do
    target="$(readlink -f "$link")"
    rm "$link"
    if [[ -e "$target" ]]; then cp -r "$target" "$link"; fi
done

# Minecraft never loads Nashorn (JavaScript) or the CLDR locale data (Java 8 uses its own).
rm -f "$engine"/jre-8/lib/ext/{nashorn,cldrdata}.jar.pack
# LWJGL loads FreeType by its plain name.
ft="$(find "$engine/jre-8" -name libfreetype.so.6 | head -1)"
[[ -n "$ft" ]] && mv "$ft" "${ft%.6}"
mkdir -p "$engine/lwjgl"
cp "$work"/assets/app_runtime/lwjgl/3.3.3/*.jar "$engine/lwjgl/"
cp "$work"/assets/app_runtime/lwjgl/3.3.3/natives/arm64-v8a/*.so "$engine/lwjgl/"
# 1.8.9 draws with OpenGL through gl4es: Vulkan, shader compilers, VMA, NanoVG and tinyfd stay out.
rm -f "$engine"/lwjgl/lwjgl-{vulkan,shaderc,spvc,vma,nanovg,tinyfd}.jar \
      "$engine"/lwjgl/lib{shaderc,lwjgl_vma,lwjgl_nanovg,lwjgl_tinyfd,spirv-cross-c-shared}.so
mkdir -p "$engine/caciocavallo"
cp "$src"/components/caciocavallo/*.jar "$engine/caciocavallo/"
cp "$src/components/log4j-1.7.xml" "$engine/"

# One xz archive: a quarter smaller than the APK's own compression. The phone unpacks it
# again whenever the stamp changes.
stamp="$(cd "$engine" && find . -type f -print0 | sort -z | xargs -0 sha1sum | sha1sum | cut -c1-16)"
packed="$out/assets/java-engine.tar.xz"
XZ_OPT=-9e tar --owner=0 --group=0 -cJf "$packed" -C "$engine" .
rm -rf "$engine"
mkdir -p "$engine"
mv "$packed" "$engine/engine.tar.xz"
echo "$stamp" > "$engine/version"
XZ_OPT=-9e tar --owner=0 --group=0 -cJf "$engine/natives.tar.xz" -C "$work/natives" .
(cd "$work/natives" && find . -type f -print0 | sort -z | xargs -0 sha1sum | sha1sum | cut -c1-16) > "$engine/natives.version"
du -sh "$engine"
echo "Java engine ready in $out ($stamp)"

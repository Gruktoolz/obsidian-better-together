#!/bin/sh
# Called inside rust:alpine3.22 by game-build.yml, without release credentials.
set -eu

apk add --no-cache build-base pkgconf alsa-lib-dev eudev-dev python3 git
git config --global --add safe.directory /work
# Match the stable channel used by the other release jobs, not the image's bundled Rust.
rustup update stable --no-self-update
export RUSTUP_TOOLCHAIN=stable
rustup component add llvm-tools

# Static musl cannot dlopen the graphics/window libraries. Keep audio and controllers,
# and link against Alpine's native libraries rather than Ubuntu's glibc libraries.
export RUSTFLAGS='-C target-feature=-crt-static'
target=x86_64-unknown-linux-musl
bin="target/$target/release"
cargo build --release --locked --target "$target" \
  -p obsidian-official --bin obsidian-official -p obsidian-client-lib --bin obsidian-ctl \
  -p obsidian-prepare --bin obsidian-prepare -p obsidian-server --bin obsidian-server
# The official game (obsidian-client's with Obsidian's own parts, docs/layers.md) is what players
# get, under the game's name.
cp -f "$bin/obsidian-official" "$bin/obsidian-client"

set -- "$bin/obsidian-client" "$bin/obsidian-ctl" "$bin/obsidian-prepare" "$bin/obsidian-server"
python3 tools/check_imports.py --musl "$@"
python3 tools/check_cpu_baseline.py "$@"

# Even --help must never touch real player data.
export OBSIDIAN_HOME="$(mktemp -d)"
export OBSIDIAN_LAUNCHER_HOME="$(mktemp -d)"
export XDG_DATA_HOME="$(mktemp -d)"
export XDG_CONFIG_HOME="$(mktemp -d)"
export OBSIDIAN_LAUNCHER_NO_SELF_UPDATE=1 OBSIDIAN_NO_AUDIO=1
"$bin/obsidian-client" --help > "$OBSIDIAN_HOME/client-help"
grep -q -- '--resources' "$OBSIDIAN_HOME/client-help"
"$bin/obsidian-ctl" --help > /dev/null
"$bin/obsidian-prepare" --help > "$OBSIDIAN_HOME/prepare-help"
grep -q -- '--minecraft-dir' "$OBSIDIAN_HOME/prepare-help"
for binary in obsidian-prepare obsidian-server; do
  test "$("$bin/$binary" --version)" = "$binary $OBSIDIAN_VERSION"
done

cargo run --locked --target "$target" -p xtask -- package \
  "$bin/obsidian-client" dist/obsidian-linux-musl-x86_64
tar -C dist -czf dist/obsidian-linux-musl-x86_64.tar.gz obsidian-linux-musl-x86_64

# Built from the repository root: docker build -f crates/obsidian-mod-registry/Dockerfile .
FROM rust:1-slim AS build
WORKDIR /src
# The root manifest only for the shared crate's workspace settings (edition, lints).
COPY Cargo.toml Cargo.toml
# Every crate the registry's Cargo.lock builds from a path (tests/test_service_images.py checks the list); cargo needs
# an optional dependency's manifest even with its feature off (obsidian-shader-api).
COPY crates/obsidian-mods crates/obsidian-mods
COPY crates/obsidian-release-sign crates/obsidian-release-sign
COPY crates/obsidian-shader-api crates/obsidian-shader-api
COPY crates/obsidian-mod-registry crates/obsidian-mod-registry
RUN cargo build --release --locked --manifest-path crates/obsidian-mod-registry/Cargo.toml

FROM debian:stable-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates && rm -rf /var/lib/apt/lists/*
COPY --from=build /src/crates/obsidian-mod-registry/target/release/obsidian-mod-registry /usr/local/bin/
ENV REGISTRY_DB=/data/registry.sqlite3
# Railway mounts the ratings' volume at /data owned by root: hand it to nobody, then run as nobody (setpriv is
# util-linux's, in every Debian image).
CMD ["sh", "-c", "mkdir -p /data && chown nobody:nogroup /data && exec setpriv --reuid=nobody --regid=nogroup --clear-groups obsidian-mod-registry"]

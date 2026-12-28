# Built from the repository root: docker build -f crates/obsidian-telemetry-server/Dockerfile .
FROM rust:1-slim AS build
WORKDIR /src
# The root manifest only for the shared crate's workspace settings (edition, lints).
COPY Cargo.toml Cargo.toml
# Every crate the server's Cargo.lock builds from a path (tests/test_service_images.py checks the list).
COPY crates/obsidian-addresses crates/obsidian-addresses
COPY crates/obsidian-core crates/obsidian-core
COPY crates/obsidian-hooks crates/obsidian-hooks
COPY crates/obsidian-platform crates/obsidian-platform
COPY crates/obsidian-system crates/obsidian-system
COPY crates/obsidian-telemetry crates/obsidian-telemetry
COPY crates/obsidian-telemetry-server crates/obsidian-telemetry-server
RUN cargo build --release --locked --manifest-path crates/obsidian-telemetry-server/Cargo.toml

FROM debian:stable-slim
COPY --from=build /src/crates/obsidian-telemetry-server/target/release/obsidian-telemetry-server /usr/local/bin/
# Railway's proxy sets X-Real-IP to the client's address; it is the header the server read first before
# OBSIDIAN_TELEMETRY_CLIENT_IP_HEADER existed, so this keeps the same address for the rate limits (README "Hosting").
ENV OBSIDIAN_TELEMETRY_DB=/data/telemetry.sqlite3 OBSIDIAN_TELEMETRY_TRUST_PROXY=1 \
    OBSIDIAN_TELEMETRY_CLIENT_IP_HEADER=x-real-ip
CMD ["obsidian-telemetry-server"]

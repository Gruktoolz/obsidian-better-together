# The Play with friends relay, for anyone to run (docs/play-with-friends.md, "Running your own relay").
# Build context: the repository root (the workspace's manifests and lockfile):
#   docker build -f crates/obsidian-relay/Dockerfile -t obsidian-relay .
FROM rust:1-slim-bookworm AS build
WORKDIR /src
COPY . .
RUN cargo build --release --locked -p obsidian-relay \
    && cp target/release/obsidian-relay /obsidian-relay

FROM debian:bookworm-slim
COPY --from=build /obsidian-relay /usr/local/bin/obsidian-relay
ENV PORT=7000
EXPOSE 7000
USER nobody
CMD ["obsidian-relay"]

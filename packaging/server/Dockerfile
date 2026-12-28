# obsidian-server in a container (docs/server.md, section 3). Build context: the repository root:
#   docker build -f packaging/server/Dockerfile -t obsidian-server .
#
# The image holds none of Minecraft's files. Prepare them on the host from your own Minecraft 26.3
# (obsidian-prepare --prepare, see packaging/PLAY.txt) and mount the folder it writes, read-only:
#   docker run -d --name obsidian -p 25565:25565 --stop-timeout 180 \
#     -v obsidian-data:/data \
#     -v /path/to/.local/obsidian-client/26.3:/opt/obsidian/.local/obsidian-client/26.3:ro \
#     -e OBSIDIAN_EULA=true -e OBSIDIAN_WHITELIST=true -e OBSIDIAN_PLAYERS=Alex,Steve -e OBSIDIAN_OP=Alex \
#     obsidian-server
#
# OBSIDIAN_EULA=true accepts the Minecraft EULA (https://aka.ms/MinecraftEULA) for this server. The first
# start writes /data/server.toml from OBSIDIAN_* (EULA, WORLD, SEED, PORT, WHITELIST, PLAYERS, OP); later
# starts use the file. Manage it with `docker exec obsidian obsidian-server status|cmd|backup|logs ...`.
FROM rust:1-slim-bookworm AS build
WORKDIR /src
COPY . .
# The server build of the game (no sound, no controllers: it needs neither ALSA nor udev) as obsidian-engine.
RUN cargo build --release --locked -p obsidian-client --no-default-features --bin obsidian-client \
    && cargo build --release --locked -p obsidian-server --bin obsidian-server \
    && mkdir /out && cp target/release/obsidian-client /out/obsidian-engine && cp target/release/obsidian-server /out/

FROM debian:bookworm-slim
RUN useradd --system --home-dir /data --shell /usr/sbin/nologin obsidian \
    && mkdir -p /data /opt/obsidian/.local/obsidian-client \
    && chown obsidian:obsidian /data
COPY --from=build /out/ /opt/obsidian/
ENV PATH=/opt/obsidian:$PATH \
    OBSIDIAN_NO_AUDIO=1
WORKDIR /data
VOLUME /data
EXPOSE 25565
USER obsidian
# SIGTERM makes obsidian-server stop the game cleanly (it saves first): give it --stop-timeout 180.
CMD ["sh", "-c", "test -f server.toml || obsidian-server init --yes || exit 1; exec obsidian-server run"]

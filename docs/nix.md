# Nix and NixOS

The repository is a flake (`flake.nix`, and the game's packages in `nix/`). It builds Obsidian from source with nixpkgs'
`rustPlatform` and holds none of Mojang's files: the game files still come from `obsidian-prepare` and your own
copy of Minecraft 26.3, as everywhere else ([hosting.md](hosting.md), step 2).

| Package | What | Systems |
|---|---|---|
| `obsidian-server` | `obsidian-server`, with `obsidian-engine` (the game without sound or controllers) beside it | Linux, macOS (Apple Silicon) |
| `obsidian-engine` | The server build of the game alone | Linux, macOS |
| `obsidian-prepare` | `obsidian-prepare`, with a JDK 25 for the exporters it compiles | Linux, macOS |
| `obsidian-client` | The game and `obsidian-ctl` | Linux, macOS |
| `obsidian-launcher` | The launcher in an FHS environment (it builds native mods with Cargo) | Linux |

```sh
nix run github:Gruktoolz/obsidian-better-together#obsidian-server -- --version
nix profile install github:Gruktoolz/obsidian-better-together#obsidian-server
```

`overlays.default` adds them to `pkgs`; on Linux, `nix develop` gives the build environment of the workspace.

## Preparing the game files

`obsidian-prepare` works in a writable folder (its pinned hashes, the exporters' sources, scratch files). The
Nix wrapper copies one to `$OBSIDIAN_PREPARE_ROOT`, by default `~/.local/share/obsidian-nix/prepare`, unless you
pass `--root`. Write the files where you want them with `--output`:

```sh
obsidian-prepare --prepare --server-jar ~/Downloads/server.jar --output ~/obsidian/26.3
```

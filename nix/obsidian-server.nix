# obsidian-server: server.toml, the CLI and the supervisor. It finds the game beside itself, so the
# engine is linked into the same bin/ (crates/obsidian-server/src/engine.rs `program_in`).
{
  lib,
  rustPlatform,
  pkg-config,
  callPackage,
  obsidian-engine,
  version,
}:
rustPlatform.buildRustPackage {
  pname = "obsidian-server";
  inherit version;
  src = callPackage ./source.nix { };
  cargoLock.lockFile = ../Cargo.lock;

  cargoBuildFlags = [
    "--package=obsidian-server"
    "--bin=obsidian-server"
  ];

  nativeBuildInputs = [ pkg-config ];

  doCheck = false;

  postInstall = ''
    ln -s ${lib.getExe obsidian-engine} $out/bin/obsidian-engine
  '';

  passthru.engine = obsidian-engine;

  meta = {
    description = "Host a Minecraft: Java Edition 26.3 server with Obsidian, the game rewritten in Rust";
    longDescription = ''
      Holds none of Mojang's files: the server reads the game files you prepare from your own copy of
      Minecraft 26.3 with obsidian-prepare (docs/hosting.md).
    '';
    homepage = "https://github.com/Gruktoolz/obsidian-better-together";
    license = lib.licenses.mit;
    mainProgram = "obsidian-server";
    platforms = lib.platforms.linux ++ lib.platforms.darwin;
  };
}

# The server build of the game (`obsidian-client --no-default-features`): the game without sound,
# controllers or Obsidian's online extras, so it links neither ALSA nor udev. obsidian-server runs it
# headless as `obsidian-engine` (docs/hosting.md, packaging/server/Dockerfile).
{
  lib,
  rustPlatform,
  pkg-config,
  callPackage,
  version,
}:
rustPlatform.buildRustPackage {
  pname = "obsidian-engine";
  inherit version;
  src = callPackage ./source.nix { };
  cargoLock.lockFile = ../Cargo.lock;

  cargoBuildFlags = [
    "--package=obsidian-client"
    "--bin=obsidian-client"
  ];
  buildNoDefaultFeatures = true;

  nativeBuildInputs = [ pkg-config ];

  # The game's tests read the prepared vanilla files in .local/, which a build never has.
  doCheck = false;

  postInstall = ''
    mv $out/bin/obsidian-client $out/bin/obsidian-engine
  '';

  meta = {
    description = "Obsidian's headless game engine, run by obsidian-server";
    homepage = "https://github.com/Gruktoolz/obsidian-better-together";
    license = lib.licenses.mit;
    mainProgram = "obsidian-engine";
    platforms = lib.platforms.linux ++ lib.platforms.darwin;
  };
}

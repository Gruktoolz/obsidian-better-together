# The game (obsidian-client, with sound, controllers and Obsidian's extras) and obsidian-ctl, the tool
# that drives it (docs/agent-control.md). Start it with `obsidian-client --resources DIR`, DIR being
# what obsidian-prepare wrote.
{
  lib,
  stdenv,
  rustPlatform,
  pkg-config,
  callPackage,
  alsa-lib,
  udev,
  vulkan-loader,
  wayland,
  libxkbcommon,
  libx11,
  libxcursor,
  libxi,
  libxrandr,
  libxcb,
  version,
}:
let
  # wgpu and winit open these with dlopen, so the linker never records them.
  dlopened = [
    vulkan-loader
    wayland
    libxkbcommon
    libx11
    libxcursor
    libxi
    libxrandr
    libxcb
  ];
in
rustPlatform.buildRustPackage {
  pname = "obsidian-client";
  inherit version;
  src = callPackage ./source.nix { };
  cargoLock.lockFile = ../Cargo.lock;

  cargoBuildFlags = [
    "--package=obsidian-client"
    "--bin=obsidian-client"
    "--package=obsidian-client-lib"
    "--bin=obsidian-ctl"
  ];

  nativeBuildInputs = [ pkg-config ];
  buildInputs = lib.optionals stdenv.hostPlatform.isLinux [
    alsa-lib
    udev
  ];

  doCheck = false;

  postFixup = lib.optionalString stdenv.hostPlatform.isLinux ''
    patchelf --add-rpath ${lib.makeLibraryPath dlopened} $out/bin/obsidian-client
  '';

  meta = {
    description = "Obsidian, Minecraft: Java Edition 26.3 rewritten in Rust, and obsidian-ctl";
    homepage = "https://github.com/Gruktoolz/obsidian-better-together";
    license = lib.licenses.mit;
    mainProgram = "obsidian-client";
    platforms = lib.platforms.linux ++ lib.platforms.darwin;
  };
}

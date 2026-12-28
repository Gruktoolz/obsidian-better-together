# Obsidian Better Together

**Español** · [English](#english)

Obsidian Better Together es un proyecto de código abierto para llevar una
experiencia de juego compatible con Minecraft: Java Edition 26.3 a Android,
con controles táctiles pensados para el teléfono y una comunidad que prueba,
reporta y mejora cada versión beta.

El motor está escrito en Rust y se comparte con el cliente de escritorio que
vive en este mismo repositorio. El trabajo de Obsidian se concentra en la
capa Android: el lanzador, los controles en pantalla, el rendimiento en
hardware real y que tus mundos se guarden bien.

## Estado actual

- **Beta.** La versión pública más reciente está en
  [Releases](https://github.com/Gruktoolz/obsidian-better-together/releases)
  (Android ARM64). Espera fallos: por eso existen las betas.
- Requiere Android ARM64 (API 29 o superior).
- El detalle honesto de qué está verificado y qué falta está en
  [docs/android.md](docs/android.md).

## Qué no es

- No es un producto oficial de Mojang ni de Microsoft, y no está afiliado a
  ellos.
- No incluye Minecraft, ni su código, ni sus recursos. Juegas con tu propia
  copia del juego y tu propia cuenta.
- No es un APK de Bedrock ni una copia de otra edición: es un cliente propio
  en Rust.

## Probarlo

1. Descarga el APK ARM64 más reciente desde
   [Releases](https://github.com/Gruktoolz/obsidian-better-together/releases).
2. Instálalo en tu teléfono Android ARM64.
3. Sigue las indicaciones de la app para preparar tus recursos desde tu
   propia copia del juego.

## Compilar desde el código

La guía completa, con requisitos (Rust estable, target
`aarch64-linux-android`, SDK/NDK de Android) y comandos, está en
[docs/android.md](docs/android.md). En resumen:

```sh
rustup target add aarch64-linux-android
cargo install cargo-apk --locked
bash tools/android.sh check
bash tools/android.sh build
```

La documentación general del proyecto está en
[docs/README.md](docs/README.md) y la de la capa Android en español en
[obsidian/README.md](obsidian/README.md).

## Reportar errores

Abre un issue en
[GitHub Issues](https://github.com/Gruktoolz/obsidian-better-together/issues)
con:

- modelo del teléfono y versión de Android;
- versión de Obsidian que instalaste;
- qué hiciste, qué esperabas y qué pasó;
- captura o video si se puede.

Un reporte claro vale más que diez mensajes de «no funciona»: con eso se
puede reproducir el fallo y corregirlo.

## Contribuir

Lee [CONTRIBUTING.md](CONTRIBUTING.md) y el [ROADMAP.md](ROADMAP.md) antes
de abrir un pull request. Las pruebas en teléfonos reales, los reportes bien
hechos y las traducciones también son contribuciones.

## Licencia

Obsidian Better Together es software libre bajo la licencia MIT: ver
[LICENSE](LICENSE). Los avisos de terceros están en
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Este proyecto incluye código derivado de Horizon, cuyo aviso de copyright se
conserva en [LICENSE](LICENSE) como exige la licencia MIT:
Copyright (c) 2026 Ludovic Marie and the Horizon contributors.

---

## English

Obsidian Better Together is an open-source project bringing a game
experience compatible with Minecraft: Java Edition 26.3 to Android, with
touch controls designed for phones and a community that tests, reports and
improves every beta release.

The engine is written in Rust and shared with the desktop client in this
same repository. Obsidian's own work focuses on the Android layer: the
launcher, on-screen controls, performance on real hardware, and keeping
your worlds safe.

### Current status

- **Beta.** The latest public build is on
  [Releases](https://github.com/Gruktoolz/obsidian-better-together/releases)
  (Android ARM64). Expect bugs: that is what betas are for.
- Requires Android ARM64 (API 29 or newer).
- An honest list of what is verified and what is still missing lives in
  [docs/android.md](docs/android.md).

### What it is not

- Not an official Mojang or Microsoft product, and not affiliated with
  them.
- It does not include Minecraft, its code, or its assets. You play with
  your own copy of the game and your own account.
- Not a Bedrock APK or a copy of another edition: it is its own Rust
  client.

### Try it

1. Download the latest ARM64 APK from
   [Releases](https://github.com/Gruktoolz/obsidian-better-together/releases).
2. Install it on your ARM64 Android phone.
3. Follow the app's prompts to prepare resources from your own copy of the
   game.

### Build from source

The full guide, with requirements (stable Rust, the
`aarch64-linux-android` target, Android SDK/NDK) and commands, is in
[docs/android.md](docs/android.md). In short:

```sh
rustup target add aarch64-linux-android
cargo install cargo-apk --locked
bash tools/android.sh check
bash tools/android.sh build
```

General project documentation is in [docs/README.md](docs/README.md), and
the Android layer documentation in Spanish is in
[obsidian/README.md](obsidian/README.md).

### Reporting bugs

Open an issue on
[GitHub Issues](https://github.com/Gruktoolz/obsidian-better-together/issues)
with:

- phone model and Android version;
- the Obsidian version you installed;
- what you did, what you expected, and what happened;
- a screenshot or video if you can.

One clear report is worth more than ten "it doesn't work" messages: it lets
us reproduce the bug and fix it.

### Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md) and [ROADMAP.md](ROADMAP.md)
before opening a pull request. Testing on real phones, well-written bug
reports and translations are contributions too.

### License

Obsidian Better Together is free software under the MIT license: see
[LICENSE](LICENSE). Third-party notices are in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

This project includes code derived from Horizon, whose copyright notice is
kept in [LICENSE](LICENSE) as the MIT license requires:
Copyright (c) 2026 Ludovic Marie and the Horizon contributors.

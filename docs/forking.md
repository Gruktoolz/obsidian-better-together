# Forking: Obsidian's extras and the vanilla game

Obsidian is the vanilla game plus a few things of its own: cosmetics, Play with Friends, the
official server in the list, its settings pages. In the code they sit behind one Cargo feature,
`obsidian-extras`, on by default, so a fork can build without them or delete them. Players always
get the full Obsidian: there is no setting, flag or variable that turns the extras off.
Optimizations are not extras; they are part of the game in every build.

## Building without Obsidian's extras

```sh
cargo build --release -p obsidian-client --no-default-features --features audio,controllers
```

Best effort: CI builds and tests the default only. The server build (`--no-default-features`,
docs/server.md) compiles the same gates, so the code keeps compiling, but nobody plays it as a
client before a release. [Gruktoolz/obsidian-better-together-plain](https://github.com/Gruktoolz/obsidian-better-together-plain)
builds it from each official release tag, unsigned.

What changes in that build:

| Extra | Where it lives | The gate |
|---|---|---|
| Cosmetics, emotes and the emote wheel, "Show me as an Obsidian player" | `game/cosmetics.rs` (+ `cosmetics/fx.rs`, `cosmetics/emotes.rs`, `cosmetics/emote_wheel.rs`), crate `obsidian-cosmetics` | `game::cosmetics::enabled()`: the service is never asked, nothing is drawn, B opens no wheel |
| The official server added to the server list, the withdrawn partner server taken out | crate `obsidian-official-servers` | registered only by the official executable (`obsidian-official`); obsidian-client's own executable has none |
| Obsidian Settings (Extras, PvP & HUD, Splitscreen, Studio, AI Agent) and Mods (with the registry browser) | `options_ui.rs` (`Page::Obsidian` and below), `extras_ui.rs`, `extras.rs`, `pvp.rs`, `game/extras.rs`, `game/tweaks.rs`, `extras_hud.rs` | the Options screen shows vanilla's greyed Telemetry Data instead (`options_ui::OBSIDIAN_EXTRAS`, set in `entry.rs`) |
| Discord Rich Presence and its switch | crate `obsidian-discord` | registered only by the official executable (`obsidian-official`); obsidian-client's own executable has none |
| Play with Friends | hosting: `game/friends.rs`, `game/friends/screen.rs`; joining: crate `obsidian-friends` (`game`) | hosting: the `friends` feature (`game/friends_off.rs` stands in); joining: only the official executable registers it ([layers.md](layers.md#how-an-obsidian-crate-plugs-in)) |
| The anonymous "I'm playing" ping | crate `obsidian-heartbeat` | not in obsidian-client at all: only the official executable (`obsidian-official`) registers it ([layers.md](layers.md#how-an-obsidian-crate-plugs-in)) |

Credits & Attribution then says where the official build is (`obsidian.plain.official`).

`grep -rn obsidian-extras crates/` lists every gate. Apart from the `friends` feature above, the gates
are `cfg!(feature = "obsidian-extras")`: both sides compile in every build, so no stub has to follow
the code it replaces. To remove an extra for good, delete its files from the table and the lines its
gate guards.

## Not behind the feature

- The launcher (`launcher/`) holds the Wardrobe, the Shop, the featured servers page, its themes,
  the telemetry consent and updates. A build of the game alone has none of them; without the
  launcher's consent the game keeps no crash or performance report (docs/telemetry.md).
- The graphics screen's fullbright, dynamic lights and hiding block-break particles: renderer
  options, off by default (docs/extras.md). A `obsidian-extras.txt` left by an official install is
  still read.
- The mod runtime: nothing installs a mod without the launcher, so it stays idle.
- The `obsidian` brand reply to an Obsidian server, for its protocol extensions (`net.rs`).
- Agent control (`--control`, `obsidian-ctl`), controllers, HDR, shader packs.

## Microsoft sign-in in a fork

Obsidian's Microsoft sign-in runs under one Azure app registration, whose client ID release builds
read from the repository variable `OBSIDIAN_MSA_CLIENT_ID` (docs/microsoft-account.md). That
registration, and Mojang's approval of it for the Minecraft services, are for Obsidian's own builds
only. They do not pass to forks, ports or derived launchers, whatever their licence.

- A fork, port or derived launcher that signs players in registers its own Azure app and applies for
  its own approval from Mojang/Microsoft (the App ID review in docs/microsoft-account.md).
- Its builds must not ship, embed, download or otherwise fetch Obsidian's client ID, and must not tell
  players to set `OBSIDIAN_MSA_CLIENT_ID` to it. Sign-ins made with it would appear to Microsoft and
  Mojang as Obsidian's, which the project does not accept.
- The MIT licence covers the code, not the app registration: copying the code gives no right to use
  Obsidian's client ID.
- Obsidian may restrict, rotate or revoke its client ID at any time, which breaks every build that
  uses it, and reports misuse to Microsoft, Mojang and the hosting platform.

A build made from source without a client ID of its own says that sign-in is not configured; that is
the expected state for a fork until its own app is approved.

//! The official game: the platform's game (`obsidian-game`) with Obsidian's own in-game parts
//! plugged in through the platform's hooks (docs/layers.md, "How a Obsidian crate plugs in").
//! The release builds ship its executable under the game's name, `obsidian-client`
//! (`game-build.yml`); obsidian-client keeps its own plain executable.
//!
//! Each Obsidian crate that runs in the game gives a `&'static` value implementing
//! `obsidian_platform::hooks::Hooks`, and its settings store and pages if it has any, and
//! [`register`] adds them. Nothing here depends on an engine crate.
#![forbid(unsafe_code)]

use obsidian_platform::hooks::{self, Hooks};
use obsidian_platform::{pages, settings};

/// Every Obsidian part in the game, in the order its hooks run.
const PARTS: [&dyn Hooks; 4] = [
    // The anonymous "I'm playing" ping.
    &obsidian_heartbeat::HOOKS,
    // Play with Friends: `friend:` addresses join through its tunnel.
    &obsidian_friends::game::HOOKS,
    // The official server in the player's server list.
    &obsidian_official_servers::HOOKS,
    // "Playing Obsidian" on the player's Discord profile.
    &obsidian_discord::HOOKS,
];
/// Their settings, in the player's settings files.
const STORES: [&dyn settings::Store; 1] = [&obsidian_discord::SETTING];
/// Their rows and pages in the options screens.
const PAGES: [&dyn pages::Page; 1] = [&obsidian_discord::SECTION];

/// Registers Obsidian's in-game parts with the game. The executable calls it before it runs the
/// game, and so does the launcher's generated executable for native mods.
pub fn register() {
    let late = PARTS.into_iter().map(hooks::register);
    let late = late.chain(STORES.into_iter().map(settings::register));
    for result in late.chain(PAGES.into_iter().map(pages::register)) {
        if let Err(e) = result {
            // The executable registered after starting the game: a bug, not a player's problem.
            log::warn!("Obsidian: an in-game part did not register: {e}");
        }
    }
}

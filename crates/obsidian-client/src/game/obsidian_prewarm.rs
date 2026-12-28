//! Obsidian (module `precarga`): what a game that started hidden behind the launcher does when Play
//! arrives. The launcher writes the account and the skin only at Play, so the options the engine
//! read at its start are the previous ones; `Options::read` takes the new session file (one use) and
//! sets the signed-in account (`auth::set_current`), and the name the game plays under follows.
use super::{Game, launch_options::Options};

impl Game<'_> {
    pub(super) fn refresh_launch_options(&mut self) {
        match Options::read() {
            Ok(Some(fresh)) => {
                self.options.player_name = fresh.player_name;
                self.options.server = fresh.server.clone();
                if let Some(address) = fresh.server {
                    let name = self.options.player_name();
                    self.pending_entry = Some(super::PendingWorldEntry::Server {
                        address,
                        name,
                        cookies: None,
                        lan: false,
                        realm: false,
                    });
                }
                log::info!("Obsidian: launch options read again after Play (hidden start)");
            }
            Ok(None) => {}
            Err(error) => log::warn!("Obsidian: launch options not read again: {error}"),
        }
        // The launcher may have installed or switched mods while the game waited hidden: the
        // list this process loaded at its start would overwrite theirs the next time settings
        // are saved (module `contenido-catalogo`).
        let dir = obsidian_client::logging::game_home();
        let fresh = obsidian_client::mod_list::ModList::load(&obsidian_client::logging::shared_dir(&dir));
        // obsidian:hook contenido-catalogo
        self.settings.mods.enabled = fresh.enabled;
        self.settings.mods.disabled = fresh.disabled;
    }
}

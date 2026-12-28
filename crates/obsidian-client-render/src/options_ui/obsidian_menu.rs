//! Obsidian's semantic menu (Android only; docs: obsidian/modulos/menu-semantico.md). The main
//! screen lists the destinations of PROPUESTA_ORDEN_SEMANTICO, and some pages compose or extend
//! the engine's own rows: every switch keeps its identity, default and dependency, only where it
//! is shown changes. Desktop never reaches this file's pages (`enabled` is false there).
//!
//! The engine's rows are not copied here: a page that is only extended asks the engine
//! (`list_rows_engine`) and appends its own rows after them.
use super::*;

#[cfg(test)]
thread_local! {
    /// A test's own choice of menu, instead of the platform's (`force`).
    static FORCED: std::cell::Cell<Option<bool>> = const { std::cell::Cell::new(None) };
}

/// Whether the semantic menu is shown: the phone build, with obsidian-extras.
pub(super) fn enabled() -> bool {
    #[cfg(test)]
    if let Some(on) = FORCED.get() {
        return on;
    }
    cfg!(target_os = "android") && obsidian_extras()
}

/// Tests choose the menu on their own thread.
#[cfg(test)]
pub(super) fn force(on: bool) {
    FORCED.set(Some(on));
}

/// The main screen's entries, in two columns, in the order of the proposal. Language is not
/// offered to a split-screen guest, as before.
pub(super) fn main_entries(split_guest: bool) -> Vec<(&'static str, Option<Page>)> {
    vec![
        ("options.video", Some(Page::Graphics)),
        ("options.sounds", Some(Page::Sound)),
        ("obsidian.menu.gameplay", Some(Page::Controls)),
        ("options.accessibility", Some(Page::Accessibility)),
        ("obsidian.menu.interface", Some(Page::Interface)),
        ("options.chat", Some(Page::Chat)),
        ("options.skinCustomisation", Some(Page::Skin)),
        ("options.online", Some(Page::Online)),
        ("options.language", (!split_guest).then_some(Page::Language)),
        ("obsidian.menu.content", Some(Page::Content)),
        ("obsidian.menu.tools", Some(Page::Tools)),
        ("options.credits_and_attribution", Some(Page::Credits)),
    ]
}

/// The rows of a page the semantic menu composes or extends; `None` for the engine's own page.
pub(super) fn rows(ui: &OptionsUi, s: &Settings) -> Option<Vec<Row>> {
    if !enabled() {
        return None;
    }
    Some(match ui.page() {
        Page::Interface => interface(ui, s),
        Page::Tools => tools(ui, s),
        Page::Content => content(ui, s),
        Page::Skin => extend(ui.list_rows_engine(s), skin(ui, s)),
        Page::Online => extend(ui.list_rows_engine(s), online(ui, s)),
        Page::Controls => extend(controls_base(ui, s), controls(ui, s)),
        Page::Accessibility => accessibility(s),
        Page::Sound => extend(ui.list_rows_engine(s), sound(ui, s)),
        Page::Chat => extend(ui.list_rows_engine(s), chat(ui, s)),
        _ => return None,
    })
}

fn extend(mut rows: Vec<Row>, more: Vec<Row>) -> Vec<Row> {
    rows.extend(more);
    rows
}

/// Two extras to a row, as the engine's Extras page laid them out.
fn extra_pairs(ui: &OptionsUi, s: &Settings, items: &[crate::extras::Item]) -> Vec<Row> {
    items
        .chunks(2)
        .map(|pair| {
            Row::Buttons(
                ui.extra_button(s, pair[0]),
                pair.get(1).map(|&item| ui.extra_button(s, item)),
            )
        })
        .collect()
}

/// The section a PvP & HUD header belongs to on the Interface page; `None` leaves it on Chat.
fn interface_section(header: &str) -> Option<&'static str> {
    Some(match header {
        "obsidian.pvp.header.hud" => "obsidian.interface.hud",
        "obsidian.pvp.header.crosshair"
        | "obsidian.pvp.header.outline"
        | "obsidian.pvp.header.hit" => "obsidian.interface.aim",
        "obsidian.pvp.header.items" | "obsidian.pvp.header.visual" | "obsidian.pvp.header.view" => {
            "obsidian.interface.look"
        }
        "obsidian.pvp.header.combat" => "obsidian.interface.combat_look",
        _ => return None,
    })
}

/// Interfaz y combate: the PvP & HUD switches in sections, the HUD editor with the HUD, the combat
/// rules on their own. The chat ones are on Chat.
fn interface(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    const ORDER: [&str; 5] = [
        "obsidian.interface.hud",
        "obsidian.interface.aim",
        "obsidian.interface.look",
        "obsidian.interface.combat_look",
        "obsidian.interface.rules",
    ];
    let mut sections: Vec<(&str, Vec<crate::extras::Item>)> =
        ORDER.iter().map(|&key| (key, Vec::new())).collect();
    let mut current = None;
    for row in crate::pvp::rows() {
        match row {
            Err(header) => current = interface_section(header),
            // The HUD editor's key is a keyboard binding.
            Ok(crate::pvp::Opt::HudEditorKey) if !crate::phone::inputs::keyboard() => {}
            // A widget's corner is part of its own button.
            Ok(opt) if crate::obsidian_hud_menu::is_merged_corner(opt) => {}
            Ok(opt) => {
                let key = if opt == crate::pvp::Opt::CombatRules {
                    Some("obsidian.interface.rules")
                } else {
                    current
                };
                if let Some(section) = sections.iter_mut().find(|(k, _)| Some(*k) == key) {
                    section.1.push(crate::extras::Item::Pvp(opt));
                }
            }
        }
    }
    let preset = button(0.0, 0.0, 150.0, tr("obsidian.pvp.preset"), Act::PvpPreset);
    let mut rows = vec![Row::Buttons(preset, None)];
    for (key, items) in sections {
        rows.push(Row::Header(key));
        if key == "obsidian.interface.hud" {
            // The editor moves what the game shows: only from a world.
            let edit = button(0.0, 0.0, 150.0, tr("obsidian.pvp.editor"), Act::HudEditor);
            rows.push(Row::Buttons(
                if ui.in_world { edit } else { inactive(edit) },
                None,
            ));
        }
        // A setting of a switch that is off is hidden, not greyed out: it appears when the switch is on.
        let shown = items
            .into_iter()
            .filter(|item| {
                item.parent()
                    .is_none_or(|parent| parent.switch(&s.extras) != Some(false))
            })
            .map(Ok)
            .collect();
        rows.extend(ui.pvp_item_rows(s, shown));
    }
    rows
}

/// Herramientas: saved replays, the AI agent and its off switch, world preparation, extensions.
fn tools(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    let open = |key: &str, page: Page| button(0.0, 0.0, 150.0, tr(key), Act::Push(page));
    let mut rows = vec![
        Row::Header("obsidian.tools.replays"),
        Row::Buttons(open("obsidian.pages.open.studio", Page::Studio), None),
        Row::Header("obsidian.tools.agent"),
    ];
    // No AI hides the AI Agent page and everything AI, as Obsidian Settings did.
    rows.push(if s.extras.no_ai {
        Row::Buttons(ui.extra_button(s, crate::extras::Item::NoAi), None)
    } else {
        Row::Buttons(
            open("obsidian.pages.open.agent", Page::Agent),
            Some(ui.extra_button(s, crate::extras::Item::NoAi)),
        )
    });
    rows.push(Row::Header("obsidian.tools.world"));
    rows.push(Row::Buttons(
        ui.extra_button(s, crate::extras::Item::Pregen),
        None,
    ));
    let mut added = Vec::new();
    ui.added_entries(&mut added);
    if !added.is_empty() {
        rows.push(Row::Header("obsidian.tools.extensions"));
        rows.extend(added);
    }
    rows
}

/// Contenido: resource packs and mods, as two entries, and the Modrinth search with the packs.
fn content(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    let packs = button(
        0.0,
        0.0,
        150.0,
        tr("options.resourcepack"),
        Act::Push(Page::Packs),
    );
    // A split-screen guest has no resource packs, as the main screen never offered Language.
    let packs = if ui.split_guest {
        inactive(packs)
    } else {
        packs
    };
    let mods = button(
        0.0,
        0.0,
        150.0,
        tr("obsidian.pages.open.mods"),
        Act::Push(Page::Mods),
    );
    vec![
        Row::Buttons(packs, Some(mods)),
        Row::Header("obsidian.content.browse"),
        Row::Buttons(ui.extra_button(s, crate::extras::Item::PackBrowser), None),
    ]
}

/// Personaje: the name tag and Obsidian's marks, then the cosmetics while they are enabled.
fn skin(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    use crate::extras::Item::*;
    let mut rows = vec![Row::Header("obsidian.skin.name")];
    let mut name = vec![OwnNameTag];
    if obsidian_cosmetics::enabled() {
        name.push(ObsidianMarks);
    }
    rows.extend(extra_pairs(ui, s, &name));
    if obsidian_cosmetics::enabled() {
        rows.push(Row::Header("obsidian.skin.cosmetics"));
        rows.extend(extra_pairs(
            ui,
            s,
            &[
                CosmeticsMine,
                CosmeticsSolo,
                CosmeticsOthers,
                CosmeticsHideFx,
            ],
        ));
    }
    rows
}

/// Multijugador: auto-reconnect, presence, and the splitscreen page.
fn online(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    use crate::extras::Item::*;
    let mut rows = vec![Row::Header("obsidian.online.connection")];
    rows.extend(extra_pairs(ui, s, &[AutoReconnect]));
    if obsidian_cosmetics::enabled() {
        rows.push(Row::Header("obsidian.online.presence"));
        rows.extend(extra_pairs(ui, s, &[ObsidianMe]));
    }
    rows.push(Row::Header("obsidian.online.split"));
    let page = if ui.split_guest {
        Page::SplitProfiles
    } else {
        Page::SplitSetup
    };
    rows.push(Row::Buttons(
        button(
            0.0,
            0.0,
            310.0,
            tr("obsidian.pages.open.split_setup"),
            Act::Push(page),
        ),
        None,
    ));
    rows
}

/// Controles: the engine's rows, but the keyboard's, the mouse's and the gamepad's settings only
/// while that device is connected (`phone::inputs`); the touch screen is not one. Saved values
/// stay when a device goes away.
fn controls_base(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    use crate::phone::inputs::{self, Active};
    let page = |key: &str, page: Page| button(0.0, 0.0, 150.0, tr(key), Act::Push(page));
    let mut rows = Vec::new();
    // Module camara-carrera: Obsidian Reborn's camera (the LG build's Controls page), whatever the
    // device. Auto-sprint is the "Sprint" option's third value, in Movement and actions.
    let cam = s.extras.touch.camara;
    rows.push(Row::Header("obsidian.camera.header"));
    rows.push(Row::Pair(
        Opt::ObsOverShoulder,
        cam.over_shoulder.then_some(Opt::ObsShoulderMode),
    ));
    if cam.over_shoulder {
        rows.push(Row::Big(Opt::ObsFirstPersonFov));
        rows.push(Row::Big(Opt::ObsThirdPersonFov));
    } else {
        rows.push(Row::Big(Opt::ObsFov));
    }
    rows.push(Row::Big(Opt::ObsFirstPersonBody));
    // obsidian:hook controles-perfiles - the switch and the editor of the profile controls.
    if cfg!(target_os = "android") {
        rows.push(Row::Header("obsidian.controls.mine"));
        rows.push(Row::Buttons(
            button(
                0.0,
                0.0,
                310.0,
                tr("obsidian.controls.customize"),
                Act::ControlsEditor,
            ),
            None,
        ));
    }
    let options: Vec<Opt> = vanilla_control_options()
        .into_iter()
        .filter(|o| inputs::keyboard() || !matches!(o, Opt::SprintWindow | Opt::QuitShortcuts))
        .collect();
    // "Cada chango su banana": the page follows the device in use; saved values never move.
    match inputs::active() {
        Active::Gamepad => {
            rows.push(Row::Header("obsidian.controls.pad"));
            rows.push(Row::Big(Opt::PadLookSensitivity));
            rows.push(Row::Pair(Opt::PadProfile, Some(Opt::PadAccel)));
            rows.push(Row::Pair(Opt::PadMoveDeadzone, Some(Opt::PadLookDeadzone)));
            rows.push(Row::Big(Opt::HudHidePad));
            rows.push(Row::Buttons(
                button(
                    0.0,
                    0.0,
                    310.0,
                    tr("obsidian.controls.pad.configure"),
                    Act::Push(Page::Controller),
                ),
                None,
            ));
        }
        Active::Keys => {
            rows.push(Row::Header("obsidian.controls.keys"));
            rows.push(Row::Big(Opt::Sensitivity));
            if inputs::mouse() {
                rows.push(Row::Pair(Opt::MouseProfile, Some(Opt::MouseAccel)));
                rows.push(Row::Big(Opt::WheelSensitivity));
            }
            rows.push(Row::Big(Opt::HudHideKeys));
            // obsidian:hook controles-perfiles
            rows.push(Row::Header("obsidian.controls.moves"));
            rows.extend(pairs(&options));
            let mouse = inputs::mouse().then(|| page("options.mouse_settings", Page::Mouse));
            let keys = inputs::keyboard().then(|| page("controls.keybinds", Page::KeyBinds));
            match (mouse, keys) {
                (Some(a), b) => rows.push(Row::Buttons(a, b)),
                (None, Some(b)) => rows.push(Row::Buttons(b, None)),
                (None, None) => {}
            }
        }
        Active::Touch => {
            // Movement and actions (auto jump, toggled sprint...) are not sensitivity.
            if cfg!(target_os = "android") {
                rows.push(Row::Header("obsidian.controls.moves"));
                rows.extend(pairs(&options));
                // Touch camera and gyroscope: the phone's own context, just as it was.
                // obsidian:hook entrada-tactil
                rows.push(Row::Header("obsidian.controls.touch"));
                rows.push(Row::Big(Opt::TouchSens));
                rows.push(Row::Pair(Opt::TouchSensX, Some(Opt::TouchSensY)));
                rows.push(Row::Pair(Opt::TouchProfile, Some(Opt::TouchAccel)));
                rows.push(Row::Header("obsidian.controls.gyro"));
                rows.push(Row::Pair(Opt::Gyro, Some(Opt::GyroMode)));
                rows.push(Row::Big(Opt::GyroSens));
                rows.push(Row::Pair(Opt::GyroSensX, Some(Opt::GyroSensY)));
            } else {
                rows.extend(pairs(&options));
            }
        }
    }
    ui.filter_option_rows(rows)
}

/// Accesibilidad: the engine's rows, without the narrator's keyboard shortcut unless there is a keyboard.
fn accessibility(s: &Settings) -> Vec<Row> {
    let mut rows = vec![Row::Buttons(
        option_widget(s, Opt::Narrator, 0.0, 0.0, 150.0),
        Some(button(
            0.0,
            0.0,
            150.0,
            tr("obsidian.menu.gameplay"),
            Act::Push(Page::Controls),
        )),
    )];
    let options: Vec<Opt> = ACCESSIBILITY_OPTIONS[1..]
        .iter()
        .copied()
        .filter(|o| crate::phone::inputs::keyboard() || *o != Opt::NarratorHotkey)
        // No menu blur on the phone: the setting is gone from the menu.
        .filter(|o| *o != Opt::MenuBlur)
        .collect();
    rows.extend(pairs(&options));
    rows
}

/// Controles: the inventory tweaks and the wheel's menu settings, by the device each needs.
fn controls(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    use crate::extras::Item::*;
    use crate::phone::inputs;
    let mut inventory = Vec::new();
    if inputs::mouse() {
        inventory.extend([MouseTweaks, MouseTweaksWheel, Sort]);
    }
    if inputs::keyboard() {
        inventory.push(SortKey);
    }
    let mut rows = Vec::new();
    if !inventory.is_empty() {
        rows.push(Row::Header("obsidian.controls.inventory"));
        rows.extend(extra_pairs(ui, s, &inventory));
    }
    if inputs::mouse() {
        rows.push(Row::Header("obsidian.controls.menus"));
        rows.extend(extra_pairs(ui, s, &[WheelCyclesSettings]));
    }
    rows
}

/// Sonido y música: the interface sound channels, and the switch of the music page.
fn sound(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    use crate::extras::Item::*;
    let mut rows = vec![Row::Header("obsidian.sound.channels")];
    rows.extend(extra_pairs(ui, s, &[UiSoundReserve]));
    rows.push(Row::Header("obsidian.sound.music"));
    rows.extend(extra_pairs(ui, s, &[MusicPage]));
    rows
}

/// Chat: the message presentation, and the message tools (PvP & HUD's chat switches).
fn chat(ui: &OptionsUi, s: &Settings) -> Vec<Row> {
    use crate::extras::Item::*;
    use crate::pvp::Opt as P;
    let mut rows = vec![Row::Header("obsidian.chat.presentation")];
    rows.extend(extra_pairs(ui, s, &[ChatAnimation, ChatIndicator]));
    rows.push(Row::Header("obsidian.chat.tools"));
    let tools = [
        P::ChatTimestamps,
        P::ChatCompact,
        P::ChatCopy,
        P::ChatSearch,
    ]
    .map(Pvp);
    rows.extend(extra_pairs(ui, s, &tools));
    rows
}

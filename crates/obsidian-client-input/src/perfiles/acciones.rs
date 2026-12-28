//! Actions: a name the profile uses (`saltar`, `tecla:f3`, `f3+tecla:g`) and the vanilla keys it presses.

/// Names of the base actions and the key each one presses.
pub const BASE: &[(&str, &str)] = &[
    // Actions of the game go by their key MAPPING (`key.jump`...): the game turns each into the key the player bound to it, so a
    // rebound key or a controller layout still works. A fixed key (F3, Escape, F1) has no mapping and goes by its own name.
    ("adelante", "key.forward"),
    ("atras", "key.back"),
    ("izq", "key.left"),
    ("der", "key.right"),
    ("saltar", "key.jump"),
    ("agachar", "key.sneak"),
    ("correr", "key.sprint"),
    ("atacar", "key.attack"),
    ("usar", "key.use"),
    ("clic_central", "key.pickItem"),
    ("inventario", "key.inventory"),
    ("soltar", "key.drop"),
    ("mano2", "key.swapOffhand"),
    // Not a key: the game uses what the off hand holds (see `game/obsidian_perfiles.rs`).
    ("usar_mano2", "obsidian.offhand_use"),
    // Not a key: opens the phone keyboard (see `game/obsidian_perfiles.rs`).
    ("teclado_telefono", "obsidian.phone_keyboard"),
    ("chat", "key.chat"),
    ("emote", "key.emote"),
    ("comando", "key.command"),
    ("f3", "key.keyboard.f3"),
    ("perspectiva", "key.togglePerspective"),
    ("ocultar_hud", "key.keyboard.f1"),
    ("pausa", "key.keyboard.escape"),
    // Modifier keys held from a wheel (the tecnico profile).
    ("mod_ctrl", "key.keyboard.left.control"),
    ("mod_shift", "key.keyboard.left.shift"),
    ("mod_alt", "key.keyboard.left.alt"),
];

/// The keys one action id presses, in order, or none when the id is unknown. A combination
/// (`a+b+c`, at most 3) lists every key; `hotbar_N` and `tecla:<name>` are understood.
pub fn resolver(id: &str) -> Vec<String> {
    if id.contains('+') {
        let parts: Vec<&str> = id.split('+').collect();
        if parts.len() > 3 {
            return Vec::new();
        }
        let mut keys = Vec::new();
        for part in parts {
            let one = resolver_una(part);
            if one.is_empty() {
                return Vec::new();
            }
            keys.push(one);
        }
        return keys;
    }
    let one = resolver_una(id);
    if one.is_empty() {
        Vec::new()
    } else {
        vec![one]
    }
}

/// The actions of mods (`acciones_mods.json`: `{id, nombre, tecla}`): the id a profile stores and the key the mod listens to. The ones that
/// ship with the game are the prototype's own file; the game adds the player's (`obsidian-controles/acciones_mods.json`) when it loads.
fn mods() -> &'static std::sync::RwLock<Vec<(String, String)>> {
    static M: std::sync::OnceLock<std::sync::RwLock<Vec<(String, String)>>> =
        std::sync::OnceLock::new();
    M.get_or_init(|| std::sync::RwLock::new(leer_mods(super::fabrica::ACCIONES_MODS)))
}
fn leer_mods(json: &str) -> Vec<(String, String)> {
    serde_json::from_str::<Vec<serde_json::Value>>(json)
        .unwrap_or_default()
        .into_iter()
        .filter_map(|o| {
            Some((
                o.get("id")?.as_str()?.to_owned(),
                o.get("tecla")?.as_str()?.to_owned(),
            ))
        })
        .collect()
}
/// Adds the actions of another `acciones_mods.json` (the player's).
pub fn cargar_mods(json: &str) {
    if let Ok(mut m) = mods().write() {
        for (id, tecla) in leer_mods(json) {
            m.retain(|(i, _)| *i != id);
            m.push((id, tecla));
        }
    }
}

fn resolver_una(id: &str) -> String {
    // Quick use of hotbar slot N: not a key, the game decides what the item in it needs (`obsidian_perfiles.rs`).
    if let Some(n) = id
        .strip_prefix("uso_rapido:")
        .and_then(|n| n.parse::<u8>().ok())
        && n <= 9
    {
        return format!("obsidian.quick_use.{n}");
    }
    if let Some((_, key)) = BASE.iter().find(|(name, _)| *name == id) {
        return (*key).to_owned();
    }
    if let Some(n) = id
        .strip_prefix("hotbar_")
        .and_then(|n| n.parse::<u8>().ok())
        && (1..=9).contains(&n)
    {
        return format!("key.hotbar.{n}");
    }
    if let Ok(m) = mods().read()
        && let Some((_, tecla)) = m.iter().find(|(i, _)| i == id)
    {
        return tecla.clone();
    }
    if let Some(name) = id.strip_prefix("tecla:")
        && !name.is_empty()
    {
        return format!("key.keyboard.{name}");
    }
    String::new()
}

/// A text starting with `msg:` is a chat message or command.
pub fn mensaje(id: &str) -> Option<&str> {
    id.strip_prefix("msg:")
}

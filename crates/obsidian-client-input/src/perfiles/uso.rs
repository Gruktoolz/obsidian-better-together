//! How an item is used from a quick-use item frame (`Control::uso_rapido`): what a touch on the frame does once it has selected the
//! slot. The game decides by the kind of item, so one frame does the right thing for whatever is in its slot.
//!
//! - [`Uso::Sostenido`]: the item is used while the finger is on the frame and let go on release: a bow or crossbow is drawn and
//!   shoots on release, food is eaten, a potion or milk is drunk, a shield blocks, a trident or a spyglass is held.
//! - [`Uso::Pulso`]: one use per touch: a block is placed, a bucket pours or scoops, a spawn egg, a boat, a snowball, flint and steel...
//! - [`Uso::Golpe`]: a sword, an axe, a pickaxe, a shovel, a hoe, a mace, shears or an empty hand: the frame attacks and mines while held.
//! - [`Uso::Solo`]: only the selection (kept for items that do nothing).

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Uso {
    Solo,
    Pulso,
    Sostenido,
    /// A tool, a weapon or an empty hand: the frame attacks and mines while it is held (a mixed button).
    Golpe,
}

/// Foods and drinks (vanilla ids without the namespace); anything ending in `_bucket` that is not milk is a pulse.
const COMIDA: &[&str] = &[
    "apple",
    "golden_apple",
    "enchanted_golden_apple",
    "bread",
    "cookie",
    "melon_slice",
    "dried_kelp",
    "carrot",
    "golden_carrot",
    "potato",
    "baked_potato",
    "poisonous_potato",
    "beetroot",
    "sweet_berries",
    "glow_berries",
    "chorus_fruit",
    "pumpkin_pie",
    "beef",
    "cooked_beef",
    "porkchop",
    "cooked_porkchop",
    "chicken",
    "cooked_chicken",
    "mutton",
    "cooked_mutton",
    "rabbit",
    "cooked_rabbit",
    "cod",
    "cooked_cod",
    "salmon",
    "cooked_salmon",
    "tropical_fish",
    "pufferfish",
    "rotten_flesh",
    "spider_eye",
    "mushroom_stew",
    "rabbit_stew",
    "beetroot_soup",
    "suspicious_stew",
    "honey_bottle",
    "milk_bucket",
    "potion",
    "ominous_bottle",
];

pub fn clasificar(item: &str) -> Uso {
    let id = item.trim_start_matches("minecraft:");
    if id.is_empty() || id == "air" {
        return Uso::Golpe;
    }
    if ["_sword", "_axe", "_pickaxe", "_shovel", "_hoe", "_spear"]
        .iter()
        .any(|s| id.ends_with(s))
        || matches!(id, "mace" | "shears")
    {
        return Uso::Golpe;
    }
    if matches!(
        id,
        "bow" | "crossbow" | "trident" | "shield" | "spyglass" | "goat_horn" | "brush"
    ) || COMIDA.contains(&id)
    {
        return Uso::Sostenido;
    }
    Uso::Pulso
}

#[cfg(test)]
mod pruebas {
    use super::*;

    #[test]
    fn items_are_used_the_way_their_kind_needs() {
        assert_eq!(
            clasificar("minecraft:bow"),
            Uso::Sostenido,
            "drawn and shot on release"
        );
        assert_eq!(clasificar("minecraft:crossbow"), Uso::Sostenido);
        assert_eq!(
            clasificar("minecraft:golden_apple"),
            Uso::Sostenido,
            "eaten while held"
        );
        assert_eq!(
            clasificar("minecraft:milk_bucket"),
            Uso::Sostenido,
            "drunk, not poured"
        );
        assert_eq!(clasificar("minecraft:lava_bucket"), Uso::Pulso, "one pour");
        assert_eq!(clasificar("minecraft:water_bucket"), Uso::Pulso);
        assert_eq!(
            clasificar("minecraft:oak_planks"),
            Uso::Pulso,
            "a block is placed"
        );
        assert_eq!(
            clasificar("minecraft:diamond_sword"),
            Uso::Golpe,
            "a weapon attacks"
        );
        assert_eq!(
            clasificar("minecraft:iron_pickaxe"),
            Uso::Golpe,
            "a tool mines"
        );
        assert_eq!(
            clasificar("minecraft:air"),
            Uso::Golpe,
            "an empty hand punches and mines"
        );
    }
}

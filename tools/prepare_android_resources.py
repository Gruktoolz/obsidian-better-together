#!/usr/bin/env python3
"""Pack what Obsidian's Android app installs for 26.3 that Mojang does not publish.

The phone downloads Mojang's own files (the client jar's `assets/` and `data/`,
and the asset index objects) straight from Mojang. Everything else in a prepared
resource folder (the exporters' facts, the Bedrock UI pieces) goes into the APK
as one xz tar, a few MB.

    python3 tools/prepare_android_resources.py PREPARED_FOLDER [--jar CLIENT_JAR] [--index INDEX_JSON]

Writes `.local/android/resource-pack/assets/obsidian-resources/26.3.{tar.xz,json}`;
the app's Gradle build picks the folder up when it exists. Mojang's files never
enter the archive: a file is left out when it is byte-identical to the jar entry
of the same path or to the index object of the same name.
"""

import argparse
import hashlib
import io
import json
import lzma
import pathlib
import sys
import tarfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / ".local/android/resource-pack/assets/obsidian-resources"
# Taken from the client jar on the phone (the folders and the pack icon).
FROM_JAR = ("assets/", "data/")


def sha1(data: bytes) -> str:
    return hashlib.sha1(data).hexdigest()


COLORS = ["white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
          "silver", "cyan", "purple", "blue", "brown", "green", "red", "black"]
WOODS = {"oak": "oak", "spruce": "spruce", "birch": "birch", "jungle": "jungle",
         "acacia": "acacia", "big_oak": "dark_oak", "roofed_oak": "dark_oak"}

# 1.8.9 block texture -> 26.3 block texture, where the flattening renamed it.
BLOCKS = {
    "anvil_base": "anvil", "anvil_top_damaged_0": "anvil_top", "anvil_top_damaged_1": "chipped_anvil_top",
    "anvil_top_damaged_2": "damaged_anvil_top", "brick": "bricks", "nether_brick": "nether_bricks",
    "cobblestone_mossy": "mossy_cobblestone", "deadbush": "dead_bush", "dirt_podzol_side": "podzol_side",
    "dirt_podzol_top": "podzol_top", "dispenser_front_horizontal": "dispenser_front",
    "dropper_front_horizontal": "dropper_front", "endframe_eye": "end_portal_frame_eye",
    "endframe_side": "end_portal_frame_side", "endframe_top": "end_portal_frame_top",
    "farmland_dry": "farmland", "farmland_wet": "farmland_moist", "fire_layer_0": "fire_0", "fire_layer_1": "fire_1",
    "flower_allium": "allium", "flower_blue_orchid": "blue_orchid", "flower_dandelion": "dandelion",
    "flower_houstonia": "azure_bluet", "flower_oxeye_daisy": "oxeye_daisy", "flower_rose": "poppy",
    "flower_tulip_orange": "orange_tulip", "flower_tulip_pink": "pink_tulip", "flower_tulip_red": "red_tulip",
    "flower_tulip_white": "white_tulip", "furnace_front_off": "furnace_front", "grass_side": "grass_block_side",
    "grass_side_overlay": "grass_block_side_overlay", "grass_side_snowed": "grass_block_snow",
    "grass_top": "grass_block_top", "hardened_clay": "terracotta", "ice_packed": "packed_ice",
    "itemframe_background": "item_frame", "melon_stem_connected": "attached_melon_stem",
    "melon_stem_disconnected": "melon_stem", "pumpkin_stem_connected": "attached_pumpkin_stem",
    "pumpkin_stem_disconnected": "pumpkin_stem", "mob_spawner": "spawner",
    "mushroom_block_skin_brown": "brown_mushroom_block", "mushroom_block_skin_red": "red_mushroom_block",
    "mushroom_block_skin_stem": "mushroom_stem", "mushroom_brown": "brown_mushroom", "mushroom_red": "red_mushroom",
    "noteblock": "note_block", "piston_top_normal": "piston_top", "portal": "nether_portal",
    "prismarine_dark": "dark_prismarine", "prismarine_rough": "prismarine", "pumpkin_face_off": "carved_pumpkin",
    "pumpkin_face_on": "jack_o_lantern", "quartz_block_chiseled": "chiseled_quartz_block",
    "quartz_block_chiseled_top": "chiseled_quartz_block_top", "quartz_block_lines": "quartz_pillar_side",
    "quartz_block_lines_top": "quartz_pillar_top", "quartz_ore": "nether_quartz_ore",
    "rail_activator": "activator_rail", "rail_activator_powered": "activator_rail_on",
    "rail_detector": "detector_rail", "rail_detector_powered": "detector_rail_on", "rail_golden": "powered_rail",
    "rail_golden_powered": "powered_rail_on", "rail_normal": "rail", "rail_normal_turned": "rail_corner",
    "red_sandstone_carved": "chiseled_red_sandstone", "red_sandstone_normal": "red_sandstone",
    "red_sandstone_smooth": "cut_red_sandstone", "sandstone_carved": "chiseled_sandstone",
    "sandstone_normal": "sandstone", "sandstone_smooth": "cut_sandstone", "redstone_lamp_off": "redstone_lamp",
    "redstone_torch_on": "redstone_torch", "torch_on": "torch", "repeater_off": "repeater",
    "comparator_off": "comparator", "reeds": "sugar_cane", "slime": "slime_block", "sponge_wet": "wet_sponge",
    "stone_andesite": "andesite", "stone_andesite_smooth": "polished_andesite", "stone_diorite": "diorite",
    "stone_diorite_smooth": "polished_diorite", "stone_granite": "granite", "stone_granite_smooth": "polished_granite",
    "stone_slab_side": "smooth_stone_slab_side", "stone_slab_top": "smooth_stone", "stonebrick": "stone_bricks",
    "stonebrick_carved": "chiseled_stone_bricks", "stonebrick_cracked": "cracked_stone_bricks",
    "stonebrick_mossy": "mossy_stone_bricks", "tallgrass": "short_grass", "trapdoor": "oak_trapdoor",
    "trip_wire": "tripwire", "trip_wire_source": "tripwire_hook", "waterlily": "lily_pad", "web": "cobweb",
    "double_plant_fern_bottom": "large_fern_bottom", "double_plant_fern_top": "large_fern_top",
    "double_plant_grass_bottom": "tall_grass_bottom", "double_plant_grass_top": "tall_grass_top",
    "double_plant_paeonia_bottom": "peony_bottom", "double_plant_paeonia_top": "peony_top",
    "double_plant_rose_bottom": "rose_bush_bottom", "double_plant_rose_top": "rose_bush_top",
    "double_plant_syringa_bottom": "lilac_bottom", "double_plant_syringa_top": "lilac_top",
    "double_plant_sunflower_back": "sunflower_back", "double_plant_sunflower_bottom": "sunflower_bottom",
    "double_plant_sunflower_front": "sunflower_front", "double_plant_sunflower_top": "sunflower_top",
}
for c in COLORS:
    n = "light_gray" if c == "silver" else c
    BLOCKS[f"wool_colored_{c}"] = f"{n}_wool"
    BLOCKS[f"glass_{c}"] = f"{n}_stained_glass"
    BLOCKS[f"glass_pane_top_{c}"] = f"{n}_stained_glass_pane_top"
    BLOCKS[f"hardened_clay_stained_{c}"] = f"{n}_terracotta"
for old, new in WOODS.items():
    BLOCKS[f"leaves_{old}"] = f"{new}_leaves"
    BLOCKS[f"log_{old}"] = f"{new}_log"
    BLOCKS[f"log_{old}_top"] = f"{new}_log_top"
    BLOCKS[f"planks_{old}"] = f"{new}_planks"
    BLOCKS[f"sapling_{old}"] = f"{new}_sapling"
for old, new in {"wood": "oak", "spruce": "spruce", "birch": "birch", "jungle": "jungle",
                 "acacia": "acacia", "dark_oak": "dark_oak", "iron": "iron"}.items():
    BLOCKS[f"door_{old}_lower"] = f"{new}_door_bottom"
    BLOCKS[f"door_{old}_upper"] = f"{new}_door_top"
for crop, stages in {"carrots": 4, "potatoes": 4, "wheat": 8, "cocoa": 3, "nether_wart": 3}.items():
    for i in range(stages):
        BLOCKS[f"{crop}_stage_{i}"] = f"{crop}_stage{i}"

ITEMS = {
    "apple_golden": "golden_apple", "beef_cooked": "cooked_beef", "beef_raw": "beef", "boat": "oak_boat",
    "book_enchanted": "enchanted_book", "book_normal": "book", "book_writable": "writable_book",
    "book_written": "written_book", "bow_standby": "bow", "bucket_empty": "bucket", "bucket_lava": "lava_bucket",
    "bucket_milk": "milk_bucket", "bucket_water": "water_bucket", "carrot_golden": "golden_carrot",
    "chicken_cooked": "cooked_chicken", "chicken_raw": "chicken", "fireball": "fire_charge",
    "fireworks": "firework_rocket", "fireworks_charge": "firework_star",
    "fireworks_charge_overlay": "firework_star_overlay", "fish_clownfish_raw": "tropical_fish",
    "fish_cod_cooked": "cooked_cod", "fish_cod_raw": "cod", "fish_pufferfish_raw": "pufferfish",
    "fish_salmon_cooked": "cooked_salmon", "fish_salmon_raw": "salmon", "fishing_rod_uncast": "fishing_rod",
    "map_empty": "map", "map_filled": "filled_map", "melon": "melon_slice", "melon_speckled": "glistering_melon_slice",
    "minecart_chest": "chest_minecart", "minecart_command_block": "command_block_minecart",
    "minecart_furnace": "furnace_minecart", "minecart_hopper": "hopper_minecart", "minecart_normal": "minecart",
    "minecart_tnt": "tnt_minecart", "mutton_cooked": "cooked_mutton", "mutton_raw": "mutton",
    "netherbrick": "nether_brick", "porkchop_cooked": "cooked_porkchop", "porkchop_raw": "porkchop",
    "potato_baked": "baked_potato", "potato_poisonous": "poisonous_potato", "potion_bottle_drinkable": "potion",
    "potion_bottle_empty": "glass_bottle", "potion_bottle_splash": "splash_potion", "rabbit_cooked": "cooked_rabbit",
    "rabbit_raw": "rabbit", "redstone_dust": "redstone", "reeds": "sugar_cane", "seeds_melon": "melon_seeds",
    "seeds_pumpkin": "pumpkin_seeds", "seeds_wheat": "wheat_seeds", "sign": "oak_sign", "slimeball": "slime_ball",
    "spider_eye_fermented": "fermented_spider_eye", "wooden_armorstand": "armor_stand",
    "dye_powder_black": "ink_sac", "dye_powder_blue": "lapis_lazuli", "dye_powder_brown": "cocoa_beans",
    "dye_powder_white": "bone_meal", "gold_horse_armor": "golden_horse_armor",
}
for c in COLORS:
    if c not in ("black", "blue", "brown", "white"):
        ITEMS[f"dye_powder_{c}"] = f"{'light_gray' if c == 'silver' else c}_dye"
for tool in ["axe", "hoe", "pickaxe", "shovel", "sword"]:
    ITEMS[f"wood_{tool}"] = f"wooden_{tool}"
    ITEMS[f"gold_{tool}"] = f"golden_{tool}"
for piece in ["boots", "chestplate", "helmet", "leggings"]:
    ITEMS[f"gold_{piece}"] = f"golden_{piece}"
for old, new in {"wood": "oak", "spruce": "spruce", "birch": "birch", "jungle": "jungle",
                 "acacia": "acacia", "dark_oak": "dark_oak", "iron": "iron"}.items():
    ITEMS[f"door_{old}"] = f"{new}_door"
for disc in ["11", "13", "blocks", "cat", "chirp", "far", "mall", "mellohi", "stal", "strad", "wait", "ward"]:
    ITEMS[f"record_{disc}"] = f"music_disc_{disc}"

# Same name, different look in the 1.8.9 renderer: 26.3 water is grey and tinted by
# biome, which 1.8.9 does not do.
KEEP_1_8_9 = {"water_still", "water_flow"}


def png_size(data: bytes):
    return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")


def animated(jar: zipfile.ZipFile, png: str) -> bool:
    """Whether the texture is an animation strip (26.3 also writes .mcmeta files that
    only set mipmapping, which 1.8.9 does not read)."""
    try:
        return "animation" in json.loads(jar.read(png + ".mcmeta"))
    except KeyError:
        return False


def texture_map(old_jar: zipfile.ZipFile, new_jar: zipfile.ZipFile, mojang_index: dict) -> dict:
    """1.8.9 texture -> 26.3 texture with the same use, for the 1.8.9 engine's own
    asset index: each kept pair has the same width (and height unless animated) and
    the same animation state; animated pairs bring their .mcmeta along."""
    new_names = set(new_jar.namelist())
    pairs = {}
    for name in old_jar.namelist():
        for old_dir, new_dir, table in (("blocks", "block", BLOCKS), ("items", "item", ITEMS)):
            prefix = f"assets/minecraft/textures/{old_dir}/"
            if not name.startswith(prefix) or not name.endswith(".png"):
                continue
            stem = name[len(prefix):-4]
            if stem in KEEP_1_8_9:
                continue
            target = f"assets/minecraft/textures/{new_dir}/{table.get(stem, stem)}.png"
            if target not in new_names:
                continue
            old_size, new_size = png_size(old_jar.read(name)), png_size(new_jar.read(target))
            old_anim, new_anim = animated(old_jar, name), animated(new_jar, target)
            if old_anim != new_anim or old_size[0] != new_size[0] or (not old_anim and old_size != new_size):
                continue
            pairs[name] = target
            if old_anim:
                pairs[name + ".mcmeta"] = target + ".mcmeta"
    # The title panorama: 26.3's comes from the asset index under the same names.
    for i in range(6):
        name = f"assets/minecraft/textures/gui/title/background/panorama_{i}.png"
        if name in old_jar.namelist() and name.removeprefix("assets/") in mojang_index:
            pairs[name] = name
    return {k.removeprefix("assets/"): v.removeprefix("assets/") for k, v in sorted(pairs.items())}


def ogg_crc(page: bytes) -> int:
    crc = 0
    for byte in page:
        crc ^= byte << 24
        for _ in range(8):
            crc = ((crc << 1) ^ 0x04C11DB7) if crc & 0x80000000 else crc << 1
            crc &= 0xFFFFFFFF
    return crc


def silent_ogg(source: bytes) -> bytes:
    """An Ogg Vorbis file with no audio: `source`'s header pages (identification,
    comment, setup), the last one marked end of stream. Decoders read it as zero
    samples. The 1.8.9 engine is given one in place of a song still downloading,
    so the song stays registered and plays once the real file replaces it."""
    pages, at = [], 0
    while at < len(source) and source[at:at + 4] == b"OggS":
        segments = source[at + 26]
        table = source[at + 27:at + 27 + segments]
        end = at + 27 + segments + sum(table)
        page = bytearray(source[at:end])
        if int.from_bytes(page[6:14], "little", signed=True) != 0:
            break  # The first audio page: headers end here.
        pages.append(page)
        at = end
    if len(pages) < 2:
        sys.exit("unexpected Ogg layout for the silent placeholder")
    last = pages[-1]
    last[5] |= 0x04  # end of stream
    for page in pages:
        page[22:26] = b"\0\0\0\0"
        page[22:26] = ogg_crc(bytes(page)).to_bytes(4, "little")
    return b"".join(pages)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("prepared", type=pathlib.Path)
    parser.add_argument("--jar", type=pathlib.Path)
    parser.add_argument("--index", type=pathlib.Path)
    parser.add_argument("--old-jar", type=pathlib.Path, help="the 1.8.9 client jar (texture table)")
    args = parser.parse_args()
    prepared = args.prepared.resolve()
    manifest = json.loads((prepared / "obsidian-resources.json").read_text())
    version = manifest["minecraft"]
    jar_path = args.jar or pathlib.Path.home() / f".minecraft/versions/{version}/{version}.jar"
    jar_bytes = jar_path.read_bytes()
    if hashlib.sha256(jar_bytes).hexdigest() != manifest["client_sha256"]:
        sys.exit(f"{jar_path} is not the client jar these resources were prepared from")
    version_json = json.loads(jar_path.with_suffix(".json").read_text())
    index_id = version_json["assetIndex"]["id"]
    index_path = args.index or pathlib.Path.home() / f".minecraft/assets/indexes/{index_id}.json"
    mojang_index = json.loads(index_path.read_text())["objects"]
    jar = zipfile.ZipFile(io.BytesIO(jar_bytes))
    jar_names = set(jar.namelist())

    kept, skipped = [], 0
    for path in sorted(prepared.rglob("*")):
        if not path.is_file():
            continue
        rel = path.relative_to(prepared).as_posix()
        if rel.endswith(".log") or rel == "LEEME.txt":
            continue
        data = path.read_bytes()
        if rel == "pack.png" or rel.startswith(FROM_JAR):
            name = rel.removeprefix("assets/")
            if rel in jar_names and jar.read(rel) == data:
                skipped += 1
                continue
            entry = mojang_index.get(name)
            if entry and entry["hash"] == sha1(data):
                skipped += 1
                continue
            if rel.startswith("data/"):
                sys.exit(f"{rel} differs from Mojang's jar; the phone would install Mojang's copy")
        kept.append((rel, data))

    OUT.mkdir(parents=True, exist_ok=True)
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w", format=tarfile.GNU_FORMAT) as tar:
        for rel, data in kept:
            info = tarfile.TarInfo(rel)
            info.size = len(data)
            info.mode = 0o644
            tar.addfile(info, io.BytesIO(data))
    packed = lzma.compress(buffer.getvalue(), preset=9 | lzma.PRESET_EXTREME)
    (OUT / f"{version}.tar.xz").write_bytes(packed)
    client = version_json["downloads"]["client"]
    (OUT / f"{version}.json").write_text(json.dumps({
        "minecraft": version,
        "schema": manifest["schema"],
        "client_sha1": client["sha1"],
        "client_size": client["size"],
        "asset_index": index_id,
        "archive_sha256": hashlib.sha256(packed).hexdigest(),
    }, indent=2) + "\n")
    # The smallest mono UI sound gives the shortest Vorbis setup header.
    click = mojang_index["minecraft/sounds/random/click.ogg"]["hash"]
    objects = index_path.parent.parent / "objects"
    (OUT / "silence.ogg").write_bytes(silent_ogg((objects / click[:2] / click).read_bytes()))
    old_jar = args.old_jar or pathlib.Path.home() / ".minecraft/versions/1.8.9/1.8.9.jar"
    textures = texture_map(zipfile.ZipFile(old_jar), jar, mojang_index)
    (OUT / "textures-1.8.9.json").write_text(json.dumps(textures, indent=0, sort_keys=True) + "\n")
    print(f"{sum(k.endswith('.png') for k in textures)} 1.8.9 textures taken from 26.3")
    total = sum(len(d) for _, d in kept)
    print(f"{len(kept)} files ({total / 1e6:.1f} MB) -> {len(packed) / 1e6:.2f} MB xz; "
          f"{skipped} Mojang files left for the phone to download")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

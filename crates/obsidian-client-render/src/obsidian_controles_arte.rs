//! Obsidian (module `controles-perfiles`): the profile controls' artwork (HUD tiles, icons, item icons, the empty plate),
//! embedded in the APK and packed into the HUD atlas as `obsidian/controles/<name>`. It is the same art as the prototype's
//! `assets/` (see `tools/generar_arte_controles.py`); no sprite of the game's own atlas is touched or renamed.
use crate::Result;

mod lista {
    include!("obsidian_controles_arte_lista.rs");
}

/// Prefix of every sprite name of this art in the atlas.
pub const PREFIJO: &str = "obsidian/controles/";

/// The images to pack: (sprite name, width, height, RGBA).
pub fn imagenes() -> Result<Vec<(String, u32, u32, Vec<u8>)>> {
    let mut out = Vec::with_capacity(lista::ARTE.len());
    for (nombre, png) in lista::ARTE {
        let (w, h, rgba) = crate::hud::decode_bytes(png)?;
        out.push((format!("{PREFIJO}{nombre}"), w, h, rgba));
    }
    Ok(out)
}

/// Whether this sprite is a complete HUD tile (frame, black outline and shadow already in it): drawn alone, with no plate under it.
pub fn es_ficha(nombre: &str) -> bool {
    lista::HUD.contains(&nombre)
}

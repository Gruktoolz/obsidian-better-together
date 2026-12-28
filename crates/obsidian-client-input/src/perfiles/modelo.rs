//! The profile: what the JSON says. Same fields and defaults as the prototype's `Modelo.kt`.
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Tipo {
    Boton,
    Item,
    Hotbar,
    Deslizar,
    Joystick,
    Radial,
    Camara,
    Modos,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "lowercase")]
pub enum Contexto {
    #[default]
    Juego,
    Inventario,
}

/// How a button is activated.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "lowercase")]
pub enum Modo {
    /// One touch.
    #[default]
    Tap,
    /// While the finger is on it.
    Mantener,
    /// One touch switches it on, another off.
    Toggle,
    /// Two touches in a row.
    Doble,
}

/// One option of a wheel: an action, or a profile to switch to.
#[derive(Clone, Debug, PartialEq, Default, Serialize, Deserialize)]
pub struct Sector {
    #[serde(default)]
    pub etiqueta: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub accion: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub perfil: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub icono: Option<String>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Control {
    pub id: String,
    pub tipo: Tipo,
    #[serde(default)]
    pub etiqueta: String,
    #[serde(default)]
    pub contexto: Contexto,
    #[serde(default)]
    pub vertical: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub icono: Option<String>,
    /// Centre, as a fraction of the width and the height.
    pub x: f32,
    pub y: f32,
    /// Diameter as a fraction of the HEIGHT.
    #[serde(default = "d_tam")]
    pub tam: f32,
    #[serde(default = "d_opacidad")]
    pub opacidad: f32,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub accion: Option<String>,
    #[serde(default)]
    pub modo: Modo,
    /// Button: "slide" while it is held, dragging the finger turns the camera (hit and look at once); false is "fixed".
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub girar: bool,
    /// Item frame: a touch selects its slot and uses the item the way that kind of item is used (draw a bow and shoot on release,
    /// eat while held, place a block or a bucket's liquid with one tap, a sword only selects).
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub uso_rapido: bool,
    /// Gesture button: direction (`arriba`, `abajo`, `izq`, `der`) -> action.
    #[serde(default)]
    pub dirs: BTreeMap<String, String>,
    #[serde(default = "d_zona_muerta")]
    pub zona_muerta: f32,
    /// Joystick: fraction of the radius from which it runs.
    #[serde(default = "d_zona_correr")]
    pub zona_correr: f32,
    /// Joystick: height of the run-lock mark, in radii above the centre.
    #[serde(default = "d_altura_auto")]
    pub altura_auto: f32,
    #[serde(default)]
    pub flotante: bool,
    #[serde(default = "d_true")]
    pub correr: bool,
    /// Wheel: `true` mirrors the 9 hotbar slots. Absent in old files: inferred.
    #[serde(default)]
    pub vinculada: Option<bool>,
    #[serde(default)]
    pub sectores: Vec<Sector>,
}
fn d_tam() -> f32 {
    0.15
}
fn d_opacidad() -> f32 {
    0.6
}
fn d_zona_muerta() -> f32 {
    0.2
}
fn d_zona_correr() -> f32 {
    0.8
}
fn d_altura_auto() -> f32 {
    1.6
}
fn d_true() -> bool {
    true
}

impl Control {
    /// Radius in pixels for a screen of this height.
    pub fn radio(&self, alto: f32) -> f32 {
        self.tam * alto / 2.0
    }
    pub fn es_vinculada(&self) -> bool {
        self.vinculada.unwrap_or(false)
    }
}

/// The hotbar (the game's own, drawn where this says) and the off-hand frame beside it, as a profile that lacks them gets them.
const HOTBAR_DEFECTO: &str = r#"{"id":"hotbar","tipo":"hotbar","contexto":"juego","x":0.5,"y":0.955,"tam":0.082,"opacidad":0.95}"#;
const MANO2_DEFECTO: &str = r#"{"id":"mano2","tipo":"item","contexto":"juego","x":0.3045,"y":0.955,"tam":0.082,"opacidad":0.95,"accion":"usar_mano2","modo":"tap"}"#;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Perfil {
    #[serde(default = "d_version")]
    pub version: u32,
    pub nombre: String,
    #[serde(default)]
    pub estilo: String,
    pub controles: Vec<Control>,
    /// The player deleted the game's hotbar / the off-hand frame: they are not put back when the profile is read.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub sin_hotbar: bool,
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub sin_mano2: bool,
}
fn d_version() -> u32 {
    1
}

impl Perfil {
    /// Reads a profile and applies the rules the files may not follow: the camera is never a control (every
    /// free area looks around), the joystick lives only in the game, and an old wheel that holds exactly
    /// `hotbar_1..hotbar_9` is a mirror of the hotbar.
    pub fn desde_json(texto: &str) -> Result<Self, String> {
        let mut perfil: Self = serde_json::from_str(texto).map_err(|e| e.to_string())?;
        perfil.controles.retain(|c| c.tipo != Tipo::Camara);
        // The game's own hotbar and the off-hand frame are always there (they can be moved, resized or deleted: a deleted one is flagged `sin_hotbar` / `sin_mano2`).
        let falta_hotbar = !perfil.sin_hotbar
            && !perfil
                .controles
                .iter()
                .any(|c| c.tipo == Tipo::Hotbar && c.contexto == Contexto::Juego);
        if falta_hotbar && let Ok(c) = serde_json::from_str::<Control>(HOTBAR_DEFECTO) {
            perfil.controles.push(c);
        }
        let falta_mano2 = !perfil.sin_mano2
            && !perfil.controles.iter().any(|c| {
                matches!(c.accion.as_deref(), Some("mano2" | "usar_mano2"))
                    && c.tipo == Tipo::Item
                    && c.contexto == Contexto::Juego
            });
        if falta_mano2 && let Ok(c) = serde_json::from_str::<Control>(MANO2_DEFECTO) {
            perfil.controles.push(c);
        }
        for c in &mut perfil.controles {
            if c.tipo == Tipo::Joystick {
                c.contexto = Contexto::Juego;
            }
            if c.tipo == Tipo::Radial && c.vinculada.is_none() {
                let espejo = c.sectores.len() == 9
                    && c.sectores
                        .iter()
                        .enumerate()
                        .all(|(i, s)| s.accion.as_deref() == Some(&format!("hotbar_{}", i + 1)));
                c.vinculada = Some(espejo);
            }
        }
        Ok(perfil)
    }
    pub fn a_json(&self) -> String {
        serde_json::to_string_pretty(self).unwrap_or_default()
    }
    /// Controls of one context.
    pub fn de(&self, contexto: Contexto) -> impl Iterator<Item = &Control> {
        self.controles
            .iter()
            .filter(move |c| c.contexto == contexto)
    }
}

/// The inventory is one for every profile: it is merged with a profile to play and edit, and split again to save.
pub fn mezclar(perfil: &Perfil, inventario: &Perfil) -> Perfil {
    let mut out = perfil.clone();
    out.controles.retain(|c| c.contexto != Contexto::Inventario);
    out.controles
        .extend(inventario.controles.iter().cloned().map(|mut c| {
            c.contexto = Contexto::Inventario;
            c
        }));
    out
}

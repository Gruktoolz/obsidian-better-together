// Copyright (c) 2026 Ludovic Marie and the Horizon contributors, under the same MIT license as Horizon (LICENSE at the repository root).

//! Ajustes, controles y colocación del táctil. Sin estado de dedos.
use serde::{Deserialize, Serialize};
use std::ops::RangeInclusive;
use std::path::Path;

pub const FOLLOW_SCHEME: u8 = 0;
pub const SHOWN: u8 = 1;
pub const HIDDEN: u8 = 2;
pub const COUNT: usize = 14;

/// Índice fijo en `button_visibility` y en cada fila de `layouts`. No se serializa.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Control {
    Move,
    Sprint,
    Jump,
    Sneak,
    Attack,
    Use,
    Chat,
    Pause,
    Settings,
    Inventory,
    Debug,
    Perspective,
    Offhand,
    Shield,
}

impl Control {
    pub const ALL: [Control; COUNT] = [
        Control::Move,
        Control::Sprint,
        Control::Jump,
        Control::Sneak,
        Control::Attack,
        Control::Use,
        Control::Chat,
        Control::Pause,
        Control::Settings,
        Control::Inventory,
        Control::Debug,
        Control::Perspective,
        Control::Offhand,
        Control::Shield,
    ];
    pub fn index(self) -> usize {
        self as usize
    }
    /// Los que siguen visibles en la superposición de solo atajos.
    pub fn auxiliary(self) -> bool {
        matches!(
            self,
            Control::Debug
                | Control::Chat
                | Control::Pause
                | Control::Settings
                | Control::Perspective
        )
    }
    /// Nombre en el editor de controles.
    pub fn label(self) -> &'static str {
        [
            "Movement",
            "Sprint",
            "Jump / fly up",
            "Sneak / fly down",
            "Attack / mine",
            "Use / place",
            "Chat",
            "Pause",
            "Touch settings",
            "Inventory",
            "Debug overlay (F3)",
            "Camera perspective (F5)",
            "Swap hands",
            "Raise shield",
        ][self.index()]
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum Mode {
    #[default]
    Crosshair,
    Tap,
    Dpad,
}

impl Mode {
    fn index(self) -> usize {
        self as usize
    }
}

/// Esquemas que ofrece el editor: (modo, `split_controls`, etiqueta).
pub const SCHEMES: [(Mode, bool, &str); 4] = [
    (Mode::Crosshair, false, "Joystick & aim crosshair"),
    (Mode::Tap, false, "Joystick & tap to interact"),
    (Mode::Dpad, false, "D-Pad & tap to interact"),
    (Mode::Dpad, true, "D-Pad & aim crosshair"),
];

#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Placement {
    pub center: [f32; 2],
    pub size: f32,
    pub opacity: f32,
}

impl Default for Placement {
    fn default() -> Self {
        Self {
            center: [0.5, 0.5],
            size: 0.15,
            opacity: 0.65,
        }
    }
}

fn bound(value: &mut f32, range: RangeInclusive<f32>, fallback: f32) {
    *value = if value.is_finite() {
        value.clamp(*range.start(), *range.end())
    } else {
        fallback
    };
}

impl Placement {
    /// Cuadrado `[x, y, w, h]` normalizado; `w = size / aspect`, `h = size`, centrado.
    pub fn rect(&self, aspect: f32) -> [f32; 4] {
        let w = self.size / aspect.max(0.1);
        [
            self.center[0] - w / 2.0,
            self.center[1] - self.size / 2.0,
            w,
            self.size,
        ]
    }
    /// Tamaño en [0.045, 0.45], centro en [0.025, 0.975], opacidad en [0, 1]; no finito → valor por defecto.
    pub fn sanitize(&mut self) {
        for coordinate in &mut self.center {
            bound(coordinate, 0.025..=0.975, 0.5);
        }
        bound(&mut self.opacity, 0.0..=1.0, 0.65);
        bound(&mut self.size, 0.045..=0.45, 0.15);
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    pub mode: Mode,
    pub split_controls: bool,
    pub left_handed: bool,
    pub swap_jump_sneak: bool,
    pub sprint_button: bool,
    pub sprint_with_joystick: bool,
    pub offhand_button: bool,
    pub shield_button: bool,
    pub button_visibility: [u8; COUNT],
    pub layouts: [[Placement; COUNT]; 3],
    pub sensitivity: f32,
    pub sensitivity_horizontal: f32,
    pub sensitivity_vertical: f32,
    pub sprint_toggle: bool,
    pub crosshair_gestures: bool,
    pub attack_button_look: bool,
    pub contextual_interact: bool,
    pub dynamic_joystick: bool,
    pub dynamic_area_x: f32,
    pub dynamic_area_y: f32,
    pub button_scale: f32,
}

fn p(x: f32, y: f32, size: f32) -> Placement {
    Placement {
        center: [x, y],
        size,
        opacity: 0.65,
    }
}

/// Fila de fábrica de un modo (orden de `Control::ALL`). Crosshair y Tap son idénticas.
pub fn factory_row(mode: Mode) -> [Placement; COUNT] {
    let dpad = mode == Mode::Dpad;
    [
        p(0.13, 0.76, 0.32),
        p(0.72, 0.78, 0.105),
        if dpad {
            p(0.90, 0.78, 0.14)
        } else {
            p(0.92, 0.78, 0.16)
        },
        if dpad {
            p(0.13, 0.76, 0.10)
        } else {
            p(0.81, 0.86, 0.115)
        },
        p(0.80, 0.64, 0.16),
        p(0.92, 0.52, 0.16),
        p(0.46, 0.055, 0.075),
        p(0.50, 0.055, 0.075),
        p(0.54, 0.055, 0.075),
        p(0.73, 0.95, 0.075),
        p(0.42, 0.055, 0.075),
        p(0.58, 0.055, 0.075),
        p(0.80, 0.96, 0.075),
        p(0.92, 0.36, 0.12),
    ]
}

/// Botones de la fila superior que se reparten en vertical: (control, x de fábrica, x repartida).
const SPREAD: [(Control, f32, f32); 5] = [
    (Control::Debug, 0.42, 0.18),
    (Control::Chat, 0.46, 0.34),
    (Control::Pause, 0.50, 0.50),
    (Control::Settings, 0.54, 0.66),
    (Control::Perspective, 0.58, 0.82),
];

impl Default for Settings {
    fn default() -> Self {
        Self {
            mode: Mode::Crosshair,
            split_controls: false,
            left_handed: false,
            swap_jump_sneak: false,
            sprint_button: true,
            sprint_with_joystick: false,
            offhand_button: false,
            shield_button: true,
            button_visibility: [FOLLOW_SCHEME; COUNT],
            layouts: [Mode::Crosshair, Mode::Tap, Mode::Dpad].map(factory_row),
            sensitivity: 1.0,
            sensitivity_horizontal: 1.0,
            sensitivity_vertical: 1.0,
            sprint_toggle: false,
            crosshair_gestures: false,
            attack_button_look: true,
            contextual_interact: false,
            dynamic_joystick: false,
            dynamic_area_x: 0.25,
            dynamic_area_y: 1.0,
            button_scale: 1.0,
        }
    }
}

impl Settings {
    /// Carga y sanea; archivo ausente, ilegible o JSON malo → valores por defecto.
    pub fn load(path: &Path) -> Self {
        let mut s: Self = std::fs::read_to_string(path)
            .ok()
            .and_then(|t| serde_json::from_str(&t).ok())
            .unwrap_or_default();
        s.sanitize();
        s
    }

    /// Escribe `<ruta>.json.tmp` en JSON bonito y lo renombra encima.
    pub fn save(&self, path: &Path) -> std::io::Result<()> {
        let tmp = path.with_extension("json.tmp");
        std::fs::write(
            &tmp,
            serde_json::to_string_pretty(self).map_err(std::io::Error::other)?,
        )?;
        std::fs::rename(tmp, path)
    }

    pub fn sanitize(&mut self) {
        if self.mode != Mode::Dpad {
            self.split_controls = false;
        }
        for v in &mut self.button_visibility {
            if *v > HIDDEN {
                *v = FOLLOW_SCHEME;
            }
        }
        for pl in self.layouts.iter_mut().flatten() {
            pl.sanitize();
        }
        for (value, range, fallback) in [
            (&mut self.dynamic_area_x, 0.0..=1.0, 0.25),
            (&mut self.dynamic_area_y, 0.0..=1.0, 1.0),
            (&mut self.button_scale, 0.5..=2.0, 1.0),
            (&mut self.sensitivity, 0.1..=3.0, 1.0),
            (&mut self.sensitivity_horizontal, 0.1..=3.0, 1.0),
            (&mut self.sensitivity_vertical, 0.1..=3.0, 1.0),
        ] {
            bound(value, range, fallback);
        }
    }

    /// ¿Hay mira por esquema? (Dpad dividido también actúa sobre la mira.)
    pub fn crosshair(&self) -> bool {
        self.mode == Mode::Crosshair || (self.mode == Mode::Dpad && self.split_controls)
    }

    /// Visibilidad por ajustes: el jugador manda (1 mostrar, 2 ocultar); 0 sigue el esquema.
    pub fn visible(&self, c: Control) -> bool {
        match self.button_visibility[c.index()] {
            HIDDEN => return false,
            SHOWN => return true,
            _ => {}
        }
        match c {
            Control::Sprint => {
                self.sprint_button && self.mode != Mode::Dpad && !self.sprint_with_joystick
            }
            Control::Attack | Control::Use => self.crosshair(),
            Control::Offhand => self.offhand_button,
            Control::Shield => self.shield_button && !self.visible(Control::Use),
            _ => true,
        }
    }

    /// Ranura de la fila: en Dpad con `swap_jump_sneak`, Jump y Sneak intercambian la suya.
    fn slot(&self, c: Control) -> usize {
        match c {
            Control::Jump if self.mode == Mode::Dpad && self.swap_jump_sneak => {
                Control::Sneak.index()
            }
            Control::Sneak if self.mode == Mode::Dpad && self.swap_jump_sneak => {
                Control::Jump.index()
            }
            _ => c.index(),
        }
    }

    /// Lo guardado para `c` (sin espejo), con el cambio Jump/Sneak aplicado.
    fn saved(&self, c: Control) -> Placement {
        self.layouts[self.mode.index()][self.slot(c)]
    }

    /// Paso 1: lo guardado con el espejo zurdo; sin escala ni ajuste a la pantalla.
    pub fn placement(&self, c: Control) -> Placement {
        let mut pl = self.saved(c);
        if self.left_handed {
            pl.center[0] = 1.0 - pl.center[0];
        }
        pl
    }

    /// Colocación final para una pantalla de `aspect`: reparto vertical, escala y ajuste dentro
    /// de [0, 1], y el swap de fábrica junto al inventario. Lo guardado no cambia.
    pub fn fit(&self, c: Control, aspect: f32) -> Placement {
        let a = aspect.max(0.1);
        let mirror = |x: f32| if self.left_handed { 1.0 - x } else { x };
        let mut pl = self.placement(c);
        if a < 1.0
            && pl.center[1] == 0.055
            && pl.size == 0.075
            && let Some(&(_, old, new)) = SPREAD.iter().find(|s| s.0 == c)
            && (pl.center[0] - mirror(old)).abs() <= 0.0001
        {
            pl.center[0] = mirror(new);
            pl.size = pl.size.min(a * 0.12);
        }
        let factory_swap =
            c == Control::Offhand && self.saved(c).center == [0.80, 0.96] && pl.size == 0.075;
        pl.size = (pl.size * self.button_scale).min(a).min(1.0);
        let (hx, hy) = (pl.size / a / 2.0, pl.size / 2.0);
        pl.center = [
            pl.center[0].clamp(hx, 1.0 - hx),
            pl.center[1].clamp(hy, 1.0 - hy),
        ];
        if factory_swap {
            let inv = self.fit(Control::Inventory, aspect);
            let side = if self.left_handed { -1.0 } else { 1.0 };
            pl.center[0] = (inv.center[0] + side * ((inv.size + pl.size) / 2.0 + 0.015) / a)
                .clamp(hx, 1.0 - hx);
        }
        pl
    }

    /// Rectángulo dibujado y tocable de `c`.
    pub fn rect(&self, c: Control, aspect: f32) -> [f32; 4] {
        self.fit(c, aspect).rect(aspect)
    }

    /// Franja del joystick dinámico `[x, y, w, h]`; `None` si no aplica o no captura (w o h = 0).
    /// No se escala con `button_scale`.
    pub fn dynamic_area(&self, aspect: f32) -> Option<[f32; 4]> {
        if !self.dynamic_joystick || self.mode == Mode::Dpad {
            return None;
        }
        let home = self.fit(Control::Move, aspect).center;
        let (w, h) = (
            self.dynamic_area_x.clamp(0.0, 1.0),
            self.dynamic_area_y.clamp(0.0, 1.0),
        );
        if w == 0.0 || h == 0.0 {
            return None;
        }
        let x = if home[0] < 0.5 { 0.0 } else { 1.0 - w };
        Some([x, (home[1] - h / 2.0).clamp(0.0, 1.0 - h), w, h])
    }
}

/// Bordes incluidos.
pub fn contains(rect: [f32; 4], pt: [f32; 2]) -> bool {
    pt[0] >= rect[0] && pt[0] <= rect[0] + rect[2] && pt[1] >= rect[1] && pt[1] <= rect[1] + rect[3]
}

#[cfg(test)]
mod tests {
    use super::*;

    fn near(a: f32, b: f32) -> bool {
        (a - b).abs() < 1e-5
    }

    #[test]
    fn factory_rows_match_spec() {
        let s = Settings::default();
        let want = |c: Control, x: f32, y: f32, size: f32, row: usize| {
            let pl = s.layouts[row][c.index()];
            assert_eq!(
                (pl.center, pl.size, pl.opacity),
                ([x, y], size, 0.65),
                "{c:?} fila {row}"
            );
        };
        for row in 0..2 {
            want(Control::Move, 0.13, 0.76, 0.32, row);
            want(Control::Sprint, 0.72, 0.78, 0.105, row);
            want(Control::Jump, 0.92, 0.78, 0.16, row);
            want(Control::Sneak, 0.81, 0.86, 0.115, row);
            want(Control::Attack, 0.80, 0.64, 0.16, row);
            want(Control::Use, 0.92, 0.52, 0.16, row);
            want(Control::Shield, 0.92, 0.36, 0.12, row);
            want(Control::Inventory, 0.73, 0.95, 0.075, row);
            want(Control::Offhand, 0.80, 0.96, 0.075, row);
        }
        assert_eq!(s.layouts[0], s.layouts[1]);
        want(Control::Sneak, 0.13, 0.76, 0.10, 2);
        want(Control::Jump, 0.90, 0.78, 0.14, 2);
        want(Control::Debug, 0.42, 0.055, 0.075, 2);
    }

    #[test]
    fn dpad_swap_trades_slots_only_in_dpad() {
        let mut s = Settings {
            mode: Mode::Dpad,
            swap_jump_sneak: true,
            ..Settings::default()
        };
        assert_eq!(s.placement(Control::Jump).center, [0.13, 0.76]);
        assert_eq!(s.placement(Control::Sneak).size, 0.14);
        s.mode = Mode::Tap;
        assert_eq!(s.placement(Control::Jump).center, [0.92, 0.78]);
    }

    #[test]
    fn rect_width_follows_aspect_and_scale_keeps_saved_size() {
        let mut s = Settings::default();
        let saved = s.placement(Control::Jump).size;
        s.button_scale = 1.5;
        let r = s.rect(Control::Jump, 2.0);
        assert!(near(r[2], saved * 1.5 / 2.0) && near(r[3], saved * 1.5));
        assert_eq!(s.placement(Control::Jump).size, saved);
        assert_eq!(s.layouts[0][Control::Jump.index()].size, saved);
    }

    #[test]
    fn left_handed_mirrors_x_only() {
        let mut s = Settings::default();
        let c = s.placement(Control::Jump).center;
        s.left_handed = true;
        let m = s.placement(Control::Jump).center;
        assert!(near(m[0], 1.0 - c[0]) && m[1] == c[1]);
    }

    #[test]
    fn rects_stay_on_surface() {
        let mut s = Settings::default();
        for l in s.layouts.iter_mut().flatten() {
            l.size = 0.45;
            l.center = [0.975, 0.975];
        }
        s.button_scale = 2.0;
        for aspect in [0.4, 1.78] {
            for c in Control::ALL {
                let r = s.rect(c, aspect);
                assert!(
                    r[0] >= -1e-6
                        && r[1] >= -1e-6
                        && r[0] + r[2] <= 1.0001
                        && r[1] + r[3] <= 1.0001,
                    "{c:?} {aspect}"
                );
            }
        }
    }

    #[test]
    fn portrait_spread_only_untouched_factory_buttons() {
        let mut s = Settings::default();
        let aspect = 480.0 / 854.0;
        let xs: Vec<f32> = [
            Control::Debug,
            Control::Chat,
            Control::Pause,
            Control::Settings,
            Control::Perspective,
        ]
        .map(|c| s.fit(c, aspect).center[0])
        .to_vec();
        for (got, want) in xs.iter().zip([0.18, 0.34, 0.50, 0.66, 0.82]) {
            assert!(near(*got, want), "{got} != {want}");
        }
        assert!(near(s.fit(Control::Chat, aspect).size, aspect * 0.12));
        // en horizontal, sin reparto
        assert!(near(s.fit(Control::Chat, 2.0).center[0], 0.46));
        // zurdo: espejado
        s.left_handed = true;
        assert!(near(s.fit(Control::Debug, aspect).center[0], 0.82));
        // movido por el jugador: no se toca
        s.left_handed = false;
        s.layouts[0][Control::Chat.index()].center[0] = 0.40;
        assert!(near(s.fit(Control::Chat, aspect).center[0], 0.40));
        // tamaño distinto de 0.075: no se toca
        s.layouts[0][Control::Debug.index()].size = 0.08;
        assert!(near(s.fit(Control::Debug, aspect).center[0], 0.42));
    }

    #[test]
    fn factory_swap_sits_beside_inventory_and_moved_swap_stays() {
        let mut s = Settings::default();
        let a = 2400.0 / 1080.0;
        let inv = s.fit(Control::Inventory, a);
        let off = s.fit(Control::Offhand, a);
        assert!(near(off.center[0], inv.center[0] + (0.075 + 0.015) / a));
        assert!(near(off.center[1], 0.96f32.clamp(0.0375, 0.9625)));
        s.left_handed = true;
        let (inv, off) = (s.fit(Control::Inventory, a), s.fit(Control::Offhand, a));
        assert!(near(off.center[0], inv.center[0] - (0.075 + 0.015) / a));
        s.layouts[0][Control::Offhand.index()].center = [0.55, 0.43];
        assert!(near(s.fit(Control::Offhand, a).center[0], 1.0 - 0.55));
    }

    #[test]
    fn sanitize_clamps_and_replaces_non_finite() {
        let mut pl = Placement {
            center: [2.0, -1.0],
            size: 9.0,
            opacity: 3.0,
        };
        pl.sanitize();
        assert_eq!(
            (pl.center, pl.size, pl.opacity),
            ([0.975, 0.025], 0.45, 1.0)
        );
        let mut pl = Placement {
            center: [f32::NAN, f32::INFINITY],
            size: f32::NAN,
            opacity: f32::NAN,
        };
        pl.sanitize();
        assert_eq!((pl.center, pl.size, pl.opacity), ([0.5, 0.5], 0.15, 0.65));
        let mut s = Settings {
            mode: Mode::Tap,
            split_controls: true,
            sensitivity: f32::NAN,
            button_scale: 9.0,
            ..Settings::default()
        };
        s.button_visibility[3] = 7;
        s.dynamic_area_x = f32::NAN;
        s.dynamic_area_y = 4.0;
        s.sensitivity_horizontal = f32::NEG_INFINITY;
        s.sensitivity_vertical = 0.0;
        s.sanitize();
        assert!(!s.split_controls && s.button_visibility[3] == 0);
        assert_eq!(s.sensitivity_horizontal, 1.0);
        assert_eq!(
            (
                s.sensitivity,
                s.sensitivity_vertical,
                s.button_scale,
                s.dynamic_area_x,
                s.dynamic_area_y
            ),
            (1.0, 0.1, 2.0, 0.25, 1.0)
        );
    }

    #[test]
    fn visibility_follows_scheme_and_overrides() {
        let mut s = Settings::default();
        assert!(
            s.visible(Control::Attack) && s.visible(Control::Use) && s.visible(Control::Sprint)
        );
        assert!(!s.visible(Control::Offhand) && !s.visible(Control::Shield));
        s.offhand_button = true;
        s.button_visibility[Control::Use.index()] = HIDDEN;
        assert!(s.visible(Control::Offhand) && s.visible(Control::Shield));
        s.mode = Mode::Tap;
        s.button_visibility[Control::Use.index()] = FOLLOW_SCHEME;
        assert!(
            s.visible(Control::Shield) && !s.visible(Control::Use) && !s.visible(Control::Attack)
        );
        s.mode = Mode::Dpad;
        assert!(!s.visible(Control::Sprint));
        s.split_controls = true;
        assert!(s.visible(Control::Use) && !s.visible(Control::Shield));
        s.mode = Mode::Crosshair;
        s.sprint_with_joystick = true;
        assert!(!s.visible(Control::Sprint));
    }

    #[test]
    fn dynamic_strip_mirrors_and_ignores_scale() {
        let mut s = Settings {
            dynamic_joystick: true,
            ..Settings::default()
        };
        let a = s.dynamic_area(2.0).unwrap();
        assert_eq!((a[0], a[2], a[3]), (0.0, 0.25, 1.0));
        s.button_scale = 2.0;
        assert_eq!(s.dynamic_area(2.0).unwrap()[2..], a[2..]);
        s.left_handed = true;
        let b = s.dynamic_area(2.0).unwrap();
        assert!(near(b[0] + b[2], 1.0));
        s.dynamic_area_y = 0.4;
        let c = s.dynamic_area(2.0).unwrap();
        assert!(
            c[1] >= 0.0
                && c[1] + c[3] <= 1.0
                && near(c[1], s.fit(Control::Move, 2.0).center[1] - 0.2)
        );
        s.dynamic_area_x = 0.0;
        assert!(s.dynamic_area(2.0).is_none());
        s.dynamic_area_x = 0.3;
        s.mode = Mode::Dpad;
        assert!(s.dynamic_area(2.0).is_none());
    }

    #[test]
    fn serde_keys_defaults_and_unknown_fields() {
        let s: Settings =
            serde_json::from_str(r#"{"mode":"dpad","left_handed":true,"zzz":1}"#).unwrap();
        assert_eq!(
            (s.mode, s.left_handed, s.button_scale, s.shield_button),
            (Mode::Dpad, true, 1.0, true)
        );
        assert!(serde_json::from_str::<Settings>(r#"{"mode":"Tap"}"#).is_err());
        let j = serde_json::to_value(Settings::default()).unwrap();
        for k in [
            "mode",
            "split_controls",
            "left_handed",
            "swap_jump_sneak",
            "sprint_button",
            "sprint_with_joystick",
            "offhand_button",
            "shield_button",
            "button_visibility",
            "layouts",
            "sensitivity",
            "sensitivity_horizontal",
            "sensitivity_vertical",
            "sprint_toggle",
            "crosshair_gestures",
            "attack_button_look",
            "contextual_interact",
            "dynamic_joystick",
            "dynamic_area_x",
            "dynamic_area_y",
            "button_scale",
        ] {
            assert!(j.get(k).is_some(), "falta {k}");
        }
        assert_eq!(
            j["layouts"][1][0]["center"][0]
                .as_f64()
                .map(|v| (v * 100.0).round()),
            Some(13.0)
        );
        assert_eq!(j["mode"], "crosshair");
    }

    #[test]
    fn load_falls_back_sanitizes_and_save_renames() {
        let dir = std::env::temp_dir().join(format!("touch-settings-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("touch.json");
        assert_eq!(Settings::load(&path), Settings::default());
        std::fs::write(&path, "{ no es json").unwrap();
        assert_eq!(Settings::load(&path), Settings::default());
        std::fs::write(
            &path,
            r#"{"mode":"tap","split_controls":true,"button_scale":50.0}"#,
        )
        .unwrap();
        let s = Settings::load(&path);
        assert!(!s.split_controls && s.button_scale == 2.0);
        let s = Settings {
            left_handed: true,
            ..Settings::default()
        };
        s.save(&path).unwrap();
        assert!(!dir.join("touch.json.tmp").exists());
        assert!(Settings::load(&path).left_handed);
        assert!(std::fs::read_to_string(&path).unwrap().contains('\n'));
        std::fs::remove_dir_all(dir).unwrap();
    }
}

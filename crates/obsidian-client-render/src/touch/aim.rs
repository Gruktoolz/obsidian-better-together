// Copyright (c) 2026 Ludovic Marie and the Horizon contributors, under the same MIT license as Horizon (LICENSE at the repository root).

//! Funciones puras de apuntado y cámara para el táctil (sin estado).
use super::layout::Settings;

/// Nombre sin `minecraft:`; los ids de otro espacio de nombres (o sin él) nunca cuentan.
fn vanilla(item: &str) -> Option<&str> {
    item.strip_prefix("minecraft:")
}

/// Un toque corto coloca la entidad (no espera pulsación larga).
pub fn item_places_entity_on_tap(item: &str) -> bool {
    vanilla(item).is_some_and(|n| {
        n.ends_with("_boat")
            || n.ends_with("_raft")
            || n.ends_with("_spawn_egg")
            || n == "minecart"
            || n.ends_with("_minecart")
            || matches!(
                n,
                "armor_stand" | "item_frame" | "glow_item_frame" | "painting" | "end_crystal"
            )
    })
}

/// Un toque corto usa el objeto (cubos salvo leche, etc.).
pub fn item_uses_on_tap(item: &str) -> bool {
    vanilla(item).is_some_and(|n| {
        ((n == "bucket" || n.ends_with("_bucket")) && n != "milk_bucket")
            || matches!(
                n,
                "bone_meal" | "flint_and_steel" | "fire_charge" | "honeycomb" | "glass_bottle"
            )
    })
}

/// El objeto sostenido se apunta por la mira.
pub fn projectile_crosshair(item: &str) -> bool {
    vanilla(item).is_some_and(|n| {
        matches!(
            n,
            "bow"
                | "crossbow"
                | "trident"
                | "snowball"
                | "egg"
                | "ender_pearl"
                | "experience_bottle"
                | "splash_potion"
                | "lingering_potion"
                | "wind_charge"
                | "fishing_rod"
        )
    })
}

/// Grados de giro (yaw, pitch) para un arrastre `delta` en fracciones de superficie.
/// Un arrastre completo del lado largo = 180° con sensibilidad 1; 0×0 → sin giro.
pub fn camera_delta(delta: [f32; 2], width: u32, height: u32, s: &Settings) -> [f32; 2] {
    let (w, h) = (width as f32, height as f32);
    let scale = w.max(h).max(1.0);
    [
        delta[0] * w / scale * 180.0 * s.sensitivity * s.sensitivity_horizontal,
        delta[1] * h / scale * 180.0 * s.sensitivity * s.sensitivity_vertical,
    ]
}

/// 0 apagado, 1 mira, 2 barra de objetos. Sin mira, el 1 pasa a la barra.
pub fn attack_indicator(setting: u8, crosshair: bool) -> u8 {
    if setting == 1 && !crosshair {
        2
    } else {
        setting
    }
}

fn cross(a: [f64; 3], b: [f64; 3]) -> [f64; 3] {
    [
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    ]
}

/// Rayo unitario del ojo por `point` (y hacia abajo); `fov` vertical en grados.
pub fn screen_direction(
    forward: [f64; 3],
    up: [f64; 3],
    point: [f32; 2],
    aspect: f64,
    fov: f64,
) -> [f64; 3] {
    let right = cross(forward, up);
    let t = (fov.to_radians() / 2.0).tan();
    let x = (2.0 * point[0] as f64 - 1.0) * aspect * t;
    let y = (1.0 - 2.0 * point[1] as f64) * t;
    let v = [0, 1, 2].map(|i| forward[i] + right[i] * x + up[i] * y);
    let len = v.iter().map(|c| c * c).sum::<f64>().sqrt();
    if len == 0.0 { v } else { v.map(|c| c / len) }
}

/// Casilla de la barra bajo `point`, en píxeles de una GUI de `width`×`height`:
/// nueve casillas de 20 px en la barra de 22 px, centrada abajo.
pub fn hotbar_slot(width: f32, height: f32, point: [f32; 2]) -> Option<usize> {
    let x = point[0] - (width / 2.0 - 90.0);
    if !(height - 22.0..height).contains(&point[1]) || !(0.0..180.0).contains(&x) {
        return None;
    }
    Some((x / 20.0).floor() as usize)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn item_classes() {
        for id in [
            "oak_boat",
            "bamboo_raft",
            "cow_spawn_egg",
            "minecart",
            "chest_minecart",
            "armor_stand",
            "item_frame",
            "glow_item_frame",
            "painting",
            "end_crystal",
        ] {
            assert!(
                item_places_entity_on_tap(&format!("minecraft:{id}")),
                "{id}"
            );
        }
        for id in ["boat", "minecart_x", "apple", "frame"] {
            assert!(
                !item_places_entity_on_tap(&format!("minecraft:{id}")),
                "{id}"
            );
        }
        for id in [
            "water_bucket",
            "bucket",
            "bone_meal",
            "flint_and_steel",
            "fire_charge",
            "honeycomb",
            "glass_bottle",
        ] {
            assert!(item_uses_on_tap(&format!("minecraft:{id}")), "{id}");
        }
        assert!(!item_uses_on_tap("minecraft:milk_bucket") && !item_uses_on_tap("minecraft:apple"));
        assert!(
            !item_places_entity_on_tap("mod:oak_boat")
                && !item_uses_on_tap("mod:bucket")
                && !item_uses_on_tap("bucket")
        );
        for id in [
            "bow",
            "crossbow",
            "trident",
            "snowball",
            "egg",
            "ender_pearl",
            "experience_bottle",
            "splash_potion",
            "lingering_potion",
            "wind_charge",
            "fishing_rod",
        ] {
            assert!(projectile_crosshair(&format!("minecraft:{id}")), "{id}");
        }
        assert!(!projectile_crosshair("minecraft:stick") && !projectile_crosshair("mod:bow"));
    }

    #[test]
    fn indicator() {
        assert_eq!(
            [
                attack_indicator(0, true),
                attack_indicator(1, true),
                attack_indicator(1, false),
                attack_indicator(2, false),
                attack_indicator(0, false)
            ],
            [0, 1, 2, 2, 0]
        );
    }

    #[test]
    fn camera_long_side_is_180_and_equal_physical_drags_match() {
        let s = Settings::default();
        assert_eq!(camera_delta([1.0, 0.0], 2000, 1000, &s), [180.0, 0.0]);
        assert_eq!(camera_delta([0.0, 1.0], 1000, 2000, &s), [0.0, 180.0]);
        // 100 px en x de 2000 de ancho == 100 px en y de 1000 de alto
        let d = camera_delta([0.05, 0.1], 2000, 1000, &s);
        assert!((d[0] - d[1]).abs() < 1e-4 && (d[0] - 9.0).abs() < 1e-4);
        assert_eq!(camera_delta([0.3, 0.3], 0, 0, &s), [0.0, 0.0]);
        let s = Settings {
            sensitivity: 2.0,
            sensitivity_horizontal: 0.5,
            sensitivity_vertical: 3.0,
            ..Settings::default()
        };
        assert_eq!(camera_delta([1.0, 1.0], 1000, 1000, &s), [180.0, 1080.0]);
    }

    #[test]
    fn direction_centre_is_forward_and_right_is_forward_cross_up() {
        let c = screen_direction([0.0, 0.0, 1.0], [0.0, 1.0, 0.0], [0.5, 0.5], 1.0, 70.0);
        assert!((c[2] - 1.0).abs() < 1e-9);
        // forward +z, up +y => derecha = forward x up = (-1,0,0)
        let r = screen_direction([0.0, 0.0, 1.0], [0.0, 1.0, 0.0], [1.0, 0.5], 1.0, 90.0);
        assert!((r[0] + r[2]).abs() < 1e-9 && r[0] < 0.0);
        let top = screen_direction([0.0, 0.0, 1.0], [0.0, 1.0, 0.0], [0.5, 0.0], 1.0, 90.0);
        assert!((top[1] - top[2]).abs() < 1e-9); // 45° hacia arriba
        let wide = screen_direction([0.0, 0.0, 1.0], [0.0, 1.0, 0.0], [1.0, 0.5], 2.0, 90.0);
        assert!((wide[0] / wide[2] + 2.0).abs() < 1e-9);
    }

    #[test]
    fn hotbar_in_gui_pixels() {
        // GUI 320x240: barra de x=70..250, y=218..240
        assert_eq!(hotbar_slot(320.0, 240.0, [70.0, 230.0]), Some(0));
        assert_eq!(hotbar_slot(320.0, 240.0, [89.9, 218.0]), Some(0));
        assert_eq!(hotbar_slot(320.0, 240.0, [90.0, 239.9]), Some(1));
        assert_eq!(hotbar_slot(320.0, 240.0, [249.9, 230.0]), Some(8));
        assert_eq!(hotbar_slot(320.0, 240.0, [250.0, 230.0]), None);
        assert_eq!(hotbar_slot(320.0, 240.0, [69.9, 230.0]), None);
        assert_eq!(hotbar_slot(320.0, 240.0, [160.0, 217.9]), None);
        assert_eq!(hotbar_slot(320.0, 240.0, [160.0, 240.0]), None);
    }
}

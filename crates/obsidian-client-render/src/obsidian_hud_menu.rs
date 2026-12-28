//! One button per HUD widget (docs: obsidian/modulos/menu-semantico.md). The engine lists each widget as two
//! rows, a switch ("Ping: Off") and its corner ("Ping corner: Top left"); on the phone the two read as
//! duplicates and the second is greyed out while the first is off. Here the widget is one button whose value
//! is its state: Off, then each corner. The engine's options are untouched: the same two fields change,
//! only how they are shown and stepped.
use crate::extras::Corner;
use crate::pvp::{Opt, Pvp};

/// Whether the phone's merged widgets apply (the semantic menu is Android's).
pub fn enabled() -> bool {
    // Tests walk the semantic menu on the desktop, where its widgets are merged too.
    cfg!(any(target_os = "android", test))
}

/// The corner option that a HUD widget's switch carries, if the switch is one of the merged pairs.
pub fn corner_of(switch: Opt) -> Option<Opt> {
    Some(match switch {
        Opt::HudArmour => Opt::HudArmourCorner,
        Opt::HudEffects => Opt::HudEffectsCorner,
        Opt::HudHeld => Opt::HudHeldCorner,
        Opt::HudPing => Opt::HudPingCorner,
        Opt::HudCoords => Opt::HudCoordsCorner,
        Opt::HudServer => Opt::HudServerCorner,
        Opt::HudCombo => Opt::HudComboCorner,
        Opt::HudFps => Opt::HudFpsCorner,
        Opt::HudCps => Opt::HudCpsCorner,
        Opt::HudKeys => Opt::HudKeysCorner,
        Opt::HudClock => Opt::HudClockCorner,
        Opt::HudReach => Opt::HudReachCorner,
        Opt::HudSpeed => Opt::HudSpeedCorner,
        _ => return None,
    })
}

/// Whether this option is the corner half of a merged pair (not listed on the phone).
pub fn is_merged_corner(opt: Opt) -> bool {
    Opt::ALL.iter().any(|&s| corner_of(s) == Some(opt))
}

/// The widget's switch and corner, to read or change.
fn slot(p: &mut Pvp, switch: Opt) -> Option<(&mut bool, &mut Corner)> {
    let u = &mut p.hud;
    Some(match switch {
        Opt::HudArmour => (&mut u.armour, &mut u.armour_corner),
        Opt::HudEffects => (&mut u.effects, &mut u.effects_corner),
        Opt::HudHeld => (&mut u.held, &mut u.held_corner),
        Opt::HudPing => (&mut u.ping, &mut u.ping_corner),
        Opt::HudCoords => (&mut u.coords, &mut u.coords_corner),
        Opt::HudServer => (&mut u.server, &mut u.server_corner),
        Opt::HudCombo => (&mut u.combo, &mut u.combo_corner),
        Opt::HudFps => (&mut u.fps, &mut u.fps_corner),
        Opt::HudCps => (&mut u.cps, &mut u.cps_corner),
        Opt::HudKeys => (&mut u.keys, &mut u.keys_corner),
        Opt::HudClock => (&mut u.clock, &mut u.clock_corner),
        Opt::HudReach => (&mut u.reach, &mut u.reach_corner),
        Opt::HudSpeed => (&mut u.speed, &mut u.speed_corner),
        _ => return None,
    })
}

/// The state's position in the cycle: 0 is off, 1..=4 are the corners in `Corner::ALL` order.
fn position(on: bool, corner: Corner) -> usize {
    if !on {
        return 0;
    }
    1 + Corner::ALL.iter().position(|&c| c == corner).unwrap_or(0)
}

/// What the button shows after its name: "Off" or the corner.
pub fn value(p: &Pvp, switch: Opt) -> Option<String> {
    let mut copy = p.clone();
    let (on, corner) = slot(&mut copy, switch)?;
    Some(if *on {
        crate::lang::get_or(
            &format!("obsidian.pvp.corner.{}", corner.name()),
            corner.label(),
        )
    } else {
        crate::lang::get_or("options.off", "Off")
    })
}

/// A click: Off → first corner → … → last corner → Off (backwards when `back`).
pub fn cycle(p: &mut Pvp, switch: Opt, back: bool) -> bool {
    let Some((on, corner)) = slot(p, switch) else {
        return false;
    };
    let steps = Corner::ALL.len() + 1;
    let now = position(*on, *corner);
    let next = if back {
        (now + steps - 1) % steps
    } else {
        (now + 1) % steps
    };
    if next == 0 {
        *on = false;
    } else {
        *on = true;
        *corner = Corner::ALL[next - 1];
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_widget_goes_off_then_through_each_corner_and_back() {
        let mut p = Pvp::default();
        p.hud.ping = false;
        let mut seen = Vec::new();
        for _ in 0..5 {
            cycle(&mut p, Opt::HudPing, false);
            seen.push((p.hud.ping, p.hud.ping_corner));
        }
        assert_eq!(
            seen,
            [
                (true, Corner::TopLeft),
                (true, Corner::TopRight),
                (true, Corner::BottomLeft),
                (true, Corner::BottomRight),
                (false, Corner::BottomRight),
            ]
        );
        cycle(&mut p, Opt::HudPing, true);
        assert!(p.hud.ping && p.hud.ping_corner == Corner::BottomRight);
    }

    #[test]
    fn every_merged_switch_has_its_corner_and_its_slot() {
        for &o in Opt::ALL {
            if let Some(c) = corner_of(o) {
                assert!(is_merged_corner(c));
                assert!(value(&Pvp::default(), o).is_some(), "{o:?} has no slot");
            }
        }
    }
}

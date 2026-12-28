use super::*;
use layout::{HIDDEN, SHOWN};
use std::time::Duration;

fn ctl(mode: Mode) -> TouchControls {
    let mut t = TouchControls::default();
    t.settings.mode = mode;
    t.viewport(2000, 1000);
    t
}
fn centre(t: &TouchControls, c: Control) -> [f32; 2] {
    t.settings.fit(c, t.aspect).center
}
fn age(t: &mut TouchControls, ms: u64) {
    for (r, _) in t.fingers.values_mut() {
        if let Role::Look { since, .. } = r {
            *since -= Duration::from_millis(ms);
        }
    }
}
const WORLD: [f32; 2] = [0.45, 0.2];

#[test]
fn jump_survives_quick_tap_for_one_poll() {
    let mut t = ctl(Mode::Crosshair);
    let p = centre(&t, Control::Jump);
    t.update(1, p, true, false);
    t.update(1, p, false, true);
    assert!(t.poll_state().held(Button::South));
    assert!(!t.poll_state().held(Button::South));
}

#[test]
fn offhand_swaps_hands() {
    let mut t = ctl(Mode::Crosshair);
    t.settings.offhand_button = true;
    t.update(1, centre(&t, Control::Offhand), true, false);
    assert!(t.clicked);
    assert_eq!(
        t.key_events(),
        vec![(SWAP_HANDS.into(), true), (SWAP_HANDS.into(), false)]
    );
}

#[test]
fn shield_stays_held_off_button() {
    let mut t = ctl(Mode::Tap);
    t.settings.shield_button = true;
    t.shield_available = true;
    t.update(1, centre(&t, Control::Shield), true, false);
    t.update(1, [0.3, 0.3], false, false);
    assert!(t.shield_held() && t.poll_state().triggers[0] == 1.0);
    t.update(1, [0.3, 0.3], false, true);
    t.poll_state();
    assert_eq!(t.poll_state().triggers, [0.0; 2]);
}

#[test]
fn sprint_toggle_latches_and_clear_resets() {
    let mut t = ctl(Mode::Crosshair);
    t.settings.sprint_toggle = true;
    let p = centre(&t, Control::Sprint);
    t.update(1, p, true, false);
    t.update(1, p, false, true);
    assert!(t.poll_state().held(Button::LeftStick));
    assert!(t.poll_state().held(Button::LeftStick));
    t.clear();
    assert!(!t.poll_state().held(Button::LeftStick));
}

#[test]
fn hidden_sprint_sends_nothing() {
    let mut t = ctl(Mode::Crosshair);
    t.settings.sprint_button = false;
    let p = centre(&t, Control::Sprint);
    t.update(1, p, true, false);
    t.update(1, p, false, true);
    assert!(!t.poll_state().held(Button::LeftStick));
}

#[test]
fn second_finger_cannot_steal_joystick() {
    let mut t = ctl(Mode::Crosshair);
    let c = centre(&t, Control::Move);
    t.update(1, [c[0] + 0.05, c[1]], true, false);
    t.update(2, c, true, false);
    assert!(matches!(t.fingers[&2].0, Role::Ignore));
    assert!(t.poll_state().left[0] > 0.0);
}

#[test]
fn dpad_double_tap_sneak_crouches() {
    let mut t = ctl(Mode::Dpad);
    let p = centre(&t, Control::Sneak);
    t.update(1, p, true, false);
    t.update(1, p, false, true);
    assert!(!t.poll_state().held(Button::RightStick));
    t.update(1, p, true, false);
    t.update(1, p, false, true);
    assert!(t.poll_state().held(Button::RightStick));
}

#[test]
fn force_crosshair_brings_back_use_unless_hidden() {
    let mut t = ctl(Mode::Tap);
    assert!(!t.visible(Control::Attack));
    t.force_crosshair = true;
    assert!(t.visible(Control::Attack));
    t.settings.button_visibility[Control::Attack.index()] = HIDDEN;
    assert!(!t.visible(Control::Attack));
    t.settings.button_visibility[Control::Attack.index()] = SHOWN;
    assert!(t.visible(Control::Attack));
}

#[test]
fn auxiliary_only_hides_movement() {
    let mut t = ctl(Mode::Crosshair);
    t.auxiliary_only = true;
    t.update(1, centre(&t, Control::Jump), true, false);
    assert!(matches!(t.fingers[&1].0, Role::Look { .. }));
    t.update(2, centre(&t, Control::Chat), true, false);
    assert!(t.chat_requested && t.owns_pointer(2));
}

#[test]
fn contextual_use_in_tap() {
    let mut t = ctl(Mode::Tap);
    assert!(!t.visible(Control::Use));
    t.settings.contextual_interact = true;
    t.context_use = true;
    assert!(t.visible(Control::Use));
    t.context_use = false;
    assert!(!t.visible(Control::Use));
}

#[test]
fn wobble_is_not_a_drag_but_a_drag_turns() {
    let mut t = ctl(Mode::Tap);
    t.update(1, WORLD, true, false);
    assert_eq!(
        t.update(1, [WORLD[0] + 0.001, WORLD[1]], false, false),
        [0.0; 2]
    );
    let d = t.update(1, [WORLD[0] + 0.1, WORLD[1]], false, false);
    assert!(d[0] > 0.09);
    assert_eq!(t.poll_state().triggers, [0.0; 2]);
}

#[test]
fn tap_aims_where_it_lands_once() {
    let mut t = ctl(Mode::Tap);
    t.hold_uses_item = true;
    t.update(1, WORLD, true, false);
    t.update(1, WORLD, false, true);
    t.poll_state();
    assert_eq!(t.aim, Some(WORLD));
    assert_eq!(t.take_tap(), Some(true));
    assert_eq!(t.take_tap(), None);
    t.poll_state();
    assert_eq!(t.aim, None);
}

#[test]
fn projectile_tap_aims_at_centre() {
    let mut t = ctl(Mode::Tap);
    t.projectile_crosshair = true;
    t.update(1, WORLD, true, false);
    t.update(1, WORLD, false, true);
    t.poll_state();
    assert_eq!(t.aim, Some([0.5, 0.5]));
}

#[test]
fn crosshair_mode_ignores_world_unless_gestures() {
    let mut t = ctl(Mode::Crosshair);
    t.update(1, WORLD, true, false);
    t.update(1, WORLD, false, true);
    assert_eq!(t.take_tap(), None);
    t.settings.crosshair_gestures = true;
    t.update(1, WORLD, true, false);
    t.update(1, WORLD, false, true);
    assert_eq!(t.take_tap(), Some(false));
    t.poll_state();
    assert_eq!(t.aim, Some([0.5, 0.5]));
    assert_eq!(t.pointer(), None);
}

#[test]
fn long_hold_mines_through_drag_and_ends_on_lift() {
    let mut t = ctl(Mode::Tap);
    t.update(1, WORLD, true, false);
    age(&mut t, 400);
    let s = t.poll_state();
    assert!(t.holding && !t.holding_use && s.triggers == [0.0, 1.0]);
    t.update(1, [0.6, 0.3], false, false);
    let s = t.poll_state();
    assert_eq!((s.triggers, t.aim), ([0.0, 1.0], Some([0.6, 0.3])));
    t.update(1, [0.6, 0.3], false, true);
    let s = t.poll_state();
    assert!(!t.holding && s.triggers == [0.0; 2]);
}

#[test]
fn looking_around_with_food_never_eats() {
    let mut t = ctl(Mode::Tap);
    t.hold_uses_item = true;
    t.update(1, WORLD, true, false);
    t.update(1, [0.7, 0.2], false, false);
    age(&mut t, 1000);
    assert_eq!(t.poll_state().triggers, [0.0; 2]);
    assert_eq!(t.pointer(), Some([0.7, 0.2]));
}

#[test]
fn latch_use_turns_hold_into_use_not_tap() {
    let mut t = ctl(Mode::Tap);
    t.update(1, WORLD, true, false);
    age(&mut t, 400);
    t.poll_state();
    t.latch_use();
    assert!(t.holding_use);
    t.update(1, WORLD, false, true);
    t.poll_state();
    assert!(!t.holding && !t.holding_use);
    assert_eq!(t.take_tap(), None);
}

#[test]
fn attack_button_turns_camera_only_when_enabled() {
    let mut t = ctl(Mode::Crosshair);
    let p = centre(&t, Control::Attack);
    t.settings.attack_button_look = false;
    t.update(1, p, true, false);
    assert_eq!(t.update(1, [p[0] - 0.02, p[1]], false, false), [0.0; 2]);
    t.settings.attack_button_look = true;
    assert!(t.update(1, [p[0] - 0.05, p[1]], false, false)[0] < 0.0);
    assert_eq!(t.poll_state().triggers[1], 1.0);
}

#[test]
fn dynamic_joystick_anchors_at_landing_and_beats_nothing_fixed() {
    let mut t = ctl(Mode::Tap);
    t.settings.dynamic_joystick = true;
    let home = centre(&t, Control::Move);
    let pt = [0.02, home[1] - 0.25]; // dentro de la franja, fuera del joystick fijo
    assert!(t.control_at(pt) == Some(Control::Move));
    t.update(1, pt, true, false);
    assert_eq!(t.fingers[&1].0, Role::Move(pt));
    assert_eq!(t.control_at([0.3, 0.02]), None);
    t.settings.button_visibility[Control::Move.index()] = HIDDEN;
    assert_eq!(t.control_at(pt), None);
}

#[test]
fn dpad_slides_to_axis() {
    let mut t = ctl(Mode::Dpad);
    let c = centre(&t, Control::Move);
    t.update(1, [c[0], c[1] + 0.12], true, false);
    t.update(1, [c[0] - 0.2, c[1]], false, false);
    assert_eq!(t.poll_state().left, [-1.0, 0.0]);
}

fn left_after_drag(t: &mut TouchControls, dx: f32, dy: f32) -> [f32; 2] {
    let c = centre(t, Control::Move);
    // se posa dentro del joystick pero fuera del Sneak del dpad, que lo cubre; el ancla es el centro
    t.update(1, [c[0], c[1] + 0.12], true, false);
    t.update(1, [c[0] + dx, c[1] + dy], false, false);
    t.poll_state().left
}

#[test]
fn unset_aspect_is_16_by_9_and_viewport_sets_it() {
    let mut t = TouchControls::default();
    assert!((t.aspect() - 16.0 / 9.0).abs() < 1e-6);
    t.viewport(1080, 2400);
    assert!((t.aspect - 0.45).abs() < 1e-6);
}

#[test]
fn stick_axes_and_unit_circle() {
    let mut t = ctl(Mode::Crosshair);
    let radius = 0.16; // 0.32 / 2
    // 0.5 radio a la derecha (x se mide en alturas: dx·aspect)
    let l = left_after_drag(&mut t, 0.5 * radius / 2.0, 0.0);
    assert!((l[0] - 0.5).abs() < 1e-4 && l[1] == 0.0);
    t.clear();
    // arriba = +y, y más allá del borde se limita al círculo unidad
    let l = left_after_drag(&mut t, 0.0, -3.0 * radius);
    assert!((l[1] - 1.0).abs() < 1e-4);
}

#[test]
fn sprint_with_joystick_compares_y_before_normalising_and_never_in_dpad() {
    let mut t = ctl(Mode::Crosshair);
    t.settings.sprint_with_joystick = true;
    // y = 0.9 radios, x grande: el círculo se recorta pero y no pasa de 1 → sin sprint
    left_after_drag(&mut t, 0.5, -0.9 * 0.16);
    assert!(!t.poll_state().held(Button::LeftStick));
    t.clear();
    let l = left_after_drag(&mut t, 0.0, -1.2 * 0.16);
    assert!((l[1] - 1.0).abs() < 1e-4);
    // la pulsación sale del estado vivo del dedo
    assert!(t.poll_state().held(Button::LeftStick));
    // sin la opción, no
    t.clear();
    t.settings.sprint_with_joystick = false;
    left_after_drag(&mut t, 0.0, -1.2 * 0.16);
    assert!(!t.poll_state().held(Button::LeftStick));
    let mut d = ctl(Mode::Dpad);
    d.settings.sprint_with_joystick = true;
    left_after_drag(&mut d, 0.0, -1.2 * 0.10 / 2.0 * 2.0);
    assert!(!d.poll_state().held(Button::LeftStick));
}

#[test]
fn dpad_dead_zone_is_a_third_and_diagonal_is_normalised() {
    let mut t = ctl(Mode::Dpad);
    let r = 0.16; // Move fábrica 0.32
    // 0.30 radios: dentro de la zona muerta; 0.34: ya cuenta
    assert_eq!(left_after_drag(&mut t, 0.0, -0.30 * r), [0.0, 0.0]);
    t.clear();
    assert_eq!(left_after_drag(&mut t, 0.0, -0.34 * r), [0.0, 1.0]);
    t.clear();
    let l = left_after_drag(&mut t, 0.5 * r / 2.0, -0.5 * r);
    assert!((l[0] - 0.70710677).abs() < 1e-5 && (l[1] - 0.70710677).abs() < 1e-5);
}

#[test]
fn button_map_and_swap_only_moves_slots() {
    let map = [
        (Control::Sprint, Button::LeftStick),
        (Control::Jump, Button::South),
        (Control::Sneak, Button::RightStick),
        (Control::Pause, Button::Start),
        (Control::Inventory, Button::North),
    ];
    for (c, b) in map {
        let mut t = ctl(Mode::Crosshair);
        let p = centre(&t, c);
        t.update(1, p, true, false);
        assert!(t.poll_state().held(b), "{c:?}");
    }
    let mut t = ctl(Mode::Crosshair);
    for (c, i) in [(Control::Attack, 1), (Control::Use, 0)] {
        t.clear();
        let p = centre(&t, c);
        t.update(1, p, true, false);
        assert_eq!(t.poll_state().triggers[i], 1.0, "{c:?}");
    }
    // Dpad con swap: Jump está donde estaba Sneak, pero sigue siendo South
    let mut t = ctl(Mode::Dpad);
    t.settings.swap_jump_sneak = true;
    let p = centre(&t, Control::Jump);
    assert!((p[0] - 0.13).abs() < 1e-6);
    t.update(1, p, true, false);
    // sobre el dpad gana el último dibujado: Sneak ocupa ahora el sitio de Jump (0.90), así que aquí cae Jump
    assert!(t.poll_state().held(Button::South));
}

#[test]
fn requests_and_swap_use_action_token() {
    let mut t = ctl(Mode::Crosshair);
    t.update(1, centre(&t, Control::Debug), true, false);
    t.update(2, centre(&t, Control::Perspective), true, false);
    t.update(3, centre(&t, Control::Settings), true, false);
    assert!(
        t.debug_requested && t.perspective_requested && t.settings_requested && !t.chat_requested
    );
    assert!(t.fingers.values().all(|(r, _)| *r == Role::Ignore));
    assert_eq!(SWAP_HANDS, "action:key.swapOffhand");
    assert!(t.key_events().is_empty());
}

#[test]
fn key_events_drain() {
    let mut t = ctl(Mode::Crosshair);
    t.settings.offhand_button = true;
    t.update(1, centre(&t, Control::Offhand), true, false);
    assert_eq!(t.key_events().len(), 2);
    assert!(t.key_events().is_empty());
}

#[test]
fn shield_needs_button_and_availability() {
    let mut t = ctl(Mode::Tap);
    t.shield_available = true;
    t.update(1, centre(&t, Control::Shield), true, false);
    assert!(t.shield_held());
    t.settings.shield_button = false;
    assert!(!t.shield_held());
    t.settings.shield_button = true;
    t.shield_available = false;
    assert!(!t.shield_held() && !t.visible(Control::Shield));
    // mira forzada con Use y Shield siguiendo el esquema: el escudo desaparece
    t.shield_available = true;
    assert!(t.visible(Control::Shield));
    t.force_crosshair = true;
    assert!(!t.visible(Control::Shield));
    t.settings.button_visibility[Control::Use.index()] = HIDDEN;
    assert!(t.visible(Control::Shield));
}

#[test]
fn held_use_finger_keeps_contextual_use_visible() {
    let mut t = ctl(Mode::Tap);
    t.settings.contextual_interact = true;
    t.context_use = true;
    t.update(1, centre(&t, Control::Use), true, false);
    t.context_use = false;
    assert!(t.visible(Control::Use));
    t.update(1, centre(&t, Control::Use), false, true);
    assert!(!t.visible(Control::Use));
    t.settings.button_visibility[Control::Use.index()] = HIDDEN;
    t.context_use = true;
    assert!(!t.visible(Control::Use));
}

#[test]
fn committed_hold_survives_drag_and_latch_use_sticks() {
    let mut t = ctl(Mode::Tap);
    t.update(1, WORLD, true, false);
    age(&mut t, 400);
    t.update(1, [0.6, 0.3], false, false);
    // sigue comprometido tras arrastrar y girar
    assert!(t.update(1, [0.7, 0.3], false, false)[0] > 0.0);
    t.poll_state();
    assert!(t.holding);
    t.latch_use();
    assert!(t.holding_use);
    let s = t.poll_state();
    assert!(t.holding_use && s.triggers == [1.0, 0.0]);
}

#[test]
fn latch_use_without_committed_finger_does_nothing() {
    let mut t = ctl(Mode::Tap);
    t.update(1, WORLD, true, false);
    t.poll_state();
    t.latch_use();
    assert!(!t.holding_use);
}

#[test]
fn short_tap_needs_world_gestures_and_under_hold_delay() {
    let mut t = ctl(Mode::Tap);
    t.update(1, WORLD, true, false);
    age(&mut t, 400);
    t.update(1, WORLD, false, true);
    assert_eq!(t.take_tap(), None);
    assert_eq!(t.pointer(), None);
    t.update(2, WORLD, true, false);
    t.update(2, WORLD, false, true);
    assert_eq!(t.pointer(), Some(WORLD)); // marcador de 180 ms
    assert_eq!(t.take_tap(), Some(false));
}

#[test]
fn clear_drops_everything() {
    let mut t = ctl(Mode::Tap);
    t.settings.sprint_toggle = true;
    t.update(1, centre(&t, Control::Sprint), true, false);
    t.update(2, WORLD, true, false);
    t.update(2, WORLD, false, true);
    t.update(3, WORLD, true, false);
    age(&mut t, 400);
    t.poll_state();
    t.update(4, centre(&t, Control::Chat), true, false);
    t.last_sneak_tap = Some(std::time::Instant::now());
    t.clear();
    assert!(t.fingers.is_empty() && t.aim.is_none() && !t.holding && !t.holding_use);
    assert!(t.last_marker.is_none() && t.pending_tap.is_none() && t.tap_aim.is_none());
    assert!(!t.sprint_latched && t.last_sneak_tap.is_none() && !t.chat_requested);
    assert_eq!(t.poll_state(), PadState::default());
}

#[test]
fn sprint_press_without_toggle_is_a_held_button() {
    let mut t = ctl(Mode::Crosshair);
    t.sprint_latched = true;
    let p = centre(&t, Control::Sprint);
    t.update(1, p, true, false);
    assert!(!t.sprint_latched && t.poll_state().held(Button::LeftStick));
    t.update(1, p, false, true);
    t.poll_state();
    assert!(!t.poll_state().held(Button::LeftStick));
}

#[test]
fn second_look_finger_coexists_and_dynamic_second_move_becomes_look() {
    let mut t = ctl(Mode::Tap);
    t.settings.dynamic_joystick = true;
    t.update(1, [0.05, 0.3], true, false);
    assert_eq!(t.fingers[&1].0, Role::Move([0.05, 0.3]));
    // otro dedo en la franja con Move ya activo: cámara, no joystick
    t.update(2, [0.1, 0.2], true, false);
    assert!(matches!(t.fingers[&2].0, Role::Look { .. }));
    t.update(3, WORLD, true, false);
    assert!(matches!(t.fingers[&3].0, Role::Look { .. }));
    // el joystick fijo con Move ya tomado: Ignore
    let c = centre(&t, Control::Move);
    t.update(4, c, true, false);
    assert_eq!(t.fingers[&4].0, Role::Ignore);
    t.update(1, [0.05, 0.3], false, true);
    // Move liberado: la franja vuelve a captar con ancla donde cae el dedo
    t.update(5, [0.2, 0.9], true, false);
    assert_eq!(t.fingers[&5].0, Role::Move([0.2, 0.9]));
}

#[test]
fn fixed_joystick_and_buttons_win_over_strip() {
    let mut t = ctl(Mode::Tap);
    t.settings.dynamic_joystick = true;
    t.settings.dynamic_area_x = 1.0;
    t.settings.shield_button = true;
    t.shield_available = true;
    // el escudo (a la derecha) gana a la franja que lo cubre
    assert_eq!(
        t.control_at(centre(&t, Control::Shield)),
        Some(Control::Shield)
    );
    // dynamic_area_x = 0: no captura
    t.settings.dynamic_area_x = 0.0;
    assert_eq!(t.control_at([0.02, 0.3]), None);
    // el joystick fijo sigue tocable, con su centro como ancla
    let c = centre(&t, Control::Move);
    t.update(1, [c[0] + 0.01, c[1]], true, false);
    assert_eq!(t.fingers[&1].0, Role::Move(c));
}

#[test]
fn button_scale_scales_hit_areas_not_saved_sizes() {
    let mut t = ctl(Mode::Crosshair);
    let p = t.settings.fit(Control::Jump, t.aspect).center;
    let edge = [p[0], p[1] + 0.16 * 1.4 / 2.0]; // fuera del salto normal (0.08), dentro si escala ×1.5
    assert_eq!(t.control_at(edge), None);
    t.settings.button_scale = 1.5;
    assert_eq!(t.control_at(edge), Some(Control::Jump));
    assert_eq!(t.settings.layouts[0][Control::Jump.index()].size, 0.16);
}

#[test]
fn hit_test_is_inclusive_on_edges_and_last_drawn_wins() {
    let t = ctl(Mode::Dpad);
    let r = t.settings.rect(Control::Sneak, t.aspect);
    assert_eq!(t.control_at([r[0], r[1]]), Some(Control::Sneak)); // borde incluido, y Sneak va después de Move
}

use super::*;
use crate::Macros;

const PACK: &str = "\
profile.P1=!FOG shadowMapResolution=512 QUALITY=low
profile.P2=profile.P1 TAA
profile.P3=shadowMapResolution=4096 shadowDistance=256.0
profile.P4=profile.P3 !TAA QUALITY=ultra";

fn properties(text: &str) -> Properties {
    Properties::parse(text, &Macros::standard())
}

fn option(name: &str, default: &str, values: &[&str], switch: bool) -> PackOption {
    PackOption {
        name: name.into(),
        default: default.into(),
        values: values.iter().map(|&value| value.into()).collect(),
        switch,
        tested: true,
    }
}

fn options() -> BTreeMap<String, PackOption> {
    [
        option(
            "shadowMapResolution",
            "2048",
            &["512", "1024", "2048", "4096"],
            false,
        ),
        option(
            "shadowDistance",
            "128.0",
            &["64.0", "96.0", "128.0", "256.0"],
            false,
        ),
        option("FOG", "true", &["false", "true"], true),
        option("TAA", "false", &["false", "true"], true),
        option(
            "QUALITY",
            "high",
            &["low", "medium", "high", "ultra"],
            false,
        ),
    ]
    .into_iter()
    .map(|option| (option.name.clone(), option))
    .collect()
}

fn values<const N: usize>(pairs: [(&str, &str); N]) -> BTreeMap<String, String> {
    pairs
        .into_iter()
        .map(|(key, value)| (key.into(), value.into()))
        .collect()
}

#[test]
fn t1_ranks_by_cost() {
    let ranked = profiles_by_cost(&properties(PACK), &options());
    let expected = [
        ("P1", -2.0952),
        ("P2", -1.0952),
        ("P3", 1.2381),
        ("P4", 1.5714),
    ];
    assert_eq!(ranked.len(), expected.len());
    for ((name, cost), (expected_name, expected_cost)) in ranked.iter().zip(expected) {
        assert_eq!(name, expected_name);
        assert!((cost - expected_cost).abs() < 0.0001, "{name}: {cost}");
    }
}

#[test]
fn t2_high_picks_second_with_four_profiles() {
    let (actual, picked) = auto_values(
        &properties(PACK),
        &options(),
        AutoProfile::HIGH,
        &BTreeMap::new(),
    );
    assert_eq!(picked.as_deref(), Some("P2"));
    assert_eq!(
        actual,
        values([
            ("FOG", "false"),
            ("TAA", "true"),
            ("QUALITY", "low"),
            ("shadowMapResolution", "512"),
            ("shadowDistance", "96.0"),
        ])
    );
}

#[test]
fn t3_t4_player_overrides_profile_and_shadow_cap() {
    let chosen = values([("FOG", "true"), ("shadowDistance", "256.0")]);
    let (actual, picked) = auto_values(&properties(PACK), &options(), AutoProfile::HIGH, &chosen);
    assert_eq!(picked.as_deref(), Some("P2"));
    assert_eq!(
        actual,
        values([
            ("FOG", "true"),
            ("TAA", "true"),
            ("QUALITY", "low"),
            ("shadowMapResolution", "512"),
            ("shadowDistance", "256.0"),
        ])
    );
}

#[test]
fn t5_two_profiles_pick_lightest() {
    let props = properties("profile.P3=shadowMapResolution=4096\nprofile.P1=!FOG");
    let (_, picked) = auto_values(&props, &options(), AutoProfile::HIGH, &BTreeMap::new());
    assert_eq!(picked.as_deref(), Some("P1"));
}

#[test]
fn t6_without_profiles_only_shadow_defaults_are_capped() {
    let (actual, picked) = auto_values(
        &Properties::default(),
        &options(),
        AutoProfile::HIGH,
        &BTreeMap::new(),
    );
    assert_eq!(picked, None);
    assert_eq!(
        actual,
        values([("shadowMapResolution", "1024"), ("shadowDistance", "96.0")])
    );
}

#[test]
fn rank_outside_candidates_still_caps_defaults_and_applies_player_values() {
    let auto = AutoProfile {
        rank: usize::MAX,
        ..AutoProfile::HIGH
    };
    let chosen = values([("shadowDistance", "256.0")]);
    let (actual, picked) = auto_values(&properties(PACK), &options(), auto, &chosen);
    assert_eq!(picked, None);
    assert_eq!(
        actual,
        values([("shadowMapResolution", "1024"), ("shadowDistance", "256.0")])
    );
}

#[test]
fn t7_cap_requires_a_supported_value_at_or_below_the_limit() {
    let resolution = option("shadowMapResolution", "2048", &["2048", "4096"], false);
    assert_eq!(cap(&resolution, "2048", 1024.0), None);
}

#[test]
fn t8_missing_profile() {
    assert_eq!(profile_values(&properties(PACK), "NOPE"), None);
}

#[test]
fn t9_cyclic_inheritance_terminates() {
    let props = properties("profile.C1=profile.C2 X\nprofile.C2=profile.C1 Y");
    assert_eq!(
        profile_values(&props, "C1"),
        Some(values([("X", "true"), ("Y", "true")]))
    );
}

#[test]
fn t10_mixed_separators_split_on_first_assignment_character() {
    let props = properties(
        "profile.A=shadowDistance:96.0,FOG\tX=a:b\nprofile.B=shadowDistance=96.0 FOG,X:a:b",
    );
    let expected = values([("shadowDistance", "96.0"), ("FOG", "true"), ("X", "a:b")]);
    assert_eq!(profile_values(&props, "A"), Some(expected.clone()));
    assert_eq!(profile_values(&props, "B"), Some(expected));
}

#[test]
fn t11_negated_option_is_false() {
    let props = properties("profile.A=!FOG");
    assert_eq!(
        profile_values(&props, "A"),
        Some(values([("FOG", "false")]))
    );
}

#[test]
fn child_assignments_win_and_later_parents_override_earlier_ones() {
    let props = properties(
        "\
profile.A=X=child profile.B profile.C X=last
profile.B=X=first Y=first ONLY_B
profile.C=X=second Y=second",
    );
    assert_eq!(
        profile_values(&props, "A"),
        Some(values(
            [("X", "last"), ("Y", "second"), ("ONLY_B", "true"),]
        ))
    );
}

#[test]
fn inherits_through_eight_links() {
    let props = properties(
        "\
profile.A=profile.B
profile.B=profile.C
profile.C=profile.D
profile.D=profile.E
profile.E=profile.F
profile.F=profile.G
profile.G=profile.H
profile.H=profile.I
profile.I=profile.J INCLUDED
profile.J=EXCLUDED",
    );
    assert_eq!(
        profile_values(&props, "A"),
        Some(values([("INCLUDED", "true")]))
    );
}

#[test]
fn only_known_scales_qualify_and_equal_costs_sort_by_name() {
    let props = properties(
        "\
profile.Z=FOG
profile.A=!TAA
profile.B=TONEMAP=aces
profile.C=UNKNOWN
profile.D=QUALITY=high",
    );
    let mut opts = options();
    opts.insert(
        "TONEMAP".into(),
        option("TONEMAP", "aces", &["reinhard", "aces"], false),
    );
    assert_eq!(
        profiles_by_cost(&props, &opts),
        vec![("A".into(), 0.0), ("D".into(), 0.0), ("Z".into(), 0.0),]
    );
}

#[test]
fn cap_returns_the_packs_spelling_and_keeps_a_valid_current_value() {
    let distance = option(
        "shadowDistance",
        "128.0F",
        &[" 96.0f ", "64", "128.0F"],
        false,
    );
    assert_eq!(cap(&distance, "128.0F", 100.0), Some("96.0f"));
    assert_eq!(cap(&distance, "64", 100.0), None);
}

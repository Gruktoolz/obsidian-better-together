//! Chooses a lower-cost shader profile and bounds its shadow settings.

use std::collections::{BTreeMap, HashSet};

use crate::{PackOption, Properties};

const PROFILE_PREFIX: &str = "profile.";
const MAX_INHERITANCE_DEPTH: u8 = 8;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct AutoProfile {
    pub rank: usize,
    pub shadow_resolution: f64,
    pub shadow_distance: f64,
}

impl AutoProfile {
    pub const HIGH: Self = Self {
        rank: 1,
        shadow_resolution: 1024.0,
        shadow_distance: 96.0,
    };
}

pub fn profile_values(properties: &Properties, name: &str) -> Option<BTreeMap<String, String>> {
    resolve(&profile_texts(properties), name)
}

fn profile_texts(properties: &Properties) -> BTreeMap<&str, &str> {
    let mut texts = BTreeMap::new();
    for entry in &properties.entries {
        if let Some(name) = entry.key.strip_prefix(PROFILE_PREFIX) {
            texts.entry(name).or_insert(entry.value.as_str());
        }
    }
    texts
}

fn resolve<'a>(texts: &BTreeMap<&'a str, &'a str>, name: &str) -> Option<BTreeMap<String, String>> {
    let (&name, _) = texts.get_key_value(name)?;
    let mut values = BTreeMap::new();
    collect(texts, name, 0, &mut HashSet::new(), &mut values);
    Some(values)
}

fn collect<'a>(
    texts: &BTreeMap<&'a str, &'a str>,
    name: &'a str,
    depth: u8,
    visited: &mut HashSet<(&'a str, u8)>,
    values: &mut BTreeMap<String, String>,
) {
    let Some(&text) = texts.get(name) else { return };
    // Visit in descending priority. An identical expansion can only repeat keys already seen.
    if !visited.insert((name, depth)) {
        return;
    }
    let words = text
        .split([' ', ',', '\t'])
        .rev()
        .filter(|word| !word.is_empty());
    for word in words
        .clone()
        .filter(|word| !word.starts_with(PROFILE_PREFIX))
    {
        let (key, value) = if let Some(key) = word.strip_prefix('!') {
            (key, "false")
        } else {
            word.split_once(['=', ':']).unwrap_or((word, "true"))
        };
        values
            .entry(key.to_owned())
            .or_insert_with(|| value.to_owned());
    }
    if depth < MAX_INHERITANCE_DEPTH {
        for parent in words.filter_map(|word| word.strip_prefix(PROFILE_PREFIX)) {
            collect(texts, parent, depth + 1, visited, values);
        }
    }
}

pub fn profiles_by_cost(
    properties: &Properties,
    options: &BTreeMap<String, PackOption>,
) -> Vec<(String, f64)> {
    let texts = profile_texts(properties);
    let mut ranked = Vec::new();
    for &name in texts.keys() {
        let values = resolve(&texts, name).expect("indexed profile");
        let mut cost = 0.0;
        let mut has_scale = false;
        for (key, value) in &values {
            if let Some(option) = options.get(key) {
                let bounds = numeric_bounds(option);
                has_scale |= is_scale(option, bounds);
                cost += option_cost(option, value, bounds);
            }
        }
        if has_scale {
            ranked.push((name.to_owned(), cost));
        }
    }
    ranked.sort_by(|(a_name, a_cost), (b_name, b_cost)| {
        a_cost.total_cmp(b_cost).then_with(|| a_name.cmp(b_name))
    });
    ranked
}

fn number(value: &str) -> Option<f64> {
    let value = value.trim();
    let parsed: f64 = value
        .strip_suffix(['f', 'F'])
        .unwrap_or(value)
        .parse()
        .ok()?;
    parsed.is_finite().then_some(parsed)
}

fn numeric_bounds(option: &PackOption) -> Option<(f64, f64)> {
    let [first, second, rest @ ..] = option.values.as_slice() else {
        return None;
    };
    let first = number(first)?;
    let second = number(second)?;
    rest.iter()
        .try_fold((first.min(second), first.max(second)), |(lo, hi), value| {
            let value = number(value)?;
            Some((lo.min(value), hi.max(value)))
        })
}

fn is_scale(option: &PackOption, bounds: Option<(f64, f64)>) -> bool {
    option.switch
        || bounds.is_some()
        || option
            .values
            .iter()
            .filter(|value| {
                let label: String = value
                    .chars()
                    .filter(char::is_ascii_alphabetic)
                    .map(|letter| letter.to_ascii_lowercase())
                    .collect();
                // Quality labels illustrated in Iris Docs.
                matches!(
                    label.as_str(),
                    "potato" | "low" | "medium" | "high" | "ultra"
                )
            })
            .take(2)
            .count()
            == 2
}

fn option_cost(option: &PackOption, value: &str, bounds: Option<(f64, f64)>) -> f64 {
    if option.switch {
        let enabled = |text: &str| i32::from(text.trim() == "true");
        return f64::from(enabled(value) - enabled(&option.default));
    }
    if let Some((lo, hi)) = bounds {
        return match (number(value), number(&option.default)) {
            (Some(value), Some(default)) if hi > lo => {
                let width = hi - lo;
                if width.is_finite() {
                    (value - default) / width
                } else {
                    (value / 2.0 - default / 2.0) / (hi / 2.0 - lo / 2.0)
                }
            }
            _ => 0.0,
        };
    }

    let position = |text: &str| option.values.iter().position(|item| item == text);
    match (position(value), position(&option.default)) {
        (Some(value), Some(default)) if option.values.len() >= 2 => {
            (value as f64 - default as f64) / (option.values.len() - 1) as f64
        }
        _ => 0.0,
    }
}

fn cap<'a>(option: &'a PackOption, current: &str, limit: f64) -> Option<&'a str> {
    if number(current)? <= limit {
        return None;
    }
    option
        .values
        .iter()
        .filter_map(|text| {
            let value = number(text)?;
            (value <= limit).then_some((value, text.trim()))
        })
        .max_by(|(a, _), (b, _)| a.total_cmp(b))
        .map(|(_, text)| text)
}

pub fn auto_values(
    properties: &Properties,
    options: &BTreeMap<String, PackOption>,
    auto: AutoProfile,
    chosen: &BTreeMap<String, String>,
) -> (BTreeMap<String, String>, Option<String>) {
    let candidates = profiles_by_cost(properties, options);
    let rank = if candidates.len() <= 2 { 0 } else { auto.rank };
    let (mut values, selected_name) = match candidates.into_iter().nth(rank) {
        Some((name, _)) => {
            let defaults = profile_values(properties, &name).unwrap_or_default();
            (defaults, Some(name))
        }
        None => (BTreeMap::new(), None),
    };

    for (key, limit) in [
        ("shadowMapResolution", auto.shadow_resolution),
        ("shadowDistance", auto.shadow_distance),
    ] {
        if chosen.contains_key(key) {
            continue;
        }
        if let Some(option) = options.get(key) {
            let current = values.get(key).unwrap_or(&option.default);
            if let Some(capped) = cap(option, current, limit) {
                values.insert(key.to_owned(), capped.to_owned());
            }
        }
    }
    values.extend(chosen.clone());
    (values, selected_name)
}

#[cfg(test)]
#[path = "auto_profile_tests.rs"]
mod tests;

use crate::gamepad::{Button, PadState};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum InputMode {
    #[default]
    Auto,
    Touch,
    KeyboardMouse,
    Controller,
}

impl InputMode {
    pub const ALL: [Self; 4] = [
        Self::Auto,
        Self::Touch,
        Self::KeyboardMouse,
        Self::Controller,
    ];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Auto => "Automatic",
            Self::Touch => "Touch & Android keyboard",
            Self::KeyboardMouse => "Keyboard & mouse",
            Self::Controller => "Controller",
        }
    }
}

pub struct Selection {
    policy: SelectionPolicy,
}

enum SelectionPolicy {
    Automatic { last_used: InputMode },
    Fixed(InputMode),
}

impl Default for Selection {
    fn default() -> Self {
        Self {
            policy: SelectionPolicy::Automatic {
                last_used: InputMode::Touch,
            },
        }
    }
}

impl Selection {
    pub fn mode(&self) -> InputMode {
        match self.policy {
            SelectionPolicy::Automatic { .. } => InputMode::Auto,
            SelectionPolicy::Fixed(selected) => selected,
        }
    }

    pub fn active(&self) -> InputMode {
        match self.policy {
            SelectionPolicy::Automatic { last_used } => last_used,
            SelectionPolicy::Fixed(selected) => selected,
        }
    }

    pub fn configure(&mut self, mode: InputMode) -> bool {
        *self = match mode {
            selected if selected == self.mode() => return false,
            InputMode::Auto => Self::default(),
            selected => Self {
                policy: SelectionPolicy::Fixed(selected),
            },
        };
        true
    }

    pub fn note(&mut self, kind: InputMode) -> bool {
        match (&mut self.policy, kind) {
            (_, InputMode::Auto) => false,
            (SelectionPolicy::Automatic { last_used }, device) => {
                *last_used = device;
                true
            }
            (SelectionPolicy::Fixed(selected), device) => *selected == device,
        }
    }
}

#[cfg(test)]
mod selection_tests {
    use super::*;
    use InputMode::{Auto, Controller, KeyboardMouse, Touch};

    #[test]
    fn configuring_same_mode_preserves_active_device() {
        let mut selection = Selection::default();
        assert_eq!((selection.mode(), selection.active()), (Auto, Touch));

        assert!(selection.note(Controller));
        assert!(!selection.configure(Auto));
        assert!(!selection.note(Auto));
        assert_eq!(selection.active(), Controller);

        assert!(selection.configure(Controller));
        assert_eq!(
            (selection.mode(), selection.active()),
            (Controller, Controller)
        );
        assert!(selection.note(Controller));
        assert!(!selection.note(KeyboardMouse));
        assert!(!selection.configure(Controller));
        assert_eq!(selection.active(), Controller);

        assert!(selection.configure(Auto));
        assert_eq!((selection.mode(), selection.active()), (Auto, Touch));
    }
}

#[derive(Default)]
struct Device {
    keys: PadState,
    axes: [f32; 24],
    pending_buttons: PadState,
    pending_triggers: [f32; 2],
}

const TRIGGERS: [(Button, usize, usize); 2] = [
    (Button::LeftTrigger, 17, 23),
    (Button::RightTrigger, 18, 22),
];

impl Device {
    fn state(&self) -> PadState {
        let mut pad = self.keys;
        pad.left = [self.axes[0], -self.axes[1]];
        pad.right = [self.axes[11], -self.axes[14]];
        for (button, pointing) in [
            (Button::DPadLeft, self.axes[15] < -0.5),
            (Button::DPadRight, self.axes[15] > 0.5),
            (Button::DPadUp, self.axes[16] < -0.5),
            (Button::DPadDown, self.axes[16] > 0.5),
        ] {
            pad.set(button, pointing || pad.held(button));
        }
        pad.triggers = TRIGGERS.map(|(button, primary, alias)| {
            if pad.held(button) {
                1.0
            } else {
                self.axes[primary].max(self.axes[alias])
            }
        });
        pad
    }

    fn poll(&mut self) -> PadState {
        let mut pad = self.state();
        pad.buttons |= std::mem::take(&mut self.pending_buttons).buttons;
        for (live, pending) in pad
            .triggers
            .iter_mut()
            .zip(std::mem::take(&mut self.pending_triggers))
        {
            *live = live.max(pending);
        }
        pad
    }
}

#[derive(Default)]
pub struct Devices {
    devices: HashMap<i32, Device>,
    active: Option<i32>,
}

impl Devices {
    pub fn axis(&mut self, id: i32, axis: u32, value: f64) -> bool {
        let trigger = match axis {
            17 | 23 => Some(0),
            18 | 22 => Some(1),
            0 | 1 | 11 | 14 | 15 | 16 => None,
            _ => return false,
        };
        let lower = if trigger.is_some() { 0.0 } else { -1.0 };
        let value = if value.is_finite() {
            value.clamp(lower, 1.0) as f32
        } else {
            0.0
        };
        let device = self.devices.entry(id).or_default();
        let previous = std::mem::replace(&mut device.axes[axis as usize], value);
        if let Some(index) = trigger
            && previous < 0.5
            && value >= 0.5
        {
            device.pending_triggers[index] = value;
        }
        let activity = value.abs() > 0.25 && (value - previous).abs() > 0.01;
        if activity {
            self.active = Some(id);
        }
        activity
    }

    pub fn key(&mut self, id: i32, code: u32, down: bool) -> bool {
        use Button::*;
        let button = match code {
            96 => South,
            4 | 97 => East,
            99 => West,
            100 => North,
            102 => LeftBumper,
            103 => RightBumper,
            104 => LeftTrigger,
            105 => RightTrigger,
            106 => LeftStick,
            107 => RightStick,
            108 => Start,
            109 => Select,
            19 => DPadUp,
            20 => DPadDown,
            21 => DPadLeft,
            22 => DPadRight,
            _ => return false,
        };
        let device = self.devices.entry(id).or_default();
        let activity = down && !device.keys.held(button);
        device.keys.set(button, down);
        if activity {
            device.pending_buttons.set(button, true);
            match button {
                LeftTrigger => device.pending_triggers[0] = 1.0,
                RightTrigger => device.pending_triggers[1] = 1.0,
                _ => {}
            }
            self.active = Some(id);
        }
        activity
    }

    pub fn retain(&mut self, ids: &[i32]) {
        self.devices.retain(|id, _| ids.contains(id));
        self.active = self.active.filter(|id| self.devices.contains_key(id));
    }

    pub fn clear(&mut self) {
        *self = Self::default();
    }

    pub fn active_id(&self) -> Option<i32> {
        self.active
    }

    pub fn state(&self) -> PadState {
        self.active
            .and_then(|id| self.devices.get(&id))
            .map_or_else(PadState::default, Device::state)
    }

    pub fn poll(&mut self) -> PadState {
        self.active
            .and_then(|id| self.devices.get_mut(&id))
            .map_or_else(PadState::default, Device::poll)
    }
}

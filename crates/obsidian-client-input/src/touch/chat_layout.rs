//! Bedrock chat's 23-unit header and 27-unit bottom stack. Geometry is shared
//! by painting and hit testing, including docked and floating Android IMEs.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Target {
    Back,
    Settings,
    Input,
    Send,
}

#[derive(Clone, Copy, Debug)]
pub struct Layout {
    pub scale: f32,
    pub header: [f32; 4],
    pub back: [f32; 4],
    pub settings: [f32; 4],
    pub input: [f32; 4],
    pub send: [f32; 4],
}

impl Layout {
    pub fn new(size: [f32; 2], safe: [f32; 4], ime_bottom: f32, ime_visible: bool) -> Self {
        let [width, height] = size.map(|v| v.max(1.0));
        let [left, top, right, bottom] = safe.map(|v| v.max(0.0));
        let usable_width = (width - left - right).max(1.0);
        let docked = ime_visible && ime_bottom > bottom;
        let available_height = (height - top - ime_bottom.max(bottom)).max(1.0);
        let scale = (height / 250.0)
            .min(usable_width / 180.0)
            .min(if docked {
                available_height / 50.0
            } else {
                height / 50.0
            })
            .max(0.01);
        let bar_h = 27.0 * scale;
        let header_h = 23.0 * scale;
        let y = if ime_visible && !docked {
            top + header_h
        } else {
            height - ime_bottom.max(bottom) - bar_h
        }
        .clamp(top + header_h, (height - bar_h).max(top + header_h));
        let send_w = 55.0 * scale;
        let field_x = left + bar_h;
        let send_x = width - right - send_w;
        Self {
            scale,
            header: [0.0, 0.0, width, top + header_h],
            back: [left, top, 76.0 * scale, header_h],
            settings: [left, y, bar_h, bar_h],
            input: [field_x, y, (send_x - field_x).max(1.0), bar_h],
            send: [send_x, y, send_w, bar_h],
        }
    }

    pub fn hit(self, p: [f32; 2]) -> Option<Target> {
        for (target, [x, y, w, h]) in [
            (Target::Back, self.back),
            (Target::Settings, self.settings),
            (Target::Input, self.input),
            (Target::Send, self.send),
        ] {
            if p[0] >= x && p[0] < x + w && p[1] >= y && p[1] < y + h {
                return Some(target);
            }
        }
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reference_proportions_form_a_contiguous_full_width_stack() {
        let l = Layout::new([1356.0, 610.0], [0.0; 4], 0.0, false);
        assert!((l.header[3] - 56.12).abs() < 0.01);
        assert!((l.settings[3] - 65.88).abs() < 0.01);
        for pair in [l.settings, l.input, l.send].windows(2) {
            assert!((pair[0][0] + pair[0][2] - pair[1][0]).abs() < 0.01);
        }
        assert!((l.send[0] + l.send[2] - 1356.0).abs() < 0.01);
        assert_eq!(l.hit([30.0, 580.0]), Some(Target::Settings));
        assert_eq!(l.hit([100.0, 580.0]), Some(Target::Input));
        assert_eq!(l.hit([1300.0, 580.0]), Some(Target::Send));
        assert_eq!(l.hit([500.0, 300.0]), None);
    }

    #[test]
    fn docked_ime_and_cutout_never_cover_the_editor() {
        for size in [[1280.0, 720.0], [2712.0, 1220.0], [1920.0, 1200.0]] {
            let l = Layout::new(size, [40.0, 0.0, 20.0, 12.0], size[1] * 0.5, true);
            assert!(l.settings[0] >= 40.0);
            assert!(l.send[0] + l.send[2] <= size[0] - 20.0 + 0.01);
            assert!(l.input[1] + l.input[3] <= size[1] * 0.5 + 0.01);
            assert!(l.input[1] >= l.header[3]);
            assert!(l.input[2] > 0.0);
        }
    }

    #[test]
    fn floating_keyboard_places_editor_below_header_without_guessing_its_height() {
        let l = Layout::new([1356.0, 610.0], [0.0; 4], 0.0, true);
        assert_eq!(l.settings[1], l.header[3]);
        assert_eq!(l.hit([20.0, 20.0]), Some(Target::Back));
    }
}

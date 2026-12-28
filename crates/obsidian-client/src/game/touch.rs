//! Touches feed the same actions and analog movement as keyboard/controllers.
use super::*;
use obsidian_client_input::touch::{self, Action, Binding};
use winit::event::TouchPhase;

impl Game<'_> {
    /// Bedrock texture sidecars express the source size and corner widths in
    /// logical UI units. Scale the whole nine-slice, never crop a larger PNG
    /// to an assumed smaller canvas.
    pub(super) fn draw_android_bedrock_background(
        &self,
        batch: &mut HudBatch,
        key: &str,
        rect: [f32; 4],
        source: [u32; 2],
        border: [u32; 4],
        scale: f32,
    ) {
        let key = format!("gui/bedrock/ui/{key}");
        // Plain panel: Obsidian's atlas has no Bedrock nine-slices (key, source and border unused).
        let _ = (&key, source, border);
        {
            let [x, y, w, h] = rect;
            let atlas = &self.gui.atlas;
            let face = if key.ends_with("edit_box_indent") {
                93
            } else {
                198
            };
            batch.fill(atlas, x, y, w, h, rgba(0, 0, 0, 255));
            batch.fill(
                atlas,
                x + scale,
                y + scale,
                (w - 2.0 * scale).max(0.0),
                (h - 2.0 * scale).max(0.0),
                rgba(face, face, face, 255),
            );
        }
    }

    pub(super) fn draw_android_bedrock_text(
        &self,
        batch: &mut HudBatch,
        text: &str,
        pos: [f32; 2],
        scale: f32,
        color: u32,
    ) {
        let start = batch.vertices.len();
        batch.text(&self.gui.atlas, text, pos[0], pos[1], color, false);
        batch.scale_since(start, pos[0], pos[1], scale, scale);
    }

    pub(super) fn draw_android_ui_asset(
        &self,
        batch: &mut HudBatch,
        name: &str,
        rect: [f32; 4],
        pressed: bool,
    ) {
        self.draw_android_ui_asset_alpha(batch, name, rect, pressed, 255);
    }

    pub(super) fn note_android_button_press(&mut self, name: &'static str) {
        self.android_ui_feedback = Some((name, Instant::now()));
    }

    pub(super) fn android_ui_button_click(&mut self, name: &'static str) {
        self.note_android_button_press(name);
        self.audio.play_button_click();
    }

    fn android_recent_button_press(&self, name: &str) -> bool {
        self.android_ui_feedback
            .is_some_and(|(last, at)| last == name && at.elapsed() <= Duration::from_millis(140))
    }

    fn draw_android_ui_asset_alpha(
        &self,
        batch: &mut HudBatch,
        name: &str,
        rect: [f32; 4],
        pressed: bool,
        alpha: u8,
    ) {
        let atlas = &self.gui.atlas;
        let [x, y, w, h] = rect;
        let pressed = pressed || self.android_recent_button_press(name);
        // These are complete Bedrock HUD tiles, including their original
        // black outline. Drawing another plate or cropping their centres
        // changes their identity and can clip the paper-doll icon.
        if let Some([sx, sy]) = match name {
            "perspective" => Some([236.0, 46.0]),
            "chat" => Some([200.0, 82.0]),
            "pause" => Some([200.0, 64.0]),
            _ => None,
        } {
            if let Some(mut r) = atlas.sprites.get("gui/bedrock/ui/gui").copied() {
                let du = (r.u1 - r.u0) / 256.0;
                let dv = (r.v1 - r.v0) / 256.0;
                r.u0 += sx * du;
                r.v0 += sy * dv;
                r.u1 = r.u0 + 18.0 * du;
                r.v1 = r.v0 + 18.0 * dv;
                let shade = if pressed { 180 } else { 255 };
                batch.rect_uv(x, y, w, h, r, rgba(shade, shade, shade, alpha));
                return;
            }
        }
        if name == "inventory" && atlas.sprites.contains_key("gui/bedrock/ui/hotbar_0") {
            batch.sprite_scaled(
                atlas,
                "gui/bedrock/ui/hotbar_0",
                x,
                y,
                w,
                h,
                rgba(255, 255, 255, alpha),
            );
            batch.sprite_scaled(
                atlas,
                "gui/bedrock/ui/elipses",
                x + w * 0.22,
                y + h * 0.35,
                w * 0.56,
                h * 0.3,
                rgba(255, 255, 255, alpha),
            );
            return;
        }
        if name == "close" {
            let frame = if pressed {
                "obsidian/android/action_frame_pressed"
            } else {
                "obsidian/android/action_frame"
            };
            if atlas.sprites.contains_key(frame) {
                batch.sprite_scaled(atlas, frame, x, y, w, h, u32::MAX);
                let icon = if pressed {
                    "gui/bedrock/ui/close_button_pressed"
                } else {
                    "gui/bedrock/ui/close_button_default"
                };
                if let Some(mut r) = atlas.sprites.get(icon).copied() {
                    let du = (r.u1 - r.u0) / 15.0;
                    let dv = (r.v1 - r.v0) / 15.0;
                    r.u0 += 5.0 * du;
                    r.v0 += 5.0 * dv;
                    r.u1 = r.u0 + 5.0 * du;
                    r.v1 = r.v0 + 5.0 * dv;
                    let stroke = w.min(h) / 22.0 * 0.35;
                    let ink = if pressed {
                        u32::MAX
                    } else {
                        rgba(0, 0, 0, 255)
                    };
                    for [dx, dy] in [
                        [0.0, 0.0],
                        [-stroke, 0.0],
                        [stroke, 0.0],
                        [0.0, -stroke],
                        [0.0, stroke],
                    ] {
                        batch.rect_uv(
                            x + w * 7.0 / 22.0 + dx,
                            y + h * 7.0 / 22.0 + dy,
                            w * 8.0 / 22.0,
                            h * 8.0 / 22.0,
                            r,
                            ink,
                        );
                    }
                }
                return;
            }
        }
        let unit = (h / 27.0).max(0.01);
        if name == "input" {
            // common.text_edit_box uses edit_box_indent (6x6, border 2),
            // not text_edit_base (8x8). These are different Bedrock controls.
            self.draw_android_bedrock_background(
                batch,
                "edit_box_indent",
                rect,
                [6, 6],
                [2; 4],
                unit,
            );
            return;
        }
        if matches!(name, "keyboard" | "send" | "settings" | "close") {
            let hovered = obsidian_client::screen_draw::inside(
                (self.cursor.0.floor() as i32, self.cursor.1.floor() as i32),
                x.floor() as i32,
                y.floor() as i32,
                w.ceil() as i32,
                h.ceil() as i32,
            );
            let background = if pressed {
                "button_borderless_lightpressed"
            } else if hovered {
                "button_borderless_lighthover"
            } else {
                "button_borderless_light"
            };
            self.draw_android_bedrock_background(batch, background, rect, [4, 4], [1; 4], unit);
            let keyboard_visible =
                self.screen == Screen::Chat && obsidian_client::android::window_insets_px()[5] != 0;
            let (key, iw, ih) = match name {
                "settings" => ("gear", 14.0, 14.0),
                "keyboard" if keyboard_visible => ("chat_down_arrow", 12.0, 8.0),
                "keyboard" => (
                    if pressed || hovered {
                        "chat_keyboard_hover"
                    } else {
                        "chat_keyboard"
                    },
                    9.0,
                    7.0,
                ),
                "send" => ("chat_send", 21.0, 18.0),
                _ => ("close_button_default", 15.0, 15.0),
            };
            let key = format!("gui/bedrock/ui/{key}");
            if atlas.sprites.contains_key(&key) {
                batch.sprite_scaled(
                    atlas,
                    &key,
                    x + (w - iw * unit) / 2.0,
                    y + (h - ih * unit) / 2.0,
                    iw * unit,
                    ih * unit,
                    u32::MAX,
                );
                return;
            }
        }
        // A missing personal Bedrock pack gets the game's gray button style;
        // the rejected blue bitmap set is neither embedded nor reused.
        let label = match name {
            "keyboard" => "T",
            "send" => ">",
            "close" => "X",
            "pause" => "III",
            "perspective" => "F5",
            _ => "...",
        };
        obsidian_client::ui::button(
            batch,
            atlas,
            x,
            y,
            w,
            h,
            &obsidian_client::text::Text::literal(label),
            true,
            pressed,
        );
    }

    #[cfg(target_os = "android")]
    pub(super) fn draw_android_hotbar(&self, batch: &mut HudBatch) -> Option<[f32; 4]> {
        let atlas = &self.gui.atlas;
        let bedrock = atlas.sprites.contains_key("gui/bedrock/ui/hotbar_0");
        let [x, y, slot, h] =
            touch::hotbar_rect(batch.width, batch.height, self.android_safe_area_hud(batch));
        if !bedrock {
            batch.sprite_scaled(atlas, "hud/hotbar", x, y, slot * 9.0, h, u32::MAX);
        }
        for n in 0..9 {
            let sx = x + n as f32 * slot;
            if bedrock {
                batch.sprite_scaled(atlas, "gui/bedrock/ui/hotbar_0", sx, y, slot, h, u32::MAX);
            }
            if n == self.selected as usize {
                batch.sprite_scaled(
                    atlas,
                    if bedrock {
                        "gui/bedrock/ui/selected_hotbar_slot"
                    } else {
                        "hud/hotbar_selection"
                    },
                    sx - 1.0,
                    y - 1.0,
                    slot + 2.0,
                    h + 2.0,
                    u32::MAX,
                );
            }
            if let Some(stack) = self.inventory[n].as_ref() {
                self.draw_item(batch, stack, sx + (slot - 16.0) / 2.0, y + (h - 16.0) / 2.0);
            }
        }
        self.draw_android_ui_asset(batch, "inventory", [x + 9.0 * slot, y, slot, h], false);
        Some([x, y, slot, h])
    }

    #[cfg(target_os = "android")]
    pub(super) fn android_safe_area_hud(&self, batch: &HudBatch) -> [f32; 4] {
        let [left, top, right, bottom, ..] = obsidian_client::android::window_insets_px();
        let scale = batch.scale.max(1.0);
        [left, top, right, bottom].map(|px| px as f32 / scale)
    }

    /// Place the chat editor above a docked IME. Some floating keyboards do
    /// not report an occlusion inset, so keep the editor at the safe top edge
    /// in that case rather than guessing a keyboard height.
    #[cfg(target_os = "android")]
    pub(super) fn android_chat_layout(&self, batch: &HudBatch) -> touch::chat_layout::Layout {
        let [left, top, right, bottom, ime_bottom, ime_visible] =
            obsidian_client::android::window_insets_px();
        let scale = batch.scale.max(1.0);
        touch::chat_layout::Layout::new(
            [batch.width, batch.height],
            [left, top, right, bottom].map(|v| v as f32 / scale),
            ime_bottom as f32 / scale,
            ime_visible != 0,
        )
    }

    pub(super) fn android_chat_bar_metrics(&self, batch: &HudBatch) -> (i32, i32, i32, i32, bool) {
        let layout = self.android_chat_layout(batch);
        let [left, y, _, h] = layout.settings;
        let right = batch.width - layout.send[0] - layout.send[2];
        (
            left as i32,
            right as i32,
            y as i32,
            h as i32,
            obsidian_client::android::window_insets_px()[5] != 0,
        )
    }

    /// Whether a touch at `(px, py)` (window pixels) lands on an open text field: the chat's input bar, a sign or a
    /// book page being edited. The creative search box asks for the keyboard itself (`creative_search_click`).
    #[cfg(target_os = "android")]
    fn tapped_android_text_field(&self, px: f32, py: f32) -> bool {
        let Some(r) = &self.renderer else {
            return false;
        };
        let batch = HudBatch::new([r.config.width, r.config.height]);
        let (x, y) = (px / batch.scale, py / batch.scale);
        match self.screen {
            Screen::Chat if self.title.is_none() => {
                let [fx, fy, fw, fh] = self.android_chat_layout(&batch).input;
                x >= fx && x < fx + fw && y >= fy && y < fy + fh
            }
            _ => {
                self.sign_edit.is_some()
                    || matches!(self.book, Some(super::books::BookScreen::Edit { .. }))
            }
        }
    }

    /// Request the Android keyboard again while the game still owns a text
    /// field. Android's Back button can hide the IME without changing that
    /// field's focus, so `sync_android_ime` alone will not issue another show.
    #[cfg(target_os = "android")]
    pub(super) fn request_android_keyboard(&mut self) {
        self.android_ime_allowed = Some(true);
        if let Some(window) = &self.window {
            window.set_ime_allowed(true);
        }
        obsidian_client::android::request_text_input();
    }

    /// Draw the shared blank plate. The built-in HUD controls do not use this:
    /// they keep their original Bedrock sprites. This plate is for added
    /// controls and the custom directional pad.
    fn draw_embedded_touch_plate(
        &self,
        batch: &mut HudBatch,
        rect: [f32; 4],
        pressed: bool,
        alpha: u8,
    ) -> bool {
        let atlas = &self.gui.atlas;
        let plate = "obsidian/android/touch/button";
        if !atlas.sprites.contains_key(plate) {
            return false;
        }
        let [x, y, w, h] = rect;
        let plate_shade = if pressed { 205 } else { 255 };
        batch.sprite_scaled(
            atlas,
            plate,
            x,
            y,
            w,
            h,
            rgba(plate_shade, plate_shade, plate_shade, alpha),
        );
        true
    }

    /// Draw a supplied directional glyph centered on the shared plate.
    fn draw_embedded_touch_button(
        &self,
        batch: &mut HudBatch,
        glyph: &str,
        rect: [f32; 4],
        pressed: bool,
        alpha: u8,
    ) -> bool {
        let atlas = &self.gui.atlas;
        let glyph_name = format!("obsidian/android/touch/glyph/{glyph}");
        let [x, y, w, h] = rect;
        if !atlas.sprites.contains_key(&glyph_name)
            || !self.draw_embedded_touch_plate(batch, rect, pressed, alpha)
        {
            return false;
        }
        batch.sprite_scaled(
            atlas,
            &glyph_name,
            x,
            y,
            w,
            h,
            if pressed {
                rgba(255, 255, 255, alpha)
            } else {
                rgba(0, 0, 0, alpha)
            },
        );
        true
    }

    #[cfg(target_os = "android")]
    pub(super) fn hide_android_keyboard(&mut self) {
        if let Some(window) = &self.window {
            window.set_ime_allowed(false);
        }
        obsidian_client::android::hide_soft_input();
        self.android_ime_allowed = Some(false);
    }

    #[cfg(target_os = "android")]
    fn android_container_geometry(&self, batch: &HudBatch) -> ([f32; 4], [f32; 4]) {
        let (mut x, y) = self.inventory_origin(batch);
        let mut w = if self.screen == Screen::Creative {
            Creative::WIDTH
        } else {
            176.0
        };
        let h = if self.screen == Screen::Creative {
            Creative::HEIGHT
        } else {
            self.screen_height()
        };
        if self
            .station
            .as_ref()
            .is_some_and(|s| s.kind == super::stations::Kind::Merchant)
        {
            x -= 50.0;
            w = 276.0;
        }
        let top_extra = if self.screen == Screen::Creative {
            28.0
        } else {
            0.0
        };
        // Keep the original tabs and content intact. A compact side rail holds
        // the Android actions without adding another empty row above them.
        let top = (y - top_extra).max(0.0);
        ([x, y, w, h], [x + w + 2.0, top, 22.0, 44.0])
    }

    fn android_inventory_close_button_bounds(&self, batch: &HudBatch) -> [i32; 4] {
        let (_, [x, y, _, _]) = self.android_container_geometry(batch);
        [x.round() as i32, y.round() as i32, 22, 22]
    }

    #[cfg(target_os = "android")]
    fn android_inventory_shift_button_bounds(&self, batch: &HudBatch) -> [i32; 4] {
        let (_, [x, y, _, _]) = self.android_container_geometry(batch);
        [x.round() as i32, (y + 24.0).round() as i32, 22, 22]
    }

    #[cfg(target_os = "android")]
    pub(super) fn android_inventory_shift_button_hit(&self) -> bool {
        if !matches!(self.screen, Screen::Inventory | Screen::Creative)
            // obsidian:hook controles-perfiles
            || self.perfiles_inventario_activo() // obsidian:hook controles-perfiles
            || self.title.is_some()
            || self.sign_edit.is_some()
            || self.book.is_some()
        {
            return false;
        }
        let Some(renderer) = &self.renderer else {
            return false;
        };
        let batch = HudBatch::new([renderer.config.width, renderer.config.height]);
        let [x, y, w, h] = self.android_inventory_shift_button_bounds(&batch);
        obsidian_client::screen_draw::inside(
            (self.cursor.0.floor() as i32, self.cursor.1.floor() as i32),
            x,
            y,
            w,
            h,
        )
    }

    #[cfg(target_os = "android")]
    pub(super) fn draw_android_inventory_shift_button(&self, batch: &mut HudBatch) {
        if !matches!(self.screen, Screen::Inventory | Screen::Creative)
            || self.perfiles_inventario_activo() // obsidian:hook controles-perfiles
            || self.title.is_some()
            || self.sign_edit.is_some()
            || self.book.is_some()
        {
            return;
        }
        let [x, y, w, h] = self.android_inventory_shift_button_bounds(batch);
        let pressed = self.obs.inventory_shift || self.android_recent_button_press("shift");
        let frame = if pressed {
            "obsidian/android/action_frame_pressed"
        } else {
            "obsidian/android/action_frame"
        };
        let glyph = if pressed {
            "obsidian/android/jump_glyph_pressed"
        } else {
            "obsidian/android/jump_glyph"
        };
        batch.sprite_scaled(
            &self.gui.atlas,
            frame,
            x as f32,
            y as f32,
            w as f32,
            h as f32,
            u32::MAX,
        );
        if self.gui.atlas.sprites.contains_key(glyph) {
            batch.sprite_scaled(
                &self.gui.atlas,
                glyph,
                x as f32,
                y as f32,
                w as f32,
                h as f32,
                u32::MAX,
            );
        } else {
            let label = "↑";
            let scale = w as f32 / 22.0;
            let tw = HudBatch::text_width(&self.gui.atlas, label) * scale;
            self.draw_android_bedrock_text(
                batch,
                label,
                [
                    (x as f32 + w as f32 / 2.0 - tw / 2.0),
                    y as f32 + h as f32 * 0.32,
                ],
                scale,
                rgba(0, 0, 0, 255),
            );
        }
    }

    #[cfg(target_os = "android")]
    pub(super) fn draw_android_inventory_hold_progress(&self, batch: &mut HudBatch) {
        if !self.menu_right_click_allowed() {
            return;
        }
        let Some((position, progress)) = self.touch_pointer.held_right_click_progress() else {
            return;
        };
        let scale = batch.scale.max(0.01);
        let width = 34.0;
        let height = 3.0;
        let x = (position[0] as f32 / scale - width / 2.0).clamp(1.0, batch.width - width - 1.0);
        let under = position[1] as f32 / scale + 10.0;
        let y = if under + height <= batch.height - 1.0 {
            under
        } else {
            (position[1] as f32 / scale - height - 2.0).max(1.0)
        };
        let atlas = &self.gui.atlas;
        batch.fill(atlas, x, y, width, height, rgba(0, 0, 0, 210));
        batch.fill(
            atlas,
            x,
            y,
            width * progress.clamp(0.0, 1.0),
            height,
            rgba(70, 205, 65, 255),
        );
    }

    pub(super) fn reset_android_inventory_shift(&mut self) {
        #[cfg(target_os = "android")]
        {
            self.obs.inventory_shift = false;
        }
    }

    #[cfg(target_os = "android")]
    pub(super) fn android_inventory_close_button_hit(&self) -> bool {
        if !matches!(self.screen, Screen::Inventory | Screen::Creative)
            || self.perfiles_inventario_activo() // obsidian:hook controles-perfiles
            || self.title.is_some()
            || self.sign_edit.is_some()
            || self.book.is_some()
        {
            return false;
        }
        let Some(renderer) = &self.renderer else {
            return false;
        };
        let batch = HudBatch::new([renderer.config.width, renderer.config.height]);
        let [x, y, w, h] = self.android_inventory_close_button_bounds(&batch);
        obsidian_client::screen_draw::inside(
            (self.cursor.0.floor() as i32, self.cursor.1.floor() as i32),
            x,
            y,
            w,
            h,
        )
    }

    #[cfg(target_os = "android")]
    pub(super) fn draw_android_inventory_close_button(&self, batch: &mut HudBatch) {
        if !matches!(self.screen, Screen::Inventory | Screen::Creative)
            || self.perfiles_inventario_activo() // obsidian:hook controles-perfiles
            || self.title.is_some()
            || self.sign_edit.is_some()
            || self.book.is_some()
        {
            return;
        }
        let [x, y, w, h] = self.android_inventory_close_button_bounds(batch);
        let pressed = self.android_recent_button_press("close");
        let frame = if pressed {
            "obsidian/android/action_frame_pressed"
        } else {
            "obsidian/android/action_frame"
        };
        let glyph = if pressed {
            "obsidian/android/user/close_pressed"
        } else {
            "obsidian/android/user/close"
        };
        batch.sprite_scaled(
            &self.gui.atlas,
            frame,
            x as f32,
            y as f32,
            w as f32,
            h as f32,
            u32::MAX,
        );
        batch.sprite_scaled(
            &self.gui.atlas,
            glyph,
            x as f32 + w as f32 * 5.0 / 22.0,
            y as f32 + h as f32 * 5.0 / 22.0,
            w as f32 * 12.0 / 22.0,
            h as f32 * 12.0 / 22.0,
            u32::MAX,
        );
    }

    #[cfg(target_os = "android")]
    pub(super) fn close_android_inventory(&mut self) {
        match self.screen {
            Screen::Inventory => self.close_container(),
            Screen::Creative => {
                if let Some(c) = self.carried.take() {
                    let _ = self.give(c);
                }
                self.reset_android_inventory_shift();
            }
            _ => return,
        }
        self.screen = Screen::Playing;
        self.capture(true);
    }

    /// Keep Android's IME in sync with actual text fields in the game. Winit's
    /// Android backend maps this to the NativeActivity soft-input API.
    pub(super) fn sync_android_ime(&mut self) {
        // Obsidian's own "a text field takes keys" (the controller keyboard's), plus the title's.
        let allowed = self.pad_typing()
            || (self.player.is_none()
                && self
                    .title
                    .as_mut()
                    .is_some_and(|title| title.has_caret_field()));
        if self.android_ime_allowed == Some(allowed) {
            return;
        }
        self.android_ime_allowed = Some(allowed);
        if let Some(window) = &self.window {
            window.set_ime_allowed(allowed);
        }
        if allowed {
            obsidian_client::android::request_text_input();
        } else {
            obsidian_client::android::hide_soft_input();
        }
    }

    pub(super) fn touch_playing(&self) -> bool {
        self.screen == Screen::Playing
            && self.title.is_none()
            && self.player.is_some()
            && self.pending_save.is_none()
            && self.server_packs.prompt.is_none()
            && !self.dialog_open()
            && self.link_prompt.is_none()
            // A book or sign open over the world takes taps like any screen: its Done button
            // was out of reach while they went to the joystick and buttons.
            && self.book.is_none()
            && self.sign_edit.is_none()
    }
    /// Whether a game screen is being drawn. The active-play HUD and the
    /// touch editor intentionally do not use the adjustable screen margin.
    pub(super) fn screen_ui_safe_area_active(&self) -> bool {
        self.title.is_some()
            || self.screen != Screen::Playing
            || self.dialog_open()
            || self.server_packs.prompt.is_some()
            || self.link_prompt.is_some()
            || self.book.is_some()
            || self.sign_edit.is_some()
    }
    pub(super) fn apply_screen_ui_safe_area(&self, batch: &mut HudBatch, start: usize) {
        let _ = (batch, start);
    }
    /// Convert a touched point back to the original screen coordinates used
    /// by hit tests after the screen UI has been fitted into its safe area.
    pub(super) fn screen_ui_cursor(&self, batch: &HudBatch, point: (f32, f32)) -> (f32, f32) {
        if !self.screen_ui_safe_area_active() {
            return point;
        }
        // obsidian:hook menu-semantico
        self.zona_segura_punto(batch, point)
    }
    /// Menu right-click is useful for in-world screens and the Options page.
    /// It is intentionally unavailable on title, world-selection and server
    /// browser screens, where a long press must remain an ordinary click.
    pub(super) fn menu_right_click_allowed(&self) -> bool {
        self.title.is_none()
            && self.player.is_some()
            && matches!(self.screen, Screen::Inventory | Screen::Creative)
    }
    pub(super) fn touch_action(&mut self, action: Action) -> Result<()> {
        match action {
            // obsidian:hook camara-carrera - the shoulder button (F6) swaps the shoulder in Button mode
            Action::Button(Binding::Key(KeyCode::F6), down) if self.obs_shoulder_button_shown() => {
                if down {
                    self.obs_swap_shoulder();
                }
            }
            Action::Button(Binding::Key(key), down) => {
                // The physical keyboard handles F-keys and their combinations
                // before normal key mappings. Route touch buttons through the
                // same handler so F3 (and other debug bindings) do real work.
                let debug_action = match down {
                    true => obsidian_client::debug_keys::KeyAction::Press,
                    false => obsidian_client::debug_keys::KeyAction::Release,
                };
                if self.debug_key(key, debug_action) {
                    return Ok(());
                }
                #[cfg(target_os = "android")]
                if down {
                    let name = match key {
                        KeyCode::Escape => Some("pause"),
                        KeyCode::F5 => Some("perspective"),
                        KeyCode::KeyT => Some("chat"),
                        KeyCode::KeyE => Some("inventory"),
                        KeyCode::Space => Some("JUMP"),
                        KeyCode::ShiftLeft => Some("DUCK"),
                        KeyCode::ControlLeft => Some("RUN"),
                        _ => None,
                    };
                    if let Some(name) = name {
                        if matches!(name, "pause" | "perspective" | "chat" | "inventory") {
                            // obsidian:hook controles-perfiles - the profile engine decides which controls sound
                            self.note_android_button_press(name);
                        } else {
                            self.note_android_button_press(name);
                        }
                    }
                }
                self.mapped_key(
                    key,
                    down,
                    false,
                    key,
                    obsidian_client_input::held::Source::Keyboard,
                )?;
            }
            Action::Button(Binding::Mouse(button), down) => {
                #[cfg(target_os = "android")]
                if down {
                    self.note_android_button_press(match button {
                        winit::event::MouseButton::Left => "HIT",
                        winit::event::MouseButton::Right => "USE",
                        _ => "touch_action",
                    });
                }
                self.play_mouse(button, down)?
            }
            Action::Tap(point) => {
                self.touch.aim = Some(point);
                let button = if self.pick_entity_hit().is_some() {
                    winit::event::MouseButton::Left
                } else {
                    winit::event::MouseButton::Right
                };
                let result = self
                    .play_mouse(button, true)
                    .and_then(|()| self.play_mouse(button, false));
                self.touch.aim = None;
                result?;
            }
            Action::Look([x, y]) => {
                let zoom = self.zoom_turn_scale();
                let x = if self.settings.invert_x { -x } else { x };
                let y = if self.settings.invert_y { -y } else { y };
                // Touch look has its own per-axis controls. The vanilla
                // `settings.sensitivity` curve belongs to MouseLook and must
                // not affect a finger drag on devices without a mouse.
                // obsidian:hook entrada-tactil - general x per-axis sensitivities from the settings.
                let tc = obsidian_client::touch_camera::current();
                let sensitivity_x = f64::from(self.touch.layout.camera_sensitivity_x)
                    * f64::from(tc.sens * tc.sens_x);
                let sensitivity_y = f64::from(self.touch.layout.camera_sensitivity_y)
                    * f64::from(tc.sens * tc.sens_y);
                self.turn_player(
                    f64::from(x) * 3.0 * sensitivity_x * zoom,
                    f64::from(y) * 3.0 * sensitivity_y * zoom,
                );
            }
            // The free camera's glide: not in this phase.
            Action::LookReleased | Action::LookGrabbed => {}
        }
        Ok(())
    }
    pub(super) fn clear_touch(&mut self) {
        // obsidian:hook controles-perfiles
        self.perfiles_soltar(); // obsidian:hook controles-perfiles
        for action in self.touch.clear() {
            if let Err(error) = self.touch_action(action) {
                log::warn!("Obsidian: touch release: {error}");
            }
        }
        self.touch_pointer.clear();
    }
    pub(super) fn touch_event(
        &mut self,
        event_loop: &ActiveEventLoop,
        id: WindowId,
        finger: winit::event::Touch,
    ) -> Result<()> {
        // obsidian:hook entrada-fluida
        crate::obsidian_latency::touched(); // obsidian:hook entrada-fluida
        // obsidian:hook entrada-tactil
        self.sync_touch_camera(); // obsidian:hook entrada-tactil
        self.last_input = Instant::now();
        // HUD, menu widgets and touch controls are laid out in physical-window
        // coordinates. Keep input in that same space; remapping to the virtual
        // world viewport makes buttons drift whenever letterboxing is active.
        let finger = finger;
        // ACTION_CANCEL is not a successful mouse release: synthesizing an
        // outside release here could throw the item held by the cursor.
        if finger.phase == TouchPhase::Cancelled
            && matches!(self.screen, Screen::Inventory | Screen::Creative)
        {
            self.reset_inventory_clicks();
            self.inv_drag = None;
            self.last_inv_click = None;
            self.tweak_release();
            self.touch_pointer.clear();
            return Ok(());
        }
        if !self.touch_playing() {
            // obsidian:hook controles-perfiles - the inventory's profile controls (modes, wheels, close) take their fingers.
            if self.perfiles_inventario(finger)? {
                return Ok(());
            }
            // obsidian:hook chat-teclado - the chat's history buttons above the keyboard.
            if self.obsidian_chat_toque(finger)? {
                return Ok(());
            }
            // obsidian:hook chat-teclado - the keyboard was closed (Back, its own button) while a text field is still open:
            // tapping THAT field brings it back. `sync_android_ime` only acts when the field changes, so it never would.
            #[cfg(target_os = "android")]
            if finger.phase == TouchPhase::Started
                && obsidian_client::android::window_insets_px()[5] == 0
                && self
                    .tapped_android_text_field(finger.location.x as f32, finger.location.y as f32)
            {
                // obsidian:hook chat-teclado
                self.request_android_keyboard();
            }
            for action in self.touch.clear() {
                self.touch_action(action)?;
            }
            if let Some(r) = &self.renderer {
                // Menus use direct contextual taps. The old on-screen virtual
                // mouse toggle/LMB/RMB strip is intentionally not part of the
                // HUD or options UI.
                self.touch_pointer.set_virtual_mouse(false);
                let right_click_target = self.menu_right_click_allowed()
                    && self.renderer.as_ref().is_some_and(|renderer| {
                        let batch = HudBatch::new([renderer.config.width, renderer.config.height]);
                        self.slot_at(
                            &batch,
                            finger.location.x as f32 / batch.scale,
                            finger.location.y as f32 / batch.scale,
                        )
                        .is_some()
                    });
                self.touch_pointer
                    .set_right_click_enabled(right_click_target);
                self.touch_pointer.sensitivity = self.touch.layout.virtual_mouse_sensitivity;
                self.touch_pointer
                    .set_viewport(r.config.width as f64, r.config.height as f64);
            }
            let drag_threshold = self.renderer.as_ref().map_or(14.0, |r| {
                f64::from(HudBatch::new([r.config.width, r.config.height]).scale * 7.0)
            });
            let events = self.touch_pointer.events(finger, drag_threshold);
            let discrete_scroll = matches!(self.screen, Screen::Inventory | Screen::Creative)
                || (self.title.is_some() && self.screen == Screen::Playing);
            let touch_scroll = if discrete_scroll {
                self.touch_pointer.take_touch_scroll_steps()
            } else {
                self.touch_pointer.take_touch_scroll()
            };
            // Scroll-only moves emit no CursorMoved event. Keep their hit-test
            // coordinates in the same GUI/safe-area space as ordinary taps.
            if let Some(renderer) = &self.renderer {
                let batch = HudBatch::new([renderer.config.width, renderer.config.height]);
                let point = (
                    finger.location.x as f32 / batch.scale,
                    finger.location.y as f32 / batch.scale,
                );
                self.cursor = self.screen_ui_cursor(&batch, point);
            }
            for event in events {
                // obsidian:hook controles-perfiles
                let event = self.perfiles_modo_evento(event); // obsidian:hook controles-perfiles
                self.window_event(event_loop, id, event);
            }
            if touch_scroll != 0.0 {
                self.touch_ui_scroll(touch_scroll);
            }
            return Ok(());
        }
        self.touch_pointer.clear();
        // obsidian:hook controles-perfiles - the profile controls take their fingers while playing; every other finger
        // looks around and taps the world with the game's own touch camera (`touch::Controls`, camera only).
        self.perfiles_toque(finger)?;
        if !self.touch_playing() {
            self.clear_touch();
        }
        Ok(())
    }
    /// Route a finger drag directly to the active screen's scroll behavior.
    /// Touch scroll never becomes a mouse-wheel event, so mouse settings cannot
    /// change touch speed or turn smooth drags into discrete wheel ticks.
    fn touch_ui_scroll(&mut self, amount: f32) {
        if self.dialog_open() {
            self.dialog_scroll(amount);
            return;
        }
        if let Some(title) = &mut self.title
            && self.screen == Screen::Playing
        {
            let size = self
                .window
                .as_ref()
                .map(|w| w.inner_size())
                .unwrap_or_default();
            let batch = HudBatch::new([size.width, size.height]);
            title.scroll_worlds(amount, self.cursor, (batch.width, batch.height));
            return;
        }
        match self.screen {
            Screen::Chat => self.chat_scroll(amount),
            Screen::Options => {
                let _ = self.options_scroll(amount);
            }
            Screen::Creative => self
                .creative_screen
                .wheel(f64::from(amount), &self.pack.names),
            Screen::Inventory => {
                if !self.bundle_scroll(0.0, f64::from(amount))
                    && !self.tweak_scroll(amount, self.inventory_target().0)
                {
                    self.station_scroll(amount);
                }
            }
            Screen::Stats => self.stats_scroll(amount),
            Screen::WorldOptions => self.world_options_scroll(amount),
            Screen::ServerLinks => self.server_links_scroll(amount),
            Screen::Advancements => self.advancements_scroll(0.0, amount),
            _ => {}
        }
    }
    pub(super) fn draw_touch(&self, batch: &mut HudBatch) {
        // obsidian:hook entrada-fisica
        if !self.touch_playing() || (!self.obs_tactil_visible() && self.obs.rueda.is_none()) {
            return;
        }
        // obsidian:hook controles-perfiles - the profile controls are the only touch HUD (the classic buttons are gone).
        self.draw_perfiles(batch);
        let atlas = &self.gui.atlas;
        if let Some((point, progress)) = self.touch.interaction_feedback() {
            let radius = touch::unit(batch.height) * 0.32;
            for i in 0..48 {
                let a = i as f32 / 48.0 * std::f32::consts::TAU;
                let b = (i + 1) as f32 / 48.0 * std::f32::consts::TAU;
                let outer = radius;
                let inner = radius - 1.5;
                let corners = [
                    [point[0] + a.cos() * outer, point[1] + a.sin() * outer],
                    [point[0] + b.cos() * outer, point[1] + b.sin() * outer],
                    [point[0] + b.cos() * inner, point[1] + b.sin() * inner],
                    [point[0] + a.cos() * inner, point[1] + a.sin() * inner],
                ];
                batch.fill_quad(
                    atlas,
                    corners,
                    rgba(
                        255,
                        255,
                        255,
                        if i as f32 / 48.0 <= progress {
                            255
                        } else {
                            120
                        },
                    ),
                );
            }
        }
    }
}

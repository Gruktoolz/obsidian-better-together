//! Obsidian's chat with the on-screen keyboard (docs: obsidian/modulos/chat-teclado.md). The phone's keyboard can cover more than
//! half of a landscape screen, and vanilla's chat sits at the bottom edge, under it. While the keyboard is up the whole chat (its
//! messages and its input line) is drawn in the part of the screen above it, with two buttons for the sent-messages history
//! (up and down arrows, the keys a keyboard would press). Pasting is the keyboard's own.
use super::*;

/// A history button: its size in GUI units and the gap between them.
const LADO: f32 = 18.0;
const HUECO: f32 = 3.0;

impl Game<'_> {
    /// How many GUI units the keyboard covers from the bottom while the chat is open (0: no keyboard, or not on a phone).
    pub(super) fn obsidian_chat_shift(&self, batch: &HudBatch) -> f32 {
        #[cfg(target_os = "android")]
        if self.screen == Screen::Chat {
            let insets = obsidian_client::android::window_insets_px();
            if insets[5] != 0 {
                return insets[4] as f32 / batch.scale.max(1.0);
            }
        }
        let _ = batch;
        0.0
    }

    /// The up and down buttons, just above the input line, at the right edge: `[x, y, w, h]` in GUI units of the shifted screen.
    fn obsidian_chat_botones(ancho: f32, alto: f32) -> [[f32; 4]; 2] {
        let y = alto - 12.0 - LADO - 3.0;
        let x1 = ancho - 4.0 - LADO;
        [[x1 - LADO - HUECO, y, LADO, LADO], [x1, y, LADO, LADO]]
    }

    /// Draws `f` (the chat) above the keyboard, and the history buttons over it.
    pub(super) fn obsidian_chat_arriba(&mut self, batch: &mut HudBatch, dibujar_botones: bool, f: impl FnOnce(&mut Self, &mut HudBatch)) {
        let shift = self.obsidian_chat_shift(batch);
        if shift <= 0.0 {
            f(self, batch);
            return;
        }
        batch.height -= shift;
        f(self, batch);
        if dibujar_botones {
            let atlas = &self.gui.atlas;
            for (rect, texto) in Self::obsidian_chat_botones(batch.width, batch.height).iter().zip(["▲", "▼"]) {
                batch.fill(atlas, rect[0], rect[1], rect[2], rect[3], rgba(0, 0, 0, 170));
                let w = HudBatch::text_width(atlas, texto);
                batch.text(atlas, texto, rect[0] + (rect[2] - w) / 2.0, rect[1] + (rect[3] - 8.0) / 2.0, u32::MAX, true);
            }
        }
        batch.height += shift;
    }

    /// A touch on a history button: Up or Down, as a keyboard sends them to the chat. True when the touch was theirs.
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    pub(super) fn obsidian_chat_toque(&mut self, finger: winit::event::Touch) -> Result<bool> {
        let Some(r) = &self.renderer else { return Ok(false) };
        let batch = HudBatch::new([r.config.width, r.config.height]);
        let shift = self.obsidian_chat_shift(&batch);
        if shift <= 0.0 {
            return Ok(false);
        }
        let (x, y) = (finger.location.x as f32 / batch.scale, finger.location.y as f32 / batch.scale);
        let botones = Self::obsidian_chat_botones(batch.width, batch.height - shift);
        let Some(i) = botones.iter().position(|b| x >= b[0] && x < b[0] + b[2] && y >= b[1] && y < b[1] + b[3]) else {
            return Ok(false);
        };
        #[cfg(target_os = "android")]
        if finger.phase == winit::event::TouchPhase::Started {
            // The chat's own key handler, not `android_key_tap` (the agent's key path): that one wrote the arrow into
            // `physical_keys` and never took it out, and the camera turns while an arrow is held.
            self.chat_key_code(if i == 0 { KeyCode::ArrowUp } else { KeyCode::ArrowDown }, None);
        }
        #[cfg(not(target_os = "android"))]
        let _ = i;
        Ok(true)
    }

    /// A screen closed and play resumes: no arrow key and no finger carries over from the time the screen was open. The
    /// arrows turn the camera while held, and a release that a screen swallowed left them held (the phone's keyboard has
    /// no arrows of its own; a physical keyboard keeps what it holds).
    #[cfg(target_os = "android")]
    pub(super) fn obs_soltar_al_cerrar_pantalla(&mut self) {
        if !obsidian_client::phone::inputs::keyboard() {
            for key in [KeyCode::ArrowUp, KeyCode::ArrowDown, KeyCode::ArrowLeft, KeyCode::ArrowRight] {
                self.keys.release(&key, Source::Keyboard);
                self.keys.release(&key, Source::Agent);
                self.physical_keys.remove(&key);
            }
        }
        self.clear_touch();
    }
}

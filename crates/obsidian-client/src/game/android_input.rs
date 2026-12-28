//! Obsidian's Android input bridge (docs/obsidian/touch.md): Android's Back (button and
//! gesture) and the system keyboard reach the game as the keys a keyboard would press, through
//! Obsidian's own key path, so every screen answers them as it answers a keyboard.
use super::*;
use obsidian_client::android::ImeInput;

impl Game<'_> {
    /// One press and release of `key`, as `obsidian-ctl key` sends it.
    pub(super) fn android_key_tap(&mut self, key: KeyCode) -> Result<()> {
        let down = self.control_key_down(key, key);
        self.control_key_up(key);
        // `obsidian-ctl key tap` takes the key out of `physical_keys` too; and a failed press still lets go.
        self.physical_keys.remove(&key);
        down
    }

    /// The activity woke the loop: what it queued (keyboard text, Back), in order. Every report
    /// wakes the loop once but one wake takes the whole queue, so a wake may find it empty: that
    /// is nothing to do. It used to mean Back, and a burst of spaces closed the chat and lost the text.
    pub(super) fn android_user_event(&mut self) {
        for input in obsidian_client::android::take_ime_input() {
            if let Err(error) = self.android_ime(input) {
                log::warn!("Obsidian: Android input: {error}");
            }
        }
        if let Some(window) = &self.window {
            window.request_redraw();
        }
    }

    /// Back is Escape for whatever is open; on the title it steps back a screen.
    fn android_back(&mut self) -> Result<()> {
        if let Some(title) = self.title.as_mut() {
            title.escape();
            self.save_title_options();
            return Ok(());
        }
        self.android_key_tap(KeyCode::Escape)
    }

    fn android_ime(&mut self, input: ImeInput) -> Result<()> {
        match input {
            ImeInput::Commit(text) => self.ime_commit(&text),
            ImeInput::Delete { before, after } => {
                for _ in 0..before.min(128) {
                    self.android_key_tap(KeyCode::Backspace)?;
                }
                for _ in 0..after.min(128) {
                    self.android_key_tap(KeyCode::Delete)?;
                }
            }
            // EditorInfo.IME_ACTION_DONE / SEND / GO: Enter.
            ImeInput::Action(2..=6) => self.android_key_tap(KeyCode::Enter)?,
            ImeInput::Action(_) => {}
            ImeInput::Back => self.android_back()?,
        }
        Ok(())
    }
}

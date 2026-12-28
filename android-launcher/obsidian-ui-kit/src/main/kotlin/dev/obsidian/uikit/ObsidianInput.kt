package dev.obsidian.uikit

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Obsidian (module `precarga`): every text field of the launcher reports here when it is touched and when it gains
 * or loses focus. The app decides what that means: the hidden game behind the launcher takes the window focus, so
 * the on-screen keyboard cannot reach a field until it is out of the way (`GamePrewarm.textFieldFocus`). A touch is
 * reported, not only the focus, because while no window has the focus Compose does not report the field's.
 */
object ObsidianInput {
  @Volatile var onFieldFocus: (Boolean) -> Unit = {}
}

/** Reports the first touch on a text field (before the field itself reacts). */
fun Modifier.obsidianFieldTouch(): Modifier = pointerInput(Unit) {
  awaitPointerEventScope {
    while (true) {
      val event = awaitPointerEvent(PointerEventPass.Initial)
      if (event.changes.any { it.pressed && !it.previousPressed }) ObsidianInput.onFieldFocus(true)
    }
  }
}

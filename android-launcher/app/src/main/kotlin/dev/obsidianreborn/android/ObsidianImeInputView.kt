package dev.obsidianreborn.android

import android.annotation.TargetApi
import android.content.Context
import android.os.Build
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.TextAttribute
import android.widget.EditText

/** Hidden Android editor that gives Gboard a real InputConnection for Obsidian's canvas fields. */
internal class ObsidianImeInputView(
  context: Context,
) : EditText(context) {
  init {
    inputType = InputType.TYPE_CLASS_TEXT
    isSingleLine = true
    isCursorVisible = false
    setTextColor(android.graphics.Color.TRANSPARENT)
    setHintTextColor(android.graphics.Color.TRANSPARENT)
    setBackgroundColor(android.graphics.Color.TRANSPARENT)
    textSize = 1f
    includeFontPadding = false
    showSoftInputOnFocus = false
    alpha = 0.01f
  }

  override fun onCheckIsTextEditor(): Boolean = true

  override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
    val target = super.onCreateInputConnection(outAttrs) ?: return null
    outAttrs.inputType = InputType.TYPE_CLASS_TEXT
    outAttrs.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      Api33ObsidianInputConnection(target)
    } else {
      ObsidianInputConnection(target)
    }
  }

  /** Keep physical-key routing in NativeActivity; soft-key text arrives via InputConnection. */
  override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = false
  override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = false
}

internal open class ObsidianInputConnection(target: InputConnection) : InputConnectionWrapper(target, false) {
  override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
    val committed = super.commitText(text, newCursorPosition)
    if (committed && text.isNotEmpty()) NativeBridge.reportImeText(text.toString())
    return committed
  }

  override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
    val deleted = super.deleteSurroundingText(beforeLength, afterLength)
    if (deleted && (beforeLength > 0 || afterLength > 0)) {
      NativeBridge.reportImeDelete(beforeLength, afterLength)
    }
    return deleted
  }

  override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
    val deleted = super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
    if (deleted && (beforeLength > 0 || afterLength > 0)) {
      NativeBridge.reportImeDelete(beforeLength, afterLength)
    }
    return deleted
  }

  override fun performEditorAction(actionCode: Int): Boolean {
    NativeBridge.reportImeAction(actionCode)
    return true
  }
}

/** Android 13+ IMEs may use the TextAttribute overload; keep it API-isolated for older devices. */
@TargetApi(Build.VERSION_CODES.TIRAMISU)
internal class Api33ObsidianInputConnection(target: InputConnection) : ObsidianInputConnection(target) {
  override fun commitText(
    text: CharSequence,
    newCursorPosition: Int,
    textAttribute: TextAttribute?,
  ): Boolean {
    val committed = super.commitText(text, newCursorPosition, textAttribute)
    if (committed && text.isNotEmpty()) NativeBridge.reportImeText(text.toString())
    return committed
  }
}

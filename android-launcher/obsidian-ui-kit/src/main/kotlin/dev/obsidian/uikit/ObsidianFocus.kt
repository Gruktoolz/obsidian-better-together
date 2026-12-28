package dev.obsidian.uikit

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.dp

/** El verde de selección: el mismo del editor del HUD personalizado (#9EE53B). */
val ObsidianFocusGreen = Color(0xFF9EE53B)

/**
 * Obsidian (entrada-fisica): el marco que dice dónde estás cuando se navega con mando, teclado o
 * cruceta. Se pone ANTES del `clickable` o `toggleable` del elemento (observa el foco de lo que
 * sigue) y dibuja un marco verde de 3 dp con un velo tenue; sin foco no dibuja nada. Es el mismo
 * marco de todo el launcher, para que cualquier pantalla se sienta igual.
 */
fun Modifier.obsidianFocusRing(shape: Shape = RoundedCornerShape(10.dp)): Modifier = composed {
  var focused by remember { mutableStateOf(false) }
  this
    .onFocusChanged { focused = it.isFocused }
    .drawWithContent {
      drawContent()
      if (focused) {
        val outline = shape.createOutline(size, layoutDirection, this)
        drawOutline(outline, color = ObsidianFocusGreen.copy(alpha = 0.14f))
        drawOutline(outline, color = ObsidianFocusGreen, style = Stroke(width = 3.dp.toPx()))
      }
    }
}

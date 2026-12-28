package dev.obsidianreborn.controles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Regla de la interfaz: ningún texto se sale de su botón o caja ni se corta. Este `Text` tiene el mismo aspecto y los mismos parámetros que el de
 * Material, pero si el texto no cabe lo achica (hasta 7 sp) en lugar de desbordar. Al estar en el mismo paquete, sustituye al de Material en todo el prototipo.
 */
@Composable
fun Text(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified,
         fontWeight: FontWeight? = null, maxLines: Int = Int.MAX_VALUE, softWrap: Boolean = true, textAlign: TextAlign? = null) {
    var tam by remember(text, fontSize, fontWeight, maxLines, Traduccion.espanol) { mutableStateOf(fontSize) }
    androidx.compose.material3.Text(text = Traduccion.t(text), modifier = modifier, color = color, fontSize = tam, fontWeight = fontWeight, maxLines = maxLines, softWrap = softWrap, textAlign = textAlign,
        onTextLayout = { r: androidx.compose.ui.text.TextLayoutResult ->
            val desborda = r.didOverflowWidth || (maxLines != Int.MAX_VALUE && r.didOverflowHeight) || r.lineCount > maxLines
            if (desborda && tam.isSp && tam.value > 7f) tam = (tam.value * 0.92f).sp
        })
}

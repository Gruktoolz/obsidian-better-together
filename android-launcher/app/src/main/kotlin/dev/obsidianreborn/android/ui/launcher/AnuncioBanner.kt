package dev.obsidianreborn.android.ui.launcher

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.obsidian.uikit.ObsidianButton
import dev.obsidian.uikit.ObsidianButtonStyle
import dev.obsidian.uikit.ObsidianContentThumbnail
import dev.obsidian.uikit.ObsidianTextButton
import dev.obsidianreborn.android.announcements.Anuncio
import dev.obsidian.uikit.R as ObsidianKitR

/** El anuncio más importante, como un banner con imagen, texto y un botón con enlace. Se cierra con la X y no vuelve a salir. */
@Composable
fun AnuncioBanner(
  anuncios: List<Anuncio>,
  onAbrir: (String) -> Unit,
  onCerrar: (Anuncio) -> Unit,
  modifier: Modifier = Modifier,
) {
  val a = anuncios.firstOrNull() ?: return
  Surface(
    modifier = modifier.widthIn(max = 520.dp).fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
  ) {
    Row(
      modifier = Modifier.padding(10.dp).heightIn(min = 56.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (a.imagen != null) {
        ObsidianContentThumbnail(
          url = a.imagen,
          localFallbackRes = ObsidianKitR.drawable.obsidian_category_mods,
          contentDescription = a.titulo,
          modifier = Modifier.size(64.dp),
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(a.titulo, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Text(a.texto, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (a.enlace != null && a.boton != null) {
        ObsidianButton(
          onClick = { onAbrir(a.enlace) },
          style = ObsidianButtonStyle.Action,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) { Text(a.boton, fontSize = 12.sp) }
      }
      // obsidian:hook usuarios - the notices' second and third buttons, beside the first.
      a.masBotones.forEach { (texto, url) ->
        ObsidianButton(
          onClick = { onAbrir(url) },
          style = ObsidianButtonStyle.Secondary,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) { Text(texto, fontSize = 12.sp) }
      }
      if (a.descartable) ObsidianTextButton(onClick = { onCerrar(a) }) { Text("✕", fontSize = 14.sp) }
    }
  }
}

package dev.obsidianreborn.android.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.obsidian.uikit.ObsidianButton
import dev.obsidian.uikit.ObsidianButtonStyle
import dev.obsidian.uikit.ObsidianContentThumbnail
import dev.obsidian.uikit.ObsidianDialog
import dev.obsidian.uikit.ObsidianTextButton
import dev.obsidianreborn.android.R
import dev.obsidianreborn.android.announcements.Anuncio
import dev.obsidian.uikit.R as ObsidianKitR

/**
 * Obsidian (module `usuarios`): the notice that pops up when the launcher opens (once per notice) and the list
 * of every notice kept on the phone (the bell on the home screen). Both use the same card: a greeting with the
 * player's nickname, an image if the notice has one, its title and text and up to three buttons with a link.
 */
@Composable
fun AvisoPopup(
  aviso: Anuncio,
  apodo: String,
  onAbrir: (String) -> Unit,
  onCerrar: () -> Unit,
) {
  ObsidianDialog(
    onDismissRequest = onCerrar,
    title = { Text(stringResource(R.string.avisos_hola, apodo)) },
    text = { AvisoContenido(aviso) },
    confirmButton = { AvisoBotones(aviso, onAbrir) },
    dismissButton = { ObsidianTextButton(onClick = onCerrar) { Text(stringResource(R.string.avisos_cerrar)) } },
  )
}

/** All the notices kept, newest first; opening the list marks them read. */
@Composable
fun AvisosLista(
  avisos: List<Anuncio>,
  onAbrir: (String) -> Unit,
  onCerrar: () -> Unit,
) {
  ObsidianDialog(
    onDismissRequest = onCerrar,
    title = { Text(stringResource(R.string.avisos_titulo_lista)) },
    text = {
      if (avisos.isEmpty()) {
        Text(stringResource(R.string.avisos_vacio), color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        Column(
          modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          avisos.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider()
            AvisoContenido(a)
            AvisoBotones(a, onAbrir)
          }
        }
      }
    },
    confirmButton = { ObsidianTextButton(onClick = onCerrar) { Text(stringResource(R.string.avisos_cerrar)) } },
  )
}

@Composable
private fun AvisoContenido(a: Anuncio) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (a.imagen != null) {
      ObsidianContentThumbnail(
        url = a.imagen,
        localFallbackRes = ObsidianKitR.drawable.obsidian_category_mods,
        contentDescription = a.titulo,
        modifier = Modifier.fillMaxWidth().height(120.dp),
      )
    }
    Text(a.titulo, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    Text(a.texto, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

/** The notice's buttons (the first is the main action; the others are secondary). */
@Composable
private fun AvisoBotones(a: Anuncio, onAbrir: (String) -> Unit) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (a.enlace != null && a.boton != null) {
      ObsidianButton(
        onClick = { onAbrir(a.enlace) },
        style = ObsidianButtonStyle.Action,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
      ) { Text(a.boton, fontSize = 12.sp) }
    }
    a.masBotones.forEach { (texto, url) ->
      ObsidianButton(
        onClick = { onAbrir(url) },
        style = ObsidianButtonStyle.Secondary,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
      ) { Text(texto, fontSize = 12.sp) }
    }
  }
}

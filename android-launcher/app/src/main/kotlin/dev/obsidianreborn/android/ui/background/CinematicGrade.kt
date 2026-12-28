package dev.obsidianreborn.android.ui.background

import android.content.res.Resources
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.obsidianreborn.android.R
import kotlin.math.min

/**
 * Gradación cinemática del fondo (Oklab, calibrada contra la referencia) para los colores
 * que se dibujan en vivo: nubes, sol, agua, portal. La tabla 3D de 33³ la hornea el build
 * (`BakePlayBackgroundTask.Grade`, misma fórmula que se aplicó a las capas) y aquí sólo se
 * interpola trilinealmente. Antes de [load], los colores pasan sin cambios.
 */
object CinematicGrade {
  private const val N = 33

  @Volatile private var lut: IntArray? = null

  fun load(res: Resources) {
    if (lut != null) return
    val bytes = res.openRawResource(R.raw.play_grade_lut).use { it.readBytes() }
    lut = IntArray(N * N * N) { i ->
      ((bytes[i * 3].toInt() and 0xFF) shl 16) or ((bytes[i * 3 + 1].toInt() and 0xFF) shl 8) or (bytes[i * 3 + 2].toInt() and 0xFF)
    }
  }

  /** Color ARGB graduado; conserva el alfa. */
  fun argb(c: Int): Int {
    val table = lut ?: return c
    val fr = ((c shr 16) and 0xFF) * (N - 1) / 255f
    val fg = ((c shr 8) and 0xFF) * (N - 1) / 255f
    val fb = (c and 0xFF) * (N - 1) / 255f
    val r0 = min(fr.toInt(), N - 2); val g0 = min(fg.toInt(), N - 2); val b0 = min(fb.toInt(), N - 2)
    val tr = fr - r0; val tg = fg - g0; val tb = fb - b0
    var or = 0f; var og = 0f; var ob = 0f
    for (corner in 0 until 8) {
      val dr = corner and 1; val dg = (corner shr 1) and 1; val db = (corner shr 2) and 1
      val w = (if (dr == 1) tr else 1f - tr) * (if (dg == 1) tg else 1f - tg) * (if (db == 1) tb else 1f - tb)
      if (w == 0f) continue
      val v = table[((r0 + dr) * N + (g0 + dg)) * N + (b0 + db)]
      or += w * ((v shr 16) and 0xFF); og += w * ((v shr 8) and 0xFF); ob += w * (v and 0xFF)
    }
    return (c and -0x1000000) or ((or + 0.5f).toInt() shl 16) or ((og + 0.5f).toInt() shl 8) or (ob + 0.5f).toInt()
  }

  fun color(c: Color): Color = Color(argb(c.toArgb()))
}

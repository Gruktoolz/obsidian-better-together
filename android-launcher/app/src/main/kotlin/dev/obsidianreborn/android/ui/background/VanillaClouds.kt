package dev.obsidianreborn.android.ui.background

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Nubes "Fancy" del juego dibujadas en el fondo del launcher.
 *
 * Es la misma lógica que `crates/obsidian-client-render/src/clouds.rs` (CloudRenderer de
 * vanilla): celdas de 12×12 bloques y 4 de alto tomadas de `clouds.png`, base a 192.33,
 * deriva de 0.03 bloques por tick hacia +X, tonos por cara (abajo 0.7, norte/sur 0.8,
 * oeste/este 0.9) y sólo las caras exteriores que miran a la cámara. La cámara es la del
 * juego: FOV vertical de 70°, mirando al norte (−Z) y nivelada con el obsidiante de la escena.
 *
 * El color del atardecer toma la luz y el ambiente de tarde de "Obsidian (0.1) prueba"
 * (LIGHT_E 255,160,80 ×1.20; AMBIENT_E 255,204,144 ×0.35) sobre el violeta del cielo.
 */
class VanillaClouds private constructor(
  private val maskWidth: Int,
  private val maskHeight: Int,
  private val cells: BooleanArray,
) {
  private fun filled(x: Int, z: Int): Boolean {
    val u = Math.floorMod(x, maskWidth)
    val v = Math.floorMod(z, maskHeight)
    return cells[v * maskWidth + u]
  }

  // Búferes reutilizados entre fotogramas: no hay asignaciones por frame.
  private var verts = FloatArray(0)
  private var colors = IntArray(0)
  private val paint = Paint().apply { isAntiAlias = false }

  private fun ensureCapacity(quads: Int) {
    val v = quads * 6
    if (colors.size < v) {
      verts = FloatArray(v * 2)
      colors = IntArray(v)
    }
  }

  /**
   * Dibuja la capa de nubes.
   * [obsidianY] línea del obsidiante de la escena en píxeles; [sunX]/[sunY] el sol en pantalla.
   */
  fun draw(
    canvas: Canvas,
    width: Float,
    height: Float,
    obsidianY: Float,
    sunX: Float,
    sunY: Float,
    timeSeconds: Float,
  ) {
    if (width <= 0f || height <= 0f) return
    val focal = (height * 0.5f) / tan(Math.toRadians(FOV_DEGREES / 2.0)).toFloat()
    val centerX = width * 0.5f

    // CloudRenderer.prepare: desplazamiento por ticks, envuelto al tamaño de la textura.
    val ticks = timeSeconds * 20.0
    val wrapX = maskWidth * CELL.toDouble()
    val wrapZ = maskHeight * CELL.toDouble()
    var x = CAMERA_X + (ticks % (maskWidth * 400.0)) * DRIFT_PER_TICK
    var z = CAMERA_Z + Z_OFFSET
    x -= floor(x / wrapX) * wrapX
    z -= floor(z / wrapZ) * wrapZ
    val cellX = floor(x / CELL).toInt()
    val cellZ = floor(z / CELL).toInt()
    val fracX = (x - cellX * CELL).toFloat()
    val fracZ = (z - cellZ * CELL).toFloat()
    val bottom = CLOUD_BOTTOM_Y - CAMERA_Y
    val top = bottom + THICKNESS

    val maxQuads = (RADIUS * 2 + 1) * (RADIUS + 1) * 3
    ensureCapacity(maxQuads)
    var n = 0
    val fadeStart = RADIUS * CELL * 0.45f
    val fadeEnd = RADIUS * CELL * 0.95f

    fun emit(
      ax: Float, ay: Float, az: Float,
      bx: Float, by: Float, bz: Float,
      cx: Float, cy: Float, cz: Float,
      dx: Float, dy: Float, dz: Float,
      shade: Float,
    ) {
      // Profundidad hacia −Z; nada detrás o muy pegado a la cámara.
      val da = -az; val db = -bz; val dc = -cz; val dd = -dz
      if (da < NEAR || db < NEAR || dc < NEAR || dd < NEAR) return
      val sxA = centerX + focal * ax / da; val syA = obsidianY - focal * ay / da
      val sxB = centerX + focal * bx / db; val syB = obsidianY - focal * by / db
      val sxC = centerX + focal * cx / dc; val syC = obsidianY - focal * cy / dc
      val sxD = centerX + focal * dx / dd; val syD = obsidianY - focal * dy / dd
      val minX = minOf(minOf(sxA, sxB), minOf(sxC, sxD))
      val maxX = maxOf(maxOf(sxA, sxB), maxOf(sxC, sxD))
      val maxY = maxOf(maxOf(syA, syB), maxOf(syC, syD))
      if (maxX < 0f || minX > width || maxY < 0f) return

      // Niebla de nubes: se funden con el cielo al alejarse (fog end de vanilla).
      val mx = (ax + cx) * 0.5f
      val mz = (az + cz) * 0.5f
      val dist = sqrt(mx * mx + mz * mz)
      val fog = ((dist - fadeStart) / (fadeEnd - fadeStart)).coerceIn(0f, 1f)
      val alpha = BASE_ALPHA * (1f - fog * fog)
      if (alpha <= 0.01f) return

      // Color: atardecer Golden Hour con cara inferior cálida y caras laterales iluminadas por el sol.
      val px = (sxA + sxC) * 0.5f
      val py = (syA + syC) * 0.5f
      val ddx = (px - sunX) / width
      val ddy = (py - sunY) / height
      val warm = (1f - sqrt(ddx * ddx + ddy * ddy) / 0.68f).coerceIn(0f, 1f)
      val warmSq = warm * warm
      val isBottom = shade == SHADE_BOTTOM
      val isSide = shade == SHADE_WEST_EAST
      val bounceR = if (isBottom) 0.24f else if (isSide) 0.16f else 0.08f
      val bounceG = if (isBottom) 0.11f else if (isSide) 0.09f else 0.04f
      val bounceB = if (isBottom) 0.04f else 0.02f
      val rimBoost = if (isSide) 1.15f else if (isBottom) 0.95f else 0.72f
      val r = (shade * (SKY_R + AMB_R) + bounceR + warmSq * LIGHT_R * rimBoost).coerceIn(0f, 1f)
      val g = (shade * (SKY_G + AMB_G) + bounceG + warmSq * LIGHT_G * rimBoost).coerceIn(0f, 1f)
      val b = (shade * (SKY_B + AMB_B) + bounceB + warmSq * LIGHT_B * rimBoost).coerceIn(0f, 1f)
      val color = CinematicGrade.argb(
        ((alpha * 255f).toInt() shl 24) or ((r * 255f).toInt() shl 16) or
          ((g * 255f).toInt() shl 8) or (b * 255f).toInt(),
      )

      val o = n * 12
      verts[o] = sxA; verts[o + 1] = syA
      verts[o + 2] = sxB; verts[o + 3] = syB
      verts[o + 4] = sxC; verts[o + 5] = syC
      verts[o + 6] = sxA; verts[o + 7] = syA
      verts[o + 8] = sxC; verts[o + 9] = syC
      verts[o + 10] = sxD; verts[o + 11] = syD
      val c = n * 6
      for (i in 0 until 6) colors[c + i] = color
      n++
    }

    // De lejos a cerca (pintor): las filas más lejanas primero, y en cada fila de fuera
    // hacia el centro. Sólo el semiplano delante de la cámara.
    for (dzCell in -RADIUS..0) {
      for (side in RADIUS downTo 0) {
        for (sign in intArrayOf(-1, 1)) {
          if (side == 0 && sign == 1) continue
          val dxCell = side * sign
          if (dxCell * dxCell + dzCell * dzCell > RADIUS * RADIUS) continue
          val cx = cellX + dxCell
          val cz = cellZ + dzCell
          if (!filled(cx, cz)) continue

          val x0 = dxCell * CELL - fracX
          val x1 = x0 + CELL
          val z0 = dzCell * CELL - fracZ
          val z1 = z0 + CELL

          // Abajo (siempre visible: la cámara está bajo las nubes).
          emit(x0, bottom, z0, x1, bottom, z0, x1, bottom, z1, x0, bottom, z1, SHADE_BOTTOM)
          // Cara sur (+Z), hacia la cámara, si la celda vecina está vacía.
          if (!filled(cx, cz + 1)) {
            emit(x0, top, z1, x1, top, z1, x1, bottom, z1, x0, bottom, z1, SHADE_NORTH_SOUTH)
          }
          // Caras laterales: oeste si la celda está a la derecha, este si está a la izquierda.
          if (dxCell > 0 && !filled(cx - 1, cz)) {
            emit(x0, top, z0, x0, top, z1, x0, bottom, z1, x0, bottom, z0, SHADE_WEST_EAST)
          } else if (dxCell < 0 && !filled(cx + 1, cz)) {
            emit(x1, top, z1, x1, top, z0, x1, bottom, z0, x1, bottom, z1, SHADE_WEST_EAST)
          }
        }
      }
    }

    if (n == 0) return
    canvas.drawVertices(
      Canvas.VertexMode.TRIANGLES,
      n * 12,
      verts,
      0,
      null,
      0,
      colors,
      0,
      null,
      0,
      0,
      paint,
    )
  }

  companion object {
    // Constantes de CloudRenderer / clouds.rs
    private const val CELL = 12f
    private const val THICKNESS = 4f
    private const val CLOUD_BOTTOM_Y = 192.33f
    private const val DRIFT_PER_TICK = 0.030000001
    private const val Z_OFFSET = 3.96
    private const val SHADE_BOTTOM = 0.7f
    private const val SHADE_NORTH_SOUTH = 0.8f
    private const val SHADE_WEST_EAST = 0.9f
    private const val BASE_ALPHA = 0.86f

    // Cámara del jugador en la escena: a Y=100 (nubes ~92 bloques arriba), FOV de vanilla.
    private const val FOV_DEGREES = 70.0
    private const val CAMERA_X = 128.0
    private const val CAMERA_Y = 100f
    private const val CAMERA_Z = 40.0
    private const val NEAR = 6f

    // Distancia de nubes: 24 celdas (~18 chunks).
    private const val RADIUS = 24

    // Cielo crepuscular rosado-ciruela + ambiente cálido de atardecer.
    private const val SKY_R = 0.54f
    private const val SKY_G = 0.40f
    private const val SKY_B = 0.56f
    private const val AMB_R = 0.42f
    private const val AMB_G = 0.28f
    private const val AMB_B = 0.16f

    // Luz solar dorada intensa al atardecer.
    private const val LIGHT_R = 1.00f
    private const val LIGHT_G = 0.64f
    private const val LIGHT_B = 0.28f

    private const val CLOUDS_PNG = "game/versions/26.3/resources/assets/minecraft/textures/environment/clouds.png"

    /**
     * Usa el `clouds.png` del juego instalado por el jugador (nunca se empaqueta en el APK).
     * Sin recursos instalados, genera un mapa propio de cúmulos con ruido de valor.
     */
    fun load(context: Context): VanillaClouds {
      val file = File(context.filesDir, CLOUDS_PNG)
      if (file.isFile) {
        runCatching {
          val bitmap = BitmapFactory.decodeFile(file.path)
          if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            bitmap.recycle()
            // CloudRenderer: una celda está llena si el alfa del texel es ≥ 10.
            val cells = BooleanArray(w * h) { (pixels[it] ushr 24) >= 10 }
            return VanillaClouds(w, h, cells)
          }
        }
      }
      return procedural()
    }

    private fun procedural(): VanillaClouds {
      val size = 128
      fun hash(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
      }
      fun noise(x: Float, y: Float, period: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val fx = x - xi; val fy = y - yi
        val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
        fun h(a: Int, b: Int) = hash(Math.floorMod(a, period), Math.floorMod(b, period))
        val top = h(xi, yi) + (h(xi + 1, yi) - h(xi, yi)) * sx
        val bot = h(xi, yi + 1) + (h(xi + 1, yi + 1) - h(xi, yi + 1)) * sx
        return top + (bot - top) * sy
      }
      val cells = BooleanArray(size * size) { i ->
        val x = (i % size).toFloat(); val y = (i / size).toFloat()
        val v = noise(x / 8f, y / 8f, size / 8) * 0.65f + noise(x / 3f, y / 3f, size / 3 + 1) * 0.35f
        v > 0.56f
      }
      return VanillaClouds(size, size, cells)
    }
  }
}

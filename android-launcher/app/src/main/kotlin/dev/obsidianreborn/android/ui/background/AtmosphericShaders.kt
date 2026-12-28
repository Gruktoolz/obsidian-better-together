package dev.obsidianreborn.android.ui.background

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Efectos animados del fondo dibujados en 2D: sol radiante, rayos crepusculares
 * volumétricos, motas doradas flotantes, niebla cálida, cascada y portal.
 * Los colores emisivos para `BlendMode.Screen` se mantienen en sRGB luminoso directo;
 * los tonos del portal pasan por [CinematicGrade] al momento de usarse.
 */
object AtmosphericShaders {

  // Colores emisivos directos en sRGB para el sol, rayos y motas (Golden Hour).
  private val SunCoreWarm = Color(0xFFFFFDF2)
  private val SunCoronaAmber = Color(0xFFFFBE4F)
  private val SunCoronaTangerine = Color(0xFFF07232)
  private val SunScatterTangerine = Color(0xFFF79440)
  private val SunScatterCoral = Color(0xFFE5644C)
  private val SunDiscTop = Color(0xFFFFFFF6)
  private val SunDiscBottom = Color(0xFFFFD058)
  private val RayGold = Color(0xFFFFE29A)
  private val RayAmber = Color(0xFFFFA448)
  private val DustCoreGold = Color(0xFFFFE9A6)
  private val DustHaloAmber = Color(0xFFFFB14E)
  private val LightWrapPeach = Color(0xFFFFBE6E)
  private val LightWrapCoral = Color(0xFFEA7C4E)

  // Agua al atardecer: mezcla de brillos crema-dorado y corrientes cerúleas.
  private val WaterShimmer = Color(0xFFFFE7BE)
  private val WaterStream = Color(0xFF96BFE8)
  private val WaterSpray = Color(0xFFFFD8B0)
  private val WaterRipple = Color(0xFFFFD094)

  // Portal: se evalúan tras CinematicGrade.load() para no quedar sin gradar si el objeto se inicia antes.
  private fun portalVoid() = CinematicGrade.color(Color(0xFF1E0A2E))
  private fun portalDarkPurple() = CinematicGrade.color(Color(0xFF4A148C))
  private fun portalMidViolet() = CinematicGrade.color(Color(0xFF7B1FA2))
  private fun portalLightMagenta() = CinematicGrade.color(Color(0xFFBA68C8))
  private fun portalCoreWhite() = CinematicGrade.color(Color(0xFFF3E5F5))
  private fun portalParticleLight() = CinematicGrade.color(Color(0xFFEA80FC))
  private fun portalParticleMid() = CinematicGrade.color(Color(0xFFAA00FF))

  private val RayAngles = floatArrayOf(-34f, -21f, -9f, 4f, 17f, 29f, 42f)
  private val RayWidthFactors = floatArrayOf(0.055f, 0.085f, 0.065f, 0.095f, 0.072f, 0.060f, 0.048f)
  private val RayLengths = floatArrayOf(0.62f, 0.78f, 0.88f, 0.94f, 0.85f, 0.72f, 0.56f)
  private val RayAlphas = floatArrayOf(0.11f, 0.16f, 0.14f, 0.20f, 0.15f, 0.12f, 0.11f)
  private val RaySpeeds = floatArrayOf(0.35f, 0.28f, 0.42f, 0.24f, 0.38f, 0.31f, 0.45f)

  /**
   * SOL — dispersión horizontal cálida, corona ámbar-mandarina en Screen y disco cuadrado radiante.
   */
  fun DrawScope.drawSunHalo(sunCenter: Offset, baseRadius: Float, pulseFactor: Float) {
    val r = baseRadius * (1f + pulseFactor)

    val scatterRadius = r * 11f
    scale(scaleX = 1.6f, scaleY = 0.42f, pivot = sunCenter) {
      drawCircle(
        brush = Brush.radialGradient(
          0f to SunScatterTangerine.copy(alpha = 0.46f),
          0.48f to SunScatterCoral.copy(alpha = 0.22f),
          1f to Color.Transparent,
          center = sunCenter,
          radius = scatterRadius,
        ),
        radius = scatterRadius,
        center = sunCenter,
        blendMode = BlendMode.Screen,
      )
    }

    val glowRadius = r * 4.8f
    scale(scaleX = 1.15f, scaleY = 0.85f, pivot = sunCenter) {
      drawCircle(
        brush = Brush.radialGradient(
          0f to SunCoreWarm.copy(alpha = 0.95f),
          0.26f to SunCoronaAmber.copy(alpha = 0.62f),
          0.58f to SunCoronaTangerine.copy(alpha = 0.26f),
          1f to Color.Transparent,
          center = sunCenter,
          radius = glowRadius,
        ),
        radius = glowRadius,
        center = sunCenter,
        blendMode = BlendMode.Screen,
      )
    }

    val core = r * 1.05f
    val topLeft = Offset(sunCenter.x - core * 0.5f, sunCenter.y - core * 0.5f)
    drawRect(
      brush = Brush.verticalGradient(listOf(SunDiscTop, SunDiscBottom), startY = topLeft.y, endY = topLeft.y + core),
      topLeft = topLeft,
      size = Size(core, core),
    )
  }

  /**
   * RAYOS CREPUSCULARES — haces volumétricos suaves que cruzan el cielo y el paso entre montañas.
   */
  fun DrawScope.drawSunRays(sunCenter: Offset, timeSeconds: Float) {
    val maxReach = hypot(size.width, size.height)
    for (i in RayAngles.indices) {
      val shimmer = 0.82f + 0.18f * sin(timeSeconds * RaySpeeds[i] + i * 1.37f)
      val a = RayAlphas[i] * shimmer
      val halfThickness = size.height * RayWidthFactors[i]
      val rayLen = maxReach * RayLengths[i]
      rotate(degrees = RayAngles[i], pivot = sunCenter) {
        drawRect(
          brush = Brush.horizontalGradient(
            0f to RayGold.copy(alpha = a),
            0.35f to RayAmber.copy(alpha = a * 0.65f),
            1f to Color.Transparent,
            startX = sunCenter.x,
            endX = sunCenter.x + rayLen,
          ),
          topLeft = Offset(sunCenter.x, sunCenter.y - halfThickness),
          size = Size(rayLen, halfThickness * 2f),
          blendMode = BlendMode.Screen,
        )
      }
    }
  }

  /**
   * MOTAS DORADAS — polvo/esporas iluminadas por el atardecer flotando sobre el valle y el césped.
   */
  fun DrawScope.drawGoldenDustMotes(timeSeconds: Float) {
    for (i in 0 until DUST_MOTES) {
      val speed = 0.045f + (i % 5) * 0.011f
      val progress = (timeSeconds * speed + i * 0.073f) % 1f
      val baseX = ((i * 0.6180339f) % 1f) * 0.92f + 0.04f
      val sway = sin(timeSeconds * (0.55f + (i % 4) * 0.17f) + i * 2.1f) * (size.width * 0.018f)
      val mx = baseX * size.width + sway
      val my = size.height * (0.88f - progress * 0.56f)
      val sunBias = (1.15f - baseX * 0.65f).coerceIn(0.45f, 1.0f)
      val fade = sin(progress * PI.toFloat()).coerceIn(0f, 1f) * sunBias
      if (fade <= 0.02f) continue

      val coreRadius = 1.2f + (i % 3) * 0.55f
      val haloRadius = coreRadius * 3.8f
      val center = Offset(mx, my)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(DustHaloAmber.copy(alpha = 0.34f * fade), Color.Transparent),
          center = center,
          radius = haloRadius,
        ),
        radius = haloRadius,
        center = center,
        blendMode = BlendMode.Screen,
      )
      drawCircle(
        color = DustCoreGold.copy(alpha = 0.72f * fade),
        radius = coreRadius,
        center = center,
        blendMode = BlendMode.Screen,
      )
    }
  }

  /**
   * ENVOLTURA SOLAR — resplandor amplio de lente que baña suavemente bordes medios y primer plano.
   */
  fun DrawScope.drawGoldenLightWrap(sunCenter: Offset) {
    val wrapRadius = size.width * 0.58f
    drawCircle(
      brush = Brush.radialGradient(
        0f to LightWrapPeach.copy(alpha = 0.14f),
        0.45f to LightWrapCoral.copy(alpha = 0.06f),
        1f to Color.Transparent,
        center = sunCenter,
        radius = wrapRadius,
      ),
      radius = wrapRadius,
      center = sunCenter,
      blendMode = BlendMode.Screen,
    )
  }

  /**
   * Banco de niebla: una textura repetible estirada que deriva en bucle. Dos copias
   * contiguas cubren el ancho; el filtrado bilineal la deja suave.
   */
  fun DrawScope.drawFogBank(
    texture: ImageBitmap,
    top: Float,
    height: Float,
    tileWidth: Float,
    drift: Float,
    alpha: Float,
    blendMode: BlendMode = BlendMode.SrcOver,
  ) {
    if (alpha <= 0.005f) return
    val offset = ((drift % tileWidth) + tileWidth) % tileWidth
    var x = offset - tileWidth
    val src = IntSize(texture.width, texture.height)
    while (x < size.width) {
      // Bordes enteros compartidos: copias contiguas sin hueco ni solape (sin costura).
      val x0 = floor(x).toInt()
      val x1 = floor(x + tileWidth).toInt()
      drawImage(
        image = texture,
        srcOffset = IntOffset.Zero,
        srcSize = src,
        dstOffset = IntOffset(x0, top.toInt()),
        dstSize = IntSize(x1 - x0, height.toInt()),
        alpha = alpha,
        blendMode = blendMode,
        filterQuality = FilterQuality.Low,
      )
      x += tileWidth
    }
  }

  /**
   * CASCADA — filamentos que bajan por la textura, rocío fino y una columna de vapor que
   * sube del impacto, se ensancha y se disuelve en la niebla del valle.
   */
  fun DrawScope.drawWaterfallStream(bounds: Rect, flowOffset: Float, timeSeconds: Float) {
    val width = bounds.width
    val height = bounds.height
    clipRect(left = bounds.left - width * 0.4f, top = bounds.top, right = bounds.right + width * 0.4f, bottom = bounds.bottom) {
      for (i in 0 until FILAMENTS) {
        val relX = (i + 0.5f) / FILAMENTS
        val filamentX = bounds.left + relX * width + sin(timeSeconds * 4f + i * 1.5f) * (width * 0.02f)
        val phase = (flowOffset * 1.8f + i * 0.14f) % 1f
        val streakLen = height * 0.32f
        val color = if (i % 2 == 0) WaterShimmer.copy(alpha = 0.50f) else WaterStream.copy(alpha = 0.40f)
        for (wrap in 0..1) {
          val streakTop = bounds.top + (phase - wrap) * height
          if (streakTop + streakLen <= bounds.top) continue
          drawRect(
            brush = Brush.verticalGradient(listOf(Color.Transparent, color, Color.Transparent), startY = streakTop, endY = streakTop + streakLen),
            topLeft = Offset(filamentX - 1.4f, streakTop),
            size = Size(2.6f, streakLen),
          )
        }
      }
    }

    val baseX = bounds.left + width * 0.5f
    val baseY = bounds.bottom

    // Vapor: tres bocanadas en bucle desfasado que suben y se ensanchan.
    for (k in 0 until 3) {
      val p = (timeSeconds * 0.16f + k / 3f) % 1f
      val cy = baseY - p * height * 0.30f
      val radius = width * (1.0f + p * 1.6f)
      val a = sin(p * PI.toFloat()) * 0.24f
      scale(scaleX = 1f, scaleY = 0.45f, pivot = Offset(baseX, cy)) {
        drawCircle(
          brush = Brush.radialGradient(listOf(WaterSpray.copy(alpha = a), Color.Transparent), center = Offset(baseX, cy), radius = radius),
          radius = radius,
          center = Offset(baseX, cy),
        )
      }
    }

    // Rocío: gotas pequeñas y redondeadas, nunca cuadros blancos.
    for (p in 0 until SPRAY_DROPS) {
      val cycle = (timeSeconds * 1.9f + p * 0.083f) % 1f
      val lift = sin(cycle * PI.toFloat()) * height * (0.07f + (p % 3) * 0.02f)
      val spread = sin(p * 53.71f + cycle * 2.3f) * width * (0.45f + (p % 3) * 0.10f)
      val a = (1f - cycle * cycle) * 0.32f
      drawCircle(
        color = WaterSpray.copy(alpha = a),
        radius = 1.1f + (p % 3) * 0.4f,
        center = Offset(baseX + spread, baseY - lift),
      )
    }
  }

  private const val FILAMENTS = 10
  private const val SPRAY_DROPS = 14
  private const val DUST_MOTES = 26

  /** PORTAL — vórtice interior animado estilo Minecraft. */
  fun DrawScope.drawNetherPortalInterior(bounds: Rect, phase: Float, timeSeconds: Float) {
    val width = bounds.width
    val height = bounds.height
    if (width <= 0f || height <= 0f) return
    val cols = 8
    val rows = 14
    val cellW = width / cols
    val cellH = height / rows
    val centerX = bounds.left + width * 0.5f
    val centerY = bounds.top + height * 0.5f
    val pulse = 0.90f + 0.10f * sin(timeSeconds * 2.5f)
    val cellAlpha = pulse.coerceIn(0.75f, 1f)
    val pCoreWhite = portalCoreWhite()
    val pLightMagenta = portalLightMagenta()
    val pMidViolet = portalMidViolet()
    val pDarkPurple = portalDarkPurple()
    val pVoid = portalVoid()

    clipRect(left = bounds.left, top = bounds.top, right = bounds.right, bottom = bounds.bottom) {
      for (r in 0 until rows) {
        val y = bounds.top + r * cellH
        for (c in 0 until cols) {
          val x = bounds.left + c * cellW
          val dx = (x + cellW * 0.5f) - centerX
          val dy = (y + cellH * 0.5f) - centerY
          val uv = sin(hypot(dx, dy) * 0.14f - phase * 1.6f + atan2(dy, dx) * 2f) + cos(c * 0.85f + phase * 1.1f) * 0.45f
          val color = when {
            uv > 0.80f -> pCoreWhite
            uv > 0.30f -> pLightMagenta
            uv > -0.25f -> pMidViolet
            uv > -0.65f -> pDarkPurple
            else -> pVoid
          }
          drawRect(color = color, alpha = cellAlpha, topLeft = Offset(x, y), size = Size(cellW + 0.5f, cellH + 0.5f))
        }
      }
      drawRect(
        brush = Brush.radialGradient(
          listOf(Color.Transparent, pLightMagenta.copy(alpha = 0.32f * pulse)),
          center = Offset(centerX, centerY),
          radius = hypot(width, height) * 0.55f,
        ),
        topLeft = bounds.topLeft,
        size = bounds.size,
      )
    }
  }

  /** Partículas púrpuras que suben del portal. */
  fun DrawScope.drawPortalRisingParticles(bounds: Rect, timeSeconds: Float) {
    val pParticleLight = portalParticleLight()
    val pParticleMid = portalParticleMid()
    for (p in 0 until 18) {
      val progress = (timeSeconds * 0.55f + p * 0.12f) % 1f
      val py = bounds.bottom - progress * bounds.height * 1.25f
      val px = bounds.left + bounds.width * (0.10f + 0.80f * ((sin(p * 59.41f + timeSeconds * 1.2f) + 1f) * 0.5f))
      val a = (sin(progress * PI.toFloat()) * 0.90f).coerceIn(0f, 1f)
      val s = 3f + (p % 3)
      drawRect(
        color = if (p % 3 == 0) pParticleLight else pParticleMid,
        alpha = a * (if (p % 3 == 0) 0.8f else 0.6f),
        topLeft = Offset(px - s * 0.5f, py - s * 0.5f),
        size = Size(s, s),
      )
    }
  }

  /** Reflejos sutiles en el lago del valle. */
  fun DrawScope.drawSurfaceWaterRipples(bounds: Rect, phase: Float) {
    for (i in 0 until 3) {
      val y = bounds.top + (i + 0.5f) / 3f * bounds.height
      val shimmerX = bounds.left + ((phase * 0.25f + i * 0.33f) % 1f) * bounds.width
      val a = (0.15f + 0.15f * sin(phase * 1.8f + i * 1.5f)).coerceIn(0.05f, 0.30f)
      drawRect(color = WaterRipple, alpha = a, topLeft = Offset(shimmerX, y), size = Size(bounds.width * 0.15f, 2f))
    }
  }
}

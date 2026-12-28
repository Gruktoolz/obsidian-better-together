package dev.obsidianreborn.android.ui.background

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.obsidianreborn.android.ui.launcher.LaunchIntro
import dev.obsidianreborn.android.ui.launcher.introSegment
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawFogBank
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawGoldenDustMotes
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawGoldenLightWrap
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawNetherPortalInterior
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawPortalRisingParticles
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawSunHalo
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawSunRays
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawSurfaceWaterRipples
import dev.obsidianreborn.android.ui.background.AtmosphericShaders.drawWaterfallStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin

/** Color de fondo mientras las capas se preparan (tono crepuscular cálido). */
private val SceneFallback = Color(0xFF281A32)

/**
 * Fondo animado 2.5D de la pestaña "Jugar": seis capas con parallax, sol, nubes del
 * juego, niebla de valle, cascada, portal y bloom.
 *
 * Diseñado para ser barato desde Android 10:
 * - La gradación cinemática y el bloom se hornean en las capas al cargarlas
 *   ([LandscapeAssets]); no hay postprocesado por fotograma.
 * - Las capas estáticas se graban una vez; el parallax sólo cambia la traslación de su
 *   capa (lecturas diferidas en `graphicsLayer`, sin recomponer).
 * - Lo animado vive en capas propias y avanza al ritmo de [rememberLandscapeClock]
 *   (60 fps, 30 con ahorro de batería) aunque la pantalla vaya a 120 Hz.
 */
@Composable
fun DynamicLandscapeBackground(
  modifier: Modifier = Modifier,
  isVisible: Boolean = true,
  config: DynamicLandscapeConfig = remember { DynamicLandscapeConfig() },
  clockState: LandscapeClockState = rememberLandscapeClock(config = config, isVisible = isVisible),
  motionState: ParallaxMotionState = rememberParallaxMotion(config = config, clockState = clockState, isVisible = isVisible),
  characterOverlay: @Composable (BoxScope.() -> Unit)? = null,
) {
  val density = LocalDensity.current
  val context = LocalContext.current
  val assets by LandscapeAssets.state.collectAsState()
  val sceneWanted = LaunchIntro.sceneWanted
  LaunchedEffect(isVisible, sceneWanted, assets == null) {
    if (isVisible && sceneWanted && assets == null) LandscapeAssets.load(context)
  }

  val maxOffsetX = with(density) { config.maxParallaxOffsetXDp.toPx() }
  val maxOffsetY = with(density) { config.maxParallaxOffsetYDp.toPx() }
  val bleedMarginPx = with(density) { config.bleedMarginDp.toPx() }
  val scope = rememberCoroutineScope()
  val touchReturn = remember { arrayOfNulls<Job>(1) }

  fun releaseTouch() {
    touchReturn[0]?.cancel()
    val startX = motionState.touchOffsetX
    val startY = motionState.touchOffsetY
    touchReturn[0] = scope.launch {
      // Regreso amortiguado al centro: soltar el dedo nunca hace saltar la escena.
      animate(1f, 0f, animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow)) { k, _ ->
        motionState.touchOffsetX = startX * k
        motionState.touchOffsetY = startY * k
      }
    }
  }

  val introRisePx = with(density) { 1.dp.toPx() }

  // Desplazamiento de una capa leído en la fase de capa: mover el dedo o el teléfono
  // sólo retraslada nodos ya grabados. [from]..[to] es su tramo de la aparición
  // (LaunchIntro.reveal): se funde y sube [riseDp] hasta su sitio.
  fun Modifier.parallax(depth: Float, from: Float, to: Float, riseDp: Float = 0f): Modifier = graphicsLayer {
    val o = motionState.calculateLayerPixelOffset(depth, maxOffsetX, maxOffsetY, clockState.idleHarmonicSway)
    val k = introSegment(LaunchIntro.reveal, from, to)
    translationX = o.x
    translationY = o.y + (1f - k) * riseDp * introRisePx
    alpha = k
    // La transparencia se aplica a cada operación de dibujo: sin búfer intermedio de
    // pantalla completa por capa durante la aparición.
    compositingStrategy = CompositingStrategy.ModulateAlpha
  }

  // El color de base sólo se pinta mientras la escena aparece: después sería un relleno
  // de pantalla completa oculto en cada fotograma.
  BoxWithConstraints(modifier = modifier.fillMaxSize().drawBehind { if (LaunchIntro.reveal < 1f) drawRect(SceneFallback) }) {
    // Escala de sangrado: la capa más rápida (factor 1.0) al desplazamiento máximo nunca
    // deja ver el borde. Dentro de la caja escalada el desplazamiento también se escala:
    // escala ≥ 1 / (1 − 2·(desplazamiento + margen) / lado).
    val widthPx = constraints.maxWidth.toFloat()
    val heightPx = constraints.maxHeight.toFloat()
    fun needed(offset: Float, side: Float): Float {
      if (side <= 0f || side == Float.POSITIVE_INFINITY) return 1f
      val fraction = (2f * (offset + bleedMarginPx) / side).coerceAtMost(0.5f)
      return 1f / (1f - fraction)
    }
    val bleedScale = maxOf(config.safetyBleedScale, needed(maxOffsetX, widthPx), needed(maxOffsetY, heightPx))
    val layers = assets

    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
          scaleX = bleedScale
          scaleY = bleedScale
        }
        .pointerInput(isVisible) {
          if (!isVisible) return@pointerInput
          detectDragGestures(
            onDragStart = { touchReturn[0]?.cancel() },
            onDrag = { change, dragAmount ->
              change.consume()
              motionState.touchOffsetX = (motionState.touchOffsetX + dragAmount.x / 500f).coerceIn(-0.5f, 0.5f)
              motionState.touchOffsetY = (motionState.touchOffsetY + dragAmount.y / 500f).coerceIn(-0.5f, 0.5f)
            },
            onDragEnd = { releaseTouch() },
            onDragCancel = { releaseTouch() },
          )
        },
    ) {
      if (layers != null) {
        // 0. Cielo (estático) y sol.
        Canvas(Modifier.fillMaxSize().parallax(config.skyParallaxFactor, SKY_FROM, SKY_TO)) { drawLayer(layers.sky) }
        Canvas(Modifier.fillMaxSize().parallax(config.skyParallaxFactor, SUN_FROM, SUN_TO)) {
          drawSunHalo(
            sunCenter = Offset(size.width * config.sunNormalizedX, size.height * config.sunNormalizedY),
            baseRadius = config.sunBaseRadiusDp.toPx(),
            pulseFactor = sin(clockState.sunGlowPhase) * config.sunPulseIntensity,
          )
        }

        // 0.5 Nubes del juego (misma lógica que clouds.rs), niveladas con el obsidiante.
        Canvas(Modifier.fillMaxSize().parallax(config.cloudsParallaxFactor, SUN_FROM, SUN_TO)) {
          val t = clockState.timeSeconds * config.cloudsSpeedMultiplier
          drawIntoCanvas { canvas ->
            layers.clouds.draw(
              canvas = canvas.nativeCanvas,
              width = size.width,
              height = size.height,
              obsidianY = size.height * config.obsidianNormalizedY,
              sunX = size.width * config.sunNormalizedX,
              sunY = size.height * config.sunNormalizedY,
              timeSeconds = t,
            )
          }
        }

        // 1. Cordillera lejana (estática), rayos crepusculares y niebla luminosa del valle.
        Canvas(Modifier.fillMaxSize().parallax(config.mountainsFarParallaxFactor, FAR_FROM, FAR_TO, 10f)) { drawLayer(layers.mountainsFar) }
        Canvas(Modifier.fillMaxSize().parallax(config.mountainsFarParallaxFactor, SUN_FROM, SUN_TO)) {
          drawSunRays(
            sunCenter = Offset(size.width * config.sunNormalizedX, size.height * config.sunNormalizedY),
            timeSeconds = clockState.timeSeconds,
          )
        }
        Canvas(Modifier.fillMaxSize().parallax(config.mountainsFarParallaxFactor, FOG_FROM, FOG_TO, 10f)) {
          val t = clockState.timeSeconds
          drawFogBank(
            texture = layers.fogFar,
            top = size.height * config.fogFarTopNorm,
            height = size.height * config.fogFarHeightNorm,
            tileWidth = size.width * 1.25f,
            drift = t * size.width * config.fogFarDriftNorm,
            alpha = config.fogFarAlpha,
            blendMode = BlendMode.Screen,
          )
        }

        // 2. Valle, acantilados y cascada (estáticos).
        Canvas(Modifier.fillMaxSize().parallax(config.midgroundParallaxFactor, MID_FROM, MID_TO, 12f)) {
          drawLayer(layers.midground)
          drawLayer(layers.waterfall)
        }
        // 2.5 Agua animada: reflejos del lago y chorro con vapor.
        Canvas(Modifier.fillMaxSize().parallax(config.waterfallParallaxFactor, MID_FROM, MID_TO, 12f)) {
          drawSurfaceWaterRipples(bounds = config.surfaceWaterBoundsNorm.scaled(size.width, size.height), phase = clockState.surfaceWaterPhase)
          drawWaterfallStream(
            bounds = config.waterfallMainBoundsNorm.scaled(size.width, size.height),
            flowOffset = clockState.waterfallFlowOffset,
            timeSeconds = clockState.timeSeconds,
          )
        }

        // 3. Portal: vórtice, marco estático encima y partículas.
        val portalNorm = config.portalBoundsNorm
        Canvas(Modifier.fillMaxSize().parallax(config.ruinsPortalParallaxFactor, MID_FROM, MID_TO, 12f)) {
          drawNetherPortalInterior(portalNorm.scaled(size.width, size.height), clockState.portalPhase, clockState.timeSeconds)
        }
        Canvas(Modifier.fillMaxSize().parallax(config.ruinsPortalParallaxFactor, MID_FROM, MID_TO, 12f)) {
          drawLayer(layers.ruinsPortal)
          drawLayer(layers.bloom, BlendMode.Screen)
        }
        Canvas(Modifier.fillMaxSize().parallax(config.ruinsPortalParallaxFactor, MID_FROM, MID_TO, 12f)) {
          drawPortalRisingParticles(portalNorm.scaled(size.width, size.height), clockState.timeSeconds)
        }

        // 4. Niebla del valle y motas doradas flotantes al atardecer.
        Canvas(Modifier.fillMaxSize().parallax(config.valleyFogParallaxFactor, FOG_FROM, FOG_TO)) {
          val t = clockState.timeSeconds
          drawFogBank(
            texture = layers.fogValley,
            top = size.height * config.fogValleyTopNorm,
            height = size.height * config.fogValleyHeightNorm,
            tileWidth = size.width * 1.4f,
            drift = t * size.width * config.fogValleyDriftNorm,
            alpha = config.fogValleyAlpha,
          )
          drawFogBank(
            texture = layers.fogValleyDetail,
            top = size.height * (config.fogValleyTopNorm + config.fogValleyHeightNorm * 0.25f),
            height = size.height * config.fogValleyHeightNorm * 0.7f,
            tileWidth = size.width * 0.95f,
            drift = -t * size.width * config.fogValleyDriftNorm * 1.6f,
            alpha = config.fogValleyDetailAlpha * (0.85f + 0.15f * sin(t * 0.3f)),
            blendMode = BlendMode.Screen,
          )
          drawGoldenDustMotes(timeSeconds = t)
        }
      }

      // 5. Primer plano y personaje, amarrados a la colina.
      Box(Modifier.fillMaxSize().parallax(config.foregroundParallaxFactor, GROUND_FROM, GROUND_TO, 28f)) {
        if (layers != null) {
          Canvas(Modifier.fillMaxSize()) { drawLayer(layers.foreground) }
        }
        if (characterOverlay != null) {
          // El personaje entra después del suelo: sube un poco y crece desde los pies.
          Box(
            Modifier.fillMaxSize().graphicsLayer {
              val k = introSegment(LaunchIntro.reveal, CHARACTER_FROM, CHARACTER_TO)
              alpha = k
              translationY = (1f - k) * 16f * introRisePx
              scaleX = 0.94f + 0.06f * k
              scaleY = scaleX
              transformOrigin = TransformOrigin(0.5f, 0.86f)
              compositingStrategy = CompositingStrategy.ModulateAlpha
            },
          ) { characterOverlay(this) }
        }
      }

      if (layers != null) {
        // 6. Envoltura de luz cálida sobre la escena completa.
        Canvas(Modifier.fillMaxSize().parallax(config.skyParallaxFactor, SUN_FROM, SUN_TO)) {
          drawGoldenLightWrap(Offset(size.width * config.sunNormalizedX, size.height * config.sunNormalizedY))
        }
      }
    }
  }
}

// Aparición: primero el suelo, luego el personaje y después el mundo de atrás hacia delante.
private const val GROUND_FROM = 0.00f
private const val GROUND_TO = 0.30f
private const val CHARACTER_FROM = 0.18f
private const val CHARACTER_TO = 0.48f
private const val SKY_FROM = 0.30f
private const val SKY_TO = 0.62f
private const val SUN_FROM = 0.38f
private const val SUN_TO = 0.72f
private const val FAR_FROM = 0.45f
private const val FAR_TO = 0.78f
private const val MID_FROM = 0.55f
private const val MID_TO = 0.88f
private const val FOG_FROM = 0.68f
private const val FOG_TO = 1.00f

private fun Rect.scaled(w: Float, h: Float) = Rect(left * w, top * h, right * w, bottom * h)

private fun DrawScope.drawLayer(layer: LandscapeAssets.LayerImage, blendMode: BlendMode = BlendMode.SrcOver) {
  val left = (layer.left * size.width).roundToInt()
  val top = (layer.top * size.height).roundToInt()
  val right = (layer.right * size.width).roundToInt()
  val bottom = (layer.bottom * size.height).roundToInt()
  drawImage(
    image = layer.image,
    srcOffset = IntOffset.Zero,
    srcSize = IntSize(layer.image.width, layer.image.height),
    dstOffset = IntOffset(left, top),
    dstSize = IntSize(right - left, bottom - top),
    blendMode = blendMode,
    filterQuality = FilterQuality.Low,
  )
}

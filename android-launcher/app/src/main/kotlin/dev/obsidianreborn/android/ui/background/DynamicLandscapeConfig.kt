package dev.obsidianreborn.android.ui.background

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Configuración centralizada del fondo dinámico 2.5D con parallax y efectos ambientales.
 * Define velocidades, intensidades, coordenadas normalizadas de máscaras y pesos de profundidad
 * para las 6 capas canónicas 1916x821.
 */
data class DynamicLandscapeConfig(
  // Factores de profundidad: crecen estrictamente de atrás hacia delante para que
  // ninguna capa lejana se mueva más que una cercana (las capas nunca se cruzan).
  val skyParallaxFactor: Float = 0.04f,
  val cloudsParallaxFactor: Float = 0.08f,
  val mountainsFarParallaxFactor: Float = 0.18f,
  val midgroundParallaxFactor: Float = 0.38f,
  val waterfallParallaxFactor: Float = 0.38f,
  val ruinsPortalParallaxFactor: Float = 0.38f,
  val valleyFogParallaxFactor: Float = 0.62f,
  val foregroundParallaxFactor: Float = 1.00f,

  // Límites máximos de desplazamiento por parallax contenidos para no romper bordes
  val maxParallaxOffsetXDp: Dp = 26.dp,
  val maxParallaxOffsetYDp: Dp = 14.dp,

  // Escala mínima de sangrado. La escala real se calcula para cubrir siempre el
  // desplazamiento máximo más [bleedMarginDp] en cada borde.
  val safetyBleedScale: Float = 1.15f,
  val bleedMarginDp: Dp = 8.dp,

  // Sol — sobre el brillo rosado pintado en bg_play_layer_sky (x≈0.345) y sobre el
  // valle de la cordillera lejana, como en la referencia de composición.
  // Más bajo: el borde inferior del disco queda tras la cresta lejana (y≈0.524 en x 0.35).
  val sunNormalizedX: Float = 0.350f,
  val sunNormalizedY: Float = 0.505f,
  val sunBaseRadiusDp: Dp = 34.dp,
  val sunPulseSpeed: Float = 0.12f,
  val sunPulseIntensity: Float = 0.03f,

  // Obsidiante de la escena (línea del brillo pintado del cielo): nivel de la cámara de las nubes.
  val obsidianNormalizedY: Float = 0.53f,
  // Las nubes usan la deriva de vanilla (0.03 bloques/tick) multiplicada por este factor.
  val cloudsSpeedMultiplier: Float = 2.5f,

  // Niebla cálida Golden Hour: añade profundidad luminosa sin lavar el contraste.
  val fogFarTopNorm: Float = 0.40f,
  val fogFarHeightNorm: Float = 0.19f,
  val fogFarDriftNorm: Float = 0.006f,
  val fogFarAlpha: Float = 0.44f,
  val fogValleyTopNorm: Float = 0.49f,
  val fogValleyHeightNorm: Float = 0.25f,
  val fogValleyDriftNorm: Float = 0.010f,
  val fogValleyAlpha: Float = 0.36f,
  val fogValleyDetailAlpha: Float = 0.30f,

  // Cascada principal: chorro animado desde la hendidura del acantilado (y≈0.399) al lago.
  val waterfallMainBoundsNorm: Rect = Rect(
    left = 0.6837f,
    top = 0.3990f,
    right = 0.7176f,
    bottom = 0.6120f,
  ),
  val waterfallFlowSpeed: Float = 2.0f,

  // Portal de Obsidiana — Vórtice interior ajustado exactamente al vano del portal (1916x821)
  val portalBoundsNorm: Rect = Rect(
    left = 0.7792f,
    top = 0.4994f,
    right = 0.8001f,
    bottom = 0.6297f,
  ),
  val portalVortexSpeed: Float = 2.4f,

  // Agua superficial del valle
  val surfaceWaterBoundsNorm: Rect = Rect(
    left = 0.52f,
    top = 0.62f,
    right = 0.62f,
    bottom = 0.72f,
  ),
  val surfaceWaterRippleSpeed: Float = 1.0f,

  // Giroscopio / Sensores y Toque táctil (estabilizado y seguro para no romper el encuadre)
  val gyroWeight: Float = 1.0f,
  val touchWeight: Float = 1.0f,
  val sensorDamping: Float = 0.12f,
  val sensorMaxTiltAngleDegrees: Float = 14f,
  val idleHarmonicAmplitudeDp: Dp = 3.dp,
  val idleHarmonicPeriodSeconds: Float = 8.0f,
)

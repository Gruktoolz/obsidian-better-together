package dev.obsidianreborn.android.ui.background

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs

/**
 * Estado estabilizado de movimiento de paralaje en coordenadas normalizadas [-1.0 .. 1.0].
 */
@Stable
class ParallaxMotionState(
  val config: DynamicLandscapeConfig,
) {
  // Inclinación normalizada [-1.0 .. 1.0]. No son estado de Compose a propósito: el
  // sensor llega a ~50 Hz desfasado del reloj y cada escritura forzaría un fotograma
  // extra. Las capas los leen cuando el reloj avanza (cada fotograma del fondo).
  var normalizedX = 0f
    internal set
  var normalizedY = 0f
    internal set

  /** Indica si se están recibiendo lecturas de giroscopio o acelerómetro reales */
  var hasHardwareSensor by mutableStateOf(false)
    internal set

  /** Offset adicional inducido por arrastre táctil manual */
  var touchOffsetX by mutableFloatStateOf(0f)
    internal set
  var touchOffsetY by mutableFloatStateOf(0f)
    internal set

  /**
   * Calcula el desplazamiento en píxeles para una capa con factor de profundidad dado.
   * [depthFactor] = 0.0 (estático) a 1.0 (máximo desplazamiento).
   * Combina giroscopio físico en menor medida con arrastre táctil manual.
   */
  fun calculateLayerPixelOffset(
    depthFactor: Float,
    maxOffsetXPixels: Float,
    maxOffsetYPixels: Float,
    idleSway: Float = 0f,
  ): Offset {
    val gyroFactor = config.gyroWeight
    val touchFactor = config.touchWeight
    val sensorX = if (hasHardwareSensor) (normalizedX * gyroFactor + idleSway * 0.15f) else idleSway * 0.35f
    val sensorY = if (hasHardwareSensor) normalizedY * gyroFactor else 0f

    val rawX = sensorX + touchOffsetX * touchFactor
    val rawY = sensorY + touchOffsetY * touchFactor
    val effectiveNormX = if (rawX.isFinite()) rawX.coerceIn(-1.0f, 1.0f) else 0f
    val effectiveNormY = if (rawY.isFinite()) rawY.coerceIn(-1.0f, 1.0f) else 0f

    return Offset(
      x = effectiveNormX * maxOffsetXPixels * depthFactor,
      y = effectiveNormY * maxOffsetYPixels * depthFactor,
    )
  }
}

/**
 * Controlador de movimiento para parallax reactivo a giroscopio, acelerómetro y toque,
 * con suavizado estabilizado y fallback a oscilación armónica.
 */
@Composable
fun rememberParallaxMotion(
  config: DynamicLandscapeConfig = DynamicLandscapeConfig(),
  clockState: LandscapeClockState,
  isVisible: Boolean = true,
): ParallaxMotionState {
  val context = LocalContext.current
  val density = LocalDensity.current
  val motionState = remember(config) { ParallaxMotionState(config) }
  val powerSave by rememberPowerSaveMode()

  // Registro de sensores de hardware con ciclo de vida vinculado a visibilidad. Con ahorro
  // de batería no se usa el sensor: queda la oscilación de reposo.
  DisposableEffect(context, isVisible, powerSave) {
    if (!isVisible || powerSave) {
      motionState.hasHardwareSensor = false
      return@DisposableEffect onDispose {}
    }

    val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    if (sensorManager == null) {
      motionState.hasHardwareSensor = false
      return@DisposableEffect onDispose {}
    }

    // Game Rotation Vector primero: no usa el magnetómetro, gasta menos y no deriva con imanes.
    val targetSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
      ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
      ?: sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
      ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    if (targetSensor == null) {
      motionState.hasHardwareSensor = false
      return@DisposableEffect onDispose {}
    }

    // La pantalla se resuelve una vez, no en cada lectura del sensor (~50 por segundo).
    val display = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
      context.display
    } else {
      @Suppress("DEPRECATION")
      (context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager)?.defaultDisplay
    }
    val rotationMatrix = FloatArray(9)
    val orientationAngles = FloatArray(3)
    val landscapeMatrix = FloatArray(9)
    var smoothedPitch = 0f
    var smoothedRoll = 0f
    var calibratedPitch = Float.NaN
    var calibratedRoll = Float.NaN
    var lastRotation = -1

    val listener = object : SensorEventListener {
      override fun onSensorChanged(event: SensorEvent) {
        // Una lectura no finita (sensor recién despertado) nunca debe llegar a las capas.
        for (v in event.values) {
          if (!v.isFinite()) return
        }
        motionState.hasHardwareSensor = true
        val damping = config.sensorDamping

        val displayRotation = display?.rotation ?: android.view.Surface.ROTATION_90

        // Al voltear el teléfono (90° ↔ 270°) los ejes cambian de signo: se recalibra el
        // punto neutro en lugar de dejar que la escena salte al extremo opuesto.
        if (displayRotation != lastRotation) {
          lastRotation = displayRotation
          calibratedPitch = Float.NaN
          calibratedRoll = Float.NaN
          smoothedPitch = 0f
          smoothedRoll = 0f
        }

        val isRotationVector = event.sensor.type == Sensor.TYPE_ROTATION_VECTOR ||
          event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR

        if (isRotationVector) {
          SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)

          // Remapear dinámicamente según la rotación de pantalla apaisada
          if (displayRotation == android.view.Surface.ROTATION_270) {
            SensorManager.remapCoordinateSystem(
              rotationMatrix,
              SensorManager.AXIS_MINUS_Y,
              SensorManager.AXIS_X,
              landscapeMatrix,
            )
          } else {
            // ROTATION_90 estándar
            SensorManager.remapCoordinateSystem(
              rotationMatrix,
              SensorManager.AXIS_Y,
              SensorManager.AXIS_MINUS_X,
              landscapeMatrix,
            )
          }

          SensorManager.getOrientation(landscapeMatrix, orientationAngles)
          val rawPitchDegrees = Math.toDegrees(orientationAngles[1].toDouble()).toFloat()
          val rawRollDegrees = Math.toDegrees(orientationAngles[2].toDouble()).toFloat()

          // Calibración adaptativa en tiempo real de punto cero según la posición en que sostiene el móvil
          if (calibratedPitch.isNaN()) calibratedPitch = rawPitchDegrees
          if (calibratedRoll.isNaN()) calibratedRoll = rawRollDegrees

          // Deriva lenta de punto neutral para evitar bloqueos
          calibratedPitch += (rawPitchDegrees - calibratedPitch) * 0.002f
          calibratedRoll += (rawRollDegrees - calibratedRoll) * 0.002f

          val deltaPitch = rawPitchDegrees - calibratedPitch
          val deltaRoll = rawRollDegrees - calibratedRoll

          smoothedPitch += (deltaPitch - smoothedPitch) * damping
          smoothedRoll += (deltaRoll - smoothedRoll) * damping

          val maxDeg = config.sensorMaxTiltAngleDegrees
          motionState.normalizedX = (smoothedRoll / maxDeg).coerceIn(-0.70f, 0.70f)
          motionState.normalizedY = (smoothedPitch / maxDeg).coerceIn(-0.70f, 0.70f)
        } else {
          // Acelerómetro o Gravedad
          val ax = event.values[0]
          val ay = event.values[1]
          val rawX = if (displayRotation == android.view.Surface.ROTATION_270) ay else -ay
          val rawY = ax - 6.0f
          smoothedRoll += (rawX - smoothedRoll) * damping
          smoothedPitch += (rawY - smoothedPitch) * damping

          motionState.normalizedX = (smoothedRoll / 3.0f).coerceIn(-0.70f, 0.70f)
          motionState.normalizedY = (smoothedPitch / 3.0f).coerceIn(-0.70f, 0.70f)
        }
      }

      override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    sensorManager.registerListener(
      listener,
      targetSensor,
      SensorManager.SENSOR_DELAY_GAME,
    )

    onDispose {
      sensorManager.unregisterListener(listener)
    }
  }

  return motionState
}

package dev.obsidianreborn.android.ui.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.sin

/**
 * Estado que mantiene la referencia temporal unificada para todas las animaciones del fondo.
 * El sol, la niebla, la cascada y el portal leen de este reloj común escalado con
 * sus respectivas frecuencias e intensidades.
 */
@Stable
class LandscapeClockState(
  val config: DynamicLandscapeConfig = DynamicLandscapeConfig(),
) {
  /** Tiempo transcurrido continuo en segundos desde que el fondo es visible. */
  var timeSeconds by mutableFloatStateOf(0f)
    internal set

  /** Fase de pulsación suave del sol (en radianes). */
  val sunGlowPhase: Float
    get() = (timeSeconds * config.sunPulseSpeed * 2f * PI.toFloat())

  /** Offset continuo para el flujo descendente de agua de la cascada [0..1). */
  val waterfallFlowOffset: Float
    get() = (timeSeconds * config.waterfallFlowSpeed) % 1.0f

  /** Fase para el vórtice y ondulación luminosa del portal de obsidiana. */
  val portalPhase: Float
    get() = timeSeconds * config.portalVortexSpeed

  /** Fase de ondulaciones de agua superficial en el lago del valle. */
  val surfaceWaterPhase: Float
    get() = timeSeconds * config.surfaceWaterRippleSpeed

  /** Oscilación armónica de reposo cuando no hay giroscopio o movimiento físico. */
  val idleHarmonicSway: Float
    get() = sin(timeSeconds * (2f * PI.toFloat() / config.idleHarmonicPeriodSeconds))
}

/**
 * Limita a qué ritmo avanza una animación aunque la pantalla vaya a 90/120 Hz: si no se
 * cambia el estado en un vsync, Compose no dibuja ese fotograma y la GPU descansa.
 * El tiempo acumulado no se pierde, así que la velocidad aparente no cambia.
 */
class FramePacer {
  private var last = 0L
  private var pending = 0f

  /** Segundos a avanzar en este vsync, o -1 si debe saltarse. */
  fun advance(frameNanos: Long, targetFps: Int): Float {
    if (last == 0L) {
      last = frameNanos
      return 0f
    }
    pending += ((frameNanos - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
    last = frameNanos
    if (targetFps < FULL_RATE && !SharedVsync.isTick(frameNanos, targetFps)) return -1f
    val out = pending.coerceAtMost(0.05f)
    pending = 0f
    return out
  }

  companion object {
    /** Pedir este ritmo equivale a "cada vsync". */
    const val FULL_RATE = 1000
  }
}

/**
 * Decide una vez por vsync y por ritmo si toca fotograma. Todos los relojes al mismo
 * ritmo (fondo y personaje) avanzan en el mismo vsync: si cada uno eligiera por su cuenta
 * podrían alternarse y volver a forzar 120 Hz entre los dos.
 */
private object SharedVsync {
  private class Slot(val fps: Int) {
    var frame = 0L
    var tick = false
    var lastTick = 0L
    var prevFrame = 0L
    var vsync = 1f / 60f
  }

  private val slots = ArrayList<Slot>(2)

  fun isTick(frameNanos: Long, fps: Int): Boolean {
    val slot = slots.firstOrNull { it.fps == fps } ?: Slot(fps).also { slots.add(it) }
    if (slot.frame == frameNanos) return slot.tick
    if (slot.prevFrame != 0L) {
      val dt = ((frameNanos - slot.prevFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
      slot.vsync += (dt - slot.vsync) * 0.1f
    }
    slot.prevFrame = frameNanos
    slot.frame = frameNanos
    val since = (frameNanos - slot.lastTick) / 1_000_000_000f
    slot.tick = slot.lastTick == 0L || since + slot.vsync * 0.5f >= 1f / fps
    if (slot.tick) slot.lastTick = frameNanos
    return slot.tick
  }
}

/** Ritmo del fondo: 60 fps; 30 con ahorro de batería. */
fun backgroundFps(powerSave: Boolean): Int = if (powerSave) 30 else 60

/** Ahorro de batería del sistema, actualizado cuando el usuario lo cambia. */
@Composable
fun rememberPowerSaveMode(): State<Boolean> {
  val context = LocalContext.current.applicationContext
  val state = remember {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    mutableStateOf(pm?.isPowerSaveMode == true)
  }
  DisposableEffect(context) {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(c: Context?, intent: Intent?) {
        state.value = pm?.isPowerSaveMode == true
      }
    }
    ContextCompat.registerReceiver(
      context,
      receiver,
      IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    onDispose { context.unregisterReceiver(receiver) }
  }
  return state
}

/**
 * Recuerda y conduce el reloj compartido de animaciones de fondo.
 * Se pausa completamente cuando [isVisible] es false para reducir el consumo a 0.
 */
@Composable
fun rememberLandscapeClock(
  config: DynamicLandscapeConfig = DynamicLandscapeConfig(),
  isVisible: Boolean = true,
): LandscapeClockState {
  val clockState = remember(config) { LandscapeClockState(config) }
  val powerSave by rememberPowerSaveMode()
  val fps by rememberUpdatedState(backgroundFps(powerSave))

  LaunchedEffect(isVisible) {
    if (!isVisible) return@LaunchedEffect
    val pacer = FramePacer()
    while (true) {
      withFrameNanos { frameNanos ->
        val dt = pacer.advance(frameNanos, fps)
        if (dt > 0f) clockState.timeSeconds += dt
      }
    }
  }

  return clockState
}

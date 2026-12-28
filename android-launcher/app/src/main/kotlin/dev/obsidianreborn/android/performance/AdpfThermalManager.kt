package dev.obsidianreborn.android.performance

import android.content.Context
import android.os.Build
import android.os.PowerManager
import dev.obsidianreborn.android.NativeBridge
import dev.obsidianreborn.android.diagnostics.Diagnostics

/**
 * Opt-in manager for Android Dynamic Performance Framework (ADPF) and device thermal status.
 * Preserves safe baseline behavior when hardware or OEM drivers do not support ADPF.
 */
class AdpfThermalManager(private val context: Context) {
  private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
  private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
  private var hintSession: Any? = null // PerformanceHintManager.Session on API 31+
  private var running = false

  var adpfEnabled: Boolean = false
  var currentThermalStatus: Int = PowerManager.THERMAL_STATUS_NONE
    private set

  fun start() {
    if (running) return
    running = true

    // Thermal status listener (available since Android 10 / API 29)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
      val listener = PowerManager.OnThermalStatusChangedListener { status ->
        currentThermalStatus = status
        Diagnostics.record("thermal_status_changed", "status=$status (${thermalStatusLabel(status)})")
        NativeBridge.reportThermalStatus(status)
      }
      thermalListener = listener
      try {
        powerManager.addThermalStatusListener(listener)
        currentThermalStatus = powerManager.currentThermalStatus
        NativeBridge.reportThermalStatus(currentThermalStatus)
      } catch (e: Exception) {
        Diagnostics.record("thermal_listener_error", e.message.orEmpty())
      }
    }

    // ADPF PerformanceHintManager (API 31+) - strictly opt-in
    if (adpfEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      initAdpfHintSession()
    }
  }

  fun stop() {
    if (!running) return
    running = false

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
      thermalListener?.let {
        try {
          powerManager.removeThermalStatusListener(it)
        } catch (_: Exception) {}
      }
      thermalListener = null
    }

    closeAdpfHintSession()
  }

  private fun initAdpfHintSession() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    try {
      val hintManager = context.getSystemService(android.os.PerformanceHintManager::class.java) ?: return
      val session = hintManager.createHintSession(intArrayOf(android.os.Process.myTid()), 16_666_666L)
      hintSession = session
      Diagnostics.record("adpf_hint_session_created")
    } catch (e: Exception) {
      Diagnostics.record("adpf_init_skipped", "ADPF not available on this driver: ${e.message}")
      hintSession = null
    }
  }

  fun reportFrameWorkDuration(actualNanos: Long) {
    if (!running || !adpfEnabled || actualNanos <= 0) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      (hintSession as? android.os.PerformanceHintManager.Session)?.let { session ->
        try {
          session.reportActualWorkDuration(actualNanos)
        } catch (_: Exception) {}
      }
    }
  }

  private fun closeAdpfHintSession() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      (hintSession as? android.os.PerformanceHintManager.Session)?.let {
        try {
          it.close()
        } catch (_: Exception) {}
      }
    }
    hintSession = null
  }

  companion object {
    fun thermalStatusLabel(status: Int): String = when (status) {
      PowerManager.THERMAL_STATUS_NONE -> "normal"
      PowerManager.THERMAL_STATUS_LIGHT -> "light_throttling"
      PowerManager.THERMAL_STATUS_MODERATE -> "moderate_throttling"
      PowerManager.THERMAL_STATUS_SEVERE -> "severe_throttling"
      PowerManager.THERMAL_STATUS_CRITICAL -> "critical_throttling"
      PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
      PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
      else -> "unknown($status)"
    }
  }
}

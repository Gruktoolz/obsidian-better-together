package dev.obsidianreborn.android.diagnostics

import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.AtomicFile
import dev.obsidianreborn.android.storage.GameInstanceStore
import java.io.File
import org.json.JSONObject

/** One durable compatibility choice per installation/instance; never relaunches the game itself. */
object GraphicsStartupRecovery {
  const val STARTUP_FILE = "diagnostics/graphics-startup.json"
  private const val POLICY_FILE = "diagnostics/graphics-recovery.json"

  internal fun read(file: File): JSONObject? = runCatching {
    if (file.length() > 64 * 1024 || File(file.path + ".bak").length() > 64 * 1024) return null
    val bytes = AtomicFile(file).openRead().use { stream ->
      val buffer = ByteArray(64 * 1024 + 1)
      var count = 0
      while (count < buffer.size) {
        val read = stream.read(buffer, count, buffer.size - count)
        if (read < 0) break
        if (read == 0) return null
        count += read
      }
      if (count > 64 * 1024) return null
      buffer.copyOf(count)
    }
    JSONObject(bytes.toString(Charsets.UTF_8))
  }.getOrNull()

  internal fun write(file: File, json: JSONObject) {
    file.parentFile?.mkdirs()
    val atomic = AtomicFile(file)
    val stream = atomic.startWrite()
    try {
      stream.write(json.toString().toByteArray(Charsets.UTF_8))
      atomic.finishWrite(stream)
    } catch (error: Throwable) {
      atomic.failWrite(stream)
      throw error
    }
  }

  fun prepare(context: Context, attempt: PlayAttempt): Boolean {
    val home = GameInstanceStore.home(context, attempt.instanceId)
    val options = File(home, "obsidian-graphics.txt")
    val requested = if (options.isFile && options.length() <= 256 * 1024) {
      options.useLines { lines -> lines.lastOrNull { it.startsWith("graphicsApi:") }
        ?.substringAfter(':')?.trim()?.lowercase(java.util.Locale.ROOT) ?: "auto" }
    } else "auto"
    val policy = read(File(home, POLICY_FILE))
    val forceGles = requested == "auto" && policy?.optBoolean("enabled") == true &&
      policy.optString("fingerprint") == Build.FINGERPRINT
    write(File(home, STARTUP_FILE), JSONObject()
      .put("schema", 1).put("attempt_id", attempt.id)
      .put("requested_api", requested).put("force_gles", forceGles)
      .put("fingerprint", Build.FINGERPRINT).put("started_at_ms", attempt.startedEpochMs)
      .put("ready", false).put("stage", "requested"))
    return forceGles
  }

  internal fun eligible(attempt: PlayAttempt, marker: JSONObject, exit: Diagnostics.CorrelatedExit): Boolean {
    if (!exit.correlated || exit.reasonCode != ApplicationExitInfo.REASON_CRASH_NATIVE ||
      attempt.gamePid == null || exit.pid != attempt.gamePid ||
      exit.processName != attempt.gameProcessName ||
      exit.timestampMs == null || exit.timestampMs < attempt.startedEpochMs) return false
    if (marker.optInt("schema") != 1 || marker.optString("attempt_id") != attempt.id ||
      marker.optInt("process_id") != attempt.gamePid || marker.optBoolean("ready") ||
      marker.optString("requested_api") != "auto" || marker.optBoolean("force_gles") ||
      marker.optString("backend") != "Vulkan") return false
    val vulkanTrace = exit.traceSummary?.crashingThread?.frames.orEmpty().take(8).any {
      it.libraryName.contains("vulkan", ignoreCase = true) ||
        it.functionName.contains("QueueSubmit", ignoreCase = true)
    }
    // With no tombstone, only a signal during the first actual submission/presentation qualifies.
    val submitting = marker.optString("stage") in setOf("submitting", "presenting")
    return vulkanTrace || (exit.status == 11 && submitting)
  }

  /**
   * Whether the Vulkan GPU the game recorded in `vulkan-gpu` is a Mali-G57 (G57 and G57 MC2).
   * In 575 user reports the native SIGSEGV happened only there (11 of 13, ~5% of those phones; none
   * on the other 12 GPU models), so it is a driver fault of that family, not of the game in general.
   */
  internal fun isMaliG57(gpu: String) = gpu.contains("mali-g57", ignoreCase = true)

  /**
   * The game died of a native SIGSEGV on a Mali-G57: writes `vulkan-failed` in the game's folder,
   * the same marker the game writes after a Rust panic, so the next start uses OpenGL ES (only
   * with the automatic API; a manual choice is respected, and an update removes the marker).
   * Null when the exit is not such a crash, so the other 95% of those phones keep Vulkan.
   */
  internal fun markMaliNativeCrash(context: Context, attempt: PlayAttempt, exit: Diagnostics.CorrelatedExit): String? {
    if (!exit.correlated || exit.reasonCode != ApplicationExitInfo.REASON_CRASH_NATIVE || exit.status != 11 ||
      attempt.gamePid == null || exit.pid != attempt.gamePid || exit.processName != attempt.gameProcessName ||
      exit.timestampMs == null || exit.timestampMs < attempt.startedEpochMs) return null
    val home = GameInstanceStore.home(context, attempt.instanceId)
    val gpu = runCatching { File(home, "vulkan-gpu").readText().trim() }.getOrNull() ?: return null
    if (!isMaliG57(gpu)) return null
    File(home, "vulkan-failed").writeText("native crash (SIGSEGV) on $gpu")
    return "vulkan_failed_marker_written"
  }

  fun recordFailure(context: Context, attempt: PlayAttempt, exit: Diagnostics.CorrelatedExit): String {
    val startup = recordStartupFailure(context, attempt, exit)
    return if (startup == "gles_prepared_for_next_play") startup
    else markMaliNativeCrash(context, attempt, exit) ?: startup
  }

  private fun recordStartupFailure(context: Context, attempt: PlayAttempt, exit: Diagnostics.CorrelatedExit): String {
    val home = GameInstanceStore.home(context, attempt.instanceId)
    val marker = read(File(home, STARTUP_FILE)) ?: return "no_startup_evidence"
    if (!eligible(attempt, marker, exit)) return "not_eligible"
    if (marker.optString("fingerprint") != Build.FINGERPRINT) return "device_changed"
    val previous = read(File(home, POLICY_FILE))
    if (previous?.optString("failed_attempt_id") == attempt.id) return "already_prepared"
    write(File(home, POLICY_FILE), JSONObject().put("schema", 1).put("enabled", true)
      .put("fingerprint", Build.FINGERPRINT).put("driver", marker.optString("driver"))
      .put("failed_attempt_id", attempt.id).put("failed_pid", exit.pid)
      .put("failed_at_ms", exit.timestampMs).put("reason", "native_vulkan_startup_crash"))
    return "gles_prepared_for_next_play"
  }
}

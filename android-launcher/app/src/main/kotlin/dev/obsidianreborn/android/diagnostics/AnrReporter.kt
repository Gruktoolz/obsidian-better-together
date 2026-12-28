package dev.obsidianreborn.android.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/**
 * Obsidian (module `sin-aviso-anr`): every "Obsidian is not responding" documents itself. Android keeps the
 * reason, the process (launcher or `:game`) and the stack traces of the last ANRs; at each launcher start the new
 * ones are written to the diagnostics as `anr_exit` events with the main thread's stack, so the causes can be
 * grouped (`obsidian/anr_resumen.py`) without anyone writing them down.
 */
object AnrReporter {
  private const val PREFS = "anr_reporter"

  /** Records the ANRs since the last call. Cheap; call off the main thread. */
  fun collect(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val manager = context.getSystemService(ActivityManager::class.java) ?: return
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val last = prefs.getLong("last", 0L)
    val exits = runCatching { manager.getHistoricalProcessExitReasons(context.packageName, 0, 16) }.getOrNull() ?: return
    var newest = last
    for (exit in exits) {
      if (exit.timestamp <= last) continue
      newest = maxOf(newest, exit.timestamp)
      if (exit.reason != ApplicationExitInfo.REASON_ANR) continue
      val stack = runCatching {
        exit.traceInputStream?.bufferedReader()?.use { mainThread(it.readText()) }
      }.getOrNull()
      Diagnostics.record(
        "anr_exit",
        "process=${exit.processName}\nwhen=${exit.timestamp}\nimportance=${exit.importance}\n" +
          "description=${exit.description}\n--- main thread ---\n${stack ?: "(no trace)"}",
      )
    }
    if (newest > last) prefs.edit().putLong("last", newest).apply()
  }

  /** The `"main"` thread block of an ANR trace, capped. */
  private fun mainThread(trace: String): String {
    val lines = trace.lines()
    val start = lines.indexOfFirst { it.startsWith("\"main\" prio=") }
    if (start < 0) return "(no main thread in the trace)"
    return lines.drop(start).takeWhile { it.isNotBlank() }.take(45).joinToString("\n")
  }
}

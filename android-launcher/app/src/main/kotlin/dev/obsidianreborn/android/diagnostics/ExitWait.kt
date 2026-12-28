package dev.obsidianreborn.android.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Obsidian (reportes): waits, at most a few seconds, until Android has recorded how the game's
 * process ended, so the report can name the real cause instead of `exit_unmatched`. Call it off
 * the main thread.
 */
object ExitWait {
  fun await(context: Context, pid: Int?, timeoutMs: Long = 4_000) {
    if (pid == null) return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      Thread.sleep(500)
      return
    }
    val manager = context.getSystemService(ActivityManager::class.java) ?: return
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      val recorded = runCatching {
        manager.getHistoricalProcessExitReasons(context.packageName, pid, 1).isNotEmpty()
      }.getOrDefault(true)
      if (recorded) return
      Thread.sleep(250)
    }
  }
}

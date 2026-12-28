package dev.obsidianreborn.android.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticQueueProcessTest {
  @Test
  fun workSchedulingIsLimitedToTheDefaultApplicationProcess() {
    assertTrue(DiagnosticQueueManager.shouldScheduleWorkInProcess("dev.obsidian", "dev.obsidian"))
    assertFalse(DiagnosticQueueManager.shouldScheduleWorkInProcess("dev.obsidian:game", "dev.obsidian"))
    assertFalse(DiagnosticQueueManager.shouldScheduleWorkInProcess("", "dev.obsidian"))
  }
}

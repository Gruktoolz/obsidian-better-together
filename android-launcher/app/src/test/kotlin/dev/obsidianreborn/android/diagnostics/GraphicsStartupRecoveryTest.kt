package dev.obsidianreborn.android.diagnostics

import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.storage.ObsidianStorage
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], application = Application::class)
class GraphicsStartupRecoveryTest {
  private val context get() = RuntimeEnvironment.getApplication()
  private val home get() = ObsidianStorage.baseGameHome(context)
  private fun attempt() = PlayAttemptTracker.startAttempt(context, "default")
    .copy(gamePid = 1234, gameProcessName = "${context.packageName}:game")
  private fun marker(a: PlayAttempt) = JSONObject().put("schema", 1).put("attempt_id", a.id)
    .put("process_id", a.gamePid).put("requested_api", "auto").put("force_gles", false)
    .put("ready", false).put("stage", "submitting").put("backend", "Vulkan")
    .put("driver", "synthetic-driver").put("fingerprint", Build.FINGERPRINT)
  private fun exit(a: PlayAttempt) = Diagnostics.CorrelatedExit(
    true, a.gameProcessName, a.gamePid, ApplicationExitInfo.REASON_CRASH_NATIVE,
    "native_crash", "synthetic", 11, "SIGSEGV", a.startedEpochMs + 1,
    null, null, null, null)

  @Before fun setup() {
    context.getSharedPreferences("launcher", 0).edit().clear().commit()
    File(home, "diagnostics").deleteRecursively()
    File(home, "obsidian-graphics.txt").delete()
  }

  @Test fun onlyTheMatchingNativeVulkanStartupCrashQualifies() {
    val a = attempt(); val m = marker(a); val e = exit(a)
    assertTrue(GraphicsStartupRecovery.eligible(a, m, e))
    val trace = TombstoneParser.NativeTraceSummary(null, TombstoneParser.NativeThread(1234, "android_main",
      listOf(TombstoneParser.BacktraceFrame(0, 0, 0, "", 0, "vulkan.synthetic.so", "test"))), 1, false)
    val afterFirstFrame = JSONObject(m.toString()).put("stage", "presented")
    assertTrue(GraphicsStartupRecovery.eligible(a, afterFirstFrame, e.copy(traceSummary = trace)))
    afterFirstFrame.put("ready", true)
    assertFalse(GraphicsStartupRecovery.eligible(a, afterFirstFrame, e.copy(traceSummary = trace)))
    for (reason in listOf(ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_LOW_MEMORY,
      ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_SIGNALED)) {
      assertFalse(GraphicsStartupRecovery.eligible(a, m, e.copy(reasonCode = reason)))
    }
    assertFalse(GraphicsStartupRecovery.eligible(a, m, e.copy(pid = 999)))
    assertFalse(GraphicsStartupRecovery.eligible(a, m, e.copy(timestampMs = a.startedEpochMs - 1)))
    for ((key, value) in listOf("attempt_id" to "old", "backend" to "Gl", "requested_api" to "vulkan",
      "ready" to true, "force_gles" to true, "process_id" to 999, "stage" to "adapter_selected")) {
      val changed = JSONObject(m.toString()).put(key, value)
      assertFalse("must reject $key=$value", GraphicsStartupRecovery.eligible(a, changed, e))
    }
  }

  @Test fun recoveryPersistsButDoesNotOverwriteManualSelectionOrLoop() {
    val a = attempt()
    GraphicsStartupRecovery.write(File(home, GraphicsStartupRecovery.STARTUP_FILE), marker(a))
    assertEquals("gles_prepared_for_next_play", GraphicsStartupRecovery.recordFailure(context, a, exit(a)))
    assertEquals("already_prepared", GraphicsStartupRecovery.recordFailure(context, a, exit(a)))
    val next = attempt()
    assertTrue(GraphicsStartupRecovery.prepare(context, next))
    // A failed GLES retry cannot initiate another automatic retry / toggle back to Vulkan.
    val gles = marker(next).put("backend", "Gl").put("force_gles", true)
    assertFalse(GraphicsStartupRecovery.eligible(next, gles, exit(next)))
    val options = File(home, "obsidian-graphics.txt")
    options.writeText("resolutionScale:100\ngraphicsApi:vulkan\n")
    assertFalse(GraphicsStartupRecovery.prepare(context, attempt()))
    assertEquals("resolutionScale:100\ngraphicsApi:vulkan\n", options.readText())
    options.writeText("graphicsApi:auto\n")
    val policy = File(home, "diagnostics/graphics-recovery.json")
    GraphicsStartupRecovery.write(policy, JSONObject(policy.readText()).put("fingerprint", "other-os-driver"))
    assertFalse(GraphicsStartupRecovery.prepare(context, attempt()))
    File(home, GraphicsStartupRecovery.STARTUP_FILE).writeText("{broken")
    assertEquals("no_startup_evidence", GraphicsStartupRecovery.recordFailure(context, a, exit(a)))
  }

  @Test fun exportedVersionAndEvidenceBelongToTheOriginalAttempt() {
    val a = attempt().copy(obsidianVersion = "original-old-build", obsidianBuildCode = 17)
    val dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
    val now = System.currentTimeMillis()
    fun javaCrash(id: String, pid: Int) = JSONObject().put("timestamp_utc", a.startedUtc)
      .put("play_attempt_id", id).put("process_id", pid).put("error", "should-not-leak")
    File(dir, "last-java-crash-1234.json").writeText(javaCrash("another-attempt", 1234).toString())
    File(dir, "last-java-crash-999.json").writeText(javaCrash(a.id, 999).toString())
    assertEquals("", ReportAttribution.javaCrash(dir, a, now))
    val renderer = File(home, "diagnostics/renderer.json").apply { parentFile!!.mkdirs() }
    renderer.writeText(JSONObject().put("attempt_id", "old").put("process_id", 1234)
      .put("recorded_at_ms", now).put("backend", "Vulkan").toString())
    val report = Diagnostics.exportPlayAttempt(context, a, 10, "synthetic_test")
    assertEquals("original-old-build", report.spreadsheetSummary.getString("app_version"))
    assertEquals("17", report.spreadsheetSummary.getString("build_code"))
    assertEquals(BuildConfig.VERSION_NAME, report.spreadsheetSummary.getString("exporter_app_version"))
    assertFalse(report.txt.readText().contains("should-not-leak"))
    assertFalse(report.txt.readText().contains("Backend gráfico: Vulkan/wgpu"))
    val valid = javaCrash(a.id, 1234).put("error", "matching-error")
    File(dir, "last-java-crash-1234.json").writeText(valid.toString())
    assertTrue(ReportAttribution.javaCrash(dir, a, now).contains("matching-error"))
    assertFalse(ReportAttribution.renderer(JSONObject(renderer.readText()), a, now))
    val event = JSONObject().put("timestamp_utc", a.startedUtc).put("play_attempt_id", "old")
    assertFalse(ReportAttribution.event(event.toString(), a, now))
    event.put("play_attempt_id", a.id)
    assertTrue(ReportAttribution.event(event.toString(), a, now))
  }

  @Test fun aDelayedFinishCannotFinalizeTheNextAttempt() {
    val old = attempt()
    val current = attempt()
    assertNull(PlayAttemptTracker.finishAttempt(context, "late_callback", expectedAttemptId = old.id))
    assertEquals(current.id, PlayAttemptTracker.getActiveAttempt(context)?.id)
  }
  @Test fun oversizedLogDoesNotCrashAndRetainsCompleteSourcesBeforeNextPlay() {
    val a = attempt()
    val log = File(home, "logs/latest.log").apply { parentFile!!.mkdirs() }
    java.io.RandomAccessFile(log, "rw").use { it.setLength(4 * 1024 * 1024L + 1); it.seek(0); it.writeUTF("full-source") }
    assertNull(PlayAttemptTracker.finishAttempt(context, "synthetic_oversized", expectedAttemptId = a.id))
    assertNull(PlayAttemptTracker.getActiveAttempt(context))
    val retained = File(context.filesDir, "diagnostics/retained-exports/${a.id}")
    assertEquals(log.length(), File(retained, "latest.log").length())
    assertArrayEquals(log.readBytes(), File(retained, "latest.log").readBytes())
    assertEquals(a.obsidianVersion, JSONObject(File(retained, "attempt.json").readText()).getString("app_version"))
    assertTrue(DiagnosticQueueManager.getQueueStatus(context).failedCount > 0)
    assertTrue(DiagnosticQueueManager.getQueueStatus(context).lastError!!.contains("completo"))
    val next = attempt()
    assertNotEquals(a.id, next.id)
    assertTrue(File(retained, "latest.log").isFile)
    log.delete()
  }

  @Test fun failedSourceRetentionKeepsTheActiveAttemptAndDoesNotThrow() {
    val a = attempt()
    val log = File(home, "logs/latest.log").apply { parentFile!!.mkdirs() }
    java.io.RandomAccessFile(log, "rw").use { it.setLength(4 * 1024 * 1024L + 1) }
    val retained = File(context.filesDir, "diagnostics/retained-exports")
    retained.deleteRecursively()
    retained.writeText("synthetic disk failure")
    assertNull(PlayAttemptTracker.finishAttempt(context, "synthetic_io_failure", expectedAttemptId = a.id))
    assertEquals(a.id, PlayAttemptTracker.getActiveAttempt(context)?.id)
    assertTrue(log.isFile)
    retained.delete()
    log.delete()
  }

  @Test fun nativeCrashOnMaliG57WritesTheVulkanFailedMarkerOnlyThere() {
    val marker = File(home, "vulkan-failed")
    marker.delete()
    val a = attempt()
    File(home, "vulkan-gpu").writeText("Adreno (TM) 740")
    assertNull(GraphicsStartupRecovery.markMaliNativeCrash(context, a, exit(a)))
    assertFalse(marker.exists())
    File(home, "vulkan-gpu").writeText("Mali-G57 MC2")
    assertNull(GraphicsStartupRecovery.markMaliNativeCrash(context, a, exit(a).copy(status = 6)))
    assertFalse(marker.exists())
    assertEquals("vulkan_failed_marker_written", GraphicsStartupRecovery.markMaliNativeCrash(context, a, exit(a)))
    assertTrue(marker.isFile)
    marker.delete()
    File(home, "vulkan-gpu").delete()
  }

}

package dev.obsidianreborn.android.diagnostics

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.work.testing.WorkManagerTestInitHelper
import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.storage.ObsidianStorage
import dev.obsidianreborn.android.ui.LauncherTab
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
@Config(sdk = [29, 35], application = Application::class)
class PlayAttemptAndDiagnosticsTest {
  private lateinit var context: Context

  @Before fun setUp() {
    context = RuntimeEnvironment.getApplication()
    WorkManagerTestInitHelper.initializeTestWorkManager(context)
    Diagnostics.install(RuntimeEnvironment.getApplication())
    DiagnosticQueueManager.clearLocalReports(context)
    context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().clear().apply()
  }

  @Test fun diagnosticRecordingStartsOnLauncherBeforePlay() {
    // Record an event from launcher before any play attempt is created
    Diagnostics.recordAndWait("launcher_custom_boot_event", "ready_for_test")

    val diagDir = File(context.filesDir, "diagnostics")
    assertTrue("Diagnostics directory must exist", diagDir.isDirectory)
    val eventFiles = diagDir.listFiles()?.filter { it.name.startsWith("events-") && it.name.endsWith(".jsonl") }.orEmpty()
    assertTrue("At least one events file must exist", eventFiles.isNotEmpty())

    val eventsText = eventFiles.joinToString("\n") { it.readText() }
    assertTrue(eventsText.contains("launcher_process_started") || eventsText.contains("launcher_custom_boot_event"))
  }

  @Test fun playAttemptLifecycleTracksPhasesAndPropagatesId() {
    // 1. Start attempt
    val attempt = PlayAttemptTracker.startAttempt(context, "custom-instance-42")
    assertNotNull(attempt.id)
    assertEquals("custom-instance-42", attempt.instanceId)
    assertEquals("launch_requested", attempt.phase)
    assertEquals(attempt.id, Diagnostics.currentPlayAttemptId())

    // Check active attempt file
    val active = PlayAttemptTracker.getActiveAttempt(context)
    assertNotNull(active)
    assertEquals(attempt.id, active?.id)
    assertEquals("custom-instance-42", active?.instanceId)

    // Check session id file
    val activeIdFile = File(ObsidianStorage.gameHome(context), "active-play-attempt-id.txt")
    assertTrue(activeIdFile.isFile)
    assertEquals(attempt.id, activeIdFile.readText().trim())

    // 2. Update phase to game active
    PlayAttemptTracker.updatePhase(context, "game_active")
    assertEquals("game_active", PlayAttemptTracker.getActiveAttempt(context)?.phase)

    // 3. Finish attempt
    val report = PlayAttemptTracker.finishAttempt(context, "returned_to_launcher")
    assertNotNull(report)
    assertEquals(attempt.id, report?.id)
    assertNull(PlayAttemptTracker.getActiveAttempt(context))
    assertFalse(activeIdFile.exists())
    assertNull(Diagnostics.currentPlayAttemptId())

    // 4. Verify generated TXT content
    val txtContent = report!!.txt.readText()
    assertTrue(txtContent.contains("OBSIDIAN ANDROID — REPORTE DE INTENTO DE JUEGO"))
    assertTrue(txtContent.contains(attempt.id))
    assertTrue(txtContent.contains("custom-instance-42"))
    assertTrue(txtContent.contains("returned_to_launcher"))
    assertTrue(txtContent.contains("GPU / Adaptador:"))
    assertTrue(txtContent.contains("INFORMACIÓN DE RED"))
    assertTrue(txtContent.contains("RENDIMIENTO Y TIEMPOS DE CUADRO"))
    assertTrue(txtContent.contains("OBSIDIAN_REPORT_JSON_V1	"))

    if (Build.VERSION.SDK_INT == 29) {
      assertTrue(txtContent.contains("No disponible antes de API 30"))
    }
  }

  @Test fun sessionSummaryKeepsGpuAndPrimaryPanicInsteadOfCleanupPanic() {
    val attempt = PlayAttemptTracker.startAttempt(context, "default").copy(gamePid = 1234)
    val game = ObsidianStorage.gameHome(context)
    val diagnosticDir = File(game, "diagnostics").apply { mkdirs() }
    val renderer = File(diagnosticDir, "renderer.json")
    renderer.writeText(JSONObject().put("attempt_id", attempt.id).put("process_id", 1234)
      .put("recorded_at_ms", System.currentTimeMillis()).put("gpu", "TEST Mali GPU")
      .put("backend", "Vulkan").toString())
    val log = File(game, "logs/latest.log").apply { parentFile!!.mkdirs() }
    log.writeText("""[TEST/INFO]: Obsidian renderer: TEST Adreno GPU (Vulkan, IntegratedGpu)
[TEST/INFO]: Obsidian renderer: first frame presented successfully
[TEST/ERROR]: panicked at shader.rs:10: original failure
[TEST/ERROR]: panicked at cleanup.rs:20: secondary failure
""")
    val first = Diagnostics.exportPlayAttempt(context, attempt, 1000, "returned_to_launcher").spreadsheetSummary
    assertEquals("TEST Mali GPU", first.getString("gpu"))
    assertEquals("Vulkan", first.getString("graphics_backend"))
    assertEquals("exporter_launcher", first.getString("memory_scope"))
    assertTrue(first.has("game_exit_pss_mb"))
    assertTrue(first.getString("error").contains("shader.rs:10"))
    assertFalse(first.getString("error").contains("cleanup.rs"))
    renderer.delete()
    val fallback = Diagnostics.exportPlayAttempt(context, attempt, 1000, "returned_to_launcher").spreadsheetSummary
    assertEquals("TEST Adreno GPU", fallback.getString("gpu"))
  }

  @Test fun unfinalizedAttemptIsRecoveredAfterProcessKill() {
    // Simulate an attempt that started before a process was killed by Android
    val attempt = PlayAttemptTracker.startAttempt(context, "default")
    PlayAttemptTracker.updatePhase(context, "game_active")

    // Simulate relaunch: active attempt exists
    val recovered = PlayAttemptTracker.getActiveAttempt(context)
    assertNotNull(recovered)
    assertEquals(attempt.id, recovered?.id)

    // Finish as killed by Android
    val report = PlayAttemptTracker.finishAttempt(context, "process_terminated_or_killed_by_android")
    assertNotNull(report)
    val text = report!!.txt.readText()
    assertTrue(text.contains("process_terminated_or_killed_by_android"))
    assertNull(PlayAttemptTracker.getActiveAttempt(context))
  }

  @Test fun consentV2RequiresFreshPromptForUploadsWhilePreservingLocalOnlyChoice() {
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    // Case 1: previous v1 consent was granted -> does NOT automatically grant v2 (new native stack technical data requires fresh prompt)
    prefs.edit().clear().putString("auto_report_consent_v1", "granted").apply()
    assertEquals(DiagnosticQueueManager.ConsentState.UNSET, DiagnosticQueueManager.getConsent(context))

    // Case 2: previous v1 consent was denied -> preserves local-only choice
    prefs.edit().clear().putString("auto_report_consent_v1", "denied").apply()
    assertEquals(DiagnosticQueueManager.ConsentState.DENIED, DiagnosticQueueManager.getConsent(context))
    assertEquals("denied", prefs.getString("auto_report_consent_v3", null))

    // Case 3: explicitly setting the consent saves to auto_report_consent_v3 (v3 adds the installation id)
    DiagnosticQueueManager.setConsent(context, DiagnosticQueueManager.ConsentState.GRANTED)
    assertEquals(DiagnosticQueueManager.ConsentState.GRANTED, DiagnosticQueueManager.getConsent(context))
    assertEquals("granted", prefs.getString("auto_report_consent_v3", null))
  }

  @Test fun consentRevocationHaltsUploadsAndMarksItemsWithoutSilentDeletion() {
    // 1. Grant consent initially
    DiagnosticQueueManager.setConsent(context, DiagnosticQueueManager.ConsentState.GRANTED)
    assertEquals(DiagnosticQueueManager.ConsentState.GRANTED, DiagnosticQueueManager.getConsent(context))

    val attempt = PlayAttemptTracker.startAttempt(context, "inst-consent")
    val report = PlayAttemptTracker.finishAttempt(context, "finished_normal")!!

    val queueDir = File(File(context.filesDir, "diagnostics"), "queue")
    val itemFile = File(queueDir, "item-${report.id}.json")
    assertTrue(itemFile.isFile)
    val itemJson = JSONObject(itemFile.readText())
    assertEquals("pending", itemJson.optString("status"))

    // 2. Revoke consent
    DiagnosticQueueManager.setConsent(context, DiagnosticQueueManager.ConsentState.DENIED)
    assertEquals(DiagnosticQueueManager.ConsentState.DENIED, DiagnosticQueueManager.getConsent(context))

    // Queued item is marked consent_denied without deleting file or TXT
    val revokedJson = JSONObject(itemFile.readText())
    assertEquals("consent_denied", revokedJson.optString("status"))
    assertTrue("Local TXT must not be deleted upon consent revocation", report.txt.isFile)

    // uploadPending must immediately return false and perform no network uploads
    assertFalse(DiagnosticQueueManager.uploadPending(context))

    // 3. Re-granting consent restores pending status
    DiagnosticQueueManager.setConsent(context, DiagnosticQueueManager.ConsentState.GRANTED)
    val regrantedJson = JSONObject(itemFile.readText())
    assertEquals("pending", regrantedJson.optString("status"))
  }

  @Test fun queueStatusSurfacesServerErrorWhenUploadFails() {
    val queueDir = File(File(context.filesDir, "diagnostics"), "queue").apply { mkdirs() }
    val failedItem = JSONObject()
      .put("report_id", "failed-report-1")
      .put("play_attempt_id", "failed-attempt-1")
      .put("txt_path", File(context.filesDir, "nonexistent.txt").absolutePath)
      .put("zip_path", File(context.filesDir, "nonexistent.zip").absolutePath)
      .put("summary", JSONObject())
      .put("status", "failed")
      .put("retry_count", 1)
      .put("last_attempt_ms", System.currentTimeMillis())
      .put("last_error", "HTTP 503 Service Unavailable")
      .put("created_utc", "2026-11-02T22:00:00Z")

    File(queueDir, "item-failed-report-1.json").writeText(failedItem.toString(2))

    val status = DiagnosticQueueManager.getQueueStatus(context)
    assertEquals(1, status.failedCount)
    assertEquals("HTTP 503 Service Unavailable", status.lastError)
  }

  @Test fun clearLocalReportsExplicitlyDeletesQueueAndReports() {
    val attempt = PlayAttemptTracker.startAttempt(context, "delete-me")
    val report = PlayAttemptTracker.finishAttempt(context, "to_delete")!!

    val queueDir = File(File(context.filesDir, "diagnostics"), "queue")
    val reportsDir = File(ObsidianStorage.gameHome(context), "reports")

    assertTrue(queueDir.listFiles()?.any { it.name.endsWith(".json") } == true)
    assertTrue(report.txt.isFile)
    assertTrue(report.zip.isFile)

    DiagnosticQueueManager.clearLocalReports(context)

    assertEquals(0, queueDir.listFiles()?.filter { it.name.endsWith(".json") }?.size ?: 0)
    assertFalse(report.txt.exists())
    assertFalse(report.zip.exists())
    assertEquals(0, reportsDir.listFiles()?.size ?: 0)

    val status = DiagnosticQueueManager.getQueueStatus(context)
    assertEquals(0, status.pendingCount)
    assertEquals(0, status.sentCount)
    assertEquals(0, status.failedCount)
    assertNull(status.lastError)
  }

  @Test fun diagnosticQueueOverflowPreservesReportsAndSurfacesWarningState() {
    DiagnosticQueueManager.setConsent(context, DiagnosticQueueManager.ConsentState.GRANTED)

    for (i in 1..13) {
      val att = PlayAttemptTracker.startAttempt(context, "inst-cap-$i")
      PlayAttemptTracker.finishAttempt(context, "outcome-$i")
    }

    val queueFiles = File(context.filesDir, "diagnostics/queue").listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()
    val status = DiagnosticQueueManager.getQueueStatus(context)
    assertEquals("Queue must preserve all reports when it grows beyond the warning threshold", 13, queueFiles.size)
    assertEquals(13, status.totalCount)
    assertEquals(13, status.pendingCount)
  }

  @Test fun oversizedReportFailsExplicitlyWithoutSilentTruncation() {
    val hugeFile = File(context.filesDir, "huge-test.txt").apply {
      writeBytes(ByteArray(8 * 1024 * 1024 + 1024))
    }
    val dummyReport = Diagnostics.Report(
      txt = hugeFile,
      zip = File(context.filesDir, "dummy.zip"),
      id = "test-oversized-report",
      spreadsheetSummary = JSONObject().put("report_id", "test-oversized-report")
    )
    try {
      ReportUploader.upload(dummyReport)
      fail("Should have failed because report exceeds 8 MiB")
    } catch (e: IllegalArgumentException) {
      assertTrue("Error message must explicitly mention the 8 MiB limit", e.message.orEmpty().contains("8 MiB"))
      assertTrue("Error message must indicate no truncated report was sent", e.message.orEmpty().contains("no se enviaron datos parciales"))
    } finally {
      hugeFile.delete()
    }
  }

  @Test fun communityLinksAreConfiguredCorrectly() {
    assertEquals("https://discord.gg/sBzqQRA4E", Diagnostics.DISCORD)
  }

  @Test fun launcherNavigationDestinationsAndLabels() {
    val tabs = LauncherTab.entries
    assertEquals(5, tabs.size)
    assertEquals(listOf("Play", "Servers", "Content", "Profiles", "Settings"), tabs.map { it.name })
    assertEquals(listOf("Jugar", "Servidores", "Contenido", "Perfiles", "Opciones"), tabs.map { it.title })
  }
}

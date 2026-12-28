package dev.obsidianreborn.android.diagnostics

import android.app.ApplicationExitInfo
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExitCorrelationTest {

  data class FakeExitRecord(
    override val processName: String,
    override val pid: Int,
    override val reason: Int,
    override val status: Int,
    override val timestamp: Long,
    override val pss: Long = 1024L,
    override val rss: Long = 2048L,
    override val description: String? = null,
    override val processStateSummary: ByteArray? = "game_active".toByteArray(Charsets.UTF_8),
    val traceStream: InputStream? = null,
    val openFailure: Exception? = null,
  ) : Diagnostics.ExitRecord {
    override fun openTraceInputStream(): Result<InputStream?> {
      return if (openFailure != null) {
        Result.failure(openFailure)
      } else {
        Result.success(traceStream)
      }
    }
  }

  private fun createAttempt(
    id: String = "test-attempt-1",
    epochMs: Long = 1_000_000L,
    gamePid: Int? = 12345,
    gameProcessName: String? = "dev.obsidianreborn.android.debug:game",
    phase: String = "game_active",
  ) = PlayAttempt(
    id = id,
    startedUtc = "2026-11-03T10:00:00.000Z",
    startedMonotonicNs = 100_000_000L,
    startedEpochMs = epochMs,
    instanceId = "default",
    obsidianVersion = "0.3.0-alpha.162",
    obsidianBuildCode = 16777636,
    engineVersion = "26.3",
    phase = phase,
    gamePid = gamePid,
    gameProcessName = gameProcessName,
  )

  @Test fun processFilterRejectsLauncherAndAcceptsGame() {
    val attempt = createAttempt(epochMs = 1_000_000L, gamePid = null)
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug", // Launcher process! Must be rejected
        pid = 11111,
        reason = ApplicationExitInfo.REASON_LOW_MEMORY,
        status = 0,
        timestamp = 1_001_000L,
      ),
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game", // Game process!
        pid = 22222,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_002_000L,
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertTrue("Must correlate with an exit", correlated.correlated)
    assertEquals("dev.obsidianreborn.android.debug:game", correlated.processName)
    assertEquals(22222, correlated.pid)
    assertEquals("native_crash", correlated.reason)
    assertFalse("Launcher low_memory exit must not be attributed to the game process", correlated.reason == "low_memory")
  }

  @Test fun pidCorrelationMatchesExactGamePid() {
    val attempt = createAttempt(epochMs = 1_000_000L, gamePid = 55555)
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 44444, // different PID
        reason = ApplicationExitInfo.REASON_EXIT_SELF,
        status = 0,
        timestamp = 1_001_000L,
      ),
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 55555, // exact matching PID
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_002_000L,
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertTrue(correlated.correlated)
    assertEquals(55555, correlated.pid)
    assertEquals("native_crash", correlated.reason)
  }

  @Test fun pidMatchWithAncientTimestampRejected() {
    val attempt = createAttempt(epochMs = 10_000_000L, gamePid = 77777)
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 77777, // Matching PID, but ancient timestamp (before attempt started!)
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 9_995_000L, // 5 seconds before attempt started
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 10_005_000L,
      apiLevel = 31,
    )

    assertFalse("PID match with timestamp before attempt start must be rejected", correlated.correlated)
    assertEquals("exit_unmatched", correlated.reason)
  }

  @Test fun twoValidCandidatesWithoutPidReturnsAmbiguous() {
    val attempt = createAttempt(epochMs = 1_000_000L, gamePid = null)
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 111,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
      ),
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 222,
        reason = ApplicationExitInfo.REASON_LOW_MEMORY,
        status = 0,
        timestamp = 1_002_000L,
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertFalse("Two valid candidates without PID must be marked ambiguous", correlated.correlated)
    assertEquals("exit_ambiguous", correlated.reason)
    assertTrue("Must explain ambiguity", correlated.explanation.contains("ambiguo/no correlacionado"))
  }

  @Test fun twoValidCandidatesWithSamePidReturnsAmbiguous() {
    val attempt = createAttempt(epochMs = 1_000_000L, gamePid = 333)
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 333,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
      ),
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 333,
        reason = ApplicationExitInfo.REASON_SIGNALED,
        status = 9,
        timestamp = 1_002_000L,
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertFalse("Two exits with same PID in window must be marked ambiguous", correlated.correlated)
    assertEquals("exit_ambiguous", correlated.reason)
  }

  @Test fun timestampWindowRejectsOldSessionExits() {
    val attempt = createAttempt(epochMs = 10_000_000L, gamePid = null)
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 9999,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_000_000L, // 9,000 seconds ago! Far outside the attempt window
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 10_005_000L,
      apiLevel = 31,
    )

    assertFalse("Old exit outside attempt window must not correlate", correlated.correlated)
    assertEquals("exit_unmatched", correlated.reason)
  }

  @Test fun exitOutsideWindowAfterWindowEndRejected() {
    val attempt = createAttempt(epochMs = 1_000_000L, gamePid = 12345)
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_010_000L, // 5 seconds after nowMs + 1000L
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_002_000L, // windowEnd is 1_003_000L
      apiLevel = 31,
    )

    assertFalse("Exit occurring after window end must be rejected", correlated.correlated)
    assertEquals("exit_unmatched", correlated.reason)
  }

  @Test fun nativeCrashStatus11ExplainedAsSigsegvNeverAsRustPanic() {
    val attempt = createAttempt()
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertTrue(correlated.correlated)
    assertEquals("native_crash", correlated.reason)
    // Explanation must NOT claim Rust panic
    assertFalse("Must not describe native crash as Rust panic", correlated.explanation.contains("panic en código nativo"))
    assertTrue("Explanation must clarify native crash does not pinpoint cause alone", correlated.explanation.contains("la razón no identifica por sí sola"))
    assertTrue("Status 11 must be identified as SIGSEGV", correlated.statusExplanation.orEmpty().contains("SIGSEGV"))
  }

  @Test fun lowMemoryReasonExplainedAsLmkNotEngineCrash() {
    val attempt = createAttempt()
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_LOW_MEMORY,
        status = 0,
        timestamp = 1_001_000L,
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertTrue(correlated.correlated)
    assertEquals("low_memory", correlated.reason)
    assertTrue("Must explain LMK", correlated.explanation.contains("LMK"))
    assertTrue("Must clarify it is NOT an engine crash", correlated.explanation.contains("NO es un crash"))
  }

  @Test fun api29ReturnsUnsupportedExplicitly() {
    val attempt = createAttempt()
    val correlated = Diagnostics.correlateExitLogic(
      exits = emptyList(),
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 29, // Android 10
    )

    assertFalse(correlated.correlated)
    assertEquals("exit_history_unavailable_pre_api30", correlated.reason)
    assertTrue(correlated.explanation.contains("antes de API 30"))
    assertTrue(correlated.note.orEmpty().contains("API 29"))
  }

  @Test fun api25DoesNotMislabelMissingExitHistoryAsTheCause() {
    val correlated = Diagnostics.correlateExitLogic(
      exits = emptyList(),
      attempt = createAttempt(),
      targetPackage = "dev.obsidianreborn.android.tablet.debug",
      nowMs = 1_005_000L,
      apiLevel = 25,
    )

    assertFalse(correlated.correlated)
    assertEquals("exit_history_unavailable_pre_api30", correlated.reason)
    assertTrue(correlated.explanation.contains("no identifica la causa"))
    assertTrue(correlated.note.orEmpty().contains("API 25"))
  }

  @Test fun api30RecordsExitWithoutTombstoneTrace() {
    val attempt = createAttempt()
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
        traceStream = ByteArrayInputStream("tombstone data".toByteArray()),
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 30, // Android 11
    )

    assertTrue(correlated.correlated)
    assertEquals("native_crash", correlated.reason)
    assertNotNull(correlated.traceSummary)
    // On API 30, trace is documented from API 31+
    assertTrue(correlated.traceSummary?.note.orEmpty().contains("API 30"))
    assertTrue(correlated.traceSummary?.note.orEmpty().contains("API 31"))
  }

  @Test fun api31ReadsAndParsesTraceStream() {
    val tombstoneBytes = ByteArrayInputStream("dummy stream".toByteArray())
    val attempt = createAttempt()
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
        traceStream = tombstoneBytes,
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31, // Android 12+
    )

    assertTrue(correlated.correlated)
    assertEquals("native_crash", correlated.reason)
    assertNotNull(correlated.traceSummary)
  }

  @Test fun nullTraceStreamInApi31SurfacesSpecificUnavailableReason() {
    val attempt = createAttempt()
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
        traceStream = null, // null stream from system
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertTrue(correlated.correlated)
    assertEquals("native_crash", correlated.reason)
    assertNotNull(correlated.traceSummary)
    assertTrue(correlated.traceSummary?.note.orEmpty().contains("stream nulo"))
  }

  @Test fun ioExceptionOpeningTraceStreamDistinguishedFromNullStream() {
    val attempt = createAttempt()
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
        openFailure = IOException("Descriptor de archivo inválido"),
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertTrue(correlated.correlated)
    assertEquals("native_crash", correlated.reason)
    assertNotNull(correlated.traceSummary)
    val note = correlated.traceSummary?.note.orEmpty()
    assertTrue("Must report failure opening stream: $note", note.contains("Fallo al abrir stream"))
    assertTrue("Must mention IOException: $note", note.contains("IOException"))
  }

  @Test fun processStateSummaryRecordedAsBreadcrumbNotPhase() {
    val attempt = createAttempt(phase = "generating_world")
    val exits = listOf(
      FakeExitRecord(
        processName = "dev.obsidianreborn.android.debug:game",
        pid = 12345,
        reason = ApplicationExitInfo.REASON_CRASH_NATIVE,
        status = 11,
        timestamp = 1_001_000L,
        processStateSummary = "render_target_created".toByteArray(Charsets.UTF_8),
      ),
    )

    val correlated = Diagnostics.correlateExitLogic(
      exits = exits,
      attempt = attempt,
      targetPackage = "dev.obsidianreborn.android.debug",
      nowMs = 1_005_000L,
      apiLevel = 31,
    )

    assertEquals("render_target_created", correlated.lastEventBreadcrumb)
    assertEquals("render_target_created", correlated.lastPhase)
    assertEquals("generating_world", attempt.phase)

    val json = correlated.toJson()
    assertEquals("render_target_created", json.getString("last_event_breadcrumb"))
    assertEquals("render_target_created", json.getString("last_phase"))
  }
}

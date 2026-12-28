package dev.obsidianreborn.android.diagnostics

import android.content.Context
import android.os.SystemClock
import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.storage.ObsidianStorage
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import org.json.JSONObject

data class PlayAttempt(
  val id: String,
  val startedUtc: String,
  val startedMonotonicNs: Long,
  val instanceId: String,
  val obsidianVersion: String,
  val obsidianBuildCode: Int,
  val engineVersion: String,
  val phase: String,
  val startedEpochMs: Long = System.currentTimeMillis(),
  val gamePid: Int? = null,
  val gameProcessName: String? = null,
)

/**
 * Tracks individual game launch attempts from Jugar tap to session exit or failure.
 * Persists active state to survive process kills and recovers reports on next launch.
 */
object PlayAttemptTracker {
  private const val FILE_NAME = "active-play-attempt.json"
  private val lock = Any()

  private fun file(context: Context): File =
    File(File(context.filesDir, "diagnostics"), FILE_NAME)

  fun startAttempt(context: Context, instanceId: String): PlayAttempt = synchronized(lock) {
    val id = UUID.randomUUID().toString()
    val startedEpochMs = System.currentTimeMillis()
    val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
      .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(startedEpochMs))
    val attempt = PlayAttempt(
      id = id,
      startedUtc = utc,
      startedMonotonicNs = SystemClock.elapsedRealtimeNanos(),
      instanceId = instanceId,
      obsidianVersion = BuildConfig.VERSION_NAME,
      obsidianBuildCode = BuildConfig.VERSION_CODE,
      engineVersion = "26.3",
      phase = "launch_requested",
      startedEpochMs = startedEpochMs,
    )
    val json = JSONObject()
      .put("play_attempt_id", attempt.id)
      .put("started_utc", attempt.startedUtc)
      .put("started_monotonic_ns", attempt.startedMonotonicNs)
      .put("started_epoch_ms", attempt.startedEpochMs)
      .put("instance_id", attempt.instanceId)
      .put("obsidian_version", attempt.obsidianVersion)
      .put("obsidian_build_code", attempt.obsidianBuildCode)
      .put("engine_version", attempt.engineVersion)
      .put("phase", attempt.phase)

    val targetFile = file(context)
    targetFile.parentFile?.mkdirs()
    GraphicsStartupRecovery.write(targetFile, json)

    Diagnostics.setPlayAttemptId(id)
    Diagnostics.record("play_attempt_requested", "id=$id instance=$instanceId")

    runCatching {
      val gameHome = ObsidianStorage.gameHome(context).apply { mkdirs() }
      File(gameHome, "active-play-attempt-id.txt").writeText(id)
    }

    attempt
  }

  fun recordGameProcess(context: Context, pid: Int, processName: String) {
    synchronized(lock) {
      val targetFile = file(context)
      runCatching {
        val json = GraphicsStartupRecovery.read(targetFile) ?: return
        json.put("game_pid", pid)
        json.put("game_process_name", processName)
        GraphicsStartupRecovery.write(targetFile, json)
      }
    }
  }

  fun updatePhase(context: Context, phase: String) {
    synchronized(lock) {
      val targetFile = file(context)
      runCatching {
        val json = GraphicsStartupRecovery.read(targetFile) ?: return
        json.put("phase", phase)
        GraphicsStartupRecovery.write(targetFile, json)
      }
      Diagnostics.record("play_attempt_phase", "phase=$phase")
    }
  }

  fun getActiveAttempt(context: Context): PlayAttempt? = synchronized(lock) {
    val targetFile = file(context)
    runCatching {
      val json = GraphicsStartupRecovery.read(targetFile) ?: return null
      val pid = if (json.has("game_pid")) json.getInt("game_pid") else null
      val proc = json.optString("game_process_name").takeIf { it.isNotBlank() }
      PlayAttempt(
        id = json.getString("play_attempt_id"),
        startedUtc = json.getString("started_utc"),
        startedMonotonicNs = json.getLong("started_monotonic_ns"),
        instanceId = json.optString("instance_id", "default"),
        obsidianVersion = json.optString("obsidian_version", "unknown"),
        obsidianBuildCode = json.optInt("obsidian_build_code", 0),
        engineVersion = json.optString("engine_version", "26.3"),
        phase = json.optString("phase", "unknown"),
        startedEpochMs = json.optLong("started_epoch_ms", System.currentTimeMillis()),
        gamePid = pid,
        gameProcessName = proc,
      )
    }.getOrNull()
  }

  fun finishAttempt(
    context: Context,
    outcome: String,
    userDescription: String = "",
    expectedAttemptId: String? = null,
  ): Diagnostics.Report? = synchronized(lock) {
    val attempt = getActiveAttempt(context) ?: return null
    if (expectedAttemptId != null && attempt.id != expectedAttemptId) return null
    val finishedMonotonicNs = SystemClock.elapsedRealtimeNanos()
    val durationMs = ((finishedMonotonicNs - attempt.startedMonotonicNs) / 1_000_000L).coerceAtLeast(0L)

    val report = try {
      Diagnostics.exportPlayAttempt(
        context = context,
        attempt = attempt,
        durationMs = durationMs,
        outcome = outcome,
        userDescription = userDescription,
      ).also { DiagnosticQueueManager.enqueue(context, it, attempt.id) }
    } catch (error: Exception) {
      // A diagnostic failure must not become an uncaught launcher crash. Preserve the
      // complete sources before retiring this attempt; never upload a truncated report.
      val retained = runCatching { retainFailedExport(context, attempt, outcome, error) }
      runCatching {
        DiagnosticQueueManager.recordExportFailure(context, attempt.id, retained.getOrNull(),
          error.message ?: error.javaClass.simpleName)
      }
      if (retained.isFailure) return null // Do not allow the next Play to overwrite its sources.
      null
    }

    file(context).delete()
    runCatching {
      val gameHome = runCatching { dev.obsidianreborn.android.storage.GameInstanceStore.home(context, attempt.instanceId) }
        .getOrElse { ObsidianStorage.baseGameHome(context) }
      val marker = File(gameHome, "active-play-attempt-id.txt")
      if (marker.readText().trim() == attempt.id) marker.delete()
    }
    Diagnostics.setPlayAttemptId(null)

    report
  }
  /** Private recovery material, streamed to disk; no raw logs are uploaded on this path. */
  private fun retainFailedExport(context: Context, attempt: PlayAttempt, outcome: String, error: Exception): File {
    require(runCatching { UUID.fromString(attempt.id).toString() == attempt.id }.getOrDefault(false))
    val base = File(context.filesDir, "diagnostics/retained-exports").apply { mkdirs() }
    val destination = File(base, attempt.id)
    if (File(destination, "attempt.json").isFile) return destination
    val staging = File(base, "${attempt.id}.pending").apply { check(mkdirs() || isDirectory) }
    val home = runCatching { dev.obsidianreborn.android.storage.GameInstanceStore.home(context, attempt.instanceId) }
      .getOrElse { ObsidianStorage.baseGameHome(context) }
    val diagnostics = File(context.filesDir, "diagnostics")
    val sources = mutableListOf(file(context) to "active-play-attempt.json", File(home, "logs/latest.log") to "latest.log")
    File(home, "logs").listFiles()?.filter { it.name.endsWith(".log.gz") }
      ?.maxByOrNull { it.lastModified() }?.let { sources.add(it to it.name) }
    File(home, "crash-reports").listFiles()?.filter { it.isFile && it.extension == "txt" }
      ?.sortedByDescending { it.lastModified() }?.take(2)?.forEach { sources.add(it to "crash-${it.name}") }
    diagnostics.listFiles()?.filter { it.isFile && (it.name.startsWith("events") || it.name.startsWith("last-java-crash")) }
      ?.forEach { sources.add(it to it.name) }
    for (name in listOf("renderer.json", "graphics-startup.json", "performance.json")) {
      sources.add(File(home, "diagnostics/$name") to name)
    }
    for ((source, name) in sources) {
      if (!source.isFile) continue
      source.inputStream().buffered().use { input ->
        FileOutputStream(File(staging, name)).use { output -> input.copyTo(output); output.fd.sync() }
      }
    }
    GraphicsStartupRecovery.write(File(staging, "attempt.json"), JSONObject()
      .put("attempt_id", attempt.id).put("instance_id", attempt.instanceId)
      .put("app_version", attempt.obsidianVersion).put("build_code", attempt.obsidianBuildCode)
      .put("outcome", outcome).put("error", (error.message ?: error.javaClass.simpleName).take(500))
      .put("status", "export_failed_sources_retained").put("uploaded", false))
    check(staging.renameTo(destination)) { "No se pudo conservar el registro completo." }
    return destination
  }

}

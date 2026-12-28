package dev.obsidianreborn.android.diagnostics

import android.content.Context
import android.app.Application
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dev.obsidianreborn.android.storage.ObsidianStorage
import java.io.File
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Durable, consent-gated queue for complete session reports. */
object DiagnosticQueueManager {
  private const val PREFS = "launcher"
  // obsidian:hook usuarios - v3 adds the installation's random id and the notices: whoever accepted v2 is asked again.
  private const val KEY_CONSENT = "auto_report_consent_v3"
  private const val KEY_LAST_SENT = "last_auto_report_sent_utc"
  private const val KEY_SCHEDULER_ERROR = "diagnostic_queue_scheduler_error"
  private const val WORK_NAME = "obsidian-diagnostic-report-upload"
  private const val MAX_RETRIES = 5
  private const val MAX_QUEUE_ITEMS = 10
  private val BACKOFF_DELAYS_MS = longArrayOf(15_000L, 45_000L, 120_000L, 300_000L, 900_000L)
  private val uploadLock = Any()

  enum class ConsentState { UNSET, GRANTED, DENIED }

  data class QueueStatus(
    val totalCount: Int,
    val pendingCount: Int,
    val sentCount: Int,
    val failedCount: Int,
    val lastSentTimeUtc: String?,
    val lastError: String?,
    val consentState: ConsentState,
  )

  private fun queueDir(context: Context): File =
    File(File(context.filesDir, "diagnostics"), "queue").apply { mkdirs() }

  fun getConsent(context: Context): ConsentState {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    if (!prefs.contains(KEY_CONSENT)) {
      // v3 adds a random installation id (to group reports and show notices); v2 added minimized native crash traces and build IDs.
      // Previous v1 or legacy authorizations do NOT automatically grant v2.
      // If the user previously chose local-only (denied), preserve that choice.
      if (prefs.getString("auto_report_consent_v1", null) == "denied" || prefs.getString("auto_report_consent_v2", null) == "denied") {
        setConsent(context, ConsentState.DENIED)
        return ConsentState.DENIED
      }
      return ConsentState.UNSET
    }
    return when (prefs.getString(KEY_CONSENT, "unset")) {
      "granted" -> ConsentState.GRANTED
      "denied" -> ConsentState.DENIED
      else -> ConsentState.UNSET
    }
  }

  fun setConsent(context: Context, state: ConsentState) {
    val value = when (state) {
      ConsentState.GRANTED -> "granted"
      ConsentState.DENIED -> "denied"
      ConsentState.UNSET -> "unset"
    }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CONSENT, value).apply()
    Diagnostics.record("diagnostic_consent_updated", "state=$value")

    queueDir(context).listFiles()?.filter { it.isFile && it.extension == "json" }?.forEach { file ->
      runCatching {
        val item = JSONObject(file.readText())
        when {
          state == ConsentState.GRANTED && item.optString("status") in setOf("pending_consent", "consent_denied") ->
            item.put("status", "pending")
          state == ConsentState.DENIED && item.optString("status") in setOf("pending", "failed", "pending_consent") ->
            item.put("status", "consent_denied")
        }
        atomicWrite(file, item.toString(2))
      }
    }
    if (state == ConsentState.DENIED) {
      runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME) }
    } else if (state == ConsentState.GRANTED) {
      processQueue(context)
    }
  }

  fun enqueue(context: Context, report: Diagnostics.Report, playAttemptId: String) {
    val consent = getConsent(context)
    val status = when (consent) {
      ConsentState.GRANTED -> "pending"
      ConsentState.DENIED -> "consent_denied"
      ConsentState.UNSET -> "pending_consent"
    }
    val item = JSONObject()
      .put("report_id", report.id)
      .put("play_attempt_id", playAttemptId)
      .put("txt_path", report.txt.absolutePath)
      .put("zip_path", report.zip.absolutePath)
      .put("summary", report.spreadsheetSummary)
      .put("status", status)
      .put("retry_count", 0)
      .put("last_attempt_ms", 0L)
      .put("last_error", JSONObject.NULL)
      .put("created_utc", report.spreadsheetSummary.optString("created_utc"))

    val itemFile = File(queueDir(context), "item-${report.id}.json")
    atomicWrite(itemFile, item.toString(2))
    // obsidian:hook reportes - the GPU profile waits beside the queued report (a rebuilt Report would otherwise lose it).
    if (report.gpuProfile.isNotBlank()) atomicWrite(File(queueDir(context), "item-${report.id}.gpu"), report.gpuProfile)
    Diagnostics.record("report_enqueued", "id=${report.id} attempt=$playAttemptId status=$status")
    if (consent == ConsentState.GRANTED) processQueue(context)
  }

  /** Visible failure in the existing queue; retained raw sources are never auto-uploaded. */
  internal fun recordExportFailure(context: Context, attemptId: String, retained: File?, reason: String) {
    val item = JSONObject().put("report_id", attemptId).put("play_attempt_id", attemptId)
      .put("status", "failed_export").put("retained_sources", retained?.absolutePath ?: JSONObject.NULL)
      .put("last_error", "No se pudo exportar el reporte completo: ${reason.take(300)} " +
        if (retained != null) "Registros íntegros conservados localmente; envío pendiente de resolver." else
          "No se pudo crear una copia; se conserva el intento activo.")
    atomicWrite(File(queueDir(context), "item-$attemptId.json"), item.toString(2))
  }

  /** Schedules durable work; Android waits for connectivity and can restore it after reboot. */
  fun processQueue(context: Context) {
    // Call only from MainActivity (the default process) or DiagnosticUploadWorker.
    // ObsidianApplication also runs in :game, so it must not schedule WorkManager.
    if (Build.VERSION.SDK_INT >= 28 && !shouldScheduleWorkInProcess(Application.getProcessName(), context.packageName)) return
    if (!ReportUploader.isConfigured() || getConsent(context) != ConsentState.GRANTED) return
    try {
      val delay = nextDelayMs(context)
      val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
      val request = OneTimeWorkRequestBuilder<DiagnosticUploadWorker>()
        .setConstraints(constraints)
        .setInitialDelay(delay, TimeUnit.MILLISECONDS)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
        .build()
      WorkManager.getInstance(context.applicationContext)
        .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
      context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_SCHEDULER_ERROR).apply()
    } catch (error: Exception) {
      val message = "No se pudo programar el envío: ${(error.message ?: error.javaClass.simpleName).take(300)}"
      context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SCHEDULER_ERROR, message).apply()
      Diagnostics.record("report_schedule_failed", message)
    }
  }

  internal fun shouldScheduleWorkInProcess(processName: String, packageName: String): Boolean =
    processName == packageName

  /** Foreground recovery path: retries immediately while the launcher is open. */
  fun uploadPendingNow(context: Context) {
    require(getConsent(context) == ConsentState.GRANTED) { "Autoriza primero el envío automático de reportes." }
    require(ReportUploader.isConfigured()) { "El receptor de reportes no está configurado en esta compilación." }
    uploadPending(context, forceRetry = true)
    processQueue(context)
  }

  private fun nextDelayMs(context: Context): Long {
    val now = System.currentTimeMillis()
    val dueTimes = queueDir(context).listFiles()?.filter { it.isFile && it.extension == "json" }
      ?.mapNotNull { file ->
        runCatching {
          val item = JSONObject(file.readText())
          if (item.optString("status") !in setOf("pending", "failed")) return@runCatching null
          val retries = item.optInt("retry_count", 0)
          if (retries >= MAX_RETRIES) return@runCatching null
          val previous = item.optLong("last_attempt_ms", 0L)
          val wait = if (previous == 0L) 0L else BACKOFF_DELAYS_MS[(retries - 1).coerceIn(0, BACKOFF_DELAYS_MS.lastIndex)]
          (previous + wait - now).coerceAtLeast(0L)
        }.getOrNull()
      }.orEmpty()
    return dueTimes.minOrNull() ?: 0L
  }

  internal fun uploadPending(context: Context, forceRetry: Boolean = false): Boolean = synchronized(uploadLock) {
    if (getConsent(context) != ConsentState.GRANTED || !ReportUploader.isConfigured()) return false
    val files = queueDir(context).listFiles()?.filter { it.isFile && it.extension == "json" }
      ?.sortedBy { it.lastModified() }.orEmpty()
    val now = System.currentTimeMillis()
    var retryable = false

    for (file in files) {
      val item = runCatching { JSONObject(file.readText()) }.getOrNull() ?: continue
      val status = item.optString("status")
      val retryableStatuses = if (forceRetry) setOf("pending", "failed", "failed_exhausted", "uploading") else setOf("pending", "failed")
      if (status !in retryableStatuses) continue
      var retries = item.optInt("retry_count", 0)
      if (retries >= MAX_RETRIES && !forceRetry) {
        item.put("status", "failed_exhausted")
        atomicWrite(file, item.toString(2))
        continue
      }
      if (forceRetry && (retries >= MAX_RETRIES || status == "failed_exhausted" || status == "uploading")) {
        retries = 0
        item.put("retry_count", 0).put("status", "pending")
      }
      val previous = item.optLong("last_attempt_ms", 0L)
      val delay = if (previous == 0L) 0L else BACKOFF_DELAYS_MS[(retries - 1).coerceIn(0, BACKOFF_DELAYS_MS.lastIndex)]
      if (!forceRetry && previous > 0L && now - previous < delay) {
        retryable = true
        continue
      }

      val txtFile = File(item.optString("txt_path"))
      if (!txtFile.isFile) {
        item.put("status", "failed_missing_file")
        item.put("last_error", "No se encontró el TXT local; se conservó el registro de cola.")
        atomicWrite(file, item.toString(2))
        continue
      }
      val reportId = item.optString("report_id")
      val summary = item.optJSONObject("summary") ?: JSONObject()
      item.put("status", "uploading")
        .put("last_attempt_ms", now)
      atomicWrite(file, item.toString(2))
      try {
        val message = ReportUploader.upload(
          Diagnostics.Report(
            txtFile, File(item.optString("zip_path")), reportId, summary,
            // obsidian:hook reportes - the queued report keeps its GPU profile.
            runCatching { File(queueDir(context), "item-$reportId.gpu").readText() }.getOrDefault(""),
          )
        )
        item.put("status", "sent").put("server_message", message)
          .put("sent_utc", summary.optString("created_utc"))
        atomicWrite(file, item.toString(2))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
          .putString(KEY_LAST_SENT, summary.optString("created_utc")).apply()
        Diagnostics.record("report_upload_success", "id=$reportId msg=${message.take(100)}")
      } catch (error: Throwable) {
        val count = retries + 1
        item.put("retry_count", count)
          .put("status", if (count >= MAX_RETRIES) "failed_exhausted" else "failed")
          .put("last_error", (error.message ?: error.javaClass.simpleName).take(500))
        atomicWrite(file, item.toString(2))
        retryable = retryable || count < MAX_RETRIES
        Diagnostics.record("report_upload_failed", "id=$reportId retry=$count err=${error.message.orEmpty().take(100)}")
      }
    }
    return retryable
  }

  fun getQueueStatus(context: Context): QueueStatus {
    val files = queueDir(context).listFiles()?.filter { it.isFile && it.extension == "json" }.orEmpty()
    var pending = 0
    var sent = 0
    var failed = 0
    var lastError: String? = null
    files.forEach { file ->
      val item = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return@forEach
      when (item.optString("status")) {
        "pending", "uploading", "pending_consent" -> pending++
        "sent" -> sent++
        "failed", "failed_exhausted", "failed_missing_file", "failed_export" -> {
          failed++
          if (lastError == null) lastError = item.optString("last_error").takeIf { it.isNotBlank() }
        }
      }
    }
    if (lastError == null) {
      lastError = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_SCHEDULER_ERROR, null)
    }
    val lastSent = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_SENT, null)
    return QueueStatus(files.size, pending, sent, failed, lastSent, lastError, getConsent(context))
  }

  fun clearLocalReports(context: Context) {
    // This remains an explicit user action in Support; never invoked by queue maintenance.
    queueDir(context).listFiles()?.forEach { it.delete() }
    File(ObsidianStorage.gameHome(context), "reports").listFiles()?.forEach { it.delete() }
    Diagnostics.record("local_reports_cleared")
  }

  private fun atomicWrite(file: File, text: String) {
    file.parentFile?.mkdirs()
    val temp = File(file.parentFile, "${file.name}.tmp")
    temp.writeText(text)
    check(temp.renameTo(file)) { "No se pudo guardar el estado de la cola de reportes." }
  }
}

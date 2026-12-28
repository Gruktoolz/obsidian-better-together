package dev.obsidianreborn.android.diagnostics

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Executes one durable queue pass; retry scheduling remains owned by WorkManager. */
class DiagnosticUploadWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
  override fun doWork(): Result = try {
    if (DiagnosticQueueManager.uploadPending(applicationContext)) {
      DiagnosticQueueManager.processQueue(applicationContext)
    }
    Result.success()
  } catch (error: Throwable) {
    Diagnostics.record("report_worker_failed", "${error.javaClass.simpleName}: ${error.message.orEmpty().take(200)}")
    Result.retry()
  }
}

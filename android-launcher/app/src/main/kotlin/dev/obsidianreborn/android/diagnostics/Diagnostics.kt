package dev.obsidianreborn.android.diagnostics

import android.app.ActivityManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.storage.ObsidianStorage
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Local, bounded diagnostics. Network delivery is isolated in ReportUploader and user-confirmed. */
object Diagnostics {
  const val DISCORD = "https://discord.gg/sBzqQRA4E"
  private const val MAX_FILE = 128 * 1024L
  // Complete retained logs are included, but each source has a hard bound so a
  // corrupt or unexpectedly large log cannot exhaust memory on low-end phones.
  private const val MAX_GAME_LOG_BYTES = 4 * 1024 * 1024L
  private const val MAX_ARCHIVED_GAME_LOG_BYTES = 2 * 1024 * 1024L
  private const val MAX_CRASH_LOG_BYTES = 512 * 1024L
  private val lock = Any()
  private val session = UUID.randomUUID().toString()
  private lateinit var app: Context
  private lateinit var worker: Handler
  @Volatile private var gameActive = false
  @Volatile private var launcherForeground = false
  @Volatile private var installed = false
  @Volatile private var activePlayAttemptId: String? = null

  fun setPlayAttemptId(id: String?) {
    activePlayAttemptId = id
  }

  fun currentPlayAttemptId(): String? = activePlayAttemptId


  fun install(application: Application) {
    app = application.applicationContext
    if (installed) return
    installed = true
    worker = Handler(HandlerThread("Obsidian diagnostics").apply { start() }.looper)
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
      runCatching {
        val attemptId = activePlayAttemptId ?: runCatching {
          PlayAttemptTracker.getActiveAttempt(app)?.id
        }.getOrNull()
        val crash = JSONObject().put("timestamp_utc", utc()).put("session_id", session)
          .put("play_attempt_id", attemptId ?: JSONObject.NULL)
          .put("process_id", android.os.Process.myPid())
          .put("thread", thread.name).put("type", error.javaClass.name)
          .put("error", ReportText.scrub(error.stackTraceToString().take(48_000)))
        synchronized(lock) {
          atomic(File(dir(), "last-java-crash-${android.os.Process.myPid()}.json"), crash.toString(2))
        }
      }
      if (previous != null) previous.uncaughtException(thread, error) else {
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(10)
      }
    }
    val processName = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() else runCatching<String> {
      File("/proc/self/cmdline").readText().trim().trimEnd('\u0000')
    }.getOrDefault("")
    val isGame = processName.endsWith(":game")
    if (isGame) {
      record("game_process_started", "process=$processName")
    } else {
      record("launcher_process_started", "process=$processName")
    }
    worker.post { runCatching { append("process_startup_memory", memory(app)) } }
    worker.post(object : Runnable {
      override fun run() {
        val active = gameActive || launcherForeground
        if (active) runCatching {
          append(if (gameActive) "game_memory_sample" else "launcher_memory_sample", memory(app))
        }
        val delay = if (gameActive) 10_000L else 60_000L
        worker.postDelayed(this, delay)
      }
    })
  }

  fun launcherForeground(active: Boolean) {
    launcherForeground = active
    record(if (active) "launcher_foreground" else "launcher_background")
    if (active) worker.post { runCatching { append("launcher_memory_sample", memory(app)) } }
  }

  fun record(event: String, detail: String = "") {
    if (!installed) return
    worker.post { runCatching { append(event, JSONObject().put("detail", ReportText.scrub(detail.take(2000)))) } }
  }
  /** Persist the final native-activity event before its isolated process exits. */
  fun recordAndWait(event: String, detail: String = "") {
    if (!installed) return
    val done = CountDownLatch(1)
    val posted = worker.post {
      try {
        append(event, JSONObject().put("detail", ReportText.scrub(detail.take(2000))))
      } catch (_: Throwable) {
      } finally {
        done.countDown()
      }
    }
    if (posted) done.await(1, TimeUnit.SECONDS)
  }
  fun gameRunning(active: Boolean) {
    gameActive = active
    record(if (active) "game_resumed" else "game_paused")
    if (active) worker.post { runCatching { append("memory_sample", memory(app)) } }
  }
  fun trim(level: Int) = record(
    "android_trim_callback",
    "level=$level name=${trimMemoryLevelName(level)} api=${Build.VERSION.SDK_INT}"
  )
  private fun dir() = File(app.filesDir, "diagnostics").apply { mkdirs() }
  private fun append(event: String, data: JSONObject) = synchronized(lock) {
    val pid = android.os.Process.myPid()
    val file = File(dir(), "events-$pid.jsonl")
    if (file.length() >= MAX_FILE) {
      val old = File(dir(), "events-$pid.previous.jsonl")
      old.delete()
      file.renameTo(old)
    }
    val attemptId = activePlayAttemptId ?: runCatching {
      PlayAttemptTracker.getActiveAttempt(app)?.id
    }.getOrNull()
    val entry = JSONObject().put("timestamp_utc", utc()).put("session_id", session)
      .put("play_attempt_id", attemptId ?: JSONObject.NULL)
      .put("process_id", pid).put("event", event).put("data", data)
    file.appendText(entry.toString() + "\n")
    if (Build.VERSION.SDK_INT >= 30) runCatching {
      app.getSystemService(ActivityManager::class.java).setProcessStateSummary(event.take(80).toByteArray())
    }
  }
  private fun atomic(file: File, text: String) {
    val temp = File(file.parentFile, "${file.name}.tmp")
    temp.writeText(text)
    check(temp.renameTo(file)) { "No se pudo conservar el diagnóstico" }
  }
  private fun utc() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
  private fun memory(context: Context): JSONObject {
    val am = context.getSystemService(ActivityManager::class.java)
    val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val processStatus = runCatching {
      File("/proc/self/status").useLines { lines -> lines.filter { it.startsWith("VmRSS:") || it.startsWith("VmSwap:") }
        .associate { it.substringBefore(':') to (it.substringAfter(':').trim().substringBefore(' ').toDoubleOrNull()?.div(1024.0)) } }
    }.getOrDefault(emptyMap())
    return JSONObject().put("process_rss_mb",processStatus["VmRSS"] ?: JSONObject.NULL)
      .put("process_swap_mb",processStatus["VmSwap"] ?: JSONObject.NULL)
      .put("total_ram_mb", info.totalMem / 1048576)
      .put("available_ram_mb", info.availMem / 1048576).put("low_memory", info.lowMemory)
      .put("low_memory_threshold_mb", info.threshold / 1048576)
      .put("process_pss_mb", Debug.getPss() / 1024.0)
      .put("native_heap_mb", Debug.getNativeHeapAllocatedSize() / 1048576.0)
      .put("java_memory_class_mb", am.memoryClass)
      .put("thermal_status", thermalStatus(context) ?: JSONObject.NULL)
  }

  private fun thermalStatus(context: Context): Int? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return runCatching { context.getSystemService(PowerManager::class.java).currentThermalStatus }.getOrNull()
  }

  /** Read the tail without loading an arbitrarily large game log into memory. */
  /** Columns that carry the GPU profile: they may fill a whole Sheets cell (50 000 characters). */
  private val GPU_COLUMNS = setOf("gpu_caps", "gpu_samples", "shader_pack", "shader_builds", "shader_failures", "engine_fallbacks", "graphics_settings")

  /** The game's whole GPU profile (up to 400 000 characters), or "" when it wrote none. */
  private fun gpuProfileText(game: File): String = tail(File(game, "diagnostics/gpu-profile.json"), 400_000)

  /** obsidian:hook reportes - `diagnostics/gpu-profile.json` as sheet columns: no personal data, only what the GPU is and does. */
  private fun gpuProfileFields(game: File): List<Pair<String, String>> {
    val profile = runCatching { JSONObject(gpuProfileText(game)) }.getOrDefault(JSONObject())
    fun part(key: String) = (profile.optJSONObject(key)?.toString() ?: profile.optJSONArray(key)?.toString()).orEmpty()
    val perf = runCatching { JSONObject(tail(File(game, "diagnostics/performance.json"), 16_000)) }.getOrDefault(JSONObject())
    return listOf(
      "gpu_caps" to part("caps"), "gpu_samples" to part("samples"), "shader_pack" to part("shader_pack"),
      "shader_builds" to part("shader_builds"), "shader_failures" to part("shader_failures"),
      "engine_fallbacks" to part("fallbacks"), "graphics_settings" to part("resources"),
      // What the game was doing in its last second: with a crash, where it was and with which shader.
      "last_stage" to perf.optString("stage"), "last_shader_pack" to perf.optString("shader_pack"),
    )
  }

  private fun tail(file: File, max: Int = MAX_FILE.toInt()): String = runCatching {
    if (!file.isFile) return@runCatching ""
    RandomAccessFile(file, "r").use { input ->
      val size = minOf(input.length(), max.toLong()).toInt()
      input.seek(input.length() - size)
      val data = ByteArray(size)
      input.readFully(data)
      ReportText.scrub(data.toString(Charsets.UTF_8))
    }
  }.getOrDefault("")

  /** Read a complete retained diagnostic file; never silently send a truncated prefix or tail. */
  private fun completeLog(file: File, maxBytes: Long, label: String): String {
    if (!file.isFile) return ""
    require(file.length() <= maxBytes) {
      "$label excede el máximo admitido (${maxBytes / 1024} KiB); no se generó un reporte parcial."
    }
    return ReportText.scrub(file.readBytes().toString(Charsets.UTF_8))
  }

  /** Decompress only within a fixed cap and keep the entire archive or reject it. */
  private fun completeGzipLog(file: File, maxBytes: Int): String {
    if (!file.isFile) return ""
    val bytes = ByteArrayOutputStream()
    GZIPInputStream(file.inputStream().buffered()).use { input ->
      val chunk = ByteArray(8192)
      var total = 0
      while (true) {
        val count = input.read(chunk)
        if (count < 0) break
        total += count
        require(total <= maxBytes) {
          "El registro archivado del juego supera el máximo admitido (${maxBytes / 1024} KiB); no se generó un reporte parcial."
        }
        bytes.write(chunk, 0, count)
      }
    }
    return ReportText.scrub(bytes.toByteArray().toString(Charsets.UTF_8))
  }

  interface ExitRecord {
    val processName: String
    val pid: Int
    val reason: Int
    val status: Int
    val timestamp: Long
    val pss: Long
    val rss: Long
    val description: String?
    val processStateSummary: ByteArray?
    fun openTraceInputStream(): Result<InputStream?>
  }

  @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
  class AndroidExitRecord(private val info: ApplicationExitInfo) : ExitRecord {
    override val processName: String get() = info.processName
    override val pid: Int get() = info.pid
    override val reason: Int get() = info.reason
    override val status: Int get() = info.status
    override val timestamp: Long get() = info.timestamp
    override val pss: Long get() = info.pss
    override val rss: Long get() = info.rss
    override val description: String? get() = info.description
    override val processStateSummary: ByteArray? get() = info.processStateSummary
    override fun openTraceInputStream(): Result<InputStream?> = runCatching {
      if (Build.VERSION.SDK_INT >= 31) info.traceInputStream else null
    }
  }

  data class CorrelatedExit(
    val correlated: Boolean,
    val processName: String?,
    val pid: Int?,
    val reasonCode: Int?,
    val reason: String,
    val explanation: String,
    val status: Int?,
    val statusExplanation: String?,
    val timestampMs: Long?,
    val pssKb: Long?,
    val rssKb: Long?,
    val lastEventBreadcrumb: String?,
    val traceSummary: TombstoneParser.NativeTraceSummary?,
    val note: String? = null,
  ) {
    val lastPhase: String? get() = lastEventBreadcrumb

    fun toJson(): JSONObject = JSONObject()
      .put("correlated", correlated)
      .put("process_name", processName ?: JSONObject.NULL)
      .put("pid", pid ?: JSONObject.NULL)
      .put("reason_code", reasonCode ?: JSONObject.NULL)
      .put("reason", reason)
      .put("explanation", explanation)
      .put("status", status ?: JSONObject.NULL)
      .put("status_explanation", statusExplanation ?: JSONObject.NULL)
      .put("timestamp_ms", timestampMs ?: JSONObject.NULL)
      .put("pss_kb", pssKb ?: JSONObject.NULL)
      .put("rss_kb", rssKb ?: JSONObject.NULL)
      .put("last_event_breadcrumb", lastEventBreadcrumb ?: JSONObject.NULL)
      .put("last_phase", lastEventBreadcrumb ?: JSONObject.NULL)
      .put("trace_summary", traceSummary?.toJson() ?: JSONObject.NULL)
      .put("note", note ?: JSONObject.NULL)
  }

  fun correlateExitLogic(
    exits: List<ExitRecord>,
    attempt: PlayAttempt,
    targetPackage: String,
    nowMs: Long = System.currentTimeMillis(),
    apiLevel: Int = Build.VERSION.SDK_INT,
  ): CorrelatedExit {
    if (apiLevel < 30) {
      return CorrelatedExit(
        correlated = false,
        processName = null,
        pid = null,
        reasonCode = null,
        reason = "exit_history_unavailable_pre_api30",
        explanation = "Android no ofrece historial ApplicationExitInfo antes de API 30 (Android 11); esto no identifica la causa de la salida.",
        status = null,
        statusExplanation = null,
        timestampMs = null,
        pssKb = null,
        rssKb = null,
        lastEventBreadcrumb = null,
        traceSummary = null,
        note = "Historial de salidas y traza nativa del sistema no disponibles en esta API (API $apiLevel).",
      )
    }

    val expectedGameProcess = attempt.gameProcessName ?: "$targetPackage:game"

    // Filter candidate exits: must match expected game process or end with :game, strictly excluding the launcher
    val gameExits = exits.filter { exit ->
      (exit.processName == expectedGameProcess || exit.processName.endsWith(":game")) &&
        exit.processName != targetPackage
    }

    // Strict temporal window: exit timestamp must be at or after the attempt start,
    // up to nowMs + 1000ms. No automatic acceptance of exits before the attempt start!
    val windowStart = attempt.startedEpochMs
    val windowEnd = nowMs + 1000L

    val candidatesInWindow = gameExits.filter { it.timestamp in windowStart..windowEnd }

    val matched: ExitRecord?
    val isAmbiguous: Boolean

    if (attempt.gamePid != null && attempt.gamePid > 0) {
      val pidMatches = candidatesInWindow.filter { it.pid == attempt.gamePid }
      if (pidMatches.size == 1) {
        matched = pidMatches.first()
        isAmbiguous = false
      } else if (pidMatches.size > 1) {
        matched = null
        isAmbiguous = true
      } else {
        matched = null
        isAmbiguous = false
      }
    } else {
      if (candidatesInWindow.size == 1) {
        matched = candidatesInWindow.first()
        isAmbiguous = false
      } else if (candidatesInWindow.size > 1) {
        matched = null
        isAmbiguous = true
      } else {
        matched = null
        isAmbiguous = false
      }
    }

    if (isAmbiguous) {
      return CorrelatedExit(
        correlated = false,
        processName = null,
        pid = null,
        reasonCode = null,
        reason = "exit_ambiguous",
        explanation = "Múltiples salidas candidatas de :game en la ventana temporal del intento; ambiguo/no correlacionado.",
        status = null,
        statusExplanation = null,
        timestampMs = null,
        pssKb = null,
        rssKb = null,
        lastEventBreadcrumb = null,
        traceSummary = null,
        note = "Existen ${candidatesInWindow.size} salidas en la ventana del intento sin PID unívoco; no se selecciona ninguna arbitrariamente.",
      )
    }

    if (matched == null) {
      return CorrelatedExit(
        correlated = false,
        processName = null,
        pid = null,
        reasonCode = null,
        reason = "exit_unmatched",
        explanation = "Sin salida correlacionada con el proceso :game para este intento.",
        status = null,
        statusExplanation = null,
        timestampMs = null,
        pssKb = null,
        rssKb = null,
        lastEventBreadcrumb = null,
        traceSummary = null,
        // obsidian:hook reportes - 110 of 211 reports of the 0.7.0-beta.1 were `exit_unmatched`: what Android's
        // history held then (the last records: process, pid, reason, seconds from the attempt's start) tells a game that
        // is still running, a pid that does not match and a record that never came apart.
        note = "No se encontró registro de salida de :game en el historial de Android dentro de la ventana de este intento. " +
          "pid del intento=${attempt.gamePid}, registros=${exits.size}: " +
          exits.take(5).joinToString("; ") {
            "${it.processName.substringAfterLast(':')}#${it.pid} ${it.reason} ${(it.timestamp - windowStart) / 1000}s"
          },
      )
    }

    val reasonStr = reason(matched.reason)
    val reasonExpl = reasonExplanation(matched.reason)
    val statusExpl = statusExplanation(matched.reason, matched.status)

    var traceSummary: TombstoneParser.NativeTraceSummary? = null
    var note: String? = null

    if (matched.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
      if (apiLevel >= 31) {
        val openResult = matched.openTraceInputStream()
        if (openResult.isFailure) {
          val err = openResult.exceptionOrNull()
          traceSummary = TombstoneParser.NativeTraceSummary.unavailable(
            "Fallo al abrir stream de traza del sistema: ${err?.javaClass?.simpleName} (${err?.message})"
          )
        } else {
          val stream = openResult.getOrNull()
          if (stream != null) {
            traceSummary = stream.use { TombstoneParser.parse(it) }
          } else {
            traceSummary = TombstoneParser.NativeTraceSummary.unavailable(
              "El sistema devolvió stream nulo (tombstone no disponible en ApplicationExitInfo)."
            )
          }
        }
      } else {
        traceSummary = TombstoneParser.NativeTraceSummary.unavailable(
          "Captura de tombstone nativo no disponible en Android 11 (API 30); documentada desde Android 12 (API 31)."
        )
      }
    }

    return CorrelatedExit(
      correlated = true,
      processName = matched.processName,
      pid = matched.pid,
      reasonCode = matched.reason,
      reason = reasonStr,
      explanation = reasonExpl,
      status = matched.status,
      statusExplanation = statusExpl,
      timestampMs = matched.timestamp,
      pssKb = matched.pss,
      rssKb = matched.rss,
      lastEventBreadcrumb = matched.processStateSummary?.toString(Charsets.UTF_8).orEmpty(),
      traceSummary = traceSummary,
      note = note,
    )
  }

  fun correlateExit(context: Context, attempt: PlayAttempt): CorrelatedExit {
    if (Build.VERSION.SDK_INT < 30) {
      return CorrelatedExit(
        correlated = false,
        processName = null,
        pid = null,
        reasonCode = null,
        reason = "exit_history_unavailable_pre_api30",
        explanation = "Android no ofrece historial ApplicationExitInfo antes de API 30 (Android 11); esto no identifica la causa de la salida.",
        status = null,
        statusExplanation = null,
        timestampMs = null,
        pssKb = null,
        rssKb = null,
        lastEventBreadcrumb = null,
        traceSummary = null,
        note = "Historial de salidas y traza nativa del sistema no disponibles en esta API (API ${Build.VERSION.SDK_INT}).",
      )
    }
    return runCatching {
      val activityManager = context.getSystemService(ActivityManager::class.java)
      val reasons = activityManager.getHistoricalProcessExitReasons(context.packageName, 0, 16)
      val records = reasons.map { AndroidExitRecord(it) }
      correlateExitLogic(records, attempt, context.packageName)
    }.getOrElse { error ->
      CorrelatedExit(
        correlated = false,
        processName = null,
        pid = null,
        reasonCode = null,
        reason = "collection_error",
        explanation = "Error al consultar historial de salidas de Android: ${error.javaClass.simpleName}",
        status = null,
        statusExplanation = null,
        timestampMs = null,
        pssKb = null,
        rssKb = null,
        lastEventBreadcrumb = null,
        traceSummary = null,
        note = error.message,
      )
    }
  }

  fun statusExplanation(reason: Int, status: Int): String {
    if (reason == ApplicationExitInfo.REASON_CRASH_NATIVE || reason == ApplicationExitInfo.REASON_SIGNALED) {
      return when (status) {
        11 -> "status=11 (SIGSEGV - error de segmentación/acceso a memoria)"
        6 -> "status=6 (SIGABRT - aborto de proceso)"
        7 -> "status=7 (SIGBUS - error de bus/alineación de memoria)"
        4 -> "status=4 (SIGILL - instrucción ilegal)"
        8 -> "status=8 (SIGFPE - excepción aritmética)"
        9 -> "status=9 (SIGKILL - proceso terminado inmediatamente por el SO)"
        15 -> "status=15 (SIGTERM - solicitud de terminación)"
        else -> "status=$status"
      }
    }
    return "status=$status"
  }

  private fun exitInfo(context: Context): JSONArray {
    val array = JSONArray()
    if (Build.VERSION.SDK_INT < 30) {
      array.put(JSONObject().put("status", "unavailable_pre_api30").put("note", "El sistema no expone historial de salidas antes de API 30 (Android 11); causa desconocida."))
      return array
    }
    runCatching {
      val reasons = context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(context.packageName, 0, 8)
      if (reasons.isEmpty()) {
        array.put(JSONObject().put("status", "empty").put("note", "Sin registros históricos de salida en el sistema (incertidumbre)."))
      } else {
        reasons.forEach { exit ->
          array.put(JSONObject().put("timestamp_ms", exit.timestamp)
            .put("process_name", exit.processName)
            .put("pid", exit.pid)
            .put("reason", reason(exit.reason))
            .put("explanation", reasonExplanation(exit.reason))
            .put("is_crash", exit.reason == ApplicationExitInfo.REASON_CRASH || exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE)
            .put("status", exit.status)
            .put("status_explanation", statusExplanation(exit.reason, exit.status))
            .put("pss_kb", exit.pss).put("rss_kb", exit.rss)
            .put("description", ReportText.scrub(exit.description.orEmpty()))
            .put("last_phase", exit.processStateSummary?.toString(Charsets.UTF_8).orEmpty()))
        }
      }
    }.onFailure { array.put(JSONObject().put("collection_error", it.javaClass.simpleName)) }
    return array
  }

  fun reason(reason: Int) = when (reason) {
    ApplicationExitInfo.REASON_CRASH -> "java_crash"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "native_crash"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
    ApplicationExitInfo.REASON_ANR -> "not_responding"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested"
    ApplicationExitInfo.REASON_EXIT_SELF -> "normal_exit"
    ApplicationExitInfo.REASON_OTHER -> "system_other"
    ApplicationExitInfo.REASON_SIGNALED -> "signal"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resource_usage"
    else -> "system_reason_$reason"
  }

  fun reasonExplanation(reason: Int) = when (reason) {
    ApplicationExitInfo.REASON_CRASH -> "Excepción Java no capturada (crash en capa de aplicación)."
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "Crash nativo; la razón no identifica por sí sola si fue Obsidian, una biblioteca o el driver."
    ApplicationExitInfo.REASON_LOW_MEMORY -> "Cierre por presión de memoria del sistema (LMK); NO es un crash del motor."
    ApplicationExitInfo.REASON_ANR -> "Aplicación no respondió a tiempo (ANR registrado por Android)."
    ApplicationExitInfo.REASON_USER_REQUESTED -> "Cierre explícito por el usuario (swipe en recientes o botón salir)."
    ApplicationExitInfo.REASON_EXIT_SELF -> "Cierre ordenado normal del proceso (exit limpio)."
    ApplicationExitInfo.REASON_OTHER -> "Terminación del sistema por otro motivo; consultar la descripción de Android/OEM. No implica un crash."
    ApplicationExitInfo.REASON_SIGNALED -> "Proceso finalizado por señal del SO."
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Terminación por consumo excesivo de recursos."
    else -> "Causa no clasificada ($reason); incertidumbre del sistema."
  }

  // obsidian:hook reportes
  // obsidian:hook reportes - `gpuProfile`: the game's whole gpu-profile.json, sent beside the report so the receiver can file it apart.
  data class Report(val txt: File, val zip: File, val id: String, val spreadsheetSummary: JSONObject, val gpuProfile: String = "")

  /** Call on an IO dispatcher. Only these generated exports are shareable. */
  fun export(context: Context, userDescription: String): Report {
    val reportId = UUID.randomUUID().toString()
    val created = utc()
    val game = ObsidianStorage.gameHome(context)
    val cpuInfo = runCatching {
      File("/proc/cpuinfo").useLines { lines -> lines.filter {
        it.substringBefore(':').trim() in setOf("Hardware","model name","Processor")
      }.take(4).map { it.substringAfter(':').trim() }.distinct().joinToString(" / ") }
    }.getOrDefault("")
    val platformSoc = if (Build.VERSION.SDK_INT >= 31) listOf(Build.SOC_MANUFACTURER,Build.SOC_MODEL)
      .filter { it.isNotBlank() && !it.equals("unknown",true) }.joinToString(" ") else ""
    val soc = platformSoc.ifBlank { cpuInfo }.ifBlank { Build.HARDWARE }
    val device = JSONObject().put("manufacturer", Build.MANUFACTURER).put("brand",Build.BRAND).put("model", Build.MODEL)
      .put("soc",soc).put("hardware",Build.HARDWARE).put("board",Build.BOARD)
      .put("cpu_description",cpuInfo).put("android_build_id",Build.ID)
      .put("android_build_display",Build.DISPLAY).put("android_build_incremental",Build.VERSION.INCREMENTAL)
      .put("security_patch",Build.VERSION.SECURITY_PATCH)
      .put("android", Build.VERSION.RELEASE).put("api", Build.VERSION.SDK_INT)
      .put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
      .put("cpu_count", Runtime.getRuntime().availableProcessors())
      .put("is_64bit_process", android.os.Process.is64Bit())
    val mem = runCatching { memory(context) }.getOrElse { JSONObject().put("error", it.javaClass.simpleName) }
    val exits = exitInfo(context)
    val logs = completeLog(File(game, "logs/latest.log"), MAX_GAME_LOG_BYTES, "El registro completo del juego")
    val previousLogFile = File(game, "logs").listFiles()?.filter { it.name.endsWith(".log.gz") }
      ?.maxByOrNull { it.lastModified() }
    val previousLog = previousLogFile?.name
    val previousLogText = previousLogFile?.let { completeGzipLog(it, MAX_ARCHIVED_GAME_LOG_BYTES.toInt()) }.orEmpty()
    val crashes = File(game, "crash-reports").listFiles()?.filter { it.isFile && it.extension == "txt" }
      ?.sortedByDescending { it.lastModified() }?.take(2).orEmpty()
    val diagnosticDir = File(context.filesDir, "diagnostics")
    val javaCrash = diagnosticDir.listFiles()
      ?.filter { it.name.startsWith("last-java-crash-") && it.name.endsWith(".json") }
      ?.maxByOrNull { it.lastModified() }
      ?.let { completeLog(it, 64 * 1024L, "El informe Java guardado") }
      ?.ifBlank { completeLog(File(diagnosticDir, "last-java-crash.json"), 64 * 1024L, "El informe Java guardado") }
      .orEmpty()
    val events = diagnosticDir.listFiles()
      ?.filter { it.name.matches(Regex("events(?:-\\d+)?(?:\\.previous)?\\.jsonl")) }
      .orEmpty()
      .flatMap { file -> completeLog(file, MAX_FILE + 4096, "El registro local de eventos").lineSequence().filter(String::isNotBlank).toList() }
      .sortedBy { line -> runCatching { JSONObject(line).optString("timestamp_utc") }.getOrDefault("") }
      .joinToString("\n")
    val perf = logs.lineSequence().filter { "OBSIDIAN_PERF " in it }.takeLastBounded(120)
    val loggedPerf = perf.lastOrNull()?.substringAfter("OBSIDIAN_PERF ")?.let {
      runCatching { JSONObject(it) }.getOrNull()
    } ?: JSONObject()
    val cachedPerf = runCatching { JSONObject(tail(File(game,"diagnostics/performance.json"),16_000)) }.getOrDefault(JSONObject())
    val lastPerf = listOf(loggedPerf,cachedPerf).maxBy { it.optLong("timestamp_ms",0) }
    val renderer = runCatching { JSONObject(tail(File(game,"diagnostics/renderer.json"),16_000)) }.getOrDefault(JSONObject())
    val loggedGpu = Regex("Obsidian renderer: (.+) \\((Vulkan|Gl|Metal|Dx12|BrowserWebGpu), [^)]+\\)").findAll(logs).lastOrNull()?.groupValues?.get(1).orEmpty()
    val gpu = renderer.optString("gpu").ifBlank { loggedGpu }
    val loggedDriver = logs.lineSequence().lastOrNull { "requesting the device (driver " in it }
      ?.substringAfter("(driver ")?.substringBefore(") with features").orEmpty()
    val driver = renderer.optString("driver").ifBlank { loggedDriver }
    val settings = JSONObject()
    File(game, "options.txt").takeIf { it.length() <= 256_000 && it.isFile }?.forEachLine { line ->
      val key = line.substringBefore(':')
      if (key in setOf("renderDistance", "simulationDistance", "maxFps", "graphicsMode", "particles", "mipmapLevels", "entityDistanceScaling")) {
        settings.put(key, line.substringAfter(':').take(100))
      }
    }
    val report = JSONObject().put("schema_version", 1).put("report_id", reportId)
      .put("created_utc", created).put("session_id", session).put("app_version", BuildConfig.VERSION_NAME)
      .put("build_code", BuildConfig.VERSION_CODE).put("device", device).put("memory", mem)
      .put("gpu", gpu).put("gpu_driver",driver).put("renderer_snapshot",renderer).put("settings", settings)
      .put("lightweight_profile_applied",runCatching { File(game,"android-lightweight-profile").readText().trim()=="1" }.getOrDefault(false)).put("recent_exits", exits)
      .put("exit_history_supported", Build.VERSION.SDK_INT >= 30)
      .put("last_performance", lastPerf).put("user_description", ReportText.scrub(userDescription.take(4000)))
      .put("previous_game_log_archive", previousLog ?: JSONObject.NULL)
    val javaError = runCatching { JSONObject(javaCrash).optString("error").lineSequence().firstOrNull().orEmpty() }.getOrDefault("")
    val error = errorLinesOf(logs).lastOrNull() ?: javaError
    val fields = linkedMapOf(
      "report_id" to reportId, "created_utc" to created, "app_version" to BuildConfig.VERSION_NAME,
      "build_code" to BuildConfig.VERSION_CODE.toString(), "manufacturer" to Build.MANUFACTURER,
      "model" to Build.MODEL, "cpu_soc" to soc, "android_build" to Build.DISPLAY, "gpu_driver" to driver, "android" to Build.VERSION.RELEASE, "api" to Build.VERSION.SDK_INT.toString(),
      "abis" to Build.SUPPORTED_ABIS.joinToString("/"), "total_ram_mb" to mem.optString("total_ram_mb"),
      "available_ram_mb" to mem.optString("available_ram_mb"), "process_pss_mb" to mem.optString("process_pss_mb"),
      "native_heap_mb" to mem.optString("native_heap_mb"), "process_rss_mb" to mem.optString("process_rss_mb"), "process_swap_mb" to mem.optString("process_swap_mb"), "thermal_status" to mem.optString("thermal_status"),
      "gpu" to gpu, "last_exit_reason" to (exits.optJSONObject(0)?.optString("reason") ?: "not_available"),
      "fps" to lastPerf.optString("fps"), "frame_p95_ms" to lastPerf.optString("p95_frame_ms"),
      "render_distance" to settings.optString("renderDistance"), "error" to error,
      // obsidian:hook reportes - the GPU profile the game writes (limits, pass times, failed shader packs).
      *gpuProfileFields(game).toTypedArray(),
      // obsidian:hook usuarios - the installation's random id (sent with the report consent only).
      "install_id" to dev.obsidianreborn.android.InstallId.current(context),
      // The nicknames linked to the id (module `usuarios`): the one in use, the Minecraft name of the linked account, the offline ones.
      "nickname" to dev.obsidianreborn.android.announcements.PlayerNames.active(context),
      "account_name" to dev.obsidianreborn.android.announcements.PlayerNames.account(context).orEmpty(),
      "offline_names" to dev.obsidianreborn.android.announcements.PlayerNames.offline(context).joinToString(","),
      "description" to userDescription.take(4000)
    )
    val sheetSummary = JSONObject(fields.mapValues { ReportText.scrub(it.value).take(if (it.key in GPU_COLUMNS) 45_000 else 4000) })
    report.put("spreadsheet_summary", sheetSummary)
    val text = buildString {
      appendLine("OBSIDIAN ANDROID — REPORTE DE SOPORTE")
      appendLine("Informe local para investigar errores, cierres o bajo rendimiento.")
      appendLine("ID: $reportId\nFecha UTC: $created\nObsidian: ${BuildConfig.VERSION_NAME} (compilación ${BuildConfig.VERSION_CODE})")
      appendLine("\nFICHA DEL DISPOSITIVO")
      appendLine("Marca y modelo: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.BRAND})")
      appendLine("Procesador / SoC: $soc")
      appendLine("Plataforma: ${Build.HARDWARE}; placa: ${Build.BOARD}; núcleos disponibles: ${Runtime.getRuntime().availableProcessors()}")
      appendLine("Arquitecturas soportadas: ${Build.SUPPORTED_ABIS.joinToString(", ")}; proceso actual: ${if (android.os.Process.is64Bit()) "64 bits" else "32 bits"}")
      appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
      appendLine("Compilación Android: ${Build.DISPLAY} | ${Build.ID} | ${Build.VERSION.INCREMENTAL}")
      appendLine("Parche de seguridad: ${Build.VERSION.SECURITY_PATCH}")
      appendLine("RAM detectada: ${mem.optString("total_ram_mb","no disponible")} MiB; disponible al reportar: ${mem.optString("available_ram_mb","no disponible")} MiB")
      appendLine("Memoria del proceso (PSS): ${mem.optString("process_pss_mb","no disponible")} MiB; heap nativo: ${mem.optString("native_heap_mb","no disponible")} MiB")
      appendLine("RSS del proceso: ${mem.optString("process_rss_mb","no disponible")} MiB; swap del proceso: ${mem.optString("process_swap_mb","no disponible")} MiB")
      appendLine("GPU: ${gpu.ifBlank { "No disponible en el registro; el renderizador puede no haberse inicializado." }}")
      appendLine("Driver gráfico: ${if (driver.isBlank()) "No disponible" else driver}")
      appendLine("Estado térmico Android (0 normal, 6 apagado): ${mem.optString("thermal_status","no disponible")}")
      appendLine("\nQUÉ OCURRIÓ\n${ReportText.scrub(userDescription.take(4000)).ifBlank { "No se añadió una descripción." }}")
      appendLine("\nAJUSTES\n${settings.toString(2)}\n\nÚLTIMO RENDIMIENTO\n${lastPerf.toString(2)}")
      appendLine("\nCIERRES REGISTRADOS POR ANDROID\n${if (Build.VERSION.SDK_INT >= 30) exits.toString(2) else "Historial no disponible antes de API 30 (Android 11); la causa de salida no está determinada."}")
      appendLine("\nERROR JAVA RECIENTE\n$javaCrash\n\nÚLTIMOS EVENTOS\n$events")
      for (crash in crashes) appendLine("\nINFORME COMPLETO DE ERROR NATIVO/RUST\n${completeLog(crash, MAX_CRASH_LOG_BYTES, "El informe de error nativo/Rust")}")
      appendLine("\nREGISTRO COMPLETO ACTUAL DEL JUEGO\n$logs")
      if (previousLogText.isNotEmpty()) appendLine("\nREGISTRO ARCHIVADO COMPLETO DEL JUEGO ($previousLog)\n$previousLogText")
      appendLine("\nNota: Android no permite leer el logcat global del dispositivo desde una app normal. Este informe incluye los registros completos que Obsidian conserva y puede leer.")
      appendLine("\nRESUMEN PARA EXCEL (CSV, separador punto y coma)\n${ReportText.csv(fields.keys.toList(), fields.values.toList()).removePrefix("\uFEFF")}")
      appendLine("\nEl historial puede no contener la causa de todos los cierres. PSS no equivale a toda la memoria gráfica. Los FPS incluyen esperas entre fotogramas; un cambio de app puede producir una pausa.")
      appendLine("OBSIDIAN_REPORT_JSON_V1\t$sheetSummary")
    }
    val exports = File(ObsidianStorage.gameHome(context), "reports").apply { mkdirs() }
    val name = "obsidian-error-${reportId.take(8)}"
    val txt = File(exports, "$name.txt").apply { writeText(text) }
    val zip = File(exports, "$name.zip")
    ZipOutputStream(zip.outputStream()).use { output ->
      fun entry(name: String, content: String) {
        output.putNextEntry(ZipEntry(name)); output.write(content.toByteArray(Charsets.UTF_8)); output.closeEntry()
      }
      entry("reporte.txt", text)
      entry("reporte.json", report.toString(2))
      entry("resumen-excel.csv", ReportText.csv(fields.keys.toList(), fields.values.toList()))
      entry("rendimiento.jsonl", perf.joinToString("\n") { it.substringAfter("OBSIDIAN_PERF ") })
      val traces=File(game,"performance").listFiles()?.filter{it.isFile && it.name.matches(Regex("session-[0-9]+\\.jsonl")) && it.length()<=8L*1024*1024}?.sortedByDescending{it.name}?.take(3).orEmpty()
      for(trace in traces){
        output.putNextEntry(ZipEntry("performance/${trace.name}"))
        trace.useLines { lines -> lines.forEach { line ->
          output.write((ReportText.scrub(line.take(262144))+"\n").toByteArray(Charsets.UTF_8))
        }}
        output.closeEntry()
      }

    }
    exports.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() }
    return Report(txt, zip, reportId, sheetSummary, gpuProfileText(game))
  }


  fun networkInfo(context: Context): JSONObject {
    val cm = runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull()
      ?: return JSONObject().put("status", "no_connectivity_manager").put("connected", false)
    val activeNetwork = cm.activeNetwork
      ?: return JSONObject().put("status", "disconnected").put("connected", false)
    val caps = cm.getNetworkCapabilities(activeNetwork)
      ?: return JSONObject().put("status", "no_capabilities").put("connected", false)
    val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    val transport = when {
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
      else -> "other"
    }
    return JSONObject()
      .put("connected", true)
      .put("transport", transport)
      .put("has_internet_capability", hasInternet)
      .put("validated", validated)
      .put("downstream_kbps", caps.linkDownstreamBandwidthKbps)
      .put("upstream_kbps", caps.linkUpstreamBandwidthKbps)
  }

  fun exportPlayAttempt(
    context: Context,
    attempt: PlayAttempt,
    durationMs: Long,
    outcome: String,
    userDescription: String = "",
  ): Report {
    val reportId = attempt.id
    val created = utc()
    val game = runCatching { dev.obsidianreborn.android.storage.GameInstanceStore.home(context, attempt.instanceId) }
      .getOrElse { ObsidianStorage.baseGameHome(context) }
    val nowMs = System.currentTimeMillis()
    val cpuInfo = runCatching {
      File("/proc/cpuinfo").useLines { lines -> lines.filter {
        it.substringBefore(':').trim() in setOf("Hardware","model name","Processor")
      }.take(4).map { it.substringAfter(':').trim() }.distinct().joinToString(" / ") }
    }.getOrDefault("")
    val platformSoc = if (Build.VERSION.SDK_INT >= 31) listOf(Build.SOC_MANUFACTURER,Build.SOC_MODEL)
      .filter { it.isNotBlank() && !it.equals("unknown",true) }.joinToString(" ") else ""
    val soc = platformSoc.ifBlank { cpuInfo }.ifBlank { Build.HARDWARE }
    val device = JSONObject().put("manufacturer", Build.MANUFACTURER).put("brand",Build.BRAND).put("model", Build.MODEL)
      .put("soc",soc).put("hardware",Build.HARDWARE).put("board",Build.BOARD)
      .put("cpu_description",cpuInfo).put("android_build_id",Build.ID)
      .put("android_build_display",Build.DISPLAY).put("android_build_incremental",Build.VERSION.INCREMENTAL)
      .put("security_patch",Build.VERSION.SECURITY_PATCH)
      .put("android", Build.VERSION.RELEASE).put("api", Build.VERSION.SDK_INT)
      .put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
      .put("cpu_count", Runtime.getRuntime().availableProcessors())
      .put("is_64bit_process", android.os.Process.is64Bit())
    val mem = runCatching { memory(context) }.getOrElse { JSONObject().put("error", it.javaClass.simpleName) }
    val net = networkInfo(context)
    val exits = exitInfo(context)
    val correlatedExit = correlateExit(context, attempt)
    val graphicsRecovery = runCatching { GraphicsStartupRecovery.recordFailure(context, attempt, correlatedExit) }
      .getOrElse { "policy_write_failed:${it.javaClass.simpleName}" }
    val logFile = File(game, "logs/latest.log")
    val logs = if (ReportAttribution.inWindow(attempt, logFile.lastModified(), nowMs))
      completeLog(logFile, MAX_GAME_LOG_BYTES, "El registro completo del juego") else ""
    val previousLogFile = File(game, "logs").listFiles()?.filter { it.name.endsWith(".log.gz") }
      ?.maxByOrNull { it.lastModified() }
    val previousLog = previousLogFile?.name
    val previousLogText = previousLogFile?.let { completeGzipLog(it, MAX_ARCHIVED_GAME_LOG_BYTES.toInt()) }.orEmpty()
    val crashes = File(game, "crash-reports").listFiles()?.filter { it.isFile && it.extension == "txt" && ReportAttribution.inWindow(attempt, it.lastModified(), nowMs) }
      ?.sortedByDescending { it.lastModified() }?.take(2).orEmpty()
    val diagnosticDir = File(context.filesDir, "diagnostics")
    val javaCrash = ReportAttribution.javaCrash(diagnosticDir, attempt, nowMs)
    val events = diagnosticDir.listFiles()
      ?.filter { it.name.matches(Regex("events(?:-\\d+)?(?:\\.previous)?\\.jsonl")) }
      .orEmpty()
      .flatMap { file -> completeLog(file, MAX_FILE + 4096, "El registro local de eventos").lineSequence().filter(String::isNotBlank).toList() }
      .filter { ReportAttribution.event(it, attempt, nowMs) }
      .sortedBy { line -> runCatching { JSONObject(line).optString("timestamp_utc") }.getOrDefault("") }
      .joinToString("\n")

    val perf = logs.lineSequence().filter { "OBSIDIAN_PERF " in it }.takeLastBounded(120)
    val loggedPerf = perf.lastOrNull()?.substringAfter("OBSIDIAN_PERF ")?.let {
      runCatching { JSONObject(it) }.getOrNull()
    } ?: JSONObject()
    val cachedPerf = runCatching { JSONObject(tail(File(game,"diagnostics/performance.json"),16_000)) }.getOrDefault(JSONObject())
    val lastPerf = listOf(loggedPerf,cachedPerf)
      .filter { ReportAttribution.inWindow(attempt, it.optLong("timestamp_ms", 0), nowMs) }
      .maxByOrNull { it.optLong("timestamp_ms",0) } ?: JSONObject()
    val renderer = runCatching { JSONObject(tail(File(game,"diagnostics/renderer.json"),16_000)) }.getOrDefault(JSONObject())
    if (!ReportAttribution.renderer(renderer, attempt, nowMs)) renderer.keys().asSequence().toList().forEach(renderer::remove)
    val backend = renderer.optString("backend").ifBlank {
      lastPerf.optJSONObject("context")?.optString("backend").orEmpty()
    }.ifBlank { "No disponible" }
    val loggedGpu = Regex("Obsidian renderer: (.+) \\((Vulkan|Gl|Metal|Dx12|BrowserWebGpu), [^)]+\\)").findAll(logs).lastOrNull()?.groupValues?.get(1).orEmpty()
    val gpu = renderer.optString("gpu").ifBlank { loggedGpu }
    val loggedDriver = logs.lineSequence().lastOrNull { "requesting the device (driver " in it }
      ?.substringAfter("(driver ")?.substringBefore(") with features").orEmpty()
    val driver = renderer.optString("driver").ifBlank { loggedDriver }
    val settings = JSONObject()
    File(game, "options.txt").takeIf { it.length() <= 256_000 && it.isFile }?.forEachLine { line ->
      val key = line.substringBefore(':')
      if (key in setOf("renderDistance", "simulationDistance", "maxFps", "graphicsMode", "particles", "mipmapLevels", "entityDistanceScaling")) {
        settings.put(key, line.substringAfter(':').take(100))
      }
    }

    val atlasLog = logs.lineSequence().find { "shared atlas is " in it || "Obsidian atlas: layout ready:" in it }
      ?: "Sin dimensiones registradas para este intento; no identifica la etapa que alcanzó el motor."
    val textureLimitLog = logs.lineSequence().find { "max_texture_dimension_2d" in it || "this GPU allows" in it || "supports 2D textures up to" in it }
      ?: renderer.optString("max_texture_dimension_2d").ifBlank { "No disponible para este intento" }
    val textureErrors = logs.lineSequence().filter {
      val lower = it.lowercase(Locale.ROOT)
      "missing texture" in lower || "failed to load texture" in lower || "invalid texture" in lower || "png error" in lower
    }.take(20).joinToString("\n").ifBlank { "Ninguno registrado en logs" }
    val packLogs = logs.lineSequence().filter {
      val lower = it.lowercase(Locale.ROOT)
      "resource pack" in lower || "pack loaded" in lower || "atlas built" in lower
    }.take(20).joinToString("\n").ifBlank { "Sin eventos específicos de carga de paquetes en latest.log" }

    val activityTransitions = events.lineSequence().filter {
      "play_attempt" in it || "game_" in it || "launcher_" in it
    }.toList().takeLast(30).joinToString("\n")

    val javaError = runCatching { JSONObject(javaCrash).optString("error").lineSequence().firstOrNull().orEmpty() }.getOrDefault("")
    val errorLines = errorLinesOf(logs).toList()
    val error = errorLines.firstOrNull { "panicked" in it } ?: errorLines.lastOrNull() ?: javaError

    val fields = linkedMapOf(
      "report_id" to reportId, "created_utc" to created, "app_version" to attempt.obsidianVersion,
      "build_code" to attempt.obsidianBuildCode.toString(),
      "exporter_app_version" to BuildConfig.VERSION_NAME, "exporter_build_code" to BuildConfig.VERSION_CODE.toString(),
      "graphics_recovery" to graphicsRecovery, "graphics_backend" to backend, "manufacturer" to Build.MANUFACTURER,
      "model" to Build.MODEL, "cpu_soc" to soc, "android_build" to Build.DISPLAY, "gpu_driver" to driver, "gpu" to gpu,
      "android" to Build.VERSION.RELEASE, "api" to Build.VERSION.SDK_INT.toString(),
      "abis" to Build.SUPPORTED_ABIS.joinToString("/"), "total_ram_mb" to mem.optString("total_ram_mb"),
      "available_ram_mb" to mem.optString("available_ram_mb"), "process_pss_mb" to mem.optString("process_pss_mb"),
      "native_heap_mb" to mem.optString("native_heap_mb"), "process_rss_mb" to mem.optString("process_rss_mb"),
      "process_swap_mb" to mem.optString("process_swap_mb"), "thermal_status" to mem.optString("thermal_status"),
      "last_exit_reason" to correlatedExit.reason,
      "last_exit_status" to (correlatedExit.statusExplanation ?: correlatedExit.status?.toString() ?: "not_available"),
      "last_exit_pid" to (correlatedExit.pid?.toString() ?: "unknown"),
      "last_exit_process" to correlatedExit.processName.orEmpty(),
      "last_exit_correlated" to correlatedExit.correlated.toString(),
      "last_exit_timestamp_ms" to (correlatedExit.timestampMs?.toString() ?: ""),
      "game_exit_pss_mb" to (correlatedExit.pssKb?.let { (it / 1024.0).toString() } ?: ""),
      "game_exit_rss_mb" to (correlatedExit.rssKb?.let { (it / 1024.0).toString() } ?: ""),
      "memory_scope" to "exporter_launcher",
      "performance_stage" to lastPerf.optString("stage"),
      "performance_timestamp_ms" to lastPerf.optString("timestamp_ms"),
      "performance_window_ms" to lastPerf.optString("window_ms"),
      "tracker_outcome" to outcome,
      "native_crash_signal" to (correlatedExit.traceSummary?.signal?.let { "${it.name} (${it.number})" } ?: "none"),
      "native_crash_top_frame" to (correlatedExit.traceSummary?.crashingThread?.frames?.firstOrNull()?.let { "${it.libraryName} (${it.functionName})" } ?: "none"),
      "fps" to lastPerf.optString("fps"), "frame_p95_ms" to lastPerf.optString("p95_frame_ms"),
      "render_distance" to settings.optString("renderDistance"), "error" to error,
      // obsidian:hook reportes - the GPU profile the game writes (limits, pass times, failed shader packs).
      *gpuProfileFields(game).toTypedArray(),
      // obsidian:hook usuarios - the same id and nicknames as the other report: without them no error is tied to a player.
      "install_id" to dev.obsidianreborn.android.InstallId.current(context),
      "nickname" to dev.obsidianreborn.android.announcements.PlayerNames.active(context),
      "account_name" to dev.obsidianreborn.android.announcements.PlayerNames.account(context).orEmpty(),
      "offline_names" to dev.obsidianreborn.android.announcements.PlayerNames.offline(context).joinToString(","),
      "description" to "attempt=${attempt.id} phase=${attempt.phase} tracker_outcome=$outcome exit_reason=${correlatedExit.reason} exit_status=${correlatedExit.status ?: "none"} duration_ms=$durationMs" +
        if (userDescription.isNotBlank()) " | $userDescription" else ""
    )
    val sheetSummary = JSONObject(fields.mapValues { ReportText.scrub(it.value).take(if (it.key in GPU_COLUMNS) 45_000 else 4000) })

    val report = JSONObject().put("schema_version", 1).put("report_id", reportId)
      .put("created_utc", created).put("session_id", session).put("play_attempt_id", attempt.id)
      .put("play_attempt_phase", attempt.phase).put("duration_ms", durationMs).put("outcome", outcome)
      .put("app_version", attempt.obsidianVersion).put("build_code", attempt.obsidianBuildCode)
      .put("exporter_app_version", BuildConfig.VERSION_NAME).put("exporter_build_code", BuildConfig.VERSION_CODE)
      .put("graphics_recovery", graphicsRecovery).put("graphics_backend", backend)
      .put("device", device).put("memory", mem).put("network", net)
      .put("gpu", gpu).put("gpu_driver", driver).put("renderer_snapshot", renderer).put("settings", settings)
      .put("lightweight_profile_applied", runCatching { File(game,"android-lightweight-profile").readText().trim()=="1" }.getOrDefault(false))
      .put("recent_exits", exits).put("exit_history_supported", Build.VERSION.SDK_INT >= 30)
      .put("correlated_exit", correlatedExit.toJson())
      .put("native_trace_summary", correlatedExit.traceSummary?.toJson() ?: JSONObject.NULL)
      .put("last_performance", lastPerf).put("user_description", ReportText.scrub(userDescription.take(4000)))
      .put("previous_game_log_archive", previousLog ?: JSONObject.NULL)
      .put("spreadsheet_summary", sheetSummary)

    // Check size limit: keep within 7.5 MB to respect the 8 MiB server upload cap without truncation
    val includePreviousLog = previousLogText.isNotEmpty() && (logs.length + previousLogText.length < 5 * 1024 * 1024)
    val archivedLogSection = if (includePreviousLog) {
      "\n12. REGISTRO ARCHIVADO ANTERIOR ($previousLog)\n$previousLogText"
    } else if (previousLogText.isNotEmpty()) {
      "\n12. REGISTRO ARCHIVADO ANTERIOR\nOmitido en este reporte para mantenerse dentro del límite seguro de 8 MiB (tamaño actual: ${previousLogText.length} bytes)."
    } else {
      "\n12. REGISTRO ARCHIVADO ANTERIOR\nNo disponible."
    }

    val text = buildString {
      appendLine("OBSIDIAN ANDROID — REPORTE DE INTENTO DE JUEGO")
      appendLine("Informe local automático asociado a un intento de Jugar (prealpha para testers).")
      appendLine("ID de intento (play_attempt_id): $reportId")
      appendLine("Fecha UTC inicio: ${attempt.startedUtc}")
      appendLine("Fecha UTC finalización: $created")
      appendLine("Duración de sesión: ${"%.2f".format(Locale.US, durationMs / 1000.0)} s")
      appendLine("Instancia / perfil activo: ${attempt.instanceId}")
      appendLine("Versión Obsidian: ${attempt.obsidianVersion} (compilación ${attempt.obsidianBuildCode})")
      appendLine("Exportador del reporte: ${BuildConfig.VERSION_NAME} (compilación ${BuildConfig.VERSION_CODE})")
      appendLine("Versión del motor: ${attempt.engineVersion}")
      appendLine("Fase de inicio alcanzada: ${attempt.phase}")
      appendLine("Resultado / causa de retorno: $outcome")
      appendLine("\n1. FICHA DEL DISPOSITIVO Y SISTEMA OPERATIVO")
      appendLine("Marca y modelo: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.BRAND})")
      appendLine("Procesador / SoC: $soc")
      appendLine("Plataforma: ${Build.HARDWARE}; placa: ${Build.BOARD}; núcleos: ${Runtime.getRuntime().availableProcessors()}")
      appendLine("Arquitecturas soportadas: ${Build.SUPPORTED_ABIS.joinToString(", ")}; proceso: ${if (android.os.Process.is64Bit()) "64 bits" else "32 bits"}")
      appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
      appendLine("Compilación Android: ${Build.DISPLAY} | ${Build.ID} | ${Build.VERSION.INCREMENTAL}")
      appendLine("Parche de seguridad: ${Build.VERSION.SECURITY_PATCH}")
      appendLine("RAM detectada: ${mem.optString("total_ram_mb","no disponible")} MiB; disponible: ${mem.optString("available_ram_mb","no disponible")} MiB")
      appendLine("Memoria proceso (PSS): ${mem.optString("process_pss_mb","no disponible")} MiB; heap nativo: ${mem.optString("native_heap_mb","no disponible")} MiB")
      appendLine("RSS del proceso: ${mem.optString("process_rss_mb","no disponible")} MiB; swap: ${mem.optString("process_swap_mb","no disponible")} MiB")
      appendLine("Estado térmico Android: ${mem.optString("thermal_status","no disponible")}")
      appendLine("\n2. INFORMACIÓN DE RED (DIAGNÓSTICO SEGURO)")
      appendLine("Conectado: ${net.optBoolean("connected", false)}")
      appendLine("Transporte: ${net.optString("transport", "ninguno")}")
      appendLine("Capacidad Internet: ${net.optBoolean("has_internet_capability", false)}; Validado: ${net.optBoolean("validated", false)}")
      appendLine("Ancho de banda estimado: bajada ${net.optInt("downstream_kbps", 0)} Kbps, subida ${net.optInt("upstream_kbps", 0)} Kbps")
      appendLine("Nota: No se registran identificadores de red, direcciones IP ni credenciales.")
      appendLine("\n3. GPU, BACKEND GRÁFICO Y LÍMITES DE TEXTURA")
      appendLine("GPU / Adaptador: ${if (gpu.isBlank()) "No reportado en el registro; el renderizador pudo no haberse inicializado." else gpu}")
      appendLine("Driver gráfico: ${if (driver.isBlank()) "No disponible" else driver}")
      appendLine("Backend gráfico: $backend")
      appendLine("Recuperación gráfica: $graphicsRecovery")
      appendLine("Dimensiones del atlas: $atlasLog")
      appendLine("Límites de textura 2D: $textureLimitLog")
      appendLine("Errores de textura o render:\n$textureErrors")
      appendLine("\n4. RECURSOS Y PAQUETES (PACKS)")
      appendLine("Eventos de carga y validación de packs:\n$packLogs")
      appendLine("\n5. AJUSTES Y CONFIGURACIÓN GRÁFICA")
      appendLine(settings.toString(2))
      appendLine("\n6. RENDIMIENTO Y TIEMPOS DE CUADRO (FPS / FRAME TIMES)")
      appendLine("Último rendimiento registrado:\n${lastPerf.toString(2)}")
      appendLine("\n7. CIERRES REGISTRADOS POR ANDROID")
      if (correlatedExit.correlated) {
        appendLine("Salida correlacionada del proceso :game:")
        appendLine("  Proceso: ${correlatedExit.processName} (PID ${correlatedExit.pid})")
        appendLine("  Razón Android: ${correlatedExit.reason} — ${correlatedExit.explanation}")
        appendLine("  Estado / Señal: ${correlatedExit.statusExplanation ?: "no disponible"}")
        appendLine("  Memoria al salir: PSS ${correlatedExit.pssKb?.let { "${it / 1024} MiB" } ?: "no disponible"}, RSS ${correlatedExit.rssKb?.let { "${it / 1024} MiB" } ?: "no disponible"}")
        if (!correlatedExit.lastEventBreadcrumb.isNullOrBlank()) {
          appendLine("  Último evento/breadcrumb registrado (processStateSummary): ${correlatedExit.lastEventBreadcrumb}")
        }
        appendLine("  Fase real del intento: ${attempt.phase}")
      } else {
        appendLine("Salida correlacionada del proceso :game: ${correlatedExit.explanation} (${correlatedExit.note ?: "sin notas"})")
        appendLine("  Fase real del intento: ${attempt.phase}")
      }
      appendLine("\nHistorial reciente de salidas de la aplicación:")
      appendLine(if (Build.VERSION.SDK_INT >= 30) exits.toString(2) else "No disponible antes de API 30 (Android 11); el sistema no informa el motivo del cierre.")
      appendLine("\n8. TRANSICIONES DE ACTIVIDAD Y EVENTOS DEL INTENTO")
      appendLine(if (activityTransitions.isBlank()) "Sin transiciones registradas." else activityTransitions)
      appendLine("\n9. ERROR JAVA RECIENTE")
      appendLine(if (javaCrash.isBlank()) "Ninguno registrado para este proceso." else javaCrash)
      appendLine("\n10. INFORME DE ERROR NATIVO/RUST")
      if (correlatedExit.traceSummary != null) {
        appendLine(correlatedExit.traceSummary.toReportString())
      } else if (correlatedExit.reason == "native_crash") {
        appendLine("Traza nativa no disponible: ${correlatedExit.note ?: "No se pudo recuperar la traza tombstone del sistema."}")
      }
      if (crashes.isEmpty()) {
        if (correlatedExit.traceSummary == null && correlatedExit.reason != "native_crash") {
          appendLine("Ninguno registrado en crash-reports/.")
        }
      } else {
        for (crash in crashes) appendLine(completeLog(crash, MAX_CRASH_LOG_BYTES, "El informe de error nativo/Rust"))
      }
      appendLine("\n11. REGISTRO COMPLETO DEL JUEGO (LATEST.LOG)")
      appendLine(if (logs.isBlank()) "Archivo latest.log no presente o vacío." else logs)
      appendLine(archivedLogSection)
      appendLine("\nNota: Android no permite leer el logcat global del dispositivo desde una app normal. Este informe incluye únicamente los registros que Obsidian conserva y puede leer de sus procesos.")
      appendLine("\n13. RESUMEN PARA HOJA DE CÁLCULO (CSV)")
      appendLine(ReportText.csv(fields.keys.toList(), fields.values.toList()).removePrefix("\uFEFF"))
      appendLine("OBSIDIAN_REPORT_JSON_V1\t$sheetSummary")
    }

    val exports = File(game, "reports").apply { mkdirs() }
    val name = "obsidian-attempt-${reportId.take(8)}"
    val txt = File(exports, "$name.txt").apply { writeText(text) }
    val zip = File(exports, "$name.zip")
    ZipOutputStream(zip.outputStream()).use { output ->
      fun entry(name: String, content: String) {
        output.putNextEntry(ZipEntry(name)); output.write(content.toByteArray(Charsets.UTF_8)); output.closeEntry()
      }
      entry("reporte.txt", text)
      entry("reporte.json", report.toString(2))
      entry("resumen-excel.csv", ReportText.csv(fields.keys.toList(), fields.values.toList()))
      entry("rendimiento.jsonl", perf.joinToString("\n") { it.substringAfter("OBSIDIAN_PERF ") })
    }
    exports.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() }
    return Report(txt, zip, reportId, sheetSummary, gpuProfileText(game))
  }

  private fun Sequence<String>.takeLastBounded(max: Int): List<String> {
    val rows = java.util.ArrayDeque<String>()
    for (line in this) { if (rows.size >= max) rows.removeFirst(); rows.addLast(line) }
    return rows.toList()
  }
}

/** The log lines that are errors worth reporting: the game's normal ERROR lines on a phone (no narrator, no Mojang services offline, a late JVM callback on exit) are not. */
internal fun errorLinesOf(logs: String): Sequence<String> {
  val expected = listOf("Error while loading the narrator: Unsupported platform", "Failed to request Minecraft Services public key", "Ignoring spurious JVM callback")
  return logs.lineSequence().filter { ("/ERROR]" in it || "panicked" in it) && expected.none { n -> n in it } }
}

internal fun trimMemoryLevelName(level: Int): String = when (level) {
  5 -> "TRIM_MEMORY_RUNNING_MODERATE"
  10 -> "TRIM_MEMORY_RUNNING_LOW"
  15 -> "TRIM_MEMORY_RUNNING_CRITICAL"
  20 -> "TRIM_MEMORY_UI_HIDDEN"
  40 -> "TRIM_MEMORY_BACKGROUND"
  60 -> "TRIM_MEMORY_MODERATE"
  80 -> "TRIM_MEMORY_COMPLETE"
  else -> "UNKNOWN_OR_VENDOR_LEVEL"
}

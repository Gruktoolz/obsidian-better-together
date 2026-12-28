package dev.obsidianreborn.android.diagnostics

import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONObject

/** Reject stale evidence instead of assigning a previous failure to a new session. */
internal object ReportAttribution {
  fun timestamp(value: String): Long? = runCatching {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
      .apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }.parse(value)?.time
  }.getOrNull()

  fun inWindow(attempt: PlayAttempt, time: Long, now: Long): Boolean =
    time >= attempt.startedEpochMs && time <= now

  fun event(line: String, attempt: PlayAttempt, now: Long): Boolean = runCatching {
    val json = JSONObject(line)
    val time = timestamp(json.optString("timestamp_utc")) ?: return false
    if (!inWindow(attempt, time, now)) return false
    val id = json.optString("play_attempt_id")
    if (id.isNotBlank() && id != "null") id == attempt.id
    else attempt.gamePid != null && json.optInt("process_id", -1) == attempt.gamePid
  }.getOrDefault(false)

  fun renderer(json: JSONObject, attempt: PlayAttempt, now: Long): Boolean =
    json.optString("attempt_id") == attempt.id && attempt.gamePid != null &&
      json.optInt("process_id", -1) == attempt.gamePid &&
      inWindow(attempt, json.optLong("recorded_at_ms", 0), now)

  fun javaCrash(dir: File, attempt: PlayAttempt, now: Long): String = dir.listFiles().orEmpty()
    .asSequence().filter { it.isFile && it.name.startsWith("last-java-crash") && it.extension == "json" && it.length() <= 64 * 1024 }
    .mapNotNull { file -> runCatching {
      val text = file.readText()
      val json = JSONObject(text)
      val time = timestamp(json.optString("timestamp_utc")) ?: return@runCatching null
      val filePid = file.name.removePrefix("last-java-crash-").removeSuffix(".json").toIntOrNull()
      val pid = if (json.has("process_id")) json.optInt("process_id", -1) else filePid
      if (json.optString("play_attempt_id") == attempt.id && inWindow(attempt, time, now) &&
        attempt.gamePid != null && pid == attempt.gamePid) time to text else null
    }.getOrNull() }.maxByOrNull { it.first }?.second.orEmpty()
}

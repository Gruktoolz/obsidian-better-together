package dev.obsidianreborn.android.announcements

import android.content.Context
import android.os.Build
import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.diagnostics.Diagnostics
import dev.obsidianreborn.android.storage.ObsidianStorage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Obsidian (module `usuarios`): the remote compatibility list. The team writes rules in the "Compatibilidad" tab of the
 * spreadsheet («this model: Vulkan first and no flat draws», «this GPU: one thread for the shader pack», «this model: no
 * prewarm»). The launcher downloads the whole list (a request that carries nothing about the player: no id, no model),
 * keeps it, picks the rules that fit this phone and writes the result for the game to read at its start
 * (`compat-active.json` in the game's folder; `phone::compat` in the engine). A rule applies without a new APK.
 */
object CompatRules {
  private const val CACHE = "compat-rules.json"
  private const val ACTIVE = "compat-active.json"

  /** A phone as the rules see it. [gpu] is the last one the game saw (empty on a first run). */
  data class Device(val manufacturer: String, val model: String, val gpu: String, val android: Int, val version: String)

  data class Rule(
    val name: String, val manufacturer: String, val model: String, val gpu: String, val androidMin: Int, val androidMax: Int,
    val versions: List<String>, val apiFirst: String, val noFlat: Boolean, val packThreads: Int, val noPrewarm: Boolean,
  )

  /** What the rules that fit this phone ask for, together. */
  data class Active(
    val names: List<String> = emptyList(), val apiFirst: String = "", val noFlat: Boolean = false,
    val packThreads: Int = 0, val noPrewarm: Boolean = false,
  )

  /** Whether [rule] is for [device]: every field it names must match (a text field is «contains», ignoring case). */
  fun fits(rule: Rule, device: Device): Boolean {
    fun has(wanted: String, value: String) = wanted.isBlank() || value.lowercase().contains(wanted.lowercase())
    if (!has(rule.manufacturer, device.manufacturer) || !has(rule.model, device.model) || !has(rule.gpu, device.gpu)) return false
    if (rule.androidMin > 0 && device.android < rule.androidMin) return false
    if (rule.androidMax > 0 && device.android > rule.androidMax) return false
    if (rule.versions.isNotEmpty() && rule.versions.none { it.equals(device.version, ignoreCase = true) }) return false
    return true
  }

  /** The rules that fit, merged: the first graphics API asked for, any «no flat» or «no prewarm», the fewest pack threads asked for. */
  fun merge(rules: List<Rule>, device: Device): Active {
    val fitting = rules.filter { fits(it, device) }
    return Active(
      names = fitting.map { it.name },
      apiFirst = fitting.firstOrNull { it.apiFirst.isNotEmpty() }?.apiFirst.orEmpty(),
      noFlat = fitting.any { it.noFlat },
      packThreads = fitting.map { it.packThreads }.filter { it > 0 }.minOrNull() ?: 0,
      noPrewarm = fitting.any { it.noPrewarm },
    )
  }

  fun parse(json: JSONArray): List<Rule> = (0 until json.length()).mapNotNull { i ->
    val r = json.optJSONObject(i) ?: return@mapNotNull null
    val versions = r.optJSONArray("versions")?.let { v -> (0 until v.length()).map { v.optString(it) } }.orEmpty()
    Rule(
      name = r.optString("name"), manufacturer = r.optString("manufacturer"), model = r.optString("model"), gpu = r.optString("gpu"),
      androidMin = r.optInt("android_min"), androidMax = r.optInt("android_max"), versions = versions,
      apiFirst = r.optString("api_first").takeIf { it == "gl" || it == "vulkan" }.orEmpty(),
      noFlat = r.optBoolean("no_flat"), packThreads = r.optInt("pack_threads").coerceIn(0, 8), noPrewarm = r.optBoolean("no_prewarm"),
    )
  }

  private fun device(context: Context): Device {
    val home = ObsidianStorage.gameHome(context)
    val gpu = runCatching { JSONObject(File(home, "diagnostics/renderer.json").readText()).optString("gpu") }.getOrDefault("")
      .ifBlank { runCatching { File(home, "vulkan-gpu").readText().trim() }.getOrDefault("") }
    return Device(Build.MANUFACTURER, Build.MODEL, gpu, Build.VERSION.SDK_INT, BuildConfig.VERSION_NAME)
  }

  private fun cachedRules(context: Context): List<Rule> =
    runCatching { parse(JSONArray(File(context.filesDir, CACHE).readText())) }.getOrDefault(emptyList())

  /** The active rules from the list kept on the phone; writes them for the game. Call it once per start and after each refresh. */
  fun resolve(context: Context): Active {
    val active = merge(cachedRules(context), device(context))
    val file = File(ObsidianStorage.gameHome(context), ACTIVE)
    runCatching {
      if (active.names.isEmpty()) file.delete() else file.writeText(
        JSONObject().put("rules", JSONArray(active.names)).put("api_first", active.apiFirst).put("no_flat", active.noFlat)
          .put("pack_threads", active.packThreads).toString(),
      )
    }
    if (active.names.isNotEmpty()) Diagnostics.record("compat_rules", active.names.joinToString(" | "))
    return active
  }

  /** Whether a rule says this phone does not start the game hidden behind the launcher. */
  fun noPrewarm(context: Context): Boolean = merge(cachedRules(context), device(context)).noPrewarm

  /** Downloads the list (off the main thread), keeps it and resolves again. A failure keeps the list already kept. */
  fun refresh(context: Context) {
    val answer = runCatching { UsersClient.post(JSONObject().put("action", "compat")) }.getOrNull() ?: return
    val rules = answer.optJSONArray("rules")?.takeIf { answer.optBoolean("ok") } ?: return
    runCatching { File(context.filesDir, CACHE).writeText(rules.toString()) }
    resolve(context)
  }
}

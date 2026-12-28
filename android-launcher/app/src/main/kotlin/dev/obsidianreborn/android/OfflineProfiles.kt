package dev.obsidianreborn.android

import android.content.Context
import org.json.JSONArray
import java.security.SecureRandom

/** Why a new offline name was refused; the UI turns it into a translated message. */
enum class OfflineNameProblem { LENGTH, CHARACTERS, DUPLICATE, UNKNOWN_PROFILE }

class OfflineNameException(val problem: OfflineNameProblem) :
  IllegalArgumentException("Offline name refused: $problem")

data class OfflineProfiles(
  val names: List<String>,
  val selected: String,
)

/** Local player identities for servers that permit unauthenticated connections. */
object OfflineProfileStore {
  private const val PREFS = "launcher"
  private const val NAMES_KEY = "offline_profile_names"
  private const val SELECTED_KEY = "offline_profile_selected"
  private val random = SecureRandom()

  fun load(context: Context): OfflineProfiles {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val saved = runCatching { JSONArray(prefs.getString(NAMES_KEY, "[]").orEmpty()) }
      .getOrNull()
      ?.let { array -> (0 until array.length()).mapNotNull { array.optString(it).takeIf(::isValid) } }
      .orEmpty()
    val names = saved.distinctBy(String::lowercase).ifEmpty { listOf(generateName()) }
    val selected = prefs.getString(SELECTED_KEY, null)
      ?.let { candidate -> names.firstOrNull { it.equals(candidate, ignoreCase = true) } }
      ?: names.first()
    val profiles = OfflineProfiles(names, selected)
    save(context, profiles)
    return profiles
  }

  fun add(context: Context, current: OfflineProfiles, rawName: String): OfflineProfiles {
    val name = rawName.trim()
    require(isValid(name)) { "Usa de 3 a 16 letras, números o guion bajo." }
    val existing = current.names.firstOrNull { it.equals(name, ignoreCase = true) }
    val profiles = if (existing != null) current.copy(selected = existing)
      else OfflineProfiles(current.names + name, name)
    save(context, profiles)
    return profiles
  }

  fun select(context: Context, current: OfflineProfiles, name: String): OfflineProfiles {
    val selected = current.names.firstOrNull { it.equals(name, ignoreCase = true) } ?: return current
    return current.copy(selected = selected).also { save(context, it) }
  }

  fun removeSelected(context: Context, current: OfflineProfiles): OfflineProfiles {
    if (current.names.size <= 1) return current
    dev.obsidianreborn.android.storage.SkinManager.deleteSkin(context, current.selected)
    val names = current.names.filterNot { it.equals(current.selected, ignoreCase = true) }
    return OfflineProfiles(names, names.first()).also { save(context, it) }
  }

  /** The reason [rename] would refuse [rawNew] for [old], or null when it would accept it. */
  fun renameProblem(current: OfflineProfiles, old: String, rawNew: String): OfflineNameProblem? {
    val name = rawNew.trim()
    if (current.names.none { it.equals(old, ignoreCase = true) }) return OfflineNameProblem.UNKNOWN_PROFILE
    if (name.length !in 3..16) return OfflineNameProblem.LENGTH
    if (!isValid(name)) return OfflineNameProblem.CHARACTERS
    // The name itself, recased, is not a duplicate: "steve" -> "Steve" is allowed.
    if (current.names.any { it.equals(name, ignoreCase = true) && !it.equals(old, ignoreCase = true) }) {
      return OfflineNameProblem.DUPLICATE
    }
    return null
  }

  /**
   * Renames the offline name [old] to [rawNew] in place, keeping its position in the list and the
   * selection (the renamed name stays selected if it was). Its skins and skin settings move with it.
   * @throws OfflineNameException when [renameProblem] reports a problem.
   */
  fun rename(context: Context, current: OfflineProfiles, old: String, rawNew: String): OfflineProfiles {
    renameProblem(current, old, rawNew)?.let { throw OfflineNameException(it) }
    val name = rawNew.trim()
    val existing = current.names.first { it.equals(old, ignoreCase = true) }
    if (existing == name) return current
    val names = current.names.map { if (it == existing) name else it }
    val selected = if (current.selected.equals(existing, ignoreCase = true)) name else current.selected
    dev.obsidianreborn.android.storage.SkinManager.renameProfile(context, existing, name)
    return OfflineProfiles(names, selected).also { save(context, it) }
  }

  fun isValid(name: String): Boolean =
    name.length in 3..16 && name.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' }

  private fun generateName(): String {
    val suffix = random.nextInt(100_000).toString().padStart(5, '0')
    return "Player$suffix"
  }

  private fun save(context: Context, profiles: OfflineProfiles) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .putString(NAMES_KEY, JSONArray(profiles.names).toString())
      .putString(SELECTED_KEY, profiles.selected)
      .apply()
  }
}

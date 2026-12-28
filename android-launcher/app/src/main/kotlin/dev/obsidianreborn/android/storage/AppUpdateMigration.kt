package dev.obsidianreborn.android.storage

import android.content.Context
import dev.obsidianreborn.android.BuildConfig
import java.io.File

/**
 * Obsidian (actualizaciones): runs once after each update, before anything reads the instances.
 * What an older build left behind must never keep the new one from starting (in beta.2 the only
 * way out was clearing the app's data):
 * - the engine contract each instance was bound to ([GameInstanceStore.forgetEngineContracts]);
 * - the forced compatibility choices made for the old build's crashes (`graphics-recovery.json`,
 *   `vulkan-failed`), so the new build tries Vulkan again;
 * - the driver's pipeline cache (`cache/<key>.bin`), rebuilt on the first start.
 * A downgrade only records the version. Worlds, settings and resources are not touched.
 */
object AppUpdateMigration {
  private const val KEY = "last_version_code"

  fun run(context: Context) {
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    val now = BuildConfig.VERSION_CODE.toLong()
    val last = prefs.getLong(KEY, -1L)
    if (last == now) return
    if (last < now) runCatching { migrate(context) }
      .onFailure { android.util.Log.w("Obsidian", "update migration failed", it) }
    prefs.edit().putLong(KEY, now).apply()
  }

  private fun migrate(context: Context) {
    val instances = GameInstanceStore.forgetEngineContracts(context)
    val homes = instances.items.mapNotNull { runCatching { GameInstanceStore.home(context, it.id) }.getOrNull() }
    for (home in homes.distinct()) clean(home)
  }

  internal fun clean(home: File) {
    File(home, "diagnostics/graphics-recovery.json").delete()
    File(home, "vulkan-failed").delete()
    File(home, "gl-no-flat").delete()
    File(home, "cache").listFiles { f -> f.isFile && f.name.endsWith(".bin") }?.forEach { it.delete() }
  }
}

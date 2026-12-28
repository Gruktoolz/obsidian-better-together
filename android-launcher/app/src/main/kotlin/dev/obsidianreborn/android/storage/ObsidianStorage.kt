package dev.obsidianreborn.android.storage

import android.content.Context
import dev.obsidianreborn.android.BuildConfig
import android.os.StatFs
import java.io.File

/** Game data in Android's private app directory, matching the original launcher layout. */
object ObsidianStorage {
  const val MINECRAFT_VERSION = BuildConfig.MINECRAFT_VERSION

  data class Initialization(val gameHome: File, val movedFiles: Int = 0, val shared: Boolean = false)

  /** Mutable game data for the currently selected instance. */
  fun gameHome(context: Context): File = GameInstanceStore.selectedHome(context)

  /** Original game home; remains the default instance and shared resource store. */
  fun baseGameHome(context: Context): File = File(context.filesDir, "game")

  /** Version-scoped runtime files; the game executable itself ships in the APK. */
  fun resourcesHome(context: Context): File {
    val legacy = baseGameHome(context)
    val versioned = File(legacy, "versions/$MINECRAFT_VERSION/resources")
    val unversioned = File(legacy, "resources")
    return if (versioned.isDirectory || !unversioned.isDirectory) versioned else unversioned
  }

  /** Prepare the private root without asking for broad external-storage access or copying data. */
  fun initialize(context: Context): Initialization {
    val instances = GameInstanceStore.load(context)
    val defaultHome = baseGameHome(context)
    require(defaultHome.isDirectory || defaultHome.mkdirs()) { "No se pudo crear el almacenamiento privado de Obsidian." }
    ensureInstanceStructure(defaultHome)
    val activeHome = GameInstanceStore.home(context, instances.selectedId)
    require(activeHome.isDirectory || activeHome.mkdirs()) { "No se pudo preparar la instancia seleccionada." }
    ensureInstanceStructure(activeHome)
    return Initialization(activeHome)
  }

  internal fun ensureInstanceStructure(home: File) {
    listOf(
      "versions/$MINECRAFT_VERSION", "saves", "resourcepacks", "shaderpacks",
      "obsidian-mods", "logs", "screenshots", "reports", "backups",
    ).forEach { relative ->
      val directory = File(home, relative)
      require(directory.isDirectory || directory.mkdirs()) {
        "No se pudo crear ${directory.relativeTo(home).path}."
      }
    }
  }

  fun availableBytes(context: Context): Long = runCatching {
    StatFs(gameHome(context).absolutePath).availableBytes
  }.getOrDefault(context.filesDir.usableSpace)
}

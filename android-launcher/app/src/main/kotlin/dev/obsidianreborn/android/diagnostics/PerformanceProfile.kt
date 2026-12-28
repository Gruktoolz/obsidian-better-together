package dev.obsidianreborn.android.diagnostics

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.Properties

/** Reversible limits; a journal recovers interrupted changes to both option files. */
object PerformanceProfile {
  private const val ABSENT = "__OBSIDIAN_ABSENT__"
  internal const val JOURNAL = "light-profile.pending"
  private val targets = linkedMapOf(
    "options.txt" to 1024 * 1024, "obsidian-graphics.txt" to 64 * 1024,
    "before-light-profile.properties" to 64 * 1024,
    "before-light-graphics.properties" to 64 * 1024,
    "android-lightweight-profile" to 32,
  )
  val light = linkedMapOf(
    "renderDistance" to "4", "simulationDistance" to "4", "maxFps" to "30",
    "graphicsMode" to "0", "particles" to "2", "entityDistanceScaling" to "0.5",
    "mipmapLevels" to "1",
  )
  private val lightGraphics = linkedMapOf(
    "resolutionScale" to "75", "workers" to "2", "uploadBudgetKiB" to "4096",
    "chunkUpdates" to "8", "lodDistance" to "0", "pickedShaderPack" to "",
    "hdr" to "false", "batteryMode" to "true",
  )

  /** Restores settings left behind by the removed launcher graphics profile. */
  fun restoreLegacyIfPresent(home: File) {
    if (!home.isDirectory) return
    val hasBackup = listOf(
      "before-light-profile.properties",
      "before-light-graphics.properties",
      JOURNAL,
    ).any { File(home, it).exists() }
    if (!hasBackup) return
    apply(home, false)
    File(home, "android-lightweight-profile").delete()
  }

  fun apply(home: File, enabled: Boolean) {
    check(home.isDirectory || home.mkdirs()) { "No se pudo abrir la configuración" }
    recover(home)
    val snapshot = Properties().apply {
      setProperty("schema", "1")
      for ((name, limit) in targets) {
        val file = File(home, name)
        require(!file.exists() || (file.isFile && file.length() <= limit)) {
          "La configuración no es válida: $name"
        }
        setProperty(name, if (file.exists())
          Base64.getEncoder().encodeToString(file.readBytes()) else ABSENT)
      }
    }
    write(File(home, JOURNAL), encode(snapshot))
    try {
      update(home, "options.txt", "before-light-profile.properties", light, enabled)
      update(home, "obsidian-graphics.txt", "before-light-graphics.properties", lightGraphics, enabled)
      write(File(home, "android-lightweight-profile"), (if (enabled) "1" else "0").toByteArray())
      check(File(home, JOURNAL).delete()) { "No se pudo finalizar la configuración" }
    } catch (error: Exception) {
      try { recover(home) } catch (recovery: Exception) { error.addSuppressed(recovery) }
      throw error
    }
  }

  private fun recover(home: File) {
    val journal = File(home, JOURNAL)
    if (!journal.exists()) return
    require(journal.isFile && journal.length() <= 3 * 1024 * 1024) { "La recuperación no es válida" }
    val snapshot = Properties().apply { journal.inputStream().use { load(it) } }
    require(snapshot.getProperty("schema") == "1" &&
      snapshot.stringPropertyNames() == targets.keys + "schema") { "La recuperación está incompleta" }
    val restored = targets.map { (name, limit) ->
      val value = snapshot.getProperty(name)
      val data = if (value == ABSENT) null else Base64.getDecoder().decode(value)
      require(data == null || data.size <= limit) { "El respaldo es demasiado grande" }
      val file = File(home, name)
      require(!file.exists() || file.isFile) { "No se pudo restaurar $name" }
      file to data
    }
    for ((file, data) in restored) {
      if (data == null) {
        check(!file.exists() || file.delete()) { "No se pudo restaurar la configuración" }
      } else write(file, data)
    }
    check(journal.delete()) { "No se pudo finalizar la recuperación" }
  }

  private fun update(home: File, name: String, backupName: String,
    values: Map<String, String>, enabled: Boolean) {
    val file = File(home, name)
    val lines = if (file.isFile) file.readLines() else emptyList()
    val backup = File(home, backupName)
    if (!enabled && !backup.exists()) return
    val original = Properties().apply {
      if (backup.isFile) backup.inputStream().use { load(it) }
    }
    if (backup.exists()) {
      val required = if (name == "options.txt") light.keys else
        setOf("resolutionScale", "workers", "uploadBudgetKiB", "chunkUpdates")
      require(required.all(original::containsKey)) { "El respaldo de ajustes está incompleto" }
    }
    val replacements: Map<String, String?>
    if (enabled) {
      for (key in values.keys) if (!original.containsKey(key)) {
        original[key] = lines.lastOrNull { it.substringBefore(':') == key }
          ?.substringAfter(':') ?: ABSENT
      }
      write(backup, encode(original))
      replacements = values
    } else {
      replacements = values.keys.filter(original::containsKey).associateWith {
        original.getProperty(it).takeUnless { value -> value == ABSENT }
      }
    }
    val result = lines.filterNot { it.substringBefore(':') in replacements }.toMutableList()
    for ((key, value) in replacements) if (value != null) result += "$key:$value"
    write(file, result.joinToString("\n", postfix = "\n").toByteArray())
    if (!enabled) check(backup.delete()) { "No se pudo cerrar el respaldo" }
  }

  private fun encode(properties: Properties): ByteArray =
    ByteArrayOutputStream().use { out ->
      properties.store(out, "Obsidian reversible performance settings")
      out.toByteArray()
    }

  private fun write(file: File, data: ByteArray) {
    val temp = File(file.parentFile, file.name + ".profile-tmp")
    temp.outputStream().use { output -> output.write(data); output.fd.sync() }
    check(temp.renameTo(file)) { "No se pudo guardar la configuración" }
  }
}

package dev.obsidianreborn.android.storage

import android.content.Context
import java.io.File
import java.util.UUID
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** A game data root. Player names/accounts are deliberately stored elsewhere. */
data class GameInstance(
  val id: String,
  val name: String,
  val gameVersion: String = ObsidianStorage.MINECRAFT_VERSION,
  /** Raw JSON value, retained even when a newer engine contract is not understood. */
  val engineContract: String? = null,
) {
  val isDefault: Boolean get() = id == DEFAULT_ID

  companion object {
    const val DEFAULT_ID = "default"
    const val DEFAULT_NAME = "Predeterminada"
  }
}

data class GameInstances(
  val items: List<GameInstance>, val selectedId: String, val metadataError: String? = null,
) {
  val selected: GameInstance
    get() = items.firstOrNull { it.id == selectedId }
      ?: items.firstOrNull()
      ?: GameInstance(GameInstance.DEFAULT_ID, GameInstance.DEFAULT_NAME)
}

/** Stores only stable IDs in metadata; paths are always derived under filesDir. */
object GameInstanceStore {
  private const val PREFS = "launcher"
  private const val INSTANCES_KEY = "game_instances_v1"
  private const val SELECTED_KEY = "selected_game_instance_v1"
  private const val POINTER_FILE = "active-instance.json"
  private const val RUNNING_FILE = "running-instance.json"
  private const val SCHEMA = 1
  private val idPattern = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")

  fun load(context: Context): GameInstances {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val raw = prefs.getString(INSTANCES_KEY, null)
    val header = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
    if (header != null && header.opt("schema") != SCHEMA) {
      return GameInstances(listOf(defaultInstance()), GameInstance.DEFAULT_ID,
        "El formato de instancias no es compatible. Sus datos se conservaron sin cambios.")
    }
    val parsed = raw?.let(::parse)
    val items = (parsed ?: listOf(defaultInstance())).let { values ->
      (listOf(values.firstOrNull { it.isDefault } ?: defaultInstance()) + values).distinctBy(GameInstance::id)
        .filter(::validInstance)
    }.ifEmpty { listOf(defaultInstance()) }
    val requested = prefs.getString(SELECTED_KEY, GameInstance.DEFAULT_ID).orEmpty()
    val selectedId = items.firstOrNull {
      it.id == requested && it.gameVersion == ObsidianStorage.MINECRAFT_VERSION
    }?.id ?: GameInstance.DEFAULT_ID
    val normalized = GameInstances(items, selectedId)
    if (raw != null && parsed == null) preserveCorruptMetadata(context, raw)
    // Unknown contracts/versions must not be normalized away by an older app.
    // A successful native preflight, or an explicit user action, writes the pointer.
    if (items.all { it.engineContract == null && it.gameVersion == ObsidianStorage.MINECRAFT_VERSION }) {
      persist(context, normalized)
    }
    return normalized
  }

  fun select(context: Context, current: GameInstances, id: String): GameInstances {
    require(current.metadataError == null) { current.metadataError.orEmpty() }
    val selected = current.items.firstOrNull { it.id == id }
      ?: error("La instancia seleccionada ya no existe.")
    require(selected.gameVersion == ObsidianStorage.MINECRAFT_VERSION) {
      "Esta app solo ejecuta Minecraft ${ObsidianStorage.MINECRAFT_VERSION}; la instancia se conservó."
    }
    return current.copy(selectedId = id).also { persist(context, it) }
  }

  fun create(context: Context, current: GameInstances, rawName: String): GameInstances {
    require(current.metadataError == null) { current.metadataError.orEmpty() }
    val name = rawName.trim()
    require(name.length in 1..32 && name.none(Char::isISOControl)) {
      "El nombre debe tener entre 1 y 32 caracteres."
    }
    require(current.items.none { it.name.equals(name, ignoreCase = true) }) {
      "Ya existe una instancia con ese nombre."
    }
    val instance = GameInstance(UUID.randomUUID().toString(), name)
    val root = directoryFor(context, instance)
    try {
      require(!root.exists()) { "El identificador de la instancia ya está ocupado." }
      require(root.isDirectory || root.mkdirs()) { "No hay espacio disponible para crear la instancia." }
      ObsidianStorage.ensureInstanceStructure(root)
    } catch (error: Throwable) {
      if (root.exists()) deleteWithoutFollowingLinks(root)
      throw error
    }
    return try {
      GameInstances(current.items + instance, instance.id).also { persist(context, it) }
    } catch (error: Throwable) {
      deleteWithoutFollowingLinks(root)
      throw error
    }
  }

  /** The native build is the authority for protocol, formats and content APIs.
   * Validate before touching session/options or binding metadata. Legacy profiles
   * with no engine field remain valid; rejected profiles and files are not rewritten.
   */
  fun validateAndBindEngine(
    context: Context, current: GameInstances, validate: (String) -> String,
  ): GameInstances {
    require(current.metadataError == null) { current.metadataError.orEmpty() }
    val instance = current.selected
    require(instance.gameVersion == ObsidianStorage.MINECRAFT_VERSION) {
      "Esta instancia requiere otro motor de Minecraft; sus datos se conservaron."
    }
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val before = prefs.getString(INSTANCES_KEY, null)
    val selectedBefore = prefs.getString(SELECTED_KEY, GameInstance.DEFAULT_ID)
    require(selectedBefore == current.selectedId) { "Selecciona una instancia compatible; la selección guardada no coincide." }
    val manifestFile = File(ObsidianStorage.resourcesHome(context), "obsidian-resources.json")
    require(manifestFile.isFile && manifestFile.length() in 2..(1024L * 1024L)) {
      "No se pudo leer el manifiesto de recursos del motor."
    }
    val required = JSONObject().put("minecraft", instance.gameVersion)
    instance.engineContract?.let { required.put("engine", JSONTokener(it).nextValue()) }
    val resources = JSONObject(manifestFile.readText(Charsets.UTF_8))
    val request = JSONObject().put("instance", required).put("resources", resources)
    var result = JSONObject(validate(request.toString()))
    // The one field that must match exactly is the mods' format name, and a different build wrote another:
    // the instance could then never start again (87 of 600 tester reports, 14.5%). Only that mismatch is
    // forgiven: checked again as an instance with no engine field (Minecraft version and the resources stay
    // strict) and bound to this engine. Mods of another format are the engine's to skip.
    if (result.has("error") && instance.engineContract != null &&
      result.optString("error").endsWith("contrato incompatible: mod_format.")) {
      val legacy = JSONObject().put("instance", JSONObject().put("minecraft", instance.gameVersion))
        .put("resources", resources)
      result = JSONObject(validate(legacy.toString()))
    }
    require(!result.has("error")) { result.optString("error", "El motor no es compatible con la instancia.") }
    val descriptor = result.getJSONObject("engine").toString()
    require(prefs.getString(INSTANCES_KEY, null) == before &&
      prefs.getString(SELECTED_KEY, GameInstance.DEFAULT_ID) == selectedBefore) {
      "Las instancias cambiaron durante la comprobación; vuelve a pulsar Jugar."
    }
    val bound = current.copy(items = current.items.map {
      if (it.id == instance.id) it.copy(engineContract = descriptor) else it
    })
    persist(context, bound)
    return bound
  }

  /** Deletes only a non-default instance, after the UI has explicitly confirmed it. */
  fun delete(context: Context, current: GameInstances, id: String): GameInstances {
    require(current.metadataError == null) { current.metadataError.orEmpty() }
    require(id != GameInstance.DEFAULT_ID) { "La instancia predeterminada conserva los datos anteriores." }
    val instance = current.items.firstOrNull { it.id == id }
      ?: return current
    require(runningInstanceId(context) != id) {
      "Cierra la partida de esta instancia antes de eliminarla."
    }
    val root = directoryFor(context, instance)
    val instancesRoot = File(context.filesDir, "game-instances")
    require(root.canonicalFile.parentFile == instancesRoot.canonicalFile) { "La ruta de la instancia no es válida." }
    require(!Files.isSymbolicLink(instancesRoot.toPath()) && !Files.isSymbolicLink(root.toPath())) {
      "No se eliminará una ruta redirigida fuera de Obsidian."
    }
    val remaining = current.items.filterNot { it.id == id }
    val result = GameInstances(remaining, if (current.selectedId == id) GameInstance.DEFAULT_ID else current.selectedId)
    val tombstone = File(instancesRoot, "${instance.id}.deleting-${UUID.randomUUID()}")
    var movedRoot = false
    if (root.exists()) {
      try {
        Files.move(root.toPath(), tombstone.toPath(), StandardCopyOption.ATOMIC_MOVE)
      } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        check(root.renameTo(tombstone)) { "No se pudo preparar la eliminación segura de la instancia." }
      }
      movedRoot = true
    }
    try {
      persist(context, result)
    } catch (error: Throwable) {
      if (movedRoot) {
        runCatching { Files.move(tombstone.toPath(), root.toPath(), StandardCopyOption.ATOMIC_MOVE) }
          .recoverCatching { check(tombstone.renameTo(root)) { "No se pudo restaurar la instancia tras fallar el guardado." } }
          .onFailure(error::addSuppressed)
      }
      throw error
    }
    if (movedRoot) deleteWithoutFollowingLinks(tombstone)
    return result
  }

  /** After an update: every instance of this Minecraft version is bound again to the new engine on
   * its next Play, where only the Minecraft version and the resources are checked (a contract the
   * older build wrote no longer blocks Play until the data is cleared). */
  // obsidian:hook actualizaciones
  fun forgetEngineContracts(context: Context): GameInstances {
    val current = load(context)
    if (current.metadataError != null || current.items.none { it.engineContract != null }) return current
    return current.copy(items = current.items.map {
      if (it.gameVersion == ObsidianStorage.MINECRAFT_VERSION) it.copy(engineContract = null) else it
    }).also { persist(context, it) }
  }

  fun home(context: Context, id: String): File {
    val instance = if (id == GameInstance.DEFAULT_ID) defaultInstance()
      else GameInstance(id, "", ObsidianStorage.MINECRAFT_VERSION).also {
        require(validInstance(it)) { "Identificador de instancia inválido." }
      }
    return directoryFor(context, instance)
  }

  fun selectedHome(context: Context): File {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val selectedId = prefs.getString(SELECTED_KEY, GameInstance.DEFAULT_ID)
      ?.takeIf { it == GameInstance.DEFAULT_ID || idPattern.matches(it) }
      ?: GameInstance.DEFAULT_ID
    // Keep launcher file managers/initialization away from another version's root,
    // even when the old selection remains preserved in read-only metadata.
    val compatibleId = if (selectedId == GameInstance.DEFAULT_ID) selectedId else {
      prefs.getString(INSTANCES_KEY, null)?.let(::parse)?.firstOrNull {
        it.id == selectedId && it.gameVersion == ObsidianStorage.MINECRAFT_VERSION
      }?.id ?: GameInstance.DEFAULT_ID
    }
    return home(context, compatibleId)
  }

  fun recordRunning(context: Context, id: String, pid: Int) {
    require(id == GameInstance.DEFAULT_ID || idPattern.matches(id))
    File(context.filesDir, RUNNING_FILE).writeText(
      JSONObject().put("id", id).put("pid", pid).toString(), Charsets.UTF_8,
    )
  }

  fun clearRunning(context: Context, pid: Int) {
    val file = File(context.filesDir, RUNNING_FILE)
    val savedPid = runCatching { JSONObject(file.readText()).optInt("pid", -1) }.getOrDefault(-1)
    if (savedPid == pid) file.delete()
  }

  /** Returns an instance only while its native game process is still alive. */
  fun runningInstanceId(context: Context): String? {
    val json = runCatching { JSONObject(File(context.filesDir, RUNNING_FILE).readText()) }.getOrNull() ?: return null
    val id = json.optString("id")
    val pid = json.optInt("pid", -1)
    if (!(id == GameInstance.DEFAULT_ID || idPattern.matches(id)) || pid <= 0) return null
    val commandLine = runCatching { File("/proc/$pid/cmdline").readBytes().toString(Charsets.UTF_8) }.getOrNull()
    if (commandLine == null || !commandLine.contains(":game")) {
      File(context.filesDir, RUNNING_FILE).delete()
      return null
    }
    return id
  }

  private fun defaultInstance() = GameInstance(GameInstance.DEFAULT_ID, GameInstance.DEFAULT_NAME)

  private fun directoryFor(context: Context, instance: GameInstance): File =
    if (instance.isDefault) ObsidianStorage.baseGameHome(context)
    else File(File(context.filesDir, "game-instances"), instance.id)

  private fun validInstance(instance: GameInstance): Boolean =
    (instance.isDefault || idPattern.matches(instance.id)) &&
      instance.name.length <= 32 && instance.name.none(Char::isISOControl) &&
      instance.gameVersion.matches(Regex("[A-Za-z0-9._-]{1,64}"))

  private fun parse(raw: String): List<GameInstance>? = runCatching {
    val json = JSONObject(raw)
    require(json.optInt("schema") == SCHEMA)
    val array = json.getJSONArray("instances")
    require(array.length() <= 64)
    (0 until array.length()).map { index ->
      val item = array.getJSONObject(index)
      GameInstance(
        id = item.getString("id"),
        name = item.getString("name"),
        gameVersion = item.optString("gameVersion", ObsidianStorage.MINECRAFT_VERSION),
        engineContract = if (item.has("engine")) {
          // Android exposes array serialization, but not JSONObject.valueToString.
          // Keep even null/scalar/unknown values so native preflight can reject them.
          JSONArray().put(item.get("engine")).toString().removeSurrounding("[", "]")
        } else null,
      ).also { require(validInstance(it)) }
    }.also { values -> require(values.map(GameInstance::id).distinct().size == values.size) }
  }.getOrNull()

  private fun persist(context: Context, instances: GameInstances) {
    val array = JSONArray().apply {
      instances.items.forEach { instance ->
        val item = JSONObject().put("id", instance.id).put("name", instance.name)
          .put("gameVersion", instance.gameVersion)
        instance.engineContract?.let { item.put("engine", JSONTokener(it).nextValue()) }
        put(item)
      }
    }
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val previousId = prefs.getString(SELECTED_KEY, GameInstance.DEFAULT_ID) ?: GameInstance.DEFAULT_ID
    writeActivePointer(context, instances.selectedId)
    if (!prefs.edit().putString(INSTANCES_KEY, JSONObject().put("schema", SCHEMA)
        .put("instances", array).toString()).putString(SELECTED_KEY, instances.selectedId).commit()) {
      writeActivePointer(context, previousId)
      error("No se pudo guardar la lista de instancias.")
    }
  }

  private fun writeActivePointer(context: Context, id: String) {
    val target = File(context.filesDir, POINTER_FILE)
    val temp = File(context.filesDir, "$POINTER_FILE.tmp")
    val bytes = JSONObject().put("schema", SCHEMA).put("id", id).toString().toByteArray(Charsets.UTF_8)
    temp.outputStream().use { output -> output.write(bytes); output.flush(); output.fd.sync() }
    try {
      Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
      check(temp.renameTo(target) || (target.delete() && temp.renameTo(target))) {
        "No se pudo activar la instancia seleccionada."
      }
    }
  }

  private fun preserveCorruptMetadata(context: Context, raw: String) {
    if (raw.length > 1024 * 1024) return
    runCatching {
      File(context.filesDir, "instance-metadata-corrupt-${System.currentTimeMillis()}.json")
        .writeText(raw, Charsets.UTF_8)
    }
  }

  private fun deleteWithoutFollowingLinks(file: File): Boolean {
    if (Files.isSymbolicLink(file.toPath())) return file.delete()
    if (file.isDirectory) {
      val children = file.listFiles() ?: return false
      if (children.any { !deleteWithoutFollowingLinks(it) }) return false
    }
    return file.delete()
  }
}

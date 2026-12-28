package dev.obsidianreborn.android.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import dev.obsidianreborn.android.NativeBridge
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class ShaderCompatibilityLevel {
  VERIFIED,
  EXPERIMENTAL,
  INCOMPATIBLE,
}

data class ShaderOptionItem(
  val id: String,
  val name: String,
  val description: String = "",
  val kind: String = "switch", // "switch", "slider", "choice"
  val currentValue: String = "",
  val defaultValue: String = "",
  val choices: List<String> = emptyList(),
  val min: Float = 0f,
  val max: Float = 1f,
  val step: Float = 0.1f,
  val screen: String = "",
)

data class ShaderPackInfo(
  val fileName: String,
  val name: String,
  val description: String,
  val isNative: Boolean,
  val sizeBytes: Long,
  val isActive: Boolean,
  val managed: Boolean = false,
  val managementStatus: String = "Manual",
  val compatibilityStatus: String = "Desconocido",
  val iconPath: String? = null,
  val compatibilityLevel: ShaderCompatibilityLevel = ShaderCompatibilityLevel.EXPERIMENTAL,
  val compatibilityReason: String = "",
  val options: List<ShaderOptionItem> = emptyList(),
  val profiles: List<String> = emptyList(),
  val currentProfile: String? = null,
  val profileValues: Map<String, Map<String, String>> = emptyMap(),
  val profileLabels: Map<String, String> = emptyMap(),
)

data class ResourcePackInfo(
  val fileName: String,
  val title: String,
  val description: String,
  val packFormat: Int,
  val formatLabel: String,
  val sizeBytes: Long,
  val isActive: Boolean,
  val managed: Boolean = false,
  val managementStatus: String = "Manual",
  val compatibilityStatus: String = "Desconocido",
  val priority: Int = 0,
  val iconPath: String? = null,
)

data class ObsidianModInfo(
  val fileName: String,
  val id: String,
  val name: String,
  val version: String,
  val description: String,
  val api: String,
  val side: String,
  val capabilities: List<String>,
  val isCompatible: Boolean,
  val sizeBytes: Long,
  val isActive: Boolean,
  val source: String = "Obsidian",
  val supportLabel: String = "Compatible",
  val supportSummary: String = "",
  val managed: Boolean = false,
  val managementStatus: String = "Manual",
  val compatibilityStatus: String = "Desconocido",
  val iconPath: String? = null,
)

/** Durable ownership record; SHA-256 detects later changes but does not authenticate the publisher. */
data class ManagedContentRecord(
  val id: String,
  val origin: String,
  val kind: String,
  val name: String,
  val version: String,
  val relativeFile: String,
  val hashAlgorithm: String,
  val hash: String,
  val sizeBytes: Long,
  val compatibility: String,
  val active: Boolean,
)

data class ModMetadata(
  val id: String,
  val name: String,
  val version: String,
  val description: String,
  val api: String,
  val side: String,
  val capabilities: List<String>,
)

data class RegistryContent(
  val id: String,
  val name: String,
  val summary: String,
  val kind: String,
  val version: String,
  val game: String,
  val fileName: String,
  val url: String,
  val sizeBytes: Long,
  val registryJson: String,
  val iconUrl: String? = null,
  // obsidian:hook contenido-catalogo - the full text of the catalog entry, shown in its detail sheet.
  val description: String = "",
  val authors: String = "",
  val tags: String = "",
)

data class ModrinthContent(
  val id: String,
  val slug: String,
  val name: String,
  val summary: String,
  val author: String,
  val kind: String,
  val page: String,
  val downloads: Long,
  /** Search hits only contain Modrinth version IDs, not Minecraft versions. */
  val versionIds: List<String>,
  val iconUrl: String? = null,
  val directDownloadUrl: String? = null,
  val directSizeBytes: Long = -1L,
  val directSha512: String? = null,
  val directVersion: String? = null,
  val isCurated: Boolean = false,
  val dateCreated: String? = null,
  val dateModified: String? = null,
)

object AddonManager {
  private const val CONTENT_REGISTRY_SCHEMA = 1
  private const val CONTENT_REGISTRY_FILE = "managed-content.json"
  private data class HashCacheEntry(val stamp: Long, val size: Long, val hash: String)
  private val managedHashCache = mutableMapOf<String, HashCacheEntry>()

  /** Reconcile persisted ownership against files; missing/changed records never claim ownership. */
  @Synchronized
  fun reconcileManagedContent(context: Context): List<ManagedContentRecord> {
    val home = ObsidianStorage.gameHome(context)
    val records = readManagedRecords(context).toMutableMap()
    val result = mutableListOf<ManagedContentRecord>()
    for ((key, record) in records) {
      val target = safeManagedFile(home, record.relativeFile) ?: continue
      if (target.isFile || target.isDirectory) {
        if (cachedContentHash(target) == record.hash && target.lengthOrTreeSize() == record.sizeBytes) result += record
      }
    }
    return result
  }

  fun managedStatus(context: Context, kind: String, relativeFile: String): String {
    val record = readManagedRecords(context)["$kind:$relativeFile"] ?: return "Manual · sin adoptar"
    val file = safeManagedFile(ObsidianStorage.gameHome(context), relativeFile) ?: return "Ruta no válida"
    if (!file.exists()) return "Falta el archivo"
    return if (cachedContentHash(file) == record.hash && file.lengthOrTreeSize() == record.sizeBytes) "Administrado por Obsidian" else "Modificado · sin administrar"
  }

  /** Explicit adoption validates the file before recording ownership. */
  @Synchronized
  fun adoptInstalledContent(context: Context, kind: String, fileName: String): String {
    val dir: File
    val relative: String
    val name: String
    val version: String
    val compatibility: String
    when (kind) {
      "resourcepack" -> {
        val file = File(resourcePacksDir(context), fileName)
        require(file.isFile && file.extension.equals("zip", true)) { "El paquete no existe o no es un ZIP." }
        validateResourcePackZip(file)
        val metadata = readResourcePackMetadata(file, getActiveResourcePackFileNames(context).contains(file.name))
          ?: error("No se encontraron metadatos válidos para adoptar el paquete.")
        dir = resourcePacksDir(context); relative = "resourcepacks/$fileName"; name = metadata.title
        version = metadata.packFormat.toString(); compatibility = if (metadata.packFormat >= 1 || metadata.formatLabel.startsWith("Bedrock")) "Compatible" else "Desconocido"
      }
      "shader" -> {
        val file = File(shaderPacksDir(context), fileName)
        require(file.exists()) { "El shaderpack no existe." }
        val native = if (file.isDirectory) {
          validateShaderDirectory(file)
          true
        } else {
          require(file.extension.equals("zip", true) || file.extension.equals("hshader", true)) { "El formato del shaderpack no se admite." }
          validateShaderArchive(file)
          file.extension.equals("hshader", true)
        }
        dir = shaderPacksDir(context); relative = "shaderpacks/$fileName"; name = file.nameWithoutExtension
        version = ""; compatibility = "Desconocido"
      }
      "mod" -> {
        val file = File(modsDir(context), fileName)
        require(file.isFile && file.extension.equals("hmod", true)) { "El mod no existe o no es .hmod." }
        val metadata = validateAndReadModZip(file)
        dir = modsDir(context); relative = "obsidian-mods/$fileName"; name = metadata.name; version = metadata.version
        compatibility = if (metadata.api in SUPPORTED_MOD_APIS) "Compatible" else "Incompatible"
      }
      "javacarry" -> {
        val id = fileName
        require(id.matches(Regex("[a-z0-9_]{1,64}"))) { "Identificador de contenido inválido." }
        val folder = File(modsDir(context), id)
        require(folder.isDirectory && folder.walkTopDown().any { it.isFile }) { "No hay datos portados para adoptar." }
        val metadata = File(javaModsMetadataDir(context), "$id.json")
        require(metadata.isFile && JSONObject(metadata.readText()).optString("id") == id) { "Faltan metadatos válidos del contenido portado." }
        val json = JSONObject(metadata.readText())
        dir = modsDir(context); relative = "obsidian-mods/$id"; name = json.optString("name", id)
        version = json.optString("version"); compatibility = "Parcial · datos portados"
      }
      else -> error("Tipo de contenido no reconocido.")
    }
    val file = File(dir, fileName)
    val active = when (kind) {
      "resourcepack" -> getActiveResourcePackFileNames(context).contains(fileName)
      "shader" -> getActiveShaderPack(context).let { it == fileName || it == file.nameWithoutExtension }
      "javacarry" -> getActiveModIds(context).contains(fileName)
      else -> getActiveModIds(context).contains(validateAndReadModZip(file).id)
    }
    registerManaged(context, ManagedContentRecord(
      UUID.randomUUID().toString(), "adopted_local", kind, name, version, relative,
      "SHA-256", contentHash(file), file.lengthOrTreeSize(), compatibility, active,
    ))
    return "${name} quedó adoptado y ahora Obsidian puede administrarlo."
  }

  private fun validateShaderArchive(file: File, native: Boolean = file.extension.equals("hshader", true)) {
    ZipFile(file).use { zip ->
      val entries = zip.entries()
      var count = 0
      var total = 0L
      var manifest = false
      while (entries.hasMoreElements()) {
        val entry = entries.nextElement(); count++
        require(count <= MAX_ZIP_ENTRIES) { "El shaderpack contiene demasiadas entradas." }
        val name = entry.name.replace('\\', '/')
        require(!name.startsWith("/") && !name.split('/').contains("..") && name.none { it.isISOControl() }) { "El shaderpack contiene una ruta insegura." }
        total += entry.size.coerceAtLeast(0L)
        require(total <= 256L * 1024 * 1024) { "El shaderpack supera el límite de tamaño." }
        if (name == "obsidian-shaders.toml") manifest = true
      }
      require(count > 0) { "El shaderpack está vacío." }
      if (native) require(manifest) { "El .hshader no contiene obsidian-shaders.toml." }
    }
  }

  private fun validateShaderDirectory(directory: File) {
    val root = directory.canonicalFile
    require(File(root, "obsidian-shaders.toml").isFile) { "La carpeta no contiene obsidian-shaders.toml." }
    var count = 0
    var total = 0L
    root.walkTopDown().forEach { child ->
      count++
      require(count <= MAX_ZIP_ENTRIES) { "El shaderpack contiene demasiados elementos." }
      require(child.canonicalFile.toPath().startsWith(root.toPath())) { "La carpeta contiene una ruta fuera del shaderpack." }
      if (child.isFile) { total += child.length(); require(total <= 256L * 1024 * 1024) { "El shaderpack supera el límite de tamaño." } }
    }
  }

  private fun registryFile(context: Context) = File(ObsidianStorage.gameHome(context), CONTENT_REGISTRY_FILE)

  private fun readManagedRecords(context: Context): Map<String, ManagedContentRecord> {
    val file = registryFile(context)
    if (!file.isFile) return emptyMap()
    return runCatching {
      val root = JSONObject(file.readText(StandardCharsets.UTF_8))
      require(root.optInt("schema", -1) == CONTENT_REGISTRY_SCHEMA)
      val items = root.getJSONArray("items")
      buildMap {
        for (i in 0 until items.length()) {
          val item = items.getJSONObject(i)
          val r = ManagedContentRecord(
            item.getString("id"), item.getString("origin"), item.getString("kind"), item.getString("name"),
            item.optString("version"), item.getString("relative_file"), item.getString("hash_algorithm"),
            item.getString("hash"), item.getLong("size_bytes"), item.optString("compatibility", "Desconocido"), item.optBoolean("active"),
          )
          if (safeManagedFile(ObsidianStorage.gameHome(context), r.relativeFile) != null && r.hashAlgorithm == "SHA-256") put("${r.kind}:${r.relativeFile}", r)
        }
      }
    }.getOrDefault(emptyMap())
  }

  @Synchronized
  private fun registerManaged(context: Context, record: ManagedContentRecord) {
    val records = readManagedRecords(context).toMutableMap()
    records["${record.kind}:${record.relativeFile}"] = record
    writeManagedRecords(context, records)
  }

  @Synchronized
  private fun writeManagedRecords(context: Context, records: Map<String, ManagedContentRecord>) {
    val root = JSONObject().put("schema", CONTENT_REGISTRY_SCHEMA).put("items", JSONArray().apply {
      records.values.sortedBy { it.relativeFile }.forEach { r ->
        put(JSONObject().put("id", r.id).put("origin", r.origin).put("kind", r.kind).put("name", r.name)
          .put("version", r.version).put("relative_file", r.relativeFile).put("hash_algorithm", r.hashAlgorithm)
          .put("hash", r.hash).put("size_bytes", r.sizeBytes).put("compatibility", r.compatibility).put("active", r.active))
      }
    })
    val file = AtomicFile(registryFile(context))
    val stream = file.startWrite()
    try {
      stream.write(root.toString().toByteArray(StandardCharsets.UTF_8))
      stream.fd.sync()
      file.finishWrite(stream)
    } catch (error: Exception) {
      file.failWrite(stream)
      throw error
    }
  }

  private fun safeManagedFile(home: File, relative: String): File? {
    if (relative.isBlank() || relative.startsWith('/') || relative.contains('\\') || relative.split('/').any { it.isBlank() || it == "." || it == ".." }) return null
    val root = home.canonicalFile
    val target = File(root, relative).canonicalFile
    return target.takeIf { it.toPath().startsWith(root.toPath()) }
  }

  private fun contentHash(file: File): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    if (file.isDirectory) {
      file.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(file).invariantSeparatorsPath }.forEach { child ->
        digest.update(child.relativeTo(file).invariantSeparatorsPath.toByteArray(StandardCharsets.UTF_8)); digest.update(0)
        child.inputStream().use { input -> val buffer = ByteArray(64 * 1024); while (true) { val n=input.read(buffer); if (n<0) break; digest.update(buffer,0,n) } }
      }
    } else file.inputStream().use { input -> val buffer = ByteArray(64 * 1024); while (true) { val n=input.read(buffer); if (n<0) break; digest.update(buffer,0,n) } }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
  }

  /** Hash once per unchanged file during a library refresh; destructive operations always hash again. */
  @Synchronized
  private fun cachedContentHash(file: File): String {
    val key = file.canonicalPath
    val size = file.lengthOrTreeSize()
    val stamp = if (file.isDirectory) file.walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() } ?: file.lastModified() else file.lastModified()
    val cached = managedHashCache[key]
    if (cached != null && cached.size == size && cached.stamp == stamp) return cached.hash
    val hash = contentHash(file)
    managedHashCache[key] = HashCacheEntry(stamp, size, hash)
    return hash
  }

  private fun File.lengthOrTreeSize(): Long = if (isDirectory) walkTopDown().filter { it.isFile }.sumOf { it.length() } else length()

  /** Install by staging and atomically replacing only files already owned by this manager. */
  private fun commitManagedFile(
    context: Context, kind: String, origin: String, id: String, name: String, version: String,
    compatibility: String, staged: File, destination: File, afterCommit: () -> Unit,
  ) {
    val relative = destination.relativeTo(ObsidianStorage.gameHome(context)).invariantSeparatorsPath
    require(safeManagedFile(ObsidianStorage.gameHome(context), relative) == destination.canonicalFile) { "Destino de instalación fuera de la instancia." }
    val recordsBefore = readManagedRecords(context)
    if (destination.exists()) {
      val old = recordsBefore["$kind:$relative"]
      require(old != null && contentHash(destination) == old.hash) { "Ya existe un archivo manual o modificado con ese nombre; no se reemplazó." }
    }
    val backup = File(destination.parentFile, ".${destination.name}.${UUID.randomUUID()}.bak")
    var movedOld = false
    var preserveBackup = false
    try {
      if (destination.exists()) { Files.move(destination.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE); movedOld = true }
      Files.move(staged.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
      val old = recordsBefore["$kind:$relative"]
      registerManaged(context, ManagedContentRecord(
        old?.id ?: id, origin, kind, name, version, relative, "SHA-256", contentHash(destination), destination.lengthOrTreeSize(), compatibility, false,
      ))
      afterCommit()
      backup.delete()
    } catch (error: Exception) {
      destination.deleteRecursivelyOrFile()
      if (movedOld && backup.exists()) {
        try { Files.move(backup.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE) }
        catch (restoreError: Exception) { preserveBackup = true; error.addSuppressed(restoreError) }
      }
      try { writeManagedRecords(context, recordsBefore) } catch (registryError: Exception) { error.addSuppressed(registryError) }
      throw error
    } finally { if (!preserveBackup) backup.deleteRecursivelyOrFile() }
  }

  private fun File.deleteRecursivelyOrFile() { if (isDirectory) deleteRecursively() else delete() }

  private fun updateManagedActive(context: Context, kind: String, relative: String, active: Boolean) {
    val records = readManagedRecords(context).toMutableMap()
    val key = "$kind:$relative"
    val item = records[key] ?: return
    val file = safeManagedFile(ObsidianStorage.gameHome(context), relative) ?: return
    if (file.exists() && contentHash(file) == item.hash) {
      records[key] = item.copy(active = active)
      writeManagedRecords(context, records)
    }
  }

  private fun removeManagedRecord(context: Context, kind: String, relative: String) {
    val records = readManagedRecords(context).toMutableMap()
    if (records.remove("$kind:$relative") != null) writeManagedRecords(context, records)
  }

  private fun ownershipHashMatches(context: Context, kind: String, relative: String): Boolean {
    val record = readManagedRecords(context)["$kind:$relative"] ?: return false
    val file = safeManagedFile(ObsidianStorage.gameHome(context), relative) ?: return false
    return file.exists() && file.lengthOrTreeSize() == record.sizeBytes && contentHash(file) == record.hash
  }
  /** Obsidian's own shader API versions the engine reads (`obsidian-shader-api`: V0_1, V0_2). */
  private val SUPPORTED_SHADER_APIS = setOf("0.1", "0.2")
  private const val REGISTRY_INDEX_URL = "https://obsidian-rust.github.io/obsidian-mods/index.json"
  private const val REGISTRY_FILE_PREFIX = "https://github.com/Gruktoolz/obsidian-better-together-mods/releases/download/"
  private const val MAX_REGISTRY_INDEX_BYTES = 8L * 1024 * 1024
  private val MODRINTH_FILE_HOSTS = setOf("cdn.modrinth.com", "cdn-raw.modrinth.com")
  private val REGISTRY_REDIRECT_HOSTS = setOf(
    "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com",
  )

  /** Fetch a bounded, validated registry index; use a recent private cache when offline. */
  fun loadRegistry(context: Context, forceRefresh: Boolean = false): List<RegistryContent> {
    val cache = File(ObsidianStorage.gameHome(context), "registry/index.json")
    val stamp = File(cache.parentFile, "index.timestamp")
    val raw = try {
      if (!forceRefresh && cache.isFile && System.currentTimeMillis() - stamp.readText().toLongOrNull().orZero() < 10 * 60 * 1000L) {
        cache.readText(StandardCharsets.UTF_8)
      } else {
        val fresh = readHttps(REGISTRY_INDEX_URL, MAX_REGISTRY_INDEX_BYTES, allowRedirectHosts = setOf("obsidian-rust.github.io"))
        JSONObject(fresh).getInt("schema").also { require(it <= 1) { "El catálogo requiere una versión nueva de Obsidian." } }
        cache.parentFile?.mkdirs()
        val staged = File(cache.parentFile, "index-${UUID.randomUUID()}.tmp")
        staged.writeText(fresh, StandardCharsets.UTF_8)
        Files.move(staged.toPath(), cache.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        stamp.writeText(System.currentTimeMillis().toString())
        fresh
      }
    } catch (error: Exception) {
      if (!cache.isFile) throw error
      cache.readText(StandardCharsets.UTF_8)
    }

    val index = JSONObject(raw)
    require(index.optInt("schema", -1) == 1) { "El catálogo tiene un formato no compatible." }
    val supportedModApiLevel = NativeBridge.obsidianModApiLevel()
    val projects = index.optJSONArray("projects") ?: JSONArray()
    val result = mutableListOf<RegistryContent>()
    for (i in 0 until projects.length()) {
      val project = projects.optJSONObject(i) ?: continue
      val kind = project.optString("kind")
      // obsidian:hook contenido-catalogo - `shader` (.hshader, native shader packs) joins mods and packs.
      if (kind != "mod" && kind != "resourcepack" && kind != "shader") continue
      val id = project.optString("id")
      val name = project.optString("name")
      if (!id.matches(Regex("[a-z0-9_]{1,64}")) || name.isBlank()) continue
      val versions = project.optJSONArray("versions") ?: continue
      for (j in 0 until versions.length()) {
        val version = versions.optJSONObject(j) ?: continue
        if (version.optString("game") != "26.3") continue
        val file = version.optJSONObject("file") ?: continue
        val url = file.optString("url")
        val fileName = file.optString("name")
        val size = file.optLong("size", -1)
        val expectedExt = when (kind) { "mod" -> ".hmod"; "shader" -> ".hshader"; else -> ".zip" }
        if (!url.startsWith(REGISTRY_FILE_PREFIX) || !fileName.endsWith(expectedExt) ||
          !fileName.matches(Regex("[A-Za-z0-9_.+\\-]{1,128}")) || size !in 1..(64L * 1024 * 1024)) continue
        val revoked = index.optJSONArray("revoked") ?: JSONArray()
        val isRevoked = (0 until revoked.length()).any { r ->
          val item = revoked.optJSONObject(r) ?: return@any false
          item.optString("id") == id && (item.isNull("sha256") || item.optString("sha256").equals(file.optString("sha256"), true))
        }
        if (isRevoked) continue
        if (kind == "mod") {
          val apiLevel = version.optInt("api_level", 0)
          if (apiLevel > supportedModApiLevel) continue
        }
        if (kind == "shader" && version.optString("api") !in SUPPORTED_SHADER_APIS) continue
        val iconUrl = project.optString("icon_url").takeIf(String::isNotBlank) ?: project.optString("icon").takeIf(String::isNotBlank)
        result += RegistryContent(
          id = id, name = name, summary = project.optString("summary"), kind = kind,
          version = version.optString("version"), game = version.optString("game"), fileName = fileName,
          url = url, sizeBytes = size, registryJson = raw, iconUrl = iconUrl,
          description = project.optString("description"),
          authors = project.optJSONArray("authors")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } } ?: "",
          tags = project.optJSONArray("tags")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } } ?: "",
        )
        break // versions are newest first; expose one compatible version per project
      }
    }
    return result.sortedWith(compareBy<RegistryContent> { it.kind }.thenBy { it.name.lowercase() })
  }

  /** Download a registry file, verify it in the Rust registry implementation, then atomically install. */
  fun installRegistryContent(context: Context, item: RegistryContent): String {
    require(item.url.startsWith(REGISTRY_FILE_PREFIX)) { "El enlace no pertenece al registro de Obsidian." }
    val stageDir = File(ObsidianStorage.gameHome(context), "registry/staging").apply { mkdirs() }
    val staged = File(stageDir, "${UUID.randomUUID()}.part")
    try {
      downloadHttps(item.url, staged, item.sizeBytes)
      val verification = NativeBridge.verifyRegistryFile(item.registryJson, item.id, item.version, staged.absolutePath)
      require(verification == "verified" || verification == "unsigned") {
        verification.removePrefix("error:").ifBlank { "El archivo no superó la verificación del registro." }
      }
      if (item.kind == "mod") {
        validateAndReadModZip(staged)
        val destination = File(modsDir(context), "${item.id}-${sanitizeFileName(item.version)}.hmod")
        val metadata = validateAndReadModZip(staged)
        commitManagedFile(context, "mod", "obsidian_registry", item.id, metadata.name, metadata.version,
          if (metadata.api in SUPPORTED_MOD_APIS) "Compatible" else "Incompatible", staged, destination) {
          writeModEnabled(context, metadata.id, enable = false)
          notifyRuntime(context, "mods")
        }
        return "Mod ${metadata.name} instalado y verificado${if (verification == "unsigned") " por hash" else " con firma"}; quedó desactivado."
      }

      // obsidian:hook contenido-catalogo
      if (item.kind == "shader") {
        // obsidian:hook contenido-catalogo
        validateShaderArchive(staged, native = true)
        val destination = File(shaderPacksDir(context), "${item.id}-${sanitizeFileName(item.version)}.hshader")
        commitManagedFile(context, "shader", "obsidian_registry", item.id, item.name, item.version,
          "Compatible", staged, destination) { notifyRuntime(context, "display") }
        return "Shader ${item.name} instalado y verificado${if (verification == "unsigned") " por hash" else " con firma"}; elígelo en Gráficos › Shaders."
      }

      normalizeResourcePackZip(staged)
      validateResourcePackZip(staged)
      val destination = File(resourcePacksDir(context), "${item.id}-${sanitizeFileName(item.version)}.zip")
      val metadata = readResourcePackMetadata(staged, false) ?: error("El paquete no tiene metadatos compatibles.")
      commitManagedFile(context, "resourcepack", "obsidian_registry", item.id, metadata.title, item.version,
        "Desconocido", staged, destination) { toggleResourcePack(context, destination.name, enable = true) }
      return "Paquete ${metadata.title} instalado, verificado y activado."
    } finally {
      staged.delete()
    }
  }

  private fun downloadHttps(url: String, destination: File, expectedBytes: Long) {
    require(expectedBytes in 1..(64L * 1024 * 1024)) { "Tamaño del archivo fuera del límite permitido." }
    var current = URL(url)
    repeat(6) { redirectCount ->
      require(current.protocol == "https") { "La descarga debe usar HTTPS." }
      val connection = current.openConnection() as HttpURLConnection
      connection.connectTimeout = 15_000
      connection.readTimeout = 30_000
      connection.instanceFollowRedirects = false
      connection.setRequestProperty("User-Agent", "Obsidian-Android/registry")
      try {
        val code = connection.responseCode
        if (code in 300..399) {
          require(redirectCount < 5) { "Demasiadas redirecciones al descargar." }
          val location = connection.getHeaderField("Location") ?: error("Redirección sin destino.")
          val next = URL(current, location)
          require(next.protocol == "https" && next.host.lowercase() in REGISTRY_REDIRECT_HOSTS) {
            "El servidor redirigió la descarga a un dominio no permitido."
          }
          current = next
          return@repeat
        }
        require(code == HttpURLConnection.HTTP_OK) { "El servidor respondió HTTP $code." }
        val length = connection.contentLengthLong
        require(length < 0 || length == expectedBytes) { "El tamaño descargado no coincide con el catálogo." }
        connection.inputStream.use { input ->
          FileOutputStream(destination).use { output ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
              val count = input.read(buffer)
              if (count < 0) break
              total += count
              require(total <= expectedBytes) { "La descarga supera el tamaño anunciado." }
              output.write(buffer, 0, count)
            }
            require(total == expectedBytes) { "La descarga quedó incompleta." }
            output.fd.sync()
          }
        }
        return
      } finally {
        connection.disconnect()
      }
    }
    error("No se pudo completar la descarga.")
  }

  private fun readHttps(url: String, maxBytes: Long, allowRedirectHosts: Set<String>): String {
    var current = URL(url)
    repeat(6) { redirectCount ->
      require(current.protocol == "https")
      val connection = current.openConnection() as HttpURLConnection
      connection.connectTimeout = 10_000
      connection.readTimeout = 15_000
      connection.instanceFollowRedirects = false
      try {
        val code = connection.responseCode
        if (code in 300..399) {
          require(redirectCount < 5)
          val next = URL(current, connection.getHeaderField("Location") ?: error("Redirección sin destino."))
          require(next.protocol == "https" && next.host.lowercase() in allowRedirectHosts)
          current = next
          return@repeat
        }
        require(code == HttpURLConnection.HTTP_OK) { "El catálogo respondió HTTP $code." }
        connection.inputStream.use { input ->
          val output = java.io.ByteArrayOutputStream()
          val buffer = ByteArray(32 * 1024)
          var total = 0L
          while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "El catálogo superó el tamaño máximo." }
            output.write(buffer, 0, count)
          }
          return output.toByteArray().toString(StandardCharsets.UTF_8)
        }
      } finally {
        connection.disconnect()
      }
    }
    error("No se pudo descargar el catálogo.")
  }

  private fun Long?.orZero(): Long = this ?: 0L
  fun notifyRuntime(context: Context, category: String) {
    require(category == "packs" || category == "mods" || category == "display")
    val target = File(ObsidianStorage.gameHome(context), "launcher-$category.revision")
    val staged = File(target.parentFile, "${target.name}.tmp")
    staged.writeText(UUID.randomUUID().toString())
    check(staged.renameTo(target)) { "No se pudo notificar el cambio al juego." }
  }
  private const val MAX_PACK_UNCOMPRESSED_BYTES = 500L * 1024 * 1024 // 500 MB
  private const val MAX_MOD_UNCOMPRESSED_BYTES = 64L * 1024 * 1024 // 64 MB
  private const val MAX_ZIP_ENTRIES = 10_000

  fun resourcePacksDir(context: Context): File =
    File(ObsidianStorage.gameHome(context), "resourcepacks").apply { mkdirs() }


  fun shaderPacksDir(context: Context): File =
    File(ObsidianStorage.gameHome(context), "shaderpacks").apply { mkdirs() }

  fun graphicsConfigFile(context: Context): File =
    File(ObsidianStorage.gameHome(context), "obsidian-graphics.txt")

  fun getActiveShaderPack(context: Context): String {
    val gfxFile = graphicsConfigFile(context)
    if (gfxFile.exists()) {
      var gfxActive = ""
      runCatching {
        gfxFile.forEachLine { line ->
          if (line.startsWith("pickedShaderPack:")) {
            gfxActive = line.substringAfter("pickedShaderPack:").trim()
          }
        }
      }
      if (gfxActive.isNotEmpty()) return gfxActive
    }
    val file = optionsFile(context)
    if (!file.exists()) return ""
    var active = ""
    runCatching {
      file.forEachLine { line ->
        if (line.startsWith("pickedShaderPack:")) {
          active = line.substringAfter("pickedShaderPack:").trim()
        }
      }
    }
    return active
  }

  fun getResourcePackIcon(context: Context, fileName: String): File? {
    val dir = resourcePacksDir(context)
    val packFile = File(dir, fileName)
    if (!packFile.exists()) return null
    val cacheDir = File(context.cacheDir, "pack_icons").apply { if (!exists()) mkdirs() }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val cachedIcon = File(cacheDir, "$safeName.png")
    if (cachedIcon.exists() && cachedIcon.length() > 0 && cachedIcon.lastModified() >= packFile.lastModified()) {
      return cachedIcon
    }
    return try {
      if (packFile.isDirectory) {
        val f = File(packFile, "pack.png").takeIf { it.exists() && it.isFile }
          ?: File(packFile, "pack_icon.png").takeIf { it.exists() && it.isFile }
        if (f != null) {
          f.copyTo(cachedIcon, overwrite = true)
          cachedIcon
        } else null
      } else {
        ZipFile(packFile).use { zip ->
          val entry = zip.getEntry("pack.png")
            ?: zip.getEntry("pack_icon.png")
            ?: zip.entries().asSequence().firstOrNull {
              it.name.equals("pack.png", true) || it.name.equals("pack_icon.png", true)
            }
          if (entry != null) {
            zip.getInputStream(entry).use { input ->
              cachedIcon.outputStream().use { output -> input.copyTo(output) }
            }
            cachedIcon
          } else null
        }
      }
    } catch (_: Exception) {
      null
    }
  }

  fun getShaderPackIcon(context: Context, fileName: String): File? {
    val dir = shaderPacksDir(context)
    val packFile = File(dir, fileName)
    if (!packFile.exists()) return null
    val cacheDir = File(context.cacheDir, "shader_icons").apply { if (!exists()) mkdirs() }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val cachedIcon = File(cacheDir, "$safeName.png")
    if (cachedIcon.exists() && cachedIcon.length() > 0 && cachedIcon.lastModified() >= packFile.lastModified()) {
      return cachedIcon
    }
    return try {
      if (packFile.isDirectory) {
        val f = File(packFile, "pack.png").takeIf { it.exists() && it.isFile }
          ?: File(packFile, "icon.png").takeIf { it.exists() && it.isFile }
        if (f != null) {
          f.copyTo(cachedIcon, overwrite = true)
          cachedIcon
        } else null
      } else if (packFile.extension.equals("zip", ignoreCase = true)) {
        ZipFile(packFile).use { zip ->
          val entry = zip.getEntry("pack.png")
            ?: zip.getEntry("icon.png")
            ?: zip.entries().asSequence().firstOrNull {
              it.name.equals("pack.png", true) || it.name.equals("icon.png", true)
            }
          if (entry != null) {
            zip.getInputStream(entry).use { input ->
              cachedIcon.outputStream().use { output -> input.copyTo(output) }
            }
            cachedIcon
          } else null
        }
      } else null
    } catch (_: Exception) {
      null
    }
  }

  fun getModIcon(context: Context, fileName: String, modId: String): File? {
    val dir = modsDir(context)
    val cacheDir = File(context.cacheDir, "mod_icons").apply { if (!exists()) mkdirs() }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val cachedIcon = File(cacheDir, "$safeName.png")
    if (cachedIcon.exists() && cachedIcon.length() > 0) return cachedIcon
    return try {
      if (fileName.startsWith("java:")) {
        val folder = File(dir, modId)
        val icon = File(folder, "icon.png").takeIf { it.exists() && it.isFile }
          ?: File(folder, "assets/$modId/icon.png").takeIf { it.exists() && it.isFile }
        if (icon != null) {
          icon.copyTo(cachedIcon, overwrite = true)
          cachedIcon
        } else null
      } else {
        val file = File(dir, fileName)
        if (file.exists() && file.extension.equals("hmod", ignoreCase = true)) {
          ZipFile(file).use { zip ->
            val entry = zip.getEntry("icon.png")
              ?: zip.getEntry("assets/$modId/icon.png")
              ?: zip.entries().asSequence().firstOrNull { it.name.endsWith("icon.png", true) }
            if (entry != null) {
              zip.getInputStream(entry).use { input ->
                cachedIcon.outputStream().use { output -> input.copyTo(output) }
              }
              cachedIcon
            } else null
          }
        } else null
      }
    } catch (_: Exception) {
      null
    }
  }

  fun getShaderPackConfigFile(context: Context, fileName: String): File {
    val dir = shaderPacksDir(context)
    val txtName = if (fileName.endsWith(".txt")) fileName else "$fileName.txt"
    return File(dir, txtName)
  }

  fun readShaderPackConfig(context: Context, fileName: String): Map<String, String> {
    val file = getShaderPackConfigFile(context, fileName)
    if (!file.exists()) return emptyMap()
    val map = mutableMapOf<String, String>()
    file.forEachLine(StandardCharsets.UTF_8) { line ->
      val trimmed = line.trim()
      if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
        val eq = trimmed.indexOf('=')
        if (eq > 0) {
          val key = trimmed.substring(0, eq).trim()
          val value = trimmed.substring(eq + 1).trim()
          map[key] = value
        }
      }
    }
    return map
  }

  fun saveShaderPackConfig(context: Context, fileName: String, values: Map<String, String>) {
    val file = getShaderPackConfigFile(context, fileName)
    if (values.isEmpty()) {
      if (file.exists()) file.delete()
      notifyRuntime(context, "display")
      return
    }
    val content = values.entries.joinToString("\n") { "${it.key}=${it.value}" } + "\n"
    file.writeText(content, StandardCharsets.UTF_8)
    notifyRuntime(context, "display")
  }

  fun saveShaderPackOption(context: Context, fileName: String, key: String, value: String) {
    val current = readShaderPackConfig(context, fileName).toMutableMap()
    current[key] = value
    saveShaderPackConfig(context, fileName, current)
  }

  fun resetShaderPackConfig(context: Context, fileName: String) {
    val file = getShaderPackConfigFile(context, fileName)
    if (file.exists()) file.delete()
    notifyRuntime(context, "display")
  }

  fun parseProfilesFromProperties(propertiesText: String): Map<String, Map<String, String>> {
    val result = mutableMapOf<String, MutableMap<String, String>>()
    propertiesText.lineSequence().forEach { line ->
      val trimmed = line.trim()
      if (trimmed.startsWith("profile.") && trimmed.contains('=')) {
        val afterDot = trimmed.substring("profile.".length)
        val pName = afterDot.substringBefore('=').trim()
        val vals = afterDot.substringAfter('=').trim()
        if (pName.isNotEmpty() && !pName.equals("comment", ignoreCase = true)) {
          val map = result.getOrPut(pName) { mutableMapOf() }
          vals.split("\\s+".toRegex()).forEach { pair ->
            val p = pair.trim()
            if (p.isNotEmpty()) {
              if (p.contains('=')) {
                val (k, v) = p.split('=', limit = 2)
                if (k.isNotBlank()) map[k.trim()] = v.trim()
              } else if (p.contains(':')) {
                val (k, v) = p.split(':', limit = 2)
                if (k.isNotBlank()) map[k.trim()] = v.trim()
              } else if (p.startsWith('!')) {
                val k = p.substring(1).trim()
                if (k.isNotBlank()) map[k] = "false"
              } else {
                map[p] = "true"
              }
            }
          }
        }
      }
    }
    return result
  }

  fun setShaderPackProfile(context: Context, fileName: String, profileName: String) {
    val file = File(shaderPacksDir(context), fileName)
    val propertiesText = readPackFileText(file, "shaders.properties")
      ?: readPackFileText(file, "shaders/shaders.properties")
      ?: ""
    val allProfiles = parseProfilesFromProperties(propertiesText)
    val profileValues = allProfiles[profileName] ?: emptyMap()
    val config = readShaderPackConfig(context, fileName).toMutableMap()
    config["profile"] = profileName
    config.putAll(profileValues)
    saveShaderPackConfig(context, fileName, config)
  }

  fun readPackFileText(file: File, relativePath: String): String? {
    if (file.isDirectory) {
      val direct = File(file, relativePath)
      if (direct.isFile) return direct.readText(StandardCharsets.UTF_8)
      val inShaders = File(file, "shaders/$relativePath")
      if (inShaders.isFile) return inShaders.readText(StandardCharsets.UTF_8)
      return null
    }
    if (file.isFile && file.extension.equals("zip", ignoreCase = true)) {
      try {
        ZipFile(file).use { zip ->
          val entry = zip.getEntry(relativePath) ?: zip.getEntry("shaders/$relativePath")
          if (entry != null) {
            return zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
          }
        }
      } catch (_: Throwable) {
        return null
      }
    }
    return null
  }

  fun inspectShaderPack(context: Context, file: File, activePack: String): ShaderPackInfo {
    val fileName = file.name
    val baseName = file.nameWithoutExtension
    val isNative = fileName.endsWith(".hshader", ignoreCase = true) || File(file, "obsidian-shaders.toml").exists()
    val savedConfig = readShaderPackConfig(context, fileName)
    val iconFile = getShaderPackIcon(context, fileName)
    val sizeBytes = if (file.isDirectory) file.walkTopDown().sumOf { it.length() } else file.length()
    val isActive = fileName == activePack || baseName == activePack

    var compLevel = if (isNative) ShaderCompatibilityLevel.VERIFIED else ShaderCompatibilityLevel.EXPERIMENTAL
    var compReason = if (isNative) {
      "Shaderpack nativo WGSL verificado para Obsidian (Vulkan/wgpu)"
    } else {
      "Experimental: Shaderpack clásico Iris/GLSL (traducción dinámica a WGSL)"
    }
    val optionsList = mutableListOf<ShaderOptionItem>()
    val profilesList = mutableListOf<String>()
    val profilesMap = mutableMapOf<String, Map<String, String>>()
    val profileLabels = mutableMapOf<String, String>()

    if (isNative) {
      val tomlText = if (file.isDirectory) {
        File(file, "obsidian-shaders.toml").takeIf { it.isFile }?.readText(StandardCharsets.UTF_8)
      } else {
        readPackFileText(file, "obsidian-shaders.toml")
      }
      if (tomlText != null) {
        val optionBlocks = tomlText.split("[[options]]").drop(1)
        for (block in optionBlocks) {
          val lines = block.lines()
          var id = ""
          var name = ""
          var desc = ""
          var kind = "switch"
          for (l in lines) {
            val t = l.trim()
            if (t.startsWith("[[")) break
            if (t.startsWith("id =")) id = t.substringAfter('=').trim().removeSurrounding("\"")
            if (t.startsWith("name =")) name = t.substringAfter('=').trim().removeSurrounding("\"")
            if (t.startsWith("description =")) desc = t.substringAfter('=').trim().removeSurrounding("\"")
            if (t.startsWith("kind =")) {
              val kVal = t.substringAfter('=').trim().lowercase()
              kind = if (kVal.contains("bool")) "switch" else if (kVal.contains("float") || kVal.contains("int")) "slider" else "choice"
            }
          }
          if (id.isNotEmpty()) {
            val cur = savedConfig[id] ?: "true"
            optionsList.add(
              ShaderOptionItem(
                id = id,
                name = name.ifEmpty { id },
                description = desc,
                kind = kind,
                currentValue = cur,
                defaultValue = "true",
              )
            )
          }
        }
      }
    } else {
      var hasGsh = false
      var hasCsh = false
      var hasShadersDir = false

      if (file.isFile && file.extension.equals("zip", ignoreCase = true)) {
        try {
          ZipFile(file).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
              val e = entries.nextElement()
              val entryName = e.name.replace('\\', '/')
              if (entryName.startsWith("shaders/")) hasShadersDir = true
              if (entryName.endsWith(".gsh", ignoreCase = true)) hasGsh = true
              if (entryName.endsWith(".csh", ignoreCase = true)) hasCsh = true
            }
          }
        } catch (_: Throwable) {
          compLevel = ShaderCompatibilityLevel.INCOMPATIBLE
          compReason = "No se pudo leer el archivo comprimido."
        }
      } else if (file.isDirectory) {
        hasShadersDir = File(file, "shaders").isDirectory
        file.walkTopDown().forEach { f ->
          if (f.name.endsWith(".gsh", ignoreCase = true)) hasGsh = true
          if (f.name.endsWith(".csh", ignoreCase = true)) hasCsh = true
        }
      }

      if (!hasShadersDir) {
        compLevel = ShaderCompatibilityLevel.INCOMPATIBLE
        compReason = "Estructura no válida: falta la carpeta shaders/ en el paquete."
      } else if (hasGsh || hasCsh) {
        compLevel = ShaderCompatibilityLevel.EXPERIMENTAL
        compReason = "Experimental: Contiene etapas avanzadas (.csh/.gsh) que podrían omitirse en Vulkan móvil."
      }

      val propsText = readPackFileText(file, "shaders.properties") ?: readPackFileText(file, "shaders/shaders.properties")
      if (propsText != null) {
        profilesMap.putAll(parseProfilesFromProperties(propsText))
      }

      // Parse lang file for human-friendly names
      val langText = readPackFileText(file, "shaders/lang/en_US.lang")
        ?: readPackFileText(file, "lang/en_US.lang")
      val langMap = mutableMapOf<String, String>()
      if (langText != null) {
        langText.lineSequence().forEach { l ->
          val t = l.trim()
          if (t.contains('=') && !t.startsWith('#')) {
            val k = t.substringBefore('=').trim()
            val v = t.substringAfter('=').trim().replace("§[0-9a-fk-or]".toRegex(), "")
            if (k.isNotEmpty() && v.isNotEmpty()) {
              langMap[k] = v
            }
          }
        }
      }

      if (propsText != null) {
        propsText.lineSequence().forEach { line ->
          val trimmed = line.trim()
          if (trimmed.startsWith("profiles=")) {
            val plist = trimmed.substringAfter('=').split(' ').map { it.trim() }.filter { it.isNotEmpty() }
            profilesList.addAll(plist)
          }
        }
        for (pName in profilesMap.keys) {
          if (!profilesList.contains(pName)) {
            profilesList.add(pName)
          }
        }
      }

      profilesList.forEach { p ->
        val lbl = langMap["profile.$p"]
        if (lbl != null) profileLabels[p] = lbl
      }

      data class TempDecl(
        val defaultValue: String,
        val choices: List<String>,
        val isSwitch: Boolean,
        val description: String,
      )

      val declMap = mutableMapOf<String, TempDecl>()
      val scanFiles = listOf(
        "shaders/lib/common.glsl",
        "shaders/common.glsl",
        "shaders/lib/settings.glsl",
        "shaders/final.fsh",
        "shaders/composite.fsh",
        "shaders/gbuffers_terrain.fsh"
      )
      for (sf in scanFiles) {
        val st = readPackFileText(file, sf) ?: continue
        st.lineSequence().forEach { line ->
          val t = line.trim()
          if (t.startsWith("const ") && t.contains('=') && t.contains("//")) {
            val comment = t.substringAfter("//").trim()
            val code = t.substringBefore("//").trim().removeSuffix(";")
            val left = code.substringBefore('=').trim()
            val defVal = code.substringAfter('=').trim()
            val id = left.substringAfterLast(' ').trim()
            val isBracket = comment.contains('[') && comment.contains(']')
            val choices = if (isBracket) {
              comment.substringAfter('[').substringBefore(']').split("\\s+".toRegex()).map { it.trim() }.filter { it.isNotEmpty() }
            } else emptyList()
            if (id.isNotEmpty() && !declMap.containsKey(id)) {
              declMap[id] = TempDecl(defVal, choices, false, comment)
            }
          } else if (t.startsWith("#define ") && t.contains("//")) {
            val after = t.substring("#define ".length)
            val code = after.substringBefore("//").trim()
            val comment = after.substringAfter("//").trim()
            val id = code.substringBefore(' ').trim()
            val defVal = code.substringAfter(' ', "").trim()
            val isBracket = comment.contains('[') && comment.contains(']')
            val choices = if (isBracket) {
              comment.substringAfter('[').substringBefore(']').split("\\s+".toRegex()).map { it.trim() }.filter { it.isNotEmpty() }
            } else emptyList()
            val isSwitch = comment.contains("[OFF") || comment.contains("[true") || comment.contains("[false") || choices.isEmpty()
            if (id.isNotEmpty() && !declMap.containsKey(id)) {
              declMap[id] = TempDecl(defVal.ifEmpty { if (isSwitch) "OFF" else "" }, choices, isSwitch, comment)
            }
          }
        }
      }

      val activeProfileVals = savedConfig["profile"]?.let { profilesMap[it] } ?: emptyMap()

      if (propsText != null) {
        propsText.lineSequence().forEach { line ->
          val trimmed = line.trim()
          if (trimmed.startsWith("sliders=")) {
            val sNames = trimmed.substringAfter('=').split(' ').map { it.trim() }.filter { it.isNotEmpty() }
            for (sId in sNames) {
              if (optionsList.none { it.id == sId }) {
                val decl = declMap[sId]
                val nums = decl?.choices?.mapNotNull { it.toFloatOrNull() } ?: emptyList()
                val minVal = if (nums.isNotEmpty()) nums.min() else 0f
                val maxVal = if (nums.isNotEmpty()) nums.max() else 2f
                val defVal = decl?.defaultValue?.ifEmpty { null } ?: (if (nums.isNotEmpty()) nums.first().toString() else "1.0")
                val curVal = savedConfig[sId] ?: activeProfileVals[sId] ?: defVal
                val stepVal = if (nums.size > 1) {
                  val diffs = nums.zipWithNext { a, b -> kotlin.math.abs(b - a) }
                  diffs.minOrNull() ?: 1f
                } else 0.05f
                val friendlyName = langMap["option.$sId"] ?: sId
                val desc = langMap["option.$sId.comment"] ?: decl?.description ?: ""
                optionsList.add(
                  ShaderOptionItem(
                    id = sId,
                    name = friendlyName,
                    description = desc,
                    kind = "slider",
                    currentValue = curVal,
                    defaultValue = defVal,
                    min = minVal,
                    max = maxVal,
                    step = stepVal,
                  )
                )
              }
            }
          }
        }
      }

      // Add options declared in profiles
      val profileOptionIds = profilesMap.values.flatMap { it.keys }.distinct()
      for (pId in profileOptionIds) {
        if (optionsList.none { it.id == pId }) {
          val decl = declMap[pId]
          val friendlyName = langMap["option.$pId"] ?: pId
          val desc = langMap["option.$pId.comment"] ?: decl?.description ?: ""
          val isSwitch = decl?.isSwitch == true || decl?.choices?.contains("OFF") == true
          val choices = decl?.choices ?: emptyList()
          val kind = if (isSwitch) "switch" else if (choices.isNotEmpty()) "choice" else "choice"
          val defVal = decl?.defaultValue ?: (if (isSwitch) "false" else choices.firstOrNull() ?: "")
          val curVal = savedConfig[pId] ?: activeProfileVals[pId] ?: defVal
          optionsList.add(
            ShaderOptionItem(
              id = pId,
              name = friendlyName,
              description = desc,
              kind = kind,
              currentValue = curVal,
              defaultValue = defVal,
              choices = choices,
            )
          )
        }
      }

      if (optionsList.isEmpty() && compLevel != ShaderCompatibilityLevel.INCOMPATIBLE) {
        for ((optId, decl) in declMap) {
          val friendlyName = langMap["option.$optId"] ?: optId
          val desc = langMap["option.$optId.comment"] ?: decl.description
          val isSwitch = decl.isSwitch || decl.choices.contains("OFF")
          val choices = decl.choices
          val kind = if (isSwitch) "switch" else if (choices.isNotEmpty()) "choice" else "switch"
          val defVal = decl.defaultValue.ifEmpty { if (isSwitch) "OFF" else "" }
          val curVal = savedConfig[optId] ?: activeProfileVals[optId] ?: defVal
          optionsList.add(
            ShaderOptionItem(
              id = optId,
              name = friendlyName,
              description = desc,
              kind = kind,
              currentValue = curVal,
              defaultValue = defVal,
              choices = choices,
            )
          )
          if (optionsList.size >= 40) break
        }
      }
    }

    val currentProfile = savedConfig["profile"]

    return ShaderPackInfo(
      fileName = fileName,
      name = baseName,
      description = compReason,
      isNative = isNative,
      sizeBytes = sizeBytes,
      isActive = isActive,
      managed = managedStatus(context, "shader", "shaderpacks/$fileName") == "Administrado por Obsidian",
      managementStatus = managedStatus(context, "shader", "shaderpacks/$fileName"),
      compatibilityStatus = when (compLevel) {
        ShaderCompatibilityLevel.VERIFIED -> "Verificado"
        ShaderCompatibilityLevel.EXPERIMENTAL -> "Experimental"
        ShaderCompatibilityLevel.INCOMPATIBLE -> "Incompatible"
      },
      iconPath = iconFile?.absolutePath,
      compatibilityLevel = compLevel,
      compatibilityReason = compReason,
      options = optionsList,
      profiles = profilesList,
      currentProfile = currentProfile,
      profileValues = profilesMap,
      profileLabels = profileLabels,
    )
  }

  fun listShaderPacks(context: Context): List<ShaderPackInfo> {
    reconcileManagedContent(context)
    val dir = shaderPacksDir(context)
    val active = getActiveShaderPack(context)
    val files = dir.listFiles { f ->
      f.isDirectory || (f.isFile && (f.extension.equals("zip", ignoreCase = true) || f.extension.equals("hshader", ignoreCase = true)))
    } ?: return emptyList()

    return files.map { file ->
      inspectShaderPack(context, file, active)
    }.sortedBy { it.name.lowercase() }
  }

  @Synchronized
  fun toggleShaderPack(context: Context, fileName: String, enable: Boolean) {
    if (enable) {
      val file = File(shaderPacksDir(context), fileName)
      val active = getActiveShaderPack(context)
      val inspected = inspectShaderPack(context, file, active)
      if (inspected.compatibilityLevel == ShaderCompatibilityLevel.INCOMPATIBLE) {
        throw IllegalStateException(inspected.compatibilityReason)
      }
    }

    val targetVal = if (enable) fileName else ""

    fun updateKeyInFile(f: File, key: String, value: String) {
      val lines = if (f.exists()) f.readLines(StandardCharsets.UTF_8).toMutableList() else mutableListOf()
      var foundIdx = -1
      for (i in lines.indices) {
        if (lines[i].startsWith("$key:")) {
          foundIdx = i
          lines[i] = "$key:$value"
          break
        }
      }
      if (foundIdx == -1) {
        lines.add("$key:$value")
      }
      val staged = File(f.parentFile, "${f.name}.${UUID.randomUUID()}.tmp")
      try {
        staged.writeText(lines.joinToString("\n") + "\n", StandardCharsets.UTF_8)
        Files.move(staged.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
      } finally {
        staged.delete()
      }
    }

    updateKeyInFile(graphicsConfigFile(context), "pickedShaderPack", targetVal)
    updateKeyInFile(optionsFile(context), "pickedShaderPack", targetVal)
    notifyRuntime(context, "display")
    updateManagedActive(context, "shader", "shaderpacks/$fileName", enable)
  }

  fun deleteShaderPack(context: Context, fileName: String): Boolean {
    val relative = "shaderpacks/$fileName"
    if (managedStatus(context, "shader", relative) != "Administrado por Obsidian") return false
    if (!ownershipHashMatches(context, "shader", relative)) return false
    val active = getActiveShaderPack(context)
    if (active == fileName || active == fileName.substringBeforeLast(".")) {
      toggleShaderPack(context, fileName, false)
    }
    val file = File(shaderPacksDir(context), fileName)
    val removed = if (file.isDirectory) file.deleteRecursively() else file.delete()
    if (removed) removeManagedRecord(context, "shader", relative)
    return removed
  }

  fun importShaderPack(context: Context, uri: Uri): ShaderPackInfo {
    val rawName = queryDisplayName(context, uri) ?: "shader-${UUID.randomUUID().toString().take(8)}.zip"
    val safeBaseName = sanitizeFileName(rawName.substringBeforeLast("."))
    val ext = if (rawName.endsWith(".hshader", ignoreCase = true)) ".hshader" else ".zip"
    val finalFileName = "$safeBaseName$ext"
    val targetDir = shaderPacksDir(context)
    val staging = File(targetDir, ".staging-${UUID.randomUUID()}$ext")
    try {
      copyUriToFile(context, uri, staging, 256L * 1024 * 1024)
      val finalFile = File(targetDir, finalFileName)
      validateShaderArchive(staging)
      val activeBefore = getActiveShaderPack(context)
      val inspected = inspectShaderPack(context, staging, activeBefore)
      val canActivate = inspected.compatibilityLevel != ShaderCompatibilityLevel.INCOMPATIBLE
      commitManagedFile(context, "shader", "local_import", UUID.randomUUID().toString(), finalFile.nameWithoutExtension, "", "Desconocido", staging, finalFile) {
        if (canActivate) {
          toggleShaderPack(context, finalFile.name, true)
        }
      }
      return inspected.copy(
        fileName = finalFile.name,
        name = finalFile.nameWithoutExtension,
        isActive = canActivate,
        managed = true,
        managementStatus = "Administrado por Obsidian",
      )
    } finally {
      staging.delete()
    }
  }

  @Synchronized
  fun reorderResourcePack(context: Context, fileName: String, moveUp: Boolean) {
    val file = optionsFile(context)
    val lines = if (file.exists()) file.readLines(StandardCharsets.UTF_8).toMutableList() else mutableListOf()
    var foundIndex = -1
    val currentPacks = mutableListOf<String>()

    for (i in lines.indices) {
      if (lines[i].startsWith("resourcePacks:")) {
        foundIndex = i
        val arrayStr = lines[i].substringAfter("resourcePacks:").trim()
        val array = JSONArray(arrayStr)
        for (j in 0 until array.length()) {
          val item = array.getString(j)
          if (item.isNotEmpty() && !currentPacks.contains(item)) currentPacks.add(item)
        }
        break
      }
    }

    if (!currentPacks.contains("vanilla")) {
      currentPacks.add(0, "vanilla")
    }

    val targetItem = "file/$fileName"
    val idx = currentPacks.indexOf(targetItem)
    if (idx != -1) {
      if (moveUp) {
        // En la interfaz, subir significa acercarse al primer puesto visual (Prioridad 1 / más alta).
        // En options.txt de Minecraft, la prioridad aumenta hacia el FINAL del array (último elemento sobreescribe a los previos).
        // Por tanto, subir en UI equivale a avanzar hacia el final (idx + 1).
        if (idx < currentPacks.size - 1 && currentPacks[idx + 1].startsWith("file/")) {
          val temp = currentPacks[idx]
          currentPacks[idx] = currentPacks[idx + 1]
          currentPacks[idx + 1] = temp
        }
      } else {
        // Bajar en UI significa descender de prioridad (alejarse de prioridad 1 hacia abajo).
        // En options.txt, las capas de menor prioridad están hacia el inicio (idx - 1), sin desplazar a vanilla.
        if (idx > 0 && currentPacks[idx - 1].startsWith("file/")) {
          val temp = currentPacks[idx]
          currentPacks[idx] = currentPacks[idx - 1]
          currentPacks[idx - 1] = temp
        }
      }
      val newArrayStr = JSONArray(currentPacks).toString()
      val newLine = "resourcePacks:$newArrayStr"
      if (foundIndex >= 0) lines[foundIndex] = newLine else lines.add(newLine)
      val staged = File(file.parentFile, "options-reorder-${UUID.randomUUID()}.tmp")
      try {
        staged.writeText(lines.joinToString("\n") + "\n", StandardCharsets.UTF_8)
        Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
      } finally {
        staged.delete()
      }
      notifyRuntime(context, "packs")
    }
  }

  fun modsDir(context: Context): File =
    File(ObsidianStorage.gameHome(context), "obsidian-mods").apply { mkdirs() }

  private fun javaModsMetadataDir(context: Context): File =
    File(ObsidianStorage.gameHome(context), "mod-browser/java-mods").apply { mkdirs() }

  fun optionsFile(context: Context): File =
    File(ObsidianStorage.gameHome(context), "options.txt")

  fun modsConfigFile(context: Context): File =
    File(ObsidianStorage.gameHome(context), "obsidian-mods.txt")

  fun listResourcePacks(context: Context): List<ResourcePackInfo> {
    reconcileManagedContent(context)
    val dir = resourcePacksDir(context)
    val activePackOrder = getActiveResourcePackOrder(context)
    val activePacksDescending = activePackOrder.reversed()
    val activePacksSet = activePackOrder.toSet()
    val files = dir.listFiles { f ->
      f.isDirectory || (f.isFile && (f.extension.equals("zip", ignoreCase = true) || !f.name.startsWith(".")))
    } ?: return emptyList()

    val managedRecords = readManagedRecords(context)
    val allInfos = files.map { file ->
      val relativeFile = "resourcepacks/${file.name}"
      val record = managedRecords["resourcepack:$relativeFile"]
      val isActive = activePacksSet.contains(file.name)
      val iconFile = getResourcePackIcon(context, file.name)
      val info = readResourcePackMetadata(file, isActive) ?: ResourcePackInfo(
        fileName = file.name, title = file.nameWithoutExtension, description = "No se pudieron validar sus metadatos.",
        packFormat = 0, formatLabel = "Formato no reconocido", sizeBytes = file.length(), isActive = isActive,
      )
      val managedStatus = managedStatus(context, "resourcepack", relativeFile)
      val finalTitle = record?.name?.takeIf { it.isNotBlank() && !it.matches(Regex("^[0-9a-fA-F\\-]{36}$")) } ?: info.title
      val compatibility = when {
        record != null && record.compatibility.isNotBlank() && record.compatibility != "Desconocido" -> record.compatibility
        info.packFormat <= 0 && !info.formatLabel.startsWith("Bedrock") -> "Incompatible"
        else -> "Compatible"
      }
      val priority = if (isActive) {
        val idx = activePacksDescending.indexOf(file.name)
        if (idx >= 0) idx + 1 else 0
      } else {
        0
      }
      info.copy(
        title = finalTitle,
        managed = managedStatus == "Administrado por Obsidian",
        managementStatus = managedStatus,
        compatibilityStatus = compatibility,
        priority = priority,
        iconPath = iconFile?.absolutePath,
      )
    }

    val activeList = allInfos.filter { it.isActive }.sortedBy { it.priority }
    val inactiveList = allInfos.filter { !it.isActive }.sortedBy { it.title.lowercase() }
    return activeList + inactiveList
  }

  fun listMods(context: Context): List<ObsidianModInfo> {
    reconcileManagedContent(context)
    val dir = modsDir(context)
    val activeMods = getActiveModIds(context)
    val files = dir.listFiles { f ->
      f.isFile && f.extension.equals("hmod", ignoreCase = true)
    } ?: return emptyList()

    val wasmMods = files.map { file ->
      val iconFile = getModIcon(context, file.name, file.nameWithoutExtension)
      val info = readModMetadata(file, activeMods) ?: ObsidianModInfo(
        fileName = file.name, id = file.nameWithoutExtension, name = file.nameWithoutExtension,
        version = "", description = "El paquete no pasó la validación del manifiesto.", api = "", side = "",
        capabilities = emptyList(), isCompatible = false, sizeBytes = file.length(), isActive = activeMods.contains(file.nameWithoutExtension),
        compatibilityStatus = "Incompatible",
      )
      val managedStatus = managedStatus(context, "mod", "obsidian-mods/${file.name}")
      info.copy(
        managed = managedStatus == "Administrado por Obsidian",
        managementStatus = managedStatus,
        compatibilityStatus = if (info.isCompatible) "Compatible" else "Incompatible",
        iconPath = iconFile?.absolutePath,
      )
    }
    val carriedJavaMods = javaModsMetadataDir(context).listFiles { file -> file.isFile && file.extension == "json" }
      .orEmpty().mapNotNull { metadata ->
        runCatching {
          val json = JSONObject(metadata.readText(StandardCharsets.UTF_8))
          val id = json.getString("id")
          val folder = File(dir, id)
          if (!folder.isDirectory) return@runCatching null
          val iconFile = getModIcon(context, "java:$id", id)
          ObsidianModInfo(
            fileName = "java:$id", id = id, name = json.optString("name", id),
            version = json.optString("version"), description = json.optString("summary"),
            api = "Datos Java portados", side = "Local",
            capabilities = json.optJSONArray("skipped")?.let { skipped -> (0 until skipped.length()).map { skipped.optString(it) } }.orEmpty(),
            isCompatible = true,
            sizeBytes = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() },
            isActive = activeMods.contains(id), source = "Modrinth",
            supportLabel = when (json.optString("verdict")) { "works" -> "Works"; "partly" -> "Partly"; else -> "Partly" },
            supportSummary = json.optString("support_summary"),
            managed = managedStatus(context, "javacarry", "obsidian-mods/$id") == "Administrado por Obsidian",
            managementStatus = managedStatus(context, "javacarry", "obsidian-mods/$id"),
            compatibilityStatus = "Parcial · datos portados",
            iconPath = iconFile?.absolutePath,
          )
        }.getOrNull()
      }
    return (wasmMods + carriedJavaMods).sortedBy { it.name.lowercase() }
  }

  fun getActiveResourcePackOrder(context: Context): List<String> {
    val file = optionsFile(context)
    if (!file.exists()) return emptyList()
    val list = mutableListOf<String>()
    runCatching {
      file.forEachLine { line ->
        if (line.startsWith("resourcePacks:")) {
          val arrayStr = line.substringAfter("resourcePacks:").trim()
          val array = JSONArray(arrayStr)
          for (i in 0 until array.length()) {
            val item = array.getString(i)
            if (item.startsWith("file/")) {
              val name = item.removePrefix("file/")
              if (!list.contains(name)) list.add(name)
            }
          }
        }
      }
    }
    return list
  }

  private fun getActiveResourcePackFileNames(context: Context): Set<String> {
    return getActiveResourcePackOrder(context).toSet()
  }

  @Synchronized
  fun toggleResourcePack(context: Context, fileName: String, enable: Boolean) {
    val file = optionsFile(context)
    val lines = if (file.exists()) file.readLines(StandardCharsets.UTF_8).toMutableList() else mutableListOf()
    var foundIndex = -1
    val currentPacks = mutableListOf<String>()

    for (i in lines.indices) {
      if (lines[i].startsWith("resourcePacks:")) {
        foundIndex = i
        val arrayStr = lines[i].substringAfter("resourcePacks:").trim()
        val array = JSONArray(arrayStr)
        for (j in 0 until array.length()) {
          val item = array.getString(j)
          if (item.isNotEmpty() && !currentPacks.contains(item)) currentPacks.add(item)
        }
        break
      }
    }

    if (!currentPacks.contains("vanilla")) {
      currentPacks.add(0, "vanilla")
    }

    val targetItem = "file/$fileName"
    currentPacks.remove(targetItem)
    if (enable) {
      // The engine overlays later entries last: the activated pack wins.
      currentPacks.add(targetItem)
    }

    val newArrayStr = JSONArray(currentPacks).toString()
    val newLine = "resourcePacks:$newArrayStr"

    if (foundIndex >= 0) {
      lines[foundIndex] = newLine
    } else {
      lines.add(newLine)
    }

    val staged = File(file.parentFile, "options-packs-${UUID.randomUUID()}.tmp")
    try {
      staged.writeText(lines.joinToString("\n") + "\n", StandardCharsets.UTF_8)
      Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
      staged.delete()
    }
    notifyRuntime(context, "packs")
    updateManagedActive(context, "resourcepack", "resourcepacks/$fileName", enable)
  }

  fun deleteResourcePack(context: Context, fileName: String): Boolean {
    val relative = "resourcepacks/$fileName"
    if (managedStatus(context, "resourcepack", relative) != "Administrado por Obsidian") return false
    if (!ownershipHashMatches(context, "resourcepack", relative)) return false
    toggleResourcePack(context, fileName, enable = false)
    val packFile = File(resourcePacksDir(context), fileName)
    val removed = if (packFile.exists()) packFile.delete() else true
    if (removed) removeManagedRecord(context, "resourcepack", relative)
    return removed
  }

  fun importResourcePack(context: Context, uri: Uri): ResourcePackInfo {
    val rawName = queryDisplayName(context, uri) ?: "pack-${UUID.randomUUID().toString().take(8)}.zip"
    val lowerName = rawName.lowercase()
    if (lowerName.endsWith(".jar")) {
      error("Los archivos .jar son mods, no paquetes de texturas. Selecciona un ZIP Java o un .mcpack Bedrock.")
    }
    val safeBaseName = sanitizeFileName(rawName.substringBeforeLast("."))
    val finalFileName = "$safeBaseName.zip"

    val targetDir = resourcePacksDir(context)
    val stagingFile = File(targetDir, ".staging-${UUID.randomUUID()}.zip")

    try {
      copyUriToFile(context, uri, stagingFile, MAX_PACK_UNCOMPRESSED_BYTES)
      normalizeResourcePackZip(stagingFile)
      validateResourcePackZip(stagingFile)

      val destination = File(targetDir, finalFileName)
      check(readResourcePackMetadata(stagingFile, false) != null) { "Los metadatos del paquete no se pudieron leer." }
      val stagedInfo = readResourcePackMetadata(stagingFile, isActive = false)
        ?: error("El paquete no pasó la validación de metadatos.")
      val packTitle = stagedInfo.title.takeUnless { it.startsWith(".staging-") }
        ?: safeBaseName.ifBlank { destination.nameWithoutExtension }
      val packCompat = if (stagedInfo.packFormat >= 1 || stagedInfo.formatLabel.startsWith("Bedrock")) "Compatible" else "Desconocido"
      commitManagedFile(context, "resourcepack", "local_import", UUID.randomUUID().toString(), packTitle,
        stagedInfo.packFormat.toString(), packCompat, stagingFile, destination) {
        toggleResourcePack(context, destination.name, enable = true)
      }
      val metadata = readResourcePackMetadata(destination, isActive = false)
        ?: error("El paquete se copió pero no se pudo leer su metadato.")
      check(getActiveResourcePackFileNames(context).contains(destination.name)) {
        "El paquete se instaló, pero no quedó activo. Abre Packs y Mods y actívalo desde su interruptor."
      }
      val finalTitle = if (metadata.title != destination.nameWithoutExtension) metadata.title else packTitle
      return metadata.copy(title = finalTitle, isActive = true, managed = true, managementStatus = "Administrado por Obsidian", compatibilityStatus = packCompat)
    } catch (e: Exception) {
      if (stagingFile.exists()) stagingFile.delete()
      throw e
    }
  }

  /** Port, adapt, and flatten resource pack archive to root with full engine compatibility. */
  fun portAndNormalizeResourcePackZip(file: File) {
    var prefix = ""
    var mcmetaContent: String? = null

    ZipFile(file).use { zip ->
      val names = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name.replace('\\', '/') }.toList()
      val rootJava = names.any { it.equals("pack.mcmeta", true) }
      val rootBedrock = names.any { it.equals("manifest.json", true) }

      if (!rootJava && !rootBedrock) {
        prefix = names.firstNotNullOfOrNull { name ->
          val lower = name.lowercase()
          when {
            lower.endsWith("/pack.mcmeta") -> name.dropLast("pack.mcmeta".length + 1)
            lower.endsWith("/manifest.json") -> name.dropLast("manifest.json".length + 1)
            else -> null
          }
        }.orEmpty()
      }

      val mcmetaEntry = if (prefix.isNotEmpty()) zip.getEntry("$prefix/pack.mcmeta") ?: zip.getEntry("$prefix/Pack.mcmeta")
        else zip.getEntry("pack.mcmeta") ?: zip.getEntry("Pack.mcmeta")
      if (mcmetaEntry != null) {
        mcmetaContent = zip.getInputStream(mcmetaEntry).bufferedReader(StandardCharsets.UTF_8).use { it.readText().removePrefix("\uFEFF") }
      }
    }

    if (prefix.isBlank() && mcmetaContent == null) return

    val patchedMcmetaJson: String? = if (mcmetaContent != null) {
      runCatching {
        val root = JSONObject(mcmetaContent)
        val pack = root.optJSONObject("pack")
        if (pack != null) {
          if (!pack.has("supported_formats")) {
            pack.put("supported_formats", JSONObject().apply {
              put("min_inclusive", 1)
              put("max_inclusive", 120)
            })
          }
          root.toString()
        } else {
          mcmetaContent
        }
      }.getOrDefault(mcmetaContent)
    } else null

    if (prefix.isBlank() && patchedMcmetaJson == mcmetaContent) return

    val normalized = File(file.parentFile, "${file.nameWithoutExtension}.porting.zip")
    try {
      ZipFile(file).use { input ->
        ZipOutputStream(FileOutputStream(normalized)).use { output ->
          val entries = input.entries()
          var copiedBytes = 0L
          val seen = HashSet<String>()

          while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            val name = entry.name.replace('\\', '/')
            if (entry.isDirectory) continue
            val relative = if (prefix.isNotEmpty() && name.startsWith("$prefix/")) {
              name.removePrefix("$prefix/")
            } else if (prefix.isNotEmpty()) {
              continue
            } else {
              name
            }
            if (relative.isBlank() || relative.contains("..") || relative.startsWith("/")) continue

            if (relative.equals("pack.mcmeta", ignoreCase = true) && patchedMcmetaJson != null) {
              if (seen.add("pack.mcmeta")) {
                output.putNextEntry(ZipEntry("pack.mcmeta"))
                val bytes = patchedMcmetaJson.toByteArray(StandardCharsets.UTF_8)
                output.write(bytes)
                output.closeEntry()
              }
              continue
            }

            if (!seen.add(relative)) continue

            output.putNextEntry(ZipEntry(relative))
            input.getInputStream(entry).use { stream ->
              val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
              while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                copiedBytes += count
                require(copiedBytes <= MAX_PACK_UNCOMPRESSED_BYTES) {
                  "El paquete descomprimido supera el límite de seguridad (500 MB)."
                }
                output.write(buffer, 0, count)
              }
            }
            output.closeEntry()
          }
        }
      }
      require(normalized.length() > 0L) { "No se encontraron archivos dentro de la carpeta del paquete." }
      if (!normalized.renameTo(file)) {
        normalized.copyTo(file, overwrite = true)
        normalized.delete()
      }
    } catch (e: Exception) {
      normalized.delete()
      throw e
    }
  }

  fun normalizeResourcePackZip(file: File) {
    portAndNormalizeResourcePackZip(file)
  }

  private fun validateResourcePackZip(file: File): String {
    ZipFile(file).use { zip ->
      val entries = zip.entries()
      var count = 0
      var totalUncompressed = 0L
      var foundMcmeta = false
      var resourceManifest = false

      while (entries.hasMoreElements()) {
        val entry = entries.nextElement()
        count++
        if (count > MAX_ZIP_ENTRIES) {
          error("El archivo contiene demasiadas entradas (máximo $MAX_ZIP_ENTRIES).")
        }

        val name = entry.name
        if (name.contains("..") || name.startsWith("/") || name.startsWith("\\") || name.any { it.isISOControl() }) {
          error("El archivo contiene rutas relativas no seguras ($name).")
        }

        totalUncompressed += entry.size.coerceAtLeast(0)
        if (totalUncompressed > MAX_PACK_UNCOMPRESSED_BYTES) {
          error("El paquete descomprimido supera el límite de seguridad (500 MB).")
        }

        if (name.equals("pack.mcmeta", ignoreCase = true)) {
          foundMcmeta = true
        }
        if (name.equals("manifest.json", ignoreCase = true)) {
          val json = zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).use { JSONObject(it.readText().removePrefix("\uFEFF")) }
          resourceManifest = json.optJSONArray("modules")?.let { modules ->
            (0 until modules.length()).any { i ->
              modules.optJSONObject(i)?.optString("type")?.equals("resources", ignoreCase = true) == true
            }
          } == true
        }
      }

      if (foundMcmeta) {
        val metadata = zip.getEntry("pack.mcmeta") ?: error("El archivo debe llamarse pack.mcmeta en minúsculas.")
        require(metadata.size <= 1_048_576) { "Los metadatos del paquete son demasiado grandes." }
        val json = zip.getInputStream(metadata).bufferedReader(StandardCharsets.UTF_8).use { JSONObject(it.readText().removePrefix("\uFEFF")) }
        require(json.optJSONObject("pack") != null) { "pack.mcmeta no contiene un objeto pack válido." }
        return "Java"
      }
      if (resourceManifest) return "Bedrock"
      if (zip.getEntry("manifest.json") != null) {
        error("Este .mcpack no es un paquete de recursos Bedrock; solo se admiten módulos de tipo resources.")
      }
      error("No se reconoció el paquete. Se requiere pack.mcmeta (Java) o manifest.json con un módulo resources (Bedrock).")
    }
  }

  private fun readResourcePackMetadata(file: File, isActive: Boolean): ResourcePackInfo? {
    return try {
      var description = ""
      var format = 1
      var formatLabel = "Java"
      var title = file.nameWithoutExtension
      ZipFile(file).use { zip ->
        val entry = zip.getEntry("pack.mcmeta")
        if (entry != null) {
          val text = zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
          val json = JSONObject(text.removePrefix("\uFEFF"))
          val packObj = json.optJSONObject("pack")
          if (packObj != null) {
            format = packObj.optInt("pack_format", 0)
            if (format == 0) {
              val minimum = packObj.opt("min_format")
              format = if (minimum is JSONArray) minimum.optInt(0, 0) else packObj.optInt("min_format", 0)
            }
            val descObj = packObj.opt("description")
            description = when (descObj) {
              is String -> descObj
              is JSONObject -> descObj.optString("text", descObj.toString())
              else -> descObj?.toString() ?: ""
            }
          }
        } else {
          val manifest = zip.getEntry("manifest.json") ?: return null
          val json = JSONObject(zip.getInputStream(manifest).bufferedReader(StandardCharsets.UTF_8).use { it.readText().removePrefix("\uFEFF") })
          val header = json.optJSONObject("header") ?: return null
          description = header.optString("description", "")
          val hasAtlas = zip.getEntry("textures/terrain_texture.json") != null || zip.getEntry("textures/item_texture.json") != null
          description += if (hasAtlas) "\nConversión parcial: PNG y referencias de atlas de bloques/objetos."
            else "\nConversión parcial: texturas PNG con nombres compatibles."
          val unsupported = mutableListOf("interfaces y geometrías Bedrock")
          if (zip.getEntry("textures/flipbook_textures.json") != null) unsupported.add("animaciones flipbook")
          if (zip.entries().asSequence().any { it.name.endsWith(".texture_set.json") }) unsupported.add("materiales PBR")
          if (json.optJSONArray("dependencies")?.length()?.let { it > 0 } == true) unsupported.add("dependencias de otros packs")
          description += "\nSin conversión completa de: " + unsupported.joinToString(", ") + "."
          description += "\nLas variantes de atlas múltiples y los archivos TGA no se convierten."
          title = header.optString("name", title).ifBlank { title }
          format = 0
          formatLabel = "Bedrock · texturas PNG"
        }
      }
      ResourcePackInfo(
        fileName = file.name,
        title = title,
        description = description.ifBlank { "Resource Pack (${file.name})" },
        packFormat = format,
        formatLabel = formatLabel,
        sizeBytes = file.length(),
        isActive = isActive,
      )
    } catch (_: Exception) {
      null
    }
  }

  private fun getActiveModIds(context: Context): Set<String> {
    val file = modsConfigFile(context)
    if (!file.exists()) return emptySet()
    val active = mutableSetOf<String>()
    runCatching {
      file.forEachLine { line ->
        val trimmed = line.trim()
        if (trimmed.startsWith("mod.") && trimmed.endsWith(":true")) {
          val id = trimmed.removePrefix("mod.").removeSuffix(":true").trim()
          if (id.isNotEmpty()) active.add(id)
        }
      }
    }
    return active
  }

  fun toggleMod(context: Context, modId: String, enable: Boolean) {
    writeModEnabled(context, modId, enable)
    notifyRuntime(context, "mods")
    val matching = readManagedRecords(context).values.firstOrNull { it.kind == "mod" && it.relativeFile.startsWith("obsidian-mods/") && runCatching { validateAndReadModZip(File(ObsidianStorage.gameHome(context), it.relativeFile)).id == modId }.getOrDefault(false) }
    matching?.let { updateManagedActive(context, it.kind, it.relativeFile, enable) }
  }

  private fun writeModEnabled(context: Context, modId: String, enable: Boolean) {
    val file = modsConfigFile(context)
    val lines = if (file.exists()) file.readLines(StandardCharsets.UTF_8).toMutableList() else mutableListOf()
    val prefix = "mod.$modId:"
    var found = false

    for (i in lines.indices) {
      if (lines[i].trim().startsWith(prefix)) {
        lines[i] = "$prefix$enable"
        found = true
        break
      }
    }
    if (!found) {
      lines.add("$prefix$enable")
    }

    val staged = File(file.parentFile, "${file.name}.${UUID.randomUUID()}.tmp")
    try {
      staged.writeText(lines.joinToString("\n") + "\n", StandardCharsets.UTF_8)
      Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
      staged.delete()
    }
  }

  fun deleteMod(context: Context, modId: String, fileName: String): Boolean {
    val (kind, relative) = if (fileName.startsWith("java:")) "javacarry" to "obsidian-mods/$modId" else "mod" to "obsidian-mods/$fileName"
    if (managedStatus(context, kind, relative) != "Administrado por Obsidian") return false
    if (!ownershipHashMatches(context, kind, relative)) return false
    writeModEnabled(context, modId, enable = false)
    if (fileName.startsWith("java:")) {
      val folder = File(modsDir(context), modId)
      val removed = !folder.exists() || folder.deleteRecursively()
      File(javaModsMetadataDir(context), "$modId.json").delete()
      if (removed) removeManagedRecord(context, kind, relative)
      notifyRuntime(context, "mods")
      return removed
    }
    val modFile = File(modsDir(context), fileName)
    val deleted = if (modFile.exists()) modFile.delete() else true
    if (deleted) removeManagedRecord(context, kind, relative)
    notifyRuntime(context, "mods")
    return deleted
  }

  fun importMod(context: Context, uri: Uri): ObsidianModInfo {
    val rawName = queryDisplayName(context, uri) ?: "mod-${UUID.randomUUID().toString().take(8)}.hmod"
    val lowerName = rawName.lowercase()

    if (lowerName.endsWith(".jar")) {
      error("Los mods en formato .jar (Fabric, Forge, NeoForge) son para Minecraft Java en PC y no funcionan en Obsidian. Obsidian es un motor nativo en Rust y únicamente ejecuta mods sandboxed en formato .hmod para WebAssembly.")
    }
    if (lowerName.endsWith(".hnmod")) {
      error("Los paquetes .hnmod corresponden a extensiones de código nativo C/Rust que requieren compilación manual y no son compatibles directamente en Android.")
    }
    if (!lowerName.endsWith(".hmod") && !lowerName.endsWith(".zip")) {
      error("Formato no soportado. Los mods compatibles con Obsidian deben tener la extensión .hmod.")
    }

    val safeBaseName = sanitizeFileName(rawName.substringBeforeLast("."))
    val finalFileName = "$safeBaseName.hmod"

    val targetDir = modsDir(context)
    val stagingFile = File(targetDir, ".staging-${UUID.randomUUID()}.hmod")

    try {
      copyUriToFile(context, uri, stagingFile, MAX_MOD_UNCOMPRESSED_BYTES)
      normalizeModZip(stagingFile)
      val metadata = validateAndReadModZip(stagingFile)

      val destination = File(targetDir, finalFileName)
      commitManagedFile(context, "mod", "local_import", metadata.id, metadata.name, metadata.version,
        if (metadata.api in SUPPORTED_MOD_APIS) "Compatible" else "Incompatible", stagingFile, destination) {
        // Los mods importados requieren consentimiento explícito para activarse.
        writeModEnabled(context, metadata.id, enable = false)
      }

      return ObsidianModInfo(
        fileName = destination.name,
        id = metadata.id,
        name = metadata.name,
        version = metadata.version,
        description = metadata.description,
        api = metadata.api,
        side = metadata.side,
        capabilities = metadata.capabilities,
        isCompatible = metadata.api in SUPPORTED_MOD_APIS,
        sizeBytes = destination.length(),
        isActive = false,
        managed = true,
        managementStatus = "Administrado por Obsidian",
        compatibilityStatus = if (metadata.api in SUPPORTED_MOD_APIS) "Compatible" else "Incompatible",
      )
    } catch (e: Exception) {
      if (stagingFile.exists()) stagingFile.delete()
      throw e
    }
  }

  /** Search Modrinth without treating a search hit as compatibility evidence.
   *
   * Modrinth search returns project version IDs, not the Minecraft versions supported
   * by those files. Exact compatibility is therefore checked only after requesting
   * the project's version metadata, immediately before a resource/shader download.
   */
  fun getCuratedResourcePacks(): List<ModrinthContent> = CuratedResourcePacks.PACKS

  /** Search Modrinth and include curated verified packs without third-party redirects. */
  fun searchModrinth(kind: String, query: String, sort: String = "downloads"): List<ModrinthContent> {
    val isResource = kind in listOf("resourcepack", "resourcepacks", "texture", "texturas")
    val isAll = kind in listOf("all", "todos")
    val curated = if (isResource || isAll) {
      CuratedResourcePacks.PACKS.filter {
        query.isBlank() || it.name.contains(query, ignoreCase = true) || it.summary.contains(query, ignoreCase = true) || it.author.contains(query, ignoreCase = true)
      }
    } else emptyList()

    val projectType: String? = when {
      isAll -> null
      kind in listOf("shader", "shaders") -> "shader"
      isResource -> "resourcepack"
      else -> "mod"
    }

    val remoteHits = runCatching {
      val sortIndex = when (sort) {
        "recent", "newest" -> "newest"
        else -> if (query.isBlank()) "downloads" else "relevance"
      }
      val params = mutableListOf("limit=30", "index=$sortIndex")
      if (projectType != null) {
        val facets = JSONArray()
        facets.put(JSONArray().put("project_type:$projectType"))
        params.add("facets=${java.net.URLEncoder.encode(facets.toString(), "UTF-8")}")
      }
      if (query.isNotBlank()) {
        params.add("query=${java.net.URLEncoder.encode(query.trim(), "UTF-8")}")
      }
      val parameters = params.joinToString("&")
      val json = JSONObject(readModrinthApi("https://api.modrinth.com/v2/search?$parameters", 4L * 1024 * 1024))
      val hits = json.optJSONArray("hits") ?: JSONArray()
      (0 until hits.length()).mapNotNull { i ->
        val hit = hits.optJSONObject(i) ?: return@mapNotNull null
        val id = hit.optString("project_id")
        val slug = hit.optString("slug")
        val type = hit.optString("project_type")
        if (id.isBlank() || slug.isBlank()) return@mapNotNull null
        if (projectType != null && type != projectType) return@mapNotNull null
        val versions = hit.optJSONArray("versions") ?: JSONArray()
        val itemKind = if (type == "resourcepack") "resourcepack" else type
        val dateCreated = hit.optString("date_created").takeIf(String::isNotBlank)
        val dateModified = hit.optString("date_modified").takeIf(String::isNotBlank)
        ModrinthContent(
          id = id, slug = slug, name = hit.optString("title", slug), summary = hit.optString("description"),
          author = hit.optString("author"), kind = itemKind, page = "https://modrinth.com/$itemKind/$slug",
          downloads = hit.optLong("downloads"),
          versionIds = (0 until versions.length()).mapNotNull { versions.optString(it).takeIf(String::isNotBlank) },
          iconUrl = hit.optString("icon_url").takeIf(String::isNotBlank),
          dateCreated = dateCreated,
          dateModified = dateModified,
        )
      }
    }.getOrDefault(emptyList())

    val seenIds = curated.map { it.id }.toSet() + curated.map { it.slug }.toSet()
    val uniqueRemote = remoteHits.filterNot { it.id in seenIds || it.slug in seenIds }
    return if (sort == "recent" || sort == "newest") {
      uniqueRemote + curated
    } else {
      curated + uniqueRemote
    }
  }

  /** Install resource packs and shader packs with direct download and automatic porting. */
  fun installModrinthContent(context: Context, item: ModrinthContent): String {
    val home = ObsidianStorage.gameHome(context)
    val stagingDir = File(home, "mod-browser/downloads").apply { mkdirs() }
    val downloaded = File(stagingDir, "${UUID.randomUUID()}.part")
    return try {
      val url: String
      val fileName: String
      val size: Long
      val sha512: String
      val versionNumber: String

      if (item.directDownloadUrl != null && item.directSizeBytes > 0) {
        url = item.directDownloadUrl
        fileName = item.directDownloadUrl.substringAfterLast('/').substringBefore('?').takeIf { it.endsWith(".zip", ignoreCase = true) }
          ?: "${sanitizeFileName(item.slug)}.zip"
        size = item.directSizeBytes
        sha512 = item.directSha512.orEmpty().lowercase()
        versionNumber = item.directVersion ?: "1.0"
      } else {
        val versions = JSONArray(readModrinthApi("https://api.modrinth.com/v2/project/${item.id}/version", 12L * 1024 * 1024))
        val candidates = (0 until versions.length()).mapNotNull { versions.optJSONObject(it) }
        val chosen = selectModrinthVersionForCurrentEngine(item.kind, candidates)
          ?: error("${item.name} no publica una versión compatible con el motor.")

        val files = chosen.optJSONArray("files") ?: JSONArray()
        val file = (0 until files.length()).mapNotNull { files.optJSONObject(it) }
          .firstOrNull { it.optBoolean("primary") } ?: files.optJSONObject(0)
          ?: error("Modrinth no proporcionó archivo descargable.")
        url = file.optString("url")
        fileName = file.optString("filename")
        size = file.optLong("size", -1L)
        sha512 = file.optJSONObject("hashes")?.optString("sha512").orEmpty().lowercase()
        versionNumber = chosen.optString("version_number", "1.0")
      }

      val expectedExt = ".zip"
      require(MODRINTH_FILE_HOSTS.any { url.startsWith("https://$it/") } && fileName.endsWith(expectedExt, ignoreCase = true) &&
        fileName.length in 1..128 && !fileName.contains("..") && !fileName.contains('/') && !fileName.contains('\\') &&
        size in 1..(256L * 1024 * 1024) &&
        (sha512.isBlank() || sha512.matches(Regex("[a-f0-9]{128}")))) {
        "El archivo no cumple los requisitos de descarga segura de Modrinth."
      }

      downloadModrinth(url, downloaded, size, sha512)
      if (item.kind == "shader") {
        val target = File(shaderPacksDir(context), "${sanitizeFileName(item.slug)}-${sanitizeFileName(versionNumber)}.zip")
        validateShaderArchive(downloaded)
        commitManagedFile(context, "shader", "modrinth", item.id, item.name, versionNumber,
          "Compatible", downloaded, target) { toggleShaderPack(context, target.name, true) }
        return "Shaderpack ${item.name} instalado y activado en shaderpacks/."
      }

      if (item.kind == "resourcepack") {
        portAndNormalizeResourcePackZip(downloaded)
        validateResourcePackZip(downloaded)
        val target = File(resourcePacksDir(context), "${sanitizeFileName(item.slug)}-${sanitizeFileName(versionNumber)}.zip")
        readResourcePackMetadata(downloaded, false) ?: error("El ZIP descargado no es un paquete de recursos válido.")
        val packTitle = item.name.ifBlank { target.nameWithoutExtension }
        commitManagedFile(context, "resourcepack", "modrinth", item.id, packTitle, versionNumber,
          "Compatible", downloaded, target) { toggleResourcePack(context, target.name, true) }
        return "$packTitle instalado, adaptado y activado."
      }
      error("Tipo de contenido Modrinth no compatible.")
    } finally {
      downloaded.delete()
    }
  }

  internal fun selectModrinthVersionForCurrentEngine(kind: String, candidates: List<JSONObject>): JSONObject? {
    if (kind != "resourcepack" && kind != "shader") return null
    val exact = candidates.firstOrNull { version ->
      val games = version.optJSONArray("game_versions") ?: JSONArray()
      (0 until games.length()).any { games.optString(it) == ObsidianStorage.MINECRAFT_VERSION }
    }
    if (exact != null) return exact

    if (kind == "resourcepack" || kind == "shader") {
      val withFiles = candidates.filter { v ->
        val files = v.optJSONArray("files")
        files != null && files.length() > 0
      }
      return withFiles.firstOrNull { it.optString("version_type") == "release" } ?: withFiles.firstOrNull()
    }
    return null
  }

  private fun readModrinthApi(url: String, maxBytes: Long): String {
    require(url.startsWith("https://api.modrinth.com/v2/"))
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
      connectTimeout = 12_000; readTimeout = 20_000; instanceFollowRedirects = false
      setRequestProperty("User-Agent", "ObsidianAndroid/0.3.0 (https://github.com/Gruktoolz/obsidian-android)")
    }
    try {
      require(connection.responseCode == HttpURLConnection.HTTP_OK) { "Modrinth respondió HTTP ${connection.responseCode}." }
      connection.inputStream.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
          val count = input.read(buffer); if (count < 0) break
          total += count; require(total <= maxBytes) { "La respuesta de Modrinth excedió el límite." }
          out.write(buffer, 0, count)
        }
        return out.toString(StandardCharsets.UTF_8.name())
      }
    } finally { connection.disconnect() }
  }

  private fun downloadModrinth(url: String, destination: File, expectedSize: Long, expectedSha512: String) {
    require(MODRINTH_FILE_HOSTS.any { url.startsWith("https://$it/") })
    var current = URL(url)
    repeat(6) { attempt ->
      val connection = (current.openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 45_000; instanceFollowRedirects = false
        setRequestProperty("User-Agent", "ObsidianAndroid/0.3.0 (https://github.com/Gruktoolz/obsidian-android)")
      }
      try {
        if (connection.responseCode in 300..399) {
          require(attempt < 5)
          val redirected = URL(current, connection.getHeaderField("Location") ?: error("Redirección sin URL."))
          require(redirected.protocol == "https" && redirected.host.lowercase() in MODRINTH_FILE_HOSTS)
          current = redirected
          return@repeat
        }
        require(connection.responseCode == HttpURLConnection.HTTP_OK) { "Modrinth respondió HTTP ${connection.responseCode}." }
        require(connection.contentLengthLong < 0 || connection.contentLengthLong == expectedSize) { "El tamaño no coincide con Modrinth." }
        val digest = java.security.MessageDigest.getInstance("SHA-512")
        connection.inputStream.use { input ->
          FileOutputStream(destination).use { output ->
            val buffer = ByteArray(64 * 1024); var total = 0L
            while (true) {
              val count = input.read(buffer); if (count < 0) break
              total += count; require(total <= expectedSize) { "La descarga supera el tamaño publicado." }
              digest.update(buffer, 0, count); output.write(buffer, 0, count)
            }
            require(total == expectedSize) { "La descarga está incompleta." }
            output.fd.sync()
          }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (expectedSha512.isNotBlank()) {
          require(hash.equals(expectedSha512, ignoreCase = true)) { "El SHA-512 de Modrinth no coincide; no se instaló nada." }
        }
        return
      } finally { connection.disconnect() }
    }
    error("No se pudo completar la descarga de Modrinth.")
  }


  private fun validateAndReadModZip(file: File): ModMetadata {
    ZipFile(file).use { zip ->
      val entries = zip.entries()
      var count = 0
      var totalUncompressed = 0L
      var foundManifest = false
      var manifestEntry: ZipEntry? = null
      var foundWasm = false

      while (entries.hasMoreElements()) {
        val entry = entries.nextElement()
        count++
        if (count > 10000) {
          error("El mod contiene demasiados archivos internos (máximo 10000).")
        }

        val name = entry.name
        if (name.contains("..") || name.startsWith("/") || name.startsWith("\\") || name.any { it.isISOControl() }) {
          error("El archivo contiene rutas relativas no seguras ($name).")
        }

        totalUncompressed += entry.size.coerceAtLeast(0)
        if (totalUncompressed > MAX_MOD_UNCOMPRESSED_BYTES) {
          error("El mod descomprimido supera el límite de seguridad (64 MB).")
        }

        if (name == "obsidian-mod.toml") {
          foundManifest = true
          manifestEntry = entry
        }
        if (name == "mod.wasm") {
          foundWasm = true
        }
      }

      if (!foundManifest || manifestEntry == null) {
        error("No es un mod válido de Obsidian: falta el archivo obsidian-mod.toml.")
      }

      val tomlText = zip.getInputStream(manifestEntry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
      var id = ""
      var name = ""
      var version = "1.0.0"
      var desc = ""
      var api = ""
      var side = "client"
      var capabilities = emptyList<String>()

      tomlText.lines().forEach { rawLine ->
        val line = rawLine.substringBefore("#").trim()
        val eq = line.indexOf("=")
        if (eq > 0) {
          val key = line.substring(0, eq).trim()
          val value = line.substring(eq + 1).trim().removeSurrounding("\"").removeSurrounding("'")
          when (key) {
            "id" -> id = value
            "name" -> name = value
            "version" -> version = value
            "description" -> desc = value
            "api" -> api = value
            "side" -> side = value
          }
        }
      }
      Regex("(?m)^\\s*capabilities\\s*=\\s*\\[([^]]*)]").find(tomlText)?.let { match ->
        capabilities = Regex("[\"']([^\"']+)[\"']")
          .findAll(match.groupValues[1])
          .map { it.groupValues[1] }
          .toList()
      }
      // obsidian:hook contenido-catalogo - a content mod (items, blocks, data: capability `registries`)
      // ships no code; only a mod without that capability needs its mod.wasm (obsidian-mods/manifest.rs).
      if (!foundWasm && "registries" !in capabilities) {
        error("No es un mod ejecutable de Obsidian: falta el componente mod.wasm.")
      }

      if (id.isBlank()) id = file.nameWithoutExtension.lowercase().filter { it.isLetterOrDigit() || it == '_' }
      if (name.isBlank()) name = id

      return ModMetadata(
        id = id,
        name = name,
        version = version,
        description = desc.ifBlank { "Mod de Obsidian ($id)" },
        api = api,
        side = side,
        capabilities = capabilities,
      )
    }
  }

  private fun readModMetadata(file: File, activeModIds: Set<String>): ObsidianModInfo? {
    return try {
      val meta = validateAndReadModZip(file)
      ObsidianModInfo(
        fileName = file.name,
        id = meta.id,
        name = meta.name,
        version = meta.version,
        description = meta.description,
        api = meta.api,
        side = meta.side,
        capabilities = meta.capabilities,
        isCompatible = meta.api in SUPPORTED_MOD_APIS,
        sizeBytes = file.length(),
        isActive = activeModIds.contains(meta.id),
      )
    } catch (_: Exception) {
      null
    }
  }

  /** Flatten a common archive wrapper while preserving the package's expected root files. */
  private fun normalizeModZip(file: File) {
    val prefix = ZipFile(file).use { zip ->
      val names = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name.replace('\\', '/') }.toList()
      if ("obsidian-mod.toml" in names && "mod.wasm" in names) return@use ""
      val manifestRoots = names.mapNotNull { name ->
        if (name.endsWith("/obsidian-mod.toml")) name.removeSuffix("/obsidian-mod.toml") else null
      }.toSet()
      manifestRoots.firstOrNull { root -> "$root/mod.wasm" in names }
        ?: error("No se encontró obsidian-mod.toml y mod.wasm en la raíz ni dentro de una carpeta externa.")
    }
    if (prefix.isBlank()) return

    val normalized = File(file.parentFile, "${file.nameWithoutExtension}.normalized.hmod")
    try {
      ZipFile(file).use { input ->
        ZipOutputStream(FileOutputStream(normalized)).use { output ->
          val entries = input.entries()
          val seen = HashSet<String>()
          var count = 0
          var copiedBytes = 0L
          while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            count++
            require(count <= 10000) { "El mod contiene demasiados archivos internos (máximo 10000)." }
            val name = entry.name.replace('\\', '/')
            require(!name.contains("..") && !name.startsWith("/") && !name.startsWith("\\") && name.none { it.isISOControl() }) {
              "El archivo contiene rutas relativas no seguras ($name)."
            }
            if (entry.isDirectory || !name.startsWith("$prefix/")) continue
            val relative = name.removePrefix("$prefix/")
            if (relative.isBlank()) continue
            require(seen.add(relative)) { "El ZIP contiene nombres duplicados después de quitar la carpeta externa." }
            output.putNextEntry(ZipEntry(relative))
            input.getInputStream(entry).use { stream ->
              val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
              while (true) {
                val bytes = stream.read(buffer)
                if (bytes < 0) break
                copiedBytes += bytes
                require(copiedBytes <= MAX_MOD_UNCOMPRESSED_BYTES) {
                  "El mod descomprimido supera el límite de seguridad (64 MB)."
                }
                output.write(buffer, 0, bytes)
              }
            }
            output.closeEntry()
          }
        }
      }
      require(normalized.length() > 0L) { "No se encontraron archivos dentro de la carpeta del mod." }
      Files.move(normalized.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } catch (error: Exception) {
      normalized.delete()
      throw error
    }
  }

  private fun copyUriToFile(context: Context, uri: Uri, dest: File, maxBytes: Long) {
    val resolver = context.contentResolver
    resolver.openInputStream(uri)?.use { input ->
      FileOutputStream(dest).use { output ->
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var read: Int
        while (input.read(buffer).also { read = it } >= 0) {
          total += read
          if (total > maxBytes) {
            error("El archivo supera el tamaño máximo permitido (${maxBytes / (1024 * 1024)} MB).")
          }
          output.write(buffer, 0, read)
        }
        output.flush()
      }
    } ?: error("No se pudo leer el archivo seleccionado.")
  }

  private fun queryDisplayName(context: Context, uri: Uri): String? {
    if (uri.scheme == "content") {
      runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
          if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) return cursor.getString(idx)
          }
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
  }

  private fun sanitizeFileName(name: String): String {
    val clean = name.replace(Regex("[^a-zA-Z0-9_.-]"), "_").trim()
    return clean.ifBlank { "addon-${UUID.randomUUID().toString().take(8)}" }
  }

  private val SUPPORTED_MOD_APIS = setOf("0.1", "0.2", "0.3")
}

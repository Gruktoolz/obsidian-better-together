package dev.obsidianreborn.android.storage

import android.content.Context
import dev.obsidianreborn.android.NativeBridge
import org.json.JSONObject
import org.tukaani.xz.XZInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Installs 26.3's resources with no server of our own: Mojang's files come from
 * Mojang (the client jar's `assets/` and `data/` by range requests, sounds by hash
 * into the shared [MojangStore]), and what only Obsidian makes (the exporters'
 * facts, the Bedrock UI pieces) comes out of the APK. Music, jukebox songs and
 * the other languages stay on Mojang's servers until the game first needs them
 * (`obsidian_client_core::mojang_objects`).
 */
object MojangResources {
  private const val PACK = "obsidian-resources"

  data class Pack(val minecraft: String, val clientSha1: String, val clientSize: Long, val archiveSha256: String)

  fun pack(context: Context, version: String = ObsidianStorage.MINECRAFT_VERSION): Pack? = runCatching {
    val json = JSONObject(context.assets.open("$PACK/$version.json").bufferedReader().use { it.readText() })
    Pack(json.getString("minecraft"), json.getString("client_sha1"), json.getLong("client_size"), json.getString("archive_sha256"))
  }.getOrNull()

  /** What the installed copy was made from, to tell whether an APK update brings new facts. */
  fun stamp(pack: Pack) = "mojang-${pack.clientSha1.take(12)}-${pack.archiveSha256.take(12)}"

  /** Languages installed up front: the phone's, plus Spanish and English variants Obsidian ships text for. */
  private fun firstLanguages(): Set<String> {
    val locale = Locale.getDefault()
    val phone = "${locale.language}_${locale.country}".lowercase(Locale.ROOT)
    return setOf(phone, "es_mx", "es_es", "en_us", "deprecated")
  }

  /** Left for the game to fetch when it first plays them or the player picks the language. */
  private fun deferred(name: String, languages: Set<String>): Boolean =
    name.startsWith("minecraft/sounds/music/") || name.startsWith("minecraft/sounds/records/") ||
      (name.startsWith("minecraft/lang/") && name.removePrefix("minecraft/lang/").substringBefore('.') !in languages)

  fun install(context: Context, status: (Phase, Long, Long) -> Unit) {
    val pack = pack(context) ?: error("Este APK no trae los datos de Obsidian para la 26.3.")
    val root = MojangStore.root(context)
    val gameHome = ObsidianStorage.baseGameHome(context)
    val versionDir = File(gameHome, "versions/${pack.minecraft}").apply { mkdirs() }
    val staging = File(versionDir, "resources.mojang")
    removeStaging(staging)
    staging.mkdirs()
    try {
      status(Phase.Checking, 0, 0)
      val version = MojangStore.versionJson(root, pack.minecraft)
      val client = version.getJSONObject("downloads").getJSONObject("client")
      check(client.getString("sha1") == pack.clientSha1 && client.getLong("size") == pack.clientSize) {
        "Mojang publica otro jar de ${pack.minecraft}; hace falta un APK actualizado."
      }

      // 1. Obsidian's own part, from the APK.
      context.assets.open("$PACK/${pack.minecraft}.tar.xz").use { raw ->
        val digest = MessageDigest.getInstance("SHA-256")
        val checked = java.security.DigestInputStream(raw.buffered(1 shl 16), digest)
        untar(XZInputStream(checked), staging)
        checked.readBytes()
        check(digest.digest().joinToString("") { "%02x".format(it) } == pack.archiveSha256) { "Datos de Obsidian dañados en el APK." }
      }

      // 2. The jar's assets and data, only those spans of it.
      MojangStore.extractFromRemoteJar(client.getString("url"), pack.clientSize, staging,
        wanted = { it.startsWith("assets/") || it.startsWith("data/") || it == "pack.png" },
        progress = { done, total -> status(Phase.Game, done, total) })

      // 3. Sounds, fonts, panorama and the chosen languages from the asset index, into the shared store.
      val index = MojangStore.assetIndex(root, version)
      val languages = firstLanguages()
      val first = index.filter { (name, _) ->
        (name.startsWith("minecraft/") || name == "pack.mcmeta") && !deferred(name, languages)
      }
      MojangStore.downloadAll(first.values.map { (hash, size) -> MojangStore.objectItem(root, hash, size) }) { done, total ->
        status(Phase.Sounds, done, total)
      }
      status(Phase.Finishing, 0, 0)
      for ((name, entry) in first) {
        val link = File(staging, "assets/$name")
        link.parentFile?.mkdirs()
        link.delete()
        android.system.Os.symlink(MojangStore.objectFile(root, entry.first).absolutePath, link.absolutePath)
      }
      // Where the game stores what it fetches later (the same store).
      android.system.Os.symlink(File(root, "assets/objects").apply { mkdirs() }.absolutePath, File(staging, ".objects").absolutePath)

      val message = NativeBridge.installPreparedResources(staging.absolutePath, gameHome.absolutePath)
      if (!message.isNullOrBlank()) error(message)
      context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit()
        .putString("installed_resource_bundle_version", stamp(pack))
        .putString("installed_resource_bundle_sha256", pack.archiveSha256)
        .apply()
    } finally {
      removeStaging(staging)
    }
  }

  /**
   * Deletes a staging folder without entering its `.objects` link: Kotlin's
   * deleteRecursively follows directory links and would empty the shared store
   * (every engine's sounds). File links inside are removed as links.
   */
  private fun removeStaging(staging: File) {
    File(staging, ".objects").delete()
    staging.deleteRecursively()
  }

  enum class Phase { Checking, Game, Sounds, Finishing }

  private fun untar(input: InputStream, to: File) {
    val header = ByteArray(512)
    var longName: String? = null
    val root = to.canonicalPath
    fun InputStream.fill(b: ByteArray): Int { var n = 0; while (n < b.size) { val r = read(b, n, b.size - n); if (r < 0) break; n += r }; return n }
    fun InputStream.skipFully(count: Long) { var left = count; val skip = ByteArray(8192); while (left > 0) { val r = read(skip, 0, minOf(left, 8192L).toInt()); check(r > 0) { "Archivo truncado" }; left -= r } }
    while (true) {
      if (input.fill(header) < 512 || header.all { it == 0.toByte() }) return
      fun text(from: Int, len: Int) = String(header, from, len, Charsets.UTF_8).substringBefore('\u0000')
      val size = text(124, 12).trim().ifEmpty { "0" }.toLong(8)
      val type = header[156].toInt().toChar()
      val name = longName ?: (text(345, 155).let { if (it.isEmpty()) "" else "$it/" } + text(0, 100))
      longName = null
      val padded = (size + 511) / 512 * 512
      when (type) {
        'L' -> longName = ByteArray(size.toInt()).also { input.fill(it); input.skipFully(padded - size) }
          .toString(Charsets.UTF_8).trimEnd('\u0000')
        '0', '\u0000' -> {
          val file = File(to, name)
          check(file.canonicalPath.startsWith("$root/")) { "Ruta no válida: $name" }
          file.parentFile?.mkdirs()
          file.outputStream().use { out ->
            var left = size
            val buffer = ByteArray(1 shl 16)
            while (left > 0) {
              val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
              check(n > 0) { "Archivo truncado" }
              out.write(buffer, 0, n)
              left -= n
            }
          }
          input.skipFully(padded - size)
        }
        else -> input.skipFully(padded)
      }
    }
  }
}

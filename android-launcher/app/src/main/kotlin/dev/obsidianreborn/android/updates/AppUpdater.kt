package dev.obsidianreborn.android.updates

import android.os.Build
import dev.obsidianreborn.android.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

data class AppUpdate(val version: String, val notes: String, val url: String, val sha256: String)

/** GitHub Releases check and ABI-specific APK download. */
object AppUpdater {
  private const val MAX_APK_BYTES = 350L * 1024 * 1024

  fun check(): AppUpdate? {
    val repository = BuildConfig.UPDATE_REPOSITORY
    require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "Repositorio de actualizaciones no válido." }
    val abi = BuildConfig.BUILD_ABI.ifBlank { Build.SUPPORTED_ABIS.firstOrNull().orEmpty() }
    val releases = requestJsonArray("https://api.github.com/repos/$repository/releases?per_page=100")
    if (releases.length() == 0) error("Aún no hay versiones publicadas en $repository.")
    val published = (0 until releases.length())
      .mapNotNull { releases.optJSONObject(it) }
      .asSequence()
      .filterNot { it.optBoolean("draft", false) }
      .mapNotNull { release ->
        val tag = release.optString("tag_name").trim()
        if (!isSemanticVersion(tag)) return@mapNotNull null
        val assets = release.optJSONArray("assets") ?: return@mapNotNull null
        val asset = (0 until assets.length()).mapNotNull { asset ->
          val candidate = assets.optJSONObject(asset) ?: return@mapNotNull null
          val digest = sha256FromGitHubDigest(candidate.optString("digest")) ?: return@mapNotNull null
          candidate.takeIf { it.optString("name").endsWith(".apk", true) && abi in it.optString("name") }
            ?.put("obsidian_sha256", digest)
        }.firstOrNull()
          ?: return@mapNotNull null
        Triple(release, tag, asset)
      }
      .toList()
    if (published.isEmpty()) error("Hay versiones publicadas, pero ninguna incluye un APK para esta arquitectura ($abi).")
    val update = published.asSequence()
      .filter { compareVersions(it.second, BuildConfig.VERSION_NAME) > 0 }
      .maxWithOrNull { a, b -> compareVersions(a.second, b.second) }
      ?: return null
    val (release, tag, asset) = update
    val url = asset.optString("browser_download_url")
    require(url.startsWith("https://github.com/") || url.startsWith("https://objects.githubusercontent.com/")) {
      "El APK apunta a un host no permitido."
    }
    val digest = asset.getString("obsidian_sha256")
    return AppUpdate(tag, release.optString("body").take(6000), url, digest)
  }

  fun download(update: AppUpdate, destination: File, progress: (Long, Long) -> Unit = { _, _ -> }) {
    require(update.url.startsWith("https://")) { "La descarga debe usar HTTPS." }
    destination.parentFile?.mkdirs()
    val partial = File(destination.parentFile, destination.name + ".part")
    try {
      val connection = (URL(update.url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("Accept", "application/octet-stream")
        setRequestProperty("User-Agent", "Obsidian-Android/${BuildConfig.VERSION_NAME}")
      }
      connection.useConnection { conn ->
        require(conn.responseCode in 200..299) { "GitHub respondió HTTP ${conn.responseCode}." }
        val length = conn.contentLengthLong
        require(length in 1..MAX_APK_BYTES) { "El APK tiene un tamaño vacío o supera 350 MiB." }
        var received = 0L
        conn.inputStream.use { input ->
          partial.outputStream().buffered().use { output ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
              val count = input.read(buffer)
              if (count < 0) break
              received += count
              require(received <= MAX_APK_BYTES) { "El APK supera 350 MiB." }
              output.write(buffer, 0, count)
              progress(received, length)
            }
          }
        }
        require(received == length) { "La descarga quedó incompleta." }
      }
      val digest = MessageDigest.getInstance("SHA-256")
      partial.inputStream().buffered().use { input ->
        val buffer = ByteArray(128 * 1024)
        while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
      }
      val actual = digest.digest().joinToString("") { "%02x".format(it) }
      require(actual.equals(update.sha256, ignoreCase = true)) { "La verificación SHA-256 del APK no coincide." }
      require(!destination.exists()) { "Ya existe un APK verificado para esta versión; no se reemplazó automáticamente." }
      check(partial.renameTo(destination)) { "No se pudo finalizar el archivo descargado." }
    } catch (error: Throwable) {
      partial.delete()
      throw error
    }
  }

  private fun requestJsonArray(url: String): JSONArray {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
      connectTimeout = 10_000
      readTimeout = 15_000
      setRequestProperty("Accept", "application/vnd.github+json")
      setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
      setRequestProperty("User-Agent", "Obsidian-Android/${BuildConfig.VERSION_NAME}")
    }
    return connection.useConnection { conn ->
      require(conn.responseCode in 200..299) {
        if (conn.responseCode == 404) "No existe una release pública en ${BuildConfig.UPDATE_REPOSITORY}."
        else "No se pudo consultar GitHub (HTTP ${conn.responseCode})."
      }
      JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
    }
  }

  private inline fun <T> HttpURLConnection.useConnection(block: (HttpURLConnection) -> T): T = try { block(this) } finally { disconnect() }

  internal fun sha256FromGitHubDigest(value: String?): String? {
    val digest = value?.trim()?.lowercase() ?: return null
    return digest.removePrefix("sha256:").takeIf {
      digest.startsWith("sha256:") && it.matches(Regex("[a-f0-9]{64}"))
    }
  }

  internal fun isSemanticVersion(value: String): Boolean =
    value.trim().removePrefix("v").removePrefix("V")
      .matches(Regex("(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?"))

  private fun compareVersions(a: String, b: String): Int {
    fun parts(version: String): Pair<List<Long>, List<String>?> {
      val normalized = version.trim().removePrefix("v").removePrefix("V").substringBefore('+')
      val stable = normalized.substringBefore('-')
      val prerelease = normalized.substringAfter('-', "").takeIf { it.isNotEmpty() }?.split('.')
      return stable.split('.').map { it.toLongOrNull() ?: 0L } to prerelease
    }
    val (left, leftPrerelease) = parts(a)
    val (right, rightPrerelease) = parts(b)
    for (index in 0 until maxOf(left.size, right.size)) {
      val difference = left.getOrElse(index) { 0L }.compareTo(right.getOrElse(index) { 0L })
      if (difference != 0) return difference
    }
    if (leftPrerelease == null) return if (rightPrerelease == null) 0 else 1
    if (rightPrerelease == null) return -1
    for (index in 0 until maxOf(leftPrerelease.size, rightPrerelease.size)) {
      val leftPart = leftPrerelease.getOrNull(index) ?: return -1
      val rightPart = rightPrerelease.getOrNull(index) ?: return 1
      val leftNumber = leftPart.toLongOrNull()
      val rightNumber = rightPart.toLongOrNull()
      val difference = when {
        leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
        leftNumber != null -> -1
        rightNumber != null -> 1
        else -> leftPart.compareTo(rightPart)
      }
      if (difference != 0) return difference
    }
    return 0
  }
}

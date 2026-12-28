package dev.obsidianreborn.android.storage

import android.content.Context
import dev.obsidianreborn.android.auth.MinecraftSession
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Obsidian (module `skin-cuenta`): the skin of the signed-in Minecraft account, downloaded when the
 * session is made or renewed and kept beside the offline profiles' skins under the key `msa_<name>`,
 * so the launcher shows it (Play page and Profiles) while the Microsoft account is the one in use.
 */
object AccountSkin {
  private const val MAX_BYTES = 256 * 1024
  private val HOSTS = setOf("textures.minecraft.net")

  /** The key the account's skin lives under in [SkinManager]. */
  fun key(accountName: String): String = "msa_" + SkinManager.sanitizeProfileName(accountName)

  /** Downloads the account's active skin when it changed. True when a new skin was stored. Call off the main thread. */
  fun sync(context: Context, session: MinecraftSession): Boolean {
    val url = session.skinUrl ?: return syncByUuid(context, session.name, session.uuid)
    val key = key(session.name)
    val marker = File(SkinManager.getSkinsDir(context), "$key.url")
    if (marker.isFile && marker.readText() == url && SkinManager.hasCustomSkin(context, key)) return false
    val bytes = download(url)
    val valid = SkinManager.validateSkinBytes(bytes)
    if (valid !is SkinManager.ValidationResult.Valid) error("La skin de la cuenta no es válida.")
    val target = SkinManager.getSlotSkinFile(context, key, 0)
    write(target, bytes)
    write(File(SkinManager.getSkinsDir(context), "${SkinManager.sanitizeProfileName(key)}.png"), bytes)
    SkinManager.setPreferredModel(context, key, session.skinSlim, 0)
    SkinManager.setActiveSlot(context, key, 0)
    marker.writeText(url)
    return true
  }

  /**
   * The account's skin by UUID, from the public session server (no token): what the game does for a
   * player. Mojang answers texture addresses as `http://`; they are fetched over https. Off the main thread.
   */
  fun syncByUuid(context: Context, name: String, uuid: String): Boolean {
    val body = readText("https://sessionserver.mojang.com/session/minecraft/profile/$uuid")
    val props = org.json.JSONObject(body).optJSONArray("properties") ?: return false
    val value = (0 until props.length()).map { props.getJSONObject(it) }.firstOrNull { it.optString("name") == "textures" }
      ?.optString("value") ?: return false
    val skin = org.json.JSONObject(String(android.util.Base64.decode(value, android.util.Base64.DEFAULT)))
      .optJSONObject("textures")?.optJSONObject("SKIN") ?: return false
    val url = skin.optString("url").takeIf { it.isNotBlank() } ?: return false
    val slim = skin.optJSONObject("metadata")?.optString("model") == "slim"
    return sync(context, MinecraftSession(name, uuid, "", null, "", url, slim))
  }

  private fun readText(url: String): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 20_000
    try {
      require(connection.responseCode == HttpURLConnection.HTTP_OK) { "El servidor de sesión respondió ${connection.responseCode}." }
      return connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
    } finally {
      connection.disconnect()
    }
  }

  private fun download(rawUrl: String): ByteArray {
    // Mojang gives `http://textures.minecraft.net/...`; the same host answers over https.
    val url = if (rawUrl.startsWith("http://textures.minecraft.net/")) "https://" + rawUrl.removePrefix("http://") else rawUrl
    val parsed = URL(url)
    require(parsed.protocol == "https" && parsed.host in HOSTS) { "La skin no viene de un servidor de texturas de Minecraft." }
    val connection = parsed.openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 20_000
    connection.instanceFollowRedirects = false
    try {
      require(connection.responseCode == HttpURLConnection.HTTP_OK) { "El servidor de texturas respondió ${connection.responseCode}." }
      val out = ByteArrayOutputStream()
      connection.inputStream.use { input ->
        val buffer = ByteArray(8192)
        while (true) {
          val n = input.read(buffer)
          if (n < 0) break
          require(out.size() + n <= MAX_BYTES) { "La skin es demasiado grande." }
          out.write(buffer, 0, n)
        }
      }
      return out.toByteArray()
    } finally {
      connection.disconnect()
    }
  }

  private fun write(target: File, bytes: ByteArray) {
    target.parentFile?.mkdirs()
    val temp = File(target.parentFile, ".${target.name}.tmp")
    temp.writeBytes(bytes)
    check(temp.renameTo(target)) { "No se pudo guardar la skin." }
  }
}

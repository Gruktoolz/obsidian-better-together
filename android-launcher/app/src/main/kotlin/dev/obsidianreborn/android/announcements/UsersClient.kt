package dev.obsidianreborn.android.announcements

import android.content.Context
import android.os.Build
import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.InstallId
import dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Obsidian (module `usuarios`): what the launcher says to the reports' receiver besides the reports themselves.
 * Both calls go only when the person accepted the reports permission (`ConsentState.GRANTED`), and carry the
 * installation's random id (`InstallId`) and the device's model, never a name or an address:
 *  - [notices]: the notices the team wrote for this phone or person in the "Avisos" sheet (a model that fails, a test
 *    invitation), shown by the same banner as the public announcements (`Anuncios`).
 *  - [deleteMyData]: asks the receiver to delete the person's row and reports, then forgets the id here.
 * The receiver is `tools/google-apps-script/obsidian-users.gs`.
 */
object UsersClient {
  private val noticeId = Regex("[A-Za-z0-9_-]{1,60}")

  private fun consented(context: Context) =
    DiagnosticQueueManager.getConsent(context) == DiagnosticQueueManager.ConsentState.GRANTED

  /** Notices for this installation; empty without permission, id, endpoint or network. Call off the main thread. */
  fun notices(context: Context): List<Anuncio> {
    if (!consented(context)) return emptyList()
    val id = InstallId.ensure(context)
    val answer = runCatching {
      post(JSONObject().put("action", "avisos").put("install_id", id)
        .put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL).put("android", Build.VERSION.RELEASE)
        .put("app_version", BuildConfig.VERSION_NAME).put("gpu", lastGpu(context))
        // The nicknames linked to the id (the account's public Minecraft name, the offline names): the receiver keeps them in "Usuarios".
        .put("nickname", PlayerNames.active(context)).put("account_name", PlayerNames.account(context).orEmpty())
        .put("offline_names", PlayerNames.offline(context).joinToString(",")))
    }.getOrNull() ?: return emptyList()
    if (!answer.optBoolean("ok")) return emptyList()
    val list = answer.optJSONArray("notices") ?: return emptyList()
    return (0 until list.length()).mapNotNull { i ->
      val n = list.optJSONObject(i) ?: return@mapNotNull null
      val nid = n.optString("id")
      if (!noticeId.matches(nid) || n.optString("title").isBlank()) return@mapNotNull null
      val buttons = n.optJSONArray("buttons")?.let { b ->
        (0 until minOf(b.length(), 3)).mapNotNull { j ->
          val o = b.optJSONObject(j) ?: return@mapNotNull null
          val url = o.optString("url")
          if (!url.startsWith("https://") || o.optString("text").isBlank()) null else o.optString("text") to url
        }
      }.orEmpty()
      Anuncio(
        id = nid, titulo = n.optString("title").take(80), texto = n.optString("text").take(400),
        imagen = n.optString("image").takeIf { it.startsWith("https://") }, boton = buttons.firstOrNull()?.first,
        enlace = buttons.firstOrNull()?.second, prioridad = n.optInt("priority", 0) + 100,
        masBotones = buttons.drop(1), descartable = n.optBoolean("dismissible", true),
      )
    }
  }

  /** "Borrar mis datos": true when the receiver deleted them; the id, the notices and the permission are then gone here too. */
  fun deleteMyData(context: Context): Boolean {
    val id = InstallId.current(context)
    val deleted = id.isEmpty() || runCatching {
      post(JSONObject().put("action", "borrar").put("install_id", id)).optBoolean("ok")
    }.getOrDefault(false)
    if (deleted) {
      InstallId.forget(context)
      DiagnosticQueueManager.setConsent(context, DiagnosticQueueManager.ConsentState.DENIED)
    }
    return deleted
  }

  private fun lastGpu(context: Context): String =
    runCatching { java.io.File(dev.obsidianreborn.android.storage.ObsidianStorage.gameHome(context), "vulkan-gpu").readText().trim() }
      .getOrDefault("")

  /** POST of a small JSON to the receiver; Apps Script answers with a redirect to a one-time address that is read with GET. */
  internal fun post(body: JSONObject): JSONObject {
    val endpoint = BuildConfig.REPORTS_ENDPOINT
    require(endpoint.startsWith("https://")) { "sin receptor" }
    val connection = URL(endpoint).openConnection() as HttpURLConnection
    try {
      connection.requestMethod = "POST"
      connection.connectTimeout = 10_000
      connection.readTimeout = 20_000
      connection.doOutput = true
      connection.instanceFollowRedirects = false
      connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
      connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
      var status = connection.responseCode
      if (status in 300..399) {
        val redirected = URL(URL(endpoint), connection.getHeaderField("Location") ?: error("sin dirección de resultado"))
        require(redirected.protocol == "https" && redirected.host == "script.googleusercontent.com") { "redirección no válida" }
        val result = redirected.openConnection() as HttpURLConnection
        try {
          result.connectTimeout = 10_000
          result.readTimeout = 20_000
          result.instanceFollowRedirects = false
          status = result.responseCode
          require(status in 200..299) { "HTTP $status" }
          return JSONObject(result.inputStream.use { it.readNBytes(256 * 1024).toString(Charsets.UTF_8) })
        } finally {
          result.disconnect()
        }
      }
      require(status in 200..299) { "HTTP $status" }
      return JSONObject(connection.inputStream.use { it.readNBytes(256 * 1024).toString(Charsets.UTF_8) })
    } finally {
      connection.disconnect()
    }
  }
}

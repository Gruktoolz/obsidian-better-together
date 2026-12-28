package dev.obsidianreborn.android.announcements

import android.content.Context
import dev.obsidianreborn.android.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Locale

/** Un anuncio del proyecto: una novedad, «ya salió la nueva versión», un enlace. Lo publica el equipo en la página, no la app. */
data class Anuncio(
  val id: String,
  val titulo: String,
  val texto: String,
  val imagen: String?,
  val boton: String?,
  val enlace: String?,
  val prioridad: Int,
  // obsidian:hook usuarios - up to two more buttons (the notices of the "Avisos" sheet have three) and whether the X shows.
  val masBotones: List<Pair<String, String>> = emptyList(),
  val descartable: Boolean = true,
)

/**
 * Anuncios remotos (sustituyen al actualizador automático). La página publica un `anuncios.json`:
 *
 * ```
 * {"schema":1,"anuncios":[{"id":"v050","titulo":"Obsidian 0.5.0","texto":"Ya salió la nueva versión.",
 *   "imagen":"https://…/anuncios/v050.webp","boton":"Descargar","enlace":"https://…/descargas",
 *   "desde":"2026-11-13","hasta":"2026-12-31","version_menor_a":16777700,"idiomas":["es"],"prioridad":10}]}
 * ```
 * Solo `id`, `titulo` y `texto` son obligatorios. `version_menor_a` muestra el anuncio solo a quien tenga una versión anterior
 * (el aviso de «hay una versión nueva» no le sale a quien ya la tiene). Solo HTTPS; sin datos del usuario en la petición.
 */
object Anuncios {
  private const val MAX_BYTES = 256 * 1024
  private val ID = Regex("[a-z0-9_-]{1,40}")

  fun cargar(context: Context): List<Anuncio> {
    val cache = File(context.filesDir, "anuncios.json")
    val url = BuildConfig.ANNOUNCEMENTS_URL
    val raw = try {
      require(url.startsWith("https://")) { "sin dirección de anuncios" }
      val c = URL(url).openConnection() as HttpURLConnection
      c.connectTimeout = 8_000; c.readTimeout = 8_000; c.instanceFollowRedirects = true
      c.setRequestProperty("User-Agent", "Obsidian-Android/anuncios")
      require(c.responseCode == HttpURLConnection.HTTP_OK) { "HTTP ${c.responseCode}" }
      val bytes = c.inputStream.use { it.readNBytes(MAX_BYTES + 1) }
      require(bytes.size <= MAX_BYTES) { "archivo demasiado grande" }
      // Solo se acepta (y se guarda) un JSON de anuncios: una página que no existe devuelve HTML con código 200 y no debe pisar el caché.
      String(bytes, Charsets.UTF_8).also { JSONObject(it).getJSONArray("anuncios"); runCatching { cache.writeText(it) } }
    } catch (error: Exception) {
      if (cache.isFile) cache.readText() else return UsersClient.notices(context) // obsidian:hook usuarios
    }
    val hoy = LocalDate.now()
    val idioma = Locale.getDefault().language
    val lista = runCatching { JSONObject(raw).optJSONArray("anuncios") }.getOrNull() ?: return emptyList()
    val out = mutableListOf<Anuncio>()
    for (i in 0 until lista.length()) {
      val a = lista.optJSONObject(i) ?: continue
      val id = a.optString("id")
      if (!ID.matches(id) || a.optString("titulo").isBlank() || a.optString("texto").isBlank()) continue
      val desde = a.optString("desde").takeIf(String::isNotBlank)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
      val hasta = a.optString("hasta").takeIf(String::isNotBlank)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
      if ((desde != null && hoy < desde) || (hasta != null && hoy > hasta)) continue
      if (a.has("version_menor_a") && BuildConfig.VERSION_CODE >= a.optInt("version_menor_a")) continue
      val idiomas = a.optJSONArray("idiomas")
      if (idiomas != null && idiomas.length() > 0 && (0 until idiomas.length()).none { idiomas.optString(it) == idioma }) continue
      val enlace = a.optString("enlace").takeIf { it.startsWith("https://") }
      val imagen = a.optString("imagen").takeIf { it.startsWith("https://") }
      out += Anuncio(id, a.optString("titulo").take(80), a.optString("texto").take(400), imagen,
        a.optString("boton").take(24).takeIf { enlace != null && it.isNotBlank() } ?: enlace?.let { "Abrir" }, enlace, a.optInt("prioridad", 0))
    }
    // obsidian:hook usuarios - the notices written for this phone or person (only with the reports permission).
    out += UsersClient.notices(context).filter { n -> out.none { it.id == n.id } }
    guardarHistorial(context, out)
    return out.sortedByDescending { it.prioridad }.map { saludar(context, it) }
  }

  // ---- obsidian:hook usuarios: the pop-up (once per notice), the notifications list (all of them, kept) ----

  /** «{apodo}» in a notice's title or text is the player's nickname (or «jugador»). */
  private fun saludar(context: Context, a: Anuncio): Anuncio {
    val apodo = PlayerNames.greeting(context)
    return a.copy(titulo = a.titulo.replace("{apodo}", apodo), texto = a.texto.replace("{apodo}", apodo))
  }

  private fun aJson(a: Anuncio) = JSONObject().put("id", a.id).put("titulo", a.titulo).put("texto", a.texto)
    .put("imagen", a.imagen ?: "").put("boton", a.boton ?: "").put("enlace", a.enlace ?: "").put("prioridad", a.prioridad)
    .put("descartable", a.descartable)
    .put("mas", org.json.JSONArray(a.masBotones.map { JSONObject().put("t", it.first).put("u", it.second) }))

  private fun deJson(o: JSONObject) = Anuncio(
    id = o.optString("id"), titulo = o.optString("titulo"), texto = o.optString("texto"),
    imagen = o.optString("imagen").takeIf { it.startsWith("https://") }, boton = o.optString("boton").takeIf { it.isNotBlank() },
    enlace = o.optString("enlace").takeIf { it.startsWith("https://") }, prioridad = o.optInt("prioridad"),
    masBotones = o.optJSONArray("mas")?.let { m ->
      (0 until m.length()).mapNotNull { i -> m.optJSONObject(i)?.let { b -> b.optString("u").takeIf { u -> u.startsWith("https://") }?.let { u -> b.optString("t") to u } } }
    }.orEmpty(),
    descartable = o.optBoolean("descartable", true),
  )

  /** Every notice seen so far, newest first, kept on the phone (40 at most) even after the team takes it down. */
  fun historial(context: Context): List<Anuncio> {
    val raw = prefs(context).getString("historial", null) ?: return emptyList()
    val list = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
    return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.let(::deJson) }.map { saludar(context, it) }
  }

  private fun guardarHistorial(context: Context, nuevos: List<Anuncio>) {
    val raw = prefs(context).getString("historial", null)
    val guardados = runCatching { org.json.JSONArray(raw ?: "[]") }.getOrDefault(org.json.JSONArray())
    val ids = (0 until guardados.length()).mapNotNull { guardados.optJSONObject(it)?.optString("id") }.toSet()
    val lista = ArrayList<JSONObject>()
    nuevos.filter { it.id !in ids }.forEach { lista += aJson(it) }
    (0 until guardados.length()).forEach { i -> guardados.optJSONObject(i)?.let { lista += it } }
    if (lista.isEmpty()) return
    prefs(context).edit().putString("historial", org.json.JSONArray(lista.take(40)).toString()).apply()
  }

  /** The pop-up was shown for this notice: it does not come back. */
  fun marcarPopup(context: Context, id: String) {
    prefs(context).edit().putStringSet("popup", vistosPopup(context) + id).apply()
  }

  fun vistosPopup(context: Context): Set<String> = prefs(context).getStringSet("popup", emptySet()) ?: emptySet()

  /** Notices the person has not opened in the notifications list yet (the bell's dot). */
  fun sinLeer(context: Context): Int {
    val leidos = prefs(context).getStringSet("leidos", emptySet()) ?: emptySet()
    return historial(context).count { it.id !in leidos }
  }

  fun marcarLeidos(context: Context) {
    prefs(context).edit().putStringSet("leidos", historial(context).map { it.id }.toSet()).apply()
  }

  private fun prefs(context: Context) = context.getSharedPreferences("anuncios", Context.MODE_PRIVATE)
  fun descartados(context: Context): Set<String> = prefs(context).getStringSet("descartados", emptySet()) ?: emptySet()

  /** La persona cerró el anuncio: no vuelve a salir. */
  fun descartar(context: Context, id: String) {
    prefs(context).edit().putStringSet("descartados", descartados(context) + id).apply()
  }
}

package dev.obsidianreborn.android.auth

import dev.obsidianreborn.android.BuildConfig
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject

data class MinecraftSession(
  val name: String,
  val uuid: String,
  val accessToken: String,
  val xuid: String?,
  val refreshToken: String,
  // obsidian:hook skin-cuenta - the account's active skin (url and model), for the launcher.
  val skinUrl: String? = null,
  val skinSlim: Boolean = false,
)

/** A definitive Minecraft Services response that this account is not eligible to play. */
class AccountEligibilityException(message: String) : Exception(message)

/**
 * Microsoft device-code sign-in followed by Xbox Live, XSTS and Minecraft ownership checks.
 *
 * Minecraft Services only lets apps Mojang has reviewed exchange an Xbox token for a
 * game token; an unreviewed Azure app gets "Invalid app registration". Sign-in therefore
 * goes through Microsoft account's own device-code service with a public Xbox Live title
 * client (the Nintendo Switch title's), the way several open launchers do: its tokens are
 * Xbox title tokens (RPS ticket prefix `t=`), which Minecraft Services accepts.
 */
object MicrosoftAccount {
  private const val CLIENT_ID = "00000000441cc96b"
  private const val SCOPE = "service::user.auth.xboxlive.com::MBI_SSL"
  private const val LIVE = "https://login.live.com"
  private const val MINECRAFT = "https://api.minecraftservices.com"

  /** The page that takes the code, with it already filled in. */
  fun linkPage(code: String) = "https://www.microsoft.com/link?otc=${encode(code)}"

  @Suppress("UNUSED_PARAMETER")
  suspend fun signIn(clientId: String, onCode: (String, String) -> Unit): MinecraftSession {
    val device = withContext(Dispatchers.IO) {
      postForm("$LIVE/oauth20_connect.srf", mapOf("client_id" to CLIENT_ID, "scope" to SCOPE, "response_type" to "device_code"))
    }
    val code = device.string("user_code") ?: error("Microsoft no devolvió el código de inicio de sesión.")
    val deviceCode = device.string("device_code") ?: error("Microsoft no inició el acceso para este dispositivo.")
    onCode(code, linkPage(code))
    val interval = device.optLong("interval", 5L).coerceAtLeast(1L)
    val expiresAt = System.nanoTime() + device.optLong("expires_in", 900L).coerceIn(1L, 3600L) * 1_000_000_000L
    val tokens = withContext(Dispatchers.IO) { pollForMicrosoftTokens(CLIENT_ID, deviceCode, interval, expiresAt) }
    return withContext(Dispatchers.IO) { finishLogin(tokens) }
  }

  @Suppress("UNUSED_PARAMETER")
  suspend fun refresh(clientId: String, refreshToken: String): MinecraftSession = withContext(Dispatchers.IO) {
    val tokens = postForm("$LIVE/oauth20_token.srf", mapOf(
      "grant_type" to "refresh_token",
      "client_id" to CLIENT_ID,
      "refresh_token" to refreshToken,
      "scope" to SCOPE,
    ))
    finishLogin(tokens, refreshToken)
  }

  internal suspend fun pollForMicrosoftTokens(clientId: String, deviceCode: String, initialInterval: Long, expiresAt: Long,
    wait: suspend (Long) -> Unit = { delay(it) },
    requestTokens: () -> JSONObject = { postForm("$LIVE/oauth20_token.srf", mapOf(
      "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
      "client_id" to clientId,
      "device_code" to deviceCode,
    ), allowOAuthErrors = true) },
  ): JSONObject {
    var interval = initialInterval.coerceAtLeast(1L)
    while (System.nanoTime() < expiresAt) {
      wait(interval * 1000L)
      currentCoroutineContext().ensureActive()
      if (System.nanoTime() >= expiresAt) break
      val result = try { requestTokens() } catch (timeout: SocketTimeoutException) {
        interval = (interval * 2).coerceAtMost(3600L)
        continue
      }
      currentCoroutineContext().ensureActive()
      when (result.string("error")) {
        null -> if (result.has("access_token")) return result else error("Microsoft devolvió una respuesta incompleta.")
        "authorization_pending" -> Unit
        "slow_down" -> interval += 5
        "authorization_declined", "access_denied" -> error("Se canceló el inicio de sesión.")
        "expired_token", "bad_verification_code" -> error("El código expiró. Inicia sesión otra vez.")
        else -> error("Microsoft no pudo completar el inicio de sesión. Vuelve a intentarlo desde el launcher.")
      }
    }
    error("El código expiró. Inicia sesión otra vez.")
  }

  private fun finishLogin(msTokens: JSONObject, priorRefreshToken: String? = null): MinecraftSession {
    val refreshToken = msTokens.string("refresh_token") ?: priorRefreshToken ?: error("Microsoft no entregó un token de renovación.")
    val msAccessToken = msTokens.string("access_token") ?: error("Microsoft no entregó un token de acceso.")
    val xbl = postJson("https://user.auth.xboxlive.com/user/authenticate", JSONObject()
      .put("Properties", JSONObject()
        .put("AuthMethod", "RPS")
        .put("SiteName", "user.auth.xboxlive.com")
        .put("RpsTicket", "t=$msAccessToken"))
      .put("RelyingParty", "http://auth.xboxlive.com")
      .put("TokenType", "JWT"))
    val xblToken = xbl.string("Token") ?: error("Xbox Live rechazó la cuenta.")
    val xsts = postJson("https://xsts.auth.xboxlive.com/xsts/authorize", JSONObject()
      .put("Properties", JSONObject().put("SandboxId", "RETAIL").put("UserTokens", org.json.JSONArray().put(xblToken)))
      .put("RelyingParty", "rp://api.minecraftservices.com/")
      .put("TokenType", "JWT"))
    xsts.optLong("XErr", 0L).takeIf { it != 0L }?.let { error(xstsError(it)) }
    val xstsToken = xsts.string("Token") ?: error("Xbox Live no autorizó esta cuenta para Minecraft.")
    val claims = xsts.optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)
      ?: error("Xbox Live devolvió una respuesta incompleta.")
    val uhs = claims.string("uhs") ?: error("Xbox Live devolvió una identidad incompleta.")
    val mc = minecraftTokens("XBL3.0 x=$uhs;$xstsToken")
    val mcToken = mc.string("access_token") ?: error("Minecraft Services no entregó un token de juego.")
    val entitlements = getJson("$MINECRAFT/entitlements/mcstore", mcToken)
    val items = entitlements.optJSONArray("items") ?: org.json.JSONArray()
    val ownsJava = (0 until items.length()).any { index ->
      items.optJSONObject(index)?.string("name") in setOf("game_minecraft", "product_minecraft")
    }
    if (!ownsJava) throw AccountEligibilityException("Esta cuenta no tiene Minecraft Java Edition.")
    val profile = getJson("$MINECRAFT/minecraft/profile", mcToken)
    val name = profile.string("name") ?: error("Minecraft Services no devolvió el nombre del perfil.")
    val uuid = profile.string("id")?.replace("-", "")?.lowercase()
      ?: error("Minecraft Services no devolvió el UUID del perfil.")
    val skin = profile.optJSONArray("skins")?.let { skins ->
      (0 until skins.length()).mapNotNull { skins.optJSONObject(it) }.firstOrNull { it.optString("state") == "ACTIVE" }
    }
    return MinecraftSession(name, uuid, mcToken, claims.string("xid"), refreshToken,
      skin?.string("url"), skin?.optString("variant").equals("SLIM", ignoreCase = true))
  }

  internal fun minecraftTokens(identity: String, request: (String, JSONObject) -> JSONObject = { endpoint, body ->
    postJson("$MINECRAFT/$endpoint", body, isMinecraft = true)
  }): JSONObject {
    // The launcher session path can bind a fresh profile; retain the Xbox path
    // for service deployments that do not offer the launcher endpoint.
    val launcher = runCatching {
      request("launcher/login", JSONObject().put("xtoken", identity).put("platform", "PC_LAUNCHER"))
    }.getOrNull()
    if (launcher != null && !launcher.string("access_token").isNullOrBlank()) return launcher
    return request("authentication/login_with_xbox", JSONObject().put("identityToken", identity))
  }

  private fun xstsError(code: Long): String = when (code) {
    2148916233L -> "Esta cuenta aún no tiene perfil de Xbox. Inicia sesión una vez en xbox.com y vuelve a probar."
    2148916235L -> "Xbox Live no está disponible en esta región."
    2148916236L, 2148916237L -> "La cuenta necesita verificación de edad en xbox.com."
    2148916238L -> "Una persona adulta debe agregar esta cuenta infantil a una familia Microsoft."
    else -> "Xbox Live rechazó el inicio de sesión (error $code)."
  }

  private fun postForm(url: String, fields: Map<String, String>, allowOAuthErrors: Boolean = false): JSONObject {
    val body = fields.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
    return request(url, "POST", "application/x-www-form-urlencoded", body.toByteArray(StandardCharsets.UTF_8), allowOAuthErrors = allowOAuthErrors)
  }

  private fun postJson(url: String, body: JSONObject, isMinecraft: Boolean = false): JSONObject {
    return request(url, "POST", "application/json", body.toString().toByteArray(StandardCharsets.UTF_8), isMinecraft = isMinecraft)
  }

  private fun getJson(url: String, bearer: String): JSONObject = request(url, "GET", null, null, bearer)

  private fun request(
    url: String,
    method: String,
    contentType: String?,
    body: ByteArray?,
    bearer: String? = null,
    isMinecraft: Boolean = false,
    allowOAuthErrors: Boolean = false,
  ): JSONObject {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
      requestMethod = method
      connectTimeout = 20_000
      readTimeout = 20_000
      doInput = true
      setRequestProperty("Accept", "application/json")
      setRequestProperty("User-Agent", "obsidian-android/${BuildConfig.VERSION_NAME}")
      if (contentType != null) setRequestProperty("Content-Type", contentType)
      if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
      if (body != null) doOutput = true
    }
    try {
      if (body != null) connection.outputStream.use { it.write(body) }
      val status = connection.responseCode
      val stream = if (status >= 400) connection.errorStream else connection.inputStream
      val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
      return decodeResponse(url, status, text, isMinecraft, allowOAuthErrors)
    } finally {
      connection.disconnect()
    }
  }

  // OAuth polling uses HTTP 400 for normal pending/slow_down responses.
  // Never expose raw service descriptions: they can echo credentials or identity data.
  internal fun decodeResponse(url: String, status: Int, text: String, isMinecraft: Boolean = false, allowOAuthErrors: Boolean = false): JSONObject {
    val response = runCatching { JSONObject(text) }.getOrNull()
    if (allowOAuthErrors && status == 400 && response?.string("error") != null) return response
    if (status !in 200..299) {
      if (url == "https://xsts.auth.xboxlive.com/xsts/authorize") {
        response?.optLong("XErr", 0L)?.takeIf { it != 0L }?.let { error(xstsError(it)) }
      }
      if (status == 403 && isMinecraft) {
        // Minecraft Services commonly returns this exact reason for an app ID that has not
        // been approved. Whitelist only the known phrase; never surface arbitrary response text.
        val reason = sequenceOf("errorMessage", "error", "message")
          .mapNotNull { response?.optString(it)?.takeIf(String::isNotBlank) }
          .firstOrNull { it.contains("Invalid app registration", ignoreCase = true) }
        if (reason != null) {
          error("Minecraft Services respondió «Invalid app registration»: el ID público de Obsidian Android aún no tiene acceso aprobado.")
        }
        error("Minecraft Services rechazó el inicio (HTTP 403). El servicio no autorizó este ID de aplicación; revisa el registro y su acceso a Minecraft Services.")
      }
      if (status == 404 && url.endsWith("/minecraft/profile")) {
        throw AccountEligibilityException("La cuenta aún no tiene un perfil de Minecraft. Créalo en minecraft.net y vuelve a iniciar sesión.")
      }
      error("No se pudo completar el acceso (HTTP $status). Revisa la conexión y la configuración de la aplicación.")
    }
    return response ?: error("El servicio devolvió una respuesta no válida. Inténtalo de nuevo.")
  }

  private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
  private fun JSONObject.string(name: String): String? = optString(name).takeIf { it.isNotBlank() && it != "null" }
}

package dev.obsidianreborn.controles

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Un perfil como texto corto que se copia y se pega: `OBSHUD1:` + el JSON comprimido (gzip) en base64 seguro para URL.
 * Lo que llega de fuera no es de fiar: se limita el tamaño, se vuelve a leer con el modelo normal y se acotan posiciones, tamaños y textos.
 */
object CodigoHud {
    const val PREFIJO = "OBSHUD1:"
    private const val MAX_CODIGO = 60_000
    private const val MAX_JSON = 250_000
    private const val MAX_CONTROLES = 80
    private const val MAX_SECTORES = 16

    class Importado(val perfil: Perfil, val mensajes: List<String>)

    fun exportar(p: Perfil): String {
        val json = Json.perfilAJson(p).toString().toByteArray(Charsets.UTF_8)
        val sal = ByteArrayOutputStream()
        GZIPOutputStream(sal).use { it.write(json) }
        return PREFIJO + Base64.encodeToString(sal.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    /** `null` si el texto no trae un código de HUD; el error explica por qué si lo trae pero no sirve. */
    fun contiene(texto: String) = texto.contains(PREFIJO)

    fun importar(texto: String): Result<Importado> = runCatching {
        val m = Regex(Regex.escape(PREFIJO) + "([A-Za-z0-9_\\-]+)").find(texto) ?: error("No hay un código de HUD en el texto.")
        val b64 = m.groupValues[1]
        if (b64.length > MAX_CODIGO) error("El código es demasiado grande.")
        val crudo = Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP)
        val sal = ByteArrayOutputStream()
        GZIPInputStream(crudo.inputStream()).use { e ->
            val buf = ByteArray(8192); var total = 0
            while (true) { val n = e.read(buf); if (n < 0) break; total += n; if (total > MAX_JSON) error("El código es demasiado grande."); sal.write(buf, 0, n) }
        }
        val p = Json.perfilDeJson(sal.toString(Charsets.UTF_8.name()))
        val vistos = HashSet<String>()
        val controles = p.controles.filter { it.tipo != "camara" }.take(MAX_CONTROLES).mapIndexed { i, c ->
            var id = c.id.filter { it.isLetterOrDigit() || it == '_' }.take(24).ifEmpty { "c$i" }
            while (!vistos.add(id)) id += "_"
            c.copy(
                id = id, etiqueta = c.etiqueta.take(24),
                x = c.x.coerceIn(0f, 1f), y = c.y.coerceIn(0f, 1f), tam = c.tam.coerceIn(0.03f, 0.45f),
                ancho = c.ancho.coerceIn(0.05f, 1f), alto = c.alto.coerceIn(0.05f, 1f), opacidad = c.opacidad.coerceIn(0.1f, 1f),
                zonaMuerta = c.zonaMuerta.coerceIn(0f, 0.9f), zonaCorrer = c.zonaCorrer.coerceIn(0.3f, 1f), alturaAuto = c.alturaAuto.coerceIn(1f, 6f),
                sensibilidad = c.sensibilidad.coerceIn(0.2f, 3f),
                sectores = c.sectores.take(MAX_SECTORES).map { it.copy(etiqueta = it.etiqueta.take(24)) },
                dirs = c.dirs.entries.take(4).associate { it.key to it.value.take(200) },
            )
        }
        if (controles.none { it.tipo == "joystick" } && controles.isEmpty()) error("El HUD no tiene controles.")
        val nombre = p.nombre.filter { it.isLetterOrDigit() || it in " .+-_" }.trim().take(20).ifEmpty { "HUD importado" }
        val perfil = p.copy(nombre = nombre, estilo = p.estilo.take(160), controles = listOf(CAMARA_TOTAL) + controles)
        // Todo lo que el HUD manda al chat (mensajes y comandos con «/»): se enseña antes de importar.
        val mensajes = controles.flatMap { c -> listOfNotNull(c.accion) + c.dirs.values + c.sectores.mapNotNull { it.accion } }
            .filter { it.removePrefix("a:").startsWith("msg:") }.map { it.removePrefix("a:").drop(4) }.distinct()
        Importado(perfil, mensajes)
    }.recoverCatching { e -> throw IllegalArgumentException(if (e is IllegalStateException) e.message else "El código no es válido o está incompleto.") }
}

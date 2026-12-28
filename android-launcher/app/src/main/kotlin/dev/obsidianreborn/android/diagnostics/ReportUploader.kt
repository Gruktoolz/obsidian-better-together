package dev.obsidianreborn.android.diagnostics

import dev.obsidianreborn.android.BuildConfig
import java.io.File
import java.io.Writer
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import org.json.JSONObject

/** Sends only after the user explicitly confirms or via background queue with consent. */
object ReportUploader {
  // The generated TXT contains bounded device, session, crash and game-log
  // sections. Send the complete file; fail visibly instead of silently trimming it.
  private const val MAX_REPORT_BYTES = 8 * 1024 * 1024L

  fun isConfigured(): Boolean = BuildConfig.REPORTS_ENDPOINT.startsWith("https://")

  fun upload(report: Diagnostics.Report): String {
    require(report.txt.isFile) { "No se encontró el reporte de diagnóstico." }
    val length = report.txt.length()
    require(length <= MAX_REPORT_BYTES) {
      "El reporte completo ($length bytes) supera el límite de 8 MiB; no se enviaron datos parciales."
    }
    val endpoint = BuildConfig.REPORTS_ENDPOINT
    require(endpoint.startsWith("https://")) { "El receptor de reportes aún no está configurado." }

    val connection = URL(endpoint).openConnection() as HttpURLConnection
    try {
      connection.requestMethod = "POST"
      connection.connectTimeout = 15_000
      connection.readTimeout = 25_000
      connection.doOutput = true
      // Apps Script ContentService redirects the response body to a one-time
      // script.googleusercontent.com URL. Follow it as GET; automatic POST
      // redirects can silently turn the upload into a GET at the endpoint.
      connection.instanceFollowRedirects = false
      connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
      connection.setRequestProperty("Accept", "application/json")

      // Stream the JSON payload directly without loading 8 MiB in a single heap buffer
      connection.outputStream.buffered().use { out ->
        val writer = out.writer(Charsets.UTF_8)
        writer.write("{\"schema_version\":1,\"report_id\":")
        writer.write(JSONObject.quote(report.id))
        writer.write(",\"summary\":")
        writer.write(report.spreadsheetSummary.toString())
        writer.write(",\"diagnostic_report\":")
        writeQuotedJsonString(report.txt, writer)
        // obsidian:hook reportes
        // obsidian:hook reportes - the GPU profile as its own key: the receiver files it in the GPU folder, the report in the crashes one.
        if (report.gpuProfile.isNotBlank()) {
          writer.write(",\"gpu_profile\":")
          writer.write(JSONObject.quote(report.gpuProfile))
        }
        writer.write("}")
        writer.flush()
      }

      var status = connection.responseCode
      var response: String
      if (status in 300..399) {
        val location = connection.getHeaderField("Location")
          ?: error("La respuesta del receptor no incluyó la dirección de resultado.")
        val redirected = URL(URL(endpoint), location)
        require(redirected.protocol == "https" && redirected.host == "script.googleusercontent.com") {
          "El receptor devolvió una redirección no válida."
        }
        connection.disconnect()
        val resultConnection = redirected.openConnection() as HttpURLConnection
        try {
          resultConnection.requestMethod = "GET"
          resultConnection.connectTimeout = 15_000
          resultConnection.readTimeout = 25_000
          resultConnection.instanceFollowRedirects = false
          status = resultConnection.responseCode
          val stream = if (status in 200..299) resultConnection.inputStream else resultConnection.errorStream
          response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(4000) }.orEmpty()
        } finally {
          resultConnection.disconnect()
        }
      } else {
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(4000) }.orEmpty()
      }
      require(status in 200..299) { "El servidor respondió HTTP $status." }
      val result = JSONObject(response)
      val ok = result.optBoolean("ok")
      val message = result.optString("message", "")
      // Idempotency: "Este reporte ya estaba registrado." is accepted by script cache as already received.
      if (message.contains("ya estaba registrado")) {
        return message
      }
      require(ok) { result.optString("error", "No se pudo registrar el reporte.") }
      return result.optString("message", "Reporte registrado.")
    } finally {
      connection.disconnect()
    }
  }

  private fun writeQuotedJsonString(file: File, writer: Writer) {
    writer.write("\"")
    file.bufferedReader(Charsets.UTF_8).use { reader ->
      val buf = CharArray(8192)
      while (true) {
        val read = reader.read(buf)
        if (read < 0) break
        for (i in 0 until read) {
          when (val c = buf[i]) {
            '\\' -> writer.write("\\\\")
            '"' -> writer.write("\\\"")
            '\n' -> writer.write("\\n")
            '\r' -> writer.write("\\r")
            '\t' -> writer.write("\\t")
            '\b' -> writer.write("\\b")
            '\u000C' -> writer.write("\\f")
            in '\u0000'..'\u001F' -> {
              writer.write(String.format(Locale.US, "\\u%04x", c.code))
            }
            else -> writer.write(c.code)
          }
        }
      }
    }
    writer.write("\"")
  }
}

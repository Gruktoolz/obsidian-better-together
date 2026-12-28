package dev.obsidianreborn.android.diagnostics

/** Kept independent of Android so privacy and spreadsheet escaping are testable. */
object ReportText {
  private val secrets = Regex("""(?i)((?:"|')?(?:access[_-]?token|refresh[_-]?token|id[_-]?token|client[_-]?secret|authorization|password)(?:"|')?\s*[:=]\s*)(?:"[^"]*"|'[^']*'|[^\s,;}]+)""")
  private val bearer = Regex("""(?i)Bearer\s+[A-Za-z0-9._~+/-]+=*""")
  private val jwt = Regex("""\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\b""")
  private val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
  private val chat = Regex("""(?i)(?:\[[^\]]*\]:\s*)?System chat:\s*.*""")
  private val path = Regex("""/(?:data/(?:user|data)|storage|sdcard)/[^\s"']+""")
  fun scrub(input: String): String = input.lineSequence().map { line ->
    var out = bearer.replace(line, "Bearer [oculto]")
    out = secrets.replace(out) { "${it.groupValues[1]}\"[oculto]\"" }
    out = jwt.replace(out, "[token oculto]")
    out = email.replace(out, "[correo oculto]")
    out = chat.replace(out, "[chat privado oculto]")
    path.replace(out, "[ruta privada]")
  }.joinToString("\n")

  fun csvCell(value: String): String {
    var cell = scrub(value).take(4000)
    if (cell.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) cell = "'$cell"
    return "\"${cell.replace("\"", "\"\"")}\""
  }
  fun csv(headers: List<String>, values: List<String>): String =
    "\uFEFF" + headers.joinToString(";", transform = ::csvCell) + "\r\n" +
      values.joinToString(";", transform = ::csvCell) + "\r\n"
}

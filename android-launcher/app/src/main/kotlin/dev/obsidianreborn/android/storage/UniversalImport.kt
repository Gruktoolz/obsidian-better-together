package dev.obsidianreborn.android.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Obsidian (module `importar-todo`): one way in for any texture pack, shader pack or mod, from any
 * tab, a file manager ("Open with") or a share sheet. The kind is read from the file itself (its name
 * and, for archives, what is inside), not from the tab the player happened to be on:
 *  - texture packs: Java `.zip` (`pack.mcmeta`, `assets/`) and Bedrock `.mcpack`;
 *  - shader packs: Obsidian's `.hshader` / `obsidian-shaders.toml`, and OptiFine/Iris zips (`shaders/`);
 *  - mods: Obsidian's `.hmod`;
 *  - Java mods (`.jar`): they cannot run, but their art (`assets/`: textures, models, sounds, languages)
 *    is ported into a texture pack, which is what a Java mod gives that the engine can use;
 *  - native mods (`.hnmod`): source packages built with cargo; explained, not installed.
 */
object UniversalImport {
  enum class Kind { TEXTURES, SHADER, MOD, JAVA_MOD, NATIVE_MOD, UNKNOWN }

  data class Result(val kind: Kind, val name: String, val message: String)

  private const val MAX_SNIFF_ENTRIES = 4000
  private const val PORT_PACK_FORMAT = 34

  fun displayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
      if (c.moveToFirst()) return c.getString(0) ?: ""
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: ""
  }

  /** What the file is: by extension first, then by the archive's entries. */
  fun classify(context: Context, uri: Uri, name: String = displayName(context, uri)): Kind {
    val lower = name.lowercase()
    when {
      lower.endsWith(".hshader") -> return Kind.SHADER
      lower.endsWith(".hmod") -> return Kind.MOD
      lower.endsWith(".hnmod") -> return Kind.NATIVE_MOD
      lower.endsWith(".jar") -> return Kind.JAVA_MOD
      lower.endsWith(".mcpack") || lower.endsWith(".mcaddon") -> return Kind.TEXTURES
    }
    var shaders = false
    var mod = false
    var textures = false
    var count = 0
    runCatching {
      context.contentResolver.openInputStream(uri)?.use { raw ->
        ZipInputStream(raw.buffered()).use { zip ->
          var entry: ZipEntry? = zip.nextEntry
          while (entry != null && count++ < MAX_SNIFF_ENTRIES) {
            val path = entry.name.replace('\\', '/')
            val tail = path.substringAfterLast('/')
            when {
              tail == "obsidian-shaders.toml" -> return Kind.SHADER
              tail == "mod.wasm" || tail == "obsidian-mod.toml" -> mod = true
              path.startsWith("shaders/") || path.contains("/shaders/") -> shaders = true
              tail == "pack.mcmeta" || path.startsWith("assets/") || path.startsWith("textures/") -> textures = true
            }
            entry = zip.nextEntry
          }
        }
      }
    }
    return when {
      mod -> Kind.MOD
      shaders -> Kind.SHADER
      textures -> Kind.TEXTURES
      else -> Kind.UNKNOWN
    }
  }

  /** Imports one file and says what was done. Errors come as exceptions with a message for the player. */
  fun importOne(context: Context, uri: Uri): Result {
    val name = displayName(context, uri)
    return when (val kind = classify(context, uri, name)) {
      Kind.TEXTURES -> {
        val pack = AddonManager.importResourcePack(context, uri)
        Result(kind, pack.title, "Paquete de texturas «${pack.title}» instalado y activado.")
      }
      Kind.SHADER -> {
        val shader = AddonManager.importShaderPack(context, uri)
        Result(kind, shader.name, "Shader «${shader.name}» instalado.")
      }
      Kind.MOD -> {
        val mod = AddonManager.importMod(context, uri)
        Result(kind, mod.name, "Mod «${mod.name}» instalado.")
      }
      Kind.JAVA_MOD -> portJavaMod(context, uri, name)
      Kind.NATIVE_MOD -> error(
        "«$name» es un mod nativo (.hnmod): código Rust que hay que compilar contra el motor y no se puede instalar " +
          "en Android al vuelo. Los mods .hmod, los shaders y las texturas sí.",
      )
      Kind.UNKNOWN -> error(
        "No reconozco «$name». Acepto texturas (.zip, .mcpack), shaders (.hshader o .zip de OptiFine/Iris), " +
          "mods (.hmod) y mods Java (.jar, solo se portan sus texturas, modelos, sonidos e idiomas).",
      )
    }
  }

  /**
   * A Java mod cannot run on the engine, but its `assets/` can be read: textures, models, block states,
   * sounds and languages go into a texture pack named after the mod, installed like any other.
   */
  private fun portJavaMod(context: Context, uri: Uri, name: String): Result {
    val base = name.substringBeforeLast('.').ifBlank { "mod" }
    val out = File(context.cacheDir, "port-${UUID.randomUUID()}").apply { mkdirs() }
    val zipFile = File(out, "${base.replace(Regex("[^A-Za-z0-9_.+\\-]"), "_")}-assets.zip")
    var copied = 0
    try {
      context.contentResolver.openInputStream(uri)?.use { raw ->
        ZipInputStream(raw.buffered()).use { input ->
          ZipOutputStream(zipFile.outputStream().buffered()).use { output ->
            output.putNextEntry(ZipEntry("pack.mcmeta"))
            output.write(
              """{"pack":{"pack_format":$PORT_PACK_FORMAT,"description":"Assets ported from the Java mod $base"}}""".toByteArray(),
            )
            output.closeEntry()
            var entry: ZipEntry? = input.nextEntry
            while (entry != null) {
              val path = entry.name.replace('\\', '/')
              if (!entry.isDirectory && path.startsWith("assets/") && !path.split('/').contains("..") && copied < 50_000) {
                output.putNextEntry(ZipEntry(path))
                input.copyTo(output)
                output.closeEntry()
                copied++
              }
              entry = input.nextEntry
            }
          }
        }
      }
      if (copied == 0) error("«$name» es un mod Java sin texturas, modelos ni idiomas (no tiene assets/): no hay nada que portar.")
      val pack = AddonManager.importResourcePack(context, Uri.fromFile(zipFile))
      return Result(
        Kind.JAVA_MOD, pack.title,
        "«$name» no puede ejecutarse (es un mod Java), pero se portaron $copied archivos de su carpeta assets/ " +
          "(texturas, modelos, sonidos, idiomas) como paquete de texturas «${pack.title}».",
      )
    } finally {
      out.deleteRecursively()
    }
  }
}

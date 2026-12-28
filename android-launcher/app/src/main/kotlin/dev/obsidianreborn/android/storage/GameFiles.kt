package dev.obsidianreborn.android.storage

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * Obsidian (module `archivos`): what the game's "Open Folder" buttons and links do on Android.
 * The engine calls `ObsidianNativeActivity.openObsidianPath/openObsidianUrl` (crates/obsidian-client/
 * src/obsidian_files.rs); a folder under the game home opens in the system file manager through
 * [ObsidianFilesProvider], which exposes it as the "Obsidian" root.
 */
object GameFiles {
  /** Folders with their own shortcut in the provider (the same ids as its `folders`). */
  private val shortcuts = linkedMapOf(
    "saves" to "saves", "resourcepacks" to "packs", "shaderpacks" to "shaders",
    "obsidian-mods" to "mods", "screenshots" to "screenshots", "logs" to "logs",
    "reports" to "reports", "backups" to "backups",
  )

  /** The provider's document id for a path under the game home, or null when it is not under it. */
  fun documentId(home: File, path: File): String? {
    val base = runCatching { home.canonicalFile }.getOrNull() ?: return null
    val target = runCatching { path.canonicalFile }.getOrNull() ?: return null
    if (target.path != base.path && !target.path.startsWith(base.path + File.separator)) return null
    val relative = target.relativeTo(base).path.replace(File.separatorChar, '/')
    if (relative.isEmpty()) return "game"
    val first = relative.substringBefore('/')
    val rest = relative.substringAfter('/', "")
    val shortcut = shortcuts[first]
    return when {
      shortcut != null -> if (rest.isEmpty()) shortcut else "$shortcut/$rest"
      else -> "game/$relative"
    }
  }

  /** Shows `path` in the file manager; a path outside the game home opens the Obsidian root. */
  fun open(activity: Activity, path: String) {
    val home = ObsidianStorage.gameHome(activity)
    val file = File(path).let { if (it.isAbsolute) it else File(home, path) }
    val id = documentId(home, file) ?: "obsidian"
    val authority = "${activity.packageName}.files"
    val uri = DocumentsContract.buildDocumentUri(authority, id)
    val show = Intent(Intent.ACTION_VIEW)
      .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    // The system's document viewer straight away (no app chooser); any other app that takes the
    // directory type is the fallback.
    for (viewer in listOf("com.google.android.documentsui", "com.android.documentsui")) {
      try {
        activity.startActivity(Intent(show).setPackage(viewer))
        return
      } catch (_: ActivityNotFoundException) {
      }
    }
    try {
      activity.startActivity(show)
    } catch (_: ActivityNotFoundException) {
      // No viewer takes the directory type: the system picker, opened on the same folder.
      val pick = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        .putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      runCatching { activity.startActivity(pick) }
    }
  }

  /** Opens a web link in the browser. */
  fun openUrl(activity: Activity, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme !in setOf("http", "https")) return // only web links, as the game's dialogs do
    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
  }
}

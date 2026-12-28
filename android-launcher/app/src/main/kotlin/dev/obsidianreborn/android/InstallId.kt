package dev.obsidianreborn.android

import android.content.Context
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import com.google.android.gms.tasks.Tasks
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Obsidian (module `usuarios`): one random id per installation, so reports can be grouped by person and a person with
 * a failure can be told about it. No device identifier is read: it is a random UUID, kept in three places so that it
 * outlives a reinstall as often as Android allows:
 *  - the app's preferences (`obsidian_install.xml`),
 *  - Android's Auto Backup (only that file: `xml/backup_rules.xml`, `xml/data_extraction_rules.xml`),
 *  - Google's Block Store (survives uninstalling and a move to a new phone with the same Google account;
 *    missing without Google Play services, and lost on a factory reset).
 * It is sent only with the report consent (`DiagnosticQueueManager.ConsentState.GRANTED`); `forget` removes it
 * (the "borrar mis datos" button asks the receiver to delete the person's rows first).
 */
object InstallId {
  private const val PREFS = "obsidian_install"
  private const val KEY = "id"
  private const val STORE_KEY = "obsidian_install_id"
  private val shape = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

  @Volatile private var cached: String? = null

  /** The id when it is already known, else empty (a report that leaves before `ensure` ends goes without it). */
  fun current(context: Context): String {
    cached?.let { return it }
    val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
    return saved?.takeIf(shape::matches)?.also { cached = it }.orEmpty()
  }

  /**
   * Finds the id (preferences, then Block Store: a reinstall) or makes it, and makes sure both hold it. Blocks for a
   * few seconds at most (the Block Store answers asynchronously): call it off the main thread.
   */
  fun ensure(context: Context): String {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    var id = prefs.getString(KEY, null)?.takeIf(shape::matches)
    if (id == null) id = fromBlockStore(context)
    if (id == null) id = UUID.randomUUID().toString()
    if (prefs.getString(KEY, null) != id) prefs.edit().putString(KEY, id).apply()
    toBlockStore(context, id)
    cached = id
    return id
  }

  /** The person left (consent withdrawn and data deleted): a new id is made if they come back. */
  fun forget(context: Context) {
    cached = null
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    runCatching {
      Blockstore.getClient(context).deleteBytes(
        com.google.android.gms.auth.blockstore.DeleteBytesRequest.Builder().setKeys(listOf(STORE_KEY)).build(),
      )
    }
  }

  private fun fromBlockStore(context: Context): String? = runCatching {
    val task = Blockstore.getClient(context)
      .retrieveBytes(RetrieveBytesRequest.Builder().setKeys(listOf(STORE_KEY)).build())
    val bytes = Tasks.await(task, 5, TimeUnit.SECONDS).blockstoreDataMap[STORE_KEY]?.bytes
    bytes?.toString(Charsets.UTF_8)?.takeIf(shape::matches)
  }.getOrNull()

  private fun toBlockStore(context: Context, id: String) {
    runCatching {
      val data = StoreBytesData.Builder().setKey(STORE_KEY).setBytes(id.toByteArray(Charsets.UTF_8))
        .setShouldBackupToCloud(true).build()
      Tasks.await(Blockstore.getClient(context).storeBytes(data), 5, TimeUnit.SECONDS)
    }
  }
}

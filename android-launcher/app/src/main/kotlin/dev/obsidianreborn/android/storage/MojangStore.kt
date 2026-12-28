package dev.obsidianreborn.android.storage

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import java.util.zip.Inflater

/**
 * The one copy of Mojang's files on the phone, in Mojang's own layout
 * (`versions/`, `libraries/`, `assets/indexes`, `assets/objects`), shared by every
 * engine: a sound downloaded for 26.3 is the file 1.8.9 plays, never a second copy.
 * Everything comes straight from Mojang's servers and is checked against Mojang's SHA-1.
 */
object MojangStore {
  private const val MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
  const val RESOURCES = "https://resources.download.minecraft.net/"

  data class Item(val url: String, val file: File, val sha1: String?, val size: Long)

  /** `files/minecraft`; moves the 1.8.9 engine's earlier `files/java/minecraft` into it once. */
  fun root(context: Context): File {
    val root = File(context.filesDir, "minecraft")
    val old = File(context.filesDir, "java/minecraft")
    if (!root.exists() && old.isDirectory) old.renameTo(root)
    root.mkdirs()
    return root
  }

  fun objectFile(root: File, hash: String) = File(root, "assets/objects/${hash.take(2)}/$hash")

  /**
   * Moves `file` into the store under its SHA-1 and leaves a link in its place, so a
   * file both versions use exists once; a link already into the store is read back.
   * Returns (hash, size), or null when `file` does not exist.
   */
  fun adopt(root: File, file: File): Pair<String, Long>? {
    val path = file.toPath()
    if (java.nio.file.Files.isSymbolicLink(path)) {
      val target = File(java.nio.file.Files.readSymbolicLink(path).toString())
      return if (target.isFile) target.name to target.length() else null
    }
    if (!file.isFile) return null
    val bytes = file.readBytes()
    val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
    val stored = objectFile(root, hash)
    if (!stored.isFile || stored.length() != bytes.size.toLong()) {
      stored.parentFile?.mkdirs()
      val part = File(stored.path + ".adopt")
      part.writeBytes(bytes)
      check(part.renameTo(stored)) { "No se pudo guardar ${file.name}" }
    }
    val link = File(file.path + ".link")
    link.delete()
    android.system.Os.symlink(stored.absolutePath, link.absolutePath)
    check(link.renameTo(file)) { "No se pudo enlazar ${file.name}" }
    return hash to bytes.size.toLong()
  }

  /** `versions/<id>/<id>.json`, from Mojang's manifest the first time. */
  fun versionJson(root: File, id: String): JSONObject {
    val json = File(root, "versions/$id/$id.json")
    if (!json.isFile) {
      val entry = JSONObject(fetch(MANIFEST)).getJSONArray("versions").let { list ->
        (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.getString("id") == id }
      } ?: error("Mojang no publica Minecraft $id")
      download(Item(entry.getString("url"), json, entry.optString("sha1").ifEmpty { null }, -1))
    }
    return JSONObject(json.readText())
  }

  /** The version's asset index (`assets/indexes/<id>.json`): name -> (hash, size). */
  fun assetIndex(root: File, version: JSONObject): Map<String, Pair<String, Long>> {
    val ref = version.getJSONObject("assetIndex")
    val file = File(root, "assets/indexes/${ref.getString("id")}.json")
    if (!file.isFile || file.length() != ref.getLong("size")) {
      download(Item(ref.getString("url"), file, ref.getString("sha1"), ref.getLong("size")))
    }
    return parseIndex(file)
  }

  fun parseIndex(file: File): Map<String, Pair<String, Long>> {
    val objects = JSONObject(file.readText()).getJSONObject("objects")
    return objects.keys().asSequence().associateWith { name ->
      objects.getJSONObject(name).let { it.getString("hash") to it.getLong("size") }
    }
  }

  fun objectItem(root: File, hash: String, size: Long) =
    Item("$RESOURCES${hash.take(2)}/$hash", objectFile(root, hash), hash, size)

  /** Parallel connections: Mojang's CDN serves many at once; files are small, so latency, not bandwidth, sets the pace. */
  private const val CONNECTIONS = 32

  /** Downloads what is missing, [CONNECTIONS] at a time; `progress(doneBytes, totalBytes)`. */
  fun downloadAll(items: Collection<Item>, progress: (Long, Long) -> Unit = { _, _ -> }) {
    // Largest first: big files stream while the many small ones overlap their round trips.
    val missing = items.distinctBy { it.file.path }.filter { !it.file.isFile || it.file.length() != it.size }
      .sortedByDescending { it.size }
    if (missing.isEmpty()) return
    val total = missing.sumOf { it.size.coerceAtLeast(0) }
    val done = AtomicLong()
    val count = AtomicInteger()
    val failure = arrayOfNulls<Throwable>(1)
    val pool = Executors.newFixedThreadPool(CONNECTIONS)
    progress(0, total)
    for (item in missing) pool.execute {
      if (failure[0] != null) return@execute
      runCatching { download(item) }.onFailure { synchronized(failure) { if (failure[0] == null) failure[0] = it } }
      val bytes = done.addAndGet(item.size.coerceAtLeast(0))
      if (count.incrementAndGet() % 16 == 0) progress(bytes, total)
    }
    pool.shutdown()
    pool.awaitTermination(2, TimeUnit.HOURS)
    failure[0]?.let { throw IllegalStateException("La descarga desde Mojang falló: ${it.message}", it) }
    progress(total, total)
  }

  fun fetch(url: String): String = open(url).inputStream.use { it.readBytes().decodeToString() }

  private fun open(url: String, range: LongRange? = null): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
      connectTimeout = 15_000
      readTimeout = 30_000
      setRequestProperty("User-Agent", "Obsidian")
      if (range != null) setRequestProperty("Range", "bytes=${range.first}-${range.last}")
      val expected = if (range != null) 206 else 200
      check(responseCode == expected) { "HTTP $responseCode para $url" }
    }

  fun download(item: Item) {
    item.file.parentFile?.mkdirs()
    val part = File(item.file.path + ".part")
    repeat(3) { attempt ->
      runCatching {
        val digest = MessageDigest.getInstance("SHA-1")
        open(item.url).inputStream.use { input ->
          part.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
              val n = input.read(buffer)
              if (n < 0) break
              digest.update(buffer, 0, n)
              out.write(buffer, 0, n)
            }
          }
        }
        val sha1 = digest.digest().joinToString("") { "%02x".format(it) }
        check(item.sha1 == null || sha1 == item.sha1) { "SHA-1 distinto en ${item.file.name}" }
        check(part.renameTo(item.file)) { "No se pudo guardar ${item.file.name}" }
        return
      }.onFailure { if (attempt == 2) { part.delete(); throw it } }
    }
  }

  /**
   * Extracts the jar entries `wanted` selects without downloading the whole jar: reads
   * its central directory, then fetches only the byte spans holding those entries
   * (Mojang's server answers range requests). Each entry is checked by its CRC-32; the
   * URL itself names the jar's SHA-1, which the caller checks against the version JSON.
   */
  fun extractFromRemoteJar(url: String, size: Long, to: File, wanted: (String) -> Boolean, progress: (Long, Long) -> Unit) {
    val tailLength = minOf(size, 66_000L)
    val tail = open(url, (size - tailLength) until size).inputStream.use { it.readBytes() }
    val eocd = (tail.size - 22 downTo 0).firstOrNull { tail.u32(it) == 0x06054b50L }
      ?: error("El jar de Mojang no tiene directorio central")
    val entries = tail.u16(eocd + 10)
    val cdSize = tail.u32(eocd + 12)
    val cdOffset = tail.u32(eocd + 16)
    val cd = open(url, cdOffset until cdOffset + cdSize).inputStream.use { it.readBytes() }
    data class Entry(val name: String, val method: Int, val crc: Long, val packed: Long, val size: Long, val offset: Long)
    val list = ArrayList<Entry>(entries)
    var p = 0
    repeat(entries) {
      check(cd.u32(p) == 0x02014b50L) { "Directorio central dañado" }
      val nameLen = cd.u16(p + 28); val extraLen = cd.u16(p + 30); val commentLen = cd.u16(p + 32)
      val name = String(cd, p + 46, nameLen, Charsets.UTF_8)
      if (!name.endsWith("/") && wanted(name)) {
        list += Entry(name, cd.u16(p + 10), cd.u32(p + 16), cd.u32(p + 20), cd.u32(p + 24), cd.u32(p + 42))
      }
      p += 46 + nameLen + extraLen + commentLen
    }
    list.sortBy { it.offset }
    // Neighbouring entries share one request of up to ~2 MB; a gap over 256 KB
    // (classes nobody needs) starts a new one. The requests run in parallel.
    val spans = mutableListOf<MutableList<Entry>>()
    var spanBytes = 0L
    for (e in list) {
      val last = spans.lastOrNull()?.last()
      if (last != null && spanBytes < 2L * 1024 * 1024 && e.offset - (last.offset + 30 + 1024 + last.packed) < 256 * 1024) {
        spans.last() += e
      } else {
        spans += mutableListOf(e)
        spanBytes = 0
      }
      spanBytes += e.packed
    }
    val total = list.sumOf { it.packed }
    val done = AtomicLong()
    val root = to.canonicalPath
    val failure = arrayOfNulls<Throwable>(1)
    val pool = Executors.newFixedThreadPool(CONNECTIONS)
    for (span in spans) pool.execute { if (failure[0] == null) runCatching {
      val start = span.first().offset
      val end = minOf(size, span.last().offset + span.last().packed + 30 + 1024 + 512)
      val spool = File.createTempFile("jar-span", ".bin", to)
      try {
        open(url, start until end).inputStream.use { input -> spool.outputStream().use { input.copyTo(it, 1 shl 16) } }
        RandomAccessFile(spool, "r").use { raf ->
          for (e in span) {
            val header = ByteArray(30)
            raf.seek(e.offset - start); raf.readFully(header)
            check(header.u32(0) == 0x04034b50L) { "Entrada dañada: ${e.name}" }
            val packed = ByteArray(e.packed.toInt())
            raf.seek(e.offset - start + 30 + header.u16(26) + header.u16(28)); raf.readFully(packed)
            val data = when (e.method) {
              0 -> packed
              8 -> Inflater(true).run {
                setInput(packed)
                ByteArray(e.size.toInt()).also { out ->
                  var n = 0
                  while (n < out.size && !finished()) n += inflate(out, n, out.size - n)
                  end()
                  check(n == out.size) { "Entrada incompleta: ${e.name}" }
                }
              }
              else -> error("Compresión no soportada en ${e.name}")
            }
            check(CRC32().apply { update(data) }.value == e.crc) { "CRC distinto en ${e.name}" }
            val file = File(to, e.name)
            check(file.canonicalPath.startsWith("$root/")) { "Ruta no válida en el jar: ${e.name}" }
            file.parentFile?.mkdirs()
            file.writeBytes(data)
            done.addAndGet(e.packed)
          }
        }
        progress(done.get(), total)
      } finally {
        spool.delete()
      }
    }.onFailure { synchronized(failure) { if (failure[0] == null) failure[0] = it } } }
    pool.shutdown()
    pool.awaitTermination(2, TimeUnit.HOURS)
    failure[0]?.let { throw IllegalStateException("La descarga del jar de Mojang falló: ${it.message}", it) }
  }

  private fun ByteArray.u16(at: Int) = (this[at].toInt() and 0xff) or ((this[at + 1].toInt() and 0xff) shl 8)
  private fun ByteArray.u32(at: Int) = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
}

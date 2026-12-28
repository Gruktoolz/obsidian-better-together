package dev.obsidianreborn.android.diagnostics

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.json.JSONArray
import org.json.JSONObject

internal const val MAX_INPUT_BYTES = 512 * 1024 // Read at most 512 KiB from trace stream
internal const val MAX_FRAMES = 64
internal const val MAX_SUMMARY_CHARS = 64 * 1024

/**
 * Sanitizes strings by replacing control characters, newlines, and carriage returns with spaces.
 */
internal fun sanitize(input: String?): String {
  if (input == null) return ""
  val sb = StringBuilder(input.length)
  for (ch in input) {
    if (ch == '\r' || ch == '\n' || ch == '\t') {
      sb.append(' ')
    } else if (ch.code in 0..31 || ch.code == 127) {
      sb.append(' ')
    } else {
      sb.append(ch)
    }
  }
  return sb.toString().replace(Regex("\\s+"), " ").trim()
}

/**
 * Lightweight, zero-dependency Protobuf wire-format parser for Android native crash tombstones (debuggerd tombstone.proto).
 *
 * Extracts strictly minimized diagnostic metadata:
 * - Signal name, number, code, fault address
 * - Crashing thread (name, TID)
 * - Up to 64 stack frames (function, offset, library basename, build ID)
 *
 * Excludes CPU registers, memory dumps, FDs, cmdline, detailed mappings and log buffers for privacy.
 * Enforces a 64 frames cap in both text and JSON, and a 64 KiB total summary size limit.
 */
object TombstoneParser {
  const val MAX_INPUT_BYTES = dev.obsidianreborn.android.diagnostics.MAX_INPUT_BYTES
  const val MAX_FRAMES = dev.obsidianreborn.android.diagnostics.MAX_FRAMES
  const val MAX_SUMMARY_CHARS = dev.obsidianreborn.android.diagnostics.MAX_SUMMARY_CHARS

  fun sanitize(input: String?): String = dev.obsidianreborn.android.diagnostics.sanitize(input)

  private val streamReaderExecutor by lazy {
    Executors.newCachedThreadPool { runnable ->
      Thread(runnable, "tombstone-reader").apply { isDaemon = true }
    }
  }

  internal data class StreamReadResult(
    val bytes: ByteArray,
    val exceededLimit: Boolean,
    val timedOut: Boolean = false,
    val error: Exception? = null,
  )

  internal fun readStreamWithLimit(
    stream: InputStream,
    maxBytes: Int = MAX_INPUT_BYTES,
    timeoutMs: Long = 3000L,
  ): StreamReadResult {
    val task = streamReaderExecutor.submit(Callable {
      val buffer = ByteArray(maxBytes)
      var total = 0
      while (total < maxBytes) {
        val count = stream.read(buffer, total, maxBytes - total)
        if (count < 0) break
        total += count
      }
      val exceeded = if (total == maxBytes) {
        val extra = runCatching { stream.read() }.getOrDefault(-1)
        extra != -1
      } else {
        false
      }
      Pair(buffer.copyOf(total), exceeded)
    })

    return try {
      val (bytes, exceeded) = task.get(timeoutMs, TimeUnit.MILLISECONDS)
      StreamReadResult(bytes = bytes, exceededLimit = exceeded)
    } catch (e: TimeoutException) {
      task.cancel(true)
      StreamReadResult(bytes = ByteArray(0), exceededLimit = false, timedOut = true)
    } catch (e: ExecutionException) {
      val cause = (e.cause as? Exception) ?: e
      StreamReadResult(bytes = ByteArray(0), exceededLimit = false, error = cause)
    } catch (e: Exception) {
      StreamReadResult(bytes = ByteArray(0), exceededLimit = false, error = e)
    }
  }

  data class BacktraceFrame(
    val index: Int,
    val pc: Long,
    val relPc: Long,
    val functionName: String,
    val functionOffset: Long,
    val libraryName: String,
    val buildId: String,
  ) {
    fun toLine(): String {
      val pcHex = "%016x".format(Locale.US, if (relPc != 0L) relPc else pc)
      val lib = if (libraryName.isNotBlank()) libraryName else "<anónimo>"
      val func = if (functionName.isNotBlank()) {
        if (functionOffset > 0) " ($functionName + 0x${functionOffset.toString(16)})"
        else " ($functionName)"
      } else if (functionOffset > 0) {
        " + 0x${functionOffset.toString(16)}"
      } else ""
      val build = if (buildId.isNotBlank()) " (BuildId: $buildId)" else ""
      return "  #%02d pc $pcHex  $lib$func$build".format(Locale.US, index)
    }

    fun toJson(): JSONObject = JSONObject()
      .put("index", index)
      .put("pc", "0x%x".format(Locale.US, pc))
      .put("rel_pc", "0x%x".format(Locale.US, relPc))
      .put("function", functionName)
      .put("function_offset", functionOffset)
      .put("library", libraryName)
      .put("build_id", buildId)
  }

  data class NativeThread(
    val id: Int,
    val name: String,
    val frames: List<BacktraceFrame>,
  ) {
    fun toJson(): JSONObject {
      val framesToShow = frames.take(MAX_FRAMES)
      return JSONObject()
        .put("id", id)
        .put("name", name)
        .put("frames", JSONArray(framesToShow.map { it.toJson() }))
        .put("frames_capped", frames.size > MAX_FRAMES)
        .put("total_frames_count", frames.size)
    }
  }

  data class NativeSignal(
    val number: Int,
    val name: String,
    val code: Int,
    val codeName: String,
    val faultAddress: Long?,
  ) {
    fun toHeader(): String {
      val sigDesc = if (name.isNotBlank()) "$name ($number)" else "Señal $number"
      val codeDesc = if (codeName.isNotBlank()) "$codeName ($code)" else "código $code"
      val addrDesc = if (faultAddress != null) ", dirección de fallo: 0x%016x".format(Locale.US, faultAddress) else ""
      return "Señal: $sigDesc, código: $codeDesc$addrDesc"
    }

    fun toJson(): JSONObject = JSONObject()
      .put("number", number)
      .put("name", name)
      .put("code", code)
      .put("code_name", codeName)
      .put("fault_address", faultAddress?.let { "0x%x".format(Locale.US, it) } ?: JSONObject.NULL)
  }

  data class NativeTraceSummary(
    val signal: NativeSignal?,
    val crashingThread: NativeThread?,
    val allThreadsCount: Int,
    val truncated: Boolean,
    val inputTruncatedByLimit: Boolean = false,
    val framesCapped: Boolean = (crashingThread?.frames?.size ?: 0) > MAX_FRAMES,
    val note: String? = null,
  ) {
    fun toReportString(): String = buildString {
      appendLine("--- TRAZA NATIVA CORRELACIONADA (TOMBSTONE MINIMIZADO) ---")
      if (signal != null) {
        appendLine(signal.toHeader())
      } else {
        appendLine("Señal: no identificada en tombstone.")
      }
      if (crashingThread != null) {
        val threadDesc = if (crashingThread.name.isNotBlank()) "\"${crashingThread.name}\"" else "<sin nombre>"
        appendLine("Hilo causante: $threadDesc (TID ${crashingThread.id})")
        if (crashingThread.frames.isEmpty()) {
          appendLine("Pila de llamadas nativa: sin frames disponibles en el tombstone.")
        } else {
          appendLine("Pila de llamadas nativa (hasta ${MAX_FRAMES} frames):")
          val framesToShow = crashingThread.frames.take(MAX_FRAMES)
          for (frame in framesToShow) {
            appendLine(frame.toLine())
          }
          if (crashingThread.frames.size > MAX_FRAMES) {
            appendLine("  [Aviso: Pila limitada a $MAX_FRAMES frames por seguridad; ${crashingThread.frames.size} frames en total]")
          }
        }
      } else {
        appendLine("Hilo causante: no registrado.")
      }
      if (note != null) {
        appendLine("Nota: $note")
      }
      if (inputTruncatedByLimit) {
        appendLine("[Aviso: Stream de traza excede el límite de 512 KiB; fue truncado por límite de seguridad]")
      } else if (truncated) {
        appendLine("[Aviso: Traza nativa truncada o incompleta por límites de seguridad]")
      }
    }.let { text ->
      if (text.length > MAX_SUMMARY_CHARS) {
        text.take(MAX_SUMMARY_CHARS - 80) + "\n[Aviso: Resumen de traza truncado a 64 KiB por límite de seguridad]\n"
      } else {
        text
      }
    }

    fun toJson(): JSONObject = JSONObject()
      .put("signal", signal?.toJson() ?: JSONObject.NULL)
      .put("crashing_thread", crashingThread?.toJson() ?: JSONObject.NULL)
      .put("all_threads_count", allThreadsCount)
      .put("truncated", truncated)
      .put("input_truncated_by_limit", inputTruncatedByLimit)
      .put("frames_capped", framesCapped)
      .put("note", note ?: JSONObject.NULL)

    fun toSafeJsonString(maxChars: Int = MAX_SUMMARY_CHARS): String {
      val raw = toJson().toString()
      return if (raw.length > maxChars) {
        JSONObject()
          .put("error", "json_exceeded_size_limit")
          .put("truncated", true)
          .put("note", sanitize("JSON de traza excedió el límite de 64 KiB; fue omitido por seguridad."))
          .toString()
      } else {
        raw
      }
    }

    companion object {
      fun unavailable(reason: String): NativeTraceSummary =
        NativeTraceSummary(
          signal = null,
          crashingThread = null,
          allThreadsCount = 0,
          truncated = false,
          inputTruncatedByLimit = false,
          framesCapped = false,
          note = sanitize(reason),
        )
    }
  }

  fun parse(stream: InputStream): NativeTraceSummary {
    val readResult = readStreamWithLimit(stream, MAX_INPUT_BYTES)
    if (readResult.timedOut) {
      return NativeTraceSummary.unavailable("Tiempo de espera agotado (3s) al leer el stream de traza.")
    }
    if (readResult.error != null) {
      return NativeTraceSummary.unavailable("Fallo al leer stream de traza: ${readResult.error.javaClass.simpleName} (${readResult.error.message})")
    }
    val rawBytes = readResult.bytes
    if (rawBytes.isEmpty()) {
      return NativeTraceSummary.unavailable("El stream de traza está vacío (0 bytes).")
    }

    var crashingTid = 0
    var signal: NativeSignal? = null
    val threads = mutableListOf<NativeThread>()
    var truncated = readResult.exceededLimit
    val inputTruncatedByLimit = readResult.exceededLimit
    var parseErrorNote: String? = null

    try {
      val reader = ProtoReader(rawBytes)
      while (reader.hasMore()) {
        val tag = reader.readTag() ?: break
        when (tag.fieldNumber) {
          6 -> { // tid (uint32)
            if (tag.wireType == 0) crashingTid = reader.readVarint().toInt() else reader.skip(tag.wireType)
          }
          10 -> { // signal_info (Signal message)
            if (tag.wireType == 2) {
              val len = reader.readVarint().toInt()
              val sub = reader.subReader(len)
              signal = parseSignal(sub)
            } else {
              reader.skip(tag.wireType)
            }
          }
          16 -> { // threads (map<uint32, Thread> or repeated Thread)
            if (tag.wireType == 2) {
              val len = reader.readVarint().toInt()
              val sub = reader.subReader(len)
              val thread = parseThreadEntry(sub)
              if (thread != null) threads.add(thread)
            } else {
              reader.skip(tag.wireType)
            }
          }
          else -> reader.skip(tag.wireType)
        }
      }
    } catch (e: Exception) {
      truncated = true
      parseErrorNote = sanitize("Lectura de traza interrumpida: ${e.javaClass.simpleName} (${e.message})")
    }

    val selectedThread = if (crashingTid != 0) {
      threads.firstOrNull { it.id == crashingTid } ?: threads.firstOrNull()
    } else {
      threads.firstOrNull()
    }

    val framesCapped = (selectedThread?.frames?.size ?: 0) > MAX_FRAMES

    return NativeTraceSummary(
      signal = signal,
      crashingThread = selectedThread,
      allThreadsCount = threads.size,
      truncated = truncated,
      inputTruncatedByLimit = inputTruncatedByLimit,
      framesCapped = framesCapped,
      note = parseErrorNote,
    )
  }

  private fun parseSignal(reader: ProtoReader): NativeSignal {
    var number = 0
    var name = ""
    var code = 0
    var codeName = ""
    var hasFault = false
    var faultAddress: Long? = null

    while (reader.hasMore()) {
      val tag = reader.readTag() ?: break
      when (tag.fieldNumber) {
        1 -> if (tag.wireType == 0) number = reader.readVarint().toInt() else reader.skip(tag.wireType)
        2 -> if (tag.wireType == 2) name = reader.readString(reader.readVarint().toInt()) else reader.skip(tag.wireType)
        3 -> if (tag.wireType == 0) code = reader.readVarint().toInt() else reader.skip(tag.wireType)
        4 -> if (tag.wireType == 2) codeName = reader.readString(reader.readVarint().toInt()) else reader.skip(tag.wireType)
        8 -> if (tag.wireType == 0) hasFault = reader.readVarint() != 0L else reader.skip(tag.wireType)
        9 -> if (tag.wireType == 0) {
          faultAddress = reader.readVarint()
        } else if (tag.wireType == 1) {
          faultAddress = reader.readFixed64()
        } else {
          reader.skip(tag.wireType)
        }
        else -> reader.skip(tag.wireType)
      }
    }
    return NativeSignal(
      number = number,
      name = sanitize(name),
      code = code,
      codeName = sanitize(codeName),
      faultAddress = if (hasFault || faultAddress != null) faultAddress ?: 0L else null,
    )
  }

  private fun parseThreadEntry(reader: ProtoReader): NativeThread? {
    var entryTid = 0
    var threadValueReader: ProtoReader? = null
    var directName = ""
    val directFrames = mutableListOf<BacktraceFrame>()

    while (reader.hasMore()) {
      val tag = reader.readTag() ?: break
      when (tag.fieldNumber) {
        1 -> {
          if (tag.wireType == 0) entryTid = reader.readVarint().toInt() else reader.skip(tag.wireType)
        }
        2 -> {
          if (tag.wireType == 2) {
            val len = reader.readVarint().toInt()
            threadValueReader = reader.subReader(len)
          } else {
            reader.skip(tag.wireType)
          }
        }
        4 -> {
          if (tag.wireType == 2) {
            val len = reader.readVarint().toInt()
            val frameReader = reader.subReader(len)
            val frame = parseBacktraceFrame(frameReader, directFrames.size)
            if (directFrames.size < MAX_FRAMES * 2) directFrames.add(frame)
          } else {
            reader.skip(tag.wireType)
          }
        }
        else -> reader.skip(tag.wireType)
      }
    }

    if (directFrames.isNotEmpty()) {
      if (threadValueReader != null) {
        directName = runCatching {
          String(threadValueReader.bytes, threadValueReader.offset, threadValueReader.limit - threadValueReader.offset, Charsets.UTF_8)
        }.getOrDefault("")
      }
      return NativeThread(entryTid, sanitize(directName), directFrames)
    }

    if (threadValueReader != null) {
      return parseThread(threadValueReader, entryTid)
    }
    if (entryTid != 0) {
      return NativeThread(entryTid, sanitize(directName), directFrames)
    }
    return null
  }

  private fun parseThread(reader: ProtoReader, defaultId: Int): NativeThread {
    var id = defaultId
    var name = ""
    val frames = mutableListOf<BacktraceFrame>()

    while (reader.hasMore()) {
      val tag = reader.readTag() ?: break
      when (tag.fieldNumber) {
        1 -> if (tag.wireType == 0) id = reader.readVarint().toInt() else reader.skip(tag.wireType)
        2 -> if (tag.wireType == 2) name = reader.readString(reader.readVarint().toInt()) else reader.skip(tag.wireType)
        4 -> {
          if (tag.wireType == 2) {
            val len = reader.readVarint().toInt()
            val frameReader = reader.subReader(len)
            val frame = parseBacktraceFrame(frameReader, frames.size)
            if (frames.size < MAX_FRAMES * 2) frames.add(frame)
          } else {
            reader.skip(tag.wireType)
          }
        }
        else -> reader.skip(tag.wireType)
      }
    }
    return NativeThread(id, sanitize(name), frames)
  }

  private fun parseBacktraceFrame(reader: ProtoReader, index: Int): BacktraceFrame {
    var relPc = 0L
    var pc = 0L
    var functionName = ""
    var functionOffset = 0L
    var rawFileName = ""
    var buildId = ""

    while (reader.hasMore()) {
      val tag = reader.readTag() ?: break
      when (tag.fieldNumber) {
        1 -> if (tag.wireType == 0) relPc = reader.readVarint() else reader.skip(tag.wireType)
        2 -> if (tag.wireType == 0) pc = reader.readVarint() else reader.skip(tag.wireType)
        4 -> if (tag.wireType == 2) functionName = reader.readString(reader.readVarint().toInt()) else reader.skip(tag.wireType)
        5 -> if (tag.wireType == 0) functionOffset = reader.readVarint() else reader.skip(tag.wireType)
        6 -> if (tag.wireType == 2) rawFileName = reader.readString(reader.readVarint().toInt()) else reader.skip(tag.wireType)
        8 -> if (tag.wireType == 2) buildId = reader.readString(reader.readVarint().toInt()) else reader.skip(tag.wireType)
        else -> reader.skip(tag.wireType)
      }
    }
    // Redact absolute paths to library basename
    val safeLibrary = sanitize(if (rawFileName.isNotBlank()) File(rawFileName).name else "")
    return BacktraceFrame(
      index = index,
      pc = pc,
      relPc = relPc,
      functionName = sanitize(functionName),
      functionOffset = functionOffset,
      libraryName = safeLibrary,
      buildId = sanitize(buildId),
    )
  }

  /** Minimal, bounds-checked binary Protobuf stream reader. */
  internal class ProtoReader(
    val bytes: ByteArray,
    var offset: Int = 0,
    val limit: Int = bytes.size,
  ) {
    data class Tag(val fieldNumber: Int, val wireType: Int)

    fun hasMore(): Boolean = offset < limit

    fun readVarint(): Long {
      var result = 0L
      var shift = 0
      while (shift < 64) {
        if (offset >= limit) throw EOFException("Truncated varint")
        val b = bytes[offset++].toInt()
        result = result or ((b and 0x7F).toLong() shl shift)
        if ((b and 0x80) == 0) return result
        shift += 7
      }
      throw IOException("Varint exceeds 64 bits")
    }

    fun readFixed64(): Long {
      if (offset + 8 > limit) throw EOFException("Truncated 64-bit int")
      var res = 0L
      for (i in 0 until 8) {
        res = res or ((bytes[offset++].toLong() and 0xFF) shl (i * 8))
      }
      return res
    }

    fun readTag(): Tag? {
      if (!hasMore()) return null
      val v = readVarint()
      val wireType = (v and 0x07).toInt()
      val fieldNumber = (v ushr 3).toInt()
      return Tag(fieldNumber, wireType)
    }

    fun readString(length: Int): String {
      if (length < 0 || offset + length > limit) throw EOFException("Truncated string of length $length")
      val str = String(bytes, offset, length, Charsets.UTF_8)
      offset += length
      return str
    }

    fun subReader(length: Int): ProtoReader {
      if (length < 0 || offset + length > limit) throw EOFException("Truncated sub-message of length $length")
      val sub = ProtoReader(bytes, offset, offset + length)
      offset += length
      return sub
    }

    fun skip(wireType: Int) {
      when (wireType) {
        0 -> readVarint()
        1 -> {
          if (offset + 8 > limit) throw EOFException("Truncated fixed64")
          offset += 8
        }
        2 -> {
          val len = readVarint().toInt()
          if (len < 0 || offset + len > limit) throw EOFException("Truncated length-delimited field")
          offset += len
        }
        5 -> {
          if (offset + 4 > limit) throw EOFException("Truncated fixed32")
          offset += 4
        }
        else -> throw IOException("Unsupported wire type: $wireType")
      }
    }
  }
}

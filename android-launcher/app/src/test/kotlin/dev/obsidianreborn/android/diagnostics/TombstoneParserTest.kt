package dev.obsidianreborn.android.diagnostics

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TombstoneParserTest {

  private fun encodeVarint(value: Long): ByteArray {
    val out = ByteArrayOutputStream()
    var v = value
    while ((v and 0x7FL.inv()) != 0L) {
      out.write(((v.toInt() and 0x7F) or 0x80))
      v = v ushr 7
    }
    out.write(v.toInt() and 0x7F)
    return out.toByteArray()
  }

  private fun encodeField(fieldNumber: Int, wireType: Int, data: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    val tag = (fieldNumber shl 3) or wireType
    out.write(encodeVarint(tag.toLong()))
    out.write(encodeVarint(data.size.toLong()))
    out.write(data)
    return out.toByteArray()
  }

  private fun encodeVarintField(fieldNumber: Int, value: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val tag = (fieldNumber shl 3) or 0
    out.write(encodeVarint(tag.toLong()))
    out.write(encodeVarint(value))
    return out.toByteArray()
  }

  private fun buildFrame(
    relPc: Long,
    pc: Long,
    functionName: String,
    functionOffset: Long,
    fileName: String,
    buildId: String,
  ): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(encodeVarintField(1, relPc))
    out.write(encodeVarintField(2, pc))
    out.write(encodeField(4, 2, functionName.toByteArray(Charsets.UTF_8)))
    out.write(encodeVarintField(5, functionOffset))
    out.write(encodeField(6, 2, fileName.toByteArray(Charsets.UTF_8)))
    out.write(encodeField(8, 2, buildId.toByteArray(Charsets.UTF_8)))
    return out.toByteArray()
  }

  private fun buildThread(id: Int, name: String, frames: List<ByteArray>): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(encodeVarintField(1, id.toLong()))
    out.write(encodeField(2, 2, name.toByteArray(Charsets.UTF_8)))
    for (frame in frames) {
      out.write(encodeField(4, 2, frame))
    }
    return out.toByteArray()
  }

  private fun buildSignal(
    number: Int,
    name: String,
    code: Int,
    codeName: String,
    faultAddress: Long,
  ): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(encodeVarintField(1, number.toLong()))
    out.write(encodeField(2, 2, name.toByteArray(Charsets.UTF_8)))
    out.write(encodeVarintField(3, code.toLong()))
    out.write(encodeField(4, 2, codeName.toByteArray(Charsets.UTF_8)))
    out.write(encodeVarintField(8, 1)) // has_fault_address
    out.write(encodeVarintField(9, faultAddress))
    return out.toByteArray()
  }

  @Test fun parseValidTombstoneWithSignalAndBacktrace() {
    val frame1 = buildFrame(
      relPc = 0x1234L,
      pc = 0x5678L,
      functionName = "wgpu_hal::vulkan::render_pass",
      functionOffset = 0x40L,
      fileName = "/apex/com.android.runtime/lib64/libvulkan_powervr.so",
      buildId = "abcdef0123456789",
    )
    val frame2 = buildFrame(
      relPc = 0x9abcL,
      pc = 0xdef0L,
      functionName = "obsidian_client::render::present",
      functionOffset = 0x88L,
      fileName = "/data/app/~~abc/dev.obsidianreborn.android.debug-123/lib/arm64/libobsidian_android.so",
      buildId = "1234567890abcdef",
    )
    val thread = buildThread(id = 1001, name = "GameThread", frames = listOf(frame1, frame2))
    val mapEntry = ByteArrayOutputStream().apply {
      write(encodeVarintField(1, 1001L))
      write(encodeField(2, 2, thread))
    }.toByteArray()

    val signal = buildSignal(
      number = 11,
      name = "SIGSEGV",
      code = 1,
      codeName = "SEGV_MAPERR",
      faultAddress = 0x0L,
    )

    val tombstone = ByteArrayOutputStream().apply {
      write(encodeVarintField(5, 999L)) // pid
      write(encodeVarintField(6, 1001L)) // tid (crashing thread)
      write(encodeField(10, 2, signal))
      write(encodeField(16, 2, mapEntry))
    }.toByteArray()

    val summary = TombstoneParser.parse(ByteArrayInputStream(tombstone))
    assertFalse(summary.truncated)
    assertFalse(summary.inputTruncatedByLimit)
    assertFalse(summary.framesCapped)
    assertNull(summary.note)

    // Signal verification
    assertNotNull(summary.signal)
    assertEquals(11, summary.signal?.number)
    assertEquals("SIGSEGV", summary.signal?.name)
    assertEquals(1, summary.signal?.code)
    assertEquals("SEGV_MAPERR", summary.signal?.codeName)
    assertEquals(0x0L, summary.signal?.faultAddress)

    // Thread verification
    assertNotNull(summary.crashingThread)
    assertEquals(1001, summary.crashingThread?.id)
    assertEquals("GameThread", summary.crashingThread?.name)
    assertEquals(2, summary.crashingThread?.frames?.size)

    // Frame 0 verification (basename sanitized)
    val f0 = summary.crashingThread!!.frames[0]
    assertEquals("libvulkan_powervr.so", f0.libraryName)
    assertFalse(f0.libraryName.contains("/apex"))
    assertEquals("abcdef0123456789", f0.buildId)
    assertEquals("wgpu_hal::vulkan::render_pass", f0.functionName)
    assertEquals(0x40L, f0.functionOffset)

    // Frame 1 verification (basename sanitized)
    val f1 = summary.crashingThread.frames[1]
    assertEquals("libobsidian_android.so", f1.libraryName)
    assertFalse(f1.libraryName.contains("/data/app"))
    assertEquals("1234567890abcdef", f1.buildId)

    // Text report formatting
    val reportText = summary.toReportString()
    assertTrue(reportText.contains("Señal: SIGSEGV (11), código: SEGV_MAPERR (1)"))
    assertTrue(reportText.contains("dirección de fallo: 0x0000000000000000"))
    assertTrue(reportText.contains("Hilo causante: \"GameThread\" (TID 1001)"))
    assertTrue(reportText.contains("#00 pc"))
    assertTrue(reportText.contains("libvulkan_powervr.so"))
    assertTrue(reportText.contains("#01 pc"))
    assertTrue(reportText.contains("libobsidian_android.so"))
  }

  @Test fun parseStreamUnderLimit() {
    val signal = buildSignal(11, "SIGSEGV", 1, "SEGV_MAPERR", 0x1000L)
    val tombstone = ByteArrayOutputStream().apply {
      write(encodeVarintField(6, 100L))
      write(encodeField(10, 2, signal))
    }.toByteArray()

    val summary = TombstoneParser.parse(ByteArrayInputStream(tombstone))
    assertFalse("Stream under 512 KiB must not be marked truncated by limit", summary.inputTruncatedByLimit)
    assertFalse(summary.truncated)
    assertNotNull(summary.signal)
  }

  @Test fun parseStreamExactlyAt512KiBLimit() {
    val targetSize = 512 * 1024
    val prefix = encodeVarintField(6, 123L) // 2 bytes
    val remaining = targetSize - prefix.size

    val fieldNumber = 99 // unknown field
    val tagBytes = encodeVarint(((fieldNumber shl 3) or 2).toLong())
    var payloadLen = remaining - tagBytes.size - 3
    var lengthBytes = encodeVarint(payloadLen.toLong())
    while (tagBytes.size + lengthBytes.size + payloadLen != remaining) {
      payloadLen = remaining - tagBytes.size - lengthBytes.size
      lengthBytes = encodeVarint(payloadLen.toLong())
    }

    val exactBuffer = ByteArrayOutputStream().apply {
      write(prefix)
      write(tagBytes)
      write(lengthBytes)
      write(ByteArray(payloadLen))
    }.toByteArray()

    assertEquals("Exact buffer size must be 512 KiB", targetSize, exactBuffer.size)

    val summary = TombstoneParser.parse(ByteArrayInputStream(exactBuffer))
    assertFalse("Stream exactly at 512 KiB must not be marked truncated by limit", summary.inputTruncatedByLimit)
    assertFalse(summary.truncated)
  }

  @Test fun parseStreamOver512KiBLimitFlaggedAsTruncated() {
    val targetSize = 512 * 1024 + 16 // 16 bytes over limit
    val buffer = ByteArray(targetSize) { 0 }
    val tag = encodeVarintField(6, 456L)
    System.arraycopy(tag, 0, buffer, 0, tag.size)

    val summary = TombstoneParser.parse(ByteArrayInputStream(buffer))
    assertTrue("Stream over 512 KiB must be flagged as inputTruncatedByLimit", summary.inputTruncatedByLimit)
    assertTrue("Stream over 512 KiB must be flagged as truncated", summary.truncated)
    val text = summary.toReportString()
    assertTrue("Report string must warn about stream exceeding 512 KiB", text.contains("Stream de traza excede el límite de 512 KiB"))
    val json = summary.toJson()
    assertTrue("JSON must include input_truncated_by_limit", json.getBoolean("input_truncated_by_limit"))
    assertTrue("JSON must include truncated", json.getBoolean("truncated"))
  }

  @Test fun frameLimitCappedAt64FramesInTextAndJson() {
    val frames = (0 until 80).map { i ->
      buildFrame(
        relPc = (i * 0x10).toLong(),
        pc = (i * 0x10).toLong(),
        functionName = "func_$i",
        functionOffset = i.toLong(),
        fileName = "libobsidian_android.so",
        buildId = "build$i",
      )
    }
    val thread = buildThread(id = 50, name = "CappedThread", frames = frames)
    val mapEntry = ByteArrayOutputStream().apply {
      write(encodeVarintField(1, 50L))
      write(encodeField(2, 2, thread))
    }.toByteArray()
    val tombstone = ByteArrayOutputStream().apply {
      write(encodeVarintField(6, 50L))
      write(encodeField(16, 2, mapEntry))
    }.toByteArray()

    val summary = TombstoneParser.parse(ByteArrayInputStream(tombstone))
    assertTrue("framesCapped must be true", summary.framesCapped)

    // Text check: must cap at 64 frames and explicitly mark the limit
    val text = summary.toReportString()
    assertTrue("Text must report 64 frames limit", text.contains("Pila limitada a 64 frames por seguridad; 80 frames en total"))
    assertTrue(text.contains("#63 pc"))
    assertFalse(text.contains("#64 pc"))

    // JSON check: frames array must be capped at 64 items, with explicit capped flags
    val json = summary.toJson()
    assertTrue("Summary JSON must mark frames_capped", json.getBoolean("frames_capped"))
    val threadJson = json.getJSONObject("crashing_thread")
    val framesJson = threadJson.getJSONArray("frames")
    assertEquals("JSON frames array must be capped at 64 items", 64, framesJson.length())
    assertTrue("Crashing thread JSON must mark frames_capped", threadJson.getBoolean("frames_capped"))
    assertEquals(80, threadJson.getInt("total_frames_count"))
  }

  @Test fun sanitizesControlCharactersAndNewlines() {
    val maliciousThreadName = "Thread\r\nEvil\u0000Name\t"
    val maliciousFuncName = "func\r\nInjection\u001b[31m()"
    val maliciousLibName = "/path/lib\r\nevil.so"
    val maliciousBuildId = "build\u0007\rid\n123"

    val frame = buildFrame(
      relPc = 0x1000L,
      pc = 0x2000L,
      functionName = maliciousFuncName,
      functionOffset = 0x10L,
      fileName = maliciousLibName,
      buildId = maliciousBuildId,
    )
    val thread = buildThread(id = 77, name = maliciousThreadName, frames = listOf(frame))
    val mapEntry = ByteArrayOutputStream().apply {
      write(encodeVarintField(1, 77L))
      write(encodeField(2, 2, thread))
    }.toByteArray()
    val signal = buildSignal(11, "SIGSEGV\r\n", 1, "SEGV_MAPERR\u0000", 0x123L)
    val tombstone = ByteArrayOutputStream().apply {
      write(encodeVarintField(6, 77L))
      write(encodeField(10, 2, signal))
      write(encodeField(16, 2, mapEntry))
    }.toByteArray()

    val summary = TombstoneParser.parse(ByteArrayInputStream(tombstone))
    assertNotNull(summary.crashingThread)
    val ct = summary.crashingThread!!
    assertFalse("Thread name must not contain newlines or control chars", ct.name.any { it == '\n' || it == '\r' || it.code in 0..31 || it.code == 127 })

    val parsedFrame = ct.frames[0]
    assertFalse("Function name must not contain newlines or control chars", parsedFrame.functionName.any { it == '\n' || it == '\r' || it.code in 0..31 || it.code == 127 })
    assertFalse("Library name must not contain newlines or control chars", parsedFrame.libraryName.any { it == '\n' || it == '\r' || it.code in 0..31 || it.code == 127 })
    assertFalse("Build ID must not contain newlines or control chars", parsedFrame.buildId.any { it == '\n' || it == '\r' || it.code in 0..31 || it.code == 127 })

    assertNotNull(summary.signal)
    assertFalse("Signal name must not contain newlines or control chars", summary.signal!!.name.any { it == '\n' || it == '\r' || it.code in 0..31 || it.code == 127 })
    assertFalse("Signal code name must not contain newlines or control chars", summary.signal!!.codeName.any { it == '\n' || it == '\r' || it.code in 0..31 || it.code == 127 })

    val unavail = TombstoneParser.NativeTraceSummary.unavailable("Nota\r\nCon\u0000Saltos")
    assertFalse("Unavailable note must be sanitized", unavail.note.orEmpty().any { it == '\n' || it == '\r' || it.code in 0..31 || it.code == 127 })
  }

  @Test fun reportSizeCappedAt64KiBInTextAndJson() {
    val hugeFunc = "a".repeat(1000)
    val frames = (0 until 64).map { i ->
      buildFrame(
        relPc = (i * 0x10).toLong(),
        pc = (i * 0x10).toLong(),
        functionName = "$hugeFunc$i",
        functionOffset = i.toLong(),
        fileName = "libverylongnametoexceedlimits.so",
        buildId = "verylongbuildidstring".repeat(10),
      )
    }
    val thread = buildThread(id = 1, name = "LongThread", frames = frames)
    val mapEntry = ByteArrayOutputStream().apply {
      write(encodeVarintField(1, 1L))
      write(encodeField(2, 2, thread))
    }.toByteArray()
    val tombstone = ByteArrayOutputStream().apply {
      write(encodeVarintField(6, 1L))
      write(encodeField(16, 2, mapEntry))
    }.toByteArray()

    val summary = TombstoneParser.parse(ByteArrayInputStream(tombstone))
    val text = summary.toReportString()
    assertTrue("Summary report text length must be <= 64 KiB", text.length <= 64 * 1024)

    val safeJson = summary.toSafeJsonString(maxChars = 64 * 1024)
    assertTrue("Safe JSON length must be <= 64 KiB", safeJson.length <= 64 * 1024)
  }

  @Test fun parseHandlesUnknownFieldsAndWireTypesSafely() {
    val signal = buildSignal(11, "SIGSEGV", 1, "SEGV_MAPERR", 0x42L)
    val tombstone = ByteArrayOutputStream().apply {
      write(encodeVarintField(99, 12345L)) // unknown varint
      write(encodeField(100, 2, "random unknown text or submessage".toByteArray())) // unknown bytes
      write(encodeVarintField(6, 42L)) // crashing tid
      write(encodeField(10, 2, signal))
      write(encodeVarintField(101, 0x9999L)) // another unknown
    }.toByteArray()

    val summary = TombstoneParser.parse(ByteArrayInputStream(tombstone))
    assertFalse(summary.truncated)
    assertNotNull(summary.signal)
    assertEquals(11, summary.signal?.number)
  }

  @Test fun parseTruncatedInputReturnsPartialSafelyWithoutCrashing() {
    val signal = buildSignal(11, "SIGSEGV", 1, "SEGV_MAPERR", 0x1000L)
    val tombstone = ByteArrayOutputStream().apply {
      write(encodeField(10, 2, signal))
      write(encodeVarintField(6, 123L))
    }.toByteArray()

    // Truncate the byte array in the middle
    val truncatedBytes = tombstone.copyOf(tombstone.size - 4)
    val summary = TombstoneParser.parse(ByteArrayInputStream(truncatedBytes))
    assertTrue("Truncated stream must be flagged as truncated", summary.truncated)
    assertNotNull(summary.note)
  }

  @Test fun emptyOrNullStreamReturnsUnavailable() {
    val summary = TombstoneParser.parse(ByteArrayInputStream(ByteArray(0)))
    assertNull(summary.signal)
    assertNull(summary.crashingThread)
    assertTrue(summary.note.orEmpty().contains("vacío"))

    val unavail = TombstoneParser.NativeTraceSummary.unavailable("Motivo de prueba")
    assertEquals("Motivo de prueba", unavail.note)
    assertNull(unavail.signal)
  }

  @Test fun blockingStreamTimesOutAndReturnsUnavailable() {
    val blockingStream = object : InputStream() {
      override fun read(): Int {
        Thread.sleep(5000)
        return -1
      }
      override fun read(b: ByteArray, off: Int, len: Int): Int {
        Thread.sleep(5000)
        return -1
      }
    }
    val summary = TombstoneParser.parse(blockingStream)
    assertNull(summary.signal)
    assertTrue("Must report timeout: ${summary.note}", summary.note.orEmpty().contains("agotado"))
  }
}

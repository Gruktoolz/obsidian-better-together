package dev.obsidianreborn.android.servers

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

/** What a server answers to Minecraft's Server List Ping (the multiplayer screen's request). */
data class ServerStatus(
  /** The protocol the server answered with; equal to the one asked for when it accepts that client. */
  val protocol: Int,
  val versionName: String,
  val online: Int,
  val max: Int,
  val motd: String,
  /** `data:image/png;base64,...` (64x64), as servers.dat stores it without the prefix. */
  val favicon: String?,
  val latencyMs: Long,
)

object ServerPing {
  /** 26.3 (Obsidian's Rust engine) and 1.8.x (the Java engine). */
  const val PROTOCOL_26_3 = 777
  const val PROTOCOL_1_8 = 47

  /** One status request as a client of `protocol`; null when the server does not answer. */
  fun ping(address: String, protocol: Int, timeoutMs: Int = 4000): ServerStatus? = runCatching {
    val (host, port) = split(address)
    Socket().use { socket ->
      val started = System.nanoTime()
      socket.connect(InetSocketAddress(host, port), timeoutMs)
      socket.soTimeout = timeoutMs
      val out = socket.getOutputStream()
      val handshake = ByteArrayOutputStream().apply {
        varInt(0x00); varInt(protocol); string(host); write(port shr 8 and 0xff); write(port and 0xff); varInt(1)
      }.toByteArray()
      out.write(packet(handshake))
      out.write(packet(byteArrayOf(0x00)))
      out.flush()
      val input = DataInputStream(socket.getInputStream())
      val length = input.varInt()
      require(length in 1..2_097_152)
      val body = ByteArray(length).also { input.readFully(it) }
      val payload = DataInputStream(body.inputStream())
      require(payload.varInt() == 0x00)
      val json = JSONObject(String(ByteArray(payload.varInt()).also { payload.readFully(it) }, Charsets.UTF_8))
      val latency = (System.nanoTime() - started) / 1_000_000
      val version = json.optJSONObject("version")
      val players = json.optJSONObject("players")
      ServerStatus(
        protocol = version?.optInt("protocol", -1) ?: -1,
        versionName = version?.optString("name").orEmpty(),
        online = players?.optInt("online") ?: 0,
        max = players?.optInt("max") ?: 0,
        motd = plainText(json.opt("description")).replace(Regex("§."), "").trim(),
        favicon = json.optString("favicon").takeIf { it.startsWith("data:image/png;base64,") },
        latencyMs = latency,
      )
    }
  }.getOrNull()

  /** "host" or "host:port" (default 25565). */
  fun split(address: String): Pair<String, Int> {
    val trimmed = address.trim()
    val colon = trimmed.lastIndexOf(':')
    if (colon > 0 && trimmed.indexOf(':') == colon) {
      trimmed.substring(colon + 1).toIntOrNull()?.let { return trimmed.substring(0, colon) to it }
    }
    return trimmed to 25565
  }

  private fun plainText(component: Any?): String = when (component) {
    is String -> component
    is JSONObject -> buildString {
      append(component.optString("text"))
      component.optJSONArray("extra")?.let { extra -> for (i in 0 until extra.length()) append(plainText(extra.get(i))) }
    }
    else -> ""
  }

  private fun packet(body: ByteArray) = ByteArrayOutputStream().apply { varInt(body.size); write(body) }.toByteArray()

  private fun ByteArrayOutputStream.varInt(value: Int) {
    var v = value
    while (true) {
      if (v and 0x7f.inv() == 0) { write(v); return }
      write(v and 0x7f or 0x80)
      v = v ushr 7
    }
  }

  private fun ByteArrayOutputStream.string(s: String) {
    val bytes = s.toByteArray(Charsets.UTF_8)
    varInt(bytes.size); write(bytes)
  }

  private fun InputStream.varInt(): Int {
    var result = 0
    for (shift in 0 until 35 step 7) {
      val b = read()
      require(b >= 0)
      result = result or ((b and 0x7f) shl shift)
      if (b and 0x80 == 0) return result
    }
    error("VarInt too long")
  }
}

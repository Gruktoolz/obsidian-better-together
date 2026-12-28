package dev.obsidianreborn.android.servers

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * The game's own server list (`servers.dat`, uncompressed NBT, as vanilla writes it):
 * the multiplayer screen shows what is added here. Every tag of an existing entry is
 * kept as it was; only whole entries are added or removed.
 */
class ServerList(private val file: File) {
  data class Entry(val name: String, val ip: String, val icon: String? = null)

  /** Tags in file order: name -> value (String, Byte, List, Map, ...). */
  private val servers: MutableList<MutableMap<String, Any>> = read()

  val entries: List<Entry>
    get() = servers.map { Entry(it["name"] as? String ?: "", it["ip"] as? String ?: "", it["icon"] as? String) }

  fun contains(ip: String) = servers.any { (it["ip"] as? String).equals(ip, ignoreCase = true) }

  /** `icon`: the favicon's base64 PNG (without the data URL prefix), as vanilla keeps it. */
  fun add(name: String, ip: String, icon: String?) {
    if (contains(ip)) return
    servers += linkedMapOf<String, Any>("name" to name, "ip" to ip).apply { if (icon != null) put("icon", icon) }
    write()
  }

  fun update(oldIp: String, newName: String, newIp: String, icon: String? = null) {
    val idx = servers.indexOfFirst { (it["ip"] as? String).equals(oldIp, ignoreCase = true) }
    if (idx < 0) {
      add(newName, newIp, icon)
      return
    }
    val entry = servers[idx]
    entry["name"] = newName
    entry["ip"] = newIp
    if (!icon.isNullOrBlank()) entry["icon"] = icon
    val it = servers.listIterator()
    while (it.hasNext()) {
      val item = it.next()
      if (item !== entry && (item["ip"] as? String).equals(newIp, ignoreCase = true)) {
        it.remove()
      }
    }
    write()
  }

  fun move(ip: String, delta: Int) {
    if (servers.size < 2 || delta == 0) return
    val idx = servers.indexOfFirst { (it["ip"] as? String).equals(ip, ignoreCase = true) }
    if (idx < 0) return
    val target = (idx + delta).coerceIn(0, servers.lastIndex)
    if (target == idx) return
    val item = servers.removeAt(idx)
    servers.add(target, item)
    write()
  }

  fun updateIconIfMissing(ip: String, icon: String?) {
    if (icon.isNullOrBlank()) return
    val entry = servers.firstOrNull { (it["ip"] as? String).equals(ip, ignoreCase = true) } ?: return
    if ((entry["icon"] as? String).isNullOrBlank()) {
      entry["icon"] = icon
      write()
    }
  }

  fun remove(ip: String) {
    if (servers.removeAll { (it["ip"] as? String).equals(ip, ignoreCase = true) }) write()
  }

  @Suppress("UNCHECKED_CAST")
  private fun read(): MutableList<MutableMap<String, Any>> = runCatching {
    if (!file.isFile) return mutableListOf()
    val input = DataInputStream(file.inputStream().buffered())
    input.use {
      require(it.readByte().toInt() == TAG_COMPOUND)
      it.readUTF()
      val root = readCompound(it)
      ((root["servers"] as? NbtList)?.items as? List<MutableMap<String, Any>>)?.toMutableList() ?: mutableListOf()
    }
  }.getOrDefault(mutableListOf())

  private fun write() {
    file.parentFile?.mkdirs()
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use { out ->
      out.writeByte(TAG_COMPOUND); out.writeUTF("")
      writeCompound(out, linkedMapOf("servers" to NbtList(TAG_COMPOUND, servers)))
    }
    val part = File(file.path + ".tmp")
    part.writeBytes(bytes.toByteArray())
    check(part.renameTo(file)) { "No se pudo guardar servers.dat" }
  }

  private class NbtList(val type: Int, val items: List<Any>)
  private class Typed(val type: Int, val value: Any)

  private fun readCompound(input: DataInputStream): MutableMap<String, Any> {
    val map = linkedMapOf<String, Any>()
    while (true) {
      val type = input.readByte().toInt()
      if (type == TAG_END) return map
      val name = input.readUTF()
      map[name] = readPayload(input, type)
    }
  }

  private fun readPayload(input: DataInputStream, type: Int): Any = when (type) {
    1 -> input.readByte()
    2 -> input.readShort()
    3 -> input.readInt()
    4 -> input.readLong()
    5 -> input.readFloat()
    6 -> input.readDouble()
    7 -> ByteArray(input.readInt()).also { input.readFully(it) }
    8 -> input.readUTF()
    9 -> { val t = input.readByte().toInt(); val n = input.readInt(); NbtList(t, List(n) { readPayload(input, t) }) }
    10 -> readCompound(input)
    11 -> Typed(11, IntArray(input.readInt()) { input.readInt() })
    12 -> Typed(12, LongArray(input.readInt()) { input.readLong() })
    else -> error("NBT tag $type")
  }

  private fun typeOf(value: Any): Int = when (value) {
    is Byte -> 1; is Short -> 2; is Int -> 3; is Long -> 4; is Float -> 5; is Double -> 6
    is ByteArray -> 7; is String -> 8; is NbtList -> 9; is Map<*, *> -> 10; is Typed -> value.type
    else -> error("NBT value ${value::class}")
  }

  @Suppress("UNCHECKED_CAST")
  private fun writeCompound(out: DataOutputStream, map: Map<String, Any>) {
    for ((name, value) in map) {
      out.writeByte(typeOf(value)); out.writeUTF(name); writePayload(out, value)
    }
    out.writeByte(TAG_END)
  }

  @Suppress("UNCHECKED_CAST")
  private fun writePayload(out: DataOutputStream, value: Any) {
    when (value) {
      is Byte -> out.writeByte(value.toInt())
      is Short -> out.writeShort(value.toInt())
      is Int -> out.writeInt(value)
      is Long -> out.writeLong(value)
      is Float -> out.writeFloat(value)
      is Double -> out.writeDouble(value)
      is ByteArray -> { out.writeInt(value.size); out.write(value) }
      is String -> out.writeUTF(value)
      is NbtList -> { out.writeByte(if (value.items.isEmpty()) TAG_END else value.type); out.writeInt(value.items.size); value.items.forEach { writePayload(out, it) } }
      is Map<*, *> -> writeCompound(out, value as Map<String, Any>)
      is Typed -> when (val v = value.value) {
        is IntArray -> { out.writeInt(v.size); v.forEach(out::writeInt) }
        is LongArray -> { out.writeInt(v.size); v.forEach(out::writeLong) }
      }
    }
  }

  private companion object {
    const val TAG_END = 0
    const val TAG_COMPOUND = 10
  }
}

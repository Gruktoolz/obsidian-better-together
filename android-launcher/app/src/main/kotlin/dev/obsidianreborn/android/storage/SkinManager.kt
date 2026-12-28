package dev.obsidianreborn.android.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import dev.obsidianreborn.android.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Validates, stores, and renders 2D visual previews for local Minecraft player skins.
 *
 * Rules:
 * - Only Minecraft standard PNG skins: exactly 64x64 (modern) or 64x32 (legacy).
 * - Maximum file size: 256 KiB.
 * - Stored in app-private filesDir/skins/ isolated by profile.
 * - Preserves previous skin if import fails.
 * - Fast, lightweight 2D avatar and body previews without loading 3D engines or worlds.
 */
object SkinManager {
  const val MAX_SKIN_FILE_SIZE = 256 * 1024L // 256 KiB
  const val STANDARD_WIDTH = 64
  const val MODERN_HEIGHT = 64
  const val LEGACY_HEIGHT = 32
  const val MAX_SLOTS = 5

  private val PNG_MAGIC = byteArrayOf(
    0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
    0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte()
  )

  data class SkinInfo(
    val width: Int,
    val height: Int,
    val isLegacy: Boolean,
    val fileSize: Long,
    val isSlim: Boolean = false,
  )

  sealed class ValidationResult {
    data class Valid(val info: SkinInfo) : ValidationResult()
    data class Invalid(val reasonResId: Int, val formatArgs: Array<Any> = emptyArray()) : ValidationResult()
  }

  class SkinValidationException(val reasonResId: Int, val formatArgs: Array<Any> = emptyArray()) :
    IllegalArgumentException("Skin validation failed: $reasonResId")

  fun getSkinsDir(context: Context): File =
    File(context.filesDir, "skins").apply { if (!exists()) mkdirs() }

  fun sanitizeProfileName(name: String): String =
    name.trim().lowercase().replace(Regex("[^a-z0-9_]"), "_")

  fun getActiveSlot(context: Context, profileName: String): Int {
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    return prefs.getInt("skin_active_slot_${sanitizeProfileName(profileName)}", 0).coerceIn(0, MAX_SLOTS - 1)
  }

  fun setActiveSlot(context: Context, profileName: String, slot: Int) {
    val safeSlot = slot.coerceIn(0, MAX_SLOTS - 1)
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    prefs.edit().putInt("skin_active_slot_${sanitizeProfileName(profileName)}", safeSlot).apply()

    val activeFile = getSlotSkinFile(context, profileName, safeSlot)
    val mainFile = File(getSkinsDir(context), "${sanitizeProfileName(profileName)}.png")
    if (activeFile.exists() && activeFile.length() > 0) {
      runCatching { activeFile.copyTo(mainFile, overwrite = true) }
    } else {
      if (mainFile.exists()) mainFile.delete()
    }
  }

  fun getSlotSkinFile(context: Context, profileName: String, slot: Int): File {
    val dir = getSkinsDir(context)
    val base = sanitizeProfileName(profileName)
    val slotFile = File(dir, "${base}_slot_${slot}.png")
    if (slot == 0 && !slotFile.exists()) {
      val legacyFile = File(dir, "${base}.png")
      if (legacyFile.exists() && legacyFile.length() > 0) {
        runCatching { legacyFile.copyTo(slotFile, overwrite = true) }
      }
    }
    return slotFile
  }

  fun hasCustomSkin(context: Context, profileName: String): Boolean {
    return hasCustomSkinInSlot(context, profileName, getActiveSlot(context, profileName))
  }

  fun hasCustomSkinInSlot(context: Context, profileName: String, slot: Int): Boolean {
    val file = getSlotSkinFile(context, profileName, slot)
    return file.isFile && file.length() > 0
  }

  fun getSkinFile(context: Context, profileName: String): File {
    val slot = getActiveSlot(context, profileName)
    val slotFile = getSlotSkinFile(context, profileName, slot)
    if (slotFile.exists() && slotFile.length() > 0) return slotFile
    return File(getSkinsDir(context), "${sanitizeProfileName(profileName)}.png")
  }

  fun getSkinInfo(context: Context, profileName: String): SkinInfo? {
    val file = getSkinFile(context, profileName)
    if (!file.isFile || file.length() == 0L) return null
    return when (val res = validateSkinBytes(file.readBytes())) {
      is ValidationResult.Valid -> res.info
      is ValidationResult.Invalid -> null
    }
  }

  fun getSlotSkinInfo(context: Context, profileName: String, slot: Int): SkinInfo? {
    val file = getSlotSkinFile(context, profileName, slot)
    if (!file.isFile || file.length() == 0L) return null
    return when (val res = validateSkinBytes(file.readBytes())) {
      is ValidationResult.Valid -> res.info
      is ValidationResult.Invalid -> null
    }
  }

  fun deleteSkin(context: Context, profileName: String, slot: Int? = null): Boolean {
    val targetSlot = (slot ?: getActiveSlot(context, profileName)).coerceIn(0, MAX_SLOTS - 1)
    val slotFile = getSlotSkinFile(context, profileName, targetSlot)
    val deleted = if (slotFile.exists()) slotFile.delete() else false
    if (targetSlot == getActiveSlot(context, profileName)) {
      val mainFile = File(getSkinsDir(context), "${sanitizeProfileName(profileName)}.png")
      if (mainFile.exists()) mainFile.delete()
    }
    return deleted
  }

  /**
   * Moves every skin file and skin setting of [oldName] to [newName] (after renaming an offline
   * name). Files of [newName] that already exist are replaced. Nothing to move is not an error.
   */
  fun renameProfile(context: Context, oldName: String, newName: String) {
    val oldBase = sanitizeProfileName(oldName)
    val newBase = sanitizeProfileName(newName)
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    val edit = prefs.edit()
    if (oldBase != newBase) {
      val dir = getSkinsDir(context)
      val suffixes = listOf("") + (0 until MAX_SLOTS).map { "_slot_$it" }
      for (suffix in suffixes) {
        val from = File(dir, "$oldBase$suffix.png")
        if (from.isFile) runCatching { moveReplacing(from, File(dir, "$newBase$suffix.png")) }
      }
      val slotKey = "skin_active_slot_"
      if (prefs.contains(slotKey + oldBase)) {
        edit.putInt(slotKey + newBase, prefs.getInt(slotKey + oldBase, 0)).remove(slotKey + oldBase)
      }
      for (slot in 0 until MAX_SLOTS) {
        val key = "skin_model_${oldBase}_slot_$slot"
        prefs.getString(key, null)?.let { edit.putString("skin_model_${newBase}_slot_$slot", it).remove(key) }
      }
    }
    if (oldName != newName) {
      prefs.getString("skin_model_$oldName", null)?.let {
        edit.putString("skin_model_$newName", it).remove("skin_model_$oldName")
      }
    }
    edit.apply()
  }

  fun validateSkinBytes(bytes: ByteArray): ValidationResult {
    if (bytes.isEmpty()) {
      return ValidationResult.Invalid(R.string.skin_error_empty)
    }
    if (bytes.size > MAX_SKIN_FILE_SIZE) {
      return ValidationResult.Invalid(R.string.skin_error_too_large)
    }
    if (bytes.size < PNG_MAGIC.size || !bytes.take(PNG_MAGIC.size).toByteArray().contentEquals(PNG_MAGIC)) {
      return ValidationResult.Invalid(R.string.skin_error_not_png)
    }

    val boundsOptions = BitmapFactory.Options().apply {
      inJustDecodeBounds = true
    }
    val boundsSuccess = runCatching {
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)
    }.isSuccess

    if (!boundsSuccess) {
      return ValidationResult.Invalid(R.string.skin_error_corrupt)
    }

    val width = boundsOptions.outWidth
    val height = boundsOptions.outHeight
    val mimeType = boundsOptions.outMimeType

    if (mimeType != null && mimeType != "image/png") {
      return ValidationResult.Invalid(R.string.skin_error_not_png)
    }

    if (width != STANDARD_WIDTH || (height != MODERN_HEIGHT && height != LEGACY_HEIGHT)) {
      return ValidationResult.Invalid(
        R.string.skin_error_invalid_dimensions,
        arrayOf(width, height)
      )
    }

    val fullBitmap = runCatching {
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()

    if (fullBitmap == null) {
      return ValidationResult.Invalid(R.string.skin_error_corrupt)
    }
    val isLegacy = height == LEGACY_HEIGHT
    val isSlim = if (isLegacy) {
      false
    } else {
      // In Minecraft 64x64 skins, slim (Alex) arm is 3px wide, leaving column 55 transparent (alpha 0).
      // Classic (Steve) arm is 4px wide and opaque at column 55.
      Color.alpha(fullBitmap.getPixel(55, 20)) == 0
    }
    fullBitmap.recycle()

    return ValidationResult.Valid(SkinInfo(width, height, isLegacy, bytes.size.toLong(), isSlim))
  }

  /**
   * Imports a skin from a content Uri for the given profile and slot.
   * If import fails, the existing skin is preserved.
   */
  fun importSkin(context: Context, profileName: String, uri: Uri, targetSlot: Int? = null): Result<File> {
    return runCatching {
      val slot = (targetSlot ?: getActiveSlot(context, profileName)).coerceIn(0, MAX_SLOTS - 1)
      val bytes = context.contentResolver.openInputStream(uri)?.use(::readSkinBytes)
        ?: throw SkinValidationException(R.string.skin_error_read_failed)

      when (val validation = validateSkinBytes(bytes)) {
        is ValidationResult.Invalid -> throw SkinValidationException(validation.reasonResId, validation.formatArgs)
        is ValidationResult.Valid -> {
          val targetFile = getSlotSkinFile(context, profileName, slot)
          commitSkinBytes(targetFile, bytes)
          val mainFile = File(getSkinsDir(context), "${sanitizeProfileName(profileName)}.png")
          runCatching { targetFile.copyTo(mainFile, overwrite = true) }
          setPreferredModel(context, profileName, validation.info.isSlim, slot)
          setActiveSlot(context, profileName, slot)
          targetFile
        }
      }
    }
  }

  /** Stops reading before an untrusted URI can allocate an arbitrary byte array. */
  private fun readSkinBytes(input: InputStream): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
      val count = input.read(buffer)
      if (count < 0) break
      total += count
      if (total > MAX_SKIN_FILE_SIZE) {
        throw SkinValidationException(R.string.skin_error_too_large)
      }
      output.write(buffer, 0, count)
    }
    return output.toByteArray()
  }

  /** Replaces a validated skin without deleting the previous file until the new one is durable. */
  private fun commitSkinBytes(target: File, bytes: ByteArray) {
    val directory = target.parentFile ?: error("La carpeta de skins no está disponible.")
    require(directory.isDirectory || directory.mkdirs()) { "No se pudo preparar la carpeta de skins." }
    val temp = File(directory, ".${target.name}.${UUID.randomUUID()}.tmp")
    val backup = File(directory, ".${target.name}.${UUID.randomUUID()}.bak")
    var movedOld = false
    var preserveBackup = false
    try {
      FileOutputStream(temp).use { output ->
        output.write(bytes)
        output.fd.sync()
      }
      if (target.exists()) {
        moveReplacing(target, backup)
        movedOld = true
      }
      moveReplacing(temp, target)
      backup.delete()
    } catch (error: Exception) {
      if (target.exists()) target.delete()
      if (movedOld && backup.exists()) {
        try {
          moveReplacing(backup, target)
        } catch (restoreError: Exception) {
          preserveBackup = true
          error.addSuppressed(restoreError)
        }
      }
      throw error
    } finally {
      temp.delete()
      if (!preserveBackup) backup.delete()
    }
  }

  private fun moveReplacing(source: File, destination: File) {
    try {
      Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
      Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
  }

  fun loadSlotSkinBitmap(context: Context, profileName: String, slot: Int): Bitmap? {
    val file = getSlotSkinFile(context, profileName, slot)
    if (!file.isFile || file.length() == 0L) return null
    return runCatching {
      BitmapFactory.decodeFile(file.absolutePath)
    }.getOrNull()
  }

  fun loadSkinBitmap(context: Context, profileName: String): Bitmap? {
    val slot = getActiveSlot(context, profileName)
    val slotBmp = loadSlotSkinBitmap(context, profileName, slot)
    if (slotBmp != null) return slotBmp
    val file = getSkinFile(context, profileName)
    if (!file.isFile || file.length() == 0L) return null
    return runCatching {
      BitmapFactory.decodeFile(file.absolutePath)
    }.getOrNull()
  }

  /**
   * Generates a clean procedural classic flat voxel character skin (Steve / Obsidian palette)
   * so every player has an immediate, recognizable full Minecraft body in the lobby.
   */
  fun getDefaultSkinBitmap(): Bitmap {
    val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint().apply { isAntiAlias = false }

    val skinColor = Color.rgb(210, 157, 125)
    val hairColor = Color.rgb(42, 30, 20)
    val shirtColor = Color.rgb(0, 175, 175)
    val pantsColor = Color.rgb(43, 59, 139)
    val shoesColor = Color.rgb(75, 75, 75)

    // 1. Cabeza (todas las 6 caras: top, bottom, front, back, right, left)
    // Top & Bottom
    paint.color = hairColor
    canvas.drawRect(8f, 0f, 16f, 8f, paint) // top of head
    paint.color = skinColor
    canvas.drawRect(16f, 0f, 24f, 8f, paint) // neck / bottom of head
    // Sides
    canvas.drawRect(0f, 8f, 8f, 16f, paint) // right side
    canvas.drawRect(16f, 8f, 24f, 16f, paint) // left side
    canvas.drawRect(24f, 8f, 32f, 16f, paint) // back of head
    // Hair on sides
    paint.color = hairColor
    canvas.drawRect(0f, 8f, 8f, 10f, paint)
    canvas.drawRect(16f, 8f, 24f, 10f, paint)
    canvas.drawRect(24f, 8f, 32f, 12f, paint)

    // Cara frontal
    paint.color = skinColor
    canvas.drawRect(8f, 8f, 16f, 16f, paint)
    paint.color = hairColor
    canvas.drawRect(8f, 8f, 16f, 10f, paint)
    // Eyes: white & blue
    paint.color = Color.WHITE
    canvas.drawRect(9f, 13f, 11f, 14f, paint)
    canvas.drawRect(13f, 13f, 15f, 14f, paint)
    paint.color = Color.rgb(58, 58, 158)
    canvas.drawRect(10f, 13f, 11f, 14f, paint)
    canvas.drawRect(14f, 13f, 15f, 14f, paint)
    // Nose/mouth accent
    paint.color = Color.rgb(175, 125, 95)
    canvas.drawRect(10f, 14f, 14f, 15f, paint)

    // 2. Torso (todas las 6 caras con camiseta Cyan)
    paint.color = shirtColor
    canvas.drawRect(16f, 16f, 40f, 32f, paint)

    // 3. Brazo derecho (hombro, frente, laterales, espalda)
    canvas.drawRect(40f, 16f, 56f, 24f, paint) // top and upper sleeve
    paint.color = skinColor
    canvas.drawRect(40f, 24f, 56f, 32f, paint) // tan arm & hand

    // 4. Brazo izquierdo (hombro, frente, laterales, espalda)
    paint.color = shirtColor
    canvas.drawRect(32f, 48f, 48f, 56f, paint) // top and sleeve
    paint.color = skinColor
    canvas.drawRect(32f, 56f, 48f, 64f, paint) // tan arm & hand

    // 5. Pierna derecha (frente, laterales, espalda, suela)
    paint.color = pantsColor
    canvas.drawRect(0f, 16f, 16f, 30f, paint)
    paint.color = shoesColor
    canvas.drawRect(0f, 30f, 16f, 32f, paint)

    // 6. Pierna izquierda (frente, laterales, espalda, suela)
    paint.color = pantsColor
    canvas.drawRect(16f, 48f, 32f, 62f, paint)
    paint.color = shoesColor
    canvas.drawRect(16f, 62f, 32f, 64f, paint)

    return bmp
  }

  fun getPreferredModel(context: Context, profileName: String, slot: Int? = null): Boolean {
    val targetSlot = (slot ?: getActiveSlot(context, profileName)).coerceIn(0, MAX_SLOTS - 1)
    val skinInfo = getSlotSkinInfo(context, profileName, targetSlot) ?: getSkinInfo(context, profileName)
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    val saved = prefs.getString("skin_model_${sanitizeProfileName(profileName)}_slot_$targetSlot", null)
      ?: prefs.getString("skin_model_$profileName", null)
    if (saved != null) {
      if (saved == "classic" && skinInfo?.isSlim == true) {
        return true
      }
      return saved == "slim"
    }
    if (skinInfo != null) {
      return skinInfo.isSlim
    }
    return false
  }

  fun setPreferredModel(context: Context, profileName: String, isSlim: Boolean, slot: Int? = null) {
    val targetSlot = (slot ?: getActiveSlot(context, profileName)).coerceIn(0, MAX_SLOTS - 1)
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    prefs.edit()
      .putString("skin_model_${sanitizeProfileName(profileName)}_slot_$targetSlot", if (isSlim) "slim" else "classic")
      .putString("skin_model_$profileName", if (isSlim) "slim" else "classic")
      .apply()
  }

  fun getBuiltinSkin(context: Context, isSlim: Boolean): Bitmap {
    val assetPath = if (isSlim) "skins/alex.png" else "skins/steve.png"
    return runCatching {
      context.assets.open(assetPath).use { stream ->
        val opts = BitmapFactory.Options().apply {
          inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeStream(stream, null, opts)
        raw?.copy(Bitmap.Config.ARGB_8888, true)
      }
    }.getOrNull() ?: getDefaultSkinBitmap()
  }

  fun ensureModernSkin(skinBitmap: Bitmap): Bitmap {
    val bmp = if (skinBitmap.width == 64 && skinBitmap.height == 32) {
      val modern = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(modern)
      val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
      canvas.drawBitmap(skinBitmap, 0f, 0f, paint)
      mirrorSkinRect(skinBitmap, modern, 40, 16, 16, 16, 32, 48)
      mirrorSkinRect(skinBitmap, modern, 0, 16, 16, 16, 16, 48)
      modern
    } else {
      skinBitmap.copy(Bitmap.Config.ARGB_8888, true)
    }

    // Si la skin es 64x64 y tiene columnas transparentes en los brazos (formato Slim/Alex),
    // rellenar las columnas 54..55 y 46..47 duplicando la columna adyacente para que,
    // en caso de que se renderice con el modelo clásico de 4px, la espalda del brazo jamás se vea rota.
    if (bmp.width == 64 && bmp.height == 64) {
      val isSlimAlpha = (bmp.getPixel(55, 20) ushr 24) == 0
      if (isSlimAlpha) {
        for (y in 16 until 32) {
          val p53 = bmp.getPixel(53, y)
          if ((bmp.getPixel(54, y) ushr 24) == 0) bmp.setPixel(54, y, p53)
          if ((bmp.getPixel(55, y) ushr 24) == 0) bmp.setPixel(55, y, p53)
        }
        for (y in 48 until 64) {
          val p45 = bmp.getPixel(45, y)
          if ((bmp.getPixel(46, y) ushr 24) == 0) bmp.setPixel(46, y, p45)
          if ((bmp.getPixel(47, y) ushr 24) == 0) bmp.setPixel(47, y, p45)
        }
      }
    }
    return bmp
  }

  private fun mirrorSkinRect(src: Bitmap, dst: Bitmap, sx: Int, sy: Int, w: Int, h: Int, dx: Int, dy: Int) {
    runCatching {
      val part = Bitmap.createBitmap(src, sx, sy, w, h)
      val matrix = Matrix().apply { preScale(-1f, 1f) }
      val mirrored = Bitmap.createBitmap(part, 0, 0, w, h, matrix, false)
      val canvas = Canvas(dst)
      val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
      canvas.drawBitmap(mirrored, dx.toFloat(), dy.toFloat(), paint)
      part.recycle()
      mirrored.recycle()
    }
  }

  fun loadSkinOrDefault(context: Context, profileName: String, isSlim: Boolean? = null): Bitmap {
    val custom = loadSkinBitmap(context, profileName)
    if (custom != null) {
      return ensureModernSkin(custom)
    }
    val slim = isSlim ?: getPreferredModel(context, profileName)
    return getBuiltinSkin(context, slim)
  }

  /**
   * Renders a 2D composite face avatar (head + hat/helmet overlay)
   * scaled with nearest-neighbor interpolation to preserve crisp Minecraft pixel art.
   */
  fun renderFaceAvatar(skinBitmap: Bitmap, targetSize: Int = 128): Bitmap {
    val base = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(base)
    val paint = Paint().apply {
      isFilterBitmap = false
      isAntiAlias = false
    }

    // 1. Draw head front face: x=8..16, y=8..16
    val srcHead = Rect(8, 8, 16, 16)
    val dstRect = Rect(0, 0, 8, 8)
    canvas.drawBitmap(skinBitmap, srcHead, dstRect, paint)

    // 2. Check Notch transparency hack for legacy skins: if hat layer is entirely opaque, clear/skip it
    val isLegacy = skinBitmap.height == LEGACY_HEIGHT
    val hatOpaque = if (isLegacy) {
      var allOpaque = true
      for (x in 32 until 64) {
        for (y in 0 until 16) {
          if (Color.alpha(skinBitmap.getPixel(x, y)) < 128) {
            allOpaque = false
            break
          }
        }
        if (!allOpaque) break
      }
      allOpaque
    } else false

    // 3. Draw hat overlay front: x=40..48, y=8..16
    if (!hatOpaque) {
      val srcHat = Rect(40, 8, 48, 16)
      canvas.drawBitmap(skinBitmap, srcHat, dstRect, paint)
    }

    return Bitmap.createScaledBitmap(base, targetSize, targetSize, false)
  }

  /**
   * Renders a 2D full-body front preview (head, torso, arms, legs + overlays)
   * scaled with nearest-neighbor interpolation.
   */
  fun renderBodyPreview(skinBitmap: Bitmap, targetWidth: Int = 128, targetHeight: Int = 256): Bitmap {
    val base = Bitmap.createBitmap(16, 32, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(base)
    val paint = Paint().apply {
      isFilterBitmap = false
      isAntiAlias = false
    }

    val isLegacy = skinBitmap.height == LEGACY_HEIGHT

    // 1. Head front: src(8,8, 16,16) -> dst(4,0, 12,8)
    canvas.drawBitmap(skinBitmap, Rect(8, 8, 16, 16), Rect(4, 0, 12, 8), paint)

    // Hat front: src(40,8, 48,16) -> dst(4,0, 12,8)
    val hatOpaque = if (isLegacy) {
      var allOpaque = true
      for (x in 32 until 64) {
        for (y in 0 until 16) {
          if (Color.alpha(skinBitmap.getPixel(x, y)) < 128) {
            allOpaque = false
            break
          }
        }
        if (!allOpaque) break
      }
      allOpaque
    } else false

    if (!hatOpaque) {
      canvas.drawBitmap(skinBitmap, Rect(40, 8, 48, 16), Rect(4, 0, 12, 8), paint)
    }

    // 2. Torso front: src(20,20, 28,32) -> dst(4,8, 12,20)
    canvas.drawBitmap(skinBitmap, Rect(20, 20, 28, 32), Rect(4, 8, 12, 20), paint)
    if (!isLegacy) {
      // Jacket front: src(20,36, 28,48) -> dst(4,8, 12,20)
      canvas.drawBitmap(skinBitmap, Rect(20, 36, 28, 48), Rect(4, 8, 12, 20), paint)
    }

    // 3. Right arm front: src(44,20, 48,32) -> dst(0,8, 4,20)
    canvas.drawBitmap(skinBitmap, Rect(44, 20, 48, 32), Rect(0, 8, 4, 20), paint)
    if (!isLegacy) {
      // Right sleeve: src(44,36, 48,48) -> dst(0,8, 4,20)
      canvas.drawBitmap(skinBitmap, Rect(44, 36, 48, 48), Rect(0, 8, 4, 20), paint)
    }

    // 4. Left arm front
    if (!isLegacy) {
      // Modern 64x64 left arm: src(36,52, 40,64) -> dst(12,8, 16,20)
      canvas.drawBitmap(skinBitmap, Rect(36, 52, 40, 64), Rect(12, 8, 16, 20), paint)
      // Left sleeve: src(52,52, 56,64) -> dst(12,8, 16,20)
      canvas.drawBitmap(skinBitmap, Rect(52, 52, 56, 64), Rect(12, 8, 16, 20), paint)
    } else {
      // Legacy 64x32: mirrored right arm
      val rightArm = Bitmap.createBitmap(skinBitmap, 44, 20, 4, 12)
      val matrix = Matrix().apply { preScale(-1f, 1f) }
      val mirroredArm = Bitmap.createBitmap(rightArm, 0, 0, 4, 12, matrix, false)
      canvas.drawBitmap(mirroredArm, 12f, 8f, paint)
      rightArm.recycle()
      mirroredArm.recycle()
    }

    // 5. Right leg front: src(4,20, 8,32) -> dst(4,20, 8,32)
    canvas.drawBitmap(skinBitmap, Rect(4, 20, 8, 32), Rect(4, 20, 8, 32), paint)
    if (!isLegacy) {
      // Right pant: src(4,36, 8,48) -> dst(4,20, 8,32)
      canvas.drawBitmap(skinBitmap, Rect(4, 36, 8, 48), Rect(4, 20, 8, 32), paint)
    }

    // 6. Left leg front
    if (!isLegacy) {
      // Modern 64x64 left leg: src(20,52, 24,64) -> dst(8,20, 12,32)
      canvas.drawBitmap(skinBitmap, Rect(20, 52, 24, 64), Rect(8, 20, 12, 32), paint)
      // Left pant: src(4,52, 8,64) -> dst(8,20, 12,32)
      canvas.drawBitmap(skinBitmap, Rect(4, 52, 8, 64), Rect(8, 20, 12, 32), paint)
    } else {
      // Legacy 64x32: mirrored right leg
      val rightLeg = Bitmap.createBitmap(skinBitmap, 4, 20, 4, 12)
      val matrix = Matrix().apply { preScale(-1f, 1f) }
      val mirroredLeg = Bitmap.createBitmap(rightLeg, 0, 0, 4, 12, matrix, false)
      canvas.drawBitmap(mirroredLeg, 8f, 20f, paint)
      rightLeg.recycle()
      mirroredLeg.recycle()
    }

    return Bitmap.createScaledBitmap(base, targetWidth, targetHeight, false)
  }

  /**
   * Articulated Minecraft humanoid body parts for real-time skeletal animations
   * (idle breathing, gestures, arm waving, walk cycles) extracted directly from
   * the canonical 64x64/64x32 skin layers.
   */
  data class CharacterParts(
    val head: Bitmap,
    val torso: Bitmap,
    val rightArm: Bitmap,
    val leftArm: Bitmap,
    val rightLeg: Bitmap,
    val leftLeg: Bitmap,
  )

  fun extractCharacterParts(skinBitmap: Bitmap, pixelScale: Int = 8): CharacterParts {
    val isLegacy = skinBitmap.height == LEGACY_HEIGHT
    val paint = Paint().apply {
      isFilterBitmap = false
      isAntiAlias = false
    }

    // 1. Head: 8x8
    val headBmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    val headCanvas = Canvas(headBmp)
    headCanvas.drawBitmap(skinBitmap, Rect(8, 8, 16, 16), Rect(0, 0, 8, 8), paint)
    val hatOpaque = if (isLegacy) {
      var allOpaque = true
      for (x in 32 until 64) {
        for (y in 0 until 16) {
          if (Color.alpha(skinBitmap.getPixel(x, y)) < 128) {
            allOpaque = false
            break
          }
        }
        if (!allOpaque) break
      }
      allOpaque
    } else false
    if (!hatOpaque) {
      headCanvas.drawBitmap(skinBitmap, Rect(40, 8, 48, 16), Rect(0, 0, 8, 8), paint)
    }

    // 2. Torso: 8x12
    val torsoBmp = Bitmap.createBitmap(8, 12, Bitmap.Config.ARGB_8888)
    val torsoCanvas = Canvas(torsoBmp)
    torsoCanvas.drawBitmap(skinBitmap, Rect(20, 20, 28, 32), Rect(0, 0, 8, 12), paint)
    if (!isLegacy) {
      torsoCanvas.drawBitmap(skinBitmap, Rect(20, 36, 28, 48), Rect(0, 0, 8, 12), paint)
    }

    // 3. Right arm: 4x12
    val rArmBmp = Bitmap.createBitmap(4, 12, Bitmap.Config.ARGB_8888)
    val rArmCanvas = Canvas(rArmBmp)
    rArmCanvas.drawBitmap(skinBitmap, Rect(44, 20, 48, 32), Rect(0, 0, 4, 12), paint)
    if (!isLegacy) {
      rArmCanvas.drawBitmap(skinBitmap, Rect(44, 36, 48, 48), Rect(0, 0, 4, 12), paint)
    }

    // 4. Left arm: 4x12
    val lArmBmp = Bitmap.createBitmap(4, 12, Bitmap.Config.ARGB_8888)
    val lArmCanvas = Canvas(lArmBmp)
    if (!isLegacy) {
      lArmCanvas.drawBitmap(skinBitmap, Rect(36, 52, 40, 64), Rect(0, 0, 4, 12), paint)
      lArmCanvas.drawBitmap(skinBitmap, Rect(52, 52, 56, 64), Rect(0, 0, 4, 12), paint)
    } else {
      val rArm = Bitmap.createBitmap(skinBitmap, 44, 20, 4, 12)
      val matrix = Matrix().apply { preScale(-1f, 1f) }
      val mirroredArm = Bitmap.createBitmap(rArm, 0, 0, 4, 12, matrix, false)
      lArmCanvas.drawBitmap(mirroredArm, 0f, 0f, paint)
      rArm.recycle()
      mirroredArm.recycle()
    }

    // 5. Right leg: 4x12
    val rLegBmp = Bitmap.createBitmap(4, 12, Bitmap.Config.ARGB_8888)
    val rLegCanvas = Canvas(rLegBmp)
    rLegCanvas.drawBitmap(skinBitmap, Rect(4, 20, 8, 32), Rect(0, 0, 4, 12), paint)
    if (!isLegacy) {
      rLegCanvas.drawBitmap(skinBitmap, Rect(4, 36, 8, 48), Rect(0, 0, 4, 12), paint)
    }

    // 6. Left leg: 4x12
    val lLegBmp = Bitmap.createBitmap(4, 12, Bitmap.Config.ARGB_8888)
    val lLegCanvas = Canvas(lLegBmp)
    if (!isLegacy) {
      lLegCanvas.drawBitmap(skinBitmap, Rect(20, 52, 24, 64), Rect(0, 0, 4, 12), paint)
      lLegCanvas.drawBitmap(skinBitmap, Rect(4, 52, 8, 64), Rect(0, 0, 4, 12), paint)
    } else {
      val rLeg = Bitmap.createBitmap(skinBitmap, 4, 20, 4, 12)
      val matrix = Matrix().apply { preScale(-1f, 1f) }
      val mirroredLeg = Bitmap.createBitmap(rLeg, 0, 0, 4, 12, matrix, false)
      lLegCanvas.drawBitmap(mirroredLeg, 0f, 0f, paint)
      rLeg.recycle()
      mirroredLeg.recycle()
    }

    val s = pixelScale.coerceAtLeast(1)
    val scaledHead = Bitmap.createScaledBitmap(headBmp, 8 * s, 8 * s, false)
    val scaledTorso = Bitmap.createScaledBitmap(torsoBmp, 8 * s, 12 * s, false)
    val scaledRArm = Bitmap.createScaledBitmap(rArmBmp, 4 * s, 12 * s, false)
    val scaledLArm = Bitmap.createScaledBitmap(lArmBmp, 4 * s, 12 * s, false)
    val scaledRLeg = Bitmap.createScaledBitmap(rLegBmp, 4 * s, 12 * s, false)
    val scaledLLeg = Bitmap.createScaledBitmap(lLegBmp, 4 * s, 12 * s, false)

    headBmp.recycle(); torsoBmp.recycle(); rArmBmp.recycle(); lArmBmp.recycle(); rLegBmp.recycle(); lLegBmp.recycle()

    return CharacterParts(scaledHead, scaledTorso, scaledRArm, scaledLArm, scaledRLeg, scaledLLeg)
  }
}

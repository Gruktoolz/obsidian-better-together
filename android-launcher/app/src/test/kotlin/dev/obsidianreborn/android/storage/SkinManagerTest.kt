package dev.obsidianreborn.android.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import dev.obsidianreborn.android.OfflineProfileStore
import dev.obsidianreborn.android.OfflineProfiles
import dev.obsidianreborn.android.R
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SkinManagerTest {
  private lateinit var context: Context

  @Before
  fun setUp() {
    context = RuntimeEnvironment.getApplication()
    SkinManager.getSkinsDir(context).deleteRecursively()
  }

  private fun createSkinPng(width: Int, height: Int, baseColor: Int = Color.BLUE): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    for (x in 0 until width) {
      for (y in 0 until height) {
        bitmap.setPixel(x, y, baseColor)
      }
    }
    val stream = ByteArrayOutputStream()
    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
    bitmap.recycle()
    return stream.toByteArray()
  }

  @Test
  fun validateValidModernSkin64x64() {
    val bytes = createSkinPng(64, 64)
    val result = SkinManager.validateSkinBytes(bytes)
    assertTrue("Debe ser válido para 64x64", result is SkinManager.ValidationResult.Valid)
    val info = (result as SkinManager.ValidationResult.Valid).info
    assertEquals(64, info.width)
    assertEquals(64, info.height)
    assertFalse(info.isLegacy)
    assertEquals(bytes.size.toLong(), info.fileSize)
  }

  @Test
  fun validateSlimVsClassicModernSkin() {
    val classicBytes = createSkinPng(64, 64, Color.BLUE)
    val classicResult = SkinManager.validateSkinBytes(classicBytes)
    assertTrue(classicResult is SkinManager.ValidationResult.Valid)
    assertFalse("Classic skin (opaque column 55) should not be slim", (classicResult as SkinManager.ValidationResult.Valid).info.isSlim)

    val slimBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    for (x in 0 until 64) {
      for (y in 0 until 64) {
        slimBmp.setPixel(x, y, Color.GREEN)
      }
    }
    slimBmp.setPixel(55, 20, Color.TRANSPARENT)
    val stream = ByteArrayOutputStream()
    slimBmp.compress(Bitmap.CompressFormat.PNG, 100, stream)
    slimBmp.recycle()
    val slimBytes = stream.toByteArray()

    val slimResult = SkinManager.validateSkinBytes(slimBytes)
    assertTrue(slimResult is SkinManager.ValidationResult.Valid)
    assertTrue("Slim skin (transparent pixel 55,20) should be slim", (slimResult as SkinManager.ValidationResult.Valid).info.isSlim)
  }

  @Test
  fun validateValidLegacySkin64x32() {
    val bytes = createSkinPng(64, 32)
    val result = SkinManager.validateSkinBytes(bytes)
    assertTrue("Debe ser válido para 64x32 legacy", result is SkinManager.ValidationResult.Valid)
    val info = (result as SkinManager.ValidationResult.Valid).info
    assertEquals(64, info.width)
    assertEquals(32, info.height)
    assertTrue(info.isLegacy)
    assertFalse("Legacy skin is never slim", info.isSlim)
  }

  @Test
  fun rejectEmptyFile() {
    val result = SkinManager.validateSkinBytes(ByteArray(0))
    assertTrue(result is SkinManager.ValidationResult.Invalid)
    assertEquals(R.string.skin_error_empty, (result as SkinManager.ValidationResult.Invalid).reasonResId)
  }

  @Test
  fun rejectTooLargeFile() {
    val large = ByteArray((SkinManager.MAX_SKIN_FILE_SIZE + 10).toInt())
    val result = SkinManager.validateSkinBytes(large)
    assertTrue(result is SkinManager.ValidationResult.Invalid)
    assertEquals(R.string.skin_error_too_large, (result as SkinManager.ValidationResult.Invalid).reasonResId)
  }

  @Test
  fun rejectNonPng() {
    val textFile = "This is a plain text file, not a PNG.".toByteArray()
    val result = SkinManager.validateSkinBytes(textFile)
    assertTrue(result is SkinManager.ValidationResult.Invalid)
    assertEquals(R.string.skin_error_not_png, (result as SkinManager.ValidationResult.Invalid).reasonResId)
  }

  @Test
  fun rejectInvalidDimensions() {
    // 128x128 HD skin (unsupported)
    val hdBytes = createSkinPng(128, 128)
    val hdResult = SkinManager.validateSkinBytes(hdBytes)
    assertTrue(hdResult is SkinManager.ValidationResult.Invalid)
    assertEquals(R.string.skin_error_invalid_dimensions, (hdResult as SkinManager.ValidationResult.Invalid).reasonResId)

    // 64x48 (unsupported height)
    val badHeight = createSkinPng(64, 48)
    val badHeightResult = SkinManager.validateSkinBytes(badHeight)
    assertTrue(badHeightResult is SkinManager.ValidationResult.Invalid)
    assertEquals(R.string.skin_error_invalid_dimensions, (badHeightResult as SkinManager.ValidationResult.Invalid).reasonResId)

    // 32x32 (unsupported width)
    val badWidth = createSkinPng(32, 32)
    val badWidthResult = SkinManager.validateSkinBytes(badWidth)
    assertTrue(badWidthResult is SkinManager.ValidationResult.Invalid)
    assertEquals(R.string.skin_error_invalid_dimensions, (badWidthResult as SkinManager.ValidationResult.Invalid).reasonResId)
  }

  @Test
  fun rejectCorruptPng() {
    val corrupt = byteArrayOf(
      0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
      0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte(),
      0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52 // truncated IHDR
    )
    val result = SkinManager.validateSkinBytes(corrupt)
    assertTrue("Debe rechazar PNG truncado/corrupto", result is SkinManager.ValidationResult.Invalid)
  }

  @Test
  fun importSkinAndPreservePreviousOnFailure() {
    val initialBytes = createSkinPng(64, 64, Color.RED)
    val initialFile = File(context.cacheDir, "initial.png").apply { writeBytes(initialBytes) }

    val importResult = SkinManager.importSkin(context, "Alex", Uri.fromFile(initialFile))
    assertTrue(importResult.isSuccess)
    assertTrue(SkinManager.hasCustomSkin(context, "Alex"))

    val savedInitial = SkinManager.getSkinFile(context, "Alex").readBytes()
    assertArrayEquals("El archivo guardado debe ser idéntico al importado", initialBytes, savedInitial)

    // Intento de importar imagen inválida (128x128)
    val invalidFile = File(context.cacheDir, "invalid.png").apply { writeBytes(createSkinPng(128, 128)) }
    val failResult = SkinManager.importSkin(context, "Alex", Uri.fromFile(invalidFile))
    assertTrue("Debe fallar al importar dimensiones inválidas", failResult.isFailure)

    // Comprobar que la skin previa de Alex NO fue borrada ni alterada
    assertTrue(SkinManager.hasCustomSkin(context, "Alex"))
    val currentBytes = SkinManager.getSkinFile(context, "Alex").readBytes()
    assertArrayEquals("La skin anterior debe conservarse intacta tras el error", initialBytes, currentBytes)
  }

  @Test
  fun importStopsOversizedInputBeforeReplacingTheExistingSkin() {
    val initialBytes = createSkinPng(64, 64, Color.RED)
    val initialFile = File(context.cacheDir, "existing.png").apply { writeBytes(initialBytes) }
    assertTrue(SkinManager.importSkin(context, "Alex", Uri.fromFile(initialFile)).isSuccess)

    val oversized = File(context.cacheDir, "oversized.png").apply {
      outputStream().use { output ->
        output.write(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47))
        output.write(ByteArray((SkinManager.MAX_SKIN_FILE_SIZE + 1).toInt()))
      }
    }
    val result = SkinManager.importSkin(context, "Alex", Uri.fromFile(oversized))

    assertTrue(result.isFailure)
    assertTrue(result.exceptionOrNull() is SkinManager.SkinValidationException)
    assertArrayEquals(initialBytes, SkinManager.getSkinFile(context, "Alex").readBytes())
  }

  @Test
  fun profileIsolationAndDeletion() {
    val steveBytes = createSkinPng(64, 64, Color.BLUE)
    val alexBytes = createSkinPng(64, 32, Color.GREEN)

    val steveFile = File(context.cacheDir, "steve.png").apply { writeBytes(steveBytes) }
    val alexFile = File(context.cacheDir, "alex.png").apply { writeBytes(alexBytes) }

    // 1. Steve importa su skin
    SkinManager.importSkin(context, "Steve", Uri.fromFile(steveFile))
    assertTrue(SkinManager.hasCustomSkin(context, "Steve"))
    assertFalse("Alex no debe tener skin por accidente", SkinManager.hasCustomSkin(context, "Alex"))

    // 2. Alex importa su skin legacy
    SkinManager.importSkin(context, "Alex", Uri.fromFile(alexFile))
    assertTrue(SkinManager.hasCustomSkin(context, "Alex"))

    val steveInfo = SkinManager.getSkinInfo(context, "Steve")
    val alexInfo = SkinManager.getSkinInfo(context, "Alex")
    assertNotNull(steveInfo)
    assertNotNull(alexInfo)
    assertFalse("Steve tiene moderna 64x64", steveInfo!!.isLegacy)
    assertTrue("Alex tiene legacy 64x32", alexInfo!!.isLegacy)

    // 3. Resetear/Eliminar skin de Steve
    assertTrue(SkinManager.deleteSkin(context, "Steve"))
    assertFalse(SkinManager.hasCustomSkin(context, "Steve"))
    assertTrue("Alex debe conservar su skin sin alteraciones", SkinManager.hasCustomSkin(context, "Alex"))
  }

  @Test
  fun renderFaceAvatarAndBodyPreviewOutputDimensions() {
    val bytes = createSkinPng(64, 64, Color.MAGENTA)
    val skinFile = File(context.cacheDir, "preview.png").apply { writeBytes(bytes) }
    SkinManager.importSkin(context, "Player1", Uri.fromFile(skinFile))

    val bitmap = SkinManager.loadSkinBitmap(context, "Player1")
    assertNotNull("Debe cargar el bitmap de la skin", bitmap)

    val avatar = SkinManager.renderFaceAvatar(bitmap!!, 128)
    assertNotNull(avatar)
    assertEquals(128, avatar.width)
    assertEquals(128, avatar.height)

    val bodyModern = SkinManager.renderBodyPreview(bitmap, 128, 256)
    assertNotNull(bodyModern)
    assertEquals(128, bodyModern.width)
    assertEquals(256, bodyModern.height)

    // Probar también render con legacy 64x32
    val legacyBytes = createSkinPng(64, 32, Color.YELLOW)
    val legacyFile = File(context.cacheDir, "legacy_preview.png").apply { writeBytes(legacyBytes) }
    SkinManager.importSkin(context, "LegacyPlayer", Uri.fromFile(legacyFile))
    val legacyBitmap = SkinManager.loadSkinBitmap(context, "LegacyPlayer")
    assertNotNull(legacyBitmap)

    val bodyLegacy = SkinManager.renderBodyPreview(legacyBitmap!!, 128, 256)
    assertNotNull(bodyLegacy)
    assertEquals(128, bodyLegacy.width)
    assertEquals(256, bodyLegacy.height)
  }

  @Test
  fun offlineProfileRemovalCleansSkinFile() {
    var profiles = OfflineProfiles(listOf("Player1", "PlayerToDelete"), "PlayerToDelete")
    val skinBytes = createSkinPng(64, 64)
    val skinFile = File(context.cacheDir, "temp.png").apply { writeBytes(skinBytes) }
    SkinManager.importSkin(context, "PlayerToDelete", Uri.fromFile(skinFile))
    assertTrue(SkinManager.hasCustomSkin(context, "PlayerToDelete"))

    // Eliminar el perfil seleccionado
    profiles = OfflineProfileStore.removeSelected(context, profiles)
    assertEquals("Player1", profiles.selected)
    assertFalse("La skin del perfil eliminado debe haberse borrado", SkinManager.hasCustomSkin(context, "PlayerToDelete"))
  }
}

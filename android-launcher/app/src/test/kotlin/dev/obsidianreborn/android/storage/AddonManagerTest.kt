package dev.obsidianreborn.android.storage

import android.content.Context
import android.net.Uri
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AddonManagerTest {
  private lateinit var context: Context
  private lateinit var gameHome: File

  @Before
  fun setUp() {
    context = RuntimeEnvironment.getApplication()
    gameHome = ObsidianStorage.gameHome(context)
    gameHome.deleteRecursively()
    ObsidianStorage.initialize(context)
  }

  @Test
  fun selectionPreservesJsonEscapingAndOtherOptions() {
    AddonManager.optionsFile(context).writeText("fov:90\nresourcePacks:[\"vanilla\",\"file/a,b.zip\"]\n")
    AddonManager.toggleResourcePack(context, "quote\"pack.zip", true)
    val options = AddonManager.optionsFile(context).readText()
    assertTrue(options.startsWith("fov:90\n"))
    val packs = org.json.JSONArray(options.lineSequence().first { it.startsWith("resourcePacks:") }.substringAfter(':'))
    assertEquals("file/a,b.zip", packs.getString(1))
    assertEquals("file/quote\"pack.zip", packs.getString(2))
    AddonManager.toggleResourcePack(context, "a,b.zip", false)
    assertFalse(AddonManager.optionsFile(context).readText().contains("a,b.zip"))
  }

  @Test
  fun malformedReplacementDoesNotDestroyInstalledPackAndBomIsAccepted() {
    val input = File(context.cacheDir, "same.zip")
    fun writeMetadata(metadata: String) {
      ZipOutputStream(input.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("pack.mcmeta"))
        zip.write(metadata.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
      }
    }
    writeMetadata("\uFEFF" + """{"pack":{"pack_format":1,"description":"Working"}}""")
    val pack = AddonManager.importResourcePack(context, Uri.fromFile(input))
    val installed = File(AddonManager.resourcePacksDir(context), pack.fileName)
    val before = installed.readBytes()
    writeMetadata("""{"not_a_pack":{}}""")
    try {
      AddonManager.importResourcePack(context, Uri.fromFile(input))
      fail("El reemplazo inválido debe fallar")
    } catch (_: IllegalArgumentException) {
      assertArrayEquals(before, installed.readBytes())
    }
  }

  @Test
  fun toggleResourcePackUpdatesOptionsTxtPreservingVanilla() {
    AddonManager.toggleResourcePack(context, "custom_textures.zip", enable = true)
    val options = AddonManager.optionsFile(context).readText()
    assertTrue(options.contains("resourcePacks:"))
    assertTrue(options.contains("\"vanilla\""))
    assertEquals("file/custom_textures.zip", org.json.JSONArray(options.substringAfter("resourcePacks:").trim()).getString(1))

    AddonManager.toggleResourcePack(context, "custom_textures.zip", enable = false)
    val updatedOptions = AddonManager.optionsFile(context).readText()
    assertTrue(updatedOptions.contains("\"vanilla\""))
    assertEquals(1, org.json.JSONArray(updatedOptions.substringAfter("resourcePacks:").trim()).length())
  }

  @Test
  fun toggleModUpdatesObsidianModsTxt() {
    AddonManager.toggleMod(context, "coords_hud", enable = true)
    val config = AddonManager.modsConfigFile(context).readText()
    assertTrue(config.contains("mod.coords_hud:true"))

    AddonManager.toggleMod(context, "coords_hud", enable = false)
    val updatedConfig = AddonManager.modsConfigFile(context).readText()
    assertTrue(updatedConfig.contains("mod.coords_hud:false"))
  }

  @Test
  fun importResourcePackRejectsJarAndMissingMcmeta() {
    // 1. Rejects JAR
    val jarFile = File(context.cacheDir, "fabric-mod.jar").apply { writeText("dummy") }
    try {
      AddonManager.importResourcePack(context, Uri.fromFile(jarFile))
      fail("Debió rechazar archivo .jar")
    } catch (e: Exception) {
      assertTrue(e.message?.contains(".jar") == true)
    }

    // 2. Rejects ZIP without pack.mcmeta
    val badZip = File(context.cacheDir, "empty.zip")
    ZipOutputStream(FileOutputStream(badZip)).use { zip ->
      zip.putNextEntry(ZipEntry("assets/test.png"))
      zip.write(byteArrayOf(1, 2, 3))
      zip.closeEntry()
    }
    try {
      AddonManager.importResourcePack(context, Uri.fromFile(badZip))
      fail("Debió rechazar ZIP sin pack.mcmeta")
    } catch (e: Exception) {
      assertTrue(e.message?.contains("pack.mcmeta") == true)
    }
  }

  @Test
  fun importModRejectsJarAndInvalidStructure() {
    // 1. Rejects JAR with Java mod explanation
    val jarFile = File(context.cacheDir, "sodium.jar").apply { writeText("dummy") }
    try {
      AddonManager.importMod(context, Uri.fromFile(jarFile))
      fail("Debió rechazar mod Java .jar")
    } catch (e: Exception) {
      assertTrue(e.message?.contains("Fabric, Forge, NeoForge") == true)
    }

    // 2. Rejects .hnmod
    val hnmodFile = File(context.cacheDir, "native.hnmod").apply { writeText("dummy") }
    try {
      AddonManager.importMod(context, Uri.fromFile(hnmodFile))
      fail("Debió rechazar mod .hnmod")
    } catch (e: Exception) {
      assertTrue(e.message?.contains(".hnmod") == true)
    }

    // 3. Rejects HMOD without mod.wasm
    val badHmod = File(context.cacheDir, "no_wasm.hmod")
    ZipOutputStream(FileOutputStream(badHmod)).use { zip ->
      zip.putNextEntry(ZipEntry("obsidian-mod.toml"))
      zip.write("id = \"test\"\nname = \"Test\"\nversion = \"1.0.0\"\n".toByteArray(StandardCharsets.UTF_8))
      zip.closeEntry()
    }
    try {
      AddonManager.importMod(context, Uri.fromFile(badHmod))
      fail("Debió rechazar mod sin mod.wasm")
    } catch (e: Exception) {
      assertTrue(e.message?.contains("mod.wasm") == true)
    }
  }

  @Test
  fun importValidResourcePackAndModSucceeds() {
    // Valid Resource Pack
    val goodPackZip = File(context.cacheDir, "valid_pack.zip")
    ZipOutputStream(FileOutputStream(goodPackZip)).use { zip ->
      zip.putNextEntry(ZipEntry("pack.mcmeta"))
      zip.write("""{"pack":{"pack_format":46,"description":"Pack de prueba"}}""".toByteArray(StandardCharsets.UTF_8))
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("assets/minecraft/textures/test.png"))
      zip.write(byteArrayOf(1, 2, 3))
      zip.closeEntry()
    }
    val packInfo = AddonManager.importResourcePack(context, Uri.fromFile(goodPackZip))
    assertEquals("valid_pack.zip", packInfo.fileName)
    assertEquals(46, packInfo.packFormat)
    assertEquals("Pack de prueba", packInfo.description)
    assertTrue(packInfo.isActive)

    // Valid Obsidian Mod
    val goodModZip = File(context.cacheDir, "minimap.hmod")
    ZipOutputStream(FileOutputStream(goodModZip)).use { zip ->
      zip.putNextEntry(ZipEntry("obsidian-mod.toml"))
      zip.write("""
        id = "minimap"
        name = "Mini Mapa"
        version = "1.2.0"
        description = "Muestra un minimapa en el HUD"
      """.trimIndent().toByteArray(StandardCharsets.UTF_8))
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("mod.wasm"))
      zip.write(byteArrayOf(0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00))
      zip.closeEntry()
    }
    val modInfo = AddonManager.importMod(context, Uri.fromFile(goodModZip))
    assertEquals("minimap", modInfo.id)
    assertEquals("Mini Mapa", modInfo.name)
    assertEquals("1.2.0", modInfo.version)
    assertEquals("Muestra un minimapa en el HUD", modInfo.description)
    assertFalse("Nuevos mods deben estar desactivados por defecto", modInfo.isActive)
  }

  @Test
  fun importedBedrockAndWrappedJavaPacksAreInstalledAndEnabledAboveBuiltIns() {
    AddonManager.optionsFile(context).writeText("resourcePacks:[\"vanilla\",\"programmer_art\"]\n")
    val bedrock = File(context.cacheDir, "example.mcpack")
    ZipOutputStream(bedrock.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("manifest.json"))
      zip.write("""{"header":{"name":"Bedrock demo"},"modules":[{"type":"resources"}]}""".toByteArray())
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("textures/blocks/grass_top.png"))
      zip.write(byteArrayOf(1, 2, 3))
      zip.closeEntry()
    }
    val imported = AddonManager.importResourcePack(context, Uri.fromFile(bedrock))
    assertEquals("example.zip", imported.fileName)
    assertTrue(imported.isActive)
    assertEquals("Bedrock demo", imported.title)
    assertEquals("file/example.zip", org.json.JSONArray(AddonManager.optionsFile(context).readText().substringAfter("resourcePacks:").trim()).getString(2))
    assertTrue(File(gameHome, "launcher-packs.revision").isFile)

    val wrapped = File(context.cacheDir, "wrapped.zip")
    ZipOutputStream(wrapped.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("Download/pack.mcmeta"))
      zip.write("""{"pack":{"min_format":[65,0],"max_format":100,"description":"Wrapped"}}""".toByteArray())
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("Download/assets/minecraft/textures/block/stone.png"))
      zip.write(byteArrayOf(4, 5, 6))
      zip.closeEntry()
    }
    val javaPack = AddonManager.importResourcePack(context, Uri.fromFile(wrapped))
    java.util.zip.ZipFile(File(AddonManager.resourcePacksDir(context), javaPack.fileName)).use { zip ->
      assertNotNull(zip.getEntry("pack.mcmeta"))
      assertNotNull(zip.getEntry("assets/minecraft/textures/block/stone.png"))
    }
    AddonManager.toggleResourcePack(context, imported.fileName, true)
    val selection = AddonManager.optionsFile(context).readText().substringAfter("resourcePacks:").trim()
    val selected = org.json.JSONArray(selection)
    assertEquals("file/example.zip", selected.getString(selected.length() - 1))
    assertEquals(65, javaPack.packFormat)
  }

  @Test
  fun importedPackGetsDurableOwnershipAndManualPackCannotBeDeletedUntilAdopted() {
    val manual = File(AddonManager.resourcePacksDir(context), "manual.zip")
    ZipOutputStream(manual.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("pack.mcmeta"))
      zip.write("""{"pack":{"pack_format":46,"description":"Manual"}}""".toByteArray())
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("assets/minecraft/textures/block/stone.png"))
      zip.write(byteArrayOf(1, 2, 3))
      zip.closeEntry()
    }
    assertFalse(AddonManager.deleteResourcePack(context, manual.name))
    assertTrue("Manual file must remain present", manual.isFile)
    assertEquals("Manual · sin adoptar", AddonManager.managedStatus(context, "resourcepack", "resourcepacks/manual.zip"))

    AddonManager.adoptInstalledContent(context, "resourcepack", manual.name)
    assertEquals("Administrado por Obsidian", AddonManager.managedStatus(context, "resourcepack", "resourcepacks/manual.zip"))
    assertTrue(AddonManager.deleteResourcePack(context, manual.name))
    assertFalse(manual.exists())
  }

  @Test
  fun importedContentOwnershipSurvivesReloadAndModifiedFileLosesOwnership() {
    val source = File(context.cacheDir, "tracked.zip")
    ZipOutputStream(source.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("pack.mcmeta"))
      zip.write("""{"pack":{"pack_format":46,"description":"Tracked"}}""".toByteArray())
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("assets/minecraft/textures/block/dirt.png"))
      zip.write(byteArrayOf(4, 5, 6))
      zip.closeEntry()
    }
    val installed = AddonManager.importResourcePack(context, Uri.fromFile(source))
    assertTrue(File(gameHome, "managed-content.json").isFile)
    assertTrue(AddonManager.reconcileManagedContent(context).any { it.relativeFile == "resourcepacks/${installed.fileName}" })
    assertTrue(AddonManager.listResourcePacks(context).single { it.fileName == installed.fileName }.managed)

    File(AddonManager.resourcePacksDir(context), installed.fileName).appendBytes(byteArrayOf(9))
    assertEquals("Modificado · sin administrar", AddonManager.managedStatus(context, "resourcepack", "resourcepacks/${installed.fileName}"))
    assertFalse(AddonManager.deleteResourcePack(context, installed.fileName))
  }

  @Test
  fun corruptRegistryDoesNotDeleteOrHideInstalledManualFiles() {
    val pack = File(AddonManager.resourcePacksDir(context), "survivor.zip")
    ZipOutputStream(pack.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("pack.mcmeta"))
      zip.write("""{"pack":{"pack_format":46,"description":"Survivor"}}""".toByteArray())
      zip.closeEntry()
    }
    File(gameHome, "managed-content.json").writeText("{broken")
    assertEquals("Manual · sin adoptar", AddonManager.managedStatus(context, "resourcepack", "resourcepacks/survivor.zip"))
    assertTrue(AddonManager.listResourcePacks(context).any { it.fileName == pack.name })
    assertFalse(AddonManager.deleteResourcePack(context, pack.name))
    assertTrue(pack.isFile)
  }

  @Test
  fun modrinthSelectionRequiresTheCurrentEngineAndNeverSelectsJavaMods() {
    val older = JSONObject().put("game_versions", JSONArray().put("1.21.1"))
    val current = JSONObject().put("game_versions", JSONArray().put(ObsidianStorage.MINECRAFT_VERSION))

    assertSame(current, AddonManager.selectModrinthVersionForCurrentEngine("resourcepack", listOf(older, current)))
    assertSame(current, AddonManager.selectModrinthVersionForCurrentEngine("shader", listOf(older, current)))
    assertNull(AddonManager.selectModrinthVersionForCurrentEngine("mod", listOf(current)))
  }

  @Test
  fun curatedResourcePacksAreDefinedAndIncludeDirectDownloadMetadata() {
    val curated = AddonManager.getCuratedResourcePacks()
    assertTrue("Debe existir una colección de paquetes curados", curated.isNotEmpty())
    val bareBones = curated.firstOrNull { it.slug == "bare-bones" }
    assertNotNull(bareBones)
    assertEquals("resourcepack", bareBones?.kind)
    assertTrue(bareBones?.directDownloadUrl?.startsWith("https://cdn.modrinth.com/") == true)
    assertTrue((bareBones?.directSizeBytes ?: 0L) > 0L)
    assertTrue(bareBones?.isCurated == true)
  }

  @Test
  fun selectModrinthVersionFallsBackToModernReleaseForResourcePacks() {
    val older = JSONObject().put("version_type", "release")
      .put("game_versions", JSONArray().put("1.21.1"))
      .put("files", JSONArray().put(JSONObject().put("url", "https://cdn.modrinth.com/example.zip")))
    val chosen = AddonManager.selectModrinthVersionForCurrentEngine("resourcepack", listOf(older))
    assertSame(older, chosen)
  }

  @Test
  fun portAndNormalizeResourcePackInjectsSupportedFormats() {
    val legacyPack = File(context.cacheDir, "legacy_pack.zip")
    ZipOutputStream(legacyPack.outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("pack.mcmeta"))
      zip.write("""{"pack":{"pack_format":15,"description":"Legacy pack"}}""".toByteArray(StandardCharsets.UTF_8))
      zip.closeEntry()
      zip.putNextEntry(ZipEntry("assets/minecraft/textures/block/dirt.png"))
      zip.write(byteArrayOf(1, 2, 3))
      zip.closeEntry()
    }

    AddonManager.portAndNormalizeResourcePackZip(legacyPack)

    java.util.zip.ZipFile(legacyPack).use { zip ->
      val mcmeta = zip.getEntry("pack.mcmeta")
      assertNotNull(mcmeta)
      val json = JSONObject(zip.getInputStream(mcmeta).bufferedReader().readText())
      val pack = json.getJSONObject("pack")
      assertTrue(pack.has("supported_formats"))
      val formats = pack.getJSONObject("supported_formats")
      assertEquals(1, formats.getInt("min_inclusive"))
      assertEquals(120, formats.getInt("max_inclusive"))
    }
  }

  @Test
  fun resourcePackReorderingChangesPriorityAndPreservesOptions() {
    AddonManager.optionsFile(context).writeText("resourcePacks:[\"vanilla\",\"file/pack_a.zip\",\"file/pack_b.zip\"]\n")
    
    // pack_a has lower priority (index 1), pack_b has higher priority (index 2).
    // In UI, pack_b is at the top (Priority 1), pack_a is at Priority 2.
    // Moving pack_a UP in UI means raising its priority over pack_b (swapping in options.txt towards the end).
    AddonManager.reorderResourcePack(context, "pack_a.zip", moveUp = true)
    var packsJson = JSONArray(AddonManager.optionsFile(context).readText().substringAfter("resourcePacks:").trim())
    assertEquals("vanilla", packsJson.getString(0))
    assertEquals("file/pack_b.zip", packsJson.getString(1))
    assertEquals("file/pack_a.zip", packsJson.getString(2))

    // Now pack_a has highest priority (index 2).
    // Moving pack_a DOWN in UI means lowering its priority below pack_b.
    AddonManager.reorderResourcePack(context, "pack_a.zip", moveUp = false)
    packsJson = JSONArray(AddonManager.optionsFile(context).readText().substringAfter("resourcePacks:").trim())
    assertEquals("vanilla", packsJson.getString(0))
    assertEquals("file/pack_a.zip", packsJson.getString(1))
    assertEquals("file/pack_b.zip", packsJson.getString(2))

    // Boundary check: pack_a cannot move down below vanilla
    AddonManager.reorderResourcePack(context, "pack_a.zip", moveUp = false)
    packsJson = JSONArray(AddonManager.optionsFile(context).readText().substringAfter("resourcePacks:").trim())
    assertEquals("vanilla", packsJson.getString(0))
    assertEquals("file/pack_a.zip", packsJson.getString(1))

    // Boundary check: pack_b cannot move up past the last index
    AddonManager.reorderResourcePack(context, "pack_b.zip", moveUp = true)
    packsJson = JSONArray(AddonManager.optionsFile(context).readText().substringAfter("resourcePacks:").trim())
    assertEquals("file/pack_b.zip", packsJson.getString(2))
  }

  @Test
  fun listResourcePacksOrdersByDescendingPriorityWithInactiveLast() {
    val dir = AddonManager.resourcePacksDir(context)
    fun createPack(name: String, desc: String) {
      val f = File(dir, name)
      ZipOutputStream(f.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("pack.mcmeta"))
        zip.write("""{"pack":{"pack_format":46,"description":"$desc"}}""".toByteArray())
        zip.closeEntry()
      }
    }
    createPack("pack_a.zip", "Alpha")
    createPack("pack_b.zip", "Beta")
    createPack("pack_c.zip", "Gamma")

    // Active in options: pack_a (lower), pack_b (higher). pack_c is inactive.
    AddonManager.optionsFile(context).writeText("resourcePacks:[\"vanilla\",\"file/pack_a.zip\",\"file/pack_b.zip\"]\n")

    val list = AddonManager.listResourcePacks(context)
    assertEquals(3, list.size)
    // First should be highest priority: pack_b (Priority 1)
    assertEquals("pack_b.zip", list[0].fileName)
    assertTrue(list[0].isActive)
    assertEquals(1, list[0].priority)

    // Second should be lower active priority: pack_a (Priority 2)
    assertEquals("pack_a.zip", list[1].fileName)
    assertTrue(list[1].isActive)
    assertEquals(2, list[1].priority)

    // Third should be inactive: pack_c (Priority 0)
    assertEquals("pack_c.zip", list[2].fileName)
    assertFalse(list[2].isActive)
    assertEquals(0, list[2].priority)
  }
}

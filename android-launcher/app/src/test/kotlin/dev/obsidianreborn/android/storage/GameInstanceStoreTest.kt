package dev.obsidianreborn.android.storage

import android.content.Context
import dev.obsidianreborn.android.OfflineProfileStore
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class GameInstanceStoreTest {
  private lateinit var context: Context

  @Before
  fun setUp() {
    context = RuntimeEnvironment.getApplication()
    File(context.filesDir, "game").deleteRecursively()
    File(context.filesDir, "game-instances").deleteRecursively()
    context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().clear().commit()
  }

  @Test
  fun defaultUsesLegacyRootAndInstancesKeepWorldsAndOptionsSeparate() {
    val initial = GameInstanceStore.load(context)
    ObsidianStorage.initialize(context)
    assertEquals(ObsidianStorage.baseGameHome(context).canonicalFile, ObsidianStorage.gameHome(context).canonicalFile)

    val legacy = ObsidianStorage.baseGameHome(context)
    File(legacy, "saves/OldWorld").mkdirs()
    File(legacy, "saves/OldWorld/level.dat").writeText("legacy")
    File(legacy, "options.txt").writeText("fov:90\n")
    val separate = GameInstanceStore.create(context, initial, "Pruebas")
    val secondRoot = ObsidianStorage.gameHome(context)
    assertNotEquals(legacy.canonicalFile, secondRoot.canonicalFile)
    assertFalse(File(secondRoot, "saves/OldWorld/level.dat").exists())
    File(secondRoot, "saves/NewWorld").mkdirs()
    File(secondRoot, "saves/NewWorld/level.dat").writeText("isolated")
    File(secondRoot, "options.txt").writeText("fov:70\n")

    assertEquals("legacy", File(legacy, "saves/OldWorld/level.dat").readText())
    assertEquals("fov:90\n", File(legacy, "options.txt").readText())
    assertEquals("isolated", File(secondRoot, "saves/NewWorld/level.dat").readText())
    assertEquals(ObsidianStorage.resourcesHome(context).canonicalFile, File(legacy, "versions/26.3/resources").canonicalFile)

    val nicknameProfiles = OfflineProfileStore.load(context)
    OfflineProfileStore.add(context, nicknameProfiles, "TesterOne")
    assertEquals(separate.selectedId, GameInstanceStore.load(context).selectedId)
    assertTrue(File(secondRoot, "saves/NewWorld/level.dat").isFile)

    GameInstanceStore.select(context, GameInstanceStore.load(context), GameInstance.DEFAULT_ID)
    assertEquals(legacy.canonicalFile, ObsidianStorage.gameHome(context).canonicalFile)
    GameInstanceStore.select(context, GameInstanceStore.load(context), separate.selectedId)
    assertEquals(secondRoot.canonicalFile, ObsidianStorage.gameHome(context).canonicalFile)
  }

  @Test
  fun corruptMetadataFallsBackToDefaultAndPreservesTheBadJson() {
    context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit()
      .putString("game_instances_v1", "{broken json").putString("selected_game_instance_v1", "missing")
      .commit()

    val loaded = GameInstanceStore.load(context)

    assertEquals(GameInstance.DEFAULT_ID, loaded.selectedId)
    assertEquals(listOf(GameInstance.DEFAULT_ID), loaded.items.map(GameInstance::id))
    assertTrue(File(context.filesDir, "active-instance.json").readText().contains("\"id\":\"default\""))
    assertTrue(context.filesDir.listFiles().orEmpty().any { it.name.startsWith("instance-metadata-corrupt-") })
  }

  @Test
  fun deletingCustomInstanceDoesNotTouchLegacyRootAndRequiresNonDefaultId() {
    val initial = GameInstanceStore.load(context)
    val legacyWorld = File(ObsidianStorage.baseGameHome(context), "saves/KeepMe/level.dat")
    legacyWorld.parentFile!!.mkdirs()
    legacyWorld.writeText("keep")
    val custom = GameInstanceStore.create(context, initial, "Temporal")
    val customWorld = File(ObsidianStorage.gameHome(context), "saves/DiscardMe/level.dat")
    customWorld.parentFile!!.mkdirs()
    customWorld.writeText("remove")

    val afterDelete = GameInstanceStore.delete(context, custom, custom.selectedId)

    assertEquals(GameInstance.DEFAULT_ID, afterDelete.selectedId)
    assertEquals("keep", legacyWorld.readText())
    assertFalse(File(context.filesDir, "game-instances/${custom.selectedId}").exists())
    assertThrows(IllegalArgumentException::class.java) {
      GameInstanceStore.delete(context, afterDelete, GameInstance.DEFAULT_ID)
    }
  }

  @Test
  fun invalidNamesAndDuplicateNamesAreRejected() {
    val initial = GameInstanceStore.load(context)
    assertThrows(IllegalArgumentException::class.java) { GameInstanceStore.create(context, initial, "") }
    val created = GameInstanceStore.create(context, initial, "Pruebas")
    assertThrows(IllegalArgumentException::class.java) { GameInstanceStore.create(context, created, "pruebas") }
  }

  @Test
  fun sharedResourceBundleIsVisibleToAllInstancesWhileInstanceAddonsRemainIsolated() {
    val initial = GameInstanceStore.load(context)
    ObsidianStorage.initialize(context)

    // Simulate shared resource bundle in files/game/versions/26.3/resources
    val sharedResources = File(ObsidianStorage.baseGameHome(context), "versions/26.3/resources")
    sharedResources.mkdirs()
    File(sharedResources, "obsidian-resources.json").writeText("""{"schema":7,"minecraft":"26.3"}""")

    // Verify default instance resolves to the shared resource bundle
    assertEquals(sharedResources.canonicalFile, ObsidianStorage.resourcesHome(context).canonicalFile)

    // Create and activate custom instance
    val custom = GameInstanceStore.create(context, initial, "InstanciaAislada")
    val customHome = ObsidianStorage.gameHome(context)
    assertNotEquals(ObsidianStorage.baseGameHome(context).canonicalFile, customHome.canonicalFile)

    // Verify custom instance also resolves to the exact same shared bundle
    assertEquals(sharedResources.canonicalFile, ObsidianStorage.resourcesHome(context).canonicalFile)

    // Verify instance-specific addon directory (resourcepacks) is isolated to the custom instance
    val customPack = File(customHome, "resourcepacks/TexturePackA.zip")
    customPack.parentFile!!.mkdirs()
    customPack.writeText("addon pack content")

    val defaultPack = File(ObsidianStorage.baseGameHome(context), "resourcepacks/TexturePackA.zip")
    assertTrue(customPack.exists())
    assertFalse(defaultPack.exists())
  }

  @Test
  fun runningProcessTrackingRecordsAndClearsByPid() {
    val pid = 12345
    GameInstanceStore.recordRunning(context, GameInstance.DEFAULT_ID, pid)

    val runningFile = File(context.filesDir, "running-instance.json")
    assertTrue(runningFile.exists())
    assertTrue(runningFile.readText().contains("12345"))

    // Clearing with wrong PID leaves the tracking file
    GameInstanceStore.clearRunning(context, 99999)
    assertTrue(runningFile.exists())

    // Clearing with matching PID removes the tracking file
    GameInstanceStore.clearRunning(context, pid)
    assertFalse(runningFile.exists())
  }
}

package dev.obsidianreborn.android.storage

import android.content.Context
import dev.obsidianreborn.android.BuildConfig
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class EngineInstanceContractTest {
  private lateinit var context: Context
  private val prefs get() = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
  private val metadataKey = "game_instances_v1"
  private val selectedKey = "selected_game_instance_v1"
  private val customId = "550e8400-e29b-41d4-a716-446655440000"

  @Before fun setUp() {
    context = RuntimeEnvironment.getApplication()
    prefs.edit().clear().commit()
    File(context.filesDir, "game").deleteRecursively()
    File(context.filesDir, "game-instances").deleteRecursively()
    val resources = ObsidianStorage.resourcesHome(context)
    resources.mkdirs()
    File(resources, "obsidian-resources.json").writeText(JSONObject()
      .put("schema", BuildConfig.PREPARED_RESOURCE_SCHEMA)
      .put("minecraft", ObsidianStorage.MINECRAFT_VERSION).toString())
  }

  // Stub only the JNI response boundary. Validation against the real compiled
  // protocol/formats/APIs is tested in Rust engine_contract::tests.
  private fun accepted() = JSONObject().put("engine", JSONObject()
    .put("schema", 1).put("minecraft", ObsidianStorage.MINECRAFT_VERSION)).toString()

  private fun seed(item: JSONObject, selected: String = customId): String {
    val text = JSONObject().put("schema", 1)
      .put("instances", JSONArray().put(item)).toString()
    prefs.edit().putString(metadataKey, text).putString(selectedKey, selected).commit()
    return text
  }

  private fun instance(version: String = ObsidianStorage.MINECRAFT_VERSION) = JSONObject()
    .put("id", customId).put("name", "Conservada").put("gameVersion", version)

  @Test fun legacyDefaultBindsMetadataWithoutChangingWorldOptionsOrResourcePaths() {
    val current = GameInstanceStore.load(context)
    val home = ObsidianStorage.gameHome(context)
    val resourceHome = ObsidianStorage.resourcesHome(context)
    val world = File(home, "saves/Existing/level.dat").apply { parentFile!!.mkdirs(); writeText("world") }
    val options = File(home, "options.txt").apply { writeText("fov:91\n") }
    val bound = GameInstanceStore.validateAndBindEngine(context, current) { request ->
      val json = JSONObject(request)
      assertFalse(json.getJSONObject("instance").has("engine"))
      assertEquals(ObsidianStorage.MINECRAFT_VERSION, json.getJSONObject("instance").getString("minecraft"))
      accepted()
    }
    assertNotNull(bound.selected.engineContract)
    assertNotNull(GameInstanceStore.load(context).selected.engineContract)
    assertEquals(home, ObsidianStorage.gameHome(context))
    assertEquals(resourceHome, ObsidianStorage.resourcesHome(context))
    assertEquals("world", world.readText())
    assertEquals("fov:91\n", options.readText())
  }

  @Test fun unknownRootSchemaIsReadOnlyAndBlocksMutationAndPreflight() {
    val raw = """{"schema":999,"instances":[{"future":"keep"}]}"""
    prefs.edit().putString(metadataKey, raw).commit()
    val current = GameInstanceStore.load(context)
    assertNotNull(current.metadataError)
    assertThrows(IllegalArgumentException::class.java) { GameInstanceStore.create(context, current, "New") }
    assertThrows(IllegalArgumentException::class.java) { GameInstanceStore.select(context, current, "default") }
    assertThrows(IllegalArgumentException::class.java) {
      GameInstanceStore.validateAndBindEngine(context, current) { error("must not call native") }
    }
    assertEquals(raw, prefs.getString(metadataKey, null))
  }

  @Test fun futureMinecraftInstanceStaysListedWithoutNormalizingItsMetadata() {
    val raw = seed(instance("999.0"))
    val current = GameInstanceStore.load(context)
    assertTrue(current.items.any { it.id == customId && it.gameVersion == "999.0" })
    assertThrows(IllegalArgumentException::class.java) { GameInstanceStore.select(context, current, customId) }
    assertEquals(raw, prefs.getString(metadataKey, null))
    assertEquals(ObsidianStorage.baseGameHome(context), ObsidianStorage.gameHome(context))
    assertFalse(File(context.filesDir, "game-instances/$customId").exists())
  }

  @Test fun rejectedEngineContractDoesNotRewriteMetadataOrPointer() {
    val raw = seed(instance().put("engine", JSONObject().put("schema", 999).put("future", "retain")))
    val pointer = File(context.filesDir, "active-instance.json").apply { writeText("original-pointer") }
    val current = GameInstanceStore.load(context)
    assertThrows(IllegalArgumentException::class.java) {
      GameInstanceStore.validateAndBindEngine(context, current) { request ->
        assertEquals(999, JSONObject(request).getJSONObject("instance").getJSONObject("engine").getInt("schema"))
        """{"error":"Contrato de motor incompatible"}"""
      }
    }
    assertEquals(raw, prefs.getString(metadataKey, null))
    assertEquals("original-pointer", pointer.readText())
  }

  @Test fun aDifferentModFormatIsForgivenAndRebound() {
    // An instance saved by a build with another mod format used to be unable to start (14.5% of testers).
    seed(instance().put("engine", JSONObject().put("schema", 1).put("mod_format", "other-format")))
    val current = GameInstanceStore.load(context)
    var calls = 0
    val bound = GameInstanceStore.validateAndBindEngine(context, current) { request ->
      calls += 1
      val item = JSONObject(request).getJSONObject("instance")
      if (calls == 1) {
        assertTrue(item.has("engine"))
        """{"error":"La instancia requiere un contrato incompatible: mod_format."}"""
      } else {
        assertFalse(item.has("engine"))
        assertEquals(ObsidianStorage.MINECRAFT_VERSION, item.getString("minecraft"))
        accepted()
      }
    }
    assertEquals(2, calls)
    assertEquals("1", JSONObject(bound.selected.engineContract!!).getString("schema"))
  }

  @Test fun anotherIncompatibleFieldIsStillRejected() {
    seed(instance().put("engine", JSONObject().put("schema", 1).put("protocol", 1)))
    val current = GameInstanceStore.load(context)
    var calls = 0
    assertThrows(IllegalArgumentException::class.java) {
      GameInstanceStore.validateAndBindEngine(context, current) {
        calls += 1
        """{"error":"La instancia requiere un contrato incompatible: protocol."}"""
      }
    }
    assertEquals(1, calls)
  }

  @Test fun explicitNullEngineIsPreservedAndSentForRejection() {
    val raw = seed(instance().put("engine", JSONObject.NULL))
    val current = GameInstanceStore.load(context)
    assertThrows(IllegalArgumentException::class.java) {
      GameInstanceStore.validateAndBindEngine(context, current) { request ->
        val item = JSONObject(request).getJSONObject("instance")
        assertTrue(item.has("engine"))
        assertTrue(item.isNull("engine"))
        """{"error":"Contrato nulo"}"""
      }
    }
    assertEquals(raw, prefs.getString(metadataKey, null))
  }

  @Test fun rejectedResourcesAreNotReplacedByPreflight() {
    val current = GameInstanceStore.load(context)
    val file = File(ObsidianStorage.resourcesHome(context), "obsidian-resources.json")
    file.writeText("""{"schema":999,"minecraft":"future"}""")
    val before = prefs.getString(metadataKey, null)
    assertThrows(IllegalArgumentException::class.java) {
      GameInstanceStore.validateAndBindEngine(context, current) { request ->
        assertEquals(999, JSONObject(request).getJSONObject("resources").getInt("schema"))
        """{"error":"Recursos incompatibles"}"""
      }
    }
    assertEquals("""{"schema":999,"minecraft":"future"}""", file.readText())
    assertEquals(before, prefs.getString(metadataKey, null))
  }

  @Test fun concurrentSelectionIsNotOverwrittenByCompletedPreflight() {
    val first = GameInstanceStore.load(context)
    val current = GameInstanceStore.create(context, first, "Second")
    assertThrows(IllegalArgumentException::class.java) {
      GameInstanceStore.validateAndBindEngine(context, current) {
        GameInstanceStore.select(context, current, "default")
        accepted()
      }
    }
    assertEquals("default", prefs.getString(selectedKey, null))
  }
}

package dev.obsidianreborn.android

import android.content.Context
import dev.obsidianreborn.android.storage.SkinManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class OfflineProfilesRenameTest {
  private lateinit var context: Context
  private val profiles = OfflineProfiles(listOf("Steve", "Alex_2", "Notch"), "Alex_2")

  @Before
  fun setUp() {
    context = RuntimeEnvironment.getApplication()
    context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().clear().commit()
    SkinManager.getSkinsDir(context).deleteRecursively()
  }

  private fun refused(old: String, new: String): OfflineNameProblem {
    try {
      OfflineProfileStore.rename(context, profiles, old, new)
    } catch (e: OfflineNameException) {
      return e.problem
    }
    fail("rename($old -> $new) should have been refused")
    error("unreachable")
  }

  @Test
  fun validRenameKeepsPlaceAndSelectionAndIsSaved() {
    val renamed = OfflineProfileStore.rename(context, profiles, "Alex_2", "  Alex_Nuevo ")
    assertEquals(listOf("Steve", "Alex_Nuevo", "Notch"), renamed.names)
    assertEquals("Alex_Nuevo", renamed.selected)
    assertEquals(renamed, OfflineProfileStore.load(context))
  }

  @Test
  fun renamingAnotherNameKeepsTheCurrentSelection() {
    val renamed = OfflineProfileStore.rename(context, profiles, "Notch", "Herobrine")
    assertEquals(listOf("Steve", "Alex_2", "Herobrine"), renamed.names)
    assertEquals("Alex_2", renamed.selected)
  }

  @Test
  fun invalidNamesAreRefusedWithTheirReason() {
    assertEquals(OfflineNameProblem.LENGTH, refused("Steve", "ab"))
    assertEquals(OfflineNameProblem.LENGTH, refused("Steve", "a".repeat(17)))
    assertEquals(OfflineNameProblem.CHARACTERS, refused("Steve", "Mi nick"))
    assertEquals(OfflineNameProblem.CHARACTERS, refused("Steve", "Ñandú"))
    assertEquals(OfflineNameProblem.UNKNOWN_PROFILE, refused("Nadie", "Alguien"))
  }

  @Test
  fun duplicateNameIsRefusedIgnoringCaseButRecasingItselfIsAllowed() {
    assertEquals(OfflineNameProblem.DUPLICATE, refused("Steve", "notch"))
    val recased = OfflineProfileStore.rename(context, profiles, "Steve", "STEVE")
    assertEquals(listOf("STEVE", "Alex_2", "Notch"), recased.names)
    assertEquals("Alex_2", recased.selected)
  }

  @Test
  fun skinFilesAndSettingsMoveWithTheName() {
    val dir = SkinManager.getSkinsDir(context)
    File(dir, "alex_2_slot_1.png").writeBytes(byteArrayOf(1, 2, 3))
    File(dir, "alex_2.png").writeBytes(byteArrayOf(1, 2, 3))
    SkinManager.setActiveSlot(context, "Alex_2", 1)
    SkinManager.setPreferredModel(context, "Alex_2", isSlim = true, slot = 1)

    OfflineProfileStore.rename(context, profiles, "Alex_2", "Alexa")

    assertTrue(File(dir, "alexa_slot_1.png").isFile)
    assertTrue(File(dir, "alexa.png").isFile)
    assertFalse(File(dir, "alex_2_slot_1.png").exists())
    assertFalse(File(dir, "alex_2.png").exists())
    assertEquals(1, SkinManager.getActiveSlot(context, "Alexa"))
    assertEquals(0, SkinManager.getActiveSlot(context, "Alex_2"))
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    assertEquals("slim", prefs.getString("skin_model_alexa_slot_1", null))
  }
}

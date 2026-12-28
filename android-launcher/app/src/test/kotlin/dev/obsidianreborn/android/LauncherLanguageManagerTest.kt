package dev.obsidianreborn.android

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 29, 35], application = Application::class)
class LauncherLanguageManagerTest {
  private lateinit var context: Context

  @Before
  fun setUp() {
    context = RuntimeEnvironment.getApplication()
    context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().clear().apply()
  }

  @Test
  fun savedLanguageDefaultsToSystemWhenUnset() {
    val saved = LauncherLanguageManager.getSavedLanguage(context)
    assertEquals(LauncherLanguageManager.LANGUAGE_SYSTEM, saved)
  }

  @Test
  fun setLanguagePersistsEnglishAndSpanish() {
    LauncherLanguageManager.setLanguage(context, LauncherLanguageManager.LANGUAGE_ENGLISH)
    assertEquals(LauncherLanguageManager.LANGUAGE_ENGLISH, LauncherLanguageManager.getSavedLanguage(context))
    assertEquals(LauncherLanguageManager.LANGUAGE_ENGLISH, LauncherLanguageManager.getCurrentLanguage(context))

    LauncherLanguageManager.setLanguage(context, LauncherLanguageManager.LANGUAGE_SPANISH)
    assertEquals(LauncherLanguageManager.LANGUAGE_SPANISH, LauncherLanguageManager.getSavedLanguage(context))
    assertEquals(LauncherLanguageManager.LANGUAGE_SPANISH, LauncherLanguageManager.getCurrentLanguage(context))
  }

  @Test
  fun setLanguageSystemClearsSavedPreference() {
    LauncherLanguageManager.setLanguage(context, LauncherLanguageManager.LANGUAGE_ENGLISH)
    assertEquals(LauncherLanguageManager.LANGUAGE_ENGLISH, LauncherLanguageManager.getSavedLanguage(context))

    LauncherLanguageManager.setLanguage(context, LauncherLanguageManager.LANGUAGE_SYSTEM)
    assertEquals(LauncherLanguageManager.LANGUAGE_SYSTEM, LauncherLanguageManager.getSavedLanguage(context))
  }

  @Test
  fun localizedContextResolvesStringsCorrectly() {
    val enContext = LauncherLanguageManager.getLocalizedContext(context, LauncherLanguageManager.LANGUAGE_ENGLISH)
    val esContext = LauncherLanguageManager.getLocalizedContext(context, LauncherLanguageManager.LANGUAGE_SPANISH)

    assertEquals("Play", enContext.getString(R.string.tab_play))
    assertEquals("Jugar", esContext.getString(R.string.tab_play))

    assertEquals("Settings", enContext.getString(R.string.tab_settings))
    assertEquals("Ajustes", esContext.getString(R.string.tab_settings))

    assertEquals("Obsidian language", enContext.getString(R.string.settings_language_section))
    assertEquals("Idioma de Obsidian", esContext.getString(R.string.settings_language_section))
  }

  @Test
  fun syncGameLanguageWritesOptionsTxt() {
    val optionsFile = java.io.File(dev.obsidianreborn.android.storage.ObsidianStorage.gameHome(context), "options.txt")
    LauncherLanguageManager.setLanguage(context, LauncherLanguageManager.LANGUAGE_SPANISH)
    assertEquals(true, optionsFile.exists())
    assertEquals(true, optionsFile.readLines().contains("lang:es_mx"))

    LauncherLanguageManager.setLanguage(context, LauncherLanguageManager.LANGUAGE_ENGLISH)
    assertEquals(true, optionsFile.readLines().contains("lang:en_us"))
  }
}

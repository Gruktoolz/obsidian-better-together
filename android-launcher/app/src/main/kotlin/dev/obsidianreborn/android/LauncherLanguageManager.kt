package dev.obsidianreborn.android

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

object LauncherLanguageManager {
  const val PREF_KEY_LANGUAGE = "launcher_language"
  const val LANGUAGE_SYSTEM = "system"
  const val LANGUAGE_SPANISH = "es"
  const val LANGUAGE_ENGLISH = "en"

  fun getSavedLanguage(context: Context): String {
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    val saved = prefs.getString(PREF_KEY_LANGUAGE, null)
    if (!saved.isNullOrBlank() && (saved == LANGUAGE_SPANISH || saved == LANGUAGE_ENGLISH)) {
      return saved
    }
    return LANGUAGE_SYSTEM
  }

  fun getCurrentLanguage(context: Context): String {
    val saved = getSavedLanguage(context)
    if (saved == LANGUAGE_SPANISH || saved == LANGUAGE_ENGLISH) {
      return saved
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val systemLocales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
      if (systemLocales != null && !systemLocales.isEmpty) {
        val sysLang = systemLocales[0].language
        if (sysLang == LANGUAGE_SPANISH || sysLang == LANGUAGE_ENGLISH) {
          return sysLang
        }
      }
    }
    val defaultLang = Locale.getDefault().language
    return if (defaultLang.startsWith("es")) LANGUAGE_SPANISH else LANGUAGE_ENGLISH
  }

  fun setLanguage(context: Context, languageCode: String) {
    val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    if (languageCode == LANGUAGE_SYSTEM) {
      prefs.edit().remove(PREF_KEY_LANGUAGE).apply()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val localeManager = context.getSystemService(LocaleManager::class.java)
        localeManager?.applicationLocales = LocaleList.getEmptyLocaleList()
      }
    } else {
      val targetCode = if (languageCode == LANGUAGE_SPANISH) LANGUAGE_SPANISH else LANGUAGE_ENGLISH
      prefs.edit().putString(PREF_KEY_LANGUAGE, targetCode).apply()

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val localeManager = context.getSystemService(LocaleManager::class.java)
        localeManager?.applicationLocales = LocaleList.forLanguageTags(targetCode)
      }
    }

    val activeLang = getCurrentLanguage(context)
    val locale = Locale.forLanguageTag(activeLang)
    Locale.setDefault(locale)
    val config = Configuration(context.resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    @Suppress("DEPRECATION")
    context.resources.updateConfiguration(config, context.resources.displayMetrics)

    syncGameLanguage(context, languageCode)
  }

  fun getGameLanguageCode(context: Context, languageCode: String? = null): String {
    val lang = if (languageCode == null || languageCode == LANGUAGE_SYSTEM) {
      getCurrentLanguage(context)
    } else {
      languageCode
    }
    return if (lang == LANGUAGE_SPANISH) "es_mx" else "en_us"
  }

  fun syncGameLanguage(context: Context, languageCode: String? = null) {
    try {
      val gameLang = getGameLanguageCode(context, languageCode)
      val gameHome = dev.obsidianreborn.android.storage.ObsidianStorage.gameHome(context).apply { mkdirs() }
      val optionsFile = java.io.File(gameHome, "options.txt")
      val lines = if (optionsFile.exists()) optionsFile.readLines().toMutableList() else mutableListOf()
      val langIndex = lines.indexOfFirst { it.startsWith("lang:") }
      val targetLine = "lang:$gameLang"
      if (langIndex >= 0) {
        lines[langIndex] = targetLine
      } else {
        lines.add(targetLine)
      }
      val temp = java.io.File(gameHome, "options-lang-${java.util.UUID.randomUUID()}.tmp")
      temp.writeText(lines.joinToString("\n") + "\n", java.nio.charset.StandardCharsets.UTF_8)
      java.nio.file.Files.move(
        temp.toPath(),
        optionsFile.toPath(),
        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
        java.nio.file.StandardCopyOption.REPLACE_EXISTING
      )
    } catch (_: Throwable) {
    }
  }

  fun applyToContext(base: Context): Context {
    val lang = getCurrentLanguage(base)
    return getLocalizedContext(base, lang)
  }

  fun getLocalizedContext(base: Context, languageCode: String): Context {
    val activeCode = if (languageCode == LANGUAGE_SYSTEM) getCurrentLanguage(base) else languageCode
    val locale = Locale.forLanguageTag(activeCode)
    Locale.setDefault(locale)
    val config = Configuration(base.resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    return base.createConfigurationContext(config)
  }
}

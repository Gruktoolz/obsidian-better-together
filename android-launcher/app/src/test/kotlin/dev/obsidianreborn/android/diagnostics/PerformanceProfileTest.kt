package dev.obsidianreborn.android.diagnostics

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class PerformanceProfileTest {
  @Test fun incompleteBackupIsNotReplacedWithLightweightValues() {
    val home = Files.createTempDirectory("obsidian-profile-corrupt-backup").toFile()
    try {
      val options = java.io.File(home, "options.txt").apply { writeText("renderDistance:4\n") }
      val backup = java.io.File(home, "before-light-profile.properties").apply { writeText("maxFps=120\n") }
      try { PerformanceProfile.apply(home, true); fail("Incomplete backup must be rejected") }
      catch (_: IllegalArgumentException) { }
      assertEquals("renderDistance:4\n", options.readText())
      assertEquals("maxFps=120\n", backup.readText())
      assertFalse(java.io.File(home, PerformanceProfile.JOURNAL).exists())
    } finally { home.deleteRecursively() }
  }
  @Test fun upgradedProfileRestoresFarTerrainAndShaderChoices() {
    val home = Files.createTempDirectory("obsidian-profile-upgrade").toFile()
    try {
      val graphics = java.io.File(home, "obsidian-graphics.txt")
      graphics.writeText("resolutionScale:75\nworkers:2\nlodDistance:128\npickedShaderPack:my-pack\nhdr:true\n")
      java.util.Properties().apply {
        setProperty("resolutionScale", "90")
        setProperty("workers", "6")
        setProperty("uploadBudgetKiB", "__OBSIDIAN_ABSENT__")
        setProperty("chunkUpdates", "__OBSIDIAN_ABSENT__")
        java.io.File(home, "before-light-graphics.properties").outputStream().use { store(it, null) }
      }
      PerformanceProfile.apply(home, true)
      assertTrue(graphics.readText().contains("lodDistance:0"))
      assertTrue(graphics.readText().contains("pickedShaderPack:\n"))
      PerformanceProfile.apply(home, false)
      val restored = graphics.readText()
      assertTrue(restored.contains("resolutionScale:90"))
      assertTrue(restored.contains("workers:6"))
      assertTrue(restored.contains("lodDistance:128"))
      assertTrue(restored.contains("pickedShaderPack:my-pack"))
      assertTrue(restored.contains("hdr:true"))
      assertFalse(java.io.File(home, PerformanceProfile.JOURNAL).exists())
    } finally { home.deleteRecursively() }
  }
  @Test fun interruptedChangeRecoversBothOptionFilesBeforeNextApply() {
    val home = Files.createTempDirectory("obsidian-profile-recovery").toFile()
    try {
      val previous = mapOf("options.txt" to "renderDistance:8\nfov:95\n",
        "obsidian-graphics.txt" to "resolutionScale:90\nlodDistance:128\n")
      val journal = java.util.Properties().apply {
        setProperty("schema", "1")
        for (name in listOf("options.txt", "obsidian-graphics.txt", "before-light-profile.properties",
          "before-light-graphics.properties", "android-lightweight-profile")) {
          setProperty(name, previous[name]?.let {
            java.util.Base64.getEncoder().encodeToString(it.toByteArray())
          } ?: "__OBSIDIAN_ABSENT__")
        }
      }
      java.io.File(home, PerformanceProfile.JOURNAL).outputStream().use { journal.store(it, null) }
      java.io.File(home, "options.txt").writeText("renderDistance:4\n")
      java.io.File(home, "obsidian-graphics.txt").writeText("resolutionScale:75\n")
      PerformanceProfile.apply(home, false)
      previous.forEach { (name, text) -> assertEquals(text, java.io.File(home, name).readText()) }
      assertFalse(java.io.File(home, PerformanceProfile.JOURNAL).exists())
    } finally { home.deleteRecursively() }
  }
  @Test fun invalidOptionsCannotPartiallyChangeGraphics() {
    val home = Files.createTempDirectory("obsidian-profile-rejected").toFile()
    try {
      java.io.File(home, "options.txt").mkdir()
      val graphics = java.io.File(home, "obsidian-graphics.txt").apply { writeText("workers:6\n") }
      try { PerformanceProfile.apply(home, true); fail("Expected invalid settings to be rejected") }
      catch (_: IllegalArgumentException) { }
      assertEquals("workers:6\n", graphics.readText())
      assertFalse(java.io.File(home, PerformanceProfile.JOURNAL).exists())
    } finally { home.deleteRecursively() }
  }
  @Test fun lightweightWorldResolutionAndWorkersRestoreUserChoices() {
    val home=Files.createTempDirectory("obsidian-graphics-profile").toFile()
    try{
      val graphics=java.io.File(home,"obsidian-graphics.txt").apply{writeText("resolutionScale:90\nworkers:6\nsky:false\n")}
      PerformanceProfile.apply(home,true)
      assertTrue(graphics.readText().contains("resolutionScale:75"))
      PerformanceProfile.apply(home,true)
      PerformanceProfile.apply(home,false)
      assertTrue(graphics.readText().contains("resolutionScale:90"))
      assertTrue(graphics.readText().contains("workers:6"))
      assertTrue(graphics.readText().contains("sky:false"))
      assertFalse(graphics.readText().contains("uploadBudgetKiB:"))
    }finally{home.deleteRecursively()}
  }
  @Test fun limitsAreAppliedAndOriginalValuesAreRestored() {
    val home = Files.createTempDirectory("obsidian-profile-test").toFile()
    try {
      val options = java.io.File(home, "options.txt")
      options.writeText("renderDistance:12\nmaxFps:120\nfov:90\n")
      PerformanceProfile.apply(home, true)
      assertTrue(options.readText().contains("renderDistance:4"))
      assertTrue(options.readText().contains("maxFps:30"))
      assertEquals("1",java.io.File(home,"android-lightweight-profile").readText())
      assertTrue(options.readText().contains("fov:90"))
      PerformanceProfile.apply(home, true)
      PerformanceProfile.apply(home, false)
      assertEquals("0",java.io.File(home,"android-lightweight-profile").readText())
      val restored = options.readText()
      assertTrue(restored.contains("renderDistance:12"))
      assertTrue(restored.contains("maxFps:120"))
      assertTrue(restored.contains("fov:90"))
      assertFalse(restored.contains("simulationDistance:"))
    } finally { home.deleteRecursively() }
  }
  @Test fun disablingWithoutPriorProfileDoesNotModifyOptions() {
    val home = Files.createTempDirectory("obsidian-profile-test").toFile()
    try {
      val options = java.io.File(home,"options.txt").apply { writeText("renderDistance:8\n") }
      PerformanceProfile.apply(home,false)
      assertEquals("renderDistance:8\n",options.readText())
    } finally { home.deleteRecursively() }
  }
}

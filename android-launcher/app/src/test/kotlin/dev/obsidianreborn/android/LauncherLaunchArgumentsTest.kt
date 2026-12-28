package dev.obsidianreborn.android

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherLaunchArgumentsTest {
  @Test fun coldLaunchDoesNotReuseOldWorldOrServerTarget() {
    val previous = listOf(
      "--render-distance", "8", "--quickPlaySingleplayer", "Old World", "--server",
      "old.example:25565", "--quickPlayMultiplayer=other.example", "--width=1280"
    )

    assertEquals(
      listOf("--render-distance", "8", "--width=1280"),
      persistentLaunchArguments(previous)
    )
  }

  @Test fun sessionFileArgumentsAreAlwaysReplaced() {
    val previous = listOf("--session-file", "old.json", "--session-file=stale.json", "--height", "720")

    assertEquals(listOf("--height", "720"), persistentLaunchArguments(previous))
  }

  @Test fun skinArgumentsAreAlwaysReplaced() {
    val previous = listOf("--skin", "/data/old_skin.png", "--skin-model", "slim", "--skin-model=classic", "--render-distance", "6")

    assertEquals(listOf("--render-distance", "6"), persistentLaunchArguments(previous))
  }

  @Test fun languageIsReplacedNotRepeated() {
    val previous = listOf("--lang", "es_mx", "--lang", "es_mx", "--lang=en_us", "--render-distance", "6")

    assertEquals(listOf("--render-distance", "6"), persistentLaunchArguments(previous))
  }
}

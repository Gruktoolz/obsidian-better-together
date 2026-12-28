package dev.obsidianreborn.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which phones start with the quick start on when the player has not chosen (module `precarga`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GamePrewarmDefaultTest {
  private val gib = 1L shl 30

  @Test fun aPhoneWithEnoughMemoryKeepsTheQuickStart() {
    assertTrue(GamePrewarm.defaultOn(5 * gib + gib / 2, "qcom"))
    assertTrue(GamePrewarm.defaultOn(8 * gib, "mt6897"))
  }

  @Test fun underFourGibStartsWithoutIt() {
    // a «4 GB» phone reports 3.5-3.9 GiB
    assertFalse(GamePrewarm.defaultOn(3 * gib + gib * 7 / 10, "qcom"))
    assertFalse(GamePrewarm.defaultOn(2 * gib, "qcom"))
  }

  @Test fun theKirin659And710FamilyStartsWithoutItWhateverItsMemory() {
    for (hardware in listOf("kirin710", "Kirin710F", "kirin710a", "kirin659", "KIRIN650")) {
      assertFalse(hardware, GamePrewarm.defaultOn(6 * gib, hardware))
    }
  }

  @Test fun otherKirinChipsAreNotCaught() {
    assertTrue(GamePrewarm.defaultOn(6 * gib, "kirin980"))
    assertTrue(GamePrewarm.defaultOn(6 * gib, "kirin810"))
  }
}

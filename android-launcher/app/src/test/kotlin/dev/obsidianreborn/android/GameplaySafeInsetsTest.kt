package dev.obsidianreborn.android

import androidx.core.graphics.Insets
import org.junit.Assert.assertEquals
import org.junit.Test

class GameplaySafeInsetsTest {
  @Test
  fun immersivePocoLayoutReservesOnlyTheVisibleCutout() {
    val safe = mergedGameplaySafeInsets(
      bars = Insets.NONE,
      cutout = Insets.of(130, 0, 0, 0),
    )

    assertEquals(Insets.of(130, 0, 0, 0), safe)
  }

  @Test
  fun largestReservationWinsOnEveryEdge() {
    val safe = mergedGameplaySafeInsets(
      bars = Insets.of(0, 30, 0, 48),
      cutout = Insets.of(42, 12, 8, 0),
    )

    assertEquals(Insets.of(42, 30, 8, 48), safe)
  }

  @Test
  fun rotatedCutoutEdgesAreNotHardcoded() {
    val portrait = mergedGameplaySafeInsets(
      bars = Insets.NONE,
      cutout = Insets.of(0, 20, 0, 0),
    )
    val landscape = mergedGameplaySafeInsets(
      bars = Insets.NONE,
      cutout = Insets.of(34, 0, 0, 0),
    )

    assertEquals(Insets.of(0, 20, 0, 0), portrait)
    assertEquals(Insets.of(34, 0, 0, 0), landscape)
  }
}

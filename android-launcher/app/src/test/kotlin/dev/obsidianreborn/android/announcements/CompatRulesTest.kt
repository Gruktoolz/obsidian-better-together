package dev.obsidianreborn.android.announcements

import dev.obsidianreborn.android.announcements.CompatRules.Device
import dev.obsidianreborn.android.announcements.CompatRules.Rule
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which rules of the remote compatibility list a phone gets, and what they ask for together (module `usuarios`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompatRulesTest {
  private val phone = Device("Xiaomi", "2109119DG", "Adreno (TM) 642L", 34, "0.7.0-beta.2")

  private fun rule(
    name: String = "r", manufacturer: String = "", model: String = "", gpu: String = "", min: Int = 0, max: Int = 0,
    versions: List<String> = emptyList(), api: String = "", noFlat: Boolean = false, threads: Int = 0, noPrewarm: Boolean = false,
  ) = Rule(name, manufacturer, model, gpu, min, max, versions, api, noFlat, threads, noPrewarm)

  @Test fun anEmptyRuleIsForEveryPhone() = assertTrue(CompatRules.fits(rule(), phone))

  @Test fun textFieldsMatchByContainsIgnoringCase() {
    assertTrue(CompatRules.fits(rule(model = "2109119dg"), phone))
    assertTrue(CompatRules.fits(rule(gpu = "ADRENO"), phone))
    assertFalse(CompatRules.fits(rule(model = "redmi"), phone))
    assertFalse(CompatRules.fits(rule(gpu = "mali"), phone))
  }

  @Test fun everyFieldTheRuleNamesMustMatch() {
    assertTrue(CompatRules.fits(rule(manufacturer = "xiaomi", model = "2109", gpu = "adreno"), phone))
    assertFalse(CompatRules.fits(rule(manufacturer = "xiaomi", model = "2109", gpu = "mali"), phone))
  }

  @Test fun gpuRulesDoNotFitAFirstRunWithNoKnownGpu() {
    assertFalse(CompatRules.fits(rule(gpu = "adreno"), phone.copy(gpu = "")))
    assertTrue(CompatRules.fits(rule(model = "2109119dg"), phone.copy(gpu = "")))
  }

  @Test fun androidAndVersionRanges() {
    assertTrue(CompatRules.fits(rule(min = 33, max = 34), phone))
    assertFalse(CompatRules.fits(rule(min = 35), phone))
    assertFalse(CompatRules.fits(rule(max = 30), phone))
    assertTrue(CompatRules.fits(rule(versions = listOf("0.7.0-beta.2")), phone))
    assertFalse(CompatRules.fits(rule(versions = listOf("0.7.0-beta.1")), phone))
  }

  @Test fun mergeTakesTheFirstApiAnyNoFlatAndTheFewestThreads() {
    val active = CompatRules.merge(
      listOf(
        rule(name = "a", api = "vulkan", threads = 4),
        rule(name = "b", api = "gl", noFlat = true, threads = 2),
        rule(name = "c", model = "other", threads = 1, noPrewarm = true),
      ),
      phone,
    )
    assertEquals(listOf("a", "b"), active.names)
    assertEquals("vulkan", active.apiFirst)
    assertTrue(active.noFlat)
    assertEquals(2, active.packThreads)
    assertFalse(active.noPrewarm)
  }

  @Test fun noRuleMeansNothingActive() {
    val active = CompatRules.merge(listOf(rule(model = "other", noPrewarm = true)), phone)
    assertTrue(active.names.isEmpty())
    assertFalse(active.noPrewarm)
    assertEquals(0, active.packThreads)
  }

  @Test fun parseReadsTheReceiversAnswerAndClampsWhatIsOffTheScale() {
    val rules = CompatRules.parse(
      JSONArray(
        """[{"name":"x","manufacturer":"","model":"2109119dg","gpu":"","android_min":0,"android_max":0,"versions":["0.7.0-beta.2"],
        "api_first":"vulkan","no_flat":true,"pack_threads":99,"no_prewarm":false},
        {"name":"y","api_first":"directx","pack_threads":-3}]""",
      ),
    )
    assertEquals(2, rules.size)
    assertEquals("vulkan", rules[0].apiFirst)
    assertEquals(8, rules[0].packThreads)
    assertTrue(rules[0].noFlat)
    assertEquals(listOf("0.7.0-beta.2"), rules[0].versions)
    assertEquals("", rules[1].apiFirst)
    assertEquals(0, rules[1].packThreads)
  }
}

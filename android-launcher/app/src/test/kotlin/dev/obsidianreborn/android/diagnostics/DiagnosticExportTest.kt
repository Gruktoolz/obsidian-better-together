package dev.obsidianreborn.android.diagnostics

import android.app.Application
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipFile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], application = Application::class)
class DiagnosticExportTest {
  @Test fun trimCallbacksAreNamedByAndroidMeaning() {
    assertEquals("TRIM_MEMORY_UI_HIDDEN", trimMemoryLevelName(20))
    assertEquals("TRIM_MEMORY_BACKGROUND", trimMemoryLevelName(40))
    assertEquals("TRIM_MEMORY_MODERATE", trimMemoryLevelName(60))
    assertEquals("TRIM_MEMORY_COMPLETE", trimMemoryLevelName(80))
    assertEquals("UNKNOWN_OR_VENDOR_LEVEL", trimMemoryLevelName(23))
  }

  @Test fun textAndZipContainDevicePresentationAndSanitizedErrors() {
    val context = RuntimeEnvironment.getApplication()
    val game = File(context.filesDir,"game")
    val logs = File(game,"logs").apply { mkdirs() }
    File(logs,"latest.log").writeText("""[TEST/INFO]: Obsidian renderer: TEST GPU (not real hardware)
[TEST/ERROR]: TEST device lost
[TEST/INFO]: System chat: private-chat-test
[TEST/INFO]: access_token=test-secret-token
[TEST/INFO]: OBSIDIAN_PERF {"fps":30.0,"p95_frame_ms":40.0}
""")
    val report = Diagnostics.export(context,"TEST FIXTURE ONLY: test@example.com")
    val text = report.txt.readText()
    for (label in listOf("Marca y modelo:","Procesador / SoC:","Android:","Compilación Android:","RAM detectada:","GPU:","Driver gráfico:","Obsidian:")) assertTrue(label,text.contains(label))
    assertTrue(text.contains("TEST device lost"))
    assertFalse(text.contains("private-chat-test"))
    assertFalse(text.contains("test-secret-token"))
    assertFalse(text.contains("test@example.com"))
    val metadata = text.lineSequence().last { it.startsWith("OBSIDIAN_REPORT_JSON_V1\t") }.substringAfter('\t')
    assertEquals(report.id,JSONObject(metadata).getString("report_id"))
    ZipFile(report.zip).use { zip ->
      val json = JSONObject(zip.getInputStream(zip.getEntry("reporte.json")).bufferedReader().readText())
      assertEquals(Build.VERSION.SDK_INT>=30,json.getBoolean("exit_history_supported"))
      assertTrue(json.getJSONObject("memory").has("total_ram_mb"))
      assertEquals(30.0,json.getJSONObject("last_performance").getDouble("fps"),0.01)
      val csv = zip.getInputStream(zip.getEntry("resumen-excel.csv")).bufferedReader().readText()
      assertTrue(csv.startsWith("\uFEFF"))
      assertTrue(csv.contains(report.id))
      assertTrue(csv.contains("cpu_soc"))
    }
  }

  @Test fun providerCanShareExportsButNeverSessionFiles() {
    val context = RuntimeEnvironment.getApplication()
    val report = Diagnostics.export(context,"TEST FIXTURE ONLY")
    val uri = FileProvider.getUriForFile(context,"${context.packageName}.diagnostics",report.txt)
    context.contentResolver.openInputStream(uri)!!.bufferedReader().use { assertTrue(it.readText().contains(report.id)) }
    val session = File(context.filesDir,"game/session.json").apply { parentFile!!.mkdirs();writeText("TEST SECRET FIXTURE") }
    try {
      FileProvider.getUriForFile(context,"${context.packageName}.diagnostics",session)
      fail("Session files must not be shareable by this provider")
    } catch (expected: IllegalArgumentException) { assertTrue(expected.message.orEmpty().contains("root")) }
  }
}

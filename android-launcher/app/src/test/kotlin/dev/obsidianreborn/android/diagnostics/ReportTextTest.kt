package dev.obsidianreborn.android.diagnostics

import org.junit.Assert.*
import org.junit.Test

class ReportTextTest {
  @Test fun credentialsAndPrivateLinesAreRemoved() {
    val text = """{"access_token":"test-access-secret", "password":"two private words"}
Authorization: Bearer test.bearer.secret
refresh_token=test-refresh-secret
System chat: this is a private message
Contact: user@example.com
File: /storage/emulated/0/saves/personal/level.dat
error: device lost"""
    val clean = ReportText.scrub(text)
    for (secret in listOf("test-access-secret", "two private words", "test.bearer.secret", "test-refresh-secret", "private message", "user@example.com", "personal/level.dat")) {
      assertFalse(secret, clean.contains(secret))
    }
    assertTrue(clean.contains("error: device lost"))
  }
  @Test fun csvCannotExecuteFormulas() {
    for (value in listOf("=1+1", "+cmd", "-cmd", "@SUM(A1)", "  =HYPERLINK(\"x\")")) {
      assertTrue(value, ReportText.csvCell(value).startsWith("\"'"))
    }
  }
  @Test fun csvQuotesNewlinesAndSeparatorsAndHasExcelBom() {
    assertEquals("\"a;\"\"b\"\"\nc\"", ReportText.csvCell("a;\"b\"\nc"))
    assertTrue(ReportText.csv(listOf("modelo"), listOf("test")).startsWith("\uFEFF\"modelo\"\r\n"))
  }
  @Test fun inputIsBoundedAndErrorsRemainUseful() {
    assertTrue(ReportText.csvCell("x".repeat(20_000)).length <= 4002)
    assertEquals("Vulkan: device lost (code -4)", ReportText.scrub("Vulkan: device lost (code -4)"))
  }
}

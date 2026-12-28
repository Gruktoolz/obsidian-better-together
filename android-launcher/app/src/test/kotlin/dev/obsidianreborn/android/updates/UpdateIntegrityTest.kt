package dev.obsidianreborn.android.updates

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateIntegrityTest {
  private val installed = ApkIdentity("dev.obsidianreborn.android.debug", 100, setOf("certificate-a"))

  @Test fun rejects_package_signature_and_non_increasing_version_without_mutation() {
    assertRejected(ApkIdentity("other.package", 101, setOf("certificate-a")), "pertenece")
    assertRejected(ApkIdentity("dev.obsidianreborn.android.debug", 101, setOf("certificate-b")), "certificado")
    assertRejected(ApkIdentity("dev.obsidianreborn.android.debug", 100, setOf("certificate-a")), "no es más nuevo")
    assertRejected(ApkIdentity("dev.obsidianreborn.android.debug", 99, setOf("certificate-a")), "no es más nuevo")
  }

  @Test fun accepts_only_same_package_same_certificate_and_newer_code() {
    ApkUpdateVerifier.validate(ApkIdentity("dev.obsidianreborn.android.debug", 101, setOf("certificate-a")), installed)
  }

  @Test fun github_digest_and_versions_are_strict() {
    assertEquals("a".repeat(64), AppUpdater.sha256FromGitHubDigest("sha256:" + "A".repeat(64)))
    assertNull(AppUpdater.sha256FromGitHubDigest("sha256:abc"))
    assertNull(AppUpdater.sha256FromGitHubDigest(null))
    assertTrue(AppUpdater.isSemanticVersion("v0.4.0-alpha.1"))
    assertTrue(AppUpdater.isSemanticVersion("1.2.3+build.4"))
    assertTrue(!AppUpdater.isSemanticVersion("0.4"))
    assertTrue(!AppUpdater.isSemanticVersion("release-latest"))
  }

  @Test fun installer_statuses_explain_user_action_storage_and_invalid_apk() {
    assertTrue(UpdateInstaller.messageForStatus(PackageInstaller.STATUS_PENDING_USER_ACTION, null).contains("confirmación"))
    assertTrue(UpdateInstaller.messageForStatus(PackageInstaller.STATUS_FAILURE_STORAGE, null).contains("espacio"))
    assertTrue(UpdateInstaller.messageForStatus(PackageInstaller.STATUS_FAILURE_INVALID, null).contains("inválido"))
    assertTrue(UpdateInstaller.messageForStatus(PackageInstaller.STATUS_SUCCESS, null).contains("correctamente"))
  }

  private fun assertRejected(candidate: ApkIdentity, text: String) {
    val error = runCatching { ApkUpdateVerifier.validate(candidate, installed) }.exceptionOrNull()
    assertTrue("Expected validation error", error is IllegalArgumentException)
    assertTrue(error?.message.orEmpty().contains(text))
  }
}

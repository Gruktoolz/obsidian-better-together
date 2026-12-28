package dev.obsidianreborn.android.updates

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

internal data class ApkIdentity(
  val packageName: String,
  val versionCode: Long,
  val signerSha256: Set<String>,
)

/** Verifies an APK before it is handed to Android's installer. */
internal object ApkUpdateVerifier {
  fun verify(context: Context, apk: File): ApkIdentity {
    require(apk.isFile && apk.length() > 0) { "El APK descargado no existe o está vacío." }
    val flags = packageInfoFlags()
    val candidate = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
      ?: error("Android no puede leer el APK descargado.")
    val installed = context.packageManager.getPackageInfo(context.packageName, flags)
    val candidateIdentity = candidate.identity()
    val installedIdentity = installed.identity()
    validate(candidateIdentity, installedIdentity)
    return candidateIdentity
  }

  internal fun validate(candidate: ApkIdentity, installed: ApkIdentity) {
    require(candidate.packageName == installed.packageName) {
      "El APK pertenece a ${candidate.packageName}, no a ${installed.packageName}."
    }
    require(candidate.versionCode > installed.versionCode) {
      "El APK no es más nuevo que la instalación actual."
    }
    require(candidate.signerSha256.isNotEmpty() && installed.signerSha256.isNotEmpty()) {
      "No se pudo comprobar el certificado del APK."
    }
    require(candidate.signerSha256 == installed.signerSha256) {
      "El certificado del APK no coincide con la aplicación instalada."
    }
  }

  @Suppress("DEPRECATION")
  private fun packageInfoFlags(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
    else PackageManager.GET_SIGNATURES

  private fun PackageInfo.identity(): ApkIdentity = ApkIdentity(
    packageName = packageName,
    versionCode = longVersionCodeCompat(),
    signerSha256 = signerSha256(),
  )

  @Suppress("DEPRECATION")
  private fun PackageInfo.longVersionCodeCompat(): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

  @Suppress("DEPRECATION")
  private fun PackageInfo.signerSha256(): Set<String> {
    val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      signingInfo?.apkContentsSigners
    } else {
      signatures
    }.orEmpty()
    return signatures.map { signature ->
      MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        .joinToString("") { byte -> "%02x".format(byte) }
    }.toSet()
  }
}

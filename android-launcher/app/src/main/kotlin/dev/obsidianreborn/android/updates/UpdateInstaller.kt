package dev.obsidianreborn.android.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File

internal object UpdateInstaller {
  private const val ACTION_STATUS = "dev.obsidianreborn.android.updates.INSTALL_STATUS"
  private const val STATUS_PREFS = "update_install_status"
  private const val STATUS_MESSAGE = "message"

  fun install(context: Context, apk: File) {
    require(apk.isFile && apk.length() > 0) { "El APK verificado no está disponible." }
    val installer = context.packageManager.packageInstaller
    val sessionId = installer.createSession(
      PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(context.packageName)
      },
    )
    try {
      installer.openSession(sessionId).use { session ->
        apk.inputStream().buffered().use { input ->
          session.openWrite("base.apk", 0, apk.length()).use { output ->
            input.copyTo(output)
            session.fsync(output)
          }
        }
        val result = Intent(context, UpdateInstallStatusReceiver::class.java)
          .setAction(ACTION_STATUS)
        // PackageInstaller needs to fill status extras; immutable receivers fail on modern Android.
        val callback = PendingIntent.getBroadcast(
          context,
          sessionId,
          result,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        saveStatus(context, "Actualización preparada. Android pedirá tu confirmación.")
        session.commit(callback.intentSender)
      }
    } catch (error: Throwable) {
      runCatching { installer.abandonSession(sessionId) }
      throw error
    }
  }

  fun latestStatus(context: Context): String? =
    context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).getString(STATUS_MESSAGE, null)

  internal fun saveStatus(context: Context, message: String) {
    context.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).edit()
      .putString(STATUS_MESSAGE, message).apply()
  }

  internal fun messageForStatus(status: Int, detail: String?): String = when (status) {
    PackageInstaller.STATUS_PENDING_USER_ACTION -> "Android requiere tu confirmación para instalar la actualización."
    PackageInstaller.STATUS_SUCCESS -> "Actualización instalada correctamente."
    PackageInstaller.STATUS_FAILURE_STORAGE -> "Android no pudo instalar por falta de espacio disponible."
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "El APK no es compatible con este dispositivo."
    PackageInstaller.STATUS_FAILURE_INVALID -> "Android rechazó el APK como inválido o mal firmado."
    PackageInstaller.STATUS_FAILURE_CONFLICT -> "Android detectó un conflicto de certificado o paquete."
    PackageInstaller.STATUS_FAILURE_ABORTED -> "La instalación fue cancelada."
    PackageInstaller.STATUS_FAILURE_BLOCKED -> "La instalación fue bloqueada por Android o por una política del dispositivo."
    PackageInstaller.STATUS_FAILURE_TIMEOUT -> "Android agotó el tiempo de instalación; puedes intentarlo de nuevo."
    else -> "Android no pudo instalar la actualización${detail?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "."}"
  }

  internal fun pendingUserAction(intent: Intent): Intent? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
      @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
    }
}

class UpdateInstallStatusReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != "dev.obsidianreborn.android.updates.INSTALL_STATUS") return
    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
    val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
    UpdateInstaller.saveStatus(context, UpdateInstaller.messageForStatus(status, detail))
    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
      val confirmation = UpdateInstaller.pendingUserAction(intent)
      if (confirmation == null) {
        UpdateInstaller.saveStatus(context, "Android pidió confirmación, pero no proporcionó la pantalla de instalación.")
      } else {
        confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(confirmation) }
          .onFailure { UpdateInstaller.saveStatus(context, "Android no pudo abrir la confirmación de instalación.") }
      }
    }
  }
}

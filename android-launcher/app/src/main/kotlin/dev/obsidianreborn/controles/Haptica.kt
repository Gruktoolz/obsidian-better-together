package dev.obsidianreborn.controles

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Toque de vibración muy corto para confirmar cruces importantes (zona de correr, bloqueo del correr automático). */
object Haptica {
    private var v: Vibrator? = null
    var activa = true
    fun iniciar(ctx: Context) {
        v = if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
    }
    fun tic() { if (activa) runCatching { v?.vibrate(VibrationEffect.createOneShot(12, 120)) } }
    fun fuerte() { if (activa) runCatching { v?.vibrate(VibrationEffect.createOneShot(28, 220)) } }
}

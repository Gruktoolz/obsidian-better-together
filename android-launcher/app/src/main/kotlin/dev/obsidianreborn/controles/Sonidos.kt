package dev.obsidianreborn.controles

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Sonidos de la interfaz.
 * - Botones de interfaz: el clic de Minecraft (copiado de los recursos del juego), a volumen bajo.
 * - Ruedas radiales: sonidos propios SINTETIZADOS, suaves y breves, al estilo de la rueda de armas de un juego de acción:
 *   un "whoosh" tenue al abrir, un tic seco y corto al pasar de una opción a otra y un golpe sordo al elegir.
 */
object Sonidos {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    var activos = true
    private const val HZ = 22050

    private fun wav(muestras: FloatArray): ByteArray {
        val datos = ByteBuffer.allocate(muestras.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in muestras) datos.putShort((s.coerceIn(-1f, 1f) * 32000).toInt().toShort())
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + datos.capacity()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        h.putInt(HZ).putInt(HZ * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(datos.capacity())
        return h.array() + datos.array()
    }
    private fun tono(ms: Int, f: (Int, Float) -> Float): FloatArray { val n = HZ * ms / 1000; return FloatArray(n) { f(it, it / HZ.toFloat()) } }

    private fun sintetizar(): Map<String, FloatArray> {
        val rnd = Random(7)
        // tic: golpecito seco de ~14 ms
        val tic = tono(14) { _, t -> (sin(2 * PI * 1900 * t).toFloat() * 0.8f + (rnd.nextFloat() - 0.5f) * 0.3f) * exp(-t * 320f) * 0.5f }
        // abrir: aire que sube y se apaga (ruido filtrado), ~170 ms
        var lp = 0f
        val abrir = tono(170) { i, t ->
            val c = 0.03f + 0.22f * (t / 0.17f)                 // el filtro se abre: efecto "whoosh"
            lp += c * ((rnd.nextFloat() - 0.5f) - lp)
            lp * sin(PI.toFloat() * (t / 0.17f)).coerceAtLeast(0f) * 1.3f
        }
        // elegir: golpe sordo corto (dos senos graves con caída rápida), ~110 ms
        val elegir = tono(110) { _, t -> (sin(2 * PI * 330 * t).toFloat() * 0.7f + sin(2 * PI * 495 * t).toFloat() * 0.3f) * exp(-t * 38f) * (1f - exp(-t * 900f)) * 0.55f }
        return mapOf("radial_cambia" to tic, "radial_abre" to abrir, "radial_elige" to elegir)
    }

    fun iniciar(ctx: Context) {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(4)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        runCatching { ids["click"] = p.load(ctx.assets.openFd("sonidos/click.ogg"), 1) }
        for ((n, m) in sintetizar()) runCatching {
            val f = File(ctx.cacheDir, "$n.wav"); f.writeBytes(wav(m)); ids[n] = p.load(f.absolutePath, 1) }
        pool = p
    }
    fun tocar(nombre: String, vol: Float) { if (activos) ids[nombre]?.let { pool?.play(it, vol, vol, 1, 0, 1f) } }
    fun click() = tocar("click", 0.35f)
    fun radialAbre() {}   // sin sonido al abrir: el "swash" no gustó; se conservan el tic al cambiar y el "bop" al elegir
    fun radialCambia() = tocar("radial_cambia", 0.6f)
    fun radialElige() = tocar("radial_elige", 0.6f)
}

package dev.obsidianreborn.android.ui.background

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.obsidianreborn.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Capas del fondo de Jugar. Llegan horneadas desde el build (tarea `bakePlayBackground`:
 * gradación, bloom, recortes, niebla), así que cargarlas es sólo decodificar PNG en código
 * nativo y en paralelo, directamente a bitmaps de hardware (sin copia en el heap).
 */
class LandscapeAssets private constructor(
  val sky: LayerImage,
  val mountainsFar: LayerImage,
  val midground: LayerImage,
  val waterfall: LayerImage,
  val ruinsPortal: LayerImage,
  val foreground: LayerImage,
  /** Bloom a ¼ de resolución, para sumarse en modo pantalla sobre la escena. */
  val bloom: LayerImage,
  val fogFar: ImageBitmap,
  val fogValley: ImageBitmap,
  val fogValleyDetail: ImageBitmap,
  val clouds: VanillaClouds,
) {
  /** Capa recortada a su contenido: la GPU sólo rellena ese rectángulo, no la pantalla. */
  class LayerImage(val image: ImageBitmap, val left: Float, val top: Float, val right: Float, val bottom: Float)

  private fun images() = listOf(sky, mountainsFar, midground, waterfall, ruinsPortal, foreground, bloom).map { it.image } +
    listOf(fogFar, fogValley, fogValleyDetail)

  companion object {
    private const val TAG = "LandscapeAssets"
    private const val STEPS = 12
    private val mutex = Mutex()
    private val _state = MutableStateFlow<LandscapeAssets?>(null)
    private val _progress = MutableStateFlow(0f)

    /** Escena lista para dibujar, o null mientras carga o tras [release]. */
    val state: StateFlow<LandscapeAssets?> = _state.asStateFlow()

    /** Progreso real de la carga [0..1], para la barra de la pantalla de inicio. */
    val progress: StateFlow<Float> = _progress.asStateFlow()

    suspend fun load(context: Context): LandscapeAssets = _state.value ?: mutex.withLock {
      _state.value ?: withContext(Dispatchers.IO) { build(context.applicationContext) }.also { _state.value = it }
    }

    /**
     * Suelta la escena (unos 26 MB de memoria gráfica) para que el juego disponga de
     * ella. Se llama con la escena aún visible: Compose deja de dibujarla en el siguiente
     * fotograma y después se liberan los bitmaps.
     */
    fun release() {
      val old = _state.value ?: return
      _state.value = null
      _progress.value = 0f
      Handler(Looper.getMainLooper()).postDelayed({
        old.images().forEach { it.asAndroidBitmap().recycle() }
      }, 500)
    }

    private suspend fun build(context: Context): LandscapeAssets = coroutineScope {
      val start = SystemClock.elapsedRealtime()
      val res = context.resources
      val done = AtomicInteger(0)
      fun step() { _progress.value = done.incrementAndGet() / STEPS.toFloat() }

      val rects = res.openRawResource(R.raw.play_background_layers).bufferedReader().readLines()
        .filter { it.isNotBlank() }
        .associate { line -> line.split(' ').let { p -> p[0] to p.drop(1).map(String::toFloat) } }

      fun decode(resId: Int): ImageBitmap {
        val bitmap = BitmapFactory.decodeResource(
          res,
          resId,
          BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.HARDWARE
          },
        ) ?: BitmapFactory.decodeResource(res, resId, BitmapFactory.Options().apply { inScaled = false })
        return bitmap.asImageBitmap().also { step() }
      }
      fun layer(name: String, resId: Int) = async {
        val r = rects.getValue(name)
        LayerImage(decode(resId), r[0], r[1], r[2], r[3])
      }

      val grade = async { CinematicGrade.load(res).also { step() } }
      val clouds = async { VanillaClouds.load(context).also { step() } }
      val sky = layer("sky", R.drawable.bg_play_baked_sky)
      val far = layer("mountains_far", R.drawable.bg_play_baked_mountains_far)
      val mid = layer("midground", R.drawable.bg_play_baked_midground)
      val water = layer("waterfall", R.drawable.bg_play_baked_waterfall)
      val ruins = layer("ruins_portal", R.drawable.bg_play_baked_ruins_portal)
      val fore = layer("foreground", R.drawable.bg_play_baked_foreground)
      val bloom = layer("bloom", R.drawable.bg_play_baked_bloom)
      val fogFar = async { decode(R.drawable.bg_play_fog_far) }
      val fogValley = async { decode(R.drawable.bg_play_fog_valley) }
      val fogDetail = async { decode(R.drawable.bg_play_fog_detail) }
      grade.await()

      LandscapeAssets(
        sky = sky.await(),
        mountainsFar = far.await(),
        midground = mid.await(),
        waterfall = water.await(),
        ruinsPortal = ruins.await(),
        foreground = fore.await(),
        bloom = bloom.await(),
        fogFar = fogFar.await(),
        fogValley = fogValley.await(),
        fogValleyDetail = fogDetail.await(),
        clouds = clouds.await(),
      ).also { Log.i(TAG, "Escena lista en ${SystemClock.elapsedRealtime() - start} ms") }
    }
  }
}

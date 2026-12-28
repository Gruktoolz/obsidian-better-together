import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hornea el fondo de la pestaña Jugar en tiempo de compilación, para que el teléfono sólo
 * tenga que decodificar PNG (en código nativo) y no procesar píxeles:
 *
 * - cielo Golden Hour sintetizado con dispersión solar Mie y dither espacial;
 * - reiluminación espacial por capa (alpenglow dorado, sombras crepusculares,
 *   protección de cristales del portal, contraluz en copas y hierba cálida);
 * - gradación cinemática Oklab con curva fílmica y split-toning cálido/frío;
 * - cascada limpia: alfa de la bruma difuminado, cascada pequeña sin origen borrada con
 *   borde suave y labio de madera fuera;
 * - bloom cálido de las capas estáticas a ¼ de resolución;
 * - cada capa recortada a su contenido visible (la GPU no rellena transparencia);
 * - texturas de niebla fBm doradas repetibles, tabla 3D de la gradación para los
 *   colores animados y el logo de Obsidian a la mitad de tamaño.
 *
 * Salida: un directorio de recursos Android generado (`drawable-nodpi`, `raw`).
 */
@CacheableTask
abstract class BakePlayBackgroundTask : DefaultTask() {
  @get:InputDirectory
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val layersDir: DirectoryProperty

  @get:InputFile
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val logoFile: RegularFileProperty

  @get:OutputDirectory
  abstract val outputDir: DirectoryProperty

  private enum class LayerKind {
    MOUNTAINS_FAR,
    MIDGROUND,
    WATERFALL,
    RUINS_PORTAL,
    FOREGROUND,
  }

  @TaskAction
  fun bake() {
    val out = outputDir.get().asFile
    out.deleteRecursively()
    val drawable = File(out, "drawable-nodpi").apply { mkdirs() }
    val raw = File(out, "raw").apply { mkdirs() }
    val src = layersDir.get().asFile
    val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceIn(1, 8))
    try {
      val sky = pool.submit(Callable {
        val refSky = read(File(src, "bg_play_layer_sky.png"))
        val img = paintGoldenHourSky(refSky.w, refSky.h)
        val ungraded = img.copy()
        img.mapVisible(Grade::argb)
        img to ungraded
      })
      fun layer(name: String, kind: LayerKind, fix: ((Img) -> Unit)? = null) = pool.submit(Callable {
        val img = read(File(src, "bg_play_layer_$name.png"))
        fix?.invoke(img)
        relightLayer(img, kind)
        val ungraded = img.copy()
        img.mapVisible(Grade::argb)
        img to ungraded
      })
      val far = layer("mountains_far", LayerKind.MOUNTAINS_FAR)
      val mid = layer("midground", LayerKind.MIDGROUND)
      val water = layer("waterfall", LayerKind.WATERFALL, ::cleanWaterfall)
      val ruins = layer("ruins_portal", LayerKind.RUINS_PORTAL)
      val fore = layer("foreground", LayerKind.FOREGROUND)
      val fogs = listOf(
        pool.submit(Callable { fogTexture(seed = 11, color = 0xF7B06B, density = 0.72f, peak = 0.48f) }),
        pool.submit(Callable { fogTexture(seed = 29, color = 0xD98B6C, density = 0.65f, peak = 0.56f) }),
        pool.submit(Callable { fogTexture(seed = 47, color = 0xFFBE78, density = 0.55f, peak = 0.58f, baseCells = 8) }),
      )

      val named = listOf(
        "sky" to sky,
        "mountains_far" to far,
        "midground" to mid,
        "waterfall" to water,
        "ruins_portal" to ruins,
        "foreground" to fore,
      )
      val results = named.map { (n, f) -> n to f.get() }
      val bloom = bakeBloom(results.take(4).map { it.second.second })
      val meta = StringBuilder()
      for ((name, pair) in results + ("bloom" to (bloom to bloom))) {
        val crop = pair.first.crop(byBrightness = name == "bloom")
        write(crop.img, File(drawable, "bg_play_baked_$name.png"))
        meta.append("$name ${crop.left} ${crop.top} ${crop.right} ${crop.bottom}\n")
      }
      File(raw, "play_background_layers.txt").writeText(meta.toString())
      listOf("far", "valley", "detail").forEachIndexed { i, n -> write(fogs[i].get(), File(drawable, "bg_play_fog_$n.png")) }
      File(raw, "play_grade_lut.bin").writeBytes(Grade.lutBytes())
      write(halve(read(logoFile.get().asFile)), File(drawable, "obsidian_logo.png"))
    } finally {
      pool.shutdown()
    }
  }

  /** Imagen ARGB sin premultiplicar. */
  class Img(val w: Int, val h: Int, val px: IntArray) {
    fun copy() = Img(w, h, px.copyOf())
    fun mapVisible(f: (Int) -> Int) {
      for (i in px.indices) if ((px[i] ushr 24) != 0) px[i] = f(px[i])
    }

    class Crop(val img: Img, val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** Recorta a los píxeles visibles (alfa ≥ 3, o brillo ≥ 2 para el bloom opaco). */
    fun crop(byBrightness: Boolean): Crop {
      var minX = w; var minY = h; var maxX = -1; var maxY = -1
      for (y in 0 until h) for (x in 0 until w) {
        val c = px[y * w + x]
        val visible = if (byBrightness) maxOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF) >= 2 else (c ushr 24) >= 3
        if (visible) {
          if (x < minX) minX = x
          if (x > maxX) maxX = x
          if (y < minY) minY = y
          if (y > maxY) maxY = y
        }
      }
      if (maxX < 0) { minX = 0; minY = 0; maxX = 0; maxY = 0 }
      val cw = maxX - minX + 1
      val ch = maxY - minY + 1
      val out = IntArray(cw * ch)
      for (y in 0 until ch) System.arraycopy(px, (y + minY) * w + minX, out, y * cw, cw)
      return Crop(Img(cw, ch, out), minX / w.toFloat(), minY / h.toFloat(), (maxX + 1) / w.toFloat(), (maxY + 1) / h.toFloat())
    }
  }

  private fun read(file: File): Img {
    val bi = ImageIO.read(file) ?: error("No se pudo leer $file")
    val px = bi.getRGB(0, 0, bi.width, bi.height, null, 0, bi.width)
    if (!bi.colorModel.hasAlpha()) for (i in px.indices) px[i] = px[i] or -0x1000000
    return Img(bi.width, bi.height, px)
  }

  private fun write(img: Img, file: File) {
    val bi = BufferedImage(img.w, img.h, BufferedImage.TYPE_INT_ARGB)
    bi.setRGB(0, 0, img.w, img.h, img.px, 0, img.w)
    check(ImageIO.write(bi, "png", file)) { "No se pudo escribir $file" }
  }

  /** Reducción 2:1 promediando en premultiplicado (bordes del logo sin halo oscuro). */
  private fun halve(img: Img): Img {
    val w = img.w / 2
    val h = img.h / 2
    val out = IntArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
      var a = 0; var r = 0; var g = 0; var b = 0
      for (dy in 0..1) for (dx in 0..1) {
        val c = img.px[(y * 2 + dy) * img.w + x * 2 + dx]
        val ca = c ushr 24
        a += ca; r += ((c shr 16) and 0xFF) * ca; g += ((c shr 8) and 0xFF) * ca; b += (c and 0xFF) * ca
      }
      out[y * w + x] = if (a == 0) 0 else ((a / 4) shl 24) or ((r / a) shl 16) or ((g / a) shl 8) or (b / a)
    }
    return Img(w, h, out)
  }

  private fun paintGoldenHourSky(w: Int, h: Int): Img {
    data class Stop(val pos: Float, val r: Float, val g: Float, val b: Float)
    fun hex(rgb: Int): Triple<Float, Float, Float> {
      val sr = ((rgb shr 16) and 0xFF) / 255f
      val sg = ((rgb shr 8) and 0xFF) / 255f
      val sb = (rgb and 0xFF) / 255f
      return Triple(sr.pow(2.2f), sg.pow(2.2f), sb.pow(2.2f))
    }
    fun stop(pos: Float, rgb: Int) = hex(rgb).let { (r, g, b) -> Stop(pos, r, g, b) }
    val stops = listOf(
      stop(0.00f, 0x1A224E),
      stop(0.16f, 0x392F66),
      stop(0.30f, 0x8A435B),
      stop(0.42f, 0xD96642),
      stop(0.49f, 0xF89B3E),
      stop(0.535f, 0xFFCE6E),
      stop(0.60f, 0x221624),
      stop(1.00f, 0x221624),
    )

    val px = IntArray(w * h)
    val invW = 1f / (w - 1).coerceAtLeast(1)
    val invH = 1f / (h - 1).coerceAtLeast(1)
    for (y in 0 until h) {
      val v = y * invH
      var idx = 0
      while (idx + 1 < stops.size && v > stops[idx + 1].pos) idx++
      val a = stops[idx]
      val b = stops[(idx + 1).coerceAtMost(stops.lastIndex)]
      val t = if (b.pos > a.pos) smooth((v - a.pos) / (b.pos - a.pos)) else 0f
      val baseR = a.r + (b.r - a.r) * t
      val baseG = a.g + (b.g - a.g) * t
      val baseB = a.b + (b.b - a.b) * t

      // Atenua el brillo solar bajo la línea del obsidiante para que el valle no reciba halo invertido.
      val aboveObsidian = 1f - smooth((v - 0.525f) / 0.06f)

      for (x in 0 until w) {
        val u = x * invW
        val dx = u - 0.350f
        val dy = v - 0.505f
        // Dispersión Mie asimétrica: ancha en horizontal sobre el paso entre montañas.
        val wide = exp(-(dx * dx * 3.4f + dy * dy * 18f)) * aboveObsidian
        val core = exp(-(dx * dx * 22f + dy * dy * 48f)) * aboveObsidian
        // Mantiene el cielo superior derecho más profundo para que destaquen los picos nevados.
        val zenithRightMask = smooth((u - 0.50f) / 0.40f) * (1f - smooth((v - 0.36f) / 0.25f))
        val skyDepth = 1f - 0.16f * zenithRightMask

        var lr = baseR * skyDepth + wide * 0.62f + core * 0.95f
        var lg = baseG * skyDepth + wide * 0.28f + core * 0.72f
        var lb = baseB * skyDepth + wide * 0.06f + core * 0.26f

        // Dither determinista leve (±0.4/255) para evitar banding en pantallas AMOLED.
        var hsh = x * 374761393 + y * 668265263
        hsh = (hsh xor (hsh ushr 13)) * 1274126177
        val dither = ((((hsh xor (hsh ushr 16)) and 0xFF) / 255f) - 0.5f) * (0.8f / 255f)

        val sr = (lr.coerceIn(0f, 1.5f).pow(1f / 2.2f) + dither).coerceIn(0f, 1f)
        val sg = (lg.coerceIn(0f, 1.5f).pow(1f / 2.2f) + dither).coerceIn(0f, 1f)
        val sb = (lb.coerceIn(0f, 1.5f).pow(1f / 2.2f) + dither).coerceIn(0f, 1f)
        px[y * w + x] = (0xFF shl 24) or ((sr * 255f + 0.5f).toInt() shl 16) or ((sg * 255f + 0.5f).toInt() shl 8) or (sb * 255f + 0.5f).toInt()
      }
    }
    return Img(w, h, px)
  }

  private fun relightLayer(img: Img, kind: LayerKind) {
    val w = img.w
    val h = img.h
    val invW = 1f / (w - 1).coerceAtLeast(1)
    val invH = 1f / (h - 1).coerceAtLeast(1)
    for (y in 0 until h) {
      val v = y * invH
      for (x in 0 until w) {
        val i = y * w + x
        val c = img.px[i]
        val alpha = c ushr 24
        if (alpha == 0) continue

        val u = x * invW
        var r = (((c shr 16) and 0xFF) / 255f).pow(2.2f)
        var g = (((c shr 8) and 0xFF) / 255f).pow(2.2f)
        var b = ((c and 0xFF) / 255f).pow(2.2f)
        val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val dx = (u - 0.350f) * 1.6f
        val dy = (v - 0.505f) * 1.2f
        val sunProx = exp(-(dx * dx + dy * dy) * 3.2f)

        when (kind) {
          LayerKind.MOUNTAINS_FAR -> {
            // Contraste ligero + split-tone: sombras crepusculares índigo, nieve/crestas alpenglow dorado.
            val contrast = 1.08f
            r = ((r - 0.12f) * contrast + 0.12f).coerceAtLeast(0f)
            g = ((g - 0.12f) * contrast + 0.12f).coerceAtLeast(0f)
            b = ((b - 0.12f) * contrast + 0.12f).coerceAtLeast(0f)

            val shadowW = 1f - smooth((lum - 0.04f) / 0.18f)
            val sunLitW = smooth((lum - 0.16f) / 0.24f)
            r = r * (0.78f * shadowW + 1.24f * sunLitW + (1f - shadowW - sunLitW).coerceAtLeast(0f))
            g = g * (0.76f * shadowW + 1.02f * sunLitW + (1f - shadowW - sunLitW).coerceAtLeast(0f))
            b = b * (1.06f * shadowW + 0.72f * sunLitW + (1f - shadowW - sunLitW).coerceAtLeast(0f))

            // Bruma aérea cálida albaricoque en el valle; ligera en las cumbres para mantener nitidez.
            val valleyLow = smooth((v - 0.30f) / 0.25f)
            val hazeAmt = (0.06f + 0.22f * valleyLow + 0.10f * sunProx).coerceIn(0.06f, 0.36f)
            val hazeR = 0.78f + 0.16f * sunProx
            val hazeG = 0.38f + 0.14f * sunProx
            val hazeB = 0.20f + 0.05f * (1f - sunProx)
            r = r * (1f - hazeAmt) + hazeR * hazeAmt
            g = g * (1f - hazeAmt) + hazeG * hazeAmt
            b = b * (1f - hazeAmt) + hazeB * hazeAmt
          }

          LayerKind.MIDGROUND -> {
            // Mantiene brillo vivo (~0.98), baña caras soleadas en oro y mantiene acantilados en sombra ciruela.
            val shadowW = 1f - smooth((lum - 0.05f) / 0.18f)
            val litW = smooth((lum - 0.12f) / 0.26f)
            r *= (0.86f * shadowW + 1.20f * litW + 1.02f * (1f - shadowW - litW).coerceAtLeast(0f))
            g *= (0.80f * shadowW + 1.04f * litW + 0.94f * (1f - shadowW - litW).coerceAtLeast(0f))
            b *= (1.02f * shadowW + 0.72f * litW + 0.84f * (1f - shadowW - litW).coerceAtLeast(0f))

            val hazeAmt = (0.07f + 0.20f * sunProx).coerceIn(0.06f, 0.28f)
            r = r * (1f - hazeAmt) + 0.78f * hazeAmt
            g = g * (1f - hazeAmt) + 0.42f * hazeAmt
            b = b * (1f - hazeAmt) + 0.18f * hazeAmt
          }

          LayerKind.WATERFALL -> {
            // Conserva azul cerúleo vivo en la cascada y dora la espuma/brillos al atardecer.
            val desat = 0.78f
            val rSat = lum + (r - lum) * desat
            val gSat = lum + (g - lum) * desat
            val bSat = lum + (b - lum) * desat
            val foamW = smooth((lum - 0.22f) / 0.32f)
            r = rSat * (0.94f + 0.32f * foamW)
            g = gSat * (0.96f + 0.14f * foamW)
            b = bSat * (1.02f - 0.14f * foamW)
            val mistLow = smooth((v - 0.50f) / 0.14f)
            val hazeAmt = 0.10f + 0.14f * mistLow
            r = r * (1f - hazeAmt) + 0.74f * hazeAmt
            g = g * (1f - hazeAmt) + 0.50f * hazeAmt
            b = b * (1f - hazeAmt) + 0.42f * hazeAmt
          }

          LayerKind.RUINS_PORTAL -> {
            // Protege los cristales amatista y el marco violeta del portal; calienta césped y piedra del islote.
            val isVioletAccent = b > g * 1.25f && r > g * 1.05f
            if (isVioletAccent) {
              r *= 1.06f
              g *= 0.96f
              b *= 1.12f
            } else {
              val litW = smooth((lum - 0.10f) / 0.28f)
              r *= (0.96f + 0.18f * litW)
              g *= (0.92f + 0.08f * litW)
              b *= (0.86f - 0.12f * litW)
            }
          }

          LayerKind.FOREGROUND -> {
            val isFoliage = g > r * 0.85f && g > b
            val isStone = b > g && r > g * 0.85f && !isFoliage
            if (isFoliage) {
              // Hierba y copas bañadas en oro-esmeralda con sombras más ricas.
              val shadowW = 1f - smooth((lum - 0.06f) / 0.18f)
              r = r * (1.16f - 0.22f * shadowW)
              g = g * (1.05f - 0.14f * shadowW)
              b = b * (0.68f + 0.06f * shadowW)
            } else if (isStone) {
              // Piedra/basalto de primer plano menos lila pastel, con cara superior tibia al atardecer.
              val topWarm = smooth((lum - 0.14f) / 0.25f)
              r = r * (0.88f + 0.20f * topWarm)
              g = g * (0.88f + 0.14f * topWarm)
              b = b * (0.76f - 0.08f * topWarm)
            } else {
              r *= 1.12f
              g *= 0.98f
              b *= 0.82f
            }

            // Contraluz dorado cálido en los bordes interiores de las copas de roble.
            val leftCanopyRim = (1f - smooth(abs(u - 0.155f) / 0.095f)) * (1f - smooth((v - 0.36f) / 0.14f))
            val rightCanopyRim = (1f - smooth(abs(u - 0.905f) / 0.085f)) * (1f - smooth((v - 0.34f) / 0.14f))
            val rim = maxOf(leftCanopyRim, rightCanopyRim) * smooth((lum - 0.08f) / 0.22f)
            r += rim * 0.22f
            g += rim * 0.12f
            b += rim * 0.02f
          }
        }

        val sr = r.coerceIn(0f, 1f).pow(1f / 2.2f)
        val sg = g.coerceIn(0f, 1f).pow(1f / 2.2f)
        val sb = b.coerceIn(0f, 1f).pow(1f / 2.2f)
        img.px[i] = (alpha shl 24) or
          ((sr * 255f + 0.5f).toInt() shl 16) or
          ((sg * 255f + 0.5f).toInt() shl 8) or
          (sb * 255f + 0.5f).toInt()
      }
    }
  }

  /**
   * El PNG de la cascada (1916×821) trae cajas de alfa 0 que cortan la bruma en seco
   * (y≈470 y y≈528): se difumina el alfa de la zona de bruma (salvo el chorro), se borra la cascada pequeña
   * con borde suave y se quita el labio de madera sobre la fuente (y < 326).
   */
  private fun cleanWaterfall(img: Img) {
    val w = img.w
    val h = img.h
    val sx = w / 1916f
    val sy = h / 821f
    val alpha = FloatArray(w * h) { (img.px[it] ushr 24).toFloat() }
    val soft = alpha.copyOf()
    repeat(3) { boxBlur(soft, w, h, (14 * sx).toInt().coerceAtLeast(1)) }
    for (y in 0 until h) {
      // Difuminado completo antes del fondo de las cajas (y≈470); el chorro sigue nítido.
      val t = smooth((y - 400 * sy) / (50 * sy))
      val top = smooth((y - 326 * sy + 1) / 3f)
      for (x in 0 until w) {
        val i = y * w + x
        var a = alpha[i] + (soft[i] - alpha[i]) * t
        if (x >= 1308 * sx && x <= 1374 * sx && y < 500 * sy) a = maxOf(a, alpha[i])
        val dx = maxOf(868 * sx - x, x - 1182 * sx)
        val dy = 538 * sy - y
        a *= smooth(maxOf(dx, dy) / (22f * sx)) * top
        img.px[i] = (a.toInt().coerceIn(0, 255) shl 24) or (img.px[i] and 0xFFFFFF)
      }
    }
  }

  private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
  }

  /** Desenfoque de caja separable en sitio; tres pasadas aproximan una gaussiana. */
  private fun boxBlur(v: FloatArray, w: Int, h: Int, r: Int) {
    val tmp = FloatArray(maxOf(w, h))
    val norm = 1f / (2 * r + 1)
    for (y in 0 until h) {
      val o = y * w
      var acc = 0f
      for (k in -r..r) acc += v[o + k.coerceIn(0, w - 1)]
      for (x in 0 until w) {
        tmp[x] = acc * norm
        acc += v[o + (x + r + 1).coerceAtMost(w - 1)] - v[o + (x - r).coerceAtLeast(0)]
      }
      System.arraycopy(tmp, 0, v, o, w)
    }
    for (x in 0 until w) {
      var acc = 0f
      for (k in -r..r) acc += v[k.coerceIn(0, h - 1) * w + x]
      for (y in 0 until h) {
        tmp[y] = acc * norm
        acc += v[(y + r + 1).coerceAtMost(h - 1) * w + x] - v[(y - r).coerceAtLeast(0) * w + x]
      }
      for (y in 0 until h) v[y * w + x] = tmp[y]
    }
  }

  /**
   * Bloom: capas estáticas con bruma y sin graduar (como el bloom de GPU anterior, que
   * actuaba antes de la gradación), compuestas a ¼ de resolución, paso de brillo
   * k·(c − 190), desenfoque y después la gradación. Se suma en modo pantalla.
   */
  private fun bakeBloom(layers: List<Img>): Img {
    val w = layers[0].w / 4
    val h = layers[0].h / 4
    val r = FloatArray(w * h); val g = FloatArray(w * h); val b = FloatArray(w * h)
    for (layer in layers) {
      for (y in 0 until h) for (x in 0 until w) {
        var sa = 0f; var sr = 0f; var sg = 0f; var sb = 0f
        for (dy in 0..3) for (dx in 0..3) {
          val c = layer.px[(y * 4 + dy) * layer.w + x * 4 + dx]
          val a = (c ushr 24) / 255f
          sa += a; sr += ((c shr 16) and 0xFF) * a; sg += ((c shr 8) and 0xFF) * a; sb += (c and 0xFF) * a
        }
        val i = y * w + x
        val a = sa / 16f
        r[i] = sr / 16f + r[i] * (1 - a); g[i] = sg / 16f + g[i] * (1 - a); b[i] = sb / 16f + b[i] * (1 - a)
      }
    }
    fun bright(v: Float) = (1.85f * (v - 162f)).coerceIn(0f, 255f)
    for (i in r.indices) {
      r[i] = (bright(r[i]) * 1.12f).coerceIn(0f, 255f)
      g[i] = (bright(g[i]) * 0.96f).coerceIn(0f, 255f)
      b[i] = (bright(b[i]) * 0.78f).coerceIn(0f, 255f)
    }
    repeat(3) { boxBlur(r, w, h, 7); boxBlur(g, w, h, 7); boxBlur(b, w, h, 7) }
    val px = IntArray(w * h) {
      Grade.argb((0xFF shl 24) or (r[it].toInt().coerceIn(0, 255) shl 16) or (g[it].toInt().coerceIn(0, 255) shl 8) or b[it].toInt().coerceIn(0, 255))
    }
    return Img(w, h, px)
  }

  /**
   * Banco de niebla: ruido fBm de valor repetible en horizontal, con perfil vertical suave.
   * Pequeño (256×64): se dibuja estirado con filtrado bilineal, que lo suaviza aún más.
   */
  private fun fogTexture(seed: Int, color: Int, density: Float, peak: Float, baseCells: Int = 4): Img {
    val w = 256
    val h = 64
    fun hash(x: Int, y: Int): Float {
      var v = x * 374761393 + y * 668265263 + seed * 1442695041
      v = (v xor (v ushr 13)) * 1274126177
      return ((v xor (v ushr 16)) and 0xFFFF) / 65535f
    }
    fun noise(x: Float, y: Float, period: Int): Float {
      val xi = floor(x).toInt(); val yi = floor(y).toInt()
      val fx = x - xi; val fy = y - yi
      val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
      fun c(a: Int, b: Int) = hash(Math.floorMod(a, period), b)
      val top = c(xi, yi) + (c(xi + 1, yi) - c(xi, yi)) * sx
      val bot = c(xi, yi + 1) + (c(xi + 1, yi + 1) - c(xi, yi + 1)) * sx
      return top + (bot - top) * sy
    }
    val px = IntArray(w * h)
    for (y in 0 until h) {
      val v = y / (h - 1f)
      val profile = smooth(v / peak) * (1f - smooth((v - peak) / (1f - peak)))
      for (x in 0 until w) {
        var n = 0f; var amp = 0.55f; var cells = baseCells; var total = 0f
        repeat(4) {
          val f = cells / w.toFloat()
          n += amp * noise(x * f, y * f * 2f, cells)
          total += amp; amp *= 0.5f; cells *= 2
        }
        n /= total
        val a = (smooth((n - 0.28f) / 0.48f) * profile * density * 255f).toInt().coerceIn(0, 255)
        px[y * w + x] = (a shl 24) or color
      }
    }
    return Img(w, h, px)
  }

  /**
   * Gradación cinemática en Oklab (Björn Ottosson, 2020): morados con menos croma y
   * girados hacia violeta-azul, cian algo apagado, verde más claro, hombro de altas luces.
   * Se precalcula en una tabla 3D de 33³ que el launcher también usa para los colores
   * animados (nubes, sol, agua, portal).
   */
  object Grade {
    private const val N = 33
    private val lut: IntArray by lazy {
      IntArray(N * N * N) { i ->
        val b = i % N; val g = (i / N) % N; val r = i / (N * N)
        exact(r / (N - 1f), g / (N - 1f), b / (N - 1f))
      }
    }

    fun lutBytes(): ByteArray {
      val out = ByteArray(N * N * N * 3)
      lut.forEachIndexed { i, c ->
        out[i * 3] = (c shr 16).toByte(); out[i * 3 + 1] = (c shr 8).toByte(); out[i * 3 + 2] = c.toByte()
      }
      return out
    }

    fun argb(c: Int): Int {
      val fr = ((c shr 16) and 0xFF) * (N - 1) / 255f
      val fg = ((c shr 8) and 0xFF) * (N - 1) / 255f
      val fb = (c and 0xFF) * (N - 1) / 255f
      val r0 = min(fr.toInt(), N - 2); val g0 = min(fg.toInt(), N - 2); val b0 = min(fb.toInt(), N - 2)
      val tr = fr - r0; val tg = fg - g0; val tb = fb - b0
      var or = 0f; var og = 0f; var ob = 0f
      for (corner in 0 until 8) {
        val dr = corner and 1; val dg = (corner shr 1) and 1; val db = (corner shr 2) and 1
        val wgt = (if (dr == 1) tr else 1f - tr) * (if (dg == 1) tg else 1f - tg) * (if (db == 1) tb else 1f - tb)
        if (wgt == 0f) continue
        val v = lut[((r0 + dr) * N + (g0 + dg)) * N + (b0 + db)]
        or += wgt * ((v shr 16) and 0xFF); og += wgt * ((v shr 8) and 0xFF); ob += wgt * (v and 0xFF)
      }
      return (c and -0x1000000) or ((or + 0.5f).toInt() shl 16) or ((og + 0.5f).toInt() shl 8) or (ob + 0.5f).toInt()
    }

    private fun hueDistance(a: Float, b: Float): Float {
      val d = abs(a - b)
      return min(d, 360f - d)
    }

    private fun step(e0: Float, e1: Float, x: Float): Float {
      val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
      return t * t * (3f - 2f * t)
    }

    private fun exact(sr: Float, sg: Float, sb: Float): Int {
      val r = sr.pow(2.2f); val g = sg.pow(2.2f); val b = sb.pow(2.2f)
      val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
      val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
      val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
      var lightness = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
      val oa = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
      val ob = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
      var chroma = sqrt(oa * oa + ob * ob)
      var hue = (atan2(ob, oa) * 180f / PI.toFloat()).let { if (it < 0f) it + 360f else it }

      val wp = 1f - step(25f, 55f, hueDistance(hue, 310f))
      chroma *= 1f + (0.96f - 1f) * wp
      val wo = 1f - step(25f, 55f, hueDistance(hue, 45f))
      chroma *= 1f + (1.16f - 1f) * wo
      val wg = 1f - step(18f, 42f, hueDistance(hue, 125f))
      lightness += 0.035f * wg
      hue -= 5f * wg
      chroma *= 1f + (1.10f - 1f) * wg

      // Curva fílmica S suave + split-toning Golden Hour (sombras índigo profundas, altas luces miel/ámbar).
      val shadowT = 1f - step(0.10f, 0.34f, lightness)
      val midWarmT = step(0.35f, 0.78f, lightness)
      lightness -= 0.018f * shadowT
      lightness += 0.025f * step(0.38f, 0.68f, lightness) * (1f - step(0.75f, 0.95f, lightness))
      if (lightness > 0.86f) lightness = 0.86f + (lightness - 0.86f) * 0.72f

      val hr = hue * PI.toFloat() / 180f
      val a2 = chroma * cos(hr) + 0.014f * midWarmT + 0.004f * shadowT
      val b2 = chroma * sin(hr) + 0.024f * midWarmT - 0.016f * shadowT
      val l2 = (lightness + 0.3963377774f * a2 + 0.2158037573f * b2).let { it * it * it }
      val m2 = (lightness - 0.1055613458f * a2 - 0.0638541728f * b2).let { it * it * it }
      val s2 = (lightness - 0.0894841775f * a2 - 1.2914855480f * b2).let { it * it * it }
      fun enc(v: Float) = (v.coerceIn(0f, 1f).pow(1f / 2.2f) * 255f + 0.5f).toInt()
      val rr = enc(4.0767416621f * l2 - 3.3077115913f * m2 + 0.2309699292f * s2)
      val gg = enc(-1.2684380046f * l2 + 2.6097574011f * m2 - 0.3413193965f * s2)
      val bb = enc(-0.0041960863f * l2 - 0.7034186147f * m2 + 1.7076147010f * s2)
      return (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
    }
  }
}

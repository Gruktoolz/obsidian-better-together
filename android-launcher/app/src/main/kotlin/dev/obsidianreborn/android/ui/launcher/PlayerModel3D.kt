package dev.obsidianreborn.android.ui.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.obsidian.uikit.ObsidianColors
import dev.obsidian.uikit.ObsidianType
import org.json.JSONObject
import java.io.InputStreamReader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Representa una animación procedural del jugador compatible con las fórmulas del motor Obsidian.
 */
enum class Player3DAnimation(val displayName: String) {
  IDLE("Reposo"),
  WAVE("Saludar"),
  CLAP("Aplaudir"),
  CHEER("Celebrar"),
  DANCE("Bailar"),
  ZOMBIE("Zombi"),
  SNEAK("Agacharse"),
  WALK("Caminar"),
}

/**
 * Vértice 3D con coordenadas espaciales (x, y, z) y coordenadas UV normalizadas [0, 1].
 */
data class Vertex3D(
  val x: Float,
  val y: Float,
  val z: Float,
  val u: Float,
  val v: Float,
)

/**
 * Cuadrilátero 3D compuesto por 4 vértices coplanares en el modelo.
 */
data class Quad3D(
  val v0: Vertex3D,
  val v1: Vertex3D,
  val v2: Vertex3D,
  val v3: Vertex3D,
  val isOverlay: Boolean = false,
)

/**
 * Pieza o articulación del modelo Minecraft (Cabeza, Torso, Extremidades y sus Overlays).
 */
data class ModelPart3D(
  val name: String,
  val pivotX: Float,
  val pivotY: Float,
  val pivotZ: Float,
  val quads: List<Quad3D>,
  val children: List<ModelPart3D>,
  val isOverlay: Boolean = false,
  val hasBounds: Boolean = false,
  val localCenterX: Float = 0f,
  val localCenterY: Float = 0f,
  val localCenterZ: Float = 0f,
  val halfX: Float = 0f,
  val halfY: Float = 0f,
  val halfZ: Float = 0f,
)

/**
 * Transformación articular (rotaciones en radianes y traslaciones en vóxeles del modelo).
 */
data class PoseTransform(
  val rx: Float = 0f,
  val ry: Float = 0f,
  val rz: Float = 0f,
  val tx: Float = 0f,
  val ty: Float = 0f,
  val tz: Float = 0f,
)

/**
 * Matriz 4x4 ligera para transformaciones tridimensionales en columna-mayor (OpenGL / glam standard).
 */
class Mat4 {
  val m = FloatArray(16)

  init {
    identity()
  }

  fun identity(): Mat4 {
    for (i in 0 until 16) m[i] = 0f
    m[0] = 1f
    m[5] = 1f
    m[10] = 1f
    m[15] = 1f
    return this
  }

  fun copyFrom(other: Mat4): Mat4 {
    System.arraycopy(other.m, 0, m, 0, 16)
    return this
  }

  fun clone(): Mat4 = Mat4().copyFrom(this)

  fun translate(tx: Float, ty: Float, tz: Float): Mat4 {
    val temp = Mat4()
    temp.m[12] = tx
    temp.m[13] = ty
    temp.m[14] = tz
    return multiply(temp)
  }

  /**
   * Rotación en orden de Euler ZYX (equivalente a glam::EulerRot::ZYX de Obsidian anim.rs).
   */
  fun rotateEulerZYX(rz: Float, ry: Float, rx: Float): Mat4 {
    val cz = cos(rz)
    val sz = sin(rz)
    val cy = cos(ry)
    val sy = sin(ry)
    val cx = cos(rx)
    val sx = sin(rx)

    val r = Mat4()
    r.m[0] = cz * cy
    r.m[1] = sz * cy
    r.m[2] = -sy
    r.m[3] = 0f

    r.m[4] = cz * sy * sx - sz * cx
    r.m[5] = sz * sy * sx + cz * cx
    r.m[6] = cy * sx
    r.m[7] = 0f

    r.m[8] = cz * sy * cx + sz * sx
    r.m[9] = sz * sy * cx - cz * sx
    r.m[10] = cy * cx
    r.m[11] = 0f

    r.m[12] = 0f
    r.m[13] = 0f
    r.m[14] = 0f
    r.m[15] = 1f

    return multiply(r)
  }

  fun multiply(rhs: Mat4): Mat4 {
    val r = FloatArray(16)
    for (col in 0 until 4) {
      for (row in 0 until 4) {
        var sum = 0f
        for (k in 0 until 4) {
          sum += m[k * 4 + row] * rhs.m[col * 4 + k]
        }
        r[col * 4 + row] = sum
      }
    }
    System.arraycopy(r, 0, m, 0, 16)
    return this
  }

  fun transformPoint(x: Float, y: Float, z: Float, out: FloatArray, offset: Int = 0) {
    out[offset] = m[0] * x + m[4] * y + m[8] * z + m[12]
    out[offset + 1] = m[1] * x + m[5] * y + m[9] * z + m[13]
    out[offset + 2] = m[2] * x + m[6] * y + m[10] * z + m[14]
  }
}

/**
 * Cuadrilátero proyectado en el espacio de pantalla con información de profundidad y luz.
 */
private data class ProjectedQuad(
  val x0: Float, val y0: Float,
  val x1: Float, val y1: Float,
  val x2: Float, val y2: Float,
  val x3: Float, val y3: Float,
  val u0: Float, val v0: Float,
  val u1: Float, val v1: Float,
  val u2: Float, val v2: Float,
  val u3: Float, val v3: Float,
  val depth: Float,
  val isFrontFacing: Boolean,
  val isOverlay: Boolean,
  val lightingColor: Int,
  /** Proyección del cuadrilátero sobre el suelo según el sol (x0,y0..x3,y3), o null. */
  val shadow: FloatArray?,
)

// --- Luz de la escena: atardecer Golden Hour -----------------------------------------------
// Ejes del modelo: +x derecha de pantalla, −y arriba, +z alejándose de la cámara.
// El sol está bajo, detrás del personaje y a la izquierda de la pantalla.
private const val SUN_TO_X = -0.66f
private const val SUN_TO_Y = -0.32f
private const val SUN_TO_Z = 0.68f
// Constantes para el respaldo por vértice en Android 8–12 (API < 33).
private const val FALLBACK_LIGHT_R = 1.05f
private const val FALLBACK_LIGHT_G = 0.68f
private const val FALLBACK_LIGHT_B = 0.34f
private const val FALLBACK_AMBIENT_R = 0.42f
private const val FALLBACK_AMBIENT_G = 0.40f
private const val FALLBACK_AMBIENT_B = 0.44f
private const val FALLBACK_SKY_R = 0.38f
private const val FALLBACK_SKY_G = 0.40f
private const val FALLBACK_SKY_B = 0.50f

// --- Sombra propia ------------------------------------------------------------------------
// Plano del suelo bajo los pies (unidades del modelo tras el pivote raíz) y dirección en la
// que viaja la luz para la sombra: alargada hacia la cámara y a la derecha.
private const val GROUND_Y = 16f
private const val SHADOW_DIR_X = 0.56f
private const val SHADOW_DIR_Y = 0.52f
private const val SHADOW_DIR_Z = -0.65f
// Inclinación aparente del suelo de la escena (la cámara del fondo lo ve desde arriba).
private const val GROUND_TILT = 0.32f
private const val SHADOW_ALPHA = 0.58f
private const val SHADOW_COLOR = 0xFF1C1022.toInt()

/**
 * Cargador y gestor del modelo 3D canónico de Minecraft extraído del motor Obsidian.
 */
object Minecraft3DModelLoader {
  private var cachedModelSteve: ModelPart3D? = null
  private var cachedModelAlex: ModelPart3D? = null

  fun getPlayerModel(context: Context, isSlim: Boolean = false): ModelPart3D {
    if (isSlim && cachedModelAlex != null) return cachedModelAlex!!
    if (!isSlim && cachedModelSteve != null) return cachedModelSteve!!

    val model = loadModelFromJson(context, isSlim)
    if (isSlim) cachedModelAlex = model else cachedModelSteve = model
    return model
  }

  private fun loadModelFromJson(context: Context, isSlim: Boolean): ModelPart3D {
    return try {
      val assetPath = "models/player_models.json"
      val stream = context.assets.open(assetPath)
      val reader = InputStreamReader(stream)
      val jsonStr = reader.readText()
      reader.close()
      stream.close()

      val rootJson = JSONObject(jsonStr)
      val modelKey = if (isSlim) "player_slim" else "player"
      val modelJson = rootJson.getJSONObject(modelKey)

      parsePart("root", modelJson, isOverlay = false)
    } catch (_: Exception) {
      buildFallbackPlayerModel(isSlim)
    }
  }

  private fun parsePart(name: String, json: JSONObject, isOverlay: Boolean): ModelPart3D {
    val poseArr = json.optJSONArray("pose")
    val px = poseArr?.optDouble(0, 0.0)?.toFloat() ?: 0f
    val py = poseArr?.optDouble(1, 0.0)?.toFloat() ?: 0f
    val pz = poseArr?.optDouble(2, 0.0)?.toFloat() ?: 0f

    val polyArr = json.optJSONArray("polygons")
    val quads = mutableListOf<Quad3D>()
    if (polyArr != null) {
      for (i in 0 until polyArr.length()) {
        val qArr = polyArr.optJSONArray(i) ?: continue
        if (qArr.length() >= 4) {
          val v0 = parseVertex(qArr.getJSONArray(0))
          val v1 = parseVertex(qArr.getJSONArray(1))
          val v2 = parseVertex(qArr.getJSONArray(2))
          val v3 = parseVertex(qArr.getJSONArray(3))
          quads.add(Quad3D(v0, v1, v2, v3, isOverlay = isOverlay))
        }
      }
    }

    val children = mutableListOf<ModelPart3D>()
    val childObj = json.optJSONObject("children")
    if (childObj != null) {
      val keys = childObj.keys()
      while (keys.hasNext()) {
        val cName = keys.next()
        val cJson = childObj.getJSONObject(cName)
        val childIsOverlay = cName in listOf("hat", "jacket", "right_sleeve", "left_sleeve", "right_pants", "left_pants")
        children.add(parsePart(cName, cJson, isOverlay = childIsOverlay))
      }
    }

    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var minZ = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var maxZ = -Float.MAX_VALUE
    for (q in quads) {
      val vs = arrayOf(q.v0, q.v1, q.v2, q.v3)
      for (v in vs) {
        if (v.x < minX) minX = v.x; if (v.x > maxX) maxX = v.x
        if (v.y < minY) minY = v.y; if (v.y > maxY) maxY = v.y
        if (v.z < minZ) minZ = v.z; if (v.z > maxZ) maxZ = v.z
      }
    }
    val hasBounds = quads.isNotEmpty() && maxX > minX && maxY > minY && maxZ > minZ

    return ModelPart3D(
      name = name,
      pivotX = px,
      pivotY = py,
      pivotZ = pz,
      quads = quads,
      children = children,
      isOverlay = isOverlay,
      hasBounds = hasBounds,
      localCenterX = if (hasBounds) (minX + maxX) * 0.5f else 0f,
      localCenterY = if (hasBounds) (minY + maxY) * 0.5f else 0f,
      localCenterZ = if (hasBounds) (minZ + maxZ) * 0.5f else 0f,
      halfX = if (hasBounds) (maxX - minX) * 0.5f else 0f,
      halfY = if (hasBounds) (maxY - minY) * 0.5f else 0f,
      halfZ = if (hasBounds) (maxZ - minZ) * 0.5f else 0f,
    )
  }

  private fun parseVertex(arr: org.json.JSONArray): Vertex3D {
    return Vertex3D(
      x = arr.optDouble(0, 0.0).toFloat(),
      y = arr.optDouble(1, 0.0).toFloat(),
      z = arr.optDouble(2, 0.0).toFloat(),
      u = arr.optDouble(3, 0.0).toFloat(),
      v = arr.optDouble(4, 0.0).toFloat(),
    )
  }

  private fun buildFallbackPlayerModel(isSlim: Boolean): ModelPart3D {
    return ModelPart3D("root", 0f, 0f, 0f, emptyList(), emptyList())
  }
}

/**
 * Componente interactivo de alta fidelidad que renderiza el personaje de Minecraft
 * en auténtico 3D con perspectiva, iluminación difusa direccional, texturizado
 * con las capas de la skin y animaciones del motor Obsidian sin separación articular.
 */
@Composable
fun Minecraft3DPlayer(
  skinBitmap: Bitmap,
  modifier: Modifier = Modifier,
  isSlim: Boolean = false,
  activeAnimation: Player3DAnimation = Player3DAnimation.IDLE,
  lookTarget: PlayerLookTarget? = null,
  isActive: Boolean = true,
  onCharacterTapped: () -> Unit = {},
  onRadialOpenChanged: (Boolean) -> Unit = {},
  onEmoteSelected: (Player3DAnimation) -> Unit = {},
) {
  val context = LocalContext.current
  val haptic = LocalHapticFeedback.current
  val density = LocalDensity.current
  val model = remember(isSlim) { Minecraft3DModelLoader.getPlayerModel(context, isSlim) }

  val motion = remember { PlayerMotion() }
  val bounds = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
  var timeSeconds by remember { mutableFloatStateOf(0f) }
  var radialOpen by remember { mutableStateOf(false) }
  var selectedSector by remember { mutableIntStateOf(-1) }
  val lastTapAtState = remember { longArrayOf(0L) }
  val powerSave by dev.obsidianreborn.android.ui.background.rememberPowerSaveMode()
  val idleFps by androidx.compose.runtime.rememberUpdatedState(
    dev.obsidianreborn.android.ui.background.backgroundFps(powerSave),
  )

  // Fuera de pantalla no anima. En reposo va al ritmo del fondo; con el dedo encima o
  // girando por inercia, a la frecuencia completa de la pantalla.
  LaunchedEffect(isActive) {
    if (!isActive) return@LaunchedEffect
    val pacer = dev.obsidianreborn.android.ui.background.FramePacer()
    while (true) {
      withFrameNanos { frameTimeNanos ->
        val look = lookTarget?.rootPosition
        val fps = if (look != null || motion.isMoving) {
          dev.obsidianreborn.android.ui.background.FramePacer.FULL_RATE
        } else {
          idleFps
        }
        val dt = pacer.advance(frameTimeNanos, fps)
        if (dt < 0f) return@withFrameNanos
        motion.step(dt, look, bounds[0])
        timeSeconds += dt
      }
    }
  }

  val shadowBuffers = remember { ShadowBuffers() }
  val partBoxes = remember { PartBoxBuffer() }
  val pixelRenderer = remember(skinBitmap) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      PlayerPixelRenderer.createOrNull(skinBitmap)
    } else {
      null
    }
  }

  // Respaldo de textura para Android 8–12 (API < 33) o dispositivos sin RuntimeShader.
  val paint = remember(skinBitmap) {
    Paint().apply {
      color = 0xFFFFFFFF.toInt()
      shader = BitmapShader(skinBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
      isFilterBitmap = false
      isAntiAlias = false
      isDither = false
    }
  }

  val radialDeadzonePx = with(density) { 26.dp.toPx() }

  Box(modifier = modifier) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .onGloballyPositioned { bounds[0] = it.boundsInRoot() }
        .pointerInput(Unit) {
          // Gesto unificado sobre el personaje:
          // - Toque rápido (<240ms): reacción / saludo (doble toque centra).
          // - Arrastre antes de 240ms: girar el modelo 3D.
          // - Mantener presionado 240ms: abre la rueda radial de gestos para deslizar en círculo.
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val slop = viewConfiguration.touchSlop
            var mode = 0 // 0=decidiendo, 1=giro, 2=rueda radial
            val startTime = down.uptimeMillis
            var lastPos = down.position
            var lastTime = down.uptimeMillis

            while (mode == 0) {
              val elapsed = android.os.SystemClock.uptimeMillis() - startTime
              val remaining = (240L - elapsed).coerceAtLeast(1L)
              val event = withTimeoutOrNull(remaining) { awaitPointerEvent() }
              if (event == null) {
                mode = 2
                radialOpen = true
                selectedSector = -1
                onRadialOpenChanged(true)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                break
              }
              val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
              if (change == null || !change.pressed) {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastTapAtState[0] < 280L) {
                  motion.reset()
                  lastTapAtState[0] = 0L
                } else {
                  onCharacterTapped()
                  lastTapAtState[0] = now
                }
                return@awaitEachGesture
              }
              if ((change.position - down.position).getDistance() > slop) {
                mode = 1
                motion.beginDrag()
                val dtMs = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                motion.drag(change.position.x - lastPos.x, dtMs / 1000f)
                lastPos = change.position
                lastTime = change.uptimeMillis
                change.consume()
              }
            }

            if (mode == 1) {
              while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                if (change == null || !change.pressed) {
                  motion.endDrag()
                  break
                }
                val dtMs = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                motion.drag(change.position.x - lastPos.x, dtMs / 1000f)
                lastPos = change.position
                lastTime = change.uptimeMillis
                change.consume()
              }
            } else if (mode == 2) {
              val wheelCenterX = size.width * 0.5f
              val wheelCenterY = size.height * 0.5f
              try {
                while (true) {
                  val event = awaitPointerEvent()
                  val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                  if (change == null || !change.pressed) {
                    if (selectedSector in Player3DAnimation.entries.indices) {
                      onEmoteSelected(Player3DAnimation.entries[selectedSector])
                    }
                    break
                  }
                  change.consume()
                  val dx = change.position.x - wheelCenterX
                  val dy = change.position.y - wheelCenterY
                  val dist = hypot(dx, dy)
                  val nextSector = if (dist > radialDeadzonePx) {
                    val angle = atan2(dy.toDouble(), dx.toDouble())
                    val norm = ((angle + PI / 2.0 + PI / 8.0) % (2.0 * PI) + 2.0 * PI) % (2.0 * PI)
                    (norm / (2.0 * PI) * 8.0).toInt().coerceIn(0, 7)
                  } else {
                    -1
                  }
                  if (nextSector != selectedSector) {
                    selectedSector = nextSector
                    if (nextSector >= 0) {
                      haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                  }
                }
              } finally {
                radialOpen = false
                selectedSector = -1
                onRadialOpenChanged(false)
              }
            }
          }
        }
        .drawWithContent {
          drawContent()

        val canvas = drawContext.canvas.nativeCanvas
        val viewWidth = size.width
        val viewHeight = size.height

        if (viewWidth <= 0 || viewHeight <= 0) return@drawWithContent

        // Matriz de vista global
        val centerX = viewWidth / 2f
        val centerY = viewHeight / 2f

        // Escala del modelo: el personaje mide 32 unidades de altura (-8 a +24)
        val modelScale = (viewHeight * 0.72f) / 32f

        // Lista de cuadriláteros proyectados para sombra al suelo y respaldo API < 33.
        val projectedQuads = mutableListOf<ProjectedQuad>()
        partBoxes.reset()

        val worldMatrix = Mat4()
        worldMatrix.rotateEulerZYX(0f, Math.toRadians(motion.bodyYaw.toDouble()).toFloat(), 0f)

        // Recorre y transforma jerárquicamente las piezas
        renderPartRecursive(
          part = model,
          parentMatrix = worldMatrix,
          time = timeSeconds,
          anim = activeAnimation,
          modelScale = modelScale,
          centerX = centerX,
          centerY = centerY,
          outQuads = projectedQuads,
          outBoxes = partBoxes,
          headYawRad = Math.toRadians(motion.headYaw.toDouble()).toFloat(),
          headPitchRad = Math.toRadians(motion.headPitch.toDouble()).toFloat(),
        )

        drawSelfShadow(canvas, projectedQuads, shadowBuffers)

        if (pixelRenderer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && partBoxes.isReady) {
          pixelRenderer.draw(
            canvas = canvas,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            centerX = centerX,
            centerY = centerY,
            modelScale = modelScale,
            isSlim = isSlim,
            skinWidth = skinBitmap.width.toFloat(),
            skinHeight = skinBitmap.height.toFloat(),
            boxes = partBoxes,
          )
        } else {
          // Respaldo limpio por vértice para Android 8–12 (API < 33).
          projectedQuads.sortByDescending { it.depth }

          val vertBuffer = FloatArray(8)
          val texBuffer = FloatArray(8)
          val colorBuffer = IntArray(4)
          val indexBuffer = shortArrayOf(0, 1, 2, 0, 2, 3)

          val skinW = skinBitmap.width.toFloat()
          val skinH = skinBitmap.height.toFloat()

          for (q in projectedQuads) {
            if (!q.isFrontFacing) {
              continue
            }

            vertBuffer[0] = q.x0; vertBuffer[1] = q.y0
            vertBuffer[2] = q.x1; vertBuffer[3] = q.y1
            vertBuffer[4] = q.x2; vertBuffer[5] = q.y2
            vertBuffer[6] = q.x3; vertBuffer[7] = q.y3

            texBuffer[0] = q.u0 * skinW; texBuffer[1] = q.v0 * skinH
            texBuffer[2] = q.u1 * skinW; texBuffer[3] = q.v1 * skinH
            texBuffer[4] = q.u2 * skinW; texBuffer[5] = q.v2 * skinH
            texBuffer[6] = q.u3 * skinW; texBuffer[7] = q.v3 * skinH

            colorBuffer[0] = q.lightingColor
            colorBuffer[1] = q.lightingColor
            colorBuffer[2] = q.lightingColor
            colorBuffer[3] = q.lightingColor

            canvas.drawVertices(
              Canvas.VertexMode.TRIANGLES,
              8,
              vertBuffer,
              0,
              texBuffer,
              0,
              colorBuffer,
              0,
              indexBuffer,
              0,
              6,
              paint,
            )
          }
        }
      }
    )

    if (radialOpen) {
      RadialEmoteWheel(
        selectedSector = selectedSector,
        modifier = Modifier
          .align(Alignment.Center)
          .requiredSize(256.dp),
      )
    }
  }
}

/**
 * Transforma recursivamente una pieza del modelo aplicando animación procedural y proyectándola a 2D.
 */
private fun renderPartRecursive(
  part: ModelPart3D,
  parentMatrix: Mat4,
  time: Float,
  anim: Player3DAnimation,
  modelScale: Float,
  centerX: Float,
  centerY: Float,
  outQuads: MutableList<ProjectedQuad>,
  outBoxes: PartBoxBuffer,
  headYawRad: Float = 0f,
  headPitchRad: Float = 0f,
) {
  val localMatrix = parentMatrix.clone()

  // 1. Obtiene animación y traslación articular anatómica
  val pose = getPartAnimationTransform(part.name, time, anim)

  // 2. Aplica la traslación del pivote base de la pieza y su offset de animación
  val pivotYAdjusted = if (part.name == "root") -8f else part.pivotY
  localMatrix.translate(part.pivotX + pose.tx, pivotYAdjusted + pose.ty, part.pivotZ + pose.tz)

  // 3. Aplica rotación articular Euler ZYX
  // Para los brazos, el pivote anatómico del hombro se encuentra en y = -2.0f;
  // trasladar a este centro antes de rotar previene desprendimientos articulares del torso.
  // La cabeza recibe su giro y cabeceo de PlayerMotion (mirada suavizada hacia la cámara o
  // hacia el dedo). El sombrero es hijo de la cabeza y la sigue.
  val isArm = part.name in listOf("right_arm", "left_arm", "right_sleeve", "left_sleeve")
  val isHead = part.name == "head"
  val totalRx = pose.rx + if (isHead) headPitchRad else 0f
  val totalRy = pose.ry + if (isHead) headYawRad else 0f

  if (totalRx != 0f || totalRy != 0f || pose.rz != 0f) {
    if (isArm) {
      localMatrix.translate(0f, -2f, 0f)
      localMatrix.rotateEulerZYX(pose.rz, totalRy, totalRx)
      localMatrix.translate(0f, 2f, 0f)
    } else {
      localMatrix.rotateEulerZYX(pose.rz, totalRy, totalRx)
    }
  }

  // Registra el bloque orientado de esta pieza base para la iluminación por píxel.
  outBoxes.recordIfBasePart(part, localMatrix)

  // 4. Proyecta los cuadriláteros de esta pieza
  val p0 = FloatArray(3)
  val p1 = FloatArray(3)
  val p2 = FloatArray(3)
  val p3 = FloatArray(3)

    // Distancia focal y perspectiva teleobjetivo libre de distorsión angular
    val cameraDist = 80f
    val fov = 80f

    for (q in part.quads) {
      localMatrix.transformPoint(q.v0.x, q.v0.y, q.v0.z, p0)
      localMatrix.transformPoint(q.v1.x, q.v1.y, q.v1.z, p1)
      localMatrix.transformPoint(q.v2.x, q.v2.y, q.v2.z, p2)
      localMatrix.transformPoint(q.v3.x, q.v3.y, q.v3.z, p3)

      // Cálculo del vector normal del cuadrilátero
      val e1x = p1[0] - p0[0]
      val e1y = p1[1] - p0[1]
      val e1z = p1[2] - p0[2]

      val e2x = p2[0] - p0[0]
      val e2y = p2[1] - p0[1]
      val e2z = p2[2] - p0[2]

      var nx = e1y * e2z - e1z * e2y
      var ny = e1z * e2x - e1x * e2z
      var nz = e1x * e2y - e1y * e2x
      val nLen = sqrt(nx * nx + ny * ny + nz * nz)
      if (nLen > 0.0001f) {
        nx /= nLen; ny /= nLen; nz /= nLen
      }

      // Luz equilibrada de respaldo (API < 33) en espacio lineal convertido a sRGB.
      val sunDot = maxOf(0f, nx * SUN_TO_X + ny * SUN_TO_Y + nz * SUN_TO_Z)
      val up = ((-ny * 0.5f) + 0.5f).coerceIn(0f, 1f)
      val front = ((-nz * 0.5f) + 0.5f).coerceIn(0f, 1f)
      val jointOcclusion = when (part.name) {
        "body", "jacket" -> if (ny < -0.5f) 0.72f else 0.96f
        else -> 1.0f
      }
      val fill = (0.45f + 0.55f * front) * jointOcclusion
      val linR = (FALLBACK_AMBIENT_R * fill + FALLBACK_SKY_R * (0.28f + up * 0.25f) + FALLBACK_LIGHT_R * sunDot)
      val linG = (FALLBACK_AMBIENT_G * fill + FALLBACK_SKY_G * (0.28f + up * 0.25f) + FALLBACK_LIGHT_G * sunDot)
      val linB = (FALLBACK_AMBIENT_B * fill + FALLBACK_SKY_B * (0.28f + up * 0.25f) + FALLBACK_LIGHT_B * sunDot)
      val lightR = (linR / (1f + linR * 0.18f)).coerceIn(0f, 1f).pow(1f / 2.2f)
      val lightG = (linG / (1f + linG * 0.18f)).coerceIn(0f, 1f).pow(1f / 2.2f)
      val lightB = (linB / (1f + linB * 0.18f)).coerceIn(0f, 1f).pow(1f / 2.2f)
      val rVal = (255 * lightR).toInt()
      val gVal = (255 * lightG).toInt()
      val bVal = (255 * lightB).toInt()
      val lightingColor = (0xFF shl 24) or (rVal shl 16) or (gVal shl 8) or bVal

    // Proyección de perspectiva 3D
    val z0 = p0[2] + cameraDist
    val z1 = p1[2] + cameraDist
    val z2 = p2[2] + cameraDist
    val z3 = p3[2] + cameraDist

    val f0 = (fov / z0).coerceIn(0.5f, 2.0f)
    val f1 = (fov / z1).coerceIn(0.5f, 2.0f)
    val f2 = (fov / z2).coerceIn(0.5f, 2.0f)
    val f3 = (fov / z3).coerceIn(0.5f, 2.0f)

    val sx0 = centerX + p0[0] * modelScale * f0
    val sy0 = centerY + p0[1] * modelScale * f0

    val sx1 = centerX + p1[0] * modelScale * f1
    val sy1 = centerY + p1[1] * modelScale * f1

    val sx2 = centerX + p2[0] * modelScale * f2
    val sy2 = centerY + p2[1] * modelScale * f2

    val sx3 = centerX + p3[0] * modelScale * f3
    val sy3 = centerY + p3[1] * modelScale * f3

    // Producto cruz 2D en espacio de pantalla: determina con exactitud si la cara apunta a la cámara
    val cross2D = (sx1 - sx0) * (sy2 - sy0) - (sy1 - sy0) * (sx2 - sx0)
    val isFront = cross2D < 0f

    // Sombra propia: cada vértice viaja con la luz hasta el plano del suelo y se ve con la
    // inclinación del suelo del fondo. Sólo la caja base (la capa exterior la duplicaría).
    val shadow = if (q.isOverlay) null else {
      val groundScreenY = centerY + GROUND_Y * modelScale
      val out = FloatArray(8)
      val pts = arrayOf(p0, p1, p2, p3)
      for (k in 0 until 4) {
        val pt = pts[k]
        val t = ((GROUND_Y - pt[1]) / SHADOW_DIR_Y).coerceAtLeast(0f)
        val gx = pt[0] + SHADOW_DIR_X * t
        val gz = pt[2] + SHADOW_DIR_Z * t
        out[k * 2] = centerX + gx * modelScale
        out[k * 2 + 1] = groundScreenY - gz * modelScale * GROUND_TILT
      }
      out
    }

    val avgDepth = (p0[2] + p1[2] + p2[2] + p3[2]) / 4f
    val effectiveDepth = if (q.isOverlay) avgDepth - 0.08f else avgDepth

    outQuads.add(
      ProjectedQuad(
        x0 = sx0, y0 = sy0,
        x1 = sx1, y1 = sy1,
        x2 = sx2, y2 = sy2,
        x3 = sx3, y3 = sy3,
        u0 = q.v0.u, v0 = q.v0.v,
        u1 = q.v1.u, v1 = q.v1.v,
        u2 = q.v2.u, v2 = q.v2.v,
        u3 = q.v3.u, v3 = q.v3.v,
        depth = effectiveDepth,
        isFrontFacing = isFront,
        isOverlay = q.isOverlay,
        lightingColor = lightingColor,
        shadow = shadow,
      )
    )
  }

  // 5. Procesa recursivamente las partes hijas (ej. hat, jacket, sleeves, pants)
  for (child in part.children) {
    renderPartRecursive(
      part = child,
      parentMatrix = localMatrix,
      time = time,
      anim = anim,
      modelScale = modelScale,
      centerX = centerX,
      centerY = centerY,
      outQuads = outQuads,
      outBoxes = outBoxes,
      headYawRad = headYawRad,
      headPitchRad = headPitchRad,
    )
  }
}

/**
 * Calcula la rotación y traslación articular asegurando que las extremidades
 * permanezcan unidas anatómicamente al torso y cuello según las fórmulas de
 * `crates/obsidian-client/src/mobs/anim.rs` y HumanoidModel.
 */
private fun getPartAnimationTransform(name: String, time: Float, anim: Player3DAnimation): PoseTransform {
  return when (anim) {
    Player3DAnimation.IDLE -> {
      when (name) {
        "head" -> PoseTransform(
          rx = cos(time * 0.8f) * 0.03f,
          ry = sin(time * 0.45f) * 0.05f,
        )
        "body" -> PoseTransform(
          rx = sin(time * 1.6f) * 0.015f,
        )
        "right_arm" -> PoseTransform(
          rx = sin(time * 1.34f) * 0.04f,
          rz = cos(time * 1.8f) * 0.04f + 0.06f,
        )
        "left_arm" -> PoseTransform(
          rx = -sin(time * 1.34f) * 0.04f,
          rz = -cos(time * 1.8f) * 0.04f - 0.06f,
        )
        else -> PoseTransform()
      }
    }
    Player3DAnimation.WAVE -> {
      when (name) {
        "right_arm" -> PoseTransform(
          rx = -1.95f,
          ry = -0.22f,
          rz = -0.45f + sin(time * 5.5f) * 0.32f,
        )
        "left_arm" -> PoseTransform(
          rx = sin(time * 1.2f) * 0.03f,
          rz = -0.06f,
        )
        "head" -> PoseTransform(
          rx = -0.04f,
          rz = -0.08f,
        )
        else -> PoseTransform()
      }
    }
    Player3DAnimation.CLAP -> {
      val clapProgress = abs(sin(time * 6.5f)) * 0.22f
      when (name) {
        "right_arm" -> PoseTransform(rx = -1.15f, ry = -0.45f + clapProgress, rz = -0.12f)
        "left_arm" -> PoseTransform(rx = -1.15f, ry = 0.45f - clapProgress, rz = 0.12f)
        "head" -> PoseTransform(rx = 0.08f)
        else -> PoseTransform()
      }
    }
    Player3DAnimation.CHEER -> {
      val jump = -abs(sin(time * 6.0f)) * 1.8f
      when (name) {
        "root" -> PoseTransform(ty = jump)
        "right_arm" -> PoseTransform(rx = -2.5f, rz = -0.32f + sin(time * 6.0f) * 0.14f)
        "left_arm" -> PoseTransform(rx = -2.5f, rz = 0.32f - sin(time * 6.0f) * 0.14f)
        "head" -> PoseTransform(rx = -0.20f)
        else -> PoseTransform()
      }
    }
    Player3DAnimation.DANCE -> {
      val sway = sin(time * 4.8f) * 0.12f
      val step = sin(time * 4.8f) * 0.18f
      when (name) {
        "root" -> PoseTransform(tx = sway * 1.4f, rz = sway * 0.8f)
        "head" -> PoseTransform(rx = abs(sin(time * 4.8f)) * 0.06f, ry = sin(time * 2.4f) * 0.14f)
        "right_arm" -> PoseTransform(rx = cos(time * 4.8f) * 0.35f, rz = 0.35f + sin(time * 4.8f) * 0.18f)
        "left_arm" -> PoseTransform(rx = -cos(time * 4.8f) * 0.35f, rz = -0.35f - sin(time * 4.8f) * 0.18f)
        "right_leg" -> PoseTransform(rx = step)
        "left_leg" -> PoseTransform(rx = -step)
        else -> PoseTransform()
      }
    }
    Player3DAnimation.ZOMBIE -> {
      when (name) {
        "right_arm" -> PoseTransform(rx = -1.57f + sin(time * 1.6f) * 0.04f, ry = -0.08f)
        "left_arm" -> PoseTransform(rx = -1.57f + sin(time * 1.6f) * 0.04f, ry = 0.08f)
        "head" -> PoseTransform(rx = 0.12f)
        else -> PoseTransform()
      }
    }
    Player3DAnimation.SNEAK -> {
      when (name) {
        "body" -> PoseTransform(rx = 0.5f, ty = 2.0f)
        "head" -> PoseTransform(rx = 0.0f, ty = 2.6f)
        "right_arm" -> PoseTransform(rx = 0.4f, ty = 2.0f)
        "left_arm" -> PoseTransform(rx = 0.4f, ty = 2.0f)
        "right_leg" -> PoseTransform(rx = -0.05f, tz = 2.5f)
        "left_leg" -> PoseTransform(rx = -0.05f, tz = 2.5f)
        else -> PoseTransform()
      }
    }
    Player3DAnimation.WALK -> {
      val walkProgress = time * 4.8f
      when (name) {
        "root" -> PoseTransform(ty = abs(sin(walkProgress)) * 0.35f)
        "right_arm" -> PoseTransform(rx = cos(walkProgress) * 0.65f)
        "left_arm" -> PoseTransform(rx = -cos(walkProgress) * 0.65f)
        "right_leg" -> PoseTransform(rx = -cos(walkProgress) * 0.70f)
        "left_leg" -> PoseTransform(rx = cos(walkProgress) * 0.70f)
        "head" -> PoseTransform(ry = sin(walkProgress * 0.5f) * 0.04f)
        else -> PoseTransform()
      }
    }
  }
}

/** Búfer de cajas orientadas (OBB) de las 6 piezas base para el shader 3D por píxel. */
private class PartBoxBuffer {
  val centers = FloatArray(18)
  val axisX = FloatArray(18)
  val axisY = FloatArray(18)
  val axisZ = FloatArray(18)
  val halfSizes = FloatArray(18)
  private val populated = BooleanArray(6)

  val isReady: Boolean
    get() = populated[0] && populated[1] && populated[2] && populated[3] && populated[4] && populated[5]

  private val tmpCenter = FloatArray(3)

  fun reset() {
    populated.fill(false)
  }

  fun recordIfBasePart(part: ModelPart3D, m: Mat4) {
    val idx = when (part.name) {
      "head" -> 0
      "body" -> 1
      "right_arm" -> 2
      "left_arm" -> 3
      "right_leg" -> 4
      "left_leg" -> 5
      else -> return
    }
    if (!part.hasBounds) return
    m.transformPoint(part.localCenterX, part.localCenterY, part.localCenterZ, tmpCenter)
    val o = idx * 3
    centers[o] = tmpCenter[0]
    centers[o + 1] = tmpCenter[1]
    centers[o + 2] = tmpCenter[2]

    axisX[o] = m.m[0]; axisX[o + 1] = m.m[1]; axisX[o + 2] = m.m[2]
    axisY[o] = m.m[4]; axisY[o + 1] = m.m[5]; axisY[o + 2] = m.m[6]
    axisZ[o] = m.m[8]; axisZ[o + 1] = m.m[9]; axisZ[o + 2] = m.m[10]

    halfSizes[o] = part.halfX
    halfSizes[o + 1] = part.halfY
    halfSizes[o + 2] = part.halfZ
    populated[idx] = true
  }
}

/**
 * Renderizador 3D por píxel en GPU mediante AGSL (Android 13+, API 33+):
 * traza los 6 bloques y sus capas externas con textura pixel-art nítida,
 * sombras propias suaves entre piezas, oclusión ambiental en uniones y
 * reflejos finos en aristas 3D expuestas al sol, sin halo ni capas 2D.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class PlayerPixelRenderer private constructor(
  private val shader: RuntimeShader,
  skinBitmap: Bitmap,
) {
  private val paint = Paint().apply {
    isAntiAlias = false
    isFilterBitmap = false
    isDither = false
    shader = this@PlayerPixelRenderer.shader
  }

  init {
    val skinShader = BitmapShader(skinBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
      filterMode = BitmapShader.FILTER_MODE_NEAREST
    }
    shader.setInputShader("uSkin", skinShader)
  }

  fun draw(
    canvas: Canvas,
    viewWidth: Float,
    viewHeight: Float,
    centerX: Float,
    centerY: Float,
    modelScale: Float,
    isSlim: Boolean,
    skinWidth: Float,
    skinHeight: Float,
    boxes: PartBoxBuffer,
  ) {
    shader.setFloatUniform("uView", centerX, centerY, modelScale, if (isSlim) 1f else 0f)
    shader.setFloatUniform("uSkinSize", skinWidth, skinHeight)
    shader.setFloatUniform("uCenter", boxes.centers)
    shader.setFloatUniform("uAxisX", boxes.axisX)
    shader.setFloatUniform("uAxisY", boxes.axisY)
    shader.setFloatUniform("uAxisZ", boxes.axisZ)
    shader.setFloatUniform("uHalf", boxes.halfSizes)
    canvas.drawRect(0f, 0f, viewWidth, viewHeight, paint)
  }

  companion object {
    fun createOrNull(skinBitmap: Bitmap): PlayerPixelRenderer? {
      return runCatching {
        PlayerPixelRenderer(RuntimeShader(AGSL_SOURCE), skinBitmap)
      }.getOrNull()
    }

    private val AGSL_SOURCE = """
      uniform shader uSkin;
      uniform float4 uView;
      uniform float2 uSkinSize;
      uniform float3 uCenter[6];
      uniform float3 uAxisX[6];
      uniform float3 uAxisY[6];
      uniform float3 uAxisZ[6];
      uniform float3 uHalf[6];

      float3 toLocal(float3 p, float3 c, float3 ax, float3 ay, float3 az) {
        float3 d = p - c;
        return float3(dot(d, ax), dot(d, ay), dot(d, az));
      }

      float3 toWorld(float3 v, float3 ax, float3 ay, float3 az) {
        return v.x * ax + v.y * ay + v.z * az;
      }

      float sdBox(float3 p, float3 b) {
        float3 q = abs(p) - b;
        return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0);
      }

      float4 intersectOBB(
        float3 ro, float3 rd,
        float3 c, float3 ax, float3 ay, float3 az, float3 h
      ) {
        float3 oc = ro - c;
        float3 roL = float3(dot(oc, ax), dot(oc, ay), dot(oc, az));
        float3 rdL = float3(dot(rd, ax), dot(rd, ay), dot(rd, az));
        float3 invRd = float3(
          abs(rdL.x) > 1e-6 ? 1.0 / rdL.x : 1e6,
          abs(rdL.y) > 1e-6 ? 1.0 / rdL.y : 1e6,
          abs(rdL.z) > 1e-6 ? 1.0 / rdL.z : 1e6
        );
        float3 t0 = (-h - roL) * invRd;
        float3 t1 = (h - roL) * invRd;
        float3 tSm = min(t0, t1);
        float3 tLg = max(t0, t1);
        float tNear = max(max(tSm.x, tSm.y), tSm.z);
        float tFar  = min(min(tLg.x, tLg.y), tLg.z);
        if (tFar < max(tNear, 0.0) || tNear <= 0.0) {
          return float4(-1.0, 0.0, 0.0, 0.0);
        }
        float3 nL = float3(0.0);
        if (tSm.x >= tSm.y && tSm.x >= tSm.z) {
          nL.x = rdL.x > 0.0 ? -1.0 : 1.0;
        } else if (tSm.y >= tSm.z) {
          nL.y = rdL.y > 0.0 ? -1.0 : 1.0;
        } else {
          nL.z = rdL.z > 0.0 ? -1.0 : 1.0;
        }
        return float4(tNear, nL);
      }

      float4 intersectExitOBB(
        float3 ro, float3 rd,
        float3 c, float3 ax, float3 ay, float3 az, float3 h
      ) {
        float3 oc = ro - c;
        float3 roL = float3(dot(oc, ax), dot(oc, ay), dot(oc, az));
        float3 rdL = float3(dot(rd, ax), dot(rd, ay), dot(rd, az));
        float3 invRd = float3(
          abs(rdL.x) > 1e-6 ? 1.0 / rdL.x : 1e6,
          abs(rdL.y) > 1e-6 ? 1.0 / rdL.y : 1e6,
          abs(rdL.z) > 1e-6 ? 1.0 / rdL.z : 1e6
        );
        float3 t0 = (-h - roL) * invRd;
        float3 t1 = (h - roL) * invRd;
        float3 tLg = max(t0, t1);
        float tFar = min(min(tLg.x, tLg.y), tLg.z);
        if (tFar <= 0.0) {
          return float4(-1.0, 0.0, 0.0, 0.0);
        }
        float3 nL = float3(0.0);
        if (tLg.x <= tLg.y && tLg.x <= tLg.z) {
          nL.x = rdL.x > 0.0 ? 1.0 : -1.0;
        } else if (tLg.y <= tLg.z) {
          nL.y = rdL.y > 0.0 ? 1.0 : -1.0;
        } else {
          nL.z = rdL.z > 0.0 ? 1.0 : -1.0;
        }
        return float4(tFar, nL);
      }

      half4 sampleSkinFace(
        int part, int isOv, float3 localP, float3 localN, float3 baseHalf, float3 boxHalf
      ) {
        float u0 = 0.0;
        float v0 = 0.0;
        if (part == 0) {
          u0 = (isOv != 0) ? 32.0 : 0.0;
          v0 = 0.0;
        } else if (part == 1) {
          u0 = 16.0;
          v0 = (isOv != 0) ? 32.0 : 16.0;
        } else if (part == 2) {
          u0 = 40.0;
          v0 = (isOv != 0) ? 32.0 : 16.0;
        } else if (part == 3) {
          u0 = (isOv != 0) ? 48.0 : 32.0;
          v0 = 48.0;
        } else if (part == 4) {
          u0 = 0.0;
          v0 = (isOv != 0) ? 32.0 : 16.0;
        } else {
          u0 = (isOv != 0) ? 0.0 : 16.0;
          v0 = 48.0;
        }

        float W = baseHalf.x * 2.0;
        float H = baseHalf.y * 2.0;
        float D = baseHalf.z * 2.0;

        float tx = clamp((localP.x + boxHalf.x) / (2.0 * boxHalf.x), 0.0, 0.9999);
        float ty = clamp((localP.y + boxHalf.y) / (2.0 * boxHalf.y), 0.0, 0.9999);
        float tz = clamp((localP.z + boxHalf.z) / (2.0 * boxHalf.z), 0.0, 0.9999);

        float uMin = 0.0;
        float vMin = 0.0;
        float rw = 1.0;
        float rh = 1.0;
        float u = 0.0;
        float v = 0.0;

        if (localN.z < -0.5) {
          uMin = u0 + D;
          vMin = v0 + D;
          rw = W;
          rh = H;
          u = uMin + tx * rw;
          v = vMin + ty * rh;
        } else if (localN.z > 0.5) {
          uMin = u0 + 2.0 * D + W;
          vMin = v0 + D;
          rw = W;
          rh = H;
          u = uMin + (1.0 - tx) * rw;
          v = vMin + ty * rh;
        } else if (localN.x < -0.5) {
          uMin = u0;
          vMin = v0 + D;
          rw = D;
          rh = H;
          u = uMin + (1.0 - tz) * rw;
          v = vMin + ty * rh;
        } else if (localN.x > 0.5) {
          uMin = u0 + D + W;
          vMin = v0 + D;
          rw = D;
          rh = H;
          u = uMin + tz * rw;
          v = vMin + ty * rh;
        } else if (localN.y < -0.5) {
          uMin = u0 + D;
          vMin = v0;
          rw = W;
          rh = D;
          u = uMin + tx * rw;
          v = vMin + (1.0 - tz) * rh;
        } else {
          uMin = u0 + D + W;
          vMin = v0;
          rw = W;
          rh = D;
          u = uMin + tx * rw;
          v = vMin + (1.0 - tz) * rh;
        }

        float2 scale = uSkinSize / 64.0;
        float2 minPx = float2(uMin, vMin) * scale;
        float2 maxPx = float2(uMin + rw, vMin + rh) * scale;
        float2 tc = clamp(floor(float2(u, v) * scale), minPx, maxPx - 1.0) + 0.5;
        half4 s = uSkin.eval(tc);
        if (s.a <= 0.001) {
          return half4(0.0);
        }
        return half4(s.rgb / s.a, s.a);
      }

      half4 main(float2 fragCoord) {
        float3 ro = float3(0.0, 0.0, -80.0);
        float3 centerRd = normalize(float3(
          (fragCoord.x - uView.x) / uView.z,
          (fragCoord.y - uView.y) / uView.z,
          80.0
        ));

        // Descarte rápido con esfera envolvente alrededor del cuerpo entero.
        float b = dot(ro, centerRd);
        float cSphere = dot(ro, ro) - 25.0 * 25.0;
        if (b * b - cSphere < 0.0) {
          return half4(0.0);
        }

        float2 offsets[4];
        offsets[0] = float2(-0.375, -0.125);
        offsets[1] = float2( 0.125, -0.375);
        offsets[2] = float2( 0.375,  0.125);
        offsets[3] = float2(-0.125,  0.375);

        int hits = 0;
        float3 albedoSum = float3(0.0);
        float bestT = 1e6;
        int bestPart = -1;
        int bestIsOverlay = 0;
        float3 bestLocalP = float3(0.0);
        float3 bestLocalN = float3(0.0, 0.0, -1.0);
        float3 bestHalf = float3(1.0);
        float3 bestBaseHalf = float3(1.0);
        float3 bestCenter = float3(0.0);
        float3 bestAxisX = float3(1.0, 0.0, 0.0);
        float3 bestAxisY = float3(0.0, 1.0, 0.0);
        float3 bestAxisZ = float3(0.0, 0.0, 1.0);
        float3 bestRd = centerRd;

        for (int s = 0; s < 4; s++) {
          float2 p = fragCoord + offsets[s];
          float3 rd = normalize(float3(
            (p.x - uView.x) / uView.z,
            (p.y - uView.y) / uView.z,
            80.0
          ));

          float subT = 1e6;
          int subPart = -1;
          int subOv = 0;
          float3 subLocalP = float3(0.0);
          float3 subLocalN = float3(0.0);
          float3 subHalf = float3(1.0);
          float3 subBaseHalf = float3(1.0);
          float3 subCenter = float3(0.0);
          float3 subAx = float3(1.0, 0.0, 0.0);
          float3 subAy = float3(0.0, 1.0, 0.0);
          float3 subAz = float3(0.0, 0.0, 1.0);
          float3 subAlbedo = float3(0.0);

          for (int i = 0; i < 6; i++) {
            float3 c = uCenter[i];
            float3 ax = uAxisX[i];
            float3 ay = uAxisY[i];
            float3 az = uAxisZ[i];
            float3 baseH = uHalf[i];
            float inflate = (i == 0) ? 0.5 : 0.25;
            float3 ovH = baseH + float3(inflate);

            bool tookOv = false;
            float4 hitOv = intersectOBB(ro, rd, c, ax, ay, az, ovH);
            if (hitOv.x > 0.0 && hitOv.x < subT) {
              float3 lp = toLocal(ro + rd * hitOv.x, c, ax, ay, az);
              half4 texOv = sampleSkinFace(i, 1, lp, hitOv.yzw, baseH, ovH);
              if (texOv.a > 0.5) {
                tookOv = true;
                subT = hitOv.x;
                subPart = i;
                subOv = 1;
                subLocalP = lp;
                subLocalN = hitOv.yzw;
                subHalf = ovH;
                subBaseHalf = baseH;
                subCenter = c;
                subAx = ax;
                subAy = ay;
                subAz = az;
                subAlbedo = float3(texOv.rgb);
              }
            }

            if (!tookOv) {
              float4 hitB = intersectOBB(ro, rd, c, ax, ay, az, baseH);
              if (hitB.x > 0.0 && hitB.x < subT) {
                float3 lp = toLocal(ro + rd * hitB.x, c, ax, ay, az);
                half4 texB = sampleSkinFace(i, 0, lp, hitB.yzw, baseH, baseH);
                subT = hitB.x;
                subPart = i;
                subOv = 0;
                subLocalP = lp;
                subLocalN = hitB.yzw;
                subHalf = baseH;
                subBaseHalf = baseH;
                subCenter = c;
                subAx = ax;
                subAy = ay;
                subAz = az;
                subAlbedo = float3(texB.rgb);
              }
            }
          }

          if (subPart >= 0) {
            hits++;
            albedoSum += subAlbedo;
            if (subT < bestT) {
              bestT = subT;
              bestPart = subPart;
              bestIsOverlay = subOv;
              bestLocalP = subLocalP;
              bestLocalN = subLocalN;
              bestHalf = subHalf;
              bestBaseHalf = subBaseHalf;
              bestCenter = subCenter;
              bestAxisX = subAx;
              bestAxisY = subAy;
              bestAxisZ = subAz;
              bestRd = rd;
            }
          }
        }

        if (hits == 0 || bestPart < 0) {
          return half4(0.0);
        }

        float3 albedo = albedoSum / float(hits);
        float coverage = float(hits) * 0.25;
        float3 albedoLin = pow(clamp(albedo, 0.0, 1.0), float3(2.2));

        // Microbisel 3D en las aristas del bloque para reflejo fino natural.
        float3 mask = float3(1.0) - abs(bestLocalN);
        float3 edgeDist = (bestHalf - abs(bestLocalP)) * mask + abs(bestLocalN) * 99.0;
        float3 bevel = smoothstep(0.40, 0.0, edgeDist) * sign(bestLocalP) * mask;
        float edgeFactor = clamp(length(bevel), 0.0, 1.0);
        float3 localNShaded = normalize(bestLocalN + bevel * 0.55);

        float3 N = normalize(toWorld(localNShaded, bestAxisX, bestAxisY, bestAxisZ));
        float3 Ngeo = normalize(toWorld(bestLocalN, bestAxisX, bestAxisY, bestAxisZ));
        float3 P = ro + bestRd * bestT;
        float3 SUN_DIR = normalize(float3(-0.66, -0.32, 0.68));

        // Sombras propias suaves en 3D contra las demás piezas y sombra de contacto del overlay.
        float sunVis = 1.0;
        if (dot(N, SUN_DIR) > -0.16) {
          float3 shadowOrig = P + Ngeo * 0.08;
          for (int s = 0; s < 6; s++) {
            float st = 0.55;
            if (s == 1) st = 1.25;
            else if (s == 2) st = 2.35;
            else if (s == 3) st = 4.00;
            else if (s == 4) st = 6.40;
            else if (s == 5) st = 9.80;
            float3 sp = shadowOrig + SUN_DIR * st;
            float minD = 999.0;
            for (int j = 0; j < 6; j++) {
              if (j != bestPart) {
                float d = sdBox(toLocal(sp, uCenter[j], uAxisX[j], uAxisY[j], uAxisZ[j]), uHalf[j]);
                minD = min(minD, d);
              }
            }
            sunVis = min(sunVis, smoothstep(0.0, 1.0, 0.5 + 0.5 * minD / (st * 0.22)));
          }
          if (bestIsOverlay == 0) {
            float ovInflate = (bestPart == 0) ? 0.5 : 0.25;
            float3 ovH = bestBaseHalf + float3(ovInflate);
            float4 ovExit = intersectExitOBB(P, SUN_DIR, bestCenter, bestAxisX, bestAxisY, bestAxisZ, ovH);
            if (ovExit.x > 0.001) {
              float3 exitLocal = toLocal(P + SUN_DIR * ovExit.x, bestCenter, bestAxisX, bestAxisY, bestAxisZ);
              half4 ovTex = sampleSkinFace(bestPart, 1, exitLocal, ovExit.yzw, bestBaseHalf, ovH);
              if (ovTex.a > 0.5) {
                sunVis *= 0.58;
              }
            }
          }
        }

        // Oclusión ambiental suave en uniones (cuello, axilas, entrepierna).
        float occ = 0.0;
        float3 ao1 = P + Ngeo * 0.45;
        float3 ao2 = P + Ngeo * 1.65;
        float minD1 = 999.0;
        float minD2 = 999.0;
        for (int j = 0; j < 6; j++) {
          if (j != bestPart) {
            minD1 = min(minD1, sdBox(toLocal(ao1, uCenter[j], uAxisX[j], uAxisY[j], uAxisZ[j]), uHalf[j]));
            minD2 = min(minD2, sdBox(toLocal(ao2, uCenter[j], uAxisX[j], uAxisY[j], uAxisZ[j]), uHalf[j]));
          }
        }
        occ += (1.0 - smoothstep(0.0, 1.45, minD1)) * 0.50;
        occ += (1.0 - smoothstep(0.0, 2.60, minD2)) * 0.25;
        float ao = clamp(1.0 - occ * 0.65, 0.42, 1.0);

        // Iluminación Golden Hour equilibrada: sol dorado, cielo crepuscular y relleno frontal legible.
        float NdotL = max(dot(N, SUN_DIR), 0.0);
        float wrapL = clamp((dot(N, SUN_DIR) + 0.16) / 1.16, 0.0, 1.0);
        float3 sunLight = float3(1.42, 0.88, 0.40) * (NdotL * 0.88 + wrapL * 0.12) * sunVis;

        float up = clamp(-N.y * 0.5 + 0.5, 0.0, 1.0);
        float front = clamp(-N.z * 0.5 + 0.5, 0.0, 1.0);
        float down = max(N.y, 0.0);
        float3 skyColor = mix(float3(0.46, 0.36, 0.34), float3(0.36, 0.42, 0.56), up);
        float3 frontFill = float3(0.38, 0.36, 0.38) * (0.45 + 0.55 * front);
        float3 meadowBounce = float3(0.24, 0.22, 0.13) * down;
        float3 ambient = (skyColor * 0.42 + frontFill * 0.72 + meadowBounce) * ao;

        // Reflejo fino físicamente realista solo en aristas 3D expuestas al sol.
        float3 V = -bestRd;
        float3 H = normalize(SUN_DIR + V);
        float NdotH = max(dot(N, H), 0.0);
        float NdotV = max(dot(N, V), 0.0);
        float fresnel = 0.04 + 0.96 * pow(1.0 - NdotV, 4.0);
        float spec = (
          pow(NdotH, 36.0) * edgeFactor * 0.52 +
          pow(NdotH, 16.0) * 0.06 +
          fresnel * max(dot(N, SUN_DIR), 0.0) * 0.22
        ) * sunVis * ao;
        float3 specLight = float3(1.65, 1.15, 0.62) * spec;

        float3 col = albedoLin * (ambient + sunLight) + specLight;
        col = col / (float3(1.0) + col * 0.18);
        float3 srgb = pow(clamp(col, 0.0, 1.0), float3(1.0 / 2.2));
        return half4(srgb * coverage, coverage);
      }
    """.trimIndent()
  }
}

/** Búferes y pinturas de la sombra, reutilizados entre fotogramas. */
private class ShadowBuffers {
  var verts = FloatArray(0)
  var colors = IntArray(0)
  val vertexPaint = android.graphics.Paint().apply { isAntiAlias = true }
  val layerPaint = android.graphics.Paint().apply { alpha = (SHADOW_ALPHA * 255).toInt() }
  val fadePaint = android.graphics.Paint().apply {
    xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
  }
}

/**
 * Sombra que produce el propio modelo: une las proyecciones de todas sus caras en una capa
 * opaca y la compone con una sola opacidad (sin manchas donde se solapan), desvaneciéndola
 * desde los pies hacia la punta como la penumbra de un sol bajo.
 */
private fun drawSelfShadow(canvas: Canvas, quads: List<ProjectedQuad>, buf: ShadowBuffers) {
  var count = 0
  for (q in quads) if (q.shadow != null) count++
  if (count == 0) return
  val vertices = count * 6
  if (buf.colors.size < vertices) {
    buf.verts = FloatArray(vertices * 2)
    buf.colors = IntArray(vertices)
  }
  var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
  var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
  var o = 0
  for (q in quads) {
    val s = q.shadow ?: continue
    for (idx in intArrayOf(0, 1, 2, 0, 2, 3)) {
      val x = s[idx * 2]; val y = s[idx * 2 + 1]
      buf.verts[o++] = x; buf.verts[o++] = y
      if (x < minX) minX = x; if (x > maxX) maxX = x
      if (y < minY) minY = y; if (y > maxY) maxY = y
    }
  }
  java.util.Arrays.fill(buf.colors, 0, vertices, SHADOW_COLOR)
  if (maxX - minX < 1f || maxY - minY < 0.5f) return

  val pad = 2f
  val l = minX - pad; val t = minY - pad; val r = maxX + pad; val b = maxY + pad
  val save = canvas.saveLayer(l, t, r, b, buf.layerPaint)
  canvas.drawVertices(
    Canvas.VertexMode.TRIANGLES, vertices * 2, buf.verts, 0,
    null, 0, buf.colors, 0, null, 0, 0, buf.vertexPaint,
  )
  // Penumbra: opaca junto a los pies (esquina superior izquierda), tenue en la punta.
  buf.fadePaint.shader = android.graphics.LinearGradient(
    l, t, r, b,
    intArrayOf(0xFF000000.toInt(), 0x99000000.toInt(), 0x22000000),
    floatArrayOf(0f, 0.45f, 1f),
    android.graphics.Shader.TileMode.CLAMP,
  )
  canvas.drawRect(l, t, r, b, buf.fadePaint)
  canvas.restoreToCount(save)
}

/**
 * Punto que toca el jugador, en coordenadas de la raíz de la ventana, o null si nadie toca.
 * Lo escribe la pantalla Jugar y lo lee el bucle de fotogramas del personaje (no recompone).
 */
class PlayerLookTarget {
  @Volatile
  var rootPosition: androidx.compose.ui.geometry.Offset? = null
}

/**
 * Movimiento natural del personaje, con resortes amortiguados (no saltos):
 * - Cuerpo: el arrastre fija un objetivo y el cuerpo lo sigue con resistencia; al soltar
 *   conserva la inercia, que se frena por rozamiento.
 * - Mirada: como InventoryScreen.renderEntityInInventoryFollowsMouse de Minecraft. Con un
 *   dedo en pantalla, atan(distancia) da el giro de la cabeza (×40°), del cuerpo (×20°) y
 *   el cabeceo (×20°); sin dedo, la cabeza vuelve a mirar a la cámara.
 * - La cabeza responde antes que el cuerpo y nunca pasa del límite del cuello.
 */
private class PlayerMotion {
  var bodyYaw = REST_YAW
  var headYaw = 0f
  var headPitch = 0f

  private var bodyTarget = REST_YAW
  private var bodyVel = 0f
  private var headYawVel = 0f
  private var headPitchVel = 0f
  private var dragging = false
  private var dragVelocity = 0f
  private var fling = 0f

  /** Algo se mueve por el dedo o la inercia: entonces conviene la frecuencia completa. */
  val isMoving: Boolean
    get() = dragging || fling != 0f || kotlin.math.abs(bodyVel) > 0.5f ||
      kotlin.math.abs(headYawVel) > 0.5f || kotlin.math.abs(headPitchVel) > 0.5f

  fun beginDrag() {
    dragging = true
    fling = 0f
    dragVelocity = 0f
  }

  fun drag(dx: Float, dtSeconds: Float) {
    val deg = dx * DRAG_DEG_PER_PX
    bodyTarget += deg
    val v = deg / dtSeconds.coerceAtLeast(0.004f)
    dragVelocity = dragVelocity * 0.6f + v * 0.4f
  }

  fun endDrag() {
    dragging = false
    fling = dragVelocity.coerceIn(-MAX_FLING, MAX_FLING)
  }

  fun reset() {
    fling = 0f
    bodyTarget = REST_YAW + 360f * Math.round((bodyYaw - REST_YAW) / 360f)
  }

  fun step(dt: Float, look: androidx.compose.ui.geometry.Offset?, box: androidx.compose.ui.geometry.Rect?) {
    if (dt <= 0f) return

    var lookYaw = 0f
    var lookPitch = 0f
    var bodyLook = 0f
    if (look != null && box != null && box.height > 0f) {
      val headX = box.center.x
      val headY = box.top + box.height * 0.22f
      val k = box.height * 0.35f
      val ax = kotlin.math.atan((look.x - headX) / k)
      val ay = kotlin.math.atan((look.y - headY) / k)
      // Yaw positivo mira a la izquierda de la pantalla; cabeceo positivo mira abajo.
      lookYaw = -ax * 40f
      bodyLook = -ax * 20f
      lookPitch = ay * 20f
    }

    if (!dragging && fling != 0f) {
      bodyTarget += fling * dt
      fling *= kotlin.math.exp(-FLING_FRICTION * dt)
      if (kotlin.math.abs(fling) < 2f) fling = 0f
    }

    // Cuerpo: resorte críticamente amortiguado y más lento (resistencia).
    bodyVel = spring(bodyYaw, bodyTarget + bodyLook, bodyVel, BODY_OMEGA, dt)
    bodyYaw += bodyVel * dt

    // Cabeza: mirada relativa al cuerpo, dentro del cuello; más rápida que el cuerpo.
    val wanted = wrapDegrees(lookYaw - bodyYaw).coerceIn(-NECK_LIMIT, NECK_LIMIT)
    headYawVel = spring(headYaw, wanted, headYawVel, HEAD_OMEGA, dt)
    headYaw += headYawVel * dt
    headPitchVel = spring(headPitch, lookPitch.coerceIn(-30f, 30f), headPitchVel, PITCH_OMEGA, dt)
    headPitch += headPitchVel * dt
  }

  private fun spring(x: Float, target: Float, v: Float, omega: Float, dt: Float): Float {
    val acc = omega * omega * (target - x) - 2f * omega * v
    return v + acc * dt
  }

  private fun wrapDegrees(d: Float): Float {
    var a = d % 360f
    if (a > 180f) a -= 360f
    if (a < -180f) a += 360f
    return a
  }

  companion object {
    const val REST_YAW = -20f
    const val DRAG_DEG_PER_PX = 0.32f
    const val MAX_FLING = 540f
    const val FLING_FRICTION = 3.2f
    const val BODY_OMEGA = 8f
    const val HEAD_OMEGA = 12f
    const val PITCH_OMEGA = 10f
    const val NECK_LIMIT = 60f
  }
}

/**
 * Rueda radial de gestos centrada sobre el personaje al mantener presionado y deslizar.
 */
@Composable
private fun RadialEmoteWheel(
  selectedSector: Int,
  modifier: Modifier = Modifier,
) {
  val anims = Player3DAnimation.entries
  val density = LocalDensity.current
  val iconRadiusPx = with(density) { 68.dp.toPx() }
  val iconSizeDp = 24.dp
  val halfIconPx = with(density) { (iconSizeDp / 2).toPx() }

  Box(modifier = modifier, contentAlignment = Alignment.Center) {
    val activeLabel = if (selectedSector in anims.indices) anims[selectedSector].displayName else "Elige un gesto"
    Box(
      modifier = Modifier
        .align(Alignment.TopCenter)
        .offset(y = (-26).dp)
        .background(ObsidianColors.Panel.copy(alpha = 0.92f), RoundedCornerShape(8.dp))
        .border(1.dp, ObsidianColors.Outline, RoundedCornerShape(8.dp))
        .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
      Text(
        text = activeLabel,
        fontFamily = ObsidianType.Display,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = ObsidianColors.Text,
      )
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
      val cx = size.width * 0.5f
      val cy = size.height * 0.5f
      val outerR = 108.dp.toPx()
      val innerR = 28.dp.toPx()

      drawCircle(
        color = ObsidianColors.Background.copy(alpha = 0.80f),
        radius = outerR,
        center = Offset(cx, cy),
      )
      drawCircle(
        color = ObsidianColors.Outline,
        radius = outerR,
        center = Offset(cx, cy),
        style = Stroke(width = 1.5.dp.toPx()),
      )

      if (selectedSector in 0 until 8) {
        val startDeg = -90f - 22.5f + selectedSector * 45f
        drawArc(
          color = Color.White.copy(alpha = 0.16f),
          startAngle = startDeg,
          sweepAngle = 45f,
          useCenter = true,
          topLeft = Offset(cx - outerR, cy - outerR),
          size = Size(outerR * 2f, outerR * 2f),
        )
        drawArc(
          color = Color.White,
          startAngle = startDeg,
          sweepAngle = 45f,
          useCenter = false,
          topLeft = Offset(cx - outerR, cy - outerR),
          size = Size(outerR * 2f, outerR * 2f),
          style = Stroke(width = 3.5.dp.toPx()),
        )
      }

      for (i in 0 until 8) {
        val rad = Math.toRadians((-90.0 - 22.5 + i * 45.0))
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        drawLine(
          color = ObsidianColors.Outline.copy(alpha = 0.48f),
          start = Offset(cx + cosA * innerR, cy + sinA * innerR),
          end = Offset(cx + cosA * outerR, cy + sinA * outerR),
          strokeWidth = 1.dp.toPx(),
        )
      }

      drawCircle(
        color = ObsidianColors.Panel.copy(alpha = 0.90f),
        radius = innerR,
        center = Offset(cx, cy),
      )
      drawCircle(
        color = if (selectedSector < 0) Color.White.copy(alpha = 0.7f) else ObsidianColors.Outline,
        radius = innerR,
        center = Offset(cx, cy),
        style = Stroke(width = 1.5.dp.toPx()),
      )
    }

    val boxCenterPx = with(density) { 128.dp.toPx() }
    for (i in anims.indices) {
      val rad = Math.toRadians((-90.0 + i * 45.0))
      val ix = (boxCenterPx + cos(rad).toFloat() * iconRadiusPx - halfIconPx).toInt()
      val iy = (boxCenterPx + sin(rad).toFloat() * iconRadiusPx - halfIconPx).toInt()
      val isSelected = i == selectedSector
      Box(
        modifier = Modifier
          .align(Alignment.TopStart)
          .offset { androidx.compose.ui.unit.IntOffset(ix, iy) }
          .requiredSize(iconSizeDp),
        contentAlignment = Alignment.Center,
      ) {
        EmotePoseIcon(
          animation = anims[i],
          tint = if (isSelected) Color.White else ObsidianColors.Text.copy(alpha = 0.72f),
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}

/**
 * Icono visual en silueta limpia para representar cada gesto dentro de la rueda radial.
 */
@Composable
fun EmotePoseIcon(
  animation: Player3DAnimation,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val sx = w / 24f
    val sy = h / 24f

    fun r(x: Float, y: Float, rw: Float, rh: Float) {
      drawRect(
        color = tint,
        topLeft = Offset(x * sx, y * sy),
        size = Size(rw * sx, rh * sy),
      )
    }

    when (animation) {
      Player3DAnimation.IDLE -> {
        r(10f, 2f, 4f, 4f); r(9f, 7f, 6f, 7f)
        r(6f, 7f, 2f, 7f); r(16f, 7f, 2f, 7f)
        r(9f, 15f, 2f, 7f); r(13f, 15f, 2f, 7f)
      }
      Player3DAnimation.WAVE -> {
        r(10f, 2f, 4f, 4f); r(9f, 7f, 6f, 7f)
        r(6f, 7f, 2f, 7f); r(16f, 4f, 2f, 5f); r(18f, 2f, 3f, 3f)
        r(9f, 15f, 2f, 7f); r(13f, 15f, 2f, 7f)
      }
      Player3DAnimation.CLAP -> {
        r(10f, 2f, 4f, 4f); r(9f, 7f, 6f, 7f)
        r(6f, 8f, 4f, 2f); r(14f, 8f, 4f, 2f); r(10f, 7f, 4f, 3f)
        r(9f, 15f, 2f, 7f); r(13f, 15f, 2f, 7f)
      }
      Player3DAnimation.CHEER -> {
        r(10f, 3f, 4f, 4f); r(9f, 8f, 6f, 6f)
        r(5f, 3f, 2f, 6f); r(4f, 2f, 2f, 2f)
        r(17f, 3f, 2f, 6f); r(18f, 2f, 2f, 2f)
        r(8f, 15f, 2f, 6f); r(14f, 15f, 2f, 6f)
      }
      Player3DAnimation.DANCE -> {
        r(11f, 2f, 4f, 4f); r(9f, 7f, 6f, 7f)
        r(5f, 5f, 2f, 5f); r(16f, 9f, 2f, 5f)
        r(8f, 15f, 2f, 6f); r(14f, 14f, 2f, 7f)
        drawCircle(color = tint, radius = 1.5f * sx, center = Offset(19f * sx, 5f * sy))
        r(19.5f, 2f, 1f, 3f); r(20.5f, 2f, 2f, 1f)
      }
      Player3DAnimation.ZOMBIE -> {
        r(10f, 2f, 4f, 4f); r(9f, 7f, 6f, 7f)
        r(6f, 8f, 12f, 2.5f)
        r(9f, 15f, 2f, 7f); r(13f, 15f, 2f, 7f)
      }
      Player3DAnimation.SNEAK -> {
        r(10f, 6f, 4f, 4f); r(8f, 11f, 7f, 4f)
        r(6f, 11f, 2f, 4f); r(15f, 11f, 2f, 4f)
        r(8f, 16f, 3f, 4f); r(13f, 16f, 3f, 4f)
      }
      Player3DAnimation.WALK -> {
        r(10f, 2f, 4f, 4f); r(9f, 7f, 6f, 7f)
        r(6f, 6f, 2f, 6f); r(16f, 9f, 2f, 6f)
        r(7f, 15f, 2.5f, 6f); r(14f, 15f, 2.5f, 6f)
      }
    }
  }
}

/**
 * Genera un render 3D sólido de la skin actual mostrando cabeza, hombros y pecho superior,
 * recortando el resto del cuerpo para usarse como icono de Perfiles en el menú lateral.
 */
fun renderPlayerBustBitmap(
  context: Context,
  skinBitmap: Bitmap,
  isSlim: Boolean,
  sizePx: Int = 128,
): Bitmap {
  val model = Minecraft3DModelLoader.getPlayerModel(context, isSlim)
  val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(out)
  val paint = Paint().apply {
    color = 0xFFFFFFFF.toInt()
    shader = BitmapShader(skinBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    isFilterBitmap = false
    isAntiAlias = false
    isDither = false
  }

  val modelScale = sizePx / 17.0f
  val centerX = sizePx * 0.5f
  val centerY = sizePx * 0.5f + 10.3f * modelScale
  val worldMatrix = Mat4().rotateEulerZYX(0f, Math.toRadians(-24.0).toFloat(), 0f)
  val quads = mutableListOf<ProjectedQuad>()

  fun collectBust(part: ModelPart3D, parent: Mat4) {
    if (part.name in listOf("right_leg", "left_leg", "right_pants", "left_pants")) return
    val m = parent.clone()
    val py = if (part.name == "root") -8f else part.pivotY
    m.translate(part.pivotX, py, part.pivotZ)

    val p0 = FloatArray(3)
    val p1 = FloatArray(3)
    val p2 = FloatArray(3)
    val p3 = FloatArray(3)
    val cameraDist = 80f
    val fov = 80f

    for (q in part.quads) {
      m.transformPoint(q.v0.x, q.v0.y, q.v0.z, p0)
      m.transformPoint(q.v1.x, q.v1.y, q.v1.z, p1)
      m.transformPoint(q.v2.x, q.v2.y, q.v2.z, p2)
      m.transformPoint(q.v3.x, q.v3.y, q.v3.z, p3)

      val e1x = p1[0] - p0[0]; val e1y = p1[1] - p0[1]; val e1z = p1[2] - p0[2]
      val e2x = p2[0] - p0[0]; val e2y = p2[1] - p0[1]; val e2z = p2[2] - p0[2]
      var nx = e1y * e2z - e1z * e2y
      var ny = e1z * e2x - e1x * e2z
      var nz = e1x * e2y - e1y * e2x
      val len = sqrt(nx * nx + ny * ny + nz * nz)
      if (len > 0.0001f) { nx /= len; ny /= len; nz /= len }

      val f0 = (fov / (p0[2] + cameraDist)).coerceIn(0.5f, 2f)
      val f1 = (fov / (p1[2] + cameraDist)).coerceIn(0.5f, 2f)
      val f2 = (fov / (p2[2] + cameraDist)).coerceIn(0.5f, 2f)
      val f3 = (fov / (p3[2] + cameraDist)).coerceIn(0.5f, 2f)

      val sx0 = centerX + p0[0] * modelScale * f0; val sy0 = centerY + p0[1] * modelScale * f0
      val sx1 = centerX + p1[0] * modelScale * f1; val sy1 = centerY + p1[1] * modelScale * f1
      val sx2 = centerX + p2[0] * modelScale * f2; val sy2 = centerY + p2[1] * modelScale * f2
      val sx3 = centerX + p3[0] * modelScale * f3; val sy3 = centerY + p3[1] * modelScale * f3

      val cross2D = (sx1 - sx0) * (sy2 - sy0) - (sy1 - sy0) * (sx2 - sx0)
      if (cross2D >= 0f) continue

      val key = maxOf(0f, -nx * 0.45f - ny * 0.45f - nz * 0.77f)
      val shade = (0.70f + key * 0.30f).coerceIn(0f, 1f)
      val cVal = (255f * shade).toInt().coerceIn(0, 255)
      val color = (0xFF shl 24) or (cVal shl 16) or (cVal shl 8) or cVal
      val avgDepth = (p0[2] + p1[2] + p2[2] + p3[2]) / 4f
      val effDepth = if (q.isOverlay) avgDepth - 0.08f else avgDepth

      quads.add(
        ProjectedQuad(
          x0 = sx0, y0 = sy0, x1 = sx1, y1 = sy1, x2 = sx2, y2 = sy2, x3 = sx3, y3 = sy3,
          u0 = q.v0.u, v0 = q.v0.v, u1 = q.v1.u, v1 = q.v1.v,
          u2 = q.v2.u, v2 = q.v2.v, u3 = q.v3.u, v3 = q.v3.v,
          depth = effDepth, isFrontFacing = true, isOverlay = q.isOverlay,
          lightingColor = color, shadow = null,
        )
      )
    }

    for (child in part.children) collectBust(child, m)
  }

  collectBust(model, worldMatrix)
  quads.sortByDescending { it.depth }

  val vertBuffer = FloatArray(8)
  val texBuffer = FloatArray(8)
  val colorBuffer = IntArray(4)
  val indexBuffer = shortArrayOf(0, 1, 2, 0, 2, 3)
  val skinW = skinBitmap.width.toFloat()
  val skinH = skinBitmap.height.toFloat()

  for (q in quads) {
    vertBuffer[0] = q.x0; vertBuffer[1] = q.y0
    vertBuffer[2] = q.x1; vertBuffer[3] = q.y1
    vertBuffer[4] = q.x2; vertBuffer[5] = q.y2
    vertBuffer[6] = q.x3; vertBuffer[7] = q.y3
    texBuffer[0] = q.u0 * skinW; texBuffer[1] = q.v0 * skinH
    texBuffer[2] = q.u1 * skinW; texBuffer[3] = q.v1 * skinH
    texBuffer[4] = q.u2 * skinW; texBuffer[5] = q.v2 * skinH
    texBuffer[6] = q.u3 * skinW; texBuffer[7] = q.v3 * skinH
    colorBuffer[0] = q.lightingColor; colorBuffer[1] = q.lightingColor
    colorBuffer[2] = q.lightingColor; colorBuffer[3] = q.lightingColor
    canvas.drawVertices(
      Canvas.VertexMode.TRIANGLES, 8, vertBuffer, 0, texBuffer, 0, colorBuffer, 0, indexBuffer, 0, 6, paint,
    )
  }
  return out
}

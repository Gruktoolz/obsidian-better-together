package dev.obsidianreborn.android.ui.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.obsidian.uikit.ObsidianTheme
import dev.obsidianreborn.android.R
import dev.obsidianreborn.android.ui.background.LandscapeAssets
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Entrada del launcher y relevo con el juego.
 *
 * - Al abrir: el logo de Obsidian se dibuja de izquierda a derecha con una barra de carga
 *   real; en cuanto la escena está lista la pantalla se aparta y la escena aparece por
 *   capas (suelo, personaje y después el mundo de atrás hacia delante).
 * - Al pulsar JUGAR: la pantalla del logo vuelve, el launcher suelta la escena para que el
 *   juego disponga de esa memoria, y al volver la recarga y repite la aparición.
 */
object LaunchIntro {
  enum class Phase { Startup, Launching, Returning, Done }

  var phase by mutableStateOf(Phase.Startup)
    private set

  /** Aparición de la escena [0..1]; las capas lo leen en su fase de dibujo. */
  var reveal by mutableFloatStateOf(0f)
    internal set

  /** La escena puede cargarse: no mientras el juego arranca o corre. */
  val sceneWanted: Boolean
    get() = phase != Phase.Launching

  fun beginGameLaunch() {
    phase = Phase.Launching
  }

  /** El launcher vuelve a primer plano (o el lanzamiento falló): recargar la escena. */
  fun onLauncherResumed() {
    if (phase == Phase.Launching) phase = Phase.Returning
  }

  internal fun finish() {
    phase = Phase.Done
  }
}

private val IntroBackground = Brush.radialGradient(
  colors = listOf(Color(0xFF261B42), Color(0xFF0E0A17)),
  radius = 1400f,
)
private val Lime = Color(0xFF9EE53B)
private const val LOGO_ASPECT = 1086f / 362f

/** Fracción [0..1] de un tramo de la aparición, con salida suave. */
fun introSegment(reveal: Float, from: Float, to: Float): Float {
  val t = ((reveal - from) / (to - from)).coerceIn(0f, 1f)
  val u = 1f - t
  return 1f - u * u * u
}

/**
 * Raíz del launcher: [content] se compone sólo cuando [contentReady] (el primer cuadro es
 * únicamente la pantalla del logo) y la pantalla del logo queda siempre por encima.
 */
@Composable
fun LaunchIntroHost(contentReady: Boolean, content: @Composable () -> Unit) {
  Box(Modifier.fillMaxSize()) {
    if (contentReady) content()
    LaunchIntroOverlay(contentReady)
  }
}

/**
 * [contentReady]: la interfaz de debajo ya está compuesta. El logo empieza a dibujarse
 * entonces, para que su animación no se congele mientras el hilo principal compone.
 */
@Composable
private fun LaunchIntroOverlay(contentReady: Boolean) {
  val phase = LaunchIntro.phase
  val assets by LandscapeAssets.state.collectAsState()
  val progress by LandscapeAssets.progress.collectAsState()
  val shownProgress by animateFloatAsState(progress, tween(220), label = "introProgress")
  val context = LocalContext.current
  val overlay = remember { Animatable(if (phase == LaunchIntro.Phase.Done) 0f else 1f) }

  // La pantalla del logo pide la escena aunque se vuelva del juego en otra pestaña.
  LaunchedEffect(phase) {
    if (phase == LaunchIntro.Phase.Startup || phase == LaunchIntro.Phase.Returning) LandscapeAssets.load(context)
  }
  val wipe = remember { Animatable(if (phase == LaunchIntro.Phase.Startup) 0f else 1f) }

  // Arranque o regreso del juego: se dibuja el logo y, con la escena lista, se aparta.
  LaunchedEffect(phase, assets != null, contentReady) {
    when (phase) {
      LaunchIntro.Phase.Startup, LaunchIntro.Phase.Returning -> {
        if (!contentReady) return@LaunchedEffect
        if (phase == LaunchIntro.Phase.Startup) {
          wipe.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        } else {
          overlay.snapTo(1f)
        }
        if (assets == null) return@LaunchedEffect
        LaunchIntro.reveal = 0f
        coroutineScope {
          launch { overlay.animateTo(0f, tween(380, easing = LinearEasing)) }
          launch { animate(0f, 1f, animationSpec = tween(1500, easing = LinearEasing)) { v, _ -> LaunchIntro.reveal = v } }
        }
        LaunchIntro.finish()
      }
      LaunchIntro.Phase.Launching -> {
        overlay.animateTo(1f, tween(160))
        LaunchIntro.reveal = 0f
        LandscapeAssets.release()
      }
      LaunchIntro.Phase.Done -> Unit
    }
  }

  if (overlay.value <= 0.001f && phase == LaunchIntro.Phase.Done) return

  ObsidianTheme {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .graphicsLayer {
        alpha = overlay.value
        compositingStrategy = CompositingStrategy.ModulateAlpha
      }
      .background(IntroBackground)
      // Sólo intercepta toques mientras se ve: al apartarse, JUGAR responde enseguida
      // aunque la escena siga apareciendo detrás.
      .then(
        if (overlay.value > 0.5f) {
          Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
              while (true) awaitPointerEvent().changes.forEach { it.consume() }
            }
          }
        } else {
          Modifier
        },
      ),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
      Image(
        painter = painterResource(R.drawable.obsidian_logo),
        contentDescription = "Obsidian",
        modifier = Modifier
          .fillMaxWidth(0.46f)
          .widthIn(max = 560.dp)
          .aspectRatio(LOGO_ASPECT)
          .graphicsLayer {
            val w = wipe.value
            alpha = (w * 3f).coerceAtMost(1f)
            scaleX = 0.97f + 0.03f * w
            scaleY = scaleX
          }
          .drawWithContent {
            // Se dibuja de izquierda a derecha con un filo de luz verde que avanza.
            val edge = size.width * wipe.value
            clipRect(right = edge) { this@drawWithContent.drawContent() }
            if (wipe.value < 1f) {
              val glow = size.width * 0.06f
              drawRect(
                brush = Brush.horizontalGradient(
                  listOf(Color.Transparent, Lime.copy(alpha = 0.55f * (1f - wipe.value)), Color.Transparent),
                  startX = edge - glow,
                  endX = edge + glow,
                ),
                topLeft = Offset(edge - glow, 0f),
                size = Size(glow * 2f, size.height),
              )
            }
          },
      )
      Spacer(Modifier.height(26.dp))
      if (phase == LaunchIntro.Phase.Launching) {
        Text(
          text = stringResource(R.string.intro_launching_game),
          color = Color(0xFFD9C8FF),
          fontSize = 13.sp,
          style = MaterialTheme.typography.labelLarge,
        )
      } else {
        Box(
          modifier = Modifier
            .width(220.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0x33FFFFFF))
            .drawWithContent {
              drawRect(Lime, size = Size(size.width * shownProgress, size.height))
            },
        )
        Spacer(Modifier.height(10.dp))
        Text(
          text = stringResource(R.string.intro_loading),
          color = Color(0x99D9C8FF),
          fontSize = 11.sp,
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }
  }
}
}

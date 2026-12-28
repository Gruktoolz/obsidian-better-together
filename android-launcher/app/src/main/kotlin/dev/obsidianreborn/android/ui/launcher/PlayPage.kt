package dev.obsidianreborn.android.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.window.Popup
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.obsidianreborn.android.OfflineProfiles
import dev.obsidianreborn.android.R
import dev.obsidianreborn.android.storage.GameInstance
import dev.obsidianreborn.android.storage.SkinManager
import dev.obsidianreborn.android.ui.background.DynamicLandscapeBackground
import dev.obsidianreborn.android.ui.background.DynamicLandscapeConfig
import dev.obsidianreborn.android.ui.background.LandscapeClockState
import dev.obsidianreborn.android.ui.background.ParallaxMotionState
import dev.obsidianreborn.android.ui.launcher.Minecraft3DPlayer
import dev.obsidianreborn.android.ui.launcher.Player3DAnimation
import dev.obsidian.uikit.*
import dev.obsidian.uikit.R as ObsidianKitR

// Caja del personaje 3D (90 % del tamaño anterior: la figura ocupa ~60 % del alto,
// como en la referencia de composición).
private val CHARACTER_BOX_WIDTH = 216.dp
private val CHARACTER_BOX_HEIGHT = 252.dp

// Posición de pies y coronilla dentro de la caja según la proyección de Minecraft3DPlayer.
private const val CHARACTER_FEET_FRACTION = 0.86f

// Nametag justo encima de la coronilla.
// La coronilla real (con la capa del pelo y la perspectiva) queda a ~16 dp del borde de la
// caja; el nametag mide ~22 dp y deja ~12 dp de aire sobre ella.
private val NAMETAG_TOP_OFFSET = (-16).dp

// Altura del suelo donde pisa el personaje, en fracción de la capa de primer plano.
private const val CHARACTER_GROUND_FRACTION = 0.825f

@Composable
internal fun PlayPage(
  resourcesInstalled: Boolean,
  storageReady: Boolean,
  storageError: String?,
  launchingGame: Boolean,
  onRetryStorage: () -> Unit,
  importing: Boolean,
  remoteResourceProgress: Int = 0,
  onDownloadResources: () -> Unit,
  onPlay: () -> Unit,
  resourceStatus: String?,
  accountName: String? = null,
  offlineProfileName: String = "",
  offlineProfiles: OfflineProfiles? = null,
  useMicrosoftAccount: Boolean = false,
  microsoftSessionAvailable: Boolean = false,
  onOfflineProfileSelect: (String) -> Unit = {},
  onOfflineProfileAdd: (String) -> Unit = {},
  onOfflineProfileRename: (old: String, new: String) -> Boolean = { _, _ -> false },
  onUseMicrosoftAccountChange: (Boolean) -> Unit = {},
  onImportResources: () -> Unit = {},
  automaticResourcesAvailable: Boolean = false,
  onConfigureProfile: () -> Unit = {},
  onNavigateToResources: () -> Unit = {},
  onNavigateToLocker: () -> Unit = {},
  instanceName: String = GameInstance.DEFAULT_NAME,
  isDefaultInstance: Boolean = true,
  skinUpdateTrigger: Int = 0,
  isPageVisible: Boolean = true,
  landscapeConfig: DynamicLandscapeConfig,
  landscapeClock: LandscapeClockState,
  landscapeMotion: ParallaxMotionState,
  menuOnRight: Boolean = false,
  onRadialOpenChanged: (Boolean) -> Unit = {},
) {
  val context = LocalContext.current
  val haptic = LocalHapticFeedback.current
  val coroutineScope = rememberCoroutineScope()
  val prefs = remember { context.getSharedPreferences("launcher", 0) }
  // obsidian:hook precarga - indicador discreto en Jugar mientras el juego oculto termina de cargar.
  var optimizeBeforeStart by remember { mutableStateOf(dev.obsidianreborn.android.GamePrewarm.enabled(context)) }
  var prewarmState by remember { mutableStateOf(dev.obsidianreborn.android.GamePrewarm.state(context)) }
  LaunchedEffect(Unit) {
    while (true) {
      optimizeBeforeStart = dev.obsidianreborn.android.GamePrewarm.enabled(context)
      prewarmState = dev.obsidianreborn.android.GamePrewarm.state(context)
      delay(500)
    }
  }
  val prewarmLoading = optimizeBeforeStart && prewarmState == dev.obsidianreborn.android.GamePrewarm.State.LOADING

  // Estado de animación 3D activa
  var activeAnimation by remember { mutableStateOf(Player3DAnimation.IDLE) }
  var balloonText by remember { mutableStateOf<String?>(null) }

  val configuration = LocalConfiguration.current
  val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

  // A tap on the offline name opens the same "Edit name" dialog as the profile page.
  var showRenameDialog by remember { mutableStateOf(false) }
  val canRenameOffline = offlineProfiles != null && !(useMicrosoftAccount && !accountName.isNullOrBlank())
  val renameHint = stringResource(R.string.play_rename_nick_hint)

  val isReadyToPlay = resourcesInstalled && storageReady && !importing
  val buttonAction = if (isReadyToPlay) onPlay else onDownloadResources
  val buttonEnabled = if (isReadyToPlay) !launchingGame else (storageReady && !importing)

  // Cargar skin del personaje y modelo anatómico (Steve clásico vs Alex delgado)
  // obsidian:hook skin-cuenta - with the Microsoft account in use, its own skin is shown.
  val skinOwner = if (useMicrosoftAccount && !accountName.isNullOrBlank() &&
    SkinManager.hasCustomSkin(context, dev.obsidianreborn.android.storage.AccountSkin.key(accountName))) {
    dev.obsidianreborn.android.storage.AccountSkin.key(accountName)
  } else offlineProfileName
  val isSlim = remember(skinOwner, skinUpdateTrigger) {
    SkinManager.getPreferredModel(context, skinOwner)
  }
  val skinBitmap = remember(skinOwner, skinUpdateTrigger, isSlim) {
    SkinManager.loadSkinOrDefault(context, skinOwner, isSlim)
  }

  // Función para activar una animación con mensaje y hápticos
  fun triggerAnimation(anim: Player3DAnimation, msg: String? = null) {
    activeAnimation = anim
    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    if (msg != null) {
      balloonText = msg
      coroutineScope.launch {
        delay(2200)
        balloonText = null
      }
    }
  }

  // Mirada del personaje: cualquier dedo sobre la pantalla Jugar. Se observa en el pase
  // inicial sin consumir, así botones, parallax y giro siguen recibiendo sus gestos.
  val lookTarget = remember { dev.obsidianreborn.android.ui.launcher.PlayerLookTarget() }
  val pageOrigin = remember { floatArrayOf(0f, 0f) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .clipToBounds()
      .onGloballyPositioned { coords ->
        val o = coords.positionInRoot()
        pageOrigin[0] = o.x
        pageOrigin[1] = o.y
      }
      .pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val touch = event.changes.firstOrNull { it.pressed }
            lookTarget.rootPosition = touch?.let {
              Offset(it.position.x + pageOrigin[0], it.position.y + pageOrigin[1])
            }
          }
        }
      },
  ) {
    // -------------------------------------------------------------------------
    // 0. FONDO DINÁMICO 2.5D: Parallax multicapa, Shaders atmosféricos y ambiente
    // -------------------------------------------------------------------------
    DynamicLandscapeBackground(
      modifier = Modifier.fillMaxSize(),
      isVisible = isPageVisible,
      config = landscapeConfig,
      clockState = landscapeClock,
      motionState = landscapeMotion,
      characterOverlay = {
        BoxWithConstraints(
          modifier = Modifier.fillMaxSize(),
        ) {
          // Pies sobre la pradera del primer plano (no en el borde de la cresta, y = 0.7868,
          // que lo dejaba al filo del valle): en la referencia la figura pisa el césped cercano.
          val groundY = maxHeight * CHARACTER_GROUND_FRACTION

          // Minecraft3DPlayer escala el modelo (32 unidades) al 72 % del alto de su caja y lo
          // centra con el pivote raíz desplazado 8 unidades: los pies quedan en el 86 % del
          // alto y la coronilla en el 14 %.
          val steveTopY = groundY - CHARACTER_BOX_HEIGHT * CHARACTER_FEET_FRACTION

          Box(
            modifier = Modifier
              .align(Alignment.TopCenter)
              .offset(y = steveTopY),
            contentAlignment = Alignment.Center,
          ) {
            Box(
              modifier = Modifier.size(width = CHARACTER_BOX_WIDTH, height = CHARACTER_BOX_HEIGHT),
              contentAlignment = Alignment.Center,
            ) {
              // La sombra la proyecta el propio render del jugador (Minecraft3DPlayer).
              Minecraft3DPlayer(
                skinBitmap = skinBitmap,
                isSlim = isSlim,
                activeAnimation = activeAnimation,
                lookTarget = lookTarget,
                isActive = isPageVisible,
                modifier = Modifier.fillMaxSize(),
                onCharacterTapped = {
                  if (activeAnimation == Player3DAnimation.IDLE) {
                    triggerAnimation(Player3DAnimation.WAVE, "¡Hola!")
                  } else {
                    triggerAnimation(Player3DAnimation.IDLE)
                  }
                },
                onRadialOpenChanged = onRadialOpenChanged,
                onEmoteSelected = { anim ->
                  val msg = when (anim) {
                    Player3DAnimation.WAVE -> "¡Hola!"
                    Player3DAnimation.CLAP -> "¡Aplausos!"
                    Player3DAnimation.CHEER -> "¡Victoria!"
                    Player3DAnimation.DANCE -> "¡A bailar!"
                    Player3DAnimation.ZOMBIE -> "¡Zombi!"
                    Player3DAnimation.SNEAK -> "Sigilo"
                    Player3DAnimation.WALK -> "Caminar"
                    Player3DAnimation.IDLE -> null
                  }
                  triggerAnimation(anim, msg)
                },
              )

              // Gamertag idéntico al de Minecraft (rectángulo plano traslúcido, fuente pixelada Mojangles y sombra dura)
              val minecraftGamertagFont = remember { FontFamily(Font(R.font.mojangles, FontWeight.Normal)) }
              Surface(
                onClick = { if (canRenameOffline) showRenameDialog = true else onNavigateToLocker() },
                shape = RoundedCornerShape(0.dp),
                color = Color(0x66000000),
                border = null,
                shadowElevation = 0.dp,
                modifier = Modifier
                  .align(Alignment.TopCenter)
                  .offset(y = NAMETAG_TOP_OFFSET),
              ) {
                Text(
                  text = if (useMicrosoftAccount && !accountName.isNullOrBlank()) accountName else offlineProfileName.ifBlank { "Player" },
                  fontFamily = minecraftGamertagFont,
                  fontSize = 13.sp,
                  color = Color.White,
                  style = androidx.compose.ui.text.TextStyle(
                    shadow = androidx.compose.ui.graphics.Shadow(
                      color = Color(0xFF3F3F3F),
                      offset = Offset(2f, 2f),
                      blurRadius = 0f,
                    ),
                  ),
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
              }

              // Bocadillo de diálogo / reacción animada
              if (balloonText != null) {
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = ObsidianColors.Panel.copy(alpha = 0.95f),
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)),
                  shadowElevation = 6.dp,
                  modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = NAMETAG_TOP_OFFSET - 32.dp),
                ) {
                  Text(
                    text = balloonText ?: "",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                  )
                }
              }
            }
          }
        }
      },
    )

    // Viñeta cinemática fija: oscurece suavemente las esquinas con tinte cálido y centra la mirada.
    Box(
      modifier = Modifier
        .fillMaxSize()
        .drawBehind {
          drawRect(
            brush = androidx.compose.ui.graphics.Brush.radialGradient(
              colors = listOf(Color.Transparent, Color.Transparent, Color(0x47160B14)),
              center = androidx.compose.ui.geometry.Offset(size.width * 0.48f, size.height * 0.46f),
              radius = size.maxDimension * 0.62f,
            ),
          )
        },
    )

    // Degradado inferior fijo: asienta el panel de juego sobre la escena sin taparla.
    Box(
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .height(150.dp)
        .background(
          androidx.compose.ui.graphics.Brush.verticalGradient(
            colors = listOf(Color.Transparent, Color(0x88140C16)),
          ),
        ),
    )

    // Contenedor principal de controles de UI a pantalla completa de borde a borde
    Box(
      modifier = Modifier.fillMaxSize(),
    ) {

    // -------------------------------------------------------------------------
    // 2. PARTE SUPERIOR CENTRAL: Banners de estado y alertas (NUNCA SE ESCONDEN)
    // -------------------------------------------------------------------------
    Column(
      modifier = Modifier
        .align(Alignment.TopCenter)
        .padding(top = 56.dp, start = 16.dp, end = 16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (storageError != null) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
          modifier = Modifier.widthIn(max = 520.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = storageError,
              fontSize = 13.sp,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.weight(1f),
            )
            ObsidianButton(
              onClick = onRetryStorage,
              style = ObsidianButtonStyle.Secondary,
              modifier = Modifier.heightIn(min = 44.dp),
            ) {
              Text(stringResource(R.string.action_retry), fontSize = 13.sp)
            }
          }
        }
      }

      if (remoteResourceProgress > 0 && importing) {
        Surface(
          color = ObsidianColors.Panel.copy(alpha = 0.95f),
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
          modifier = Modifier.widthIn(max = 420.dp),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = stringResource(R.string.play_installing_resources),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "$remoteResourceProgress%",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            LinearProgressIndicator(
              progress = { remoteResourceProgress / 100f },
              modifier = Modifier.fillMaxWidth().height(4.dp),
              color = MaterialTheme.colorScheme.primary,
              trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
          }
        }
      }

      if (!resourcesInstalled && !importing) {
        Surface(
          color = ObsidianColors.Panel.copy(alpha = 0.94f),
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, ObsidianColors.Warning),
          modifier = Modifier.widthIn(max = 480.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              painter = painterResource(ObsidianKitR.drawable.obsidian_06_icons_normal_info),
              contentDescription = null,
              tint = ObsidianColors.Warning,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = stringResource(R.string.play_download_resources_hint),
              fontSize = 13.sp,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
            ObsidianButton(
              onClick = onDownloadResources,
              style = ObsidianButtonStyle.Compact,
              modifier = Modifier.heightIn(min = 44.dp),
            ) {
              Text(stringResource(R.string.play_button_download), fontSize = 13.sp)
            }
          }
        }
      }
    }

    // -------------------------------------------------------------------------
    // 3. HUD ESTILO CONSOLA: Versión discreta + botón JUGAR en esquinas espejadas
    // -------------------------------------------------------------------------
    val versionStatusBlock = @Composable {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = stringResource(R.string.play_obsidian_version, dev.obsidianreborn.android.BuildConfig.VERSION_NAME),
          fontFamily = ObsidianType.Ui,
          fontSize = 12.sp,
          fontWeight = FontWeight.Medium,
          color = Color(0xFFEBE4D8),
          style = androidx.compose.ui.text.TextStyle(
            shadow = androidx.compose.ui.graphics.Shadow(
              color = Color(0xCC000000),
              offset = Offset(0f, 1.5f),
              blurRadius = 3.5f,
            ),
          ),
        )
        if (prewarmLoading) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            CircularProgressIndicator(
              modifier = Modifier.size(12.dp),
              strokeWidth = 1.8.dp,
              color = ObsidianColors.Action,
              trackColor = ObsidianColors.Outline,
            )
            Text(
              text = stringResource(R.string.play_preparing_game),
              fontFamily = ObsidianType.Ui,
              fontSize = 12.sp,
              color = Color(0xFFEBE4D8),
              style = androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(
                  color = Color(0xCC000000),
                  offset = Offset(0f, 1.5f),
                  blurRadius = 3.5f,
                ),
              ),
            )
          }
        }
      }
    }

    if (isLandscape) {
      Box(
        modifier = Modifier
          .align(if (menuOnRight) Alignment.BottomEnd else Alignment.BottomStart)
          .padding(horizontal = 14.dp, vertical = 10.dp),
      ) {
        versionStatusBlock()
      }
      Box(
        modifier = Modifier
          .align(if (menuOnRight) Alignment.BottomStart else Alignment.BottomEnd)
          .padding(horizontal = 14.dp, vertical = 14.dp)
          .width(216.dp),
      ) {
        PlayPrimaryButton(
          isReadyToPlay = isReadyToPlay,
          launchingGame = launchingGame,
          importing = importing,
          buttonEnabled = buttonEnabled,
          onPrimaryAction = buttonAction,
        )
      }
    } else {
      Box(
        modifier = Modifier
          .align(Alignment.BottomStart)
          .padding(start = 16.dp, bottom = 76.dp),
      ) {
        versionStatusBlock()
      }
      Box(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 16.dp),
      ) {
        PlayPrimaryButton(
          isReadyToPlay = isReadyToPlay,
          launchingGame = launchingGame,
          importing = importing,
          buttonEnabled = buttonEnabled,
          onPrimaryAction = buttonAction,
        )
      }
    }
  }
}

  // ---------------------------------------------------------------------------
  // DIÁLOGOS CONTEXTUALES
  // ---------------------------------------------------------------------------

  // Diálogo: Editar nombre (toque sobre el nombre)
  if (showRenameDialog && offlineProfiles != null) {
    RenameOfflineProfileDialog(
      profiles = offlineProfiles,
      onRename = onOfflineProfileRename,
      onDismiss = { showRenameDialog = false },
    )
  }
}

@Composable
private fun PlayPrimaryButton(
  isReadyToPlay: Boolean,
  launchingGame: Boolean,
  importing: Boolean,
  buttonEnabled: Boolean,
  onPrimaryAction: () -> Unit,
) {
  ObsidianButton(
    onClick = onPrimaryAction,
    enabled = buttonEnabled,
    style = ObsidianButtonStyle.Primary,
    shape = RoundedCornerShape(8.dp),
    modifier = Modifier
      .fillMaxWidth()
      .height(54.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (launchingGame || importing) {
        CircularProgressIndicator(
          modifier = Modifier.size(22.dp),
          color = MaterialTheme.colorScheme.onPrimary,
          strokeWidth = 2.5.dp,
        )
      } else {
        Icon(
          painter = painterResource(ObsidianKitR.drawable.obsidian_06_icons_normal_play),
          contentDescription = null,
          modifier = Modifier.size(24.dp),
        )
      }
      Text(
        text = if (isReadyToPlay) {
          if (launchingGame) stringResource(R.string.play_starting_game) else stringResource(R.string.play_button_play)
        } else {
          stringResource(R.string.play_button_download)
        },
        fontFamily = ObsidianType.Display,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
      )
    }
  }
}


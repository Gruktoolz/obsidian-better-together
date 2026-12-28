package dev.obsidianreborn.android.ui

import java.io.File
import org.json.JSONObject
import dev.obsidianreborn.android.storage.ObsidianStorage
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import dev.obsidian.uikit.ObsidianNavigationRail
import dev.obsidian.uikit.ObsidianNavigationRailItem
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Surface
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.animateContentSize

import dev.obsidianreborn.android.BuildConfig
import dev.obsidianreborn.android.diagnostics.Diagnostics
import dev.obsidianreborn.android.R
import dev.obsidianreborn.android.LauncherLanguageManager
import androidx.compose.ui.res.stringResource
import dev.obsidian.uikit.R as ObsidianKitR
import dev.obsidianreborn.android.OfflineProfileStore
import dev.obsidianreborn.android.OfflineProfiles
import dev.obsidian.uikit.ObsidianTheme
import dev.obsidian.uikit.ObsidianColors
import dev.obsidian.uikit.ObsidianMeasures
import dev.obsidian.uikit.ObsidianType
import dev.obsidian.uikit.ObsidianButton
import dev.obsidian.uikit.ObsidianButtonStyle
import dev.obsidian.uikit.ObsidianBrandBackground
import dev.obsidian.uikit.ObsidianCard
import dev.obsidian.uikit.ObsidianDialog
import dev.obsidian.uikit.ObsidianFilterChip
import dev.obsidian.uikit.ObsidianNavigationBar
import dev.obsidian.uikit.ObsidianNavigationItem
import dev.obsidian.uikit.ObsidianOutlinedButton
import dev.obsidian.uikit.ObsidianRadioButton
import dev.obsidian.uikit.ObsidianSwitch
import dev.obsidian.uikit.ObsidianTab
import dev.obsidian.uikit.ObsidianTabRow
import dev.obsidian.uikit.ObsidianTextButton
import dev.obsidian.uikit.ObsidianTextField
import dev.obsidian.uikit.ObsidianAccordion
import dev.obsidianreborn.android.storage.ResourcePackInfo
import dev.obsidianreborn.android.storage.ObsidianModInfo
import dev.obsidianreborn.android.storage.ShaderPackInfo
import dev.obsidianreborn.android.storage.RegistryContent
import dev.obsidianreborn.android.storage.ModrinthContent
import dev.obsidianreborn.android.storage.GameInstance
import dev.obsidianreborn.android.storage.GameInstances
import dev.obsidianreborn.android.storage.SkinManager
import dev.obsidianreborn.android.ui.background.DynamicLandscapeConfig
import dev.obsidianreborn.android.ui.launcher.AnuncioBanner
import dev.obsidianreborn.android.ui.launcher.AvisoPopup
import dev.obsidianreborn.android.ui.launcher.AvisosLista
import dev.obsidianreborn.android.ui.launcher.renderPlayerBustBitmap
import androidx.lifecycle.compose.currentStateAsState
import dev.obsidianreborn.android.ui.background.rememberLandscapeClock
import dev.obsidianreborn.android.ui.background.rememberParallaxMotion
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.ColorFilter
import dev.obsidian.uikit.ObsidianHeroBanner
import dev.obsidian.uikit.ObsidianCategoryBanner
import dev.obsidian.uikit.ObsidianContentThumbnail
import dev.obsidian.uikit.ObsidianIllustratedEmptyState
import dev.obsidian.uikit.ObsidianImageCard
import dev.obsidian.uikit.ObsidianDecorativeOverlay

internal enum class LauncherTab(val title: String, @androidx.annotation.StringRes val titleRes: Int) {
  Play("Jugar", R.string.tab_play),
  Servers("Servidores", R.string.tab_servers),
  Content("Contenido", R.string.tab_content),
  Profiles("Perfiles", R.string.tab_profiles),
  Settings("Opciones", R.string.tab_settings),
}


private val OPTIONS_HEADER_HEIGHT = 52.dp
private val SIDE_MENU_EXPANDED_WIDTH = 162.dp
private val SIDE_MENU_COLLAPSED_WIDTH = 66.dp
private val SIDE_CARD_HEIGHT = 48.dp
private val SIDE_CARD_GAP = 6.dp

@Composable
fun LauncherScreen(
  launcherLanguage: String = LauncherLanguageManager.LANGUAGE_SYSTEM,
  onLauncherLanguageChange: (String) -> Unit = {},
  resourceStatus: String? = null,
  automaticResourcesAvailable: Boolean = false,
  remoteResourceProgress: Int = 0,
  onDownloadResources: () -> Unit = {},
  detailedRecording: Boolean = true,
  onDetailedRecordingChange: (Boolean) -> Unit = {},
  onOpenFiles: () -> Unit = {},
  onOpenDiscord: () -> Unit = {},
  onOpenGitHub: () -> Unit = {},
  queueStatus: dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager.QueueStatus,
  onConfigureConsent: () -> Unit = {},
  onRetryPendingReports: () -> Unit = {},
  uploadingReports: Boolean = false,
  onClearLocalReports: () -> Unit = {},
  showConsentDialog: Boolean = false,
  onConsentGranted: () -> Unit = {},
  onConsentDenied: () -> Unit = {},
  // obsidian:hook usuarios
  onDeleteMyData: () -> Unit = {}, // obsidian:hook usuarios
  // obsidian:hook usuarios - the pop-up (once per notice), the bell with the kept notices and the greeting's nickname.
  avisoPopup: dev.obsidianreborn.android.announcements.Anuncio? = null,
  onAvisoPopupCerrar: () -> Unit = {},
  avisosGuardados: List<dev.obsidianreborn.android.announcements.Anuncio> = emptyList(),
  avisosSinLeer: Int = 0,
  onAvisosAbiertos: () -> Unit = {},
  apodo: String = "",
  updateStatus: String = "",
  updateAvailable: Boolean = false,
  checkingUpdate: Boolean = false,
  downloadingUpdate: Boolean = false,
  updateProgress: Int = 0,
  onCheckUpdates: () -> Unit = {},
  onInstallUpdate: () -> Unit = {},
  anuncios: List<dev.obsidianreborn.android.announcements.Anuncio> = emptyList(),
  onAnuncioAbrir: (String) -> Unit = {},
  onAnuncioCerrar: (dev.obsidianreborn.android.announcements.Anuncio) -> Unit = {},
  resourcesInstalled: Boolean,
  storageReady: Boolean,
  storageError: String?,
  launchingGame: Boolean,
  onRetryStorage: () -> Unit,
  importing: Boolean,
  accountName: String?,
  microsoftSessionAvailable: Boolean,
  offlineProfiles: OfflineProfiles,
  gameInstances: GameInstances,
  useMicrosoftAccount: Boolean,
  signingIn: Boolean,
  signInCode: String?,
  verificationUri: String?,
  signInError: String?,
  onImportResources: () -> Unit,
  onPlay: () -> Unit,
  onJoinServer: (String) -> Unit = {},
  onSignIn: () -> Unit,
  onCancelSignIn: () -> Unit,
  onOpenVerification: () -> Unit,
  onCopyCode: () -> Unit,
  onDismissSignInError: () -> Unit,
  onSignOut: () -> Unit,
  onOfflineProfileAdd: (String) -> Unit,
  onOfflineProfileSelect: (String) -> Unit,
  onOfflineProfileRemove: () -> Unit,
  onOfflineProfileRename: (old: String, new: String) -> Boolean = { _, _ -> false },
  onGameInstanceCreate: (String) -> Boolean,
  onGameInstanceSelect: (String) -> Unit,
  onGameInstanceDelete: (String) -> Unit,
  onUseMicrosoftAccountChange: (Boolean) -> Unit,
  resourcePacks: List<ResourcePackInfo> = emptyList(),
  resourcePackStatus: String? = null,
  importingResourcePack: Boolean = false,
  obsidianMods: List<ObsidianModInfo> = emptyList(),
  registryContent: List<RegistryContent> = emptyList(),
  registryStatus: String? = null,
  registryLoading: Boolean = false,
  registryInstallingId: String? = null,
  onLoadRegistry: () -> Unit = {},
  onInstallRegistryContent: (RegistryContent) -> Unit = {},
  modrinthContent: List<ModrinthContent> = emptyList(),
  modrinthLoading: Boolean = false,
  modrinthStatus: String? = null,
  modrinthInstallingId: String? = null,
  onSearchModrinth: (String, String, String) -> Unit = { _, _, _ -> },
  onInstallModrinthContent: (ModrinthContent) -> Unit = {},
  onImportResourcePack: () -> Unit = {},
  onToggleResourcePack: (String, Boolean) -> Unit = { _, _ -> },
  onDeleteResourcePack: (String) -> Unit = {},
  onImportMod: () -> Unit = {},
  onToggleMod: (String, Boolean) -> Unit = { _, _ -> },
  onDeleteMod: (String, String) -> Unit = { _, _ -> },
  shaderPacks: List<ShaderPackInfo> = emptyList(),
  onImportShaderPack: () -> Unit = {},
  onToggleShaderPack: (String, Boolean) -> Unit = { _, _ -> },
  onDeleteShaderPack: (String) -> Unit = {},
  onSaveShaderOption: (String, String, String) -> Unit = { _, _, _ -> },
  onResetShaderOptions: (String) -> Unit = {},
  onSetShaderProfile: (String, String) -> Unit = { _, _ -> },
  onReorderResourcePack: (String, Boolean) -> Unit = { _, _ -> },
  onAdoptContent: (String, String) -> Unit = { _, _ -> },
  skinUpdateTrigger: Int = 0,
  onSelectSkin: () -> Unit = {},
  onResetSkin: () -> Unit = {},
) {
  var showSettings by rememberSaveable { mutableStateOf(false) }
  // obsidian:hook usuarios
  var showAvisos by rememberSaveable { mutableStateOf(false) } // obsidian:hook usuarios
  var radialWheelOpen by remember { mutableStateOf(false) }
  val pagerState = rememberPagerState(initialPage = 0) { 4 }
  val coroutineScope = rememberCoroutineScope()
  val context = LocalContext.current
  // El reloj y el estado de movimiento viven por encima del HorizontalPager:
  // las páginas fuera de pantalla pueden salir de composición y volver a entrar.
  val landscapeConfig = remember { DynamicLandscapeConfig() }
  // Con la app en segundo plano (o la pantalla apagada) no avanza nada del fondo.
  val lifecycleState by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    .currentStateAsState()
  val appInForeground = lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
  val landscapeVisible = appInForeground && !showSettings && pagerState.currentPage == 0
  val landscapeClock = rememberLandscapeClock(
    config = landscapeConfig,
    isVisible = landscapeVisible,
  )
  val landscapeMotion = rememberParallaxMotion(
    config = landscapeConfig,
    clockState = landscapeClock,
    isVisible = landscapeVisible,
  )

  // Render sólido del busto 3D actual para el botón Perfiles del menú lateral
  val activeSkinOwner = if (useMicrosoftAccount && !accountName.isNullOrBlank() &&
    SkinManager.hasCustomSkin(context, dev.obsidianreborn.android.storage.AccountSkin.key(accountName))) {
    dev.obsidianreborn.android.storage.AccountSkin.key(accountName)
  } else offlineProfiles.selected
  val activeBustBitmap = remember(activeSkinOwner, skinUpdateTrigger) {
    val isSlim = SkinManager.getPreferredModel(context, activeSkinOwner)
    val skin = SkinManager.loadSkinOrDefault(context, activeSkinOwner, isSlim)
    renderPlayerBustBitmap(context, skin, isSlim, 128).asImageBitmap()
  }

  LaunchedEffect(pagerState.currentPage, showSettings) {
    val pageName = if (showSettings) "Settings" else when (pagerState.currentPage) {
      0 -> "Play"
      1 -> "Servers"
      2 -> "Content"
      3 -> "Profiles"
      else -> "Unknown"
    }
    Diagnostics.record("launcher_screen_changed", pageName)
  }

  val configuration = LocalConfiguration.current
  val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
  val cameraOnLeft = rememberCameraOnLeft()
  val menuOnRight = isLandscape && cameraOnLeft

  // Manejo de retroceso nativo: vuelve de Opciones o vuelve a Jugar
  BackHandler(enabled = showSettings || pagerState.currentPage != 0) {
    if (showSettings) {
      showSettings = false
    } else {
      coroutineScope.launch { pagerState.animateScrollToPage(0) }
    }
  }

  ObsidianTheme {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
      Box(Modifier.fillMaxSize()) {
        ObsidianBrandBackground()

        Box(modifier = Modifier.fillMaxSize()) {
          if (showSettings) {
            // -----------------------------------------------------------------
            // PANTALLA DEDICADA DE OPCIONES
            // -----------------------------------------------------------------
            Box(
              modifier = Modifier
                .zIndex(1f)
                .fillMaxWidth()
                .background(ObsidianColors.Background),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(OPTIONS_HEADER_HEIGHT)
                  .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showSettings = false }
                    .padding(horizontal = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Image(
                    painter = painterResource(ObsidianKitR.drawable.obsidian_06_icons_normal_arrow_back),
                    contentDescription = stringResource(R.string.action_back),
                    modifier = Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(ObsidianColors.Text),
                  )
                  Text(
                    text = stringResource(R.string.action_back),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ObsidianColors.Text,
                  )
                }

                Text(
                  text = stringResource(R.string.settings_title),
                  fontFamily = ObsidianType.Display,
                  fontSize = 18.sp,
                  fontWeight = FontWeight.Bold,
                  color = ObsidianColors.Text,
                )

                Spacer(Modifier.width(72.dp))
              }
              Box(
                modifier = Modifier
                  .align(Alignment.BottomCenter)
                  .fillMaxWidth()
                  .height(1.dp)
                  .background(ObsidianColors.OutlineSubtle),
              )
            }

            Box(
              modifier = Modifier
                .fillMaxSize()
                .padding(top = OPTIONS_HEADER_HEIGHT)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
              SettingsPage(
                accountName = accountName,
                microsoftSessionAvailable = microsoftSessionAvailable,
                onSignIn = onSignIn,
                onSignOut = onSignOut,
                launcherLanguage = launcherLanguage,
                onLauncherLanguageChange = onLauncherLanguageChange,
                detailedRecording = detailedRecording,
                queueStatus = queueStatus,
                onConfigureConsent = onConfigureConsent,
                onRetryPendingReports = onRetryPendingReports,
                uploadingReports = uploadingReports,
                onClearLocalReports = onClearLocalReports,
                updateStatus = updateStatus,
                updateAvailable = updateAvailable,
                checkingUpdate = checkingUpdate,
                downloadingUpdate = downloadingUpdate,
                updateProgress = updateProgress,
                onCheckUpdates = onCheckUpdates,
                onInstallUpdate = onInstallUpdate,
                onOpenFiles = onOpenFiles,
                onOpenDiscord = onOpenDiscord,
                onOpenGitHub = onOpenGitHub,
                resourcesInstalled = resourcesInstalled,
                resourceStatus = resourceStatus,
                storageReady = storageReady,
                storageError = storageError,
                importing = importing,
                remoteResourceProgress = remoteResourceProgress,
                onDownloadResources = onDownloadResources,
                onImportResources = onImportResources,
                onRetryStorage = onRetryStorage,
              )
            }
          } else {
            val isPlayPage = pagerState.currentPage == 0
            var sideHoveredIndex by remember { mutableIntStateOf(-1) }
            val sideLabels = listOf(
              stringResource(R.string.tab_play),
              stringResource(R.string.tab_servers),
              stringResource(R.string.tab_content),
              stringResource(R.string.tab_profiles),
            )

            // -----------------------------------------------------------------
            // PAGER PRINCIPAL (4 PANTALLAS: JUGAR · SERVIDORES · CONTENIDO · PERFILES)
            // -----------------------------------------------------------------
            HorizontalPager(
              state = pagerState,
              userScrollEnabled = !radialWheelOpen,
              modifier = Modifier.fillMaxSize(),
            ) { pageIndex ->
              val contentModifier = if (isLandscape) {
                if (menuOnRight) {
                  Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, top = 6.dp, end = SIDE_MENU_COLLAPSED_WIDTH, bottom = 6.dp)
                } else {
                  Modifier
                    .fillMaxSize()
                    .padding(start = SIDE_MENU_COLLAPSED_WIDTH, top = 6.dp, end = 10.dp, bottom = 6.dp)
                }
              } else {
                Modifier
                  .fillMaxSize()
                  .padding(top = 62.dp, start = 10.dp, end = 10.dp, bottom = 6.dp)
              }

              when (pageIndex) {
                0 -> {
                  Box(modifier = Modifier.fillMaxSize()) {
                    PlayPage(
                      resourcesInstalled = resourcesInstalled,
                      storageReady = storageReady,
                      storageError = storageError,
                      launchingGame = launchingGame,
                      onRetryStorage = onRetryStorage,
                      importing = importing,
                      remoteResourceProgress = remoteResourceProgress,
                      accountName = accountName,
                      offlineProfileName = offlineProfiles.selected,
                      offlineProfiles = offlineProfiles,
                      useMicrosoftAccount = useMicrosoftAccount,
                      microsoftSessionAvailable = microsoftSessionAvailable,
                      onOfflineProfileSelect = onOfflineProfileSelect,
                      onOfflineProfileAdd = onOfflineProfileAdd,
                      onOfflineProfileRename = onOfflineProfileRename,
                      onUseMicrosoftAccountChange = onUseMicrosoftAccountChange,
                      onImportResources = onImportResources,
                      onDownloadResources = onDownloadResources,
                      automaticResourcesAvailable = automaticResourcesAvailable,
                      onPlay = onPlay,
                      resourceStatus = resourceStatus,
                      onConfigureProfile = { coroutineScope.launch { pagerState.animateScrollToPage(3) } },
                      onNavigateToResources = { coroutineScope.launch { pagerState.animateScrollToPage(2) } },
                      onNavigateToLocker = { coroutineScope.launch { pagerState.animateScrollToPage(3) } },
                      instanceName = gameInstances.selected.name,
                      isDefaultInstance = gameInstances.selected.isDefault,
                      skinUpdateTrigger = skinUpdateTrigger,
                      isPageVisible = landscapeVisible,
                      landscapeConfig = landscapeConfig,
                      landscapeClock = landscapeClock,
                      landscapeMotion = landscapeMotion,
                      menuOnRight = menuOnRight,
                      onRadialOpenChanged = { radialWheelOpen = it },
                    )
                    AnuncioBanner(
                      anuncios = anuncios,
                      onAbrir = onAnuncioAbrir,
                      onCerrar = onAnuncioCerrar,
                      modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(
                          top = if (isLandscape) 12.dp else 64.dp,
                          start = if (!isLandscape) 12.dp else if (menuOnRight) 72.dp else SIDE_MENU_EXPANDED_WIDTH,
                          end = if (!isLandscape) 64.dp else if (menuOnRight) SIDE_MENU_EXPANDED_WIDTH else 72.dp,
                        ),
                    )
                  }
                }
                1 -> {
                  Box(modifier = contentModifier) {
                    ServersPage(
                      modifier = Modifier.fillMaxSize(),
                      selectedInstance = gameInstances.selected,
                      useMicrosoftAccount = useMicrosoftAccount,
                      accountName = accountName,
                      launchingGame = launchingGame,
                      menuOnRight = menuOnRight,
                      onJoinServer = onJoinServer,
                      onNavigateToProfiles = { coroutineScope.launch { pagerState.animateScrollToPage(3) } },
                    )
                  }
                }
                2 -> {
                  Box(modifier = contentModifier) {
                    ContentPage(
                      resourcePacks = resourcePacks,
                      resourcePackStatus = resourcePackStatus,
                      importingResourcePack = importingResourcePack,
                      obsidianMods = obsidianMods,
                      registryContent = registryContent,
                      registryStatus = registryStatus,
                      registryLoading = registryLoading,
                      registryInstallingId = registryInstallingId,
                      onLoadRegistry = onLoadRegistry,
                      onInstallRegistryContent = onInstallRegistryContent,
                      modrinthContent = modrinthContent,
                      modrinthLoading = modrinthLoading,
                      modrinthStatus = modrinthStatus,
                      modrinthInstallingId = modrinthInstallingId,
                      onSearchModrinth = onSearchModrinth,
                      onInstallModrinthContent = onInstallModrinthContent,
                      onImportResourcePack = onImportResourcePack,
                      onToggleResourcePack = onToggleResourcePack,
                      onDeleteResourcePack = onDeleteResourcePack,
                      onImportMod = onImportMod,
                      onToggleMod = onToggleMod,
                      onDeleteMod = onDeleteMod,
                      shaderPacks = shaderPacks,
                      onAdoptContent = onAdoptContent,
                      onImportShaderPack = onImportShaderPack,
                      onToggleShaderPack = onToggleShaderPack,
                      onDeleteShaderPack = onDeleteShaderPack,
                      onSaveShaderOption = onSaveShaderOption,
                      onResetShaderOptions = onResetShaderOptions,
                      onSetShaderProfile = onSetShaderProfile,
                      onReorderResourcePack = onReorderResourcePack,
                      selectedInstance = gameInstances.selected,
                      menuOnRight = menuOnRight,
                      onOpenFiles = onOpenFiles,
                    )
                  }
                }
                3 -> {
                  Box(modifier = contentModifier) {
                    VersionAndProfilePage(
                      menuOnRight = menuOnRight,
                      accountName = accountName,
                      microsoftSessionAvailable = microsoftSessionAvailable,
                      offlineProfiles = offlineProfiles,
                      gameInstances = gameInstances,
                      useMicrosoftAccount = useMicrosoftAccount,
                      skinUpdateTrigger = skinUpdateTrigger,
                      onSignIn = onSignIn,
                      onSignOut = onSignOut,
                      onOfflineProfileAdd = onOfflineProfileAdd,
                      onOfflineProfileSelect = onOfflineProfileSelect,
                      onOfflineProfileRemove = onOfflineProfileRemove,
                      onOfflineProfileRename = onOfflineProfileRename,
                      onGameInstanceCreate = onGameInstanceCreate,
                      onGameInstanceSelect = onGameInstanceSelect,
                      onGameInstanceDelete = onGameInstanceDelete,
                      onUseMicrosoftAccountChange = onUseMicrosoftAccountChange,
                      onSelectSkin = onSelectSkin,
                      onResetSkin = onResetSkin,
                    )
                  }
                }
              }
            }

            // -----------------------------------------------------------------
            // MENÚ LATERAL DE CONSOLA (ESPEJADO SEGÚN LA CÁMARA) O FILA SUPERIOR EN VERTICAL
            // -----------------------------------------------------------------
            if (isLandscape) {
              if (isPlayPage) {
                Box(
                  modifier = Modifier
                    .zIndex(1.5f)
                    .align(if (menuOnRight) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(224.dp)
                    .background(
                      Brush.horizontalGradient(
                        colorStops = if (menuOnRight) {
                          arrayOf(
                            0.0f to Color.Transparent,
                            0.42f to Color(0x70120E0C),
                            1.0f to Color(0xC4120E0C),
                          )
                        } else {
                          arrayOf(
                            0.0f to Color(0xC4120E0C),
                            0.58f to Color(0x70120E0C),
                            1.0f to Color.Transparent,
                          )
                        },
                      ),
                    ),
                )
              } else {
                Box(
                  modifier = Modifier
                    .zIndex(1.5f)
                    .align(if (menuOnRight) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(
                      start = if (menuOnRight) 0.dp else SIDE_MENU_COLLAPSED_WIDTH - 2.dp,
                      end = if (menuOnRight) SIDE_MENU_COLLAPSED_WIDTH - 2.dp else 0.dp,
                    )
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(ObsidianColors.OutlineSubtle),
                )
              }
              ConsoleSideMenu(
                currentPage = pagerState.currentPage,
                onScene = isPlayPage,
                collapsed = !isPlayPage,
                menuOnRight = menuOnRight,
                bustBitmap = activeBustBitmap,
                onSelectPage = { idx -> coroutineScope.launch { pagerState.animateScrollToPage(idx) } },
                onHoverChange = { sideHoveredIndex = it },
                modifier = Modifier
                  .zIndex(2f)
                  .align(if (menuOnRight) Alignment.CenterEnd else Alignment.CenterStart)
                  .padding(start = if (menuOnRight) 0.dp else 6.dp, end = if (menuOnRight) 6.dp else 0.dp),
              )
              if (!isPlayPage && sideHoveredIndex in 0..3) {
                Box(
                  modifier = Modifier
                    .zIndex(5f)
                    .align(if (menuOnRight) Alignment.CenterEnd else Alignment.CenterStart)
                    .offset(y = (-81 + sideHoveredIndex * 54).dp)
                    .padding(
                      start = if (menuOnRight) 0.dp else SIDE_MENU_COLLAPSED_WIDTH + 6.dp,
                      end = if (menuOnRight) SIDE_MENU_COLLAPSED_WIDTH + 6.dp else 0.dp,
                    )
                    .clip(RoundedCornerShape(6.dp))
                    .background(ObsidianColors.Raised)
                    .border(1.dp, Color.White.copy(alpha = 0.38f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                  Text(
                    text = sideLabels[sideHoveredIndex],
                    fontFamily = ObsidianType.Display,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                  )
                }
              }
            } else {
              ConsoleTopStripPortrait(
                currentPage = pagerState.currentPage,
                onScene = isPlayPage,
                collapsed = !isPlayPage,
                bustBitmap = activeBustBitmap,
                onSelectPage = { idx -> coroutineScope.launch { pagerState.animateScrollToPage(idx) } },
                modifier = Modifier
                  .zIndex(2f)
                  .align(Alignment.TopStart)
                  .padding(top = 10.dp, start = 10.dp, end = 60.dp),
              )
            }

            // -----------------------------------------------------------------
            // BOTÓN HAMBURGUESA (≡) EN ESQUINA CONTRARIA AL MENÚ -> OPCIONES
            // -----------------------------------------------------------------
            HamburgerOptionsButton(
              onScene = isPlayPage,
              onClick = { showSettings = true },
              modifier = Modifier
                .zIndex(3f)
                .align(if (isLandscape && menuOnRight) Alignment.TopStart else Alignment.TopEnd)
                .padding(
                  top = 10.dp,
                  start = if (isLandscape && menuOnRight) 12.dp else 0.dp,
                  end = if (isLandscape && menuOnRight) 0.dp else 12.dp,
                ),
            )
            // obsidian:hook usuarios - the bell: the notices kept on the phone, beside the menu button (home screen only).
            if (isPlayPage) {
              AvisosCampana(
                sinLeer = avisosSinLeer,
                onClick = { showAvisos = true; onAvisosAbiertos() },
                modifier = Modifier
                  .zIndex(3f)
                  .align(if (isLandscape && menuOnRight) Alignment.TopStart else Alignment.TopEnd)
                  .padding(
                    top = 10.dp,
                    start = if (isLandscape && menuOnRight) 64.dp else 0.dp,
                    end = if (isLandscape && menuOnRight) 0.dp else 64.dp,
                  ),
              )
            }
          }
        }

      // obsidian:hook usuarios - the pop-up for a notice not seen yet, and the list the bell opens.
      if (avisoPopup != null && !showConsentDialog && !showAvisos) {
        AvisoPopup(aviso = avisoPopup, apodo = apodo, onAbrir = onAnuncioAbrir, onCerrar = onAvisoPopupCerrar)
      }
      if (showAvisos) {
        AvisosLista(avisos = avisosGuardados, onAbrir = onAnuncioAbrir, onCerrar = { showAvisos = false })
      }
      if (showConsentDialog) {
          ObsidianDialog(
            onDismissRequest = onConsentDenied,
            title = { Text(stringResource(R.string.consent_dialog_title)) },
            text = {
              Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                  stringResource(R.string.consent_dialog_intro),
                  style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                  stringResource(R.string.consent_dialog_what_data_title),
                  fontWeight = FontWeight.SemiBold,
                  style = MaterialTheme.typography.bodySmall,
                )
                Text(
                  stringResource(R.string.consent_dialog_bullet_1) +
                  stringResource(R.string.consent_dialog_bullet_2) +
                  stringResource(R.string.consent_dialog_bullet_3) +
                  stringResource(R.string.consent_dialog_bullet_4) +
                  stringResource(R.string.consent_dialog_bullet_5) +
                  stringResource(R.string.consent_dialog_bullet_6) +
                  // obsidian:hook usuarios
                  stringResource(R.string.consent_dialog_bullet_7), // obsidian:hook usuarios
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  stringResource(R.string.consent_dialog_privacy_title),
                  fontWeight = FontWeight.SemiBold,
                  style = MaterialTheme.typography.bodySmall,
                )
                Text(
                  stringResource(R.string.consent_dialog_privacy_desc),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // obsidian:hook usuarios - deletes the person's row and reports at the receiver and forgets the ID.
                ObsidianTextButton(onClick = onDeleteMyData) {
                  Text(stringResource(R.string.consent_dialog_delete_data))
                }
              }
            },
            confirmButton = {
              ObsidianButton(
                onClick = onConsentGranted,
              ) {
                Text(stringResource(R.string.consent_dialog_accept))
              }
            },
            dismissButton = {
              ObsidianTextButton(onClick = onConsentDenied) {
                Text(stringResource(R.string.consent_dialog_decline))
              }
            },
          )
        }


        if (signInCode != null) {
          ObsidianDialog(
            onDismissRequest = onCancelSignIn,
            title = { Text(stringResource(R.string.auth_dialog_title)) },
            text = {
              Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.auth_dialog_intro))
                Text(
                  signInCode,
                  style = MaterialTheme.typography.headlineMedium,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  verificationUri ?: "https://www.microsoft.com/link",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            },
            confirmButton = { ObsidianButton(onClick = onOpenVerification) { Text(stringResource(R.string.auth_action_open)) } },
            dismissButton = {
              Row {
                ObsidianTextButton(onClick = onCopyCode) { Text(stringResource(R.string.auth_action_copy)) }
                ObsidianTextButton(onClick = onCancelSignIn) { Text(stringResource(R.string.action_cancel)) }
              }
            },
          )
        } else if (signingIn) {
          ObsidianDialog(
            onDismissRequest = onCancelSignIn,
            title = { Text(stringResource(R.string.auth_connecting_title)) },
            text = { Text(stringResource(R.string.auth_connecting_desc)) },
            confirmButton = { ObsidianTextButton(onClick = onCancelSignIn) { Text(stringResource(R.string.action_cancel)) } },
          )
        } else if (signInError != null) {
          ObsidianDialog(
            onDismissRequest = onDismissSignInError,
            title = { Text(stringResource(R.string.auth_error_title)) },
            text = { Text(signInError) },
            confirmButton = { ObsidianTextButton(onClick = onDismissSignInError) { Text(stringResource(R.string.action_understood)) } },
          )
        }
      }
    }
  }
}

@Composable
private fun rememberCameraOnLeft(): Boolean {
  val context = LocalContext.current
  val view = LocalView.current
  val density = LocalDensity.current
  var rotation by remember { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
  var rootLeft by remember { mutableIntStateOf(0) }
  var rootRight by remember { mutableIntStateOf(0) }

  DisposableEffect(context, view) {
    val dm = context.getSystemService(DisplayManager::class.java)
    fun refreshFromView() {
      rotation = view.display?.rotation ?: Surface.ROTATION_0
      val cutout = androidx.core.view.ViewCompat.getRootWindowInsets(view)?.displayCutout
      if (cutout != null) {
        rootLeft = cutout.safeInsetLeft
        rootRight = cutout.safeInsetRight
      }
    }
    refreshFromView()
    val listener = object : DisplayManager.DisplayListener {
      override fun onDisplayAdded(displayId: Int) = Unit
      override fun onDisplayRemoved(displayId: Int) = Unit
      override fun onDisplayChanged(displayId: Int) {
        refreshFromView()
        view.requestApplyInsets()
        view.post { refreshFromView() }
      }
    }
    dm?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
    onDispose {
      dm?.unregisterDisplayListener(listener)
    }
  }

  val composeCutout = WindowInsets.displayCutout
  val leftPx = maxOf(composeCutout.getLeft(density, LayoutDirection.Ltr), rootLeft)
  val rightPx = maxOf(composeCutout.getRight(density, LayoutDirection.Ltr), rootRight)
  return if (leftPx > 0 || rightPx > 0) {
    leftPx > rightPx
  } else {
    rotation == Surface.ROTATION_90
  }
}

/** The bell (module `usuarios`): opens the notices kept on the phone; a dot when there are some not opened yet. */
@Composable
private fun AvisosCampana(
  sinLeer: Int,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val descripcion = stringResource(R.string.avisos_campana)
  Box(
    modifier = modifier
      .size(48.dp)
      .clip(RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .semantics { contentDescription = descripcion },
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.size(24.dp)) {
      val w = size.width
      val h = size.height
      val body = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.18f, h * 0.76f)
        cubicTo(w * 0.30f, h * 0.66f, w * 0.30f, h * 0.52f, w * 0.30f, h * 0.42f)
        cubicTo(w * 0.30f, h * 0.22f, w * 0.40f, h * 0.14f, w * 0.50f, h * 0.14f)
        cubicTo(w * 0.60f, h * 0.14f, w * 0.70f, h * 0.22f, w * 0.70f, h * 0.42f)
        cubicTo(w * 0.70f, h * 0.52f, w * 0.70f, h * 0.66f, w * 0.82f, h * 0.76f)
        close()
      }
      drawPath(body, Color(0xAA000000), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round), alpha = 0.6f)
      drawPath(body, Color.White)
      drawCircle(Color.White, radius = w * 0.09f, center = Offset(w * 0.50f, h * 0.88f))
    }
    if (sinLeer > 0) {
      Box(
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(top = 9.dp, end = 9.dp)
          .size(10.dp)
          .clip(androidx.compose.foundation.shape.CircleShape)
          .background(Color(0xFF31C95F)),
      )
    }
  }
}

@Composable
private fun HamburgerOptionsButton(
  onScene: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .size(48.dp)
      .clip(RoundedCornerShape(8.dp))
      .clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.size(24.dp)) {
      val barW = size.width
      val barH = 2.5.dp.toPx()
      val shadowOffset = 1.5.dp.toPx()
      val ys = floatArrayOf(size.height * 0.24f, size.height * 0.50f, size.height * 0.76f)
      for (cy in ys) {
        if (onScene) {
          drawLine(
            color = Color(0xAA000000),
            start = Offset(0f, cy + shadowOffset),
            end = Offset(barW, cy + shadowOffset),
            strokeWidth = barH,
            cap = StrokeCap.Round,
          )
        }
        drawLine(
          color = Color.White,
          start = Offset(0f, cy),
          end = Offset(barW, cy),
          strokeWidth = barH,
          cap = StrokeCap.Round,
        )
      }
    }
  }
}

@Composable
private fun ConsoleSideMenu(
  currentPage: Int,
  onScene: Boolean,
  collapsed: Boolean,
  menuOnRight: Boolean,
  bustBitmap: ImageBitmap,
  onSelectPage: (Int) -> Unit,
  onHoverChange: (Int) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val haptic = LocalHapticFeedback.current
  val density = LocalDensity.current
  val stridePx = with(density) { (SIDE_CARD_HEIGHT + SIDE_CARD_GAP).toPx() }
  var hoveredIndex by remember { mutableIntStateOf(-1) }

  val labels = listOf(
    stringResource(R.string.tab_play),
    stringResource(R.string.tab_servers),
    stringResource(R.string.tab_content),
    stringResource(R.string.tab_profiles),
  )

  val iconSize by animateDpAsState(
    targetValue = if (collapsed) 34.dp else 26.dp,
    animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f),
    label = "sideIconSize",
  )
  val barHeight by animateDpAsState(
    targetValue = if (collapsed) 26.dp else 22.dp,
    animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f),
    label = "sideBarHeight",
  )

  Column(
    modifier = modifier
      .wrapContentWidth()
      .pointerInput(Unit) {
        awaitEachGesture {
          val down = awaitFirstDown(requireUnconsumed = false)
          fun indexFor(pos: Offset): Int {
            if (pos.x < -72f || pos.x > size.width + 72f || pos.y < -16f || pos.y > size.height + 16f) {
              return -1
            }
            return (pos.y / stridePx).toInt().coerceIn(0, 3)
          }
          hoveredIndex = indexFor(down.position)
          onHoverChange(hoveredIndex)
          if (hoveredIndex >= 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          down.consume()
          try {
            while (true) {
              val event = awaitPointerEvent()
              val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
              if (change == null || !change.pressed) {
                if (hoveredIndex in 0..3) {
                  onSelectPage(hoveredIndex)
                }
                break
              }
              change.consume()
              val next = indexFor(change.position)
              if (next != hoveredIndex) {
                hoveredIndex = next
                onHoverChange(next)
                if (next >= 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              }
            }
          } finally {
            hoveredIndex = -1
            onHoverChange(-1)
          }
        }
      },
    horizontalAlignment = if (menuOnRight) Alignment.End else Alignment.Start,
    verticalArrangement = Arrangement.spacedBy(SIDE_CARD_GAP),
  ) {
    for (index in 0..3) {
      val selected = currentPage == index
      val hovered = hoveredIndex == index
      val scale by animateFloatAsState(
        targetValue = when {
          hovered && collapsed -> 1.15f
          hovered -> 1.10f
          selected -> 1.03f
          else -> 1.0f
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "sideCardScale",
      )
      val rawSlide = when {
        hovered && collapsed -> 5.dp
        hovered -> 8.dp
        selected && !collapsed -> 2.dp
        else -> 0.dp
      }
      val slideX by animateDpAsState(
        targetValue = if (menuOnRight) -rawSlide else rawSlide,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
        label = "sideCardOffset",
      )

      val bgColor = when {
        hovered && onScene -> Color(0x801C1715)
        hovered -> ObsidianColors.Raised
        selected && onScene -> Color(0x541C1715)
        selected -> ObsidianColors.Raised.copy(alpha = 0.72f)
        else -> Color.Transparent
      }

      Row(
        modifier = Modifier
          .offset(x = slideX)
          .graphicsLayer {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(if (menuOnRight) 1f else 0f, 0.5f)
          }
          .wrapContentWidth()
          .height(SIDE_CARD_HEIGHT)
          .clip(RoundedCornerShape(8.dp))
          .background(bgColor)
          .padding(horizontal = if (collapsed) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (collapsed) 5.dp else 8.dp),
      ) {
        val activeBar: @Composable () -> Unit = {
          if (selected) {
            Box(
              modifier = Modifier
                .width(3.dp)
                .height(barHeight)
                .background(Color.White, RoundedCornerShape(2.dp)),
            )
          } else {
            Spacer(Modifier.width(3.dp))
          }
        }
        val animatedLabel: @Composable () -> Unit = {
          AnimatedVisibility(
            visible = !collapsed,
            enter = fadeIn(tween(180)) + expandHorizontally(
              expandFrom = if (menuOnRight) Alignment.End else Alignment.Start,
              animationSpec = tween(200),
            ),
            exit = fadeOut(tween(130)) + shrinkHorizontally(
              shrinkTowards = if (menuOnRight) Alignment.End else Alignment.Start,
              animationSpec = tween(180),
            ),
          ) {
            Text(
              text = labels[index],
              fontFamily = ObsidianType.Display,
              fontSize = 14.sp,
              fontWeight = if (selected || hovered) FontWeight.Bold else FontWeight.SemiBold,
              color = if (selected || hovered) Color.White else Color(0xFFF5EFE6),
              style = androidx.compose.ui.text.TextStyle(
                shadow = if (onScene) {
                  Shadow(Color(0xD9000000), Offset(0f, 1.5f), 4f)
                } else {
                  Shadow.None
                },
              ),
              maxLines = 1,
              softWrap = false,
            )
          }
        }
        if (menuOnRight) {
          animatedLabel()
          SideMenuIcon(index = index, bustBitmap = bustBitmap, iconSize = iconSize)
          activeBar()
        } else {
          activeBar()
          SideMenuIcon(index = index, bustBitmap = bustBitmap, iconSize = iconSize)
          animatedLabel()
        }
      }
    }
  }
}

@Composable
private fun ConsoleTopStripPortrait(
  currentPage: Int,
  onScene: Boolean,
  collapsed: Boolean,
  bustBitmap: ImageBitmap,
  onSelectPage: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val labels = listOf(
    stringResource(R.string.tab_play),
    stringResource(R.string.tab_servers),
    stringResource(R.string.tab_content),
    stringResource(R.string.tab_profiles),
  )
  Row(
    modifier = modifier.horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    for (index in 0..3) {
      val selected = currentPage == index
      val bgColor = when {
        selected && onScene -> Color(0x541C1715)
        selected -> ObsidianColors.Raised.copy(alpha = 0.72f)
        else -> Color.Transparent
      }
      Box(
        modifier = Modifier
          .height(if (collapsed) 48.dp else 46.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(bgColor)
          .clickable { onSelectPage(index) }
          .padding(horizontal = 8.dp),
      ) {
        Row(
          modifier = Modifier.align(Alignment.Center),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          SideMenuIcon(index = index, bustBitmap = bustBitmap, iconSize = if (collapsed) 34.dp else 26.dp)
          if (!collapsed) Text(
            text = labels[index],
            fontFamily = ObsidianType.Display,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (selected) Color.White else Color(0xFFF5EFE6),
            style = androidx.compose.ui.text.TextStyle(
              shadow = if (onScene) {
                Shadow(Color(0xD9000000), Offset(0f, 1.5f), 4f)
              } else {
                Shadow.None
              },
            ),
            maxLines = 1,
            softWrap = false,
          )
        }
        if (selected) {
          Box(
            modifier = Modifier
              .align(Alignment.BottomCenter)
              .width(30.dp)
              .height(3.dp)
              .background(Color.White, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)),
          )
        }
      }
    }
  }
}

@Composable
private fun SideMenuIcon(index: Int, bustBitmap: ImageBitmap, iconSize: Dp = 26.dp) {
  when (index) {
    0 -> IsometricGrassBlockIcon(Modifier.size(iconSize))
    1 -> IsometricServerBlockIcon(Modifier.size(iconSize))
    2 -> IsometricChestBlockIcon(Modifier.size(iconSize))
    else -> Image(
      bitmap = bustBitmap,
      contentDescription = null,
      modifier = Modifier
        .size(iconSize)
        .clip(RoundedCornerShape(6.dp)),
      filterQuality = FilterQuality.None,
    )
  }
}

@Composable
private fun IsometricGrassBlockIcon(modifier: Modifier = Modifier) {
  Canvas(modifier = modifier) {
    val w = size.width; val h = size.height
    val cx = w * 0.5f; val lx = w * 0.12f; val rx = w * 0.88f
    val topY = h * 0.08f; val midY = h * 0.30f; val cY = h * 0.52f; val lowY = h * 0.72f; val botY = h * 0.94f
    val grassLip = h * 0.14f

    drawPath(Path().apply { moveTo(cx, topY); lineTo(rx, midY); lineTo(cx, cY); lineTo(lx, midY); close() }, Color(0xFF56D974))
    drawPath(Path().apply { moveTo(lx, midY); lineTo(cx, cY); lineTo(cx, botY); lineTo(lx, lowY); close() }, Color(0xFF8C6239))
    drawPath(Path().apply { moveTo(cx, cY); lineTo(rx, midY); lineTo(rx, lowY); lineTo(cx, botY); close() }, Color(0xFF6B4727))
    drawPath(Path().apply { moveTo(lx, midY); lineTo(cx, cY); lineTo(cx, cY + grassLip); lineTo(lx, midY + grassLip); close() }, Color(0xFF42B85C))
    drawPath(Path().apply { moveTo(cx, cY); lineTo(rx, midY); lineTo(rx, midY + grassLip); lineTo(cx, cY + grassLip); close() }, Color(0xFF2E9144))
    drawPath(
      Path().apply { moveTo(cx, topY); lineTo(rx, midY); lineTo(rx, lowY); lineTo(cx, botY); lineTo(lx, lowY); lineTo(lx, midY); close() },
      Color(0x70000000),
      style = Stroke(width = 1.dp.toPx()),
    )
  }
}

@Composable
private fun IsometricServerBlockIcon(modifier: Modifier = Modifier) {
  Canvas(modifier = modifier) {
    val w = size.width; val h = size.height
    val cx = w * 0.5f; val lx = w * 0.12f; val rx = w * 0.88f
    val topY = h * 0.08f; val midY = h * 0.30f; val cY = h * 0.52f; val lowY = h * 0.72f; val botY = h * 0.94f

    drawPath(Path().apply { moveTo(cx, topY); lineTo(rx, midY); lineTo(cx, cY); lineTo(lx, midY); close() }, Color(0xFF7EDAE0))
    drawPath(Path().apply { moveTo(lx, midY); lineTo(cx, cY); lineTo(cx, botY); lineTo(lx, lowY); close() }, Color(0xFF4B5660))
    drawPath(Path().apply { moveTo(cx, cY); lineTo(rx, midY); lineTo(rx, lowY); lineTo(cx, botY); close() }, Color(0xFF353D45))
    // Núcleo brillante interior (estilo faro/red)
    drawPath(Path().apply { moveTo(w * 0.24f, h * 0.44f); lineTo(w * 0.42f, h * 0.54f); lineTo(w * 0.42f, h * 0.72f); lineTo(w * 0.24f, h * 0.62f); close() }, Color(0xFF4AD2C5))
    drawPath(Path().apply { moveTo(w * 0.58f, h * 0.54f); lineTo(w * 0.76f, h * 0.44f); lineTo(w * 0.76f, h * 0.62f); lineTo(w * 0.58f, h * 0.72f); close() }, Color(0xFF34ADA2))
    drawPath(
      Path().apply { moveTo(cx, topY); lineTo(rx, midY); lineTo(rx, lowY); lineTo(cx, botY); lineTo(lx, lowY); lineTo(lx, midY); close() },
      Color(0x70000000),
      style = Stroke(width = 1.dp.toPx()),
    )
  }
}

@Composable
private fun IsometricChestBlockIcon(modifier: Modifier = Modifier) {
  Canvas(modifier = modifier) {
    val w = size.width; val h = size.height
    val cx = w * 0.5f; val lx = w * 0.12f; val rx = w * 0.88f
    val topY = h * 0.10f; val midY = h * 0.32f; val cY = h * 0.52f; val lowY = h * 0.72f; val botY = h * 0.92f
    val seam = h * 0.14f

    drawPath(Path().apply { moveTo(cx, topY); lineTo(rx, midY); lineTo(cx, cY); lineTo(lx, midY); close() }, Color(0xFFD1954E))
    drawPath(Path().apply { moveTo(lx, midY); lineTo(cx, cY); lineTo(cx, botY); lineTo(lx, lowY); close() }, Color(0xFFAA7233))
    drawPath(Path().apply { moveTo(cx, cY); lineTo(rx, midY); lineTo(rx, lowY); lineTo(cx, botY); close() }, Color(0xFF845524))
    // Junta de la tapa y cierre dorado
    drawPath(Path().apply { moveTo(lx, midY + seam); lineTo(cx, cY + seam); lineTo(cx, cY + seam + h * 0.05f); lineTo(lx, midY + seam + h * 0.05f); close() }, Color(0xFF4E3012))
    drawPath(Path().apply { moveTo(cx, cY + seam); lineTo(rx, midY + seam); lineTo(rx, midY + seam + h * 0.05f); lineTo(cx, cY + seam + h * 0.05f); close() }, Color(0xFF3B230C))
    drawPath(Path().apply { moveTo(w * 0.27f, h * 0.44f); lineTo(w * 0.35f, h * 0.49f); lineTo(w * 0.35f, h * 0.62f); lineTo(w * 0.27f, h * 0.57f); close() }, Color(0xFFF4C84D))
    drawPath(
      Path().apply { moveTo(cx, topY); lineTo(rx, midY); lineTo(rx, lowY); lineTo(cx, botY); lineTo(lx, lowY); lineTo(lx, midY); close() },
      Color(0x70000000),
      style = Stroke(width = 1.dp.toPx()),
    )
  }
}


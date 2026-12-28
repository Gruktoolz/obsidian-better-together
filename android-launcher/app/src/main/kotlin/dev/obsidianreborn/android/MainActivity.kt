package dev.obsidianreborn.android

import androidx.compose.runtime.snapshotFlow
import dev.obsidianreborn.android.diagnostics.PerformanceProfile
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.obsidianreborn.android.diagnostics.GraphicsStartupRecovery
import dev.obsidianreborn.android.diagnostics.Diagnostics
import dev.obsidianreborn.android.diagnostics.PlayAttemptTracker
import dev.obsidianreborn.android.diagnostics.DiagnosticQueueManager
import dev.obsidianreborn.android.diagnostics.ReportUploader
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dev.obsidianreborn.android.auth.MinecraftSession
import dev.obsidianreborn.android.auth.AccountEligibilityException
import dev.obsidianreborn.android.auth.MicrosoftAccount
import dev.obsidianreborn.android.auth.MicrosoftLinkActivity
import dev.obsidianreborn.android.updates.ApkUpdateVerifier // obsidian:hook actualizaciones
import dev.obsidianreborn.android.updates.AppUpdate // obsidian:hook actualizaciones
import dev.obsidianreborn.android.updates.AppUpdater // obsidian:hook actualizaciones
import dev.obsidianreborn.android.updates.UpdateInstaller // obsidian:hook actualizaciones
import dev.obsidianreborn.android.auth.TokenVault
import dev.obsidianreborn.android.ui.LauncherScreen
import dev.obsidianreborn.android.storage.ObsidianStorage
import dev.obsidianreborn.android.storage.GameInstance
import dev.obsidianreborn.android.storage.GameInstanceStore
import dev.obsidianreborn.android.storage.GameInstances
import dev.obsidianreborn.android.storage.MojangResources
import dev.obsidianreborn.android.storage.AddonManager
import dev.obsidianreborn.android.storage.ShaderPackInfo
import dev.obsidianreborn.android.storage.ResourcePackInfo
import dev.obsidianreborn.android.storage.ObsidianModInfo
import dev.obsidianreborn.android.storage.RegistryContent
import dev.obsidianreborn.android.storage.ModrinthContent
import dev.obsidianreborn.android.storage.SkinManager
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import dev.obsidianreborn.android.ui.launcher.LaunchIntro
import dev.obsidianreborn.android.ui.launcher.LaunchIntroHost
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
  // obsidian:hook entrada-fisica - the launcher with a gamepad: A presses, B goes back, LB/RB move the focus.
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
    super.dispatchKeyEvent(dev.obsidianreborn.controles.EntradaFisica.traducir(event))

  override fun attachBaseContext(newBase: android.content.Context) {
    super.attachBaseContext(LauncherLanguageManager.applyToContext(newBase))
  }

  // Activity context is not attached during property initialization.
  private var launcherLanguage by mutableStateOf(LauncherLanguageManager.LANGUAGE_SYSTEM)
  private var resourcesInstalled by mutableStateOf(false)
  private var importing by mutableStateOf(false)
  private var resourceStatus by mutableStateOf<String?>(null)
  private var remoteResourceProgress by mutableStateOf(0)
  private var detailedRecording by mutableStateOf(true)
  private var queueStatus by mutableStateOf(DiagnosticQueueManager.QueueStatus(0, 0, 0, 0, null, null, DiagnosticQueueManager.ConsentState.UNSET))
  private var uploadingReports by mutableStateOf(false)
  private var showConsentDialog by mutableStateOf(false)
  private var accountName by mutableStateOf<String?>(null)
  private var microsoftSessionAvailable by mutableStateOf(false)
  private var offlineProfiles by mutableStateOf(OfflineProfiles(listOf("Player00000"), "Player00000"))
  private var skinUpdateTrigger by mutableStateOf(0)
  private var gameInstances by mutableStateOf(GameInstances(listOf(GameInstance(GameInstance.DEFAULT_ID, GameInstance.DEFAULT_NAME)), GameInstance.DEFAULT_ID))
  private var useMicrosoftAccount by mutableStateOf(false)
  private var signingIn by mutableStateOf(false)
  private var signInCode by mutableStateOf<String?>(null)
  private var verificationUri by mutableStateOf<String?>(null)
  private var signInError by mutableStateOf<String?>(null)
  private var signInJob: Job? = null
  private var gameLaunchPending by mutableStateOf(false)
  private var storageReady by mutableStateOf(false)
  private var storageError by mutableStateOf<String?>(null)
  private var storageInitJob: Job? = null
  private var packsRefreshJob: Job? = null
  private var packsRefreshPending = false
  private var resourcePacks by mutableStateOf<List<ResourcePackInfo>>(emptyList())
  private var importingResourcePack by mutableStateOf(false)
  private var resourcePackStatus by mutableStateOf<String?>(null)
  private var obsidianMods by mutableStateOf<List<ObsidianModInfo>>(emptyList())
  private var shaderPacks by mutableStateOf<List<ShaderPackInfo>>(emptyList())
  private var registryContent by mutableStateOf<List<RegistryContent>>(emptyList())
  private var registryStatus by mutableStateOf<String?>(null)
  private var registryLoading by mutableStateOf(false)
  private var registryInstallingId by mutableStateOf<String?>(null)
  private var modrinthContent by mutableStateOf<List<ModrinthContent>>(AddonManager.getCuratedResourcePacks())
  private var modrinthLoading by mutableStateOf(false)
  private var modrinthStatus by mutableStateOf<String?>(null)
  private var modrinthInstallingId by mutableStateOf<String?>(null)


  /**
   * Obsidian (module `importar-todo`): imports every chosen or received file, whatever tab it came from
   * (`UniversalImport` reads the kind from the file itself) and says what was done for each.
   */
  private fun importUris(uris: List<Uri>) {
    if (uris.isEmpty()) return
    lifecycleScope.launch {
      for (uri in uris) {
        try {
          val result = withContext(Dispatchers.IO) { dev.obsidianreborn.android.storage.UniversalImport.importOne(this@MainActivity, uri) }
          refreshPacksAndMods()
          Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Throwable) {
          Diagnostics.record("universal_import_failed", e.stackTraceToString())
          Toast.makeText(this@MainActivity, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
        }
      }
    }
  }

  /** Files handed to the launcher by "Open with" or a share sheet. */
  private fun importIncoming(intent: Intent?) {
    intent ?: return
    val uris = buildList {
      if (intent.action == Intent.ACTION_VIEW) intent.data?.let(::add)
      if (intent.action == Intent.ACTION_SEND) {
        @Suppress("DEPRECATION") (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let(::add)
      }
      if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
        @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let(::addAll)
      }
      intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add) }
    }.distinct()
    if (uris.isEmpty()) return
    intent.action = null // consumed: a rotation or a resume must not import again
    importUris(uris)
  }

  private fun chosenUris(data: Intent?): List<Uri> = buildList {
    data?.data?.let(::add)
    data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add) }
  }.distinct()

  private val chooseResourcePack = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    // obsidian:hook importar-todo
    if (result.resultCode == RESULT_OK) importUris(chosenUris(result.data)) // obsidian:hook importar-todo
  }

  private val chooseShaderPack = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    if (result.resultCode == RESULT_OK) importUris(chosenUris(result.data)) // obsidian:hook importar-todo
  }

  private val chooseMod = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    if (result.resultCode == RESULT_OK) importUris(chosenUris(result.data)) // obsidian:hook importar-todo
  }

  private val chooseResources = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    if (result.resultCode == RESULT_OK) {
      val uri = result.data?.data ?: return@registerForActivityResult
      importResources(uri)
    }
  }

  private val chooseSkin = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    if (result.resultCode == RESULT_OK) {
      val uri = result.data?.data ?: return@registerForActivityResult
      importSkin(uri)
    }
  }
  override fun onCreate(savedInstanceState: Bundle?) {
    applyDisplayCutoutAlways()
    super.onCreate(savedInstanceState)
    dev.obsidianreborn.controles.MapaFisico.instalar(this)
    // obsidian:hook precarga
    // obsidian:hook precarga - a text field of the launcher (or of the profile editor) asks the hidden game to leave the window focus.
    val typingStarts = { focused: Boolean ->
      GamePrewarm.textFieldFocus(this, focused) { storageReady && resourcesInstalled && !gameLaunchPending }
    }
    dev.obsidian.uikit.ObsidianInput.onFieldFocus = typingStarts
    dev.obsidianreborn.controles.alEnfocarTexto = typingStarts
    // obsidian:hook actualizaciones - once after each update, before the instances are read.
    dev.obsidianreborn.android.storage.AppUpdateMigration.run(applicationContext)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    // obsidian:hook sin-aviso-anr - the ANRs since the last start document themselves (module sin-aviso-anr).
    Thread { runCatching { dev.obsidianreborn.android.diagnostics.AnrReporter.collect(applicationContext) } }.start()
    applyDisplayCutoutAlways()
    applyLauncherWindowInsets()
    // Las capas del fondo de Jugar se preparan en segundo plano mientras arranca la UI.
    lifecycleScope.launch { dev.obsidianreborn.android.ui.background.LandscapeAssets.load(this@MainActivity) }
    launcherLanguage = LauncherLanguageManager.getSavedLanguage(this)
    LauncherLanguageManager.syncGameLanguage(this, launcherLanguage)
    getSharedPreferences("launcher",0).edit().remove("lightweight_mode").apply()

    detailedRecording = true
    getSharedPreferences("launcher", 0).edit().putBoolean("detailed_recording", true).apply()
    queueStatus = DiagnosticQueueManager.getQueueStatus(this)
    if (queueStatus.consentState == DiagnosticQueueManager.ConsentState.UNSET) {
      showConsentDialog = true
    }
    val unfinalizedAttempt = PlayAttemptTracker.getActiveAttempt(this)
    if (unfinalizedAttempt != null) {
      val runningInstance = GameInstanceStore.runningInstanceId(this)
      if (runningInstance == null) {
        lifecycleScope.launch(Dispatchers.IO) {
          // The game process kills itself when its activity is destroyed (a normal exit that Android's
          // history shows as SIGKILL): that is no kill by the system. 59 of 600 tester reports said so.
          val outcome = if (unfinalizedAttempt.phase == "game_destroyed") "game_exited_normally" else "process_terminated_or_killed_by_android"
          PlayAttemptTracker.finishAttempt(this@MainActivity, outcome, expectedAttemptId = unfinalizedAttempt.id)
          withContext(Dispatchers.Main) {
            queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
            DiagnosticQueueManager.processQueue(this@MainActivity)
          }
        }
      }
    }
    refreshResources()
    // obsidian:hook precarga - on a cold start the flags turn true after onResume: wait for them.
    lifecycleScope.launch {
      snapshotFlow { storageReady && resourcesInstalled && !gameLaunchPending }
        .collect { ready -> GamePrewarm.maybeStart(this@MainActivity, ready) }
    }
    getSharedPreferences("launcher", MODE_PRIVATE).edit().remove("resource_zip_uri").apply()
    accountName = TokenVault.name(this)
    microsoftSessionAvailable = accountName != null && !TokenVault.refreshToken(this).isNullOrBlank()
    // obsidian:hook skin-cuenta
    if (microsoftSessionAvailable) syncAccountSkinOnOpen() // obsidian:hook skin-cuenta
    offlineProfiles = OfflineProfileStore.load(this)
    gameInstances = GameInstanceStore.load(this)
    val preferences = getSharedPreferences("launcher", MODE_PRIVATE)
    useMicrosoftAccount = microsoftSessionAvailable && preferences.getBoolean("use_microsoft_account", microsoftSessionAvailable)
    preferences.edit().putBoolean("use_microsoft_account", useMicrosoftAccount).apply()
    // obsidian:hook actualizaciones - look at start and every 6 hours (not while a download runs).
    checkForUpdates()
    lifecycleScope.launch {
      while (isActive) {
        delay(6 * 60 * 60 * 1000L)
        if (!checkingUpdate && !downloadingUpdate) checkForUpdates()
      }
    }
    setContent {
      val localizedContext = androidx.compose.runtime.remember(launcherLanguage) {
        LauncherLanguageManager.getLocalizedContext(this@MainActivity, launcherLanguage)
      }
      androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalContext provides localizedContext,
        androidx.compose.ui.platform.LocalConfiguration provides localizedContext.resources.configuration,
      ) {
        // Primer cuadro: sólo la pantalla del logo. La interfaz completa se compone en el
        // cuadro siguiente, ya con la marca en pantalla.
        var uiReady by androidx.compose.runtime.remember {
          androidx.compose.runtime.mutableStateOf(LaunchIntro.phase == LaunchIntro.Phase.Done)
        }
        androidx.compose.runtime.LaunchedEffect(Unit) {
          androidx.compose.runtime.withFrameNanos { }
          uiReady = true
        }
        LaunchIntroHost(contentReady = uiReady) {
        LauncherScreen(
          launcherLanguage = launcherLanguage,
          onLauncherLanguageChange = { newLang ->
            LauncherLanguageManager.setLanguage(this@MainActivity, newLang)
            launcherLanguage = newLang
          },
          resourceStatus = resourceStatus,
        automaticResourcesAvailable = true,
        remoteResourceProgress = remoteResourceProgress,
        onDownloadResources = { downloadResources() },
        detailedRecording = detailedRecording,
        onDetailedRecordingChange = { /* detailed recording forced active for testers */ },
        onOpenFiles = { openGameFiles() },

        onOpenDiscord = { openExternal(Diagnostics.DISCORD) },
        onOpenGitHub = { openExternal("https://github.com/${BuildConfig.UPDATE_REPOSITORY}") },
        // obsidian:hook actualizaciones
        updateStatus = updateStatus,
        updateAvailable = updateInfo != null,
        checkingUpdate = checkingUpdate,
        downloadingUpdate = downloadingUpdate,
        updateProgress = updateProgress,
        onCheckUpdates = { checkForUpdates() },
        onInstallUpdate = { updateInfo?.let { downloadAndInstall(it) } },
        queueStatus = queueStatus,
        onConfigureConsent = { showConsentDialog = true },
        onRetryPendingReports = { retryPendingReports() },
        uploadingReports = uploadingReports,
        onClearLocalReports = {
          DiagnosticQueueManager.clearLocalReports(this@MainActivity)
          queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
          Toast.makeText(this@MainActivity, getString(R.string.toast_local_reports_cleared), Toast.LENGTH_SHORT).show()
        },
        showConsentDialog = showConsentDialog,
        onConsentGranted = {
          DiagnosticQueueManager.setConsent(this@MainActivity, DiagnosticQueueManager.ConsentState.GRANTED)
          showConsentDialog = false
          queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
          Toast.makeText(this@MainActivity, getString(R.string.toast_auto_reports_enabled), Toast.LENGTH_SHORT).show()
        },
        onConsentDenied = {
          DiagnosticQueueManager.setConsent(this@MainActivity, DiagnosticQueueManager.ConsentState.DENIED)
          showConsentDialog = false
          queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
          Toast.makeText(this@MainActivity, getString(R.string.toast_auto_reports_disabled), Toast.LENGTH_SHORT).show()
        },
        // obsidian:hook usuarios - "Borrar mis datos" in the permission dialog.
        onDeleteMyData = {
          lifecycleScope.launch {
            val deleted = withContext(Dispatchers.IO) { dev.obsidianreborn.android.announcements.UsersClient.deleteMyData(this@MainActivity) }
            if (deleted) showConsentDialog = false
            queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
            Toast.makeText(this@MainActivity, getString(if (deleted) R.string.toast_data_deleted else R.string.toast_data_delete_failed), Toast.LENGTH_LONG).show()
          }
        },
        // obsidian:hook usuarios
        avisoPopup = avisoPopup,
        onAvisoPopupCerrar = { siguienteAvisoPopup() },
        avisosGuardados = avisosGuardados,
        avisosSinLeer = avisosSinLeer,
        onAvisosAbiertos = {
          dev.obsidianreborn.android.announcements.Anuncios.marcarLeidos(this@MainActivity)
          avisosSinLeer = 0
        },
        apodo = apodo,
        anuncios = anuncios,
        onAnuncioAbrir = { openExternal(it) },
        onAnuncioCerrar = { a ->
          dev.obsidianreborn.android.announcements.Anuncios.descartar(this@MainActivity, a.id)
          anuncios = anuncios.filter { it.id != a.id }
        },
        resourcesInstalled = resourcesInstalled,
        storageReady = storageReady,
        storageError = storageError,
        launchingGame = gameLaunchPending,
        onRetryStorage = { initializeGameStorage() },
        importing = importing,
        accountName = accountName,
        microsoftSessionAvailable = microsoftSessionAvailable,
        offlineProfiles = offlineProfiles,
        gameInstances = gameInstances,
        useMicrosoftAccount = useMicrosoftAccount,
        signingIn = signingIn,
        signInCode = signInCode,
        verificationUri = verificationUri,
        signInError = signInError,
        onImportResources = { openResourcePicker() },
        onPlay = { startGame() },
        onJoinServer = { address -> startGame(directServer = address) },
        onSignIn = { signIn() },
        onCancelSignIn = { cancelSignIn() },
        onOpenVerification = { openVerificationPage() },
        onCopyCode = { copySignInCode() },
        onDismissSignInError = { signInError = null },
        onSignOut = { signOut() },
        onOfflineProfileAdd = { name ->
          runCatching { OfflineProfileStore.add(this, offlineProfiles, name) }
            .onSuccess { offlineProfiles = it }
            .onFailure { Toast.makeText(this, it.message ?: getString(R.string.toast_profile_save_failed), Toast.LENGTH_LONG).show() }
        },
        onOfflineProfileSelect = { name -> offlineProfiles = OfflineProfileStore.select(this, offlineProfiles, name) },
        onOfflineProfileRemove = { offlineProfiles = OfflineProfileStore.removeSelected(this, offlineProfiles) },
        onOfflineProfileRename = { old, new -> runCatching { OfflineProfileStore.rename(this, offlineProfiles, old, new) }.onSuccess { offlineProfiles = it; skinUpdateTrigger++ }.isSuccess },
        onGameInstanceCreate = { name ->
          runCatching { GameInstanceStore.create(this, gameInstances, name) }
            .onSuccess { gameInstances = it; refreshPacksAndMods() }
            .onFailure { Toast.makeText(this, it.message ?: getString(R.string.toast_instance_create_failed), Toast.LENGTH_LONG).show() }
            .isSuccess
        },
        onGameInstanceSelect = { id ->
          runCatching { GameInstanceStore.select(this, gameInstances, id) }
            .onSuccess { gameInstances = it; refreshPacksAndMods() }
            .onFailure { Toast.makeText(this, it.message ?: getString(R.string.toast_instance_select_failed), Toast.LENGTH_LONG).show() }
        },
        onGameInstanceDelete = { id ->
          runCatching { GameInstanceStore.delete(this, gameInstances, id) }
            .onSuccess { gameInstances = it; refreshPacksAndMods() }
            .onFailure { Toast.makeText(this, it.message ?: getString(R.string.toast_instance_delete_failed), Toast.LENGTH_LONG).show() }
        },
        onUseMicrosoftAccountChange = { enabled ->
          useMicrosoftAccount = enabled && microsoftSessionAvailable
          preferences.edit().putBoolean("use_microsoft_account", useMicrosoftAccount).apply()
        },
        resourcePacks = resourcePacks,
        resourcePackStatus = resourcePackStatus,
        importingResourcePack = importingResourcePack,
        obsidianMods = obsidianMods,
        registryContent = registryContent,
        registryStatus = registryStatus,
        registryLoading = registryLoading,
        registryInstallingId = registryInstallingId,
        onLoadRegistry = { loadRegistry() },
        onInstallRegistryContent = { item -> installRegistryContent(item) },
        modrinthContent = modrinthContent,
        modrinthLoading = modrinthLoading,
        modrinthStatus = modrinthStatus,
        modrinthInstallingId = modrinthInstallingId,
        onSearchModrinth = { kind, query, sort -> searchModrinth(kind, query, sort) },
        onInstallModrinthContent = { item -> installModrinthContent(item) },
        onImportResourcePack = { openResourcePackPicker() },
        onToggleResourcePack = { fileName, enable ->
          lifecycleScope.launch {
            try {
              withContext(Dispatchers.IO) { AddonManager.toggleResourcePack(this@MainActivity, fileName, enable) }
              refreshPacksAndMods()
              resourcePackStatus = if (enable) getString(R.string.toast_pack_activated) else getString(R.string.toast_pack_deactivated)
            } catch (e: CancellationException) {
              throw e
            } catch (e: Exception) {
              resourcePackStatus = getString(R.string.toast_pack_toggle_failed, e.message ?: "")
              Diagnostics.record("texture_pack_toggle_failed", e.stackTraceToString())
            }
          }
        },
        onDeleteResourcePack = { fileName ->
          lifecycleScope.launch {
            try {
              val deleted = withContext(Dispatchers.IO) { AddonManager.deleteResourcePack(this@MainActivity, fileName) }
              refreshPacksAndMods()
              resourcePackStatus = if (deleted) getString(R.string.toast_pack_deleted) else getString(R.string.toast_pack_delete_file_failed)
            } catch (e: CancellationException) {
              throw e
            } catch (e: Exception) {
              resourcePackStatus = getString(R.string.toast_pack_delete_failed, e.message ?: "")
              Diagnostics.record("texture_pack_delete_failed", e.stackTraceToString())
            }
          }
        },
        onImportMod = { openModPicker() },
        onToggleMod = { modId, enable ->
          lifecycleScope.launch(Dispatchers.IO) {
            AddonManager.toggleMod(this@MainActivity, modId, enable)
            refreshPacksAndMods()
          }
        },
        onDeleteMod = { modId, fileName ->
          lifecycleScope.launch(Dispatchers.IO) {
            AddonManager.deleteMod(this@MainActivity, modId, fileName)
            refreshPacksAndMods()
          }
        },
        shaderPacks = shaderPacks,
        onImportShaderPack = { openShaderPackPicker() },
        onToggleShaderPack = { fileName, enable ->
          lifecycleScope.launch(Dispatchers.IO) {
            try {
              AddonManager.toggleShaderPack(this@MainActivity, fileName, enable)
              refreshPacksAndMods()
            } catch (e: Exception) {
              withContext(Dispatchers.Main) {
                Toast.makeText(this@MainActivity, getString(R.string.toast_shader_incompatible, e.message ?: ""), Toast.LENGTH_LONG).show()
              }
            }
          }
        },
        onDeleteShaderPack = { fileName ->
          lifecycleScope.launch(Dispatchers.IO) {
            AddonManager.deleteShaderPack(this@MainActivity, fileName)
            refreshPacksAndMods()
          }
        },
        onSaveShaderOption = { fileName, key, value ->
          lifecycleScope.launch(Dispatchers.IO) {
            AddonManager.saveShaderPackOption(this@MainActivity, fileName, key, value)
            refreshPacksAndMods()
          }
        },
        onResetShaderOptions = { fileName ->
          lifecycleScope.launch(Dispatchers.IO) {
            AddonManager.resetShaderPackConfig(this@MainActivity, fileName)
            refreshPacksAndMods()
          }
        },
        onSetShaderProfile = { fileName, profile ->
          lifecycleScope.launch(Dispatchers.IO) {
            AddonManager.setShaderPackProfile(this@MainActivity, fileName, profile)
            refreshPacksAndMods()
          }
        },
        onReorderResourcePack = { fileName, moveUp ->
          lifecycleScope.launch(Dispatchers.IO) {
            AddonManager.reorderResourcePack(this@MainActivity, fileName, moveUp)
            refreshPacksAndMods()
          }
        },
        onAdoptContent = { kind, fileName ->
          lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { AddonManager.adoptInstalledContent(this@MainActivity, kind, fileName) } }
              .onSuccess { message -> refreshPacksAndMods(); Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show() }
              .onFailure { error -> Toast.makeText(this@MainActivity, error.message ?: getString(R.string.toast_file_validate_failed), Toast.LENGTH_LONG).show() }
          }
        },
        skinUpdateTrigger = skinUpdateTrigger,
        onSelectSkin = { openSkinPicker() },
        onResetSkin = { resetSkin() },
        )
        }
      }
    }
    refreshPacksAndMods()
    initializeGameStorage()
    cargarAnuncios()
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
  }

  override fun onResume() {
    super.onResume()
    // obsidian:hook actualizaciones - the installer's last answer, from its own status receiver.
    UpdateInstaller.latestStatus(this)?.let { updateStatus = it }
    // obsidian:hook importar-todo
    importIncoming(intent) // obsidian:hook importar-todo
    // obsidian:hook contenido-catalogo
    dev.obsidianreborn.android.ui.launcher.LaunchIntro.onLauncherResumed()
    applyLauncherWindowInsets()
    Diagnostics.launcherForeground(true)
    refreshResources()
    refreshPacksAndMods()
    if (!storageReady) initializeGameStorage()
    // obsidian:hook precarga - back from a game that ended: load the next one behind the launcher.
    GamePrewarm.maybeStart(this, storageReady && resourcesInstalled && !gameLaunchPending)
    // obsidian:hook precarga - a keyboard or pad plugged in while a game waits hidden: it would take the keys' focus.
    getSystemService(android.hardware.input.InputManager::class.java)
      ?.registerInputDeviceListener(prewarmInputListener, null)
    if (!gameLaunchPending && GamePrewarm.keysConnected()) GamePrewarm.dropHidden(this)
    Diagnostics.record("launcher_resumed")
    val activeAttempt = PlayAttemptTracker.getActiveAttempt(this)
    if (activeAttempt != null) {
      val runningInstance = GameInstanceStore.runningInstanceId(this)
      if (runningInstance == null) {
        val outcome = if (activeAttempt.phase == "game_destroyed") "game_exited_normally" else "returned_to_launcher"
        lifecycleScope.launch(Dispatchers.IO) {
          // obsidian:hook reportes - the game's process ends a moment after it clears its running
          // mark; reading Android's exit record before then gave `exit_unmatched` (73 of 200 reports).
          dev.obsidianreborn.android.diagnostics.ExitWait.await(this@MainActivity, activeAttempt.gamePid)
          PlayAttemptTracker.finishAttempt(this@MainActivity, outcome, expectedAttemptId = activeAttempt.id)
          withContext(Dispatchers.Main) {
            queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
            DiagnosticQueueManager.processQueue(this@MainActivity)
          }
        }
      }
    } else {
      queueStatus = DiagnosticQueueManager.getQueueStatus(this)
      DiagnosticQueueManager.processQueue(this)
    }
  }

  private fun retryPendingReports() {
    if (uploadingReports) return
    if (DiagnosticQueueManager.getConsent(this) != DiagnosticQueueManager.ConsentState.GRANTED) {
      showConsentDialog = true
      return
    }
    uploadingReports = true
    lifecycleScope.launch {
      val result = runCatching {
        withContext(Dispatchers.IO) { DiagnosticQueueManager.uploadPendingNow(this@MainActivity) }
      }
      queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
      uploadingReports = false
      result.onSuccess {
        val status = queueStatus
        val message = when {
          status.pendingCount == 0 && status.failedCount == 0 -> getString(R.string.toast_reports_sent_success)
          status.sentCount > 0 -> getString(R.string.toast_reports_sent_partial, status.sentCount, status.pendingCount + status.failedCount)
          else -> status.lastError ?: getString(R.string.toast_reports_send_failed)
        }
        Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
      }.onFailure { error ->
        Toast.makeText(this@MainActivity, error.message ?: getString(R.string.toast_reports_send_failed), Toast.LENGTH_LONG).show()
      }
    }
  }

  private val prewarmInputListener = object : android.hardware.input.InputManager.InputDeviceListener {
    override fun onInputDeviceAdded(deviceId: Int) {
      if (!gameLaunchPending && GamePrewarm.keysConnected()) GamePrewarm.dropHidden(this@MainActivity)
    }
    override fun onInputDeviceRemoved(deviceId: Int) {}
    override fun onInputDeviceChanged(deviceId: Int) {}
  }

  override fun onPause() {
    getSystemService(android.hardware.input.InputManager::class.java)?.unregisterInputDeviceListener(prewarmInputListener)
    Diagnostics.launcherForeground(false)
    super.onPause()
  }

  override fun onStop() {
    super.onStop()
    // Si el juego tapó el launcher antes de que la pantalla del logo soltara la escena.
    if (dev.obsidianreborn.android.ui.launcher.LaunchIntro.phase == dev.obsidianreborn.android.ui.launcher.LaunchIntro.Phase.Launching) {
      dev.obsidianreborn.android.ui.background.LandscapeAssets.release()
    }
    // obsidian:hook precarga
    // obsidian:hook precarga - the launcher does not live while the game runs: once the game covers it, this process
    // ends. Android brings the launcher back, cold, when the game ends, and `maybeStart` then loads the next hidden game.
    if (GamePrewarm.playing() && !isChangingConfigurations) android.os.Process.killProcess(android.os.Process.myPid())
  }

  private var anuncios by mutableStateOf<List<dev.obsidianreborn.android.announcements.Anuncio>>(emptyList())

  // obsidian:hook actualizaciones - the newer release on GitHub: found at start and every 6 h, installed only when the person confirms.
  private var updateInfo by mutableStateOf<AppUpdate?>(null)
  private var updateStatus by mutableStateOf("")
  private var checkingUpdate by mutableStateOf(false)
  private var downloadingUpdate by mutableStateOf(false)
  private var updateProgress by mutableStateOf(0)

  private fun openExternal(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
      .onFailure { Toast.makeText(this, getString(R.string.toast_link_open_failed), Toast.LENGTH_SHORT).show() }
  }

  // obsidian:hook actualizaciones - GitHub's latest release for this ABI, if newer than this build.
  private fun checkForUpdates() {
    if (checkingUpdate) return
    checkingUpdate = true
    updateStatus = getString(R.string.settings_checking_updates)
    lifecycleScope.launch {
      try {
        val found = withContext(Dispatchers.IO) { AppUpdater.check() }
        updateInfo = found
        updateStatus = if (found == null) getString(R.string.toast_app_up_to_date) else getString(R.string.toast_app_update_available, found.version)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Throwable) {
        updateStatus = error.message ?: getString(R.string.toast_github_query_failed)
      } finally {
        checkingUpdate = false
      }
    }
  }

  // obsidian:hook actualizaciones - download, check the SHA-256 and the signature, then hand it to Android's installer.
  private fun downloadAndInstall(update: AppUpdate) {
    if (downloadingUpdate) return
    if (!packageManager.canRequestPackageInstalls()) {
      updateStatus = getString(R.string.toast_allow_install_updates)
      runCatching { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
      return
    }
    downloadingUpdate = true
    updateStatus = getString(R.string.toast_downloading_update, update.version)
    lifecycleScope.launch {
      val apk = File(cacheDir, "updates/obsidian-${update.version}-${BuildConfig.BUILD_ABI}.apk")
      try {
        withContext(Dispatchers.IO) {
          AppUpdater.download(update, apk) { received, total ->
            updateProgress = if (total > 0) (received * 100 / total).toInt().coerceIn(0, 100) else 0
          }
          ApkUpdateVerifier.verify(this@MainActivity, apk)
          UpdateInstaller.install(this@MainActivity, apk)
        }
        updateStatus = UpdateInstaller.latestStatus(this@MainActivity)
          ?: getString(R.string.toast_download_complete_opening_installer)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Throwable) {
        apk.delete()
        updateStatus = getString(R.string.toast_download_update_failed, error.message ?: error.javaClass.simpleName)
      } finally {
        downloadingUpdate = false
      }
    }
  }

  // Anuncios del proyecto (novedades, nueva versión, enlaces): un archivo JSON publicado en la página, sin actualizador automático.
  private fun cargarAnuncios() {
    lifecycleScope.launch {
      val todos = withContext(Dispatchers.IO) { dev.obsidianreborn.android.announcements.Anuncios.cargar(this@MainActivity) }
      val descartados = dev.obsidianreborn.android.announcements.Anuncios.descartados(this@MainActivity)
      anuncios = todos.filter { it.id !in descartados }
      refrescarAvisos(todos)
    }
  }

  // obsidian:hook usuarios - the pop-up for a notice not seen yet (once per notice), the bell's list and the greeting.
  private var avisosActuales: List<dev.obsidianreborn.android.announcements.Anuncio> = emptyList()
  private var avisoPopup by mutableStateOf<dev.obsidianreborn.android.announcements.Anuncio?>(null)
  private var avisosGuardados by mutableStateOf<List<dev.obsidianreborn.android.announcements.Anuncio>>(emptyList())
  private var avisosSinLeer by mutableIntStateOf(0)
  private var apodo by mutableStateOf("")

  // obsidian:hook usuarios
  private fun refrescarAvisos(todos: List<dev.obsidianreborn.android.announcements.Anuncio>) {
    val anuncios = dev.obsidianreborn.android.announcements.Anuncios
    avisosActuales = todos
    avisosGuardados = anuncios.historial(this)
    avisosSinLeer = anuncios.sinLeer(this)
    apodo = dev.obsidianreborn.android.announcements.PlayerNames.greeting(this)
    if (avisoPopup == null) siguienteAvisoPopup()
  }

  /** The next notice not shown yet as a pop-up (it is marked as shown now, so it never comes back). */
  private fun siguienteAvisoPopup() {
    val anuncios = dev.obsidianreborn.android.announcements.Anuncios
    val vistos = anuncios.vistosPopup(this)
    avisoPopup = avisosActuales.firstOrNull { it.id !in vistos }?.also { anuncios.marcarPopup(this, it.id) }
  }

  private fun initializeGameStorage() {
    if (storageInitJob?.isActive == true) return
    storageError = null
    storageInitJob = lifecycleScope.launch {
      try {
        val result = withContext(Dispatchers.IO) { ObsidianStorage.initialize(this@MainActivity) }
        storageReady = true
        storageError = null
        refreshResources()
        Diagnostics.record("private_game_storage_ready", result.gameHome.absolutePath)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        storageReady = false
        storageError = getString(R.string.toast_storage_prepare_failed, error.message ?: error.javaClass.simpleName)
        Diagnostics.record("private_game_storage_failed", error.stackTraceToString())
        Toast.makeText(this@MainActivity, storageError, Toast.LENGTH_LONG).show()
      } finally {
        storageInitJob = null
      }
    }
  }

  /** The installed resources came from this APK's bundle (a build with no stamp counts as current). */
  private fun resourceBundleCurrent(): Boolean {
    // The game could not load them (`resources-invalid`, written by the game): reinstall on Play.
    val invalid = File(ObsidianStorage.gameHome(this), "resources-invalid")
    if (invalid.exists()) {
      Diagnostics.record("resources_invalid", invalid.readText().take(300))
      getSharedPreferences("launcher", MODE_PRIVATE).edit().remove("installed_resource_bundle_version").apply()
      invalid.delete()
      return false
    }
    val installed = getSharedPreferences("launcher", MODE_PRIVATE).getString("installed_resource_bundle_version", null)
      ?: return true
    val pack = MojangResources.pack(this) ?: return true
    return installed == MojangResources.stamp(pack)
  }

  private fun refreshResources() {
    val root = ObsidianStorage.resourcesHome(this)
    val manifest = File(root, "obsidian-resources.json")
    resourcesInstalled = runCatching {
      if (!manifest.isFile || manifest.length() !in 2..(1024L * 1024L)) {
        false
      } else {
        val metadata = JSONObject(manifest.readText())
        metadata.optInt("schema") == BuildConfig.PREPARED_RESOURCE_SCHEMA &&
          metadata.optString("minecraft") == ObsidianStorage.MINECRAFT_VERSION &&
          File(root, "assets").isDirectory && File(root, "data").isDirectory &&
          // obsidian:hook actualizaciones - an update that ships other Obsidian files reinstalls
          // them before Play (only what changed), instead of starting the new engine on old ones.
          resourceBundleCurrent()
      }
    }.getOrDefault(false)
    if (manifest.exists() && !resourcesInstalled) {
      Diagnostics.record("resource_manifest_invalid", "schema, versión o carpetas requeridas no coinciden")
    }
  }

  private fun openResourcePicker() {
    val downloads = DocumentsContract.buildDocumentUri(
      "com.android.externalstorage.documents", "primary:Download"
    )
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
      addCategory(Intent.CATEGORY_OPENABLE)
      type = "*/*"
      // Bedrock packs are served under several vendor MIME types. Validate
      // archive contents after selection instead of disabling valid files.
      putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads)
    }
    chooseResources.launch(intent)
  }

  private fun downloadResources() {
    if (!storageReady) {
      Toast.makeText(this, getString(R.string.toast_preparing_obsidian_folder), Toast.LENGTH_SHORT).show()
      return
    }
    if (importing) return
    importing = true
    remoteResourceProgress = 0
    resourceStatus = getString(R.string.toast_checking_available_resources)
    Diagnostics.record("resource_download_started")
    lifecycleScope.launch {
      var result: String? = null
      try {
        val pack = MojangResources.pack(this@MainActivity) ?: error(getString(R.string.toast_resources_missing_in_apk))
        val prefs = getSharedPreferences("launcher", MODE_PRIVATE)
        if (resourcesInstalled && prefs.getString("installed_resource_bundle_version", null) == MojangResources.stamp(pack)) {
          resourceStatus = getString(R.string.toast_resources_already_updated, pack.minecraft)
          return@launch
        }
        resourceStatus = getString(R.string.play_downloading_resources_progress, 0)
        var lastPercent = -1
        withContext(Dispatchers.IO) {
          // Mojang's files from Mojang, Obsidian's from the APK: no server of ours.
          MojangResources.install(this@MainActivity) { phase, done, total ->
            // The jar's files are a tenth of the bytes, the sounds the rest.
            val percent = when (phase) {
              MojangResources.Phase.Checking -> 0
              MojangResources.Phase.Game -> if (total > 0) (done * 10 / total).toInt() else 0
              MojangResources.Phase.Sounds -> 10 + if (total > 0) (done * 89 / total).toInt() else 0
              MojangResources.Phase.Finishing -> 99
            }.coerceIn(0, 100)
            if (percent != lastPercent) {
              lastPercent = percent
              runOnUiThread {
                remoteResourceProgress = percent
                resourceStatus = getString(R.string.play_downloading_resources_progress, percent)
              }
            }
          }
        }
        resourceStatus = getString(R.string.toast_resources_installed_verified, pack.minecraft)
        Diagnostics.record("resource_download_finished", "source=mojang; stamp=${MojangResources.stamp(pack)}")
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Throwable) {
        result = error.message ?: error.javaClass.simpleName
        resourceStatus = getString(R.string.toast_resources_install_failed, result)
        Diagnostics.record("resource_download_failed", error.stackTraceToString())
      } finally {
        importing = false
        refreshResources()
        if (result != null) Toast.makeText(this@MainActivity, resourceStatus, Toast.LENGTH_LONG).show()
      }
    }
  }

  private fun monitorResourceInstall(): Job = lifecycleScope.launch {
    val progressFile = File(ObsidianStorage.baseGameHome(this@MainActivity), "versions/26.3/resources.import.progress")
    while (isActive) {
      val progress = runCatching { progressFile.readText().trim().split('/') }.getOrNull()
      if (progress?.size == 2) {
        val completed = progress[0].toLongOrNull() ?: 0L
        val total = progress[1].toLongOrNull() ?: 0L
        if (total > 0L) {
          val percent = (completed * 100L / total).coerceIn(0L, 100L)
          resourceStatus = getString(R.string.toast_installing_resources_and_controls, percent.toInt(), (completed / 1_048_576).toInt(), (total / 1_048_576).toInt())
        }
      }
      delay(650)
    }
  }

  private fun refreshPacksAndMods() {
    if (packsRefreshJob?.isActive == true) {
      packsRefreshPending = true
      return
    }
    packsRefreshJob = lifecycleScope.launch {
      try {
        do {
          packsRefreshPending = false
          val (packs, mods, shaders) = withContext(Dispatchers.IO) {
            Triple(
              AddonManager.listResourcePacks(this@MainActivity),
              AddonManager.listMods(this@MainActivity),
              AddonManager.listShaderPacks(this@MainActivity)
            )
          }
          resourcePacks = packs
          obsidianMods = mods
          shaderPacks = shaders
        } while (packsRefreshPending)
      } finally {
        packsRefreshJob = null
      }
    }
  }

  private fun loadRegistry() {
    if (registryLoading) return
    registryLoading = true
    registryStatus = getString(R.string.toast_catalog_searching)
    lifecycleScope.launch {
      try {
        val content = withContext(Dispatchers.IO) { AddonManager.loadRegistry(this@MainActivity, forceRefresh = true) }
        registryContent = content
        registryStatus = if (content.isEmpty()) getString(R.string.toast_catalog_empty_for_version) else getString(R.string.toast_catalog_items_available, content.size)
      } catch (error: Throwable) {
        registryStatus = getString(R.string.toast_catalog_load_failed, error.message ?: error.javaClass.simpleName)
      } finally {
        registryLoading = false
      }
    }
  }

  private fun installRegistryContent(item: RegistryContent) {
    if (registryInstallingId != null) return
    registryInstallingId = item.id
    registryStatus = getString(R.string.toast_item_downloading_verifying, item.name)
    lifecycleScope.launch {
      try {
        val status = withContext(Dispatchers.IO) { AddonManager.installRegistryContent(this@MainActivity, item) }
        refreshPacksAndMods()
        registryStatus = status
      } catch (error: Throwable) {
        registryStatus = getString(R.string.toast_item_install_failed, item.name, error.message ?: error.javaClass.simpleName)
        Diagnostics.record("registry_content_install_failed", error.stackTraceToString())
      } finally {
        registryInstallingId = null
      }
    }
  }

  private fun searchModrinth(kind: String, query: String, sort: String = "downloads") {
    if (modrinthLoading) return
    modrinthLoading = true
    modrinthStatus = getString(R.string.toast_modrinth_searching)
    lifecycleScope.launch {
      try {
        val results = withContext(Dispatchers.IO) { AddonManager.searchModrinth(kind, query, sort) }
        modrinthContent = results
        modrinthStatus = if (results.isEmpty()) getString(R.string.toast_modrinth_no_results) else getString(R.string.toast_modrinth_results_count, results.size)
      } catch (error: Throwable) {
        modrinthStatus = getString(R.string.toast_modrinth_search_failed, error.message ?: error.javaClass.simpleName)
      } finally { modrinthLoading = false }
    }
  }

  private fun installModrinthContent(item: ModrinthContent) {
    if (modrinthInstallingId != null) return
    modrinthInstallingId = item.id
    modrinthStatus = getString(R.string.toast_item_downloading_verifying, item.name)
    lifecycleScope.launch {
      try {
        val status = withContext(Dispatchers.IO) { AddonManager.installModrinthContent(this@MainActivity, item) }
        refreshPacksAndMods()
        modrinthStatus = status
        Toast.makeText(this@MainActivity, status, Toast.LENGTH_SHORT).show()
      } catch (error: Throwable) {
        val msg = getString(R.string.toast_item_install_failed, item.name, error.message ?: error.javaClass.simpleName)
        modrinthStatus = msg
        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
        Diagnostics.record("modrinth_content_install_failed", error.stackTraceToString())
      } finally {
        modrinthInstallingId = null
      }
    }
  }

  private fun openResourcePackPicker() {
    val downloads = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
      addCategory(Intent.CATEGORY_OPENABLE)
      type = "*/*"
      putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
      putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads)
    }
    chooseResourcePack.launch(intent)
  }

  private fun openShaderPackPicker() {
    val downloads = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
      addCategory(Intent.CATEGORY_OPENABLE)
      type = "*/*"
      putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
      putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads)
    }
    chooseShaderPack.launch(intent)
  }

  private fun openModPicker() {
    val downloads = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
      addCategory(Intent.CATEGORY_OPENABLE)
      type = "*/*"
      putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
      putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads)
    }
    chooseMod.launch(intent)
  }

  private fun openSkinPicker() {
    val downloads = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
      addCategory(Intent.CATEGORY_OPENABLE)
      type = "image/png"
      putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png"))
      putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads)
    }
    chooseSkin.launch(intent)
  }

  /** Opening the launcher with a Microsoft session already made: look the account's skin up by UUID (module `skin-cuenta`). */
  private fun syncAccountSkinOnOpen() {
    val name = TokenVault.name(this) ?: return
    val uuid = TokenVault.uuid(this) ?: return
    lifecycleScope.launch {
      val changed = withContext(Dispatchers.IO) {
        runCatching { dev.obsidianreborn.android.storage.AccountSkin.syncByUuid(this@MainActivity, name, uuid) }
          .onFailure { Diagnostics.record("account_skin_sync_failed", it.stackTraceToString()) }
          .getOrDefault(false)
      }
      if (changed) skinUpdateTrigger++
    }
  }

  /** Downloads the account's skin (module `skin-cuenta`) and refreshes the launcher's pictures of it. */
  private suspend fun syncAccountSkin(session: MinecraftSession) {
    val changed = withContext(Dispatchers.IO) {
      runCatching { dev.obsidianreborn.android.storage.AccountSkin.sync(this@MainActivity, session) }
        .onFailure { Diagnostics.record("account_skin_sync_failed", it.stackTraceToString()) }
        .getOrDefault(false)
    }
    if (changed) skinUpdateTrigger++
  }

  private fun importSkin(uri: Uri) {
    lifecycleScope.launch {
      val profile = offlineProfiles.selected
      val result = withContext(Dispatchers.IO) {
        SkinManager.importSkin(this@MainActivity, profile, uri)
      }
      result.onSuccess {
        skinUpdateTrigger++
        Toast.makeText(this@MainActivity, getString(R.string.toast_skin_updated, profile), Toast.LENGTH_SHORT).show()
      }.onFailure { error ->
        val message = if (error is SkinManager.SkinValidationException) {
          getString(error.reasonResId, *error.formatArgs)
        } else {
          error.message ?: getString(R.string.skin_error_corrupt)
        }
        Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
      }
    }
  }

  private fun resetSkin() {
    val profile = offlineProfiles.selected
    SkinManager.deleteSkin(this, profile)
    skinUpdateTrigger++
    Toast.makeText(this, getString(R.string.toast_skin_reset, profile), Toast.LENGTH_SHORT).show()
  }

  private fun openGameFiles() {
    val uri=Uri.parse("content://${BuildConfig.APPLICATION_ID}.files/document/game")
    try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"vnd.android.document/directory").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    catch (_:android.content.ActivityNotFoundException) {Toast.makeText(this, getString(R.string.toast_open_files_hint), Toast.LENGTH_LONG).show()}
  }

  private fun importResources(uri: Uri) {
    if (!storageReady) { Toast.makeText(this, getString(R.string.toast_preparing_obsidian_folder), Toast.LENGTH_SHORT).show(); return }
    if (importing) return
    importing = true
    Diagnostics.record("resource_import_started")
    lifecycleScope.launch {
      val progressMonitor = monitorResourceInstall()
      val result = try { withContext(Dispatchers.IO) {
        val gameHome = ObsidianStorage.baseGameHome(this@MainActivity)
        val archive = File(cacheDir, "selected-resources.zip")
        try {
          gameHome.mkdirs()
          val input = contentResolver.openInputStream(uri) ?: error(getString(R.string.toast_android_read_file_failed))
          input.use { source ->
            archive.outputStream().use { target ->
              val buffer = ByteArray(512 * 1024)
              var total = 0L
              while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 2L * 1024 * 1024 * 1024) { getString(R.string.toast_zip_exceeds_limit) }
                target.write(buffer, 0, count)
              }
            }
          }
          val message = NativeBridge.importResourceZip(archive.absolutePath, gameHome.absolutePath)
          if (message.isNullOrBlank()) null else message
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (error: Exception) {
          error.message ?: getString(R.string.toast_file_install_failed)
        } finally {
          archive.delete()
        }
      } } finally { progressMonitor.cancel(); progressMonitor.join() }
      importing = false
      Diagnostics.record(if (result == null) "resource_import_finished" else "resource_import_failed", result.orEmpty())
      refreshResources()
      resourceStatus = result ?: getString(R.string.toast_zip_imported_success)
      Toast.makeText(this@MainActivity, resourceStatus, Toast.LENGTH_LONG).show()
    }
  }

  private fun signIn() {
    if (signingIn || signInJob != null) return
    if (BuildConfig.MSA_CLIENT_ID.isBlank()) {
      signInError = getString(R.string.toast_msa_not_configured)
      return
    }
    signInError = null
    signInJob = lifecycleScope.launch {
      signingIn = true
      try {
        val session = MicrosoftAccount.signIn(BuildConfig.MSA_CLIENT_ID) { code, uri ->
          signInCode = code
          verificationUri = uri
          MicrosoftLinkActivity.open(this@MainActivity, uri, code)
        }
        withContext(Dispatchers.IO) { TokenVault.save(this@MainActivity, session) }
        // obsidian:hook skin-cuenta
        syncAccountSkin(session)
        accountName = session.name
        microsoftSessionAvailable = true
        useMicrosoftAccount = true
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putBoolean("use_microsoft_account", true).apply()
        signInCode = null
        verificationUri = null
        Toast.makeText(this@MainActivity, getString(R.string.toast_signed_in_as, session.name), Toast.LENGTH_LONG).show()
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Throwable) {
        signInCode = null
        verificationUri = null
        signInError = error.message ?: getString(R.string.toast_sign_in_failed)
      } finally {
        MicrosoftLinkActivity.close()
        signingIn = false
        signInJob = null
      }
    }
  }

  private fun cancelSignIn() {
    signInJob?.cancel()
    // Keep the job until its finally block completes, so an old cancellation
    // cannot clear the state of a newer login attempt.
    signingIn = false
    signInCode = null
    verificationUri = null
    MicrosoftLinkActivity.close()
  }

  /** Reopens the in-launcher link page (the code is already in it). */
  private fun openVerificationPage() {
    val code = signInCode ?: return
    MicrosoftLinkActivity.open(this, verificationUri ?: MicrosoftAccount.linkPage(code), code)
  }

  private fun copySignInCode() {
    val code = signInCode ?: return
    val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.auth_clipboard_label), code))
    Toast.makeText(this, getString(R.string.toast_code_copied), Toast.LENGTH_SHORT).show()
  }

  private fun signOut() {
    TokenVault.signOut(this)
    accountName = null
    microsoftSessionAvailable = false
    useMicrosoftAccount = false
    getSharedPreferences("launcher", MODE_PRIVATE).edit().putBoolean("use_microsoft_account", false).apply()
    Toast.makeText(this, getString(R.string.toast_signed_out), Toast.LENGTH_SHORT).show()
  }

  private fun startGame(directServer: String? = null) {
    if (!storageReady) {
      Toast.makeText(this, getString(R.string.toast_preparing_game_data), Toast.LENGTH_SHORT).show()
      return
    }
    if (!resourcesInstalled) {
      downloadResources()
      return
    }
    if (gameLaunchPending) return
    val runningInstance = GameInstanceStore.runningInstanceId(this)
    if (runningInstance != null && runningInstance != gameInstances.selectedId) {
      Toast.makeText(
        this,
        getString(R.string.toast_running_instance_conflict),
        Toast.LENGTH_LONG,
      ).show()
      return
    }
    gameLaunchPending = true
    lifecycleScope.launch {
      try {
        var session: MinecraftSession? = null
        if (useMicrosoftAccount) {
          if (accountName == null) {
            Toast.makeText(this@MainActivity, getString(R.string.toast_sign_in_required), Toast.LENGTH_LONG).show()
            return@launch
          }
          val refreshToken = withContext(Dispatchers.IO) { TokenVault.refreshToken(this@MainActivity) }
          if (BuildConfig.MSA_CLIENT_ID.isBlank() || refreshToken == null) {
            Toast.makeText(this@MainActivity, getString(R.string.toast_microsoft_session_failed), Toast.LENGTH_LONG).show()
            return@launch
          }
          try {
            val renewed = MicrosoftAccount.refresh(BuildConfig.MSA_CLIENT_ID, refreshToken)
            withContext(Dispatchers.IO) { TokenVault.save(this@MainActivity, renewed) }
            syncAccountSkin(renewed) // obsidian:hook skin-cuenta
            session = renewed
            accountName = renewed.name
          } catch (error: Throwable) {
            if (error is CancellationException) throw error
            if (error is AccountEligibilityException) {
              Toast.makeText(this@MainActivity, error.message, Toast.LENGTH_LONG).show()
              return@launch
            }
            Toast.makeText(this@MainActivity, getString(R.string.toast_microsoft_refresh_failed, error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
            return@launch
          }
        }
        val attempt = withContext(Dispatchers.IO) {
          val previous = PlayAttemptTracker.getActiveAttempt(this@MainActivity)
          if (runningInstance != null && previous?.instanceId == gameInstances.selectedId) {
            previous
          } else {
            if (previous != null) PlayAttemptTracker.finishAttempt(
              this@MainActivity, "recovered_before_play", expectedAttemptId = previous.id)
            check(PlayAttemptTracker.getActiveAttempt(this@MainActivity) == null) {
              getString(R.string.toast_diagnostic_save_failed)
            }
            PlayAttemptTracker.startAttempt(this@MainActivity, gameInstances.selectedId).also {
              val recovered = GraphicsStartupRecovery.prepare(this@MainActivity, it)
              Diagnostics.record("graphics_startup_prepared", "attempt_id=${it.id} force_gles=$recovered")
            }
          }
        }
        try {
          gameInstances = withContext(Dispatchers.IO) {
            GameInstanceStore.validateAndBindEngine(this@MainActivity, gameInstances) { request ->
              NativeBridge.engineContract(request)
            }
          }
          withContext(Dispatchers.IO) {
            val gameHome = ObsidianStorage.gameHome(this@MainActivity)
            PerformanceProfile.restoreLegacyIfPresent(gameHome)
            File(gameHome,"performance-recording").writeText("1")
            writeLaunchSession(session, offlineProfiles.selected, directServer)
          }
        } catch (cancelled: CancellationException) {
          PlayAttemptTracker.finishAttempt(this@MainActivity, "launch_cancelled")
          throw cancelled
        } catch (error: Throwable) {
          Diagnostics.record("launch_failed",error.stackTraceToString())
          PlayAttemptTracker.finishAttempt(this@MainActivity, "launch_failed", error.message.orEmpty())
          queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
          Toast.makeText(this@MainActivity, getString(R.string.toast_game_launch_failed, error.message ?: ""), Toast.LENGTH_LONG).show()
          return@launch
        }
        Diagnostics.record("game_start_requested", "attempt_id=${attempt.id}")
        // obsidian:hook precarga - the hidden game (if any) continues with these launch arguments.
        GamePrewarm.signalGo(ObsidianStorage.gameHome(this@MainActivity))
        // El launcher cede su escena al juego: pantalla del logo y memoria gráfica libre.
        dev.obsidianreborn.android.ui.launcher.LaunchIntro.beginGameLaunch()
        startActivity(
          Intent(this@MainActivity, ObsidianNativeActivity::class.java)
            // The native activity runs in its own process. Reorder an existing
            // activity to the front to resume its live session; after it exits,
            // Android creates a fresh process for the next game session.
            // obsidian:hook precarga
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("dev.obsidianreborn.android.PLAY_ATTEMPT_ID", attempt.id)
        )
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        dev.obsidianreborn.android.ui.launcher.LaunchIntro.onLauncherResumed()
        Diagnostics.record("game_launch_failed", error.stackTraceToString())
        PlayAttemptTracker.finishAttempt(this@MainActivity, "game_launch_failed", error.message.orEmpty())
        queueStatus = DiagnosticQueueManager.getQueueStatus(this@MainActivity)
        Toast.makeText(this@MainActivity, getString(R.string.toast_game_open_failed, error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
      } finally {
        gameLaunchPending = false
      }
    }
  }

  private fun writeLaunchSession(session: MinecraftSession?, offlineName: String, directServer: String? = null) {
    val gameHome = ObsidianStorage.gameHome(this).apply { mkdirs() }
    val config = File(gameHome, "launch.json")
    val prior = runCatching { JSONArray(config.readText()) }.getOrNull() ?: JSONArray()
    val previousArguments = (0 until prior.length()).map(prior::optString)
    val arguments = persistentLaunchArguments(previousArguments).toMutableList()
    if (session != null) {
      // The one-use session contains an access token; keep it in internal app storage.
      val sessionDir = File(filesDir, "sessions").apply { mkdirs() }
      val sessionFile = File(sessionDir, "android-${UUID.randomUUID()}.json")
      sessionFile.writeText(JSONObject()
        .put("name", session.name)
        .put("uuid", session.uuid)
        .put("access_token", session.accessToken)
        .put("user_type", "msa")
        .put("xuid", session.xuid ?: JSONObject.NULL)
        .toString())
      sessionFile.setReadable(false, false)
      sessionFile.setReadable(true, true)
      arguments += listOf("--session-file", sessionFile.absolutePath)
    } else {
      arguments += listOf("--name", offlineName)
      val isSlim = SkinManager.getPreferredModel(this, offlineName)
      val model = if (isSlim) "slim" else "classic"
      arguments += listOf("--skin-model", model)
      if (SkinManager.hasCustomSkin(this, offlineName)) {
        val skinFile = SkinManager.getSkinFile(this, offlineName)
        if (skinFile.canRead()) {
          arguments += listOf("--skin", skinFile.absolutePath)
        }
      }
    }
    val gameLang = LauncherLanguageManager.getGameLanguageCode(this, launcherLanguage)
    LauncherLanguageManager.syncGameLanguage(this, launcherLanguage)
    arguments += listOf("--lang", gameLang)
    if (!directServer.isNullOrBlank()) {
      arguments += listOf("--server", directServer.trim())
    }
    config.writeText(JSONArray(arguments).toString())
  }

  private fun applyDisplayCutoutAlways() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      window.attributes = window.attributes.apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
      }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      window.attributes = window.attributes.apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
      }
    }
  }

  private fun applyLauncherWindowInsets() {
    WindowCompat.getInsetsController(window, window.decorView).apply {
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      hide(WindowInsetsCompat.Type.systemBars())
    }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      applyLauncherWindowInsets()
    }
  }
}

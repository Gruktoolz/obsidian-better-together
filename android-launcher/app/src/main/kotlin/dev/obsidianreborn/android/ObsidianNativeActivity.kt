package dev.obsidianreborn.android

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NativeActivity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.hardware.display.DisplayManager
import android.os.HandlerThread
import android.os.Build
import android.os.Bundle
import android.os.FileObserver
import android.os.Process
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.obsidianreborn.android.diagnostics.Diagnostics
import dev.obsidianreborn.android.diagnostics.PlayAttemptTracker

import dev.obsidianreborn.android.performance.AdpfThermalManager
import dev.obsidianreborn.android.storage.ObsidianStorage
import dev.obsidianreborn.android.storage.GameInstance
import dev.obsidianreborn.android.storage.GameInstanceStore
import java.io.File
import org.json.JSONObject

/**
 * Reserve visually obscured edges. Gesture-priority regions are not occlusion:
 * on some phones they remain very large even with system bars hidden, and
 * using them as padding moves the whole HUD and enlarges the chat header.
 */
internal fun mergedGameplaySafeInsets(
  bars: Insets,
  cutout: Insets,
): Insets = Insets.of(
  maxOf(bars.left, cutout.left),
  maxOf(bars.top, cutout.top),
  maxOf(bars.right, cutout.right),
  maxOf(bars.bottom, cutout.bottom),
)

/** NativeActivity that forwards Android's changing safe area, sensors, and presentation settings to the game. */
class ObsidianNativeActivity : NativeActivity() {
  // Keep API 33-only framework types out of this activity's eagerly loaded fields.
  // Android 10–12 use onBackPressed(); the helper is created only on API 33+.
  private var api33BackRegistration: Api33BackRegistration? = null
  /** The display rate asked for (`requestDisplayRefreshRate`), also told to the surface (`holdFrameRate`). */
  @Volatile private var wantedRate = 0f
  private var sensorManager: SensorManager? = null
  private var gyroSensor: Sensor? = null
  @Volatile private var gyroListening = false
  @Volatile private var gyroEnabled = false
  @Volatile private var activityResumed = false
  private val gyroStateLock = Any()
  private var gyroThread: HandlerThread? = null
  private var gyroHandler: Handler? = null
  private var lastGyroTimestampNs = 0L
  private var filteredGyroX = 0f
  private var filteredGyroY = 0f
  private var touchSettingsObserver: FileObserver? = null
  private var activeInstanceId: String = GameInstance.DEFAULT_ID
  private var activeInstanceHome: File? = null
  private var obsidianImeView: ObsidianImeInputView? = null
  /** The engine has a text field open (it asked for the keyboard and has not let go): the keyboard comes back with the window focus. */
  private var imeWanted = false
  private val adpfThermalManager by lazy { AdpfThermalManager(this) }

  private val displayListener = object : DisplayManager.DisplayListener {
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit
    override fun onDisplayChanged(displayId: Int) {
      reportDisplayRefreshRate()
    }
  }

  @Suppress("DEPRECATION")
  private fun reportDisplayRefreshRate() {
    NativeBridge.reportDisplayRefreshRate(windowManager.defaultDisplay.refreshRate)
  }

  private fun gameHome(): File = activeInstanceHome ?: ObsidianStorage.gameHome(this)

  private val gyroListener = object : SensorEventListener {
    override fun onSensorChanged(event: SensorEvent) {
      synchronized(gyroStateLock) {
        if (event.sensor.type != Sensor.TYPE_GYROSCOPE || !gyroEnabled || !gyroListening) return
        if (event.values.size < 3) return
        val previousTimestampNs = lastGyroTimestampNs
        lastGyroTimestampNs = event.timestamp
        if (previousTimestampNs == 0L) {
          filteredGyroX = 0f
          filteredGyroY = 0f
          return
        }
        val elapsedNs = event.timestamp - previousTimestampNs
        if (elapsedNs <= 0L || elapsedNs > MAX_GYRO_GAP_NS) {
          filteredGyroX = 0f
          filteredGyroY = 0f
          return
        }
        val dt = (elapsedNs * NANOS_TO_SECONDS).toFloat()
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          display?.rotation ?: Surface.ROTATION_0
        } else {
          @Suppress("DEPRECATION")
          windowManager.defaultDisplay.rotation
        }
        // Rates about the SCREEN's own axes (x to the right, y up, right-hand rule), whatever the rotation. In landscape
        // the old mapping had both signs reversed, which made turning the phone to the right turn the camera left.
        val (screenX, screenY) = when (rotation) {
          Surface.ROTATION_90 -> Pair(-event.values[1], event.values[0])
          Surface.ROTATION_180 -> Pair(-event.values[0], -event.values[1])
          Surface.ROTATION_270 -> Pair(event.values[1], -event.values[0])
          else -> Pair(event.values[0], event.values[1])
        }
        // Smooth sensor noise with a time-based low-pass filter. Filtering rates
        // (then integrating with the event timestamp) keeps response independent
        // of display FPS and avoids dropping intermediate sensor samples.
        val alpha = (dt / (GYRO_FILTER_TAU_SECONDS.toFloat() + dt)).coerceIn(0f, 1f)
        filteredGyroX += alpha * (screenX - filteredGyroX)
        filteredGyroY += alpha * (screenY - filteredGyroY)
        val rateX = if (kotlin.math.abs(filteredGyroX) < GYRO_DEADZONE_RAD_PER_SEC) 0f else filteredGyroX
        val rateY = if (kotlin.math.abs(filteredGyroY) < GYRO_DEADZONE_RAD_PER_SEC) 0f else filteredGyroY

        // In landscape, vertical-axis rotation controls yaw and horizontal-axis
        // rotation controls pitch. Rust applies the camera's pitch clamp.
        // Turn the phone to the right -> look right (negative rate about the vertical axis); raise its top -> look up.
        val yawDeltaRad = -rateY * dt
        // Vertical was reversed on the POCO (12-nov-2026): raising the top of the phone must look up.
        val pitchDeltaRad = -rateX * dt
        if (yawDeltaRad != 0f || pitchDeltaRad != 0f) {
          NativeBridge.reportGyroscope(yawDeltaRad, pitchDeltaRad)
        }
      }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
  }

  private companion object {
    const val GYRO_MAX_PERIOD_US = 10_000
    const val GYRO_MIN_PERIOD_US = 2_500
    const val GYRO_FILTER_HZ = 60.0
    const val GYRO_DEADZONE_RAD_PER_SEC = 0.008f
    const val MAX_GYRO_GAP_NS = 100_000_000L
    const val NANOS_TO_SECONDS = 1e-9
    const val GYRO_FILTER_TAU_SECONDS = 1.0 / (2.0 * Math.PI * GYRO_FILTER_HZ)
  }

  /**
   * The engine takes the offline skin from the environment (OBSIDIAN_OFFLINE_SKIN and
   * OBSIDIAN_OFFLINE_SKIN_MODEL) and the language from options.txt, which the launcher already
   * writes; those options leave launch.json before the native thread reads it.
   */
  private fun adaptLaunchArguments(home: File) {
    val file = File(home, "launch.json")
    if (!file.isFile) return
    val input = org.json.JSONArray(file.readText())
    val kept = org.json.JSONArray()
    var i = 0
    while (i < input.length()) {
      val arg = input.getString(i)
      val value = if (i + 1 < input.length()) input.getString(i + 1) else ""
      when (arg) {
        "--skin" -> { android.system.Os.setenv("OBSIDIAN_OFFLINE_SKIN", value, true); i += 2 }
        "--skin-model" -> { android.system.Os.setenv("OBSIDIAN_OFFLINE_SKIN_MODEL", value, true); i += 2 }
        "--lang" -> i += 2
        else -> { kept.put(arg); i += 1 }
      }
    }
    if (kept.length() != input.length()) file.writeText(kept.toString())
  }

  /** Started hidden by the launcher (`GamePrewarm`): loading only, until Play brings it to front. */
  private var prewarmed = false

  override fun onCreate(savedInstanceState: Bundle?) {
    // obsidian:hook precarga
    prewarmed = intent.getBooleanExtra(GamePrewarm.EXTRA, false)
    // obsidian:hook sin-aviso-anr
    if (!prewarmed) setObsidianStartupHold(true) // until the engine draws its title (`phone::startup_hold`)
    runCatching {
      val gameHome = ObsidianStorage.gameHome(this)
      if (!prewarmed) GamePrewarm.goFile(gameHome).delete() // a Play that came first keeps its go file
    }
    if (prewarmed) {
      hideWindow()
      // The engine reads this when its native thread starts (`obsidian_prewarm::init`).
      // obsidian:hook precarga
      runCatching { android.system.Os.setenv("OBSIDIAN_PREWARM", "1", true) }
    }
    // obsidian:hook herramientas - a test aid: `adb shell setprop debug.obsidian.env "OBSIDIAN_SPIKES=8"` (pairs
    // separated by spaces; only OBSIDIAN_* and OBSIDIAN_* names) sets the engine's environment before it starts.
    runCatching {
      getExternalFilesDir(null) // makes the folder `files/` of the app's external storage, where traces and profiles go
      // obsidian:hook herramientas
      // Two properties (a property value holds 92 bytes at most).
      val line = listOf("debug.obsidian.env", "debug.obsidian.env2").joinToString(" ") { key ->
        ProcessBuilder("getprop", key).start().inputStream.bufferedReader().readText().trim()
      }
      line.split(' ').filter { it.contains('=') }.forEach { pair ->
        val name = pair.substringBefore('=')
        if (name.startsWith("OBSIDIAN_") || name.startsWith("OBSIDIAN_") || name == "LLVM_PROFILE_FILE") {
          android.system.Os.setenv(name, pair.substringAfter('='), true)
        }
      }
    }
    // obsidian:hook autorreparacion - the engine repaired the settings after a world that did not open.
    runCatching {
      val notice = File(ObsidianStorage.gameHome(this), "repair-notice")
      if (notice.isFile) {
        val pack = runCatching { notice.readLines().getOrNull(1).orEmpty().trim() }.getOrDefault("")
        notice.delete()
        // With the pack's name when the engine says it: the one to leave alone on this phone.
        val text = if (pack.isNotEmpty()) {
          "El mundo anterior no abrió con el shader «$pack»: se desactivó junto con los ajustes pesados. Si lo vuelves a activar y falla otra vez, prueba con otro."
        } else {
          "El mundo anterior no abrió: se desactivaron el shader y los ajustes pesados. Puedes volver a activarlos en Gráficos."
        }
        runOnUiThread { android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show() }
      }
    }
    val attemptIdFromExtra = intent.getStringExtra("dev.obsidianreborn.android.PLAY_ATTEMPT_ID")
    val attemptId = attemptIdFromExtra ?: runCatching {
      val home = ObsidianStorage.gameHome(this)
      File(home, "active-play-attempt-id.txt").takeIf { it.isFile }?.readText()?.trim()
    }.getOrNull()
    if (!prewarmed) {
      if (!attemptId.isNullOrBlank()) {
        Diagnostics.setPlayAttemptId(attemptId)
      }
      Diagnostics.record("game_activity_created", "attempt_id=${attemptId.orEmpty()} pid=${Process.myPid()}")
      PlayAttemptTracker.recordGameProcess(this, Process.myPid(), packageName + ":game")
      PlayAttemptTracker.updatePhase(this, "game_activity_created")
    } else {
      Diagnostics.record("game_activity_prewarmed", "pid=${Process.myPid()}")
    }
    // Debug builds expose the game's control endpoint over localhost with a token, so a host
    // can reach it through `adb forward` (crates/obsidian-client/src/control.rs). Set before the
    // native thread starts.
    if (BuildConfig.DEBUG) {
      runCatching { android.system.Os.setenv("OBSIDIAN_CONTROL_TCP", "1", true) }
    }
    // Also when started hidden: the engine stops on an argument it does not know (`--skin-model`),
    // and what this consumes is stale anyway; Play repeats it with the fresh arguments.
    runCatching { adaptLaunchArguments(ObsidianStorage.gameHome(this)) }
    // Obsidian expects a desktop main thread's stack; android_main is a Rust thread, so its
    // size follows RUST_MIN_STACK (read when the native thread starts). 64 MiB, as reserved
    // address space: only the pages used take memory.
    runCatching { android.system.Os.setenv("RUST_MIN_STACK", (64 shl 20).toString(), true) }
    WindowCompat.setDecorFitsSystemWindows(window, false)
    applyGameDisplayCutoutAlways()
    super.onCreate(savedInstanceState)
    if (BuildConfig.DEBUG && intent.getBooleanExtra("dev.obsidianreborn.android.TEST_CRASH_SIGSEGV", false)) {
      Diagnostics.record("test_crash_triggered", "pid=${Process.myPid()}")
      try {
        NativeBridge.triggerDebugCrash()
      } catch (t: Throwable) {
        Process.sendSignal(Process.myPid(), 11)
      }
    }
    activeInstanceId = getSharedPreferences("launcher", Context.MODE_PRIVATE)
      .getString("selected_game_instance_v1", GameInstance.DEFAULT_ID) ?: GameInstance.DEFAULT_ID
    activeInstanceHome = runCatching { GameInstanceStore.home(this, activeInstanceId) }
      .getOrElse { ObsidianStorage.baseGameHome(this) }
    if (!prewarmed) runCatching { GameInstanceStore.recordRunning(this, activeInstanceId, Process.myPid()) }
    requestDisplayRefreshRate()
    reportDisplayRefreshRate()
    getSystemService(android.content.ClipboardManager::class.java)
      ?.addPrimaryClipChangedListener(clipboardListener)
    getSystemService(DisplayManager::class.java).registerDisplayListener(
      displayListener, Handler(Looper.getMainLooper())
    )

    sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    refreshGyroscopePreference()
    observeTouchSettings()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      api33BackRegistration = Api33BackRegistration(this).also { it.register() }
    }

    // Pantalla completa absoluta: el juego ignora marcos y recorte de cámara en todos los bordes.
    WindowCompat.setDecorFitsSystemWindows(window, false)
    applyGameDisplayCutoutAlways()

    val decor = window.decorView
    val imeView = ObsidianImeInputView(this)
    (decor as? ViewGroup)?.addView(imeView, ViewGroup.LayoutParams(1, 1))
    obsidianImeView = imeView
    decor.setOnApplyWindowInsetsListener { _: View, insets: WindowInsets ->
      val compat = WindowInsetsCompat.toWindowInsetsCompat(insets)
      val ime = compat.getInsets(WindowInsetsCompat.Type.ime())
      val imeVisible = compat.isVisible(WindowInsetsCompat.Type.ime())
      val visibleFrame = Rect()
      decor.getWindowVisibleDisplayFrame(visibleFrame)
      val decorLocation = IntArray(2)
      decor.getLocationOnScreen(decorLocation)
      val visibleFrameIme = if (imeVisible) {
        (decorLocation[1] + decor.height - visibleFrame.bottom).coerceAtLeast(0)
      } else {
        0
      }
      val imeBottom = maxOf(ime.bottom, visibleFrameIme)
      // Modo inmersivo total: reportar 0 insets de barras/recortes para que el juego
      // ignore las notificaciones y dibuje a pantalla completa real sin desplazarse.
      NativeBridge.reportSafeInsets(
        0, 0, 0, 0,
        imeBottom, imeVisible
      )
      insets
    }
    decor.requestApplyInsets()
    hideSystemBars()
  }

  /** Hidden mode: a transparent window that takes neither focus nor touches (the launcher below keeps both). */
  // obsidian:hook precarga
  private fun hideWindow() {
    window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    window.attributes = window.attributes.apply { alpha = 0f }
  }

  /** Play: the game takes the screen, the focus and the touches. */
  private fun showWindow() {
    runOnUiThread {
      window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
      window.attributes = window.attributes.apply { alpha = 1f }
    }
  }

  /** Play also names its attempt in the intent: that is a go even when the go file was missed. */
  // obsidian:hook precarga
  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (prewarmed && intent.hasExtra("dev.obsidianreborn.android.PLAY_ATTEMPT_ID")) completePrewarm(force = true)
  }

  /**
   * Play has brought the hidden game to front (the go file) or someone opened it by hand: does what
   * `onCreate` left out, with the launch arguments as they are now, then lets the engine make its
   * window by removing the marker. Returns false while the game is still waiting.
   */
  // obsidian:hook precarga
  private fun completePrewarm(force: Boolean): Boolean {
    val gameHome = ObsidianStorage.gameHome(this)
    if (!prewarmed) return true
    if (!force && !GamePrewarm.goFile(gameHome).exists()) return false
    prewarmed = false
    // The skin of the previous account must not outlive it: clear, then take what Play wrote.
    runCatching {
      android.system.Os.setenv("OBSIDIAN_OFFLINE_SKIN", "", true)
      android.system.Os.setenv("OBSIDIAN_OFFLINE_SKIN_MODEL", "", true)
    }
    runCatching { adaptLaunchArguments(gameHome) }
    val attemptId = runCatching {
      File(gameHome, "active-play-attempt-id.txt").takeIf { it.isFile }?.readText()?.trim()
    }.getOrNull()
    if (!attemptId.isNullOrBlank()) Diagnostics.setPlayAttemptId(attemptId)
    Diagnostics.record("game_activity_created", "attempt_id=${attemptId.orEmpty()} pid=${Process.myPid()} prewarmed=true")
    PlayAttemptTracker.recordGameProcess(this, Process.myPid(), packageName + ":game")
    PlayAttemptTracker.updatePhase(this, "game_activity_created")
    runCatching { GameInstanceStore.recordRunning(this, activeInstanceId, Process.myPid()) }
    GamePrewarm.goFile(gameHome).delete()
    showWindow()
    // obsidian:hook entrada-fisica - the game was already resumed while hidden: no `onResume` will come.
    if (activityResumed) resumeSetup()
    // obsidian:hook precarga
    runCatching { NativeBridge.prewarmGo() }
    // Gameplay does not need a translucent window (it makes the compositor blend every frame with
    // what is below): the system call exists but is not public, so a failure is simply ignored.
    runCatching {
      Activity::class.java.getDeclaredMethod("convertFromTranslucent").apply { isAccessible = true }.invoke(this)
    }
    return true
  }

  /**
   * Input shield (module `sin-aviso-anr`). `NativeActivity` hands the window's input queue to the native
   * thread, so a touch waits there for that thread and Android shows "not responding" when one waits 5 s.
   * While the engine reports its loop blocked (`obsidian_stall`), a transparent panel window over the game
   * takes the touches instead (none reach the queue) and goes away when the loop answers again.
   */
  private var inputShield: View? = null
  private val STARTUP_HOLD_MS = 60_000L

  // obsidian:hook sin-aviso-anr
  @Volatile private var inputBusy = false

  fun setObsidianInputBusy(busy: Boolean) {
    inputBusy = busy
    runOnUiThread { refreshInputShield() }
  }

  /**
   * The start of the game and the opening of a world block the native thread for 3-25 s (11 ANR reports of the
   * 0.7.0-beta.1: `handoff.start_game`, `title.shown`, `renderer.entity_pipelines`, `world.first_frame`), and a touch
   * that arrives in the 400 ms before the stall is noticed, or a gesture already under way, waits in the game's
   * queue. So the shield stands from the start of those steps (here, and the engine for a world: `startup_hold`)
   * until the engine says it is drawing again, with a minute as the longest it may hold.
   */
  // obsidian:hook sin-aviso-anr
  @Volatile private var startupHold = false
  private var holdSince = 0L
  private val holdHandler = android.os.Handler(android.os.Looper.getMainLooper())

  fun setObsidianStartupHold(hold: Boolean) {
    startupHold = hold
    if (hold) {
      holdSince = android.os.SystemClock.elapsedRealtime()
      holdHandler.postDelayed({ refreshInputShield() }, STARTUP_HOLD_MS + 50)
    }
    runOnUiThread { refreshInputShield() }
  }

  private fun shieldWanted(): Boolean {
    val held = startupHold && android.os.SystemClock.elapsedRealtime() - holdSince < STARTUP_HOLD_MS
    return (inputBusy || held) && !prewarmed
  }

  private fun refreshInputShield() {
    if (shieldWanted()) showInputShield() else hideInputShield()
  }

  /** The first few shield events go to the report (`Diagnostics`), so an ANR says whether the shield was up. */
  private var shieldNotes = 0

  private fun noteShield(event: String, detail: String = "") {
    if (shieldNotes++ < 8) Diagnostics.record(event, detail)
  }

  private fun showInputShield() {
    if (inputShield != null || isFinishing) return
    // The window may not have its token yet (the first seconds of a start): try again while the
    // game is still blocked, or the touches of that start wait 5 s in its queue (ANR).
    val token = window.decorView.windowToken
    if (token == null) {
      noteShield("input_shield_no_token")
      window.decorView.postDelayed({ if (shieldWanted()) showInputShield() }, 100)
      return
    }
    val view = View(this).apply {
      isClickable = true
      setOnTouchListener { _, _ -> true }
    }
    val params = WindowManager.LayoutParams(
      WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
      WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
      android.graphics.PixelFormat.TRANSPARENT,
    ).apply { this.token = token }
    runCatching { windowManager.addView(view, params); inputShield = view }
      .onSuccess { noteShield("input_shield_up") }
      .onFailure { noteShield("input_shield_failed", it.toString().take(160)) }
  }

  private fun hideInputShield() {
    inputShield?.let { runCatching { windowManager.removeView(it) } }
    inputShield = null
  }

  /** The game's "Open Folder" buttons (module `archivos`): the folder in the system file manager. */
  // obsidian:hook archivos
  fun openObsidianPath(path: String) {
    runOnUiThread { dev.obsidianreborn.android.storage.GameFiles.open(this, path) }
  }

  /** A link the game wants opened (module `archivos`). */
  fun openObsidianUrl(url: String) {
    runOnUiThread { dev.obsidianreborn.android.storage.GameFiles.openUrl(this, url) }
  }

  /** Focus the hidden editor so Gboard has a real InputConnection to commit into. */
  fun requestObsidianTextInput() {
    runOnUiThread {
      imeWanted = true
      val editor = obsidianImeView ?: return@runOnUiThread
      editor.requestFocus()
      (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
        ?.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
    }
  }

  /**
   * obsidian:hook controles-perfiles - Options > Controls > "Customize controls": the same editor as Settings in the
   * launcher (the prototype's own code), over the game. It writes the profile files; the game reloads them on return.
   */
  fun openControlsEditor(overlay: Boolean, inventory: Boolean) {
    runOnUiThread {
      val home = ObsidianStorage.gameHome(this)
      startActivity(
        android.content.Intent(this, dev.obsidianreborn.controles.MainActivity::class.java)
          .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
          .putExtra("carpeta", java.io.File(home, "obsidian-controles").absolutePath)
          .putExtra("espanol", resources.configuration.locales[0].language == "es")
          .putExtra("superposicion", overlay)
          .putExtra("inventario", inventory),
      )
    }
  }

  /**
   * obsidian:hook portapapeles - text copied in the game (F3+C coordinates, a chat line, a seed...) goes to Android's clipboard;
   * before, the game kept it inside itself and said "copied" with the system clipboard still empty.
   */
  fun setClipboardText(text: String) {
    runOnUiThread {
      runCatching {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Obsidian", text))
      }
    }
  }

  /** The game holds the mouse (pointer capture): kept to take it again when the window regains focus. */
  @Volatile private var pointerCaptureWanted = false

  /**
   * obsidian:hook entrada-fisica - the game's `set_cursor_grab(Locked)`: a mouse turns the camera with
   * no cursor, as on a computer ("1"), or is free again for menus ("0"). Called from any thread.
   */
  fun setObsidianPointerCapture(on: String) {
    pointerCaptureWanted = on == "1"
    runOnUiThread {
      runCatching {
        val view = window.decorView
        if (pointerCaptureWanted) view.requestPointerCapture() else view.releasePointerCapture()
      }
    }
  }

  /** Dismiss Gboard when Obsidian leaves its active text field. */
  fun hideObsidianTextInput() {
    runOnUiThread {
      imeWanted = false
      val editor = obsidianImeView ?: return@runOnUiThread
      (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
        ?.hideSoftInputFromWindow(editor.windowToken, 0)
      editor.clearFocus()
    }
  }

  /** Ask Android for the supported display rate nearest the configured frame cap. */
  @Suppress("DEPRECATION")
  private fun requestDisplayRefreshRate() {
    val display = windowManager.defaultDisplay
    val supported = display.supportedModes
      .map { it.refreshRate }
      .filter { it.isFinite() && it >= 30f }
      .distinct()
      .sorted()
    if (supported.isEmpty()) return

    val configuredCap = runCatching {
      File(gameHome(), "options.txt").useLines { lines ->
        lines.firstNotNullOfOrNull { line ->
          line.takeIf { it.startsWith("maxFps:") }
            ?.substringAfter(':')?.trim()?.toIntOrNull()
        }
      }
    }.getOrNull() ?: 140
    val target = if (configuredCap >= 260) supported.last() else configuredCap.toFloat()
    val preferred = supported.minByOrNull { kotlin.math.abs(it - target) } ?: return
    // obsidian:hook entrada-tactil - the display mode itself, not only a preferred rate: with just the
    // rate the system may keep an adaptive panel at 60 Hz while the screen is touched. The mode of the
    // same size with the requested rate is named by its id, which the system honours.
    val current = display.mode
    val forced = display.supportedModes
      .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
      .minByOrNull { kotlin.math.abs(it.refreshRate - preferred) }
    wantedRate = preferred
    window.attributes = window.attributes.apply {
      preferredRefreshRate = preferred
      forced?.let { preferredDisplayModeId = it.modeId }
    }
    Diagnostics.record(
      "display_refresh_rate_requested",
      "current=${display.refreshRate}Hz supported=${supported.joinToString()}Hz cap=$configuredCap requested=${preferred}Hz (la tasa real queda sujeta a políticas térmicas y de batería del SO)"
    )
  }

  // obsidian:hook entrada-fluida - a fixed source rate on the surface: the display keeps the rate
  // asked for instead of dropping to 60 Hz (the system lowers an adaptive panel when it judges the
  // content static). Android 11 and later; before that the window's preferred rate stands.
  private fun holdFrameRate(surface: Surface?) {
    val rate = wantedRate
    if (rate <= 0f || surface == null || !surface.isValid || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    runCatching {
      surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
    }
  }

  override fun surfaceCreated(holder: android.view.SurfaceHolder) {
    super.surfaceCreated(holder)
    holdFrameRate(holder.surface)
  }

  override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {
    super.surfaceChanged(holder, format, width, height)
    holdFrameRate(holder.surface)
  }

  private fun refreshGyroscopePreference() {
    // obsidian:hook entrada-tactil - the Controls page's switch lives in obsidian-extras.txt (`obsidianGyro`);
    // options.txt only keeps vanilla's own keys, so it never held it.
    gyroEnabled = runCatching {
      val extras = File(gameHome(), "obsidian-extras.txt")
      // obsidian:hook entrada-tactil
      extras.isFile && extras.readLines().any { it.trim() == "obsidianGyro:true" }
    }.getOrDefault(false)
  }

  private fun observeTouchSettings() {
    val gameHome = gameHome()
    if (!gameHome.isDirectory && !gameHome.mkdirs()) return
    touchSettingsObserver = object : FileObserver(
      gameHome.absolutePath,
      CLOSE_WRITE or MOVED_TO or CREATE or DELETE or MOVED_FROM
    ) {
      override fun onEvent(event: Int, path: String?) {
        if (path != null && path != "obsidian-extras.txt" && path != "obsidian-touch.json") return
        runOnUiThread {
          refreshGyroscopePreference()
          updateGyroscopeRegistration()
        }
      }
    }.also { it.startWatching() }
  }

  private fun updateGyroscopeRegistration() {
    if (!gyroEnabled || !activityResumed || !hasWindowFocus()) {
      unregisterGyro()
      return
    }
    registerGyroIfFocused()
  }

  private fun registerGyroIfFocused() {
    if (!gyroEnabled || !activityResumed || gyroListening || !hasWindowFocus()) return
    gyroSensor?.let {
      val callbackHandler = gyroHandler ?: HandlerThread(
        "ObsidianGyroscope",
        Process.THREAD_PRIORITY_DISPLAY
      ).apply {
        start()
        gyroThread = this
      }.let { thread -> Handler(thread.looper).also { gyroHandler = it } }
      gyroListening = synchronized(gyroStateLock) {
        lastGyroTimestampNs = 0L
        filteredGyroX = 0f
        filteredGyroY = 0f
        // The fastest the sensor reports (the system caps an app at 200 Hz without
        // HIGH_SAMPLING_RATE_SENSORS, declared in the manifest): the camera answers the wrist sooner.
        val samplingPeriodUs = SensorManager.SENSOR_DELAY_FASTEST
        runCatching {
          sensorManager?.registerListener(gyroListener, it, samplingPeriodUs, 0, callbackHandler) == true
        }.getOrDefault(false)
      }
      if (gyroListening) {
        val maxHz = if (it.minDelay > 0) 1_000_000f / it.minDelay else 0f
        val requestedUs = if (it.minDelay > 0) {
          it.minDelay.coerceIn(GYRO_MIN_PERIOD_US, GYRO_MAX_PERIOD_US)
        } else {
          GYRO_MAX_PERIOD_US
        }
        Diagnostics.record(
          "gyroscope_registered",
          "sensor=${it.name} minDelayUs=${it.minDelay} maxHz=${"%.1f".format(maxHz)} requestedUs=$requestedUs"
        )
      }
    }
  }

  private fun unregisterGyro() {
    val wasListening = synchronized(gyroStateLock) {
      val was = gyroListening
      gyroListening = false
      lastGyroTimestampNs = 0L
      filteredGyroX = 0f
      filteredGyroY = 0f
      was
    }
    if (wasListening) {
      sensorManager?.unregisterListener(gyroListener)
      Diagnostics.record("gyroscope_unregistered")
    }
    NativeBridge.clearGyroscope()
  }

  override fun onResume() {
    // obsidian:hook precarga - before the engine hears of the resume, so its window waits for this.
    if (prewarmed && !completePrewarm(force = false)) {
      super.onResume()
      activityResumed = true
      return
    }
    super.onResume()
    activityResumed = true
    resumeSetup()
  }

  /**
   * What a game that is on screen needs: the report's marks, the gyroscope, the thermal manager and the list of
   * physical devices (`watchInputDevices`: without it the engine believes no keyboard, mouse or pad is connected,
   * so the touch HUD stays, the mouse gets no pointer capture and a key does not change the controls). A game that
   * started hidden (`prewarmed`, the default) is already resumed when Play brings it to front: `onResume` does not
   * come again, so `completePrewarm` calls this too. Once per resume.
   */
  // obsidian:hook entrada-fisica
  private var resumeSetupDone = false

  private fun resumeSetup() {
    if (resumeSetupDone) return
    resumeSetupDone = true
    Diagnostics.gameRunning(true)
    Diagnostics.record("game_activity_resumed")
    PlayAttemptTracker.updatePhase(this, "game_active")
    refreshGyroscopePreference()
    updateGyroscopeRegistration()
    adpfThermalManager.start()
    watchInputDevices()
  }

  override fun onPause() {
    activityResumed = false
    resumeSetupDone = false
    hideInputShield()
    if (prewarmed) {
      super.onPause()
      return
    }
    adpfThermalManager.stop()
    unregisterGyro()
    getSystemService(android.hardware.input.InputManager::class.java)
      ?.unregisterInputDeviceListener(inputDeviceListener)
    Diagnostics.gameRunning(false)
    Diagnostics.record("game_activity_paused")
    PlayAttemptTracker.updatePhase(this, "game_paused")
    super.onPause()
  }

  private val inputDeviceListener = object : android.hardware.input.InputManager.InputDeviceListener {
    override fun onInputDeviceAdded(deviceId: Int) = reportInputDevices()
    override fun onInputDeviceRemoved(deviceId: Int) = reportInputDevices()
    override fun onInputDeviceChanged(deviceId: Int) = reportInputDevices()
  }

  private fun watchInputDevices() {
    getSystemService(android.hardware.input.InputManager::class.java)
      ?.registerInputDeviceListener(inputDeviceListener, Handler(Looper.getMainLooper()))
    reportInputDevices()
  }

  /**
   * Tells the game which physical devices are connected (`EntradaFisica.escanear`: only external, enabled,
   * non-virtual devices count; a keyboard must be alphabetic, a mouse must be a mouse). What counted goes to the
   * report when it changes, so a phone that still shows keys or pad badges with nothing connected says why.
   */
  // obsidian:hook menu-semantico
  private fun reportInputDevices() {
    val found = dev.obsidianreborn.controles.EntradaFisica.escanear()
    if (found.detalle != lastInputDevices) {
      lastInputDevices = found.detalle
      Diagnostics.record("input_devices", found.detalle.ifEmpty { "none" })
    }
    NativeBridge.reportInputDevices(found.teclado, found.raton, found.mando)
  }

  private var lastInputDevices: String? = null

  private val clipboardListener = android.content.ClipboardManager.OnPrimaryClipChangedListener {
    reportClipboardText()
  }

  /** Sends the system clipboard's text to the game (Rust reads it on paste). */
  private fun reportClipboardText() {
    val manager = getSystemService(android.content.ClipboardManager::class.java) ?: return
    val clip = manager.primaryClip
    val text = if (clip != null && clip.itemCount > 0) {
      clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
    } else {
      ""
    }
    NativeBridge.reportClipboardText(text)
  }

  // obsidian:hook precarga
  // obsidian:hook precarga - the launcher does not live while the game runs: when the game ends, it brings the launcher
  // back (cold) from here, while the game is still in front; the launcher's start loads the next hidden game.
  override fun finish() {
    // obsidian:hook entrada-fisica
    // obsidian:hook entrada-fisica - the keyboard of a text field the engine had open does not follow the player to the launcher.
    imeWanted = false
    if (!prewarmed) runCatching {
      (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
        ?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }
    if (!prewarmed) runCatching {
      startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }
    super.finish()
  }

  override fun onDestroy() {
    getSystemService(android.content.ClipboardManager::class.java)
      ?.removePrimaryClipChangedListener(clipboardListener)
    getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
    adpfThermalManager.stop()
    unregisterGyro()
    gyroThread?.quitSafely()
    gyroThread = null
    gyroHandler = null
    touchSettingsObserver?.stopWatching()
    touchSettingsObserver = null
    val endingSession = isFinishing
    GameInstanceStore.clearRunning(this, Process.myPid())
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      api33BackRegistration?.unregister()
    }
    api33BackRegistration = null
    super.onDestroy()
    Diagnostics.recordAndWait("game_activity_destroyed", "finishing=$endingSession")
    PlayAttemptTracker.updatePhase(this, "game_destroyed")
    Process.killProcess(Process.myPid())
  }

  // obsidian:hook estabilidad - the system's memory warnings reach the engine.
  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    runCatching { NativeBridge.reportTrimMemory(level) }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      // obsidian:hook entrada-fisica - Android drops pointer capture with the focus.
      if (pointerCaptureWanted) runCatching { window.decorView.requestPointerCapture() }
      refreshGyroscopePreference()
      hideSystemBars()
      updateGyroscopeRegistration()
      reportClipboardText()
      // obsidian:hook entrada-fisica - Android closes the keyboard with the window focus (the launcher's keyboard, a
      // call, the recents): a text field the engine still has open gets it back, or the player types into nothing.
      if (imeWanted && !prewarmed) requestObsidianTextInput()
    } else {
      unregisterGyro()
    }
  }

  private fun applyGameDisplayCutoutAlways() {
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

  private fun hideSystemBars() {
    WindowCompat.getInsetsController(window, window.decorView).apply {
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      hide(WindowInsetsCompat.Type.systemBars())
    }
  }

  @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
  @SuppressLint("GestureBackNavigation") // API 33+ has an explicit predictive-back bridge below.
  override fun onBackPressed() {
    handleGameBack()
  }

  private fun handleGameBack() {
    Diagnostics.record("game_back_callback", "api=${Build.VERSION.SDK_INT}")
    NativeBridge.requestGameBack()
  }

  /** API 33 framework bridge, isolated so older Android releases never load its types. */
  @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
  private class Api33BackRegistration(private val activity: ObsidianNativeActivity) {
    private val callback = android.window.OnBackInvokedCallback { activity.handleGameBack() }

    fun register() {
      activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
        callback
      )
    }

    fun unregister() {
      activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
    }
  }
}

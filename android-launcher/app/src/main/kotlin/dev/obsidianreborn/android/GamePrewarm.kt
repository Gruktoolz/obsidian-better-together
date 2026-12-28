package dev.obsidianreborn.android

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File

/**
 * Obsidian (module `precarga`): the game starts together with the launcher, hidden behind it, so
 * that Play finds it loaded. The native activity is started with [EXTRA] as a transparent window
 * that takes neither focus nor touches (`ObsidianNativeActivity.hideWindow`, theme
 * `Theme.Obsidian.Game`): the engine loads, builds its renderer and draws its menu behind the
 * launcher, which stays visible and usable. Play writes the go file and brings the game to front
 * (`onNewIntent`): the window becomes opaque and touchable and the engine reads the launch options
 * again (`NativeBridge.prewarmGo`). A game that is not hidden (no memory to spare, Android killed it)
 * starts normally and the launcher's logo screen shows while it loads. See obsidian/modulos/precarga.md.
 */
object GamePrewarm {
  const val EXTRA = "dev.obsidianreborn.android.PREWARM"
  const val PREFERENCE = "prewarm_game"
  private const val FAILS = "prewarm_fails"
  private const val FAIL_WAIT_MS = 8_000L
  private const val AUTO_OFF_AFTER = 2
  /** A start that never became ready: the process is gone and no ready file came. */
  private var pendingStart = false
  private const val GO = "prewarm-go"
  private const val MIN_RAM_BYTES = 3L shl 30
  private const val MIN_FREE_BYTES = 1536L shl 20
  private const val RETRY_MS = 30_000L
  private var lastStart = 0L
  private var starts = 0
  private const val MAX_STARTS = 3
  private var lastGo = 0L
  private var looks = 0
  private const val MAX_LOOKS = 8
  private const val LOOK_MS = 400L
  private const val PLAYING_MS = 120_000L

  fun goFile(home: File) = File(home, GO)

  /**
   * Whether the quick start is on when the player has not chosen (module `precarga`). A phone that cannot keep a game
   * loaded behind the launcher starts without it: under 4 GB (a game kept loaded costs ~700 MB, and 17 % of the 4 GB phones
   * of the testers died of low memory) and the Kirin 659/710 family (Huawei Y9 Prime 2019, P Smart Z, Honor 9X), where the
   * game did not start at all with it. Such a phone then starts the game when Play is pressed, and that start makes a
   * report: a phone whose game never starts makes none. A player who turns it on is respected (the preference is saved).
   */
  fun defaultOn(totalMem: Long, hardware: String): Boolean =
    totalMem >= (4L shl 30) && !Regex("kirin(65\\d|710\\w?)").containsMatchIn(hardware.lowercase())

  /** The quick-start switch: what the player chose, else [defaultOn] for this phone. */
  fun enabled(context: Context): Boolean {
    val preferences = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    if (preferences.contains(PREFERENCE)) return preferences.getBoolean(PREFERENCE, true)
    val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
    return defaultOn(memory.totalMem, Build.HARDWARE.orEmpty())
  }

  /**
   * A hidden game that died before it was ready counts; two in a row turn the quick start off for this phone (saved as the
   * player's choice, shown in the settings) and say so in the report, with how Android ended the process. A game that
   * became ready clears the count.
   */
  private fun settleLastStart(context: Context, alive: Boolean) {
    if (!pendingStart) return
    val home = dev.obsidianreborn.android.storage.ObsidianStorage.gameHome(context)
    val preferences = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    if (readyFile(home).exists()) {
      pendingStart = false
      preferences.edit().putInt(FAILS, 0).apply()
      return
    }
    if (alive || android.os.SystemClock.elapsedRealtime() - lastStart < FAIL_WAIT_MS) return
    pendingStart = false
    val exit = runCatching {
      context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(context.packageName, 0, 4)
        ?.firstOrNull { it.processName.endsWith(":game") }
        ?.let { "reason=${it.reason} status=${it.status} ${it.description.orEmpty()}" }
    }.getOrNull().orEmpty()
    val fails = preferences.getInt(FAILS, 0) + 1
    dev.obsidianreborn.android.diagnostics.Diagnostics.record("prewarm_failed", "count=$fails $exit".trim())
    if (fails >= AUTO_OFF_AFTER) {
      preferences.edit().putBoolean(PREFERENCE, false).putInt(FAILS, 0).apply()
      dev.obsidianreborn.android.diagnostics.Diagnostics.record("prewarm_auto_off", "after $fails hidden starts that never became ready; $exit".trim())
    } else {
      preferences.edit().putInt(FAILS, fails).apply()
    }
  }

  private const val READY = "prewarm-ready"
  private const val LOADING_MS = 60_000L
  private const val STARTING_MS = 20_000L
  private var firstLook = 0L

  /** The hidden game writes this when its menu is drawn (`obsidian_prewarm::mark_ready`). */
  fun readyFile(home: File) = File(home, READY)

  enum class State { OFF, LOADING, READY, IDLE }

  /**
   * What the switch «Iniciar más rápido» shows: [State.LOADING] while the hidden game loads (grey switch,
   * spinner), [State.READY] when it is up (green), [State.OFF] when the player turned it off, and [State.IDLE]
   * when there is nothing to wait for (it did not start or took over a minute): the switch never stays locked.
   */
  fun state(context: Context): State {
    if (!enabled(context)) return State.OFF
    val now = android.os.SystemClock.elapsedRealtime()
    if (firstLook == 0L) firstLook = now
    val manager = context.getSystemService(ActivityManager::class.java) ?: return State.IDLE
    val alive = manager.runningAppProcesses.orEmpty().any { it.processName.endsWith(":game") }
    val waited = now - (if (lastStart != 0L) lastStart else firstLook)
    if (alive) {
      if (readyFile(dev.obsidianreborn.android.storage.ObsidianStorage.gameHome(context)).exists()) return State.READY
      return if (waited < LOADING_MS) State.LOADING else State.IDLE
    }
    return if (waited < STARTING_MS) State.LOADING else State.IDLE
  }

  /**
   * A keyboard or a gamepad is connected. Key events go to the focused window, and a hidden game on top
   * of the launcher is the focused app but has no window that takes focus (it is not focusable): Android
   * finds no window for the keys, the launcher cannot be used with them and, 5 s later, the hidden game
   * is killed with «no responde». So a game is not kept hidden while one is connected.
   */
  fun keysConnected(): Boolean = dev.obsidianreborn.controles.EntradaFisica.escanear().let { it.mando || it.teclado }

  /** The launcher is in front: a game process now is the hidden one. Ends it (a keyboard or pad arrived). */
  fun dropHidden(context: Context) {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return
    manager.runningAppProcesses.orEmpty()
      .filter { it.processName.endsWith(":game") }
      .forEach { android.os.Process.killProcess(it.pid) }
  }

  private val handler = android.os.Handler(android.os.Looper.getMainLooper())
  private var restartAfterTyping: Runnable? = null
  /** A launcher text field is in use: no hidden game starts until the keyboard is closed (its window would take the focus). */
  @Volatile private var typing = false

  /**
   * A launcher text field gained (`true`) or lost (`false`) focus. A hidden game on top of the launcher takes
   * the app's window focus (its window is not focusable), so Android finds no window for the keyboard: the
   * on-screen keyboard never reaches the field and, 5 s later, «no responde». While typing the hidden game is
   * ended; a second after the last field lets go (and not in the middle of a Play) it starts again.
   * [canStart] says whether the launcher may start one now (`storageReady && resourcesInstalled && !gameLaunchPending`).
   */
  fun textFieldFocus(activity: Activity, focused: Boolean, canStart: () -> Boolean) {
    restartAfterTyping?.let(handler::removeCallbacks)
    restartAfterTyping = null
    if (playing()) return
    if (focused) {
      typing = true
      val manager = activity.getSystemService(ActivityManager::class.java)
      if (manager != null && manager.runningAppProcesses.orEmpty().any { it.processName.endsWith(":game") }) {
        dev.obsidianreborn.android.diagnostics.Diagnostics.record("prewarm_dropped_for_field")
        dropHidden(activity)
        // The field asked for the keyboard when no window had the focus: ask again once the launcher has it.
        activity.window.decorView.postDelayed({
          if (!activity.isFinishing && !activity.isDestroyed) {
            androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
              .show(androidx.core.view.WindowInsetsCompat.Type.ime())
          }
        }, 450)
      }
      // The keyboard closing (the back key leaves the field focused: no focus event) brings the hidden game back.
      restartWhenKeyboardClosed(activity, canStart, 2_500)
    } else {
      restartWhenKeyboardClosed(activity, canStart, 1_000)
    }
  }

  /** Looks every second; once the keyboard is closed the hidden game starts again (a field that lets go for an instant while the keyboard is up must not bring it back over it). */
  private fun restartWhenKeyboardClosed(activity: Activity, canStart: () -> Boolean, firstDelayMs: Long) {
    lateinit var again: Runnable
    var closedLooks = 0
    again = Runnable {
      restartAfterTyping = null
      if (activity.isFinishing || activity.isDestroyed) return@Runnable
      val keyboardUp = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
        ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
      // The keyboard's insets can read «closed» for a moment while it changes size (a key repeated, the suggestion
      // strip appearing: the report of the keyboard closing and the typed text lost when pressing space several
      // times). The hidden game takes the window focus when it starts, so it waits for three looks in a row.
      closedLooks = if (keyboardUp) 0 else closedLooks + 1
      if (keyboardUp || closedLooks < 3) {
        restartAfterTyping = again
        handler.postDelayed(again, 1_000)
        return@Runnable
      }
      typing = false
      starts = 0
      lastStart = 0L
      looks = 0
      // The report says when a hidden game started after a text field (a keyboard that closed by itself shows here).
      dev.obsidianreborn.android.diagnostics.Diagnostics.record("prewarm_after_typing", "closedLooks=$closedLooks")
      maybeStart(activity, canStart())
    }
    restartAfterTyping = again
    handler.postDelayed(again, firstDelayMs)
  }

  /** Starts the hidden game when the launcher is ready to play and no game process exists. */
  fun maybeStart(activity: Activity, ready: Boolean) {
    if (!ready || starts >= MAX_STARTS || typing) return
    // obsidian:hook precarga - judge the last hidden start before deciding about a new one.
    settleLastStart(activity, activity.getSystemService(ActivityManager::class.java)?.runningAppProcesses.orEmpty().any { it.processName.endsWith(":game") })
    if (!enabled(activity)) return
    if (keysConnected()) return
    // obsidian:hook usuarios - a rule of the remote compatibility list says this phone does not start the game hidden.
    if (dev.obsidianreborn.android.announcements.CompatRules.noPrewarm(activity)) return
    val now = android.os.SystemClock.elapsedRealtime()
    if (lastStart != 0L && now - lastStart < RETRY_MS) return
    val manager = activity.getSystemService(ActivityManager::class.java) ?: return
    if (manager.runningAppProcesses.orEmpty().any { it.processName.endsWith(":game") }) {
      // The game that has just ended is still leaving the process list: look again in a moment (3 s at most).
      if (looks++ < MAX_LOOKS) activity.window?.decorView?.postDelayed({
        if (!activity.isFinishing && !activity.isDestroyed) maybeStart(activity, ready)
      }, LOOK_MS)
      return
    }
    looks = 0
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    // A game kept loaded costs ~700 MB: not on a device that is short of memory.
    // ...nor when what is free is less than it needs: a game kept loaded in a full device is what the system kills, and the swapping that
    // comes first can stall the input queue (the «no responde» notice; see obsidian/modulos/sin-aviso-anr.md).
    if (memory.totalMem < MIN_RAM_BYTES || memory.lowMemory || memory.availMem < MIN_FREE_BYTES) return
    lastStart = now
    pendingStart = true
    starts++ // a game that keeps dying while hidden must not be restarted forever
    runCatching { readyFile(dev.obsidianreborn.android.storage.ObsidianStorage.gameHome(activity)).delete() }
    activity.startActivity(
      Intent(activity, ObsidianNativeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra(EXTRA, true)
    )
    activity.overridePendingTransition(0, 0)
  }

  /** Play: the launch arguments are written; the hidden game may continue. */
  fun signalGo(home: File) {
    pendingStart = false // the hidden game took the Play: it did not fail
    runCatching { goFile(home).writeText("1") }
    runCatching { readyFile(home).delete() }
    // A hidden game that served a Play did not fail: the next one starts when this one ends, without the
    // restart limits that only guard a game that keeps dying while hidden.
    starts = 0
    lastStart = 0L
    looks = 0
    lastGo = android.os.SystemClock.elapsedRealtime()
  }

  /** Play came a moment ago: the game is (or is about to be) the foreground. */
  fun playing(): Boolean = lastGo != 0L && android.os.SystemClock.elapsedRealtime() - lastGo < PLAYING_MS
}

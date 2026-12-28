package dev.obsidianreborn.android

/** Narrow JNI bridge to Obsidian's existing, validated resource installer and platform inputs. */
object NativeBridge {
  init {
    System.loadLibrary("obsidian_android")
  }

  @JvmStatic external fun importResourceZip(archivePath: String, gameHome: String): String?

  /** Validates resources laid out from Mojang's servers in `staging` and swaps them in. */
  @JvmStatic external fun installPreparedResources(staging: String, gameHome: String): String?

  @JvmStatic external fun verifyRegistryFile(indexJson: String, projectId: String, version: String, filePath: String): String

  @JvmStatic external fun obsidianModApiLevel(): Int

  /** Current compiled engine metadata and read-only compatibility preflight. */
  @JvmStatic external fun engineContract(requestJson: String): String

  @JvmStatic external fun checkJavaModJar(jarPath: String, outputDir: String): String

  @JvmStatic external fun reportSafeInsets(
    left: Int, top: Int, right: Int, bottom: Int, imeBottom: Int, imeVisible: Boolean
  )

  @JvmStatic external fun requestGameBack()

  @JvmStatic external fun reportGyroscope(yawDeltaRad: Float, pitchDeltaRad: Float)

  @JvmStatic external fun clearGyroscope()

  // obsidian:hook menu-semantico
  @JvmStatic external fun reportInputDevices(keyboard: Boolean, mouse: Boolean, gamepad: Boolean)
  /** Obsidian (precarga): Play has reached the hidden game; the engine reads the launch options again. */
  // obsidian:hook precarga
  @JvmStatic external fun prewarmGo()

  @JvmStatic external fun reportThermalStatus(status: Int)

  @JvmStatic external fun reportDisplayRefreshRate(rate: Float)

  /** Android's onTrimMemory level (module `estabilidad`): the allocator gives its free pages back. */
  @JvmStatic external fun reportTrimMemory(level: Int)

  /** The system clipboard's text, so the game can paste what was copied in other apps. */
  @JvmStatic external fun reportClipboardText(text: String)

  /** Text and editing operations from the Android soft keyboard's InputConnection. */
  @JvmStatic external fun reportImeText(text: String)
  @JvmStatic external fun reportImeDelete(before: Int, after: Int)
  @JvmStatic external fun reportImeAction(action: Int)

  /** Controlled debug-only test crash (SIGSEGV) for verifying ApplicationExitInfo tombstone capture on API 31+. */
  @JvmStatic external fun triggerDebugCrash()
}

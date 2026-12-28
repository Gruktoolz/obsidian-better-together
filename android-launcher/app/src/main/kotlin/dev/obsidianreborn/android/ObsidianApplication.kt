package dev.obsidianreborn.android

import android.app.Application
import dev.obsidianreborn.android.diagnostics.Diagnostics

class ObsidianApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    Diagnostics.install(this)
    // obsidian:hook usuarios
    Thread({ runCatching { InstallId.ensure(this) } }, "obsidian-install-id").start()
    // obsidian:hook usuarios - the remote compatibility list: the rules that fit this phone, for the game and the prewarm.
    runCatching { dev.obsidianreborn.android.announcements.CompatRules.resolve(this) }
    Thread({ runCatching { dev.obsidianreborn.android.announcements.CompatRules.refresh(this) } }, "obsidian-compat").start()
  }
  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    Diagnostics.trim(level)
  }
  override fun onLowMemory() {
    super.onLowMemory()
    Diagnostics.record("low_memory")
  }
}

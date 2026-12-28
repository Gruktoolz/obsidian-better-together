package dev.obsidianreborn.android

private val oneShotLaunchTargets = setOf(
  "--quickPlaySingleplayer",
  "--quickPlayMultiplayer",
  "--server",
)

/** Keeps tuning options while removing stale targets that skip the title screen on a cold launch. */
internal fun persistentLaunchArguments(previous: List<String>): List<String> {
  val kept = mutableListOf<String>()
  var skipValue = false
  for (argument in previous) {
    if (skipValue) {
      skipValue = false
      continue
    }
    val name = argument.substringBefore('=')
    if (name == "--session-file" || name == "--name" || name == "--skin" || name == "--skin-model" || name == "--lang" || name in oneShotLaunchTargets) {
      skipValue = '=' !in argument
      continue
    }
    kept += argument
  }
  return kept
}

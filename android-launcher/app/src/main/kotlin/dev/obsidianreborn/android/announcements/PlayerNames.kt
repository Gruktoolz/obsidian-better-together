package dev.obsidianreborn.android.announcements

import android.content.Context
import dev.obsidianreborn.android.OfflineProfileStore
import dev.obsidianreborn.android.auth.TokenVault

/**
 * Obsidian (module `usuarios`): the player's nicknames, to greet them («Hola, Nickname») and, with the reports
 * permission, to link them to the installation id at the receiver. Three things, no more: the nickname in use, the
 * Minecraft profile name of the linked Microsoft account (its public name; never its e-mail or tokens) and the
 * offline names the person made in the launcher.
 */
object PlayerNames {
  /** A name the launcher made up when the person never chose one («Player01234»): not a nickname to greet. */
  private val generated = Regex("Player\\d{5}")

  /** The Minecraft profile name of the linked Microsoft account, if the person linked one. */
  fun account(context: Context): String? = TokenVault.name(context)?.takeIf(String::isNotBlank)

  /** The offline names, selected one first. */
  fun offline(context: Context): List<String> =
    OfflineProfileStore.load(context).let { listOf(it.selected) + it.names.filterNot { n -> n.equals(it.selected, true) } }

  /** The nickname in use: the account's when the person plays with it, else the selected offline name. */
  fun active(context: Context): String {
    val useAccount = context.getSharedPreferences("launcher", Context.MODE_PRIVATE).getBoolean("use_microsoft_account", false)
    return (if (useAccount) account(context) else null) ?: offline(context).first()
  }

  /** What to say after «Hola,»: the nickname, or «jugador» when there is none worth saying. */
  fun greeting(context: Context): String = active(context).takeUnless { generated.matches(it) } ?: "jugador"
}

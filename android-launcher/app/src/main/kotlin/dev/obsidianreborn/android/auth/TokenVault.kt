package dev.obsidianreborn.android.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps only the Microsoft refresh token, encrypted with an Android Keystore key. */
object TokenVault {
  private const val ALIAS = "obsidian.microsoft.refresh"
  private const val PREFS = "launcher-account"
  private const val TOKEN = "refresh_token_encrypted"
  private const val NAME = "minecraft_name"
  private const val UUID = "minecraft_uuid"

  fun save(context: Context, session: MinecraftSession) {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key())
    val encrypted = cipher.iv + cipher.doFinal(session.refreshToken.toByteArray(Charsets.UTF_8))
    preferences(context).edit()
      .putString(TOKEN, Base64.encodeToString(encrypted, Base64.NO_WRAP))
      .putString(NAME, session.name)
      .putString(UUID, session.uuid)
      .apply()
  }

  fun refreshToken(context: Context): String? {
    val stored = preferences(context).getString(TOKEN, null) ?: return null
    return runCatching {
      val bytes = Base64.decode(stored, Base64.NO_WRAP)
      require(bytes.size > 12)
      val iv = bytes.copyOfRange(0, 12)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
      String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }.getOrNull()
  }

  fun name(context: Context): String? = preferences(context).getString(NAME, null)

  /** The account's UUID (module `skin-cuenta`: its skin is looked up by it when the launcher opens). */
  fun uuid(context: Context): String? = preferences(context).getString(UUID, null)

  fun signOut(context: Context) {
    preferences(context).edit().clear().apply()
  }

  private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  private fun key(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(KeyGenParameterSpec.Builder(
      ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setRandomizedEncryptionRequired(true)
      .build())
    return generator.generateKey()
  }
}

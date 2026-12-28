/*
 * From Zalith Launcher 2 (GPL-3.0-or-later), Copyright (C) 2025-2026 MovTery and contributors.
 * Modified for Obsidian: only what the native bridge calls (links, clipboard, JVM exit),
 * routed to Obsidian's Java game screen. See third_party/licenses/ for the full texts.
 */
package com.movtery.zalithlauncher.bridge

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context.CLIPBOARD_SERVICE
import android.content.Intent
import android.net.Uri
import androidx.annotation.Keep

@Keep
object ZLNativeInvoker {
    /** The Java game screen while it runs. */
    @JvmStatic
    @Volatile
    var activity: Activity? = null

    /** Called once the JVM is gone (exit code, killed by a signal). */
    @JvmStatic
    @Volatile
    var onExit: ((Int, Boolean) -> Unit)? = null

    @Keep
    @JvmStatic
    fun openLink(link: String) {
        val activity = activity ?: return
        activity.runOnUiThread {
            if (link.startsWith("file:")) return@runOnUiThread
            runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
            }
        }
    }

    @Keep
    @JvmStatic
    fun querySystemClipboard() {
        val activity = activity ?: run {
            ZLBridge.clipboardReceived(null, null)
            return
        }
        activity.runOnUiThread {
            val text = (activity.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip?.getItemAt(0)?.text
            if (text == null) {
                ZLBridge.clipboardReceived(null, null)
            } else {
                ZLBridge.clipboardReceived(text.toString(), "plain")
            }
        }
    }

    @Keep
    @JvmStatic
    fun putClipboardData(data: String, mimeType: String) {
        val activity = activity ?: return
        activity.runOnUiThread {
            val clip = when (mimeType) {
                "text/plain" -> ClipData.newPlainText("Obsidian", data)
                "text/html" -> ClipData.newHtmlText("Obsidian", data, data)
                else -> null
            } ?: return@runOnUiThread
            (activity.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(clip)
        }
    }

    @Keep
    @JvmStatic
    fun jvmExit(exitCode: Int, isSignal: Boolean) {
        onExit?.invoke(exitCode, isSignal)
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}

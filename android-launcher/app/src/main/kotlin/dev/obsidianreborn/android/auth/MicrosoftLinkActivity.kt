package dev.obsidianreborn.android.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * Microsoft's "link a device" page, full screen, with the sign-in code already filled in
 * (`?otc=`): the player only signs in and confirms. Its own window, so the page gets every
 * touch and the keyboard. The launcher keeps polling for the tokens and closes this when
 * they arrive (or when sign-in fails or is cancelled).
 */
class MicrosoftLinkActivity : Activity() {
  private var web: WebView? = null

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
    current = WeakReference(this)
    val density = resources.displayMetrics.density
    val header = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
      setBackgroundColor(Color.rgb(0x16, 0x12, 0x1E))
      val pad = (12 * density).toInt()
      setPadding(pad, pad / 3, pad / 3, pad / 3)
      addView(TextView(context).apply {
        text = "Microsoft · ${intent.getStringExtra(EXTRA_CODE).orEmpty()}"
        setTextColor(Color.WHITE)
        textSize = 14f
      }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
      addView(Button(context).apply { text = "✕"; setOnClickListener { finish() } })
    }
    web = WebView(this).apply {
      settings.javaScriptEnabled = true
      settings.domStorageEnabled = true
      CookieManager.getInstance().setAcceptCookie(true)
      webViewClient = WebViewClient()
      loadUrl(url)
    }
    setContentView(LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(Color.WHITE)
      addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
      addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    })
  }

  @Deprecated("Back goes back inside the page first.")
  override fun onBackPressed() {
    val page = web
    if (page != null && page.canGoBack()) page.goBack() else super.onBackPressed()
  }

  override fun onDestroy() {
    if (current?.get() === this) current = null
    web?.destroy()
    web = null
    super.onDestroy()
  }

  companion object {
    private const val EXTRA_URL = "url"
    private const val EXTRA_CODE = "code"
    private var current: WeakReference<MicrosoftLinkActivity>? = null

    fun open(context: Context, url: String, code: String) {
      context.startActivity(
        Intent(context, MicrosoftLinkActivity::class.java)
          .putExtra(EXTRA_URL, url).putExtra(EXTRA_CODE, code)
          .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
      )
    }

    fun close() {
      current?.get()?.finish()
      current = null
    }
  }
}

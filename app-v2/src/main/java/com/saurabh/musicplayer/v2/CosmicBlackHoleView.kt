package com.saurabh.musicplayer.v2

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale

/**
 * Offline cinematic black-hole renderer adapted from BlackHole-3D.
 * The WebGL shader is bundled locally; runtime network access is not required.
 */
class CosmicBlackHoleView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : WebView(context, attrs) {
    private var latestBass = 0f
    private var latestPlaying = false
    private var pageReady = false

    init {
        setBackgroundColor(Color.BLACK)
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.allowFileAccess = true
        settings.allowContentAccess = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        webChromeClient = WebChromeClient()
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pageReady = true
                pushAudioLevel()
            }
        }
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        loadUrl("file:///android_asset/blackhole/index.html")
    }

    fun setBassLevel(value: Float, isPlaying: Boolean) {
        latestBass = value.coerceIn(0f, 1f)
        latestPlaying = isPlaying
        pushAudioLevel()
    }

    private fun pushAudioLevel() {
        if (!pageReady) return
        val level = String.format(Locale.US, "%.3f", latestBass)
        evaluateJavascript("window.setAudioLevel && window.setAudioLevel($level, $latestPlaying)", null)
    }

    override fun onDetachedFromWindow() {
        pageReady = false
        super.onDetachedFromWindow()
    }
}

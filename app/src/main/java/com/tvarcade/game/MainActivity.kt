package com.example.tvarcade

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

class MainActivity : Activity() {

    private lateinit var webView: WebView

    // Полифил для старых WebView (ctx.roundRect появился только в Chrome 99+).
    // Вставляется в <head> до основного скрипта.
    private val polyfill = """
        <script>
        if (window.CanvasRenderingContext2D && !CanvasRenderingContext2D.prototype.roundRect) {
            CanvasRenderingContext2D.prototype.roundRect = function (x, y, w, h, r) {
                if (typeof r === 'undefined') r = 0;
                if (Array.isArray(r)) r = r[0] || 0;
                r = Math.max(0, Math.min(r, w / 2, h / 2));
                this.moveTo(x + r, y);
                this.arcTo(x + w, y, x + w, y + h, r);
                this.arcTo(x + w, y + h, x, y + h, r);
                this.arcTo(x, y + h, x, y, r);
                this.arcTo(x, y, x + w, y, r);
                this.closePath();
                return this;
            };
        }
        </script>
    """.trimIndent()

    // Мост JS -> Android: window.Android.exitApp()
    inner class AndroidBridge {
        @JavascriptInterface
        fun exitApp() {
            runOnUiThread { finishAndRemoveTask() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterImmersiveMode()

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#070A10"))
            isFocusable = true
            isFocusableInTouchMode = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true                 // localStorage для рекордов
                mediaPlaybackRequiresUserGesture = false // Web Audio без жеста
                cacheMode = WebSettings.LOAD_NO_CACHE
                allowFileAccess = false
                allowContentAccess = false
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
            }

            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    view.requestFocus()
                }
            }
            addJavascriptInterface(AndroidBridge(), "Android")
        }

        setContentView(webView)

        // Читаем HTML из assets и вставляем полифил в <head>
        val html = assets.open("index.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val patched = html.replaceFirst("<head>", "<head>\n$polyfill")

        // baseUrl с https нужен, чтобы localStorage работал и рекорды сохранялись
        webView.loadDataWithBaseURL(
            "https://tvarcade.local/",
            patched,
            "text/html",
            "UTF-8",
            null
        )
        webView.requestFocus()
    }

    // WebView сам не отдаёт кнопку «Назад» в JS — эмулируем нажатие Escape,
    // которое игра обрабатывает как «Назад» (пауза / выход / закрыть окно).
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                webView.evaluateJavascript(
                    """
                    (function(){
                        var o = {key:'Escape', code:'Escape', keyCode:27, which:27, bubbles:true, cancelable:true};
                        window.dispatchEvent(new KeyboardEvent('keydown', o));
                        window.dispatchEvent(new KeyboardEvent('keyup', o));
                    })();
                    """.trimIndent(),
                    null
                )
            }
            return true // системный «Назад» не закрывает приложение
        }
        return super.dispatchKeyEvent(event)
    }

    private fun enterImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enterImmersiveMode()
            webView.requestFocus()
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.resumeTimers()
    }

    override fun onPause() {
        webView.onPause()
        webView.pauseTimers()
        super.onPause()
    }

    override fun onDestroy() {
        webView.removeJavascriptInterface("Android")
        webView.destroy()
        super.onDestroy()
    }
}

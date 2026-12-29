package es.nova.nochevieja

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/** Muestra assets/index.html y le ofrece voz y cerebro locales a través de window.NovaNative. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private val born = SystemClock.elapsedRealtime()
    private lateinit var voice: Voice
    private lateinit var brain: Brain

    /** Envía un aviso a la página: novaEvent(tipo, id, datos). */
    private fun emit(type: String, id: Int, data: String = "null") = runOnUiThread {
        if (!isDestroyed) web.evaluateJavascript("window.novaEvent&&novaEvent('$type',$id,$data)", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        web = WebView(this)
        voice = Voice(applicationContext, ::emit)
        brain = Brain(applicationContext, ::emit)
        web.setBackgroundColor(0xff43091c.toInt())
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            textZoom = 100
        }
        // Si el sistema mata el dibujado por falta de memoria, se reabre; la partida está guardada
        web.webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                if (SystemClock.elapsedRealtime() - born > 15000) recreate() else finish()
                return true
            }
        }
        web.addJavascriptInterface(Bridge(), "NovaNative")
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
        brain.start()
    }

    inner class Bridge {
        @JavascriptInterface fun speak(id: Int, text: String, rate: Double, speaker: Int) = voice.speak(id, text, rate.toFloat(), speaker)
        @JavascriptInterface fun hush() = voice.hush()
        @JavascriptInterface fun ask(id: Int, body: String) = brain.ask(id, body)
        @JavascriptInterface fun model(): String = brain.status()
        @JavascriptInterface fun download() = brain.download()
        @JavascriptInterface fun cancel() = brain.cancel()
        @JavascriptInterface fun drop() = brain.drop()
        @JavascriptInterface fun pick() = runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            try { startActivityForResult(i, PICK) } catch (e: Exception) { emit("model", 0, JSONObject.quote("Este móvil no tiene explorador de archivos")) }
        }
    }

    @Deprecated("API clásica, válida desde Android 9")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (code == PICK && result == RESULT_OK) data?.data?.let { brain.import(it) }
    }

    @Deprecated("API clásica, válida desde Android 9")
    override fun onBackPressed() {
        web.evaluateJavascript("(()=>{const d=document.querySelector('dialog[open]');d&&d.close();return !!d})()") {
            if (it != "true") moveTaskToBack(true)
        }
    }

    override fun onStop() { voice.hush(); super.onStop() }
    override fun onStart() { super.onStart(); brain.start() }
    override fun onDestroy() { voice.close(); brain.stop(); web.destroy(); super.onDestroy() }

    private companion object { const val PICK = 7 }
}

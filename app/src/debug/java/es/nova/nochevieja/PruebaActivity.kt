package es.nova.nochevieja

import android.app.Activity
import android.os.Bundle
import android.util.Log

/** Solo en la variante debug: prueba voz y cerebro sin WebView. Resultado en logcat, etiqueta PRUEBA. */
class PruebaActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val log = { t: String, id: Int, d: String -> Log.i("PRUEBA", "$t $id $d"); Unit }
        val brain = Brain(applicationContext, log)
        Log.i("PRUEBA", brain.status())
        Voice(applicationContext, log).speak(1, "Buenas noches. Soy Nova. Son las 23:55.", 1f, 1)
    }
}

package es.nova.nochevieja

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors

/** Modelo de lenguaje dentro del móvil: lanza llama-server como proceso propio y solo escucha en 127.0.0.1. */
class Brain(private val ctx: Context, private val emit: (String, Int, String) -> Unit) {
    private val file = File(ctx.filesDir, "cerebro.gguf")
    private val part = File(ctx.filesDir, "cerebro.part")
    private val work = Executors.newSingleThreadExecutor()
    private val key = UUID.randomUUID().toString()
    private var proc: Process? = null
    private var port = 0
    @Volatile private var state = if (file.exists()) "loading" else "none"
    @Volatile private var pct = 0
    @Volatile private var note = ""
    @Volatile private var stopIt = false

    fun status(): String {
        val m = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(m)
        return JSONObject().put("state", state).put("pct", pct).put("note", note)
            .put("mb", SIZE / 1_000_000).put("ram", m.totalMem / 1_000_000_000.0).toString()
    }

    private fun set(s: String, n: String = "") { state = s; note = n; emit("model", 0, "null") }

    fun start() = work.execute { if (file.exists() && proc?.isAlive != true) launch() }

    private fun launch() {
        set("loading")
        try {
            port = ServerSocket(0).use { it.localPort }
            val dir = ctx.applicationInfo.nativeLibraryDir
            val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
            val p = ProcessBuilder("$dir/libllama_server.so", "-m", file.path, "--host", "127.0.0.1", "--port", "$port",
                "--api-key", key, "-c", "3072", "-np", "1", "-t", "$threads", "--no-webui", "--jinja")
                .directory(ctx.filesDir).redirectErrorStream(true)
                .apply { environment()["LD_LIBRARY_PATH"] = dir; environment()["HOME"] = ctx.cacheDir.path }.start()
            proc = p
            Thread { try { p.inputStream.bufferedReader().forEachLine { Log.i("NOVA-llama", it) } } catch (_: Exception) {} }.start()
            repeat(240) {
                if (!p.isAlive) return set("error", "El cerebro no ha arrancado (código ${p.exitValue()}). Quizá falte memoria.")
                try {
                    val c = URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection
                    c.connectTimeout = 1000; c.readTimeout = 1000
                    if (c.responseCode == 200) return set("ready")
                } catch (_: Exception) {}
                Thread.sleep(500)
            }
            p.destroy(); set("error", "El cerebro tarda demasiado en cargar.")
        } catch (e: Exception) { Log.e("NOVA", "cerebro", e); set("error", "El cerebro no ha arrancado: ${e.message}") }
    }

    /** body: petición de /v1/chat/completions. Responde con el texto o null. */
    fun ask(id: Int, body: String) {
        Thread {
            val out = try {
                val c = URL("http://127.0.0.1:$port/v1/chat/completions").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 2000; c.readTimeout = 60000
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Authorization", "Bearer $key")
                c.outputStream.use { it.write(body.toByteArray()) }
                val r = JSONObject(c.inputStream.bufferedReader().readText())
                JSONObject.quote(r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content"))
            } catch (e: Exception) {
                Log.e("NOVA", "pregunta", e)
                if (proc?.isAlive != true) start()
                "null"
            }
            emit("reply", id, out)
        }.start()
    }

    fun cancel() { stopIt = true }

    fun drop() = work.execute { stop(); file.delete(); part.delete(); set("none") }

    /** Descarga con reanudación y comprobación SHA-256. */
    fun download() = work.execute {
        if (file.exists()) return@execute
        stopIt = false; pct = 0; set("download")
        try {
            if (ctx.filesDir.usableSpace < SIZE - part.length() + 300_000_000) throw Exception("falta espacio libre")
            if (part.length() < SIZE) {
                val c = URL(MODEL).openConnection() as HttpURLConnection
                c.connectTimeout = 20000; c.readTimeout = 30000
                if (part.length() > 0) c.setRequestProperty("Range", "bytes=${part.length()}-")
                val resume = c.responseCode == 206
                if (!resume && c.responseCode != 200) throw Exception("el servidor responde ${c.responseCode}")
                c.inputStream.use { save(it, if (resume) part.length() else 0, SIZE) }
            }
            if (sha(part) != SHA) { part.delete(); throw Exception("el archivo llegó dañado") }
            finish()
        } catch (e: Exception) { fail(e) }
    }

    /** Instala un .gguf copiado a mano al móvil. */
    fun import(uri: Uri) = work.execute {
        stopIt = false; pct = 0; set("download")
        try {
            val size = ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
            ctx.contentResolver.openInputStream(uri)!!.use { save(it, 0, size) }
            val magic = ByteArray(4).also { b -> part.inputStream().use { it.read(b) } }
            if (String(magic) != "GGUF") { part.delete(); throw Exception("no es un modelo .gguf") }
            finish()
        } catch (e: Exception) { fail(e) }
    }

    private fun fail(e: Exception) = if (stopIt) set("none") else set("error", "Descarga interrumpida: ${e.message}. Vuelve a pulsar para continuar.")

    private fun finish() { stop(); file.delete(); if (!part.renameTo(file)) throw Exception("no se pudo guardar"); launch() }

    private fun save(from: InputStream, start: Long, total: Long) = RandomAccessFile(part, "rw").use { f ->
        f.setLength(start); f.seek(start)
        val b = ByteArray(1 shl 18); var done = start
        while (true) {
            if (stopIt) throw Exception("cancelada")
            val n = from.read(b); if (n < 0) break
            f.write(b, 0, n); done += n
            val q = if (total > 0) (done * 100 / total).toInt() else 0
            if (q != pct) { pct = q; emit("model", 0, "null") }
        }
        if (total > 0 && done < total) throw Exception("se cortó la conexión")
    }

    private fun sha(f: File): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 18)
        f.inputStream().use { while (true) { val n = it.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    fun stop() { proc?.destroy(); proc = null }

    private companion object {
        const val MODEL = "https://huggingface.co/google/gemma-4-E2B-it-qat-q4_0-gguf/resolve/main/gemma-4-E2B_q4_0-it.gguf"
        const val SHA = "fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634"
        const val SIZE = 3_349_516_256L
    }
}

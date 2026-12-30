package es.nova.nochevieja

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/** Voz neuronal sin conexión. Genera frase a frase y avisa a la página del volumen, para mover la boca. */
class Voice(private val ctx: Context, private val emit: (String, Int, String) -> Unit) {
    private class Piece(val at: Int, val len: Int, val pcm: FloatArray)

    private val synth = Executors.newSingleThreadExecutor()
    private var tts: OfflineTts? = null
    @Volatile private var turn = 0

    init { synth.execute { try { load() } catch (e: Throwable) { Log.e(TAG, "voz", e) } } }

    private fun load(): OfflineTts = tts ?: OfflineTts(
        ctx.assets,
        OfflineTtsConfig(model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(model = "voz/voz.onnx", tokens = "voz/tokens.txt", dataDir = espeak().path),
            numThreads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))),
    ).also { tts = it }

    /** espeak-ng necesita sus datos como archivos normales; se copian una vez. */
    private fun espeak(): File {
        val dir = File(ctx.filesDir, "espeak-ng-data")
        val ok = File(ctx.filesDir, "espeak-v1")
        if (!ok.exists()) { dir.deleteRecursively(); copy("voz/espeak-ng-data", dir); ok.createNewFile() }
        return dir
    }

    private fun copy(asset: String, to: File) {
        val kids = ctx.assets.list(asset).orEmpty()
        if (kids.isEmpty()) ctx.assets.open(asset).use { i -> to.outputStream().use { i.copyTo(it) } }
        else { to.mkdirs(); kids.forEach { copy("$asset/$it", File(to, it)) } }
    }

    fun hush() { turn++ }

    fun speak(id: Int, text: String, rate: Float, speaker: Int) {
        val me = ++turn
        val queue = LinkedBlockingQueue<Piece>(2)
        val end = Piece(0, 0, FloatArray(0))
        synth.execute {
            if (me != turn) return@execute
            try {
                val t = load()
                Thread({ play(id, me, t.sampleRate(), queue, end) }, "nova-audio").start()
                for (m in Regex("""[^.!?]+[.!?…]*\s*""").findAll(text)) {
                    if (me != turn) break
                    if (m.value.none { it.isLetterOrDigit() }) continue
                    val a = t.generate(m.value.trim(), speaker, rate)
                    val p = Piece(m.range.first, m.value.length, a.samples)
                    while (me == turn && !queue.offer(p, 200, TimeUnit.MILLISECONDS)) Unit
                }
            } catch (e: Throwable) {
                Log.e(TAG, "voz", e)
                emit("fail", id, "null")
            } finally {
                while (me == turn && !queue.offer(end, 200, TimeUnit.MILLISECONDS)) Unit
            }
        }
    }

    private fun play(id: Int, me: Int, hz: Int, queue: LinkedBlockingQueue<Piece>, end: Piece) {
        val min = AudioTrack.getMinBufferSize(hz, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(hz).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, hz / 5 * 4)).build()
        try {
            track.play()
            val gap = FloatArray(hz / 6)
            var written = 0
            while (me == turn) {
                val p = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (p === end) break
                emit("say", id, """{"i":${p.at},"n":${p.len},"ms":${p.pcm.size * 1000L / hz},"env":${envelope(p.pcm, hz)}}""")
                for (chunk in arrayOf(p.pcm, gap)) {
                    var o = 0
                    while (o < chunk.size && me == turn) {
                        val n = track.write(chunk, o, minOf(hz / 20, chunk.size - o), AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) throw IllegalStateException("AudioTrack $n")
                        o += n; written += n
                    }
                }
            }
            // El búfer puede quedarse a medias en audios cortos: se espera como mucho 1 s
            var wait = 0
            while (me == turn && track.playbackHeadPosition < written && wait++ < 50) Thread.sleep(20)
        } catch (e: Throwable) {
            Log.e(TAG, "audio", e)
        } finally {
            try { track.pause(); track.flush() } catch (_: Throwable) {}
            track.release()
            if (me == turn) emit("done", id, "null")
        }
    }

    /** Volumen cada 40 ms, de 0 a 9. */
    private fun envelope(x: FloatArray, hz: Int): String {
        val step = hz / 25
        val e = (0 until x.size / step).map { k ->
            var s = 0f
            for (i in k * step until (k + 1) * step) s += x[i] * x[i]
            sqrt(s / step)
        }
        val top = (e.maxOrNull() ?: 0f).coerceAtLeast(1e-4f)
        return e.joinToString(",", "[", "]") { (it / top * 9).toInt().toString() }
    }

    fun close() { turn++; synth.execute { tts?.release(); tts = null }; synth.shutdown() }

    private companion object { const val TAG = "NOVA" }
}

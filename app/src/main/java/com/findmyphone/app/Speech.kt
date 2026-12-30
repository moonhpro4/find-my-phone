package com.findmyphone.app

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.math.max

/** State shared between the background service and the screens. */
object Live {
    val listening = MutableStateFlow(false)
    val ringing = MutableStateFlow(false)
    val lastHeard = MutableStateFlow("")
    /** True while the setup screen or a sound preview is using audio, so the app doesn't trigger itself. */
    val paused = MutableStateFlow(false)
}

/** On-device speech recognition. Models are loaded once, only for the languages in use. */
object Speech {
    private val models = HashMap<String, OfflineRecognizer>()

    @Synchronized fun load(ctx: Context, lang: String): OfflineRecognizer = models.getOrPut(lang) {
        OfflineRecognizer(ctx.applicationContext.assets, OfflineRecognizerConfig(modelConfig = OfflineModelConfig(
            moonshine = OfflineMoonshineModelConfig(encoder = "$lang/encoder_model.ort", mergedDecoder = "$lang/decoder_model_merged.ort"),
            tokens = "$lang/tokens.txt", numThreads = 2)))
    }

    @Synchronized fun transcribe(ctx: Context, lang: String, audio: FloatArray): String {
        val r = load(ctx, lang); val s = r.createStream()
        try { s.acceptWaveform(audio, RATE); r.decode(s); return r.getResult(s).text.trim() } finally { s.release() }
    }

    private var deep: Embedder? = null
    private var deepFailed = false
    /** Null if the model can't run on this phone; matching then uses the simple voiceprint only. */
    @Synchronized fun embedder(ctx: Context): Embedder? {
        if (deep == null && !deepFailed) try {
            fun asset(n: String) = ctx.applicationContext.assets.open(n).use { it.readBytes() }
            deep = Embedder(asset("melspectrogram.onnx"), asset("embedding.onnx"))
        } catch (e: Throwable) { deepFailed = true; android.util.Log.w("FindMyPhone", "Embedding model unavailable", e) }
        return deep
    }

    fun vad(ctx: Context) = Vad(ctx.applicationContext.assets, VadModelConfig(
        sileroVadModelConfig = SileroVadModelConfig(model = "silero_vad.onnx", threshold = .4f, minSilenceDuration = .35f,
            minSpeechDuration = .15f, windowSize = 512, maxSpeechDuration = 6f), sampleRate = RATE, numThreads = 1))
}

class Mic {
    private val buf = ShortArray(1600)
    @SuppressLint("MissingPermission")
    private val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE * 4))
    init {
        try { check(rec.state == AudioRecord.STATE_INITIALIZED); rec.startRecording(); check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) }
        catch (e: Exception) { rec.release(); throw e }
    }
    /** Next 0.1 s of sound. Throws if the microphone was taken away. */
    fun read(): FloatArray { val n = rec.read(buf, 0, buf.size); check(n > 0) { "mic $n" }; return FloatArray(n) { buf[it] / 32768f } }
    fun close() { runCatching { rec.stop() }; rec.release() }
}

/** A piece of speech. The first [lead] samples are only context for the embedding. */
class Heard(val audio: FloatArray, private val lead: Int) {
    val speech: FloatArray get() = Gain.level(audio.copyOfRange(minOf(lead, audio.size), audio.size))
    fun print(deep: Embedder?) = Print(Voice.features(speech), deep?.let { d -> runCatching { d.embed(audio) }.getOrNull() } ?: emptyArray())
}

/** Splits live audio into spoken segments, each with a little silence around it like the enrolled voiceprints. */
class Segmenter(ctx: Context) {
    private val gain = Gain()
    private val vad = Speech.vad(ctx)
    private val ring = FloatArray(RATE * 12)
    private var total = 0L
    private var lastEnd = -1L
    val speaking get() = vad.isSpeechDetected()

    fun feed(raw: FloatArray): List<Heard> {
        val x = gain.process(raw)
        for (v in x) ring[(total++ % ring.size).toInt()] = v
        vad.acceptWaveform(x)
        val out = ArrayList<Heard>()
        while (!vad.empty()) {
            val s = vad.front(); vad.pop()
            val start = s.start.toLong(); val end = start + s.samples.size
            // Long speech is cut into pieces; overlap them so a word on the cut isn't lost.
            val lead = if (lastEnd >= 0 && start - lastEnd < RATE / 4) RATE * 3 / 2 else RATE / 2
            val s2 = max(start - lead, total - ring.size); val e2 = end + RATE / 4
            // The recogniser returns nothing for more than about 9 seconds, so use overlapping pieces.
            var a = s2
            while (true) { val b = minOf(a + RATE * 7, e2); out += Heard(slice(a, b), if (a == s2) RATE / 4 else 0); if (b >= e2) break; a += RATE * 5 }
            lastEnd = end
        }
        return out
    }
    private fun slice(a: Long, b: Long): FloatArray {
        val from = max(max(0L, total - ring.size), a); val to = minOf(total, b)
        return FloatArray(max(0L, to - from).toInt()) { ring[((from + it) % ring.size).toInt()] }
    }
    fun close() = vad.release()
}

class Take(val text: String, val heard: String, val audio: FloatArray)

object Recorder {
    /** Records one phrase and stops by itself when you stop talking. Returns null if nothing was said. Blocking. */
    fun record(ctx: Context, lang: String, patient: Boolean, stop: () -> Boolean, level: (Float) -> Unit): Take? {
        Speech.load(ctx, lang)
        val seg = Segmenter(ctx)
        val mic = try { Mic() } catch (e: Exception) { seg.close(); throw e }
        val gain = Gain(); val wait = if (patient) 150 else 60 // tenths of a second, longer when walking away
        val all = ArrayList<FloatArray>()
        var first = -1; var quiet = 0
        try {
            for (i in 0 until wait + 60) {
                val x = mic.read(); all += gain.process(x); seg.feed(x)
                level(x.maxOf { abs(it) })
                if (seg.speaking) { if (first < 0) first = max(0, i - 5); quiet = 0 } else if (first >= 0) quiet++
                if (quiet >= 8 || stop() || (first < 0 && i >= wait) || (first >= 0 && i - first >= 70)) break
            }
        } finally { mic.close(); seg.close(); level(0f) }
        if (first < 0) return null
        val end = (all.size - max(0, quiet - 4)).coerceAtLeast(first + 1)
        val audio = Gain.level(all.subList(first, end).flatMap { it.asList() }.toFloatArray())
        val text = Speech.transcribe(ctx, lang, audio)
        if (Words.normalize(text).isEmpty() || Voice.features(audio, trim = true).size < 15) return null
        return Take(text.trim(' ', '.', ',', '!', '?', '؟', '،', '。'), Words.normalize(text), audio)
    }
}

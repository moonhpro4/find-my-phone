package com.findmyphone.app

import kotlin.math.*

const val RATE = 16000

/** Turns a recording into a speaker-specific "voiceprint" and finds that voiceprint inside other audio. */
object Voice {
    const val DIM = 13
    private const val WIN = 400
    private const val HOP = 160
    private const val FFT = 512
    private const val MELS = 26
    private val hamming = DoubleArray(WIN) { 0.54 - 0.46 * cos(2 * PI * it / (WIN - 1)) }
    private val mel: Array<DoubleArray> = run {
        fun m(f: Double) = 2595 * log10(1 + f / 700)
        val lo = m(100.0); val hi = m(7000.0)
        val p = DoubleArray(MELS + 2) { 700 * (10.0.pow((lo + (hi - lo) * it / (MELS + 1)) / 2595) - 1) }
        Array(MELS) { i -> DoubleArray(FFT / 2 + 1) { b ->
            val f = b * RATE / FFT.toDouble()
            max(0.0, min((f - p[i]) / (p[i + 1] - p[i]), (p[i + 2] - f) / (p[i + 2] - p[i + 1])))
        } }
    }
    private val dct = Array(DIM) { k -> DoubleArray(MELS) { cos(PI * (k + 1) * (it + 0.5) / MELS) } }

    /** Normalised cepstral frames; with [trim] the leading and trailing silence is dropped. */
    fun features(x: FloatArray, trim: Boolean = false): Array<FloatArray> {
        val n = (x.size - WIN) / HOP + 1
        if (x.size < WIN || n < 5) return emptyArray()
        val loud = DoubleArray(n)
        val ceps = Array(n) { DoubleArray(DIM) }
        val re = DoubleArray(FFT); val im = DoubleArray(FFT); val e = DoubleArray(MELS)
        for (t in 0 until n) {
            re.fill(0.0); im.fill(0.0)
            for (i in 0 until WIN) {
                val p = t * HOP + i
                re[i] = (if (p == 0) x[0].toDouble() else x[p] - 0.97 * x[p - 1]) * hamming[i]
            }
            fft(re, im)
            for (m in 0 until MELS) {
                var s = 0.0
                for (b in 0..FFT / 2) s += mel[m][b] * (re[b] * re[b] + im[b] * im[b])
                e[m] = ln(s + 1e-6)
            }
            loud[t] = e.average()
            for (k in 0 until DIM) { var s = 0.0; for (m in 0 until MELS) s += e[m] * dct[k][m]; ceps[t][k] = s }
        }
        val sorted = loud.sortedArray()
        fun pct(q: Double): Double { val r = q * (n - 1); val i = r.toInt(); return sorted[i] + (sorted[min(i + 1, n - 1)] - sorted[i]) * (r - i) }
        val gate = pct(.05) + .35 * (pct(.95) - pct(.05))
        val speech = (0 until n).filter { loud[it] > gate }
        if (speech.isEmpty()) return emptyArray()
        val mean = DoubleArray(DIM) { k -> speech.sumOf { ceps[it][k] } / speech.size }
        val sd = DoubleArray(DIM) { k -> sqrt(speech.sumOf { (ceps[it][k] - mean[k]).pow(2) } / speech.size) + 1e-3 }
        val range = if (trim) speech.first()..speech.last() else 0 until n
        return range.map { t -> FloatArray(DIM) { k -> ((ceps[t][k] - mean[k]) / sd[k]).toFloat() } }.toTypedArray()
    }

    /** Best match of [q] anywhere inside [x]; lower is closer (same speaker, same word: about 0.6 to 0.9). */
    fun distance(q: Array<FloatArray>, x: Array<FloatArray>): Float {
        if (q.isEmpty() || x.size < q.size / 2) return 99f
        val m = x.size
        var prev = FloatArray(m + 1); var cur = FloatArray(m + 1)
        for (f in q) {
            cur[0] = 1e9f
            for (j in 0 until m) {
                var s = 0f; val g = x[j]
                for (k in 0 until DIM) { val d = f[k] - g[k]; s += d * d }
                val d = sqrt(s / DIM)
                cur[j + 1] = min(prev[j] + d, min(prev[j + 1], cur[j]) + d + .15f)
            }
            val t = prev; prev = cur; cur = t
        }
        var best = 1e9f
        for (j in 1..m) best = min(best, prev[j])
        return best / q.size
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
        }
        var len = 2
        while (len <= n) {
            val a = -2 * PI / len
            for (k in 0 until len / 2) {
                val wr = cos(a * k); val wi = sin(a * k)
                var i = k
                while (i < n) {
                    val h = i + len / 2
                    val xr = re[h] * wr - im[h] * wi; val xi = re[h] * wi + im[h] * wr
                    re[h] = re[i] - xr; im[h] = im[i] - xi; re[i] += xr; im[i] += xi
                    i += len
                }
            }
            len = len shl 1
        }
    }
}

object Words {
    private val marks = Regex("[\\u064B-\\u0652\\u0670\\u0640]")
    private val alef = Regex("[أإآٱ]")
    private val junk = Regex("[^\\p{L}\\p{N}\\s]")
    private val space = Regex("\\s+")

    /** Lower-cases and removes spelling differences that sound the same, in both Arabic and English. */
    fun normalize(s: String): String = s.lowercase().replace(marks, "").replace(alef, "ا")
        .replace('ى', 'ي').replace('ة', 'ه').replace(junk, " ").trim().replace(space, " ")

    fun edits(a: String, b: String): Int {
        var p = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val c = IntArray(b.length + 1); c[0] = i + 1
            for (j in b.indices) c[j + 1] = min(min(c[j], p[j + 1]) + 1, p[j] + if (a[i] == b[j]) 0 else 1)
            p = c
        }
        return p[b.length]
    }

    /** 1 = the phrase was said, 0 = nothing like it. Ignores where the recogniser put the spaces. */
    fun similarity(phrase: String, heard: String): Float {
        val key = phrase.replace(" ", ""); if (key.isEmpty()) return 0f
        val h = heard.split(" ").filter { it.isNotEmpty() }
        val span = phrase.split(" ").size + 1
        var best = 0f
        for (i in h.indices) {
            var a = ""
            for (j in i..min(h.size - 1, i + span)) { a += h[j]; best = max(best, 1f - edits(key, a).toFloat() / max(key.length, a.length)) }
        }
        return best
    }
}

enum class Sensitivity(val limit: Float) { LOW(.90f), NORMAL(.95f), HIGH(.975f) }

class WakeWord(val id: String, val text: String, val lang: String, val heardAs: List<String>, val prints: List<Array<FloatArray>>)

enum class Match { NO, ALMOST, YES }

object Matcher {
    fun matches(w: WakeWord, heard: String, sound: Array<FloatArray>, s: Sensitivity) = match(w, heard, sound, s) == Match.YES

    fun match(w: WakeWord, heard: String, sound: Array<FloatArray>, s: Sensitivity): Match {
        val key = Words.normalize(w.text)
        val text = Words.similarity(key, heard)
        // Very short words are too easy to hear by accident, so they must be exact.
        if (text >= if (key.replace(" ", "").length < 5) 1f else .75f) return Match.YES
        val d = w.prints.minOfOrNull { Voice.distance(it, sound) } ?: return Match.NO
        if (d < s.limit) return Match.YES
        val alias = w.heardAs.filter { it.replace(" ", "").length >= 5 }.maxOfOrNull { Words.similarity(it, heard) } ?: 0f
        if ((max(text, alias) >= .6f && d < s.limit + .05f) || (alias >= .8f && d < 1.05f)) return Match.YES
        return if (d < s.limit + NEAR) Match.ALMOST else Match.NO
    }
    private const val NEAR = .035f
}

/** Someone calling from far away repeats themselves: two near matches of one word close together count as a match. */
class Repeats(private val windowMs: Long = 12_000) {
    private val last = HashMap<String, Long>()
    fun rings(id: String, m: Match, now: Long): Boolean {
        if (m == Match.NO) return false
        val twice = last[id]?.let { now - it <= windowMs } == true
        last[id] = now
        return m == Match.YES || twice
    }
}

package com.findmyphone.app

import java.util.Random
import kotlin.math.*

/**
 * Makes distant voices usable. A voice from another room reaches the mic at a few thousandths of full scale,
 * so quiet rooms are amplified up to 100 times, while loud sounds are kept from distorting.
 */
class Gain {
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
    private val recent = ArrayDeque<Float>()
    private var gain = 1f

    fun process(x: FloatArray): FloatArray {
        // Remove rumble below 120 Hz (traffic, air conditioning, handling).
        val y = FloatArray(x.size)
        for (i in x.indices) {
            val v = x[i].toDouble()
            val o = B0 * (v - 2 * x1 + x2) - A1 * y1 - A2 * y2
            x2 = x1; x1 = v; y2 = y1; y1 = o; y[i] = o.toFloat()
        }
        recent.addLast(rms(y)); if (recent.size > 50) recent.removeFirst()
        val s = recent.sorted(); val r = .2f * (s.size - 1); val k = r.toInt()
        val noise = max(s[k] + (s[min(k + 1, s.size - 1)] - s[k]) * (r - k), 1e-5f)
        var want = (0.0031623f / noise).coerceIn(1f, 100f)
        want = max(min(want, .7f / ((y.maxOfOrNull { abs(it) } ?: 0f) + 1e-9f)), .2f)
        val from = min(gain, want); val to = if (want < gain) want else gain + (want - gain) * .5f
        for (i in y.indices) y[i] *= from + (to - from) * i / max(1, y.size - 1)
        gain = to
        return y
    }

    companion object {
        // Second-order Butterworth high-pass, 120 Hz at 16 kHz.
        private const val B0 = 0.96722728; private const val A1 = -1.93338023; private const val A2 = 0.9355289
        fun rms(x: FloatArray): Float { var s = 0.0; for (v in x) s += v * v; return sqrt(s / max(1, x.size)).toFloat() }
        fun level(x: FloatArray): FloatArray { val p = (x.maxOfOrNull { abs(it) } ?: 0f) + 1e-6f; return FloatArray(x.size) { x[it] / p * .5f } }
    }
}

/** How one recording sounds: the simple voiceprint and, when the model is available, the embedding. */
class Print(val voice: Array<FloatArray>, val deep: Array<FloatArray>)

object Enroll {
    /** Prints of a recording, plus how it would sound across a room, through a wall, and very far away. */
    fun prints(x: FloatArray, deep: Embedder?): List<Print> {
        // The embedding looks back 0.76 s, so give it a quiet moment before the word.
        val rnd = Random(3); val lead = RATE / 2
        val padded = FloatArray(x.size + lead + RATE / 8) { i -> (if (i - lead in x.indices) x[i - lead] else 0f) + 1e-4f * rnd.nextGaussian().toFloat() }
        fun make(voice: FloatArray, full: FloatArray) = Print(Voice.features(voice, true), deep?.embed(full) ?: emptyArray())
        val far = listOf(false to 18f, true to 15f, true to 8f).map { (wall, snr) -> distant(padded, wall, snr) }
        return (listOf(make(x, padded)) + far.map { make(it, it) }).filter { it.voice.size >= 15 }
    }

    fun convolve(x: FloatArray, h: DoubleArray): DoubleArray {
        val size = x.size + h.size - 1; var n = 1; while (n < size) n *= 2
        val ar = DoubleArray(n) { if (it < x.size) x[it].toDouble() else 0.0 }; val ai = DoubleArray(n)
        val br = h.copyOf(n); val bi = DoubleArray(n)
        Voice.fft(ar, ai); Voice.fft(br, bi)
        // Multiply, then invert by transforming the conjugate.
        for (i in 0 until n) { val r = ar[i] * br[i] - ai[i] * bi[i]; ai[i] = -(ar[i] * bi[i] + ai[i] * br[i]); ar[i] = r }
        Voice.fft(ar, ai)
        return DoubleArray(size) { ar[it] / n }
    }

    fun distant(x: FloatArray, wall: Boolean, snr: Float): FloatArray {
        val rnd = Random(7); val n = RATE / 2
        // Synthetic room echo: decaying noise after a weak direct sound.
        val echo = DoubleArray(n) { rnd.nextGaussian() * exp(-6.9 * it / n) }
        val e = sqrt(echo.sumOf { it * it })
        for (i in 0 until n) echo[i] *= sqrt(1 - .35 * .35) / e
        echo[0] += .35
        val y = convolve(x, echo)
        if (wall) { var px = 0.0; var py = 0.0; for (i in y.indices) { val o = 0.23274443 * (y[i] + px) - (-0.53451114) * py; px = y[i]; py = o; y[i] = o } }
        val r = sqrt(y.sumOf { it * it } / y.size) + 1e-9
        val hiss = DoubleArray(y.size); var px = 0.0; var py = 0.0
        for (i in hiss.indices) { val w = rnd.nextGaussian(); py = 0.07295966 * (w + px) - (-0.85408069) * py; px = w; hiss[i] = py + .1 * rnd.nextGaussian() }
        val h = sqrt(hiss.sumOf { it * it } / hiss.size); val k = 10.0.pow(-snr / 20.0)
        return FloatArray(y.size) { (.05 * (y[it] / r + k * hiss[it] / h)).toFloat() }
    }
}

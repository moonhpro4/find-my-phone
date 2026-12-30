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

object Enroll {
    /** The voiceprint of a recording, plus how it would sound across a room, through a wall, and very far away. */
    fun prints(x: FloatArray): List<Array<FloatArray>> = listOf(
        Voice.features(x, true),
        Voice.features(distant(x, wall = false, snr = 18f), true),
        Voice.features(distant(x, wall = true, snr = 15f), true),
        Voice.features(distant(x, wall = true, snr = 8f), true)).filter { it.size >= 15 }

    fun distant(x: FloatArray, wall: Boolean, snr: Float): FloatArray {
        val rnd = Random(7); val n = RATE / 2
        // Synthetic room echo: decaying noise after a weak direct sound.
        val echo = DoubleArray(n) { rnd.nextGaussian() * exp(-6.9 * it / n) }
        val e = sqrt(echo.sumOf { it * it })
        for (i in 0 until n) echo[i] *= sqrt(1 - .35 * .35) / e
        echo[0] += .35
        val y = DoubleArray(x.size + n - 1)
        for (i in x.indices) { val v = x[i]; if (v != 0f) for (j in 0 until n) y[i + j] += v * echo[j] }
        if (wall) { var px = 0.0; var py = 0.0; for (i in y.indices) { val o = 0.23274443 * (y[i] + px) - (-0.53451114) * py; px = y[i]; py = o; y[i] = o } }
        val r = sqrt(y.sumOf { it * it } / y.size) + 1e-9
        val hiss = DoubleArray(y.size); var px = 0.0; var py = 0.0
        for (i in hiss.indices) { val w = rnd.nextGaussian(); py = 0.07295966 * (w + px) - (-0.85408069) * py; px = w; hiss[i] = py + .1 * rnd.nextGaussian() }
        val h = sqrt(hiss.sumOf { it * it } / hiss.size); val k = 10.0.pow(-snr / 20.0)
        return FloatArray(y.size) { (.05 * (y[it] / r + k * hiss[it] / h)).toFloat() }
    }
}

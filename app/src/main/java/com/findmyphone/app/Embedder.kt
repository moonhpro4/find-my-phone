package com.findmyphone.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.min
import kotlin.math.sqrt

/** Google's speech embedding model: describes how speech sounds in a way that survives echo, noise and distance. */
class Embedder(melModel: ByteArray, embeddingModel: ByteArray) {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
    private val mel = env.createSession(melModel, options)
    private val net = env.createSession(embeddingModel, options)

    /** One unit-length vector for every 40 ms, each looking at 0.76 s of sound. */
    @Synchronized fun embed(x: FloatArray): Array<FloatArray> {
        if (x.size < 1600) return emptyArray()
        val y = Gain.level(x); for (i in y.indices) y[i] *= 32767f
        val m = run(mel, y, longArrayOf(1, y.size.toLong()))
        for (i in m.indices) m[i] = m[i] / 10f + 2f
        val frames = m.size / BINS
        val n = if (frames <= WINDOW) 1 else (frames - WINDOW) / STEP + 1
        val out = ArrayList<FloatArray>(n)
        for (from in 0 until n step 32) {
            val k = min(32, n - from); val input = FloatArray(k * WINDOW * BINS)
            for (w in 0 until k) for (f in 0 until WINDOW)
                System.arraycopy(m, min((from + w) * STEP + f, frames - 1) * BINS, input, (w * WINDOW + f) * BINS, BINS)
            val e = run(net, input, longArrayOf(k.toLong(), WINDOW.toLong(), BINS.toLong(), 1))
            for (w in 0 until k) {
                val v = e.copyOfRange(w * DIM, (w + 1) * DIM)
                val len = sqrt(v.fold(0f) { a, b -> a + b * b }) + 1e-9f
                for (i in v.indices) v[i] /= len
                out += v
            }
        }
        return out.toTypedArray()
    }

    private fun run(s: OrtSession, data: FloatArray, shape: LongArray): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { t -> s.run(mapOf(s.inputNames.first() to t)).use { r ->
            val b = (r[0] as OnnxTensor).floatBuffer; FloatArray(b.remaining()).also { b.get(it) }
        } }

    companion object {
        const val DIM = 96
        private const val BINS = 32; private const val WINDOW = 76; private const val STEP = 4

        /** Best match of [q] anywhere inside [x]; lower is closer (0 = identical). */
        fun distance(q: Array<FloatArray>, x: Array<FloatArray>): Float {
            if (q.isEmpty() || x.isEmpty()) return 9f
            val m = x.size; var prev = FloatArray(m + 1); var cur = FloatArray(m + 1)
            for (a in q) {
                cur[0] = 1e9f
                for (j in 0 until m) {
                    var dot = 0f; val b = x[j]
                    for (k in 0 until DIM) dot += a[k] * b[k]
                    val d = 1f - dot
                    cur[j + 1] = min(prev[j] + d, min(prev[j + 1], cur[j]) + d + .02f)
                }
                val t = prev; prev = cur; cur = t
            }
            var best = 1e9f
            for (j in 1..m) best = min(best, prev[j])
            return best / q.size
        }
    }
}

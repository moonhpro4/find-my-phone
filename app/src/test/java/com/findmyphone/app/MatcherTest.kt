package com.findmyphone.app

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MatcherTest {
    @Test fun arabicSpellingsAreTreatedAlike() {
        assertEquals(Words.normalize("اين هاتفي"), Words.normalize("أَيْنَ هاتفي؟"))
        assertEquals("find my phone", Words.normalize("Find my phone!"))
    }
    @Test fun findsPhraseInsideSentence() {
        assertTrue(Words.similarity("find my phone", "please find my phone now") >= .99f)
        assertTrue(Words.similarity("وين تلفوني", "وينه تلفوني") >= .75f)
        assertTrue(Words.similarity("find my phone", "the weather is nice today") < .5f)
    }
    private val nothing = Print(emptyArray(), emptyArray())
    @Test fun shortWordsMustBeExact() {
        val w = WakeWord("1", "hey", "en", emptyList(), emptyList())
        assertFalse(Matcher.matches(w, "they", nothing, Sensitivity.HIGH))
        assertTrue(Matcher.matches(w, "hey", nothing, Sensitivity.NORMAL))
    }
    @Test fun silenceNeverRings() {
        val w = WakeWord("1", "banana", "en", listOf("banana"), Enroll.prints(FloatArray(16000), deep))
        for (d in listOf(deep, null)) assertFalse(Matcher.matches(w, "", Heard(FloatArray(24000), 4000).print(d), Sensitivity.NORMAL))
    }

    @Test fun fastEchoEqualsSlowEcho() {
        val x = FloatArray(300) { kotlin.math.sin(it * .7f) }; val h = DoubleArray(77) { kotlin.math.cos(it * .3) }
        val y = Enroll.convolve(x, h)
        for (k in y.indices) assertEquals(h.indices.sumOf { j -> if (k - j in x.indices) x[k - j] * h[j] else 0.0 }, y[k], 1e-6)
    }
    @Test fun quietSoundIsBoostedAndLoudSoundIsNotDistorted() {
        fun tone(a: Float) = FloatArray(1600) { a * kotlin.math.sin(it * .3f) }
        val g = Gain(); repeat(20) { g.process(tone(.00005f)) }
        assertTrue(Gain.rms(g.process(tone(.001f))) > .015f)
        assertTrue(g.process(tone(.9f)).maxOf { kotlin.math.abs(it) } <= .8f)
    }

    /** Runs the shipping matcher over test speech, saying each word once. Set EVAL_DIR to enable. */
    @Test fun arabic() = evaluate("ar", deep)
    @Test fun english() = evaluate("en", deep)
    @Test fun arabicWithoutModel() = evaluate("ar", null)

    private class Clip(val key: Pair<String, String>, val scene: String, val heard: String, val print: Print, val seconds: Double)

    /** Distant speech is quiet, echoing and behind a wall, at the level a phone's mic really records. */
    private fun evaluate(lang: String, model: Embedder?) {
        val dir = System.getProperty("evalDir").orEmpty(); assumeTrue(File(dir, "far.$lang.tsv").exists())
        fun buf(n: String) = ByteBuffer.wrap(File(dir, n).readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val eb = buf("$lang.f32"); val enrolled = HashMap<Pair<String, String>, MutableList<Pair<String, FloatArray>>>()
        File(dir, "$lang.tsv").forEachLine { l -> val p = l.split("\t"); val x = FloatArray(p[4].toInt()).also { eb.get(it) }; if (p[2] == "e") enrolled.getOrPut(p[0] to p[1]) { ArrayList() } += Words.normalize(p[5]) to x }
        val words = enrolled.entries.parallelStream().map { (k, v) -> k to WakeWord("", k.first, lang, v.map { it.first }, v.flatMap { Enroll.prints(it.second, model) }) }.toList().toMap()
        val fb = buf("far.$lang.f32")
        val clips = File(dir, "far.$lang.tsv").readLines().map { l -> l.split("\t").let { p -> p to FloatArray(p[3].toInt()).also { fb.get(it) } } }.parallelStream().map { (p, x) ->
            val a = p[4].toInt(); val b = p[5].toInt(); val g = Gain()
            val h = if (a < 0) Heard(x, 4000) else if (b == 0) Heard(FloatArray(0), 0) else {
                val y = x.toList().chunked(1600).flatMap { g.process(it.toFloatArray()).asList() }.toFloatArray(); val from = maxOf(0, a - 4000)
                Heard(y.copyOfRange(from, b), a - from)
            }
            Clip(p[0] to p[1], p[2], Words.normalize(p[6]), h.print(model), x.size / 16000.0)
        }.toList()
        val neg = clips.filter { it.scene == "n" }
        for (s in Sensitivity.entries) {
            val hits = clips.filter { it.scene != "n" }.groupBy { it.scene }.mapValues { (_, v) -> v.parallelStream().filter { Matcher.matches(words[it.key]!!, it.heard, it.print, s) }.count().toInt() * 100 / v.size }
            val fa = words.values.parallelStream().mapToInt { w -> neg.count { Matcher.matches(w, it.heard, it.print, s) } }.sum()
            println("EVAL $lang ${if (model == null) "voiceprint-only" else "combined"} $s once%=$hits falseAlarms=$fa in ${"%.1f".format(neg.sumOf { it.seconds } / 3600 * words.size)} word-hours")
            if (s == Sensitivity.NORMAL) { assertTrue("near $hits", hits["near"]!! >= 90); assertTrue("false alarms $fa", fa <= 4) }
        }
        if (model != null) { val r = words.values.parallelStream().flatMap { w -> neg.stream().map { Matcher.score(w, it.print) } }.sorted().limit(8).toList(); println("EVAL $lang closest other speech: $r") }
    }

    companion object {
        private val deep by lazy { Embedder(File("src/main/assets/melspectrogram.onnx").readBytes(), File("src/main/assets/embedding.onnx").readBytes()) }
    }
}

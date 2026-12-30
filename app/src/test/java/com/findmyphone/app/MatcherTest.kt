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
    @Test fun shortWordsMustBeExact() {
        val w = WakeWord("1", "hey", "en", emptyList(), emptyList())
        assertFalse(Matcher.matches(w, "they", emptyArray(), Sensitivity.HIGH))
        assertTrue(Matcher.matches(w, "hey", emptyArray(), Sensitivity.NORMAL))
    }
    @Test fun twoNearMatchesRingOnlyWhenClose() {
        val r = Repeats(); assertFalse(r.rings("a", Match.ALMOST, 0)); assertFalse(r.rings("b", Match.ALMOST, 1000)); assertTrue(r.rings("a", Match.ALMOST, 5000))
        val q = Repeats(); assertFalse(q.rings("a", Match.ALMOST, 0)); assertFalse(q.rings("a", Match.NO, 5000)); assertFalse(q.rings("a", Match.ALMOST, 20000)); assertTrue(q.rings("a", Match.YES, 90000))
    }
    @Test fun silenceIsHandled() { assertFalse(Matcher.matches(WakeWord("1", "banana", "en", listOf("banana"), listOf(Voice.features(FloatArray(8000), true))), "", Voice.features(FloatArray(16000)), Sensitivity.NORMAL)) }

    /** Runs the shipping matcher over recorded test speech. Set EVAL_DIR to enable. */
    @Test fun arabic() = evaluate("ar")
    @Test fun english() = evaluate("en")

    private class Clip(val word: String, val voice: String, val role: String, val cond: String, val heard: String, val x: FloatArray) { val f by lazy { Voice.features(x) } }
    private fun evaluate(lang: String) {
        val dir = System.getProperty("evalDir").orEmpty(); assumeTrue(dir.isNotEmpty())
        val b = ByteBuffer.wrap(File(dir, "$lang.f32").readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val clips = File(dir, "$lang.tsv").readLines().map { l -> val p = l.split("\t"); Clip(p[0], p[1], p[2], p[3], Words.normalize(p[5]), FloatArray(p[4].toInt()).also { b.get(it) }) }
        val words = clips.filter { it.role == "e" }.groupBy { it.word to it.voice }.mapValues { (k, v) -> WakeWord("", k.first, lang, v.map { it.heard }, v.map { Voice.features(it.x, true) }) }
        val tests = clips.filter { it.role == "t" }; val neg = clips.filter { it.role == "n" }
        for (s in Sensitivity.entries) {
            val hits = tests.groupBy { it.cond }.mapValues { (_, v) -> v.count { Matcher.matches(words[it.word to it.voice]!!, it.heard, it.f, s) } * 100 / v.size }
            val fa = words.values.sumOf { w -> neg.count { Matcher.matches(w, it.heard, it.f, s) } }
            println("EVAL $lang $s detected%=$hits falseAlarms=$fa in ${"%.1f".format(neg.size * 2.5 / 3600 * words.size)} word-hours of other speech")
            if (s == Sensitivity.NORMAL) { assertTrue(hits["clean"]!! >= 90); assertTrue(fa <= 2) }
        }
    }

    @Test fun quietSoundIsBoostedAndLoudSoundIsNotDistorted() {
        fun tone(a: Float) = FloatArray(1600) { a * kotlin.math.sin(it * .3f) }
        val g = Gain(); repeat(20) { g.process(tone(.00005f)) }
        assertTrue(Gain.rms(g.process(tone(.001f))) > .015f)
        assertTrue(g.process(tone(.9f)).maxOf { kotlin.math.abs(it) } <= .8f)
    }

    /** Distant speech: quiet, echoing, through a wall, at the level a phone's mic really records. */
    @Test fun arabicFar() = evaluateFar("ar")
    @Test fun englishFar() = evaluateFar("en")

    private fun evaluateFar(lang: String) {
        val dir = System.getProperty("evalDir").orEmpty(); assumeTrue(File(dir, "far.$lang.tsv").exists())
        fun buf(n: String) = ByteBuffer.wrap(File(dir, n).readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val eb = buf("$lang.f32"); val enrolled = HashMap<Pair<String, String>, MutableList<Pair<String, FloatArray>>>()
        File(dir, "$lang.tsv").forEachLine { l -> val p = l.split("\t"); val x = FloatArray(p[4].toInt()).also { eb.get(it) }; if (p[2] == "e") enrolled.getOrPut(p[0] to p[1]) { ArrayList() } += Words.normalize(p[5]) to x }
        val words = enrolled.entries.parallelStream().map { (k, v) -> k to WakeWord("", k.first, lang, v.map { it.first }, v.flatMap { Enroll.prints(it.second) }) }.toList().toMap()
        class C(val key: Pair<String, String>, val scene: String, val heard: String, val f: Array<FloatArray>)
        val fb = buf("far.$lang.f32")
        val clips = File(dir, "far.$lang.tsv").readLines().map { l ->
            val p = l.split("\t"); val x = FloatArray(p[3].toInt()).also { fb.get(it) }; val g = Gain()
            val a = p[4].toInt(); val b = p[5].toInt()
            val y = if (a < 0) x else if (b == 0) FloatArray(0) else Gain.level(x.toList().chunked(1600).flatMap { g.process(it.toFloatArray()).asList() }.toFloatArray().copyOfRange(a, b))
            C(p[0] to p[1], p[2], Words.normalize(p[6]), Voice.features(y))
        }
        val neg = clips.filter { it.scene == "n" }
        for (s in Sensitivity.entries) {
            val hits = clips.filter { it.scene != "n" }.groupBy { it.scene }.mapValues { (_, v) -> v.count { Matcher.matches(words[it.key]!!, it.heard, it.f, s) } * 100 / v.size }
            val fa = words.values.parallelStream().mapToInt { w -> neg.count { Matcher.matches(w, it.heard, it.f, s) } }.sum()
            if (s == Sensitivity.NORMAL) { assertTrue("near $hits", hits["near"]!! >= 90); assertTrue("false alarms $fa", fa <= 4) }
            // Calling twice: consecutive clips of the same word in the same place.
            val twice = clips.filter { it.scene != "n" }.groupBy { it.scene }.mapValues { (_, v) ->
                val r = v.groupBy { it.key }.values.flatMap { c -> c.map { Matcher.match(words[it.key]!!, it.heard, it.f, s) }.zipWithNext { a, b -> val q = Repeats(); q.rings("", a, 1) or q.rings("", b, 4000) } }
                r.count { it } * 100 / r.size }
            val twiceFa = words.values.parallelStream().mapToInt { w -> val q = Repeats(); neg.withIndex().count { (i, c) -> q.rings("", Matcher.match(w, c.heard, c.f, s), i * 5000L) } }.sum()
            println("EVALTWICE $lang $s detected%=$twice falseAlarms=$twiceFa")
            println("EVALFAR $lang $s detected%=$hits falseAlarms=$fa in ${"%.1f".format(neg.sumOf { it.f.size } / 100.0 / 3600 * words.size)} word-hours")
        }
    }
}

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
}

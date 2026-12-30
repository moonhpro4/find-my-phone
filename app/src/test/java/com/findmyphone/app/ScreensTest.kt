package com.findmyphone.app

import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w400dp-h860dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun store() = Store(ctx).also { s -> if (s.words().isEmpty()) { s.addWord("وين تلفوني", "ar", listOf("وين تلفوني"), listOf(FloatArray(9600) { kotlin.math.sin(it * it * 1e-4f) * .5f })); s.addWord("Find my phone", "en", listOf("find my phone"), emptyList()) } }
    private fun shot(name: String, at: Long = 1500, c: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        lateinit var view: android.view.View
        rule.setContent { view = androidx.compose.ui.platform.LocalView.current; AppTheme { Surface { c() } } }
        rule.mainClock.advanceTimeBy(at)
        val dir = System.getProperty("shotDir").orEmpty(); if (dir.isEmpty()) return
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(b)) }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun wordsSurviveStorage() { val w = store().words(); assertEquals("وين تلفوني", w[0].text); val r = store().recordings(w[0].id); assertEquals(9600, r[0].size); assertEquals(kotlin.math.sin(1e-4f) * .5f, r[0][1], 1e-3f); assertTrue(store().words(withPrints = true)[0].prints.isNotEmpty()); store().removeWord(w[0].id); assertEquals(1, Store(ctx).words().size) }
    @Test fun ringsAtChosenVolumeThenRestores() {
        val am = ctx.getSystemService(android.media.AudioManager::class.java); val ch = android.media.AudioManager.STREAM_ALARM
        val max = am.getStreamMaxVolume(ch); am.setStreamVolume(ch, 2, 0)
        val a = AlarmVolume(ctx); a.set(100); assertEquals(max, am.getStreamVolume(ch)); a.set(50); assertEquals(Math.round(max / 2f), am.getStreamVolume(ch))
        a.restore(); assertEquals(2, am.getStreamVolume(ch)); assertEquals(1, AlarmVolume.level(10, 7))
        store().volume = 35; assertEquals(35, Store(ctx).volume)
    }
    @Test fun newYearDates() {
        assertTrue(isNewYears(LocalDate.of(2026, 12, 30))); assertTrue(isNewYears(LocalDate.of(2027, 1, 3))); assertFalse(isNewYears(LocalDate.of(2027, 1, 4))); assertFalse(isNewYears(LocalDate.of(2027, 6, 1)))
    }
    @Test fun welcome() = shot("en_welcome") { WelcomeScreen {} }
    @Test fun perms() = shot("en_perms") { PermsScreen(true, {}, {}) }
    @Test fun words() { val s = store(); shot("en_words") { WordsScreen(s, true, {}, {}, {}) } }
    @Test fun fireworks() { val s = store(); shot("en_sound_dec30") { SoundScreen(s, true, LocalDate.of(2026, 12, 30), {}, {}) }; rule.onNodeWithText("hi :D").assertDoesNotExist() }
    @Test fun waving() { val s = store(); shot("en_sound_jan4") { SoundScreen(s, true, LocalDate.of(2027, 1, 4), {}, {}) }; rule.onNodeWithText("hi :D").assertExists() }
    @Test fun home() { val s = store(); shot("en_home") { HomeScreen(s) {} } }
    @Test fun ring() { shot("en_ring") { RingScreen {} }; rule.onNodeWithText("Clawd is ringing your phone").assertExists(); rule.onNodeWithText("I found my phone").assertExists() }
    @Test @Config(qualifiers = "ar-ldrtl-w400dp-h860dp-xhdpi") fun arSound() { val s = store(); shot("ar_sound") { SoundScreen(s, true, LocalDate.of(2027, 1, 4), {}, {}) } }
    @Test @Config(qualifiers = "ar-ldrtl-w400dp-h860dp-xhdpi") fun arRing() { shot("ar_ring") { RingScreen {} }; rule.onNodeWithText("وجدت هاتفي").assertExists() }
    @Test @Config(qualifiers = "ar-ldrtl-w400dp-h860dp-xhdpi") fun arWords() { val s = store(); shot("ar_words") { WordsScreen(s, true, {}, {}, {}) } }
    @Test @Config(qualifiers = "ja-w320dp-h600dp-night-xhdpi") fun jaSmallDark() { val s = store(); shot("ja_home_small_dark") { HomeScreen(s) {} } }
    @Test @Config(qualifiers = "de-w320dp-h600dp-night-xhdpi") fun deSmallDark() { val s = store(); shot("de_sound_small_dark") { SoundScreen(s, true, LocalDate.of(2026, 12, 31), {}, {}) } }
}

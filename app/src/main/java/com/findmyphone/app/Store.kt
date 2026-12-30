package com.findmyphone.app

import android.content.Context
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID

enum class Sound { DEFAULT, ANNOYING, BOTIM, JOHN, CUSTOM }

/** Rings on the alarm channel at the chosen volume, then puts the user's alarm volume back. */
class AlarmVolume(ctx: Context) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    private var old = -1
    fun set(percent: Int) { runCatching {
        if (old < 0) old = am.getStreamVolume(AudioManager.STREAM_ALARM)
        am.setStreamVolume(AudioManager.STREAM_ALARM, level(percent, am.getStreamMaxVolume(AudioManager.STREAM_ALARM)), 0)
    } }
    fun restore() { if (old >= 0) runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, old, 0) }; old = -1 }
    companion object { fun level(percent: Int, max: Int) = Math.round(max * percent / 100f).coerceIn(1, max) }
}

/** Everything the app remembers. Voiceprints and sounds stay in the app's private storage. */
class Store(private val ctx: Context) {
    private val PRINTS = "v1" // change when Enroll.prints changes: prints are then rebuilt from the recordings
    private val p = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val prints = File(ctx.filesDir, "prints").apply { mkdirs() }
    private val customFile = File(ctx.filesDir, "custom_sound")

    var setupDone: Boolean get() = p.getBoolean("done", false); set(v) = p.edit().putBoolean("done", v).apply()
    var enabled: Boolean get() = p.getBoolean("on", false); set(v) = p.edit().putBoolean("on", v).apply()
    var sound: Sound get() = Sound.valueOf(p.getString("sound", "DEFAULT")!!); set(v) = p.edit().putString("sound", v.name).apply()
    var sensitivity: Sensitivity get() = Sensitivity.valueOf(p.getString("sens", "NORMAL")!!); set(v) = p.edit().putString("sens", v.name).apply()
    /** Ring volume in percent of the loudest the phone can go. */
    var volume: Int get() = p.getInt("volume", 100); set(v) = p.edit().putInt("volume", v).apply()
    val customName: String? get() = p.getString("customName", null)?.takeIf { customFile.exists() }

    /** [withPrints] is slow the first time, so use it off the main thread. */
    fun words(withPrints: Boolean = false): List<WakeWord> {
        val a = JSONArray(p.getString("words", "[]"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i); val h = o.getJSONArray("heard"); val id = o.getString("id")
            WakeWord(id, o.getString("text"), o.getString("lang"), (0 until h.length()).map(h::getString), if (withPrints) loadPrints(id) else emptyList())
        }
    }

    fun addWord(text: String, lang: String, heard: List<String>, takes: List<FloatArray>) {
        val id = UUID.randomUUID().toString()
        DataOutputStream(File(prints, "$id.pcm").outputStream().buffered()).use { d ->
            d.writeInt(takes.size)
            takes.forEach { t -> d.writeInt(t.size); t.forEach { d.writeShort((it * 32767).toInt().coerceIn(-32768, 32767)) } }
        }
        val a = JSONArray(p.getString("words", "[]"))
        a.put(JSONObject().put("id", id).put("text", text).put("lang", lang).put("heard", JSONArray(heard.distinct())))
        p.edit().putString("words", a.toString()).apply()
    }

    fun removeWord(id: String) {
        val a = JSONArray(p.getString("words", "[]")); val out = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("id") != id) out.put(a.getJSONObject(i))
        p.edit().putString("words", out.toString()).apply()
        File(prints, id).delete(); File(prints, "$id.pcm").delete(); File(prints, "$id.$PRINTS").delete()
    }

    private fun loadPrints(id: String): List<Print> {
        val cache = File(prints, "$id.$PRINTS")
        runCatching { DataInputStream(cache.inputStream().buffered()).use { d -> return List(d.readInt()) { Print(d.readRows(Voice.DIM), d.readRows(Embedder.DIM)) } } }
        val takes = recordings(id)
        // Words saved before version 1.4 have a voiceprint but no recording.
        if (takes.isEmpty()) return runCatching { DataInputStream(File(prints, id).inputStream().buffered()).use { d -> List(d.readInt()) { Print(d.readRows(Voice.DIM), emptyArray()) } } }.getOrDefault(emptyList())
        val deep = Speech.embedder(ctx); val made = takes.flatMap { Enroll.prints(it, deep) }
        if (deep != null) runCatching {
            val tmp = File(prints, "$id.tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { d -> d.writeInt(made.size); made.forEach { d.writeRows(it.voice); d.writeRows(it.deep) } }
            tmp.renameTo(cache)
        }
        return made
    }
    fun recordings(id: String): List<FloatArray> = runCatching {
        DataInputStream(File(prints, "$id.pcm").inputStream().buffered()).use { d -> List(d.readInt()) { FloatArray(d.readInt()) { d.readShort() / 32768f } } }
    }.getOrDefault(emptyList())
    private fun DataInputStream.readRows(dim: Int) = Array(readInt()) { FloatArray(dim) { readFloat() } }
    private fun DataOutputStream.writeRows(r: Array<FloatArray>) { writeInt(r.size); r.forEach { it.forEach(::writeFloat) } }

    /** Copies the chosen file in, so it still plays if the original is moved or deleted. */
    fun importSound(uri: Uri): Boolean = runCatching {
        val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "♪"
        val tmp = File(ctx.filesDir, "custom_tmp")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        val mp = android.media.MediaPlayer()
        try { mp.setDataSource(tmp.path); mp.prepare() } catch (e: Exception) { tmp.delete(); throw e } finally { mp.release() }
        check(tmp.renameTo(customFile))
        p.edit().putString("customName", name.substringBeforeLast('.')).apply()
        sound = Sound.CUSTOM
    }.isSuccess

    fun uri(s: Sound): Uri? = when (s) {
        Sound.DEFAULT -> RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_RINGTONE)
        Sound.ANNOYING -> raw(R.raw.annoying)
        Sound.BOTIM -> raw(R.raw.botim)
        Sound.JOHN -> raw(R.raw.john)
        Sound.CUSTOM -> Uri.fromFile(customFile)
    }
    val fallback: Uri get() = raw(R.raw.annoying)
    private fun raw(id: Int) = Uri.parse("android.resource://${ctx.packageName}/$id")

    fun phoneRingtoneName(): String? = runCatching { uri(Sound.DEFAULT)?.let { RingtoneManager.getRingtone(ctx, it)?.getTitle(ctx) } }.getOrNull()
}

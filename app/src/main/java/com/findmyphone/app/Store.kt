package com.findmyphone.app

import android.content.Context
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

/** Everything the app remembers. Voiceprints and sounds stay in the app's private storage. */
class Store(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val prints = File(ctx.filesDir, "prints").apply { mkdirs() }
    private val customFile = File(ctx.filesDir, "custom_sound")

    var setupDone: Boolean get() = p.getBoolean("done", false); set(v) = p.edit().putBoolean("done", v).apply()
    var enabled: Boolean get() = p.getBoolean("on", false); set(v) = p.edit().putBoolean("on", v).apply()
    var sound: Sound get() = Sound.valueOf(p.getString("sound", "DEFAULT")!!); set(v) = p.edit().putString("sound", v.name).apply()
    var sensitivity: Sensitivity get() = Sensitivity.valueOf(p.getString("sens", "NORMAL")!!); set(v) = p.edit().putString("sens", v.name).apply()
    val customName: String? get() = p.getString("customName", null)?.takeIf { customFile.exists() }

    fun words(): List<WakeWord> {
        val a = JSONArray(p.getString("words", "[]"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i); val h = o.getJSONArray("heard"); val id = o.getString("id")
            WakeWord(id, o.getString("text"), o.getString("lang"), (0 until h.length()).map(h::getString), readPrints(id))
        }
    }

    fun addWord(text: String, lang: String, heard: List<String>, voice: List<Array<FloatArray>>) {
        val id = UUID.randomUUID().toString()
        DataOutputStream(File(prints, id).outputStream().buffered()).use { d ->
            d.writeInt(voice.size)
            voice.forEach { v -> d.writeInt(v.size); v.forEach { f -> f.forEach(d::writeFloat) } }
        }
        val a = JSONArray(p.getString("words", "[]"))
        a.put(JSONObject().put("id", id).put("text", text).put("lang", lang).put("heard", JSONArray(heard.distinct())))
        p.edit().putString("words", a.toString()).apply()
    }

    fun removeWord(id: String) {
        val a = JSONArray(p.getString("words", "[]")); val out = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("id") != id) out.put(a.getJSONObject(i))
        p.edit().putString("words", out.toString()).apply()
        File(prints, id).delete()
    }

    private fun readPrints(id: String): List<Array<FloatArray>> = runCatching {
        DataInputStream(File(prints, id).inputStream().buffered()).use { d ->
            List(d.readInt()) { Array(d.readInt()) { FloatArray(Voice.DIM) { d.readFloat() } } }
        }
    }.getOrDefault(emptyList())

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

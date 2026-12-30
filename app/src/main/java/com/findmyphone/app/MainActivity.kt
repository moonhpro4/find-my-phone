package com.findmyphone.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val c = if (isSystemInDarkTheme()) darkColorScheme(primary = Clay, onPrimary = Color(0xFF1F1A17), background = Color(0xFF1C1917), surface = Color(0xFF1C1917), onBackground = Color(0xFFF3EDE4), onSurface = Color(0xFFF3EDE4),
        surfaceVariant = Color(0xFF2B2623), onSurfaceVariant = Color(0xFFBDB3A7), primaryContainer = Color(0xFF4A2D22), onPrimaryContainer = Color(0xFFFFDCCD), secondaryContainer = Color(0xFF4A2D22), onSecondaryContainer = Color(0xFFFFDCCD))
    else lightColorScheme(primary = Color(0xFFB4532F), onPrimary = Color.White, background = Color(0xFFFAF6EF), surface = Color(0xFFFAF6EF), onBackground = Color(0xFF2B2622), onSurface = Color(0xFF2B2622),
        surfaceVariant = Color(0xFFEFE8DC), onSurfaceVariant = Color(0xFF655C52), primaryContainer = Color(0xFFF7D9CB), onPrimaryContainer = Color(0xFF4A2112), secondaryContainer = Color(0xFFF7D9CB), onSecondaryContainer = Color(0xFF4A2112))
    MaterialTheme(c, content = content)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        volumeControlStream = AudioManager.STREAM_ALARM
        val store = Store(this)
        setContent { AppTheme { Surface(Modifier.fillMaxSize()) {
            val ringing by Live.ringing.collectAsState()
            if (ringing) RingScreen { ListenService.found(this) } else App(store)
        } } }
    }
    override fun onResume() {
        super.onResume()
        // The only moment Android lets us (re)open the mic after a restart.
        val s = Store(this)
        if (s.enabled && s.setupDone) ListenService.start(this)
    }
}

enum class Page { WELCOME, PERMS, WORDS, SOUND, HOME }

@Composable
fun App(store: Store) {
    val ctx = LocalContext.current
    var page by rememberSaveable { mutableStateOf(if (store.setupDone) Page.HOME else Page.WELCOME) }
    val setup = !store.setupDone
    fun apply() { if (store.enabled) ListenService.start(ctx) }
    val back = { page = if (!setup) Page.HOME else Page.entries[(page.ordinal - 1).coerceAtLeast(0)] }
    BackHandler(page != Page.HOME && page != Page.WELCOME) { back() }
    when (page) {
        Page.WELCOME -> WelcomeScreen { page = Page.PERMS }
        Page.PERMS -> PermsScreen(setup, back) { page = if (setup) Page.WORDS else Page.HOME }
        Page.WORDS -> WordsScreen(store, setup, back, ::apply) { page = if (setup) Page.SOUND else Page.HOME }
        Page.SOUND -> SoundScreen(store, setup, LocalDate.now(), back) {
            if (setup) { store.setupDone = true; store.enabled = true; ListenService.start(ctx) }
            page = Page.HOME
        }
        Page.HOME -> HomeScreen(store) { page = it }
    }
}

@Composable
fun Frame(title: String, text: String, step: Int?, back: (() -> Unit)?, button: String, enabled: Boolean, onButton: () -> Unit, footer: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp)) {
        Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back != null) IconButton(back, Modifier.offset(x = (-12).dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
            Spacer(Modifier.weight(1f))
            if (step != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { Box(Modifier.size(if (it == step) 24.dp else 8.dp, 8.dp).clip(CircleShape).background(if (it <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)) }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(title, fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
            Text(text, Modifier.padding(top = 6.dp, bottom = 20.dp), fontSize = 16.sp, lineHeight = 23.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
        footer()
        BigButton(button, enabled, onButton)
    }
}

@Composable
fun BigButton(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().padding(vertical = 14.dp).heightIn(min = 58.dp), enabled, shape = RoundedCornerShape(20.dp)) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }

@Composable
fun WelcomeScreen(onStart: () -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Spacer(Modifier.weight(1f))
    Clawd(Pose.WAVE, Modifier.fillMaxWidth(.72f).aspectRatio(20f / 14f))
    Spacer(Modifier.height(36.dp))
    Text(stringResource(R.string.welcome_title), fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text(stringResource(R.string.welcome_text), Modifier.padding(top = 12.dp), fontSize = 17.sp, lineHeight = 25.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.weight(1f))
    BigButton(stringResource(R.string.start), onClick = onStart)
}

class Perm(val icon: ImageVector, val name: Int, val why: Int, val ok: Boolean, val ask: () -> Unit)

@SuppressLint("BatteryLife", "InlinedApi")
@Composable
fun permissions(): List<Perm> {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var refused by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val pkg = Uri.parse("package:${ctx.packageName}")
    fun open(action: String) { runCatching { ctx.startActivity(Intent(action, pkg)) }.onFailure { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) } }
    val asker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> tick++; refused = !ok }
    fun has(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    // After two refusals Android stops showing its question, so go to the settings page instead.
    fun ask(p: String) { if (refused) { refused = false; open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) } else asker.launch(p) }
    return key(tick) { buildList {
        add(Perm(Icons.Rounded.Mic, R.string.p_mic, R.string.p_mic_d, has(Manifest.permission.RECORD_AUDIO)) { ask(Manifest.permission.RECORD_AUDIO) })
        if (Build.VERSION.SDK_INT >= 33) add(Perm(Icons.Rounded.Notifications, R.string.p_note, R.string.p_note_d, has(Manifest.permission.POST_NOTIFICATIONS)) { ask(Manifest.permission.POST_NOTIFICATIONS) })
        add(Perm(Icons.Rounded.Layers, R.string.p_top, R.string.p_top_d, Settings.canDrawOverlays(ctx)) { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) })
        if (Build.VERSION.SDK_INT >= 34) add(Perm(Icons.Rounded.Fullscreen, R.string.p_full, R.string.p_full_d, ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) { open(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) })
        add(Perm(Icons.Rounded.BatteryChargingFull, R.string.p_batt, R.string.p_batt_d, ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) { open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) })
    } }
}

@Composable
fun PermsScreen(setup: Boolean, back: () -> Unit, next: () -> Unit) {
    val perms = permissions()
    Frame(stringResource(R.string.perm_title), stringResource(R.string.perm_text), if (setup) 0 else null, back, stringResource(if (setup) R.string.next else R.string.done), perms[0].ok, next) {
        perms.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(p.icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(stringResource(p.name), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(p.why), fontSize = 14.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (p.ok) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.done), Modifier.padding(horizontal = 18.dp).size(28.dp), tint = Color(0xFF5B8E7D))
                else FilledTonalButton(p.ask) { Text(stringResource(R.string.allow)) }
            }
        }
    }
}

enum class RecState { IDLE, LISTENING, WRITING }

@Composable
fun WordsScreen(store: Store, setup: Boolean, back: () -> Unit, changed: () -> Unit, next: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf(store.words()) }
    val deviceArabic = LocalConfiguration.current.locales[0].language == "ar"
    var lang by rememberSaveable { mutableStateOf(if (deviceArabic) "ar" else "en") }
    var state by remember { mutableStateOf(RecState.IDLE) }
    var level by remember { mutableFloatStateOf(0f) }
    var stop by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val takes = remember { mutableStateListOf<Take>() }
    var text by remember { mutableStateOf("") }
    val alive = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { Live.paused.value = true; onDispose { alive[0] = false; Live.paused.value = false } }

    fun press() {
        if (state == RecState.LISTENING) { stop = true; return }
        if (state != RecState.IDLE) return
        error = null; stop = false; state = RecState.WRITING
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) {
                // Let the background listener release the microphone first.
                repeat(20) { if (Live.listening.value) Thread.sleep(50) }
                Speech.load(ctx, lang)
                Recorder.record(ctx, lang, takes.isNotEmpty(), { stop || !alive[0] }) { v -> level = v; state = if (v > 0f) RecState.LISTENING else RecState.WRITING }
            } }
            state = RecState.IDLE; level = 0f
            val t = r.getOrNull()
            when { r.isFailure -> error = R.string.mic_error; t == null -> error = R.string.not_heard; else -> { if (takes.isEmpty()) text = t.text; takes += t } }
        }
    }
    fun save() { store.addWord(text.trim(), lang, takes.map { it.heard }, takes.flatMap { it.prints }); takes.clear(); text = ""; words = store.words(); changed() }

    val pending = takes.isNotEmpty()
    Frame(stringResource(R.string.words_title), stringResource(R.string.words_text), if (setup) 1 else null, back,
        stringResource(if (pending) R.string.save else if (setup) R.string.next else R.string.done), state == RecState.IDLE && if (pending) Words.normalize(text).isNotEmpty() else words.isNotEmpty() || !setup,
        { if (pending) save() else next() }) {
        words.forEach { w -> WordRow(w.text, w.lang) { store.removeWord(w.id); words = store.words(); changed() } }
        if (words.isNotEmpty() && !pending) Text(stringResource(R.string.add_word), Modifier.padding(top = 14.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (pending) {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.word)) }, singleLine = true, shape = RoundedCornerShape(18.dp),
                textStyle = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, textDirection = TextDirection.Content, color = MaterialTheme.colorScheme.onSurface))
            if (Words.normalize(text).replace(" ", "").length < 5) Text(stringResource(R.string.short_word), Modifier.padding(top = 8.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!pending) Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.Center) {
            listOf("ar" to "العربية", "en" to "English").forEach { (code, name) -> FilterChip(lang == code, { if (state == RecState.IDLE) lang = code }, { Text(name, fontSize = 16.sp, modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)) }, Modifier.padding(horizontal = 5.dp)) }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (takes.size < 3) MicButton(state, level, ::press)
            val msg = when {
                state == RecState.LISTENING -> stringResource(R.string.listening)
                state == RecState.WRITING -> stringResource(R.string.thinking)
                error != null -> stringResource(error!!)
                pending && takes.size < 3 -> stringResource(if (takes.size == 1) R.string.more else R.string.more_shout, takes.size)
                else -> ""
            }
            Text(msg, Modifier.padding(top = 14.dp).heightIn(min = 26.dp), fontSize = 17.sp, textAlign = TextAlign.Center, color = if (error != null && state == RecState.IDLE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (pending) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(3) { Box(Modifier.size(34.dp, 8.dp).clip(CircleShape).background(if (it < takes.size) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)) } }
                TextButton({ takes.clear(); text = ""; error = null }, enabled = state == RecState.IDLE) { Text(stringResource(R.string.again)) }
            }
        }
    }
}

@Composable
fun MicButton(state: RecState, level: Float, onClick: () -> Unit) = Box(Modifier.size(132.dp), Alignment.Center) {
    if (state == RecState.LISTENING) Box(Modifier.size(100.dp).scale(1f + (level * 2f).coerceAtMost(.32f)).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer))
    Box(Modifier.size(92.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        if (state == RecState.WRITING) CircularProgressIndicator(Modifier.size(38.dp), color = MaterialTheme.colorScheme.onPrimary)
        else Icon(if (state == RecState.LISTENING) Icons.Rounded.Stop else Icons.Rounded.Mic, stringResource(R.string.p_mic), Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
fun WordRow(text: String, lang: String, remove: (() -> Unit)?) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 18.dp, end = 6.dp).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text(if (lang == "ar") "العربية" else "English", Modifier.padding(horizontal = 12.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (remove != null) IconButton(remove) { Icon(Icons.Rounded.Delete, stringResource(R.string.remove), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
fun SoundScreen(store: Store, setup: Boolean, today: LocalDate, back: () -> Unit, next: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(store.sound) }
    var playing by remember { mutableStateOf<Sound?>(null) }
    var custom by remember { mutableStateOf(store.customName) }
    var bad by remember { mutableStateOf(false) }
    val phoneName = remember { store.phoneRingtoneName() }
    val holder = remember { arrayOfNulls<MediaPlayer>(1) }
    val alarm = remember { AlarmVolume(ctx) }
    var volume by remember { mutableFloatStateOf(store.volume.toFloat()) }
    fun stop() { holder[0]?.release(); holder[0] = null; playing = null; alarm.restore() }
    fun preview(s: Sound) {
        val again = playing == s; stop(); chosen = s; store.sound = s
        if (again) return
        val uri = store.uri(s) ?: return
        val mp = MediaPlayer()
        runCatching {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            mp.setDataSource(ctx, uri); mp.setOnCompletionListener { stop() }; mp.prepare(); alarm.set(store.volume); mp.start(); holder[0] = mp; playing = s
        }.onFailure { mp.release(); alarm.restore() }
    }
    DisposableEffect(Unit) { Live.paused.value = true; onDispose { stop(); Live.paused.value = false } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { stop() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { val ok = withContext(Dispatchers.IO) { store.importSound(uri) }; bad = !ok; if (ok) { custom = store.customName; preview(Sound.CUSTOM) } }
    }
    Frame(stringResource(R.string.sound_title), stringResource(R.string.sound_text), if (setup) 2 else null, { stop(); back() }, stringResource(R.string.done), true, { stop(); next() }, footer = { Buddy(today) }) {
        val label = stringResource(R.string.volume)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("${volume.toInt()}%", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(volume, { volume = it; store.volume = it.toInt(); if (playing != null) alarm.set(it.toInt()) }, Modifier.fillMaxWidth().padding(bottom = 8.dp).semantics { contentDescription = label }, valueRange = 10f..100f)
        SoundRow(stringResource(R.string.s_default), phoneName ?: stringResource(R.string.s_default_d), chosen == Sound.DEFAULT, playing == Sound.DEFAULT) { preview(Sound.DEFAULT) }
        SoundRow(stringResource(R.string.s_annoying), stringResource(R.string.s_annoying_d), chosen == Sound.ANNOYING, playing == Sound.ANNOYING) { preview(Sound.ANNOYING) }
        SoundRow("botim", null, chosen == Sound.BOTIM, playing == Sound.BOTIM) { preview(Sound.BOTIM) }
        SoundRow("John", null, chosen == Sound.JOHN, playing == Sound.JOHN) { preview(Sound.JOHN) }
        if (custom != null) SoundRow(custom!!, null, chosen == Sound.CUSTOM, playing == Sound.CUSTOM) { preview(Sound.CUSTOM) }
        SoundRow(stringResource(R.string.s_own), stringResource(R.string.s_own_d), false, false, Icons.Rounded.Add) { stop(); bad = false; pick.launch(arrayOf("audio/*")) }
        if (bad) Text(stringResource(R.string.sound_bad), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun SoundRow(name: String, detail: String?, selected: Boolean, playing: Boolean, icon: ImageVector = Icons.Rounded.PlayArrow, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (playing) Icons.Rounded.Stop else icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (detail != null) Text(detail, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
    }

@Composable
fun HomeScreen(store: Store, go: (Page) -> Unit) {
    val ctx = LocalContext.current
    val live by Live.listening.collectAsState(); val heard by Live.lastHeard.collectAsState()
    var on by remember { mutableStateOf(store.enabled) }
    var sens by remember { mutableStateOf(store.sensitivity) }
    val words = remember { store.words() }
    val missing = permissions().any { !it.ok }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp)) {
        Text(stringResource(R.string.app_name), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Clawd(Pose.WAVE, Modifier.padding(top = 18.dp).align(Alignment.CenterHorizontally).size(200.dp, 140.dp))
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(when { words.isEmpty() -> R.string.no_words; !on -> R.string.home_off; live -> R.string.note_title; else -> R.string.home_loading }), fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                if (on && heard.isNotEmpty()) Text(stringResource(R.string.last, heard), Modifier.padding(top = 4.dp), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            Switch(on, { on = it; store.enabled = it; if (it) ListenService.start(ctx) else ListenService.stop(ctx) })
        }
        if (missing) TextButton({ go(Page.PERMS) }, contentPadding = PaddingValues(vertical = 8.dp)) { Icon(Icons.Rounded.Warning, null, Modifier.padding(end = 8.dp)); Text(stringResource(R.string.fix_perms)) }
        Spacer(Modifier.height(14.dp))
        words.forEach { WordRow(it.text, it.lang, null) }
        HomeRow(Icons.Rounded.Mic, stringResource(R.string.words_title)) { go(Page.WORDS) }
        HomeRow(Icons.Rounded.MusicNote, stringResource(R.string.sound_title)) { go(Page.SOUND) }
        HomeRow(Icons.Rounded.NotificationsActive, stringResource(R.string.test), on && words.isNotEmpty()) { ListenService.start(ctx, ListenService.TEST) }
        Text(stringResource(R.string.sens), Modifier.padding(top = 20.dp, bottom = 8.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(Sensitivity.LOW to R.string.low, Sensitivity.NORMAL to R.string.normal, Sensitivity.HIGH to R.string.high).forEachIndexed { i, (s, n) ->
                SegmentedButton(sens == s, { sens = s; store.sensitivity = s; if (on) ListenService.start(ctx) }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(stringResource(n)) }
            }
        }
        Text(stringResource(R.string.sens_d), Modifier.padding(top = 8.dp), fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HomeRow(icon: ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 8.dp).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
        val c = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .4f)
        Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.primary else c); Text(text, Modifier.padding(start = 16.dp), fontSize = 18.sp, color = c)
    }

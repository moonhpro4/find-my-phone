package com.findmyphone.app

import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shown over the lock screen, and on top of other apps when the phone is unlocked. */
class RingActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_ALARM // volume buttons change the ringing
        enableEdgeToEdge()
        setContent {
            val ringing by Live.ringing.collectAsState()
            LaunchedEffect(ringing) { if (!ringing) finishAndRemoveTask() }
            AppTheme { RingScreen { ListenService.found(this) } }
        }
    }
}

@Composable
fun RingScreen(onFound: () -> Unit) {
    BackHandler { }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Clawd(Pose.RING, Modifier.fillMaxWidth(.86f).aspectRatio(20f / 14f))
        Spacer(Modifier.height(36.dp))
        Text(stringResource(R.string.ringing), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.weight(1f))
        Button(onFound, Modifier.fillMaxWidth().heightIn(min = 76.dp), shape = RoundedCornerShape(26.dp)) { Text(stringResource(R.string.found), fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
    }
}

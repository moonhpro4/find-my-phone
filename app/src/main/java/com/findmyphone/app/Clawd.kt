package com.findmyphone.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.Month
import kotlin.math.*

val Clay = Color(0xFFD97757)
private val Eye = Color(0xFF1F1A17)

enum class Pose { WAVE, CHEER, RING }

/** New Year decorations run from December 26 to January 3; from January 4 Clawd just waves. */
fun isNewYears(d: LocalDate) = (d.month == Month.DECEMBER && d.dayOfMonth >= 26) || (d.month == Month.JANUARY && d.dayOfMonth < 4)

/** Clawd on a 20 x 14 pixel grid. [t] runs 0..1 and loops. */
fun DrawScope.drawClawd(pose: Pose, t: Float) {
    val u = min(size.width / 20f, size.height / 14f)
    val beat = sin(t * 2 * PI).toFloat()
    val hop = when (pose) { Pose.CHEER -> -abs(beat) * 1.2f; Pose.WAVE -> 0f; Pose.RING -> 0f }
    fun px(x: Float, y: Float, w: Float, h: Float, c: Color = Clay) = drawRect(c, Offset(x * u, y * u), Size(w * u + .5f, h * u + .5f))
    translate((size.width - 20 * u) / 2, size.height - 14 * u + hop * u) {
        rotate(if (pose == Pose.RING) sin(t * 8 * PI).toFloat() * 4f else 0f, Offset(10 * u, 13 * u)) {
            for (x in listOf(5f, 7.2f, 11.8f, 14f)) px(x, 11f, 1.1f, 2.2f)
            px(4f, 4f, 12f, 7.2f)
            val blink = pose == Pose.WAVE && t > .92f
            for (x in listOf(6.2f, 12.6f)) px(x, if (blink) 6.8f else 6f, 1.2f, if (blink) .4f else 1.9f, Eye)
            val up = pose == Pose.CHEER
            if (up) px(2.4f, 3.4f + beat * .4f, 1.7f, 3.6f) else px(2.2f, 7.2f, 1.9f, 1.9f)
            when (pose) {
                Pose.WAVE -> rotate(beat * 16f, Offset(16.2f * u, 6.6f * u)) { px(15.9f, 2.6f, 1.7f, 4.2f) }
                Pose.CHEER -> px(15.9f, 3.4f - beat * .4f, 1.7f, 3.6f)
                Pose.RING -> {
                    px(15.9f, 5.6f, 2f, 1.7f)
                    px(16.6f, 1.6f, 2.6f, 4.6f, Color(0xFF3A332E)); px(16.95f, 2.1f, 1.9f, 3f, Color(0xFFFFE9B8))
                }
            }
        }
    }
}

@Composable
fun Clawd(pose: Pose, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "clawd").animateFloat(0f, 1f, infiniteRepeatable(tween(if (pose == Pose.WAVE) 1100 else 900, easing = LinearEasing)), label = "t")
    Canvas(modifier) { drawClawd(pose, t) }
}

private val sparks = listOf(Color(0xFFD97757), Color(0xFFE9B44C), Color(0xFF5B8E7D), Color(0xFF6A8CC7), Color(0xFFC8588A))

fun DrawScope.drawFireworks(t: Float) {
    val spots = listOf(.16f to .34f, .84f to .30f, .38f to .16f, .64f to .20f, .07f to .62f, .93f to .60f)
    spots.forEachIndexed { i, (x, y) ->
        val p = (t * 2 + i * .37f) % 1f
        val c = Offset(x * size.width, y * size.height); val col = sparks[i % sparks.size]
        val s = size.minDimension
        if (p < .3f) { // rocket
            val q = p / .3f; val yy = size.height + (c.y - size.height) * q
            drawLine(col, Offset(c.x, yy), Offset(c.x, min(size.height, yy + s * .07f)), s * .016f, StrokeCap.Round)
        } else {
            val q = (p - .3f) / .7f; val r = s * .24f * (1 - (1 - q).pow(3)); val fall = s * .07f * q * q; val a = (1 - q).coerceIn(0f, 1f)
            for (k in 0 until 14) {
                val ang = k * 2 * PI / 14; val d = Offset(cos(ang).toFloat(), sin(ang).toFloat()); val len = if (k % 2 == 0) 1f else .62f
                drawLine(col.copy(alpha = a), c + d * (r * len * .72f) + Offset(0f, fall), c + d * (r * len) + Offset(0f, fall), s * .014f, StrokeCap.Round)
            }
        }
    }
}

/** The little buddy at the bottom of the ringtone screen. */
@Composable
fun Buddy(today: LocalDate, modifier: Modifier = Modifier) {
    val party = isNewYears(today)
    Box(modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.BottomCenter) {
        if (party) {
            val t by rememberInfiniteTransition(label = "fw").animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "f")
            Canvas(Modifier.fillMaxSize()) { drawFireworks(t) }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Clawd(if (party) Pose.CHEER else Pose.WAVE, Modifier.size(130.dp, 96.dp))
            if (!party) {
                val pop = remember { Animatable(0f) }
                LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = .5f, stiffness = 300f)) }
                Text(stringResource(R.string.hi), Modifier.padding(bottom = 70.dp).scale(pop.value)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                    fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

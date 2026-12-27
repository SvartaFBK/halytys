package fi.svartafbk.halytys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.svartafbk.halytys.data.BoxState
import fi.svartafbk.halytys.data.Member
import fi.svartafbk.halytys.data.Resp
import fi.svartafbk.halytys.data.StrengthBox
import fi.svartafbk.halytys.data.formatElapsed
import androidx.compose.animation.core.animateFloat
import kotlinx.coroutines.delay

object C {
    val Red = Color(0xFFD0202A)
    val Green = Color(0xFF2E9E44)
    val Yellow = Color(0xFFF2C200)
    val Black = Color(0xFF1B1B1B)
    val Bg = Color(0xFF111214)
    val Card = Color(0xFF23252A)
    val Grey = Color(0xFF3A3D44)
    val TextDim = Color(0xFFA8ABB2)
    val Orange = Color(0xFFFF9A2E)
}

@Composable
fun HalytysTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.Red, background = C.Bg, surface = C.Card,
            onPrimary = Color.White, onBackground = Color.White, onSurface = Color.White,
        ),
        content = content,
    )
}

/** Nykyhetki, päivittyy kerran sekunnissa. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(1000 - System.currentTimeMillis() % 1000); now = System.currentTimeMillis() }
    }
    return now
}

@Composable
fun StrengthRow(boxes: List<StrengthBox>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        boxes.forEach { b ->
            val (bg, fg) = when (b.state) {
                BoxState.OK -> C.Green to Color.White
                BoxState.LATE_ONLY -> C.Yellow to Color.Black
                BoxState.NONE -> C.Grey to Color.White
            }
            Column(
                Modifier.weight(1f).background(bg, RoundedCornerShape(8.dp)).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(b.label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(b.text, color = fg, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun MemberGrid(
    members: List<Member>, responses: Map<String, Resp>, perRow: Int = 3, modifier: Modifier = Modifier,
    fixed: Set<String> = emptySet(), cellHeight: Int = 30, fontSize: Int = 12, onClick: ((Member) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        members.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { m ->
                    MemberCell(
                        m, responses[m.id],
                        Modifier.weight(1f).then(if (onClick != null) Modifier.clickable { onClick(m) } else Modifier),
                        fixed = m.id in fixed, h = cellHeight, fs = fontSize,
                    )
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun MemberCell(m: Member, r: Resp?, modifier: Modifier, fixed: Boolean = false, h: Int = 30, fs: Int = 12) {
    val (bg, fg) = when {
        m.noApp && !fixed -> C.Grey to C.TextDim
        r == Resp.ON_TIME -> C.Green to Color.White
        r == Resp.LATE -> C.Yellow to Color.Black
        r == Resp.NO -> C.Red to Color.White
        else -> C.Black to Color.White
    }
    val dashed = r == Resp.AUTO_NO || r == Resp.DISMISSED
    val mark = when (r) { Resp.AUTO_NO -> "*"; Resp.DISMISSED -> "–"; else -> "" }
    Box(
        modifier
            .height(h.dp)
            .alpha(if (m.noApp && !fixed) 0.5f else 1f)
            .background(bg, RoundedCornerShape(5.dp))
            // Tabletilla korjattu lähtijä: valkoinen reunus erottaa sen jäsenen omasta vastauksesta.
            .then(if (fixed) Modifier.border(2.dp, Color.White, RoundedCornerShape(5.dp)) else Modifier)
            .then(
                if (dashed) Modifier.drawBehind {
                    drawRoundRect(
                        C.Red, cornerRadius = CornerRadius(5.dp.toPx()),
                        style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
                    )
                } else if (r == null && !m.noApp) Modifier.border(1.dp, C.Grey, RoundedCornerShape(5.dp)) else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            m.name + mark, color = if (dashed) C.Red else fg, fontSize = fs.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Clip, textAlign = TextAlign.Center,
        )
        if (m.ku) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).size(7.dp)
                    .background(if (r == Resp.LATE) Color.Black else C.Yellow, CircleShape)
            )
        }
    }
}

/**
 * Ajastin kuluneen ajan mukaan: 0–6 min valkoinen, 6–7 min sykkii, 7–8 min sykkii isompana,
 * 8–20 min keltainen, 20 min harmaa. (Tabletin "Auto lähti" -värit lisätään vaiheessa 3.)
 */
@Composable
fun AlarmTimer(elapsedMs: Long, baseSize: Int, modifier: Modifier = Modifier, frozen: Boolean = false) {
    // frozen = auto lähti: aika ja väri pysähtyvät lähtöhetkeen, sykkiminen loppuu.
    val s = elapsedMs / 1000
    val locked = s >= 20 * 60
    val pulse = !frozen && s in 360 until 480
    val big = !frozen && s in 420 until 480
    val alpha = if (pulse) {
        val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "pulssi")
        inf.animateFloat(
            initialValue = 1f, targetValue = 0.35f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable<Float>(
                androidx.compose.animation.core.tween<Float>(500),
                androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "alpha",
        ).value
    } else 1f
    val color = when {
        locked -> C.TextDim
        s >= 480 -> C.Yellow
        else -> Color.White
    }
    Text(
        formatElapsed(elapsedMs.coerceAtMost(20L * 60 * 1000)),
        color = color, fontWeight = FontWeight.Black, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        fontSize = (if (big) baseSize * 1.3f else baseSize.toFloat()).sp,
        modifier = modifier.alpha(alpha),
    )
}

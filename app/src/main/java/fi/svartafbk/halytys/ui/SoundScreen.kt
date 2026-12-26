package fi.svartafbk.halytys.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.svartafbk.halytys.R
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.SoundMode

/** Soittaa Virve-ääntä säätimen liikuttamisen aikana valitulla voimakkuudella. */
object SoundPreview {
    private var player: MediaPlayer? = null
    private var saved = -1

    fun play(ctx: Context, percent: Int) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (saved < 0) saved = am.getStreamVolume(AudioManager.STREAM_ALARM)
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, (max * percent / 100.0).toInt().coerceIn(1, max), 0) } catch (_: Exception) {}
        if (player == null) {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                val afd = ctx.resources.openRawResourceFd(R.raw.virve)
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                prepare(); start()
            }
        }
    }

    fun stop(ctx: Context) {
        player?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        player = null
        if (saved >= 0) {
            try { ctx.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, saved, 0) } catch (_: Exception) {}
            saved = -1
        }
    }
}

@Composable
fun SoundScreen(prefs: Prefs) {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(prefs.mode) }
    DisposableEffect(Unit) { onDispose { SoundPreview.stop(ctx) } }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Äänitila", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        SoundMode.entries.forEach { m ->
            val sel = m == mode
            val color = when (m) { SoundMode.NORMAL -> C.Green; SoundMode.NIGHT -> C.Yellow; SoundMode.SILENT -> C.Red }
            Box(
                Modifier.fillMaxWidth().height(64.dp)
                    .background(if (sel) color else C.Card, RoundedCornerShape(12.dp))
                    .clickable { prefs.mode = m; mode = m; SoundPreview.stop(ctx) },
                contentAlignment = Alignment.Center,
            ) {
                val sub = when (m) { SoundMode.SILENT -> "ei ääntä"; else -> "${m.min}–${m.max} %" }
                Text(
                    "${m.title}  ($sub)", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = if (sel) (if (m == SoundMode.NIGHT) Color.Black else Color.White) else color,
                )
            }
        }
        var showGuest by remember { mutableStateOf(prefs.showGuest) }
        Row(
            Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Näytä vieraiden palokuntien hälytykset", color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = showGuest, onCheckedChange = { showGuest = it; prefs.showGuest = it })
        }
        var minutes by remember { mutableStateOf(prefs.soundMinutes) }
        Column(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("Hälytysäänen kesto: $minutes min", color = Color.White, fontSize = 16.sp)
            androidx.compose.material3.Slider(
                value = minutes.toFloat(), valueRange = 1f..10f, steps = 8,
                onValueChange = { minutes = it.toInt(); prefs.soundMinutes = minutes },
            )
            Text("Ääni loppuu aiemmin, kun vastaat.", color = C.TextDim, fontSize = 13.sp)
        }
        if (mode != SoundMode.SILENT) {
            var vol by remember(mode) { mutableFloatStateOf(prefs.volume(mode).toFloat()) }
            Text("Voimakkuus (${mode.title}): ${vol.toInt()} %", color = Color.White, fontSize = 17.sp)
            Slider(
                value = vol,
                onValueChange = { vol = it; SoundPreview.play(ctx, it.toInt()) },
                onValueChangeFinished = { prefs.setVolume(mode, vol.toInt()) },
                valueRange = mode.min.toFloat()..mode.max.toFloat(),
                colors = SliderDefaults.colors(thumbColor = C.Red, activeTrackColor = C.Red),
            )
            Text(
                "Ääni soi säätäessä. Voimakkuus ei riipu puhelimen omasta äänenvoimakkuudesta.",
                color = C.TextDim, fontSize = 14.sp,
            )
            Box(
                Modifier.fillMaxWidth().height(48.dp).background(C.Card, RoundedCornerShape(10.dp))
                    .clickable { SoundPreview.stop(ctx) },
                contentAlignment = Alignment.Center,
            ) { Text("Lopeta ääni", color = Color.White) }
        } else {
            Text(
                "Äänetön: hälytysruutu avautuu, mutta ääntä ei soi. Muista vaihtaa takaisin.",
                color = C.TextDim, fontSize = 15.sp,
            )
        }
    }
}

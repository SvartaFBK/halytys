package fi.svartafbk.halytys.ui

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.svartafbk.halytys.alarm.AlarmCenter
import fi.svartafbk.halytys.alarm.LOCK_MS
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.Resp
import fi.svartafbk.halytys.data.formatElapsed
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ensimmäinen ruutu: kolme vastausnappia ja 5 sekunnin pitopainallus hiljentämiseen. */
class AlarmActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        // Ruutu on näkyvissä: varailmoitus hiljaiselle kanavalle, ettei palkki peitä ruutua.
        fi.svartafbk.halytys.alarm.AlarmService.quiet(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            // Näytön lukitusta ei pyydetä avaamaan heti: hälytys näkyy ja siihen voi vastata lukituksen päällä.
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        fi.svartafbk.halytys.data.DiagLog.log(this, "Hälytysruutu avautui")
        setContent { HalytysTheme { AlarmScreen(onDone = ::openDetails) } }
    }

    private fun openDetails() {
        val km = getSystemService(KeyguardManager::class.java)
        if (Build.VERSION.SDK_INT >= 27 && km != null && km.isKeyguardLocked) {
            // Lukitus avataan vasta nyt, ja tiedot aukeavat lukituksen avaamisen jälkeen.
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { goToDetails() }
                override fun onDismissCancelled() { fi.svartafbk.halytys.data.DiagLog.log(this@AlarmActivity, "Lukituksen avaus peruttu"); finish() }
                override fun onDismissError() { goToDetails() }
            })
        } else goToDetails()
    }

    private fun goToDetails() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

@Composable
private fun AlarmScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    AlarmCenter.version.collectAsState().value
    val alarm = AlarmCenter.current(ctx)
    val now = rememberNow()
    if (alarm == null) { LaunchedEffect(Unit) { onDone() }; return }
    val elapsed = now - alarm.startMillis
    // Auton lähdön jälkeen vastauksia ei voi enää muuttaa puhelimesta; korjaukset tehdään tabletilla.
    var departed by remember(alarm.id) { mutableStateOf(false) }
    DisposableEffect(alarm.id, alarm.isGuest) {
        val reg = if (alarm.isGuest) null else fi.svartafbk.halytys.data.Repo.listenTruck(alarm.id) { departed = it.departedAt != null }
        onDispose { reg?.remove() }
    }
    val locked = elapsed >= LOCK_MS || departed
    val holdSec = Prefs(ctx).settings.holdSeconds

    Column(
        Modifier.fillMaxSize().background(C.Bg).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().background(if (alarm.isGuest) C.Orange else C.Red, RoundedCornerShape(10.dp)).padding(12.dp)) {
            Text(
                when {
                    alarm.isGuest -> (if (alarm.fromTest) "TESTI: " else "") + "${alarm.guest.uppercase()} HÄLYTTÄÄ"
                    alarm.fromTest -> "TESTIHÄLYTYS"
                    else -> "HÄLYTYS"
                },
                color = if (alarm.isGuest) Color.Black else Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Text("${alarm.code}  ${alarm.urgency}", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        val name = fi.svartafbk.halytys.data.codeName(alarm.code)
        if (name.isNotEmpty()) Text(name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(alarm.address, color = Color.White, fontSize = 20.sp)
        Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) {
            AlarmTimer(elapsed, 64)
        }
        Spacer(Modifier.weight(1f))
        if (alarm.isGuest) {
            Text(
                "Vieraan palokunnan hälytys. Vastauksia ei välitetä meidän sovellukseen.",
                color = C.TextDim, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
            BigButton("KUITTAA", C.Orange, Color.Black, true) { AlarmCenter.acknowledgeGuest(ctx); onDone() }
            return@Column
        }
        BigButton("TULOSSA (8 min)", C.Green, Color.White, !locked) { AlarmCenter.respond(ctx, Resp.ON_TIME); onDone() }
        BigButton("TULOSSA (yli 8 min)", C.Yellow, Color.Black, !locked) { AlarmCenter.respond(ctx, Resp.LATE); onDone() }
        BigButton("EI PÄÄSE", C.Red, Color.White, !locked) { AlarmCenter.respond(ctx, Resp.NO); onDone() }
        if (locked) {
            Text(if (departed) "Auto on lähtenyt, vastauksia ei voi enää muuttaa." else "Vastausaika (20 min) on päättynyt.", color = C.TextDim, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            BigButton("SULJE", C.Grey, Color.White, true) { onDone() }
        } else {
            HoldToSilence(holdSec) { AlarmCenter.dismiss(ctx); onDone() }
        }
    }
}

@Composable
private fun BigButton(text: String, bg: Color, fg: Color, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(72.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = bg, contentColor = fg,
            disabledContainerColor = C.Grey, disabledContentColor = C.TextDim,
        ),
    ) { Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun HoldToSilence(seconds: Int, onDone: () -> Unit) {
    var progress by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    Box(
        Modifier.fillMaxWidth().height(56.dp)
            .background(C.Card, RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    job?.cancel()
                    job = scope.launch {
                        val start = System.currentTimeMillis()
                        while (progress < 1f) {
                            progress = ((System.currentTimeMillis() - start) / (seconds * 1000f)).coerceAtMost(1f)
                            delay(30)
                        }
                        onDone()
                    }
                    tryAwaitRelease()
                    if (progress < 1f) { job?.cancel(); progress = 0f }
                })
            },
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(C.Grey, RoundedCornerShape(12.dp)))
        Text(
            "Pidä pohjassa $seconds s: hiljennä, en tule",
            color = C.TextDim, fontSize = 15.sp, modifier = Modifier.align(Alignment.Center),
        )
    }
}

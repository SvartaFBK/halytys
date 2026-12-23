package fi.svartafbk.halytys.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import fi.svartafbk.halytys.R
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.SoundMode

/** Kotinäytön widget: Normaali / Yö / Äänetön. Valittu tila näkyy värillisenä. */
class ModeWidget : AppWidgetProvider() {
    companion object {
        private const val ACTION = "fi.svartafbk.halytys.SET_MODE"

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ModeWidget::class.java))
            if (ids.isNotEmpty()) ids.forEach { mgr.updateAppWidget(it, views(ctx)) }
        }

        private fun views(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_mode)
            val cur = Prefs(ctx).mode
            val items = listOf(
                Triple(R.id.btn_normal, SoundMode.NORMAL, R.drawable.w_green),
                Triple(R.id.btn_night, SoundMode.NIGHT, R.drawable.w_yellow),
                Triple(R.id.btn_silent, SoundMode.SILENT, R.drawable.w_red),
            )
            items.forEachIndexed { i, (id, m, bg) ->
                val sel = m == cur
                v.setInt(id, "setBackgroundResource", if (sel) bg else R.drawable.w_off)
                v.setTextColor(id, if (sel && m == SoundMode.NIGHT) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
                val intent = Intent(ctx, ModeWidget::class.java).setAction(ACTION).putExtra("mode", m.name)
                v.setOnClickPendingIntent(
                    id, PendingIntent.getBroadcast(ctx, 10 + i, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                )
            }
            // Logo avaa sovelluksen.
            val open = Intent(ctx, fi.svartafbk.halytys.ui.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            v.setOnClickPendingIntent(
                R.id.btn_logo,
                PendingIntent.getActivity(ctx, 30, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            return v
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { mgr.updateAppWidget(it, views(ctx)) }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION) {
            val m = SoundMode.entries.firstOrNull { it.name == intent.getStringExtra("mode") } ?: return
            Prefs(ctx).mode = m // päivittää myös widgetin
        } else super.onReceive(ctx, intent)
    }
}

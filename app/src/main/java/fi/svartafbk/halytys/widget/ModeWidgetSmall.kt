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

/** Yhden ruudun widget: painallus vaihtaa tilaa Normaali → Yö → Äänetön → Normaali. */
class ModeWidgetSmall : AppWidgetProvider() {
    companion object {
        private const val ACTION = "fi.svartafbk.halytys.NEXT_MODE"

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ModeWidgetSmall::class.java))
            ids.forEach { mgr.updateAppWidget(it, views(ctx)) }
        }

        private fun views(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_small)
            val m = Prefs(ctx).mode
            val bg = when (m) {
                SoundMode.NORMAL -> R.drawable.w_green
                SoundMode.NIGHT -> R.drawable.w_yellow
                SoundMode.SILENT -> R.drawable.w_red
            }
            v.setInt(R.id.small_root, "setBackgroundResource", bg)
            v.setTextViewText(R.id.small_label, m.title.uppercase())
            v.setTextColor(R.id.small_label, if (m == SoundMode.NIGHT) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            val i = Intent(ctx, ModeWidgetSmall::class.java).setAction(ACTION)
            v.setOnClickPendingIntent(
                R.id.small_root,
                PendingIntent.getBroadcast(ctx, 20, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            return v
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { mgr.updateAppWidget(it, views(ctx)) }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION) {
            val p = Prefs(ctx)
            val all = SoundMode.entries
            p.mode = all[(all.indexOf(p.mode) + 1) % all.size] // päivittää kaikki widgetit
        } else super.onReceive(ctx, intent)
    }
}

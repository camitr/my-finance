package io.github.camitr.myfinance

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import java.time.LocalDate
import java.time.YearMonth
import kotlin.concurrent.thread

/** The 1 x 1 home-screen widget: a + button with this month's spending in short form. */
class SmallWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        thread {
            try {
                Palette.restore(context)
                val db = Db(context.applicationContext)
                val data = try { db.load() } finally { db.close() }
                manager.updateAppWidget(ids, views(context, data))
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ADD = "io.github.camitr.myfinance.ADD"

        fun component(context: Context) = ComponentName(context, SmallWidget::class.java)

        /** Redraws every placed widget. */
        fun update(context: Context, data: Snapshot) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (manager.getAppWidgetIds(component(context)).isNotEmpty()) {
                manager.updateAppWidget(component(context), views(context, data))
            }
        }

        fun views(context: Context, data: Snapshot, today: LocalDate = LocalDate.now()): RemoteViews {
            val spent = total(data.month(YearMonth.from(today)), Kind.EXPENSE)
            return RemoteViews(context.packageName, R.layout.widget_small).apply {
                setTextViewText(R.id.widget_caption,
                    if (Settings(context).widgetAmounts) "₹" + compact(spent) else context.getString(R.string.add))
                setTextColor(R.id.widget_caption, Palette.text.toArgb())
                setInt(R.id.widget_surface, "setColorFilter", Palette.background.toArgb())
                setInt(R.id.widget_add_circle, "setColorFilter", Palette.accent.toArgb())
                setInt(R.id.widget_add_icon, "setColorFilter", Palette.theme.onAccent.toArgb())
                setOnClickPendingIntent(R.id.widget, add(context))
            }
        }

        private fun add(context: Context) = PendingIntent.getActivity(context, 0,
            Intent(ADD).setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

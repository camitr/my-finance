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
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

/** Home-screen widget: spending this month and today, and a button for a new entry. */
class Widget : AppWidgetProvider() {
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

        fun component(context: Context) = ComponentName(context, Widget::class.java)

        /** Redraws every placed widget. */
        fun update(context: Context, data: Snapshot) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (manager.getAppWidgetIds(component(context)).isNotEmpty()) {
                manager.updateAppWidget(component(context), views(context, data))
            }
        }

        fun views(context: Context, data: Snapshot, today: LocalDate = LocalDate.now()): RemoteViews {
            val month = data.month(YearMonth.from(today))
            val name = today.format(DateTimeFormatter.ofPattern("MMMM"))
            val shown = Settings(context).widgetAmounts
            val spentToday = total(month.filter { it.date() == today }, Kind.EXPENSE)
            return RemoteViews(context.packageName, R.layout.widget).apply {
                setTextViewText(R.id.widget_amount, if (shown) "₹" + rupees(total(month, Kind.EXPENSE)) else "My Finance")
                setTextViewText(R.id.widget_caption, if (shown) "Spent in $name  ·  Today ₹${rupees(spentToday)}" else "Tap to open, or add an entry")
                setTextColor(R.id.widget_amount, Palette.text.toArgb())
                setTextColor(R.id.widget_caption, Palette.muted.toArgb())
                setInt(R.id.widget_surface, "setColorFilter", Palette.background.toArgb())
                setInt(R.id.widget_add_circle, "setColorFilter", Palette.accent.toArgb())
                setInt(R.id.widget_add_icon, "setColorFilter", Palette.theme.onAccent.toArgb())
                setOnClickPendingIntent(R.id.widget, open(context, Intent.ACTION_MAIN))
                setOnClickPendingIntent(R.id.widget_add, open(context, ADD))
            }
        }

        private fun open(context: Context, action: String) = PendingIntent.getActivity(context, 0,
            Intent(action).setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

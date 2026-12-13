package com.walksim.app.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.walksim.app.R
import com.walksim.app.WalkSimApp

class TrackingWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        fun updateAll(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(context, TrackingWidgetProvider::class.java))
                if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
            }
        }

        private fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val container = (context.applicationContext as? WalkSimApp)?.container
            val active = container != null &&
                !container.settings.current.trackingPaused &&
                container.tracking.running.value
            val intent = Intent(context, WidgetToggleActivity::class.java)
            val pending = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val layout = if (active) R.layout.widget_tracking_on else R.layout.widget_tracking_off
            for (id in ids) {
                val views = RemoteViews(context.packageName, layout).apply {
                    setOnClickPendingIntent(R.id.widget_root, pending)
                }
                manager.updateAppWidget(id, views)
            }
        }
    }
}

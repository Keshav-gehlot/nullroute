package io.github.keshavgehlot.nullroute.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.keshavgehlot.nullroute.NullRouteApp
import io.github.keshavgehlot.nullroute.R
import io.github.keshavgehlot.nullroute.VpnState
import io.github.keshavgehlot.nullroute.ui.MainActivity
import io.github.keshavgehlot.nullroute.vpn.NullRouteVpnService
import java.text.NumberFormat

/**
 * Home-screen widget: today's block count and an on/off button.
 * Plain RemoteViews (no Glance) so it adds no dependency; colours follow the
 * wallpaper on Android 12+ through system_accent tokens in values-v31.
 */
class StatusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, render(context)) }
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StatusWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, render(context))
        }

        private fun render(context: Context): RemoteViews {
            val app = NullRouteApp.from(context)
            val running = app.vpnState.value == VpnState.Running
            val busy = app.vpnState.value == VpnState.Starting
            val views = RemoteViews(context.packageName, R.layout.widget_status)
            views.setTextViewText(R.id.widget_count, NumberFormat.getIntegerInstance().format(app.settings.blockedToday()))
            views.setTextViewText(
                R.id.widget_status,
                context.getString(
                    when {
                        running -> R.string.widget_on
                        busy -> R.string.widget_starting
                        else -> R.string.widget_off
                    },
                ),
            )
            views.setImageViewResource(R.id.widget_dot, if (running) R.drawable.widget_dot_on else R.drawable.widget_dot_off)
            views.setTextViewText(R.id.widget_toggle, context.getString(if (running || busy) R.string.action_turn_off else R.string.widget_turn_on))
            views.setInt(R.id.widget_toggle, "setBackgroundResource", if (running || busy) R.drawable.widget_button_outline else R.drawable.widget_button)
            views.setTextColor(R.id.widget_toggle, context.getColor(if (running || busy) R.color.widget_on_surface else R.color.widget_on_accent))

            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            val toggle = if (running || busy) {
                // The VPN service is already a foreground service, so it can take the stop intent.
                PendingIntent.getService(context, 1, NullRouteVpnService.stopIntent(context), PendingIntent.FLAG_IMMUTABLE)
            } else {
                // Starting may need the VPN consent dialog, which only an activity can show.
                PendingIntent.getActivity(
                    context, 2,
                    Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_REQUEST_START, true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
            views.setOnClickPendingIntent(R.id.widget_toggle, toggle)
            return views
        }
    }
}

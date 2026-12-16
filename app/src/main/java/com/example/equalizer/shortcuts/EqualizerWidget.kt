package com.example.equalizer.shortcuts

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import com.example.equalizer.EqualizerApp
import com.example.equalizer.R

/** Home screen widget: one tap switches the equalizer on or off. */
class EqualizerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            val repository = (context.applicationContext as EqualizerApp).repository
            MasterSwitch.set(context, !repository.settings.value.enabled)
            updateAll(context)
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private const val ACTION_TOGGLE = "com.ossbsa.eventone.action.WIDGET_TOGGLE"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, EqualizerWidget::class.java))
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val on = (context.applicationContext as EqualizerApp).repository.settings.value.enabled
            val toggle = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, EqualizerWidget::class.java).setAction(ACTION_TOGGLE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val views = RemoteViews(context.packageName, R.layout.widget_equalizer).apply {
                setOnClickPendingIntent(R.id.widget_root, toggle)
                setTextViewText(
                    R.id.widget_state,
                    context.getString(if (on) R.string.master_on else R.string.master_off),
                )
                setInt(
                    R.id.widget_root,
                    "setBackgroundResource",
                    if (on) R.drawable.widget_background_on else R.drawable.widget_background,
                )
                val textColor = if (on) R.color.widget_on_text else R.color.widget_text
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Resolved by the launcher, so the Material You colors follow its light or
                    // dark mode even when that changes after the last update.
                    setColorStateList(R.id.widget_title, "setTextColor", textColor)
                    setColorStateList(R.id.widget_state, "setTextColor", textColor)
                    setColorStateList(R.id.widget_icon, "setImageTintList", textColor)
                } else {
                    val text = context.getColor(textColor)
                    setTextColor(R.id.widget_title, text)
                    setTextColor(R.id.widget_state, text)
                    setInt(R.id.widget_icon, "setColorFilter", text)
                }
                setContentDescription(
                    R.id.widget_root,
                    context.getString(R.string.master_switch),
                )
            }
            manager.updateAppWidget(ids, views)
        }
    }
}

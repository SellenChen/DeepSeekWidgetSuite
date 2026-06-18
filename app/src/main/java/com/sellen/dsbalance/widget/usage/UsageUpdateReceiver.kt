package com.sellen.dsbalance.widget.usage

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import com.sellen.dsbalance.data.DeepSeekApiService
import com.sellen.dsbalance.data.PreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class UsageUpdateReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onReceive(context: Context, intent: Intent) {
        Log.d(TAG, "onReceive: ${intent.action}")
        val widget = UsageWidget()

        when (intent.action) {
            ACTION_ALARM_REFRESH -> {
                scope.launch {
                    val prefs = PreferencesManager(context)
                    val apiKey = prefs.apiKey
                    val platformCookie = prefs.platformCookie

                    if (!apiKey.isNullOrBlank() && !platformCookie.isNullOrBlank()) {
                        try {
                            val platformToken = prefs.platformToken
                            DeepSeekApiService.fetchUsage(platformCookie, platformToken)
                        } catch (_: Exception) {}
                    }

                    val appWidgetManager = AppWidgetManager.getInstance(context)
                    val widgetIds = appWidgetManager.getAppWidgetIds(
                        ComponentName(context, UsageWidget::class.java)
                    )
                    for (widgetId in widgetIds) {
                        val tab = widget.getCurrentTab(context, widgetId)
                        widget.updateWidget(context, appWidgetManager, widgetId, tab)
                    }

                    widget.scheduleAlarmIfNeeded(context)
                }
            }
            Intent.ACTION_BOOT_COMPLETED -> {
                val prefs = PreferencesManager(context)
                if (!prefs.apiKey.isNullOrBlank() && !prefs.platformCookie.isNullOrBlank()) {
                    widget.scheduleAlarmIfNeeded(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_ALARM_REFRESH = "com.sellen.dsbalance.ACTION_USAGE_ALARM"
        private const val TAG = "DeepSeekUsage"
    }
}

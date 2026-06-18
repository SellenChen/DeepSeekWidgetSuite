package com.sellen.dsbalance.widget.balance

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.sellen.dsbalance.data.DeepSeekApiService
import com.sellen.dsbalance.data.PreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BalanceUpdateReceiver : BroadcastReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onReceive(context: Context, intent: Intent) {
        Log.d(TAG, "onReceive: ${intent.action}")
        val widget = BalanceWidget()

        when (intent.action) {
            ACTION_ALARM_REFRESH -> {
                scope.launch {
                    val prefs = PreferencesManager(context)
                    val apiKey = prefs.apiKey

                    if (!apiKey.isNullOrBlank()) {
                        try {
                            val response = DeepSeekApiService.fetchBalance(apiKey)
                            prefs.cachedBalance = response
                            prefs.lastUpdateTime = System.currentTimeMillis()
                        } catch (_: Exception) {}
                    }

                    val appWidgetManager = AppWidgetManager.getInstance(context)
                    val widgetIds = appWidgetManager.getAppWidgetIds(
                        android.content.ComponentName(context, BalanceWidget::class.java)
                    )
                    for (widgetId in widgetIds) {
                        widget.updateWidget(context, appWidgetManager, widgetId)
                    }

                    widget.scheduleAlarmIfNeeded(context)
                }
            }
            Intent.ACTION_BOOT_COMPLETED -> {
                val prefs = PreferencesManager(context)
                if (!prefs.apiKey.isNullOrBlank()) {
                    widget.scheduleAlarmIfNeeded(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_ALARM_REFRESH = "com.sellen.dsbalance.ACTION_BALANCE_ALARM"
        private const val TAG = "DeepSeekBalance"
    }
}

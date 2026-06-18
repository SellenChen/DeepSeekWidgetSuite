package com.sellen.dsbalance.widget.balance

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.sellen.dsbalance.MainActivity
import com.sellen.dsbalance.R
import com.sellen.dsbalance.data.DeepSeekApiService
import com.sellen.dsbalance.data.PreferencesManager
import com.sellen.dsbalance.model.BalanceResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BalanceWidget : AppWidgetProvider() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        Log.d(TAG, "onUpdate: ${appWidgetIds.size} widgets")
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onEnabled(context: Context) {
        Log.d(TAG, "onEnabled")
        scheduleAlarmIfNeeded(context)
    }

    override fun onDisabled(context: Context) {
        Log.d(TAG, "onDisabled")
        cancelAlarm(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_MANUAL_REFRESH) {
            Log.d(TAG, "Manual refresh")
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val widgetIds = appWidgetManager.getAppWidgetIds(
                android.content.ComponentName(context, BalanceWidget::class.java)
            )
            for (widgetId in widgetIds) {
                updateWidget(context, appWidgetManager, widgetId)
            }
        }
    }

    fun updateWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetId: Int
    ) {
        val prefs = PreferencesManager(context)
        val apiKey = prefs.apiKey

        if (apiKey.isNullOrBlank()) {
            val views = buildViews(context)
            views.setTextViewText(R.id.tv_balance, "¥ ---.--")
            views.setTextViewText(R.id.tv_timestamp, "请先设置 API Key")
            applyClicks(context, views, widgetId)
            appWidgetManager.updateAppWidget(widgetId, views)
            return
        }

        val views = buildViews(context)
        views.setTextViewText(R.id.tv_balance, "¥ ---.--")
        views.setTextViewText(R.id.tv_timestamp, "加载中…")
        applyClicks(context, views, widgetId)
        appWidgetManager.updateAppWidget(widgetId, views)

        scope.launch {
            try {
                val response = DeepSeekApiService.fetchBalance(apiKey)
                prefs.cachedBalance = response
                prefs.lastUpdateTime = System.currentTimeMillis()
                prefs.isKeyVerified = true
                showBalance(context, appWidgetManager, widgetId, response, prefs.lastUpdateTime)
            } catch (e: Exception) {
                Log.e(TAG, "Fetch failed", e)
                val cached = prefs.cachedBalance
                if (cached != null) {
                    showBalance(context, appWidgetManager, widgetId, cached, prefs.lastUpdateTime)
                } else {
                    val errViews = buildViews(context)
                    errViews.setTextViewText(R.id.tv_balance, "¥ ---.--")
                    errViews.setTextViewText(R.id.tv_timestamp, "网络错误")
                    applyClicks(context, errViews, widgetId)
                    appWidgetManager.updateAppWidget(widgetId, errViews)
                }
            }
        }
    }

    private fun showBalance(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetId: Int,
        response: BalanceResponse,
        lastUpdateTime: Long
    ) {
        val views = buildViews(context)

        val cnyBalance = response.balance_infos.firstOrNull { it.currency == "CNY" }
        if (cnyBalance != null) {
            val amount = try {
                cnyBalance.total_balance.toDouble()
            } catch (e: NumberFormatException) {
                0.0
            }

            views.setTextViewText(R.id.tv_balance, String.format(Locale("en", "US"), "¥ %.2f", amount))

            val balanceColor = when {
                amount >= 10.0 -> context.getColor(R.color.status_green)
                amount >= 1.0 -> context.getColor(R.color.status_orange)
                else -> context.getColor(R.color.status_red)
            }
            views.setTextColor(R.id.tv_balance, balanceColor)
        }

        views.setTextViewText(
            R.id.tv_timestamp,
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(lastUpdateTime))
        )

        applyClicks(context, views, widgetId)
        appWidgetManager.updateAppWidget(widgetId, views)
    }

    private fun buildViews(context: Context): RemoteViews {
        return RemoteViews(context.packageName, R.layout.widget_balance)
    }

    private fun applyClicks(context: Context, views: RemoteViews, widgetId: Int) {
        views.setOnClickPendingIntent(
            R.id.iv_settings,
            PendingIntent.getActivity(
                context, widgetId + 1000,
                Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        views.setOnClickPendingIntent(
            R.id.iv_refresh,
            PendingIntent.getBroadcast(
                context, widgetId + 2000,
                Intent(context, BalanceWidget::class.java).apply { action = ACTION_MANUAL_REFRESH },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    fun scheduleAlarmIfNeeded(context: Context) {
        val prefs = PreferencesManager(context)
        if (prefs.apiKey.isNullOrBlank()) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, BalanceUpdateReceiver::class.java).apply { action = BalanceUpdateReceiver.ACTION_ALARM_REFRESH },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        alarmManager.cancel(pendingIntent)

        val interval = prefs.refreshIntervalMs
        val triggerTime = System.currentTimeMillis() + interval

        try {
            alarmManager.setRepeating(
                AlarmManager.RTC_WAKEUP, triggerTime, interval, pendingIntent
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm not allowed, using inexact", e)
            alarmManager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP, triggerTime, interval, pendingIntent
            )
        }
    }

    fun cancelAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(
            PendingIntent.getBroadcast(
                context, 0,
                Intent(context, BalanceUpdateReceiver::class.java).apply { action = BalanceUpdateReceiver.ACTION_ALARM_REFRESH },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    companion object {
        private const val TAG = "DeepSeekBalance"
        const val ACTION_MANUAL_REFRESH = "com.sellen.dsbalance.ACTION_BALANCE_REFRESH"
        const val TOP_UP_URL = "https://platform.deepseek.com/top_up"
    }
}

package com.sellen.dsbalance.widget.usage

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.widget.RemoteViews
import com.sellen.dsbalance.MainActivity
import com.sellen.dsbalance.R
import com.sellen.dsbalance.data.PreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UsageWidget : AppWidgetProvider() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        Log.d(TAG, "onUpdate: ${appWidgetIds.size} widgets")
        for (widgetId in appWidgetIds) {
            val tab = getCurrentTab(context, widgetId)
            updateWidget(context, appWidgetManager, widgetId, tab)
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
        val action = intent.action ?: return
        val widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, -1)
        if (widgetId < 0) return

        Log.d(TAG, "onReceive: $action widget=$widgetId")

        val appWidgetManager = AppWidgetManager.getInstance(context)

        when (action) {
            ACTION_TAB_DAY -> {
                setCurrentTab(context, widgetId, TAB_DAY)
                updateWidget(context, appWidgetManager, widgetId, TAB_DAY)
            }
            ACTION_TAB_WEEK -> {
                setCurrentTab(context, widgetId, TAB_WEEK)
                updateWidget(context, appWidgetManager, widgetId, TAB_WEEK)
            }
            ACTION_TAB_MONTH -> {
                setCurrentTab(context, widgetId, TAB_MONTH)
                updateWidget(context, appWidgetManager, widgetId, TAB_MONTH)
            }
            ACTION_MANUAL_REFRESH -> {
                val tab = getCurrentTab(context, widgetId)
                updateWidget(context, appWidgetManager, widgetId, tab)
            }
        }
    }

    fun updateWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetId: Int,
        tab: Int
    ) {
        val prefs = PreferencesManager(context)
        val apiKey = prefs.apiKey
        val platformCookie = prefs.platformCookie

        if (apiKey.isNullOrBlank()) {
            val views = buildViews(context)
            views.setTextViewText(R.id.tv_usage_summary, "请先设置 API Key")
            views.setTextViewText(R.id.tv_usage_flash, "")
            views.setTextViewText(R.id.tv_usage_pro, "")
            applyClicks(context, views, widgetId)
            appWidgetManager.updateAppWidget(widgetId, views)
            return
        }

        if (platformCookie.isNullOrBlank()) {
            val views = buildViews(context)
            views.setTextViewText(R.id.tv_usage_summary, "请先登录平台")
            views.setTextViewText(R.id.tv_usage_flash, "")
            views.setTextViewText(R.id.tv_usage_pro, "")
            applyClicks(context, views, widgetId)
            appWidgetManager.updateAppWidget(widgetId, views)
            return
        }

        val views = buildViews(context)
        applyClicks(context, views, widgetId)
        setTabActive(context, views, tab)
        views.setTextViewText(R.id.tv_usage_summary, "加载中…")
        views.setTextViewText(R.id.tv_usage_flash, "")
        views.setTextViewText(R.id.tv_usage_pro, "")
        appWidgetManager.updateAppWidget(widgetId, views)

        scope.launch {
            try {
                val data = UsageDataProvider.fetchUsageData(prefs)
                if (data != null) {
                    showUsageData(context, appWidgetManager, widgetId, data, tab)
                } else {
                    showError(context, appWidgetManager, widgetId, "暂无数据")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Fetch usage failed", e)
                showError(context, appWidgetManager, widgetId, "${e.message?.take(200) ?: "unknown"}")
            }
        }
    }

    private suspend fun showUsageData(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetId: Int,
        data: UsageData,
        tab: Int
    ) = withContext(Dispatchers.Main) {
        val views = buildViews(context)
        applyClicks(context, views, widgetId)
        setTabActive(context, views, tab)

        val flashColor = 0xFF00B894.toInt()
        val proColor = 0xFF6C5CE7.toInt()
        val legendSize = dpToPx(context, 10)

        when (tab) {
            TAB_DAY -> {
                val s = data.todaySummary
                val total = data.daily.sumOf { it.cost }
                val flashTotal = data.daily.sumOf { it.flashTokens }
                val proTotal = data.daily.sumOf { it.proTokens }
                views.setTextViewText(
                    R.id.tv_usage_summary,
                    String.format(Locale.ENGLISH, "今日 \u00A5%.2f", s.cost)
                )
                views.setTextViewText(
                    R.id.tv_usage_flash,
                    "Flash %s Tokens".format(formatTokens(flashTotal))
                )
                views.setTextViewText(
                    R.id.tv_usage_pro,
                    "Pro %s Tokens".format(formatTokens(proTotal))
                )

                val chart = withContext(Dispatchers.Default) {
                    UsageChartRenderer.renderDailyChart(data.daily)
                }
                views.setImageViewBitmap(R.id.iv_chart, chart)
            }
            TAB_WEEK -> {
                val total = data.last5Weeks.sumOf { it.cost }
                val flashTotal = data.last5Weeks.sumOf { it.flashTokens }
                val proTotal = data.last5Weeks.sumOf { it.proTokens }
                views.setTextViewText(
                    R.id.tv_usage_summary,
                    String.format(Locale.ENGLISH, "本周 \u00A5%.2f", total)
                )
                views.setTextViewText(
                    R.id.tv_usage_flash,
                    "Flash %s Tokens".format(formatTokens(flashTotal))
                )
                views.setTextViewText(
                    R.id.tv_usage_pro,
                    "Pro %s Tokens".format(formatTokens(proTotal))
                )

                val chart = withContext(Dispatchers.Default) {
                    UsageChartRenderer.renderWeeklyChart(data.last5Weeks)
                }
                views.setImageViewBitmap(R.id.iv_chart, chart)
            }
            TAB_MONTH -> {
                val s = data.monthly
                views.setTextViewText(
                    R.id.tv_usage_summary,
                    String.format(Locale.ENGLISH, "本月 \u00A5%.2f", s.cost)
                )
                views.setTextViewText(
                    R.id.tv_usage_flash,
                    "Flash %s Tokens".format(formatTokens(s.flashTokens))
                )
                views.setTextViewText(
                    R.id.tv_usage_pro,
                    "Pro %s Tokens".format(formatTokens(s.proTokens))
                )

                val chart = withContext(Dispatchers.Default) {
                    UsageChartRenderer.renderMonthlyChart(data.yearMonths)
                }
                views.setImageViewBitmap(R.id.iv_chart, chart)
            }
        }

        views.setImageViewBitmap(R.id.iv_legend_flash, createLegendBitmap(flashColor, legendSize))
        views.setImageViewBitmap(R.id.iv_legend_pro, createLegendBitmap(proColor, legendSize))

        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        views.setTextViewText(R.id.tv_usage_timestamp, timeFormat.format(Date()))

        appWidgetManager.updateAppWidget(widgetId, views)
    }

    private fun showError(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetId: Int,
        msg: String
    ) {
        val views = buildViews(context)
        views.setTextViewText(R.id.tv_usage_summary, msg.take(50))
        views.setTextViewText(R.id.tv_usage_flash, msg.drop(50).take(100))
        views.setTextViewText(R.id.tv_usage_pro, "")
        applyClicks(context, views, widgetId)
        appWidgetManager.updateAppWidget(widgetId, views)
    }

    private fun buildViews(context: Context): RemoteViews {
        return RemoteViews(context.packageName, R.layout.widget_usage)
    }

    private fun applyClicks(context: Context, views: RemoteViews, widgetId: Int) {
        views.setOnClickPendingIntent(
            R.id.iv_settings_usage,
            PendingIntent.getActivity(
                context, widgetId + 1000,
                Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        views.setOnClickPendingIntent(
            R.id.btn_day,
            buildTabIntent(context, widgetId, ACTION_TAB_DAY)
        )
        views.setOnClickPendingIntent(
            R.id.btn_week,
            buildTabIntent(context, widgetId, ACTION_TAB_WEEK)
        )
        views.setOnClickPendingIntent(
            R.id.btn_month,
            buildTabIntent(context, widgetId, ACTION_TAB_MONTH)
        )

        views.setOnClickPendingIntent(
            R.id.iv_refresh_usage,
            buildTabIntent(context, widgetId, ACTION_MANUAL_REFRESH)
        )
    }

    private fun buildTabIntent(context: Context, widgetId: Int, action: String): PendingIntent {
        val intent = Intent(context, UsageWidget::class.java).apply {
            this.action = action
            putExtra(EXTRA_WIDGET_ID, widgetId)
        }
        return PendingIntent.getBroadcast(
            context, widgetId + action.hashCode(),
            intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun setTabActive(context: Context, views: RemoteViews, tab: Int) {
        val activeColor = context.getColor(R.color.status_green)
        val inactiveColor = context.getColor(R.color.text_timestamp)

        views.setTextColor(R.id.btn_day, if (tab == TAB_DAY) activeColor else inactiveColor)
        views.setTextColor(R.id.btn_week, if (tab == TAB_WEEK) activeColor else inactiveColor)
        views.setTextColor(R.id.btn_month, if (tab == TAB_MONTH) activeColor else inactiveColor)
    }

    fun getCurrentTab(context: Context, widgetId: Int): Int {
        val prefs = context.getSharedPreferences(PREFS_TAB, Context.MODE_PRIVATE)
        return prefs.getInt("tab_$widgetId", TAB_DAY)
    }

    private fun setCurrentTab(context: Context, widgetId: Int, tab: Int) {
        context.getSharedPreferences(PREFS_TAB, Context.MODE_PRIVATE)
            .edit().putInt("tab_$widgetId", tab).apply()
    }

    private fun formatTokens(tokens: Long): String {
        return when {
            tokens >= 1_000_000 -> String.format(Locale.ENGLISH, "%.1fM", tokens / 1_000_000.0)
            tokens >= 1_000 -> String.format(Locale.ENGLISH, "%.1fK", tokens / 1_000.0)
            else -> "%,d".format(tokens)
        }
    }

    private fun createLegendBitmap(color: Int, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), 3f, 3f, paint)
        return bitmap
    }

    private fun dpToPx(context: Context, dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }

    fun scheduleAlarmIfNeeded(context: Context) {
        val prefs = PreferencesManager(context)
        if (prefs.apiKey.isNullOrBlank() || prefs.platformCookie.isNullOrBlank()) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = PendingIntent.getBroadcast(
            context, 100,
            Intent(context, UsageUpdateReceiver::class.java).apply {
                action = UsageUpdateReceiver.ACTION_ALARM_REFRESH
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        alarmManager.cancel(pendingIntent)

        val interval = prefs.usageRefreshIntervalMs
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
                context, 100,
                Intent(context, UsageUpdateReceiver::class.java).apply {
                    action = UsageUpdateReceiver.ACTION_ALARM_REFRESH
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    companion object {
        private const val TAG = "DeepSeekUsage"
        private const val PREFS_TAB = "usage_widget_tabs"
        private const val EXTRA_WIDGET_ID = "widget_id"

        const val ACTION_TAB_DAY = "com.sellen.dsbalance.USAGE_TAB_DAY"
        const val ACTION_TAB_WEEK = "com.sellen.dsbalance.USAGE_TAB_WEEK"
        const val ACTION_TAB_MONTH = "com.sellen.dsbalance.USAGE_TAB_MONTH"
        const val ACTION_MANUAL_REFRESH = "com.sellen.dsbalance.USAGE_REFRESH"

        const val TAB_DAY = 0
        const val TAB_WEEK = 1
        const val TAB_MONTH = 2
    }
}

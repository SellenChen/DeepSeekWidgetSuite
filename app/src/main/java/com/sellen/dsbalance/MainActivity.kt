package com.sellen.dsbalance

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.sellen.dsbalance.data.DeepSeekApiService
import com.sellen.dsbalance.data.PreferencesManager
import com.sellen.dsbalance.widget.balance.BalanceWidget
import com.sellen.dsbalance.widget.usage.UsageWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PreferencesManager
    private lateinit var etApiKey: TextInputEditText
    private lateinit var btnVerify: MaterialButton
    private lateinit var btnTopUp: MaterialButton
    private lateinit var spinnerBalanceInterval: android.widget.Spinner
    private lateinit var spinnerUsageInterval: android.widget.Spinner
    private lateinit var cardBalance: MaterialCardView
    private lateinit var tvBalancePreview: TextView
    private lateinit var tvBalanceStatus: TextView
    private lateinit var cardUsageSection: MaterialCardView
    private lateinit var tvAccountStatus: TextView
    private lateinit var btnAccountAction: MaterialButton

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PreferencesManager(this)

        etApiKey = findViewById(R.id.et_api_key)
        btnVerify = findViewById(R.id.btn_verify)
        btnTopUp = findViewById(R.id.btn_top_up)
        spinnerBalanceInterval = findViewById(R.id.spinner_balance_interval)
        spinnerUsageInterval = findViewById(R.id.spinner_usage_interval)
        cardBalance = findViewById(R.id.card_balance)
        tvBalancePreview = findViewById(R.id.tv_balance_preview)
        tvBalanceStatus = findViewById(R.id.tv_balance_status)
        cardUsageSection = findViewById(R.id.card_usage_section)
        tvAccountStatus = findViewById(R.id.tv_account_status)
        btnAccountAction = findViewById(R.id.btn_account_action)

        setupBalanceSpinner()
        setupUsageSpinner()
        setupAccountSection()
        setupTopUp()
        loadSavedState()
    }

    override fun onResume() {
        super.onResume()
        if (::prefs.isInitialized) {
            updateAccountSection()
        }
    }

    // ===== 账户区 =====

    private fun setupAccountSection() {
        btnAccountAction.setOnClickListener {
            startActivity(Intent(this, PlatformLoginActivity::class.java))
        }
        updateAccountSection()
    }

    private fun updateAccountSection() {
        val hasCookie = !prefs.platformCookie.isNullOrBlank()
        if (hasCookie) {
            tvAccountStatus.text = "已登录"
            tvAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.status_green))
            btnAccountAction.text = "切换账户"
            cardUsageSection.visibility = View.VISIBLE
        } else {
            tvAccountStatus.text = "未登录"
            tvAccountStatus.setTextColor(ContextCompat.getColor(this, R.color.text_timestamp))
            btnAccountAction.text = "登录平台"
            cardUsageSection.visibility = View.GONE
        }
    }

    // ===== 充值 =====

    private fun setupTopUp() {
        btnTopUp.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TOP_UP_URL)))
        }
    }

    // ===== 余额区格子 =====

    private fun setupBalanceSpinner() {
        val intervals = resources.getStringArray(R.array.refresh_intervals)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, intervals)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spinnerBalanceInterval.adapter = adapter

        spinnerBalanceInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val intervalMs = PreferencesManager.INTERVAL_OPTIONS_MS[position]
                prefs.refreshIntervalMs = intervalMs
                prefs.refreshIntervalIndex = position

                if (prefs.isKeyVerified) {
                    val widget = BalanceWidget()
                    widget.cancelAlarm(this@MainActivity)
                    widget.scheduleAlarmIfNeeded(this@MainActivity)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupUsageSpinner() {
        val intervals = resources.getStringArray(R.array.refresh_intervals)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, intervals)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spinnerUsageInterval.adapter = adapter

        spinnerUsageInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val intervalMs = PreferencesManager.INTERVAL_OPTIONS_MS[position]
                prefs.usageRefreshIntervalMs = intervalMs
                prefs.usageRefreshIntervalIndex = position

                val widget = UsageWidget()
                widget.cancelAlarm(this@MainActivity)
                widget.scheduleAlarmIfNeeded(this@MainActivity)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun loadSavedState() {
        spinnerBalanceInterval.setSelection(prefs.refreshIntervalIndex)
        spinnerUsageInterval.setSelection(prefs.usageRefreshIntervalIndex)

        val apiKey = prefs.apiKey
        if (!apiKey.isNullOrBlank()) {
            etApiKey.setText(apiKey)
            btnVerify.text = "重新验证"

            val cached = prefs.cachedBalance
            if (cached != null && prefs.isKeyVerified) {
                showBalancePreview(cached)
            }
        }

        btnVerify.setOnClickListener {
            val key = etApiKey.text?.toString()?.trim() ?: ""
            if (key.isBlank()) {
                Snackbar.make(btnVerify, "请输入 API Key", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!key.startsWith("sk-")) {
                Snackbar.make(btnVerify, "API Key 格式应以 sk- 开头", Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            verifyAndSave(key)
        }
    }

    private fun verifyAndSave(apiKey: String) {
        btnVerify.isEnabled = false
        btnVerify.text = getString(R.string.status_verifying)
        cardBalance.visibility = View.GONE

        scope.launch {
            try {
                val response = DeepSeekApiService.fetchBalance(apiKey)

                prefs.apiKey = apiKey
                prefs.isKeyVerified = true
                prefs.cachedBalance = response
                prefs.lastUpdateTime = System.currentTimeMillis()

                btnVerify.text = "已验证 ✓"
                btnVerify.setBackgroundColor(
                    ContextCompat.getColor(this@MainActivity, R.color.status_green)
                )

                showBalancePreview(response)

                val widget = BalanceWidget()
                widget.scheduleAlarmIfNeeded(this@MainActivity)

                Snackbar.make(btnVerify, "验证成功，挂件已开始工作", Snackbar.LENGTH_SHORT).show()
            } catch (e: Exception) {
                prefs.isKeyVerified = false
                btnVerify.text = "验证失败，请重试"
                btnVerify.setBackgroundColor(
                    ContextCompat.getColor(this@MainActivity, R.color.status_red)
                )

                val msg = buildErrorMessage(e)
                Snackbar.make(btnVerify, msg, Snackbar.LENGTH_INDEFINITE)
                    .setAction("关闭") {}.show()

                android.util.Log.e("DeepSeekBalance", "Balance fetch failed", e)
            } finally {
                btnVerify.isEnabled = true
            }
        }
    }

    private fun buildErrorMessage(e: Exception): String {
        val raw = e.message ?: e.toString()
        return when {
            raw.contains("401") || raw.contains("403") ->
                getString(R.string.error_invalid_key) + "\n($raw)"
            raw.contains("Unable to resolve host") || raw.contains("UnknownHost") ->
                "DNS 解析失败，请检查网络\n($raw)"
            raw.contains("timeout") || raw.contains("Timeout") ->
                "连接超时，请检查网络\n($raw)"
            raw.contains("SSL") || raw.contains("certificate") ->
                "SSL 证书错误\n($raw)"
            else ->
                raw
        }
    }

    private fun showBalancePreview(response: com.sellen.dsbalance.model.BalanceResponse) {
        val cnyBalance = response.balance_infos.firstOrNull { it.currency == "CNY" }
        if (cnyBalance != null) {
            val amount = try {
                cnyBalance.total_balance.toDouble()
            } catch (e: NumberFormatException) {
                0.0
            }

            val balanceText = String.format(Locale.ENGLISH, "¥  %.2f", amount)
            tvBalancePreview.text = balanceText

            val (statusText, statusColor) = when {
                response.is_available && amount > 0 ->
                    Pair(getString(R.string.status_available), ContextCompat.getColor(this, R.color.status_green))
                else ->
                    Pair(getString(R.string.status_unavailable), ContextCompat.getColor(this, R.color.status_red))
            }

            tvBalanceStatus.text = statusText
            tvBalanceStatus.setTextColor(statusColor)
        }

        cardBalance.visibility = View.VISIBLE
    }

    companion object {
        private const val TOP_UP_URL = "https://platform.deepseek.com/top_up"
    }
}

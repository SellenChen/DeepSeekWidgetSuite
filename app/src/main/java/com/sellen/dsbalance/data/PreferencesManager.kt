package com.sellen.dsbalance.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.sellen.dsbalance.model.BalanceResponse
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PreferencesManager(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val securePrefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "deepseek_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val generalPrefs: SharedPreferences =
        context.getSharedPreferences("deepseek_general_prefs", Context.MODE_PRIVATE)

    var apiKey: String?
        get() = securePrefs.getString(KEY_API_KEY, null)
        set(value) = securePrefs.edit().putString(KEY_API_KEY, value).apply()

    var platformCookie: String?
        get() = securePrefs.getString(KEY_PLATFORM_COOKIE, null)
        set(value) = securePrefs.edit().putString(KEY_PLATFORM_COOKIE, value).apply()

    var platformToken: String?
        get() = securePrefs.getString(KEY_PLATFORM_TOKEN, null)
        set(value) = securePrefs.edit().putString(KEY_PLATFORM_TOKEN, value).apply()

    var isKeyVerified: Boolean
        get() = generalPrefs.getBoolean(KEY_IS_VERIFIED, false)
        set(value) = generalPrefs.edit().putBoolean(KEY_IS_VERIFIED, value).apply()

    var refreshIntervalMs: Long
        get() = generalPrefs.getLong(KEY_REFRESH_INTERVAL, DEFAULT_INTERVAL_MS)
        set(value) = generalPrefs.edit().putLong(KEY_REFRESH_INTERVAL, value).apply()

    var refreshIntervalIndex: Int
        get() = generalPrefs.getInt(KEY_REFRESH_INDEX, 0)
        set(value) = generalPrefs.edit().putInt(KEY_REFRESH_INDEX, value).apply()

    var usageRefreshIntervalMs: Long
        get() = generalPrefs.getLong(KEY_USAGE_REFRESH_INTERVAL, DEFAULT_INTERVAL_MS)
        set(value) = generalPrefs.edit().putLong(KEY_USAGE_REFRESH_INTERVAL, value).apply()

    var usageRefreshIntervalIndex: Int
        get() = generalPrefs.getInt(KEY_USAGE_REFRESH_INDEX, 0)
        set(value) = generalPrefs.edit().putInt(KEY_USAGE_REFRESH_INDEX, value).apply()

    var cachedBalance: BalanceResponse?
        get() {
            val json = generalPrefs.getString(KEY_CACHED_BALANCE, null) ?: return null
            return try {
                Json.decodeFromString(json)
            } catch (e: Exception) {
                null
            }
        }
        set(value) {
            if (value != null) {
                generalPrefs.edit().putString(KEY_CACHED_BALANCE, Json.encodeToString(value)).apply()
            } else {
                generalPrefs.edit().remove(KEY_CACHED_BALANCE).apply()
            }
        }

    var lastUpdateTime: Long
        get() = generalPrefs.getLong(KEY_LAST_UPDATE, 0)
        set(value) = generalPrefs.edit().putLong(KEY_LAST_UPDATE, value).apply()

    fun clearAll() {
        securePrefs.edit().clear().apply()
        generalPrefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_API_KEY = "api_key"
        private const val KEY_PLATFORM_COOKIE = "platform_cookie"
        private const val KEY_PLATFORM_TOKEN = "platform_token"
        private const val KEY_IS_VERIFIED = "is_verified"
        private const val KEY_REFRESH_INTERVAL = "refresh_interval"
        private const val KEY_REFRESH_INDEX = "refresh_index"
        private const val KEY_USAGE_REFRESH_INTERVAL = "usage_refresh_interval"
        private const val KEY_USAGE_REFRESH_INDEX = "usage_refresh_index"
        private const val KEY_CACHED_BALANCE = "cached_balance"
        private const val KEY_LAST_UPDATE = "last_update"

        const val DEFAULT_INTERVAL_MS = 5000L

        val INTERVAL_OPTIONS_MS = longArrayOf(
            5_000L,        // 5秒
            60_000L,       // 1分钟
            300_000L,      // 5分钟
            1_800_000L,    // 30分钟
            3_600_000L     // 1小时
        )
    }
}

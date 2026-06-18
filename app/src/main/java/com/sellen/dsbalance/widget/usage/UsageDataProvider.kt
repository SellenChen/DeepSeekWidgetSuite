package com.sellen.dsbalance.widget.usage

import com.sellen.dsbalance.data.DeepSeekApiService
import com.sellen.dsbalance.data.PreferencesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object UsageDataProvider {

    suspend fun fetchUsageData(prefs: PreferencesManager): UsageData? {
        return withContext(Dispatchers.IO) {
            val platformCookie = prefs.platformCookie ?: return@withContext null
            val platformToken = prefs.platformToken
            DeepSeekApiService.fetchUsage(platformCookie, platformToken)
        }
    }
}

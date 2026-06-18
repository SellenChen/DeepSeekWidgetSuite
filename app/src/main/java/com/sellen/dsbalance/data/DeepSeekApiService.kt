package com.sellen.dsbalance.data

import com.sellen.dsbalance.model.BalanceResponse
import com.sellen.dsbalance.widget.usage.UsageData
import com.sellen.dsbalance.widget.usage.UsagePeriod
import com.sellen.dsbalance.widget.usage.UsageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.TimeUnit

object DeepSeekApiService {

    private const val BASE_URL = "https://api.deepseek.com"
    private const val PLATFORM_URL = "https://platform.deepseek.com"
    private const val BALANCE_PATH = "/user/balance"
    private const val TAG = "DeepSeekAPI"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    private var lastResponseBody: String = ""

    suspend fun fetchBalance(apiKey: String): BalanceResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$BASE_URL$BALANCE_PATH")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()

        val response = client.newCall(request).execute()

        response.use { res ->
            val body = res.body?.string()
                ?: throw IOException("响应体为空")

            if (!res.isSuccessful) {
                throw IOException("HTTP ${res.code}: ${res.message} — $body")
            }

            try {
                json.decodeFromString<BalanceResponse>(body)
            } catch (e: Exception) {
                throw IOException("JSON 解析失败: ${e.message}", e)
            }
        }
    }

    suspend fun fetchUsage(platformCookie: String, platformToken: String?): UsageData = withContext(Dispatchers.IO) {
        validatePlatformCookie(platformCookie, platformToken)

        val now = YearMonth.now()
        val monthRange = if (now.monthValue <= 6) (1..6) else (7..12)

        val amountJsons = mutableListOf<JsonElement>()
        val costJsons = mutableListOf<JsonElement>()

        for (m in monthRange) {
            try {
                amountJsons.add(fetchPlatformJson(platformCookie, platformToken,
                    "$PLATFORM_URL/api/v0/usage/amount?month=$m&year=${now.year}"))
            } catch (_: IOException) {}
            try {
                costJsons.add(fetchPlatformJson(platformCookie, platformToken,
                    "$PLATFORM_URL/api/v0/usage/cost?month=$m&year=${now.year}"))
            } catch (_: IOException) {}
        }

        if (amountJsons.isEmpty() && costJsons.isEmpty()) {
            val m = now.monthValue
            try { amountJsons.add(fetchPlatformJson(platformCookie, platformToken,
                "$PLATFORM_URL/api/v0/usage/amount?month=$m&year=${now.year}")) } catch (_: Exception) {}
            try { costJsons.add(fetchPlatformJson(platformCookie, platformToken,
                "$PLATFORM_URL/api/v0/usage/cost?month=$m&year=${now.year}")) } catch (_: Exception) {}
            if (amountJsons.isEmpty() && costJsons.isEmpty()) throw IOException("All API calls failed")
        }

        return@withContext UsageParser.parse(amountJsons, costJsons, now)
    }

    suspend fun validatePlatformCookie(platformCookie: String, platformToken: String?) = withContext(Dispatchers.IO) {
        fetchPlatformJson(platformCookie, platformToken, "$PLATFORM_URL/api/v0/users/get_user_summary")
    }

    private fun fetchPlatformJson(platformCookie: String, platformToken: String?, url: String): JsonElement {
        val builder = Request.Builder()
            .url(url)
            .header("Cookie", platformCookie)
            .header("Accept", "*/*")
            .header("Referer", "$PLATFORM_URL/usage")
            .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36 DeepSeekWidgetSuite/1.0")
            .header("x-app-version", "1.0.0")
            .header("x-client-bundle-id", "com.deepseek.chat")
            .header("x-client-locale", "zh_CN")
            .header("x-client-platform", "web")
            .header("x-client-timezone-offset", "28800")
            .header("x-client-version", "1.0.0")
        if (!platformToken.isNullOrBlank()) {
            builder.header("Authorization", platformToken)
        }
        val request = builder.get().build()

        val response = client.newCall(request).execute()
        response.use { res ->
            val body = res.body?.string()
                ?: throw IOException("Empty response")

            if (!res.isSuccessful) {
                throw IOException("HTTP ${res.code}: ${res.message} - $body")
            }

            return try {
                lastResponseBody = body
                val result = json.parseToJsonElement(body)
                Log.d(TAG, "fetchPlatformJson OK: $url -> ${body.take(300)}")
                result
            } catch (e: Exception) {
                Log.e(TAG, "JSON parse failed for $url: ${body.take(500)}")
                throw IOException("Usage JSON parse failed: ${e.message}", e)
            }
        }
    }

    private object UsageParser {

        fun parse(amountJsons: List<JsonElement>, costJsons: List<JsonElement>, month: YearMonth): UsageData {
            val byDate = linkedMapOf<LocalDate, UsageAccumulator>()

            amountJsons.forEach { json ->
                val days = try { extractDays(json) } catch (_: Exception) { null }
                days?.forEach { day ->
                    val date = tryParseDate(day.date) ?: return@forEach
                    val acc = byDate.getOrPut(date) { UsageAccumulator() }
                    day.data.forEach { modelEntry ->
                        val modelType = classifyModel(modelEntry.model) ?: return@forEach
                        val tokens = modelEntry.usage
                            .filter { it.type == "PROMPT_TOKEN" || it.type == "RESPONSE_TOKEN" }
                            .sumOf { it.amount.toLongOrNull() ?: 0L }
                        when (modelType) {
                            ModelType.PRO -> acc.proTokens += tokens
                            ModelType.FLASH -> acc.flashTokens += tokens
                        }
                    }
                }
            }

            costJsons.forEach { json ->
                val days = try { extractDays(json) } catch (_: Exception) { null }
                days?.forEach { day ->
                    val date = tryParseDate(day.date) ?: return@forEach
                    val acc = byDate.getOrPut(date) { UsageAccumulator() }
                    day.data.forEach { modelEntry ->
                        if (classifyModel(modelEntry.model) == null) return@forEach
                        acc.cost += modelEntry.usage.sumOf { it.amount.toDoubleOrNull() ?: 0.0 }
                    }
                }
            }

            if (byDate.isEmpty()) {
                val raw = lastResponseBody.take(120).replace("\n", " ")
                throw IOException("No data: amtJsons=${amountJsons.size} costJsons=${costJsons.size} raw=${raw}")
            }

            val today = LocalDate.now()

            val daily = (6 downTo 0).map { daysBack ->
                val date = today.minusDays(daysBack.toLong())
                val acc = byDate[date] ?: UsageAccumulator()
                UsagePeriod(
                    label = date.dayOfWeek.getDisplayName(
                        java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH
                    ),
                    cost = acc.cost,
                    flashTokens = acc.flashTokens,
                    proTokens = acc.proTokens
                )
            }

            val weekBuckets = MutableList(5) { UsageAccumulator() }
            byDate.forEach { (date, acc) ->
                if (YearMonth.from(date) == month) {
                    val index = ((date.dayOfMonth - 1) / 7).coerceIn(0, 4)
                    weekBuckets[index].add(acc)
                }
            }
            val weekly = weekBuckets.mapIndexed { index, acc ->
                UsagePeriod(
                    label = "W${index + 1}",
                    cost = acc.cost,
                    flashTokens = acc.flashTokens,
                    proTokens = acc.proTokens
                )
            }

            val last5Weeks = (4 downTo 0).map { weekOffset ->
                val weekEnd = today.minusDays((weekOffset * 7).toLong())
                val weekStart = weekEnd.minusDays(6)
                val acc = UsageAccumulator()
                var cursor = weekStart
                while (!cursor.isAfter(weekEnd)) {
                    byDate[cursor]?.let { acc.add(it) }
                    cursor = cursor.plusDays(1)
                }
                UsagePeriod(
                    label = "W-${4 - weekOffset}",
                    cost = acc.cost,
                    flashTokens = acc.flashTokens,
                    proTokens = acc.proTokens
                )
            }

            val yearStart = if (today.monthValue <= 6) 1 else 7
            val yearEnd = if (today.monthValue <= 6) 6 else 12
            val yearMonths = (yearStart..yearEnd).map { m ->
                val ym = YearMonth.of(today.year, m)
                val acc = UsageAccumulator()
                byDate.forEach { (date, a) ->
                    if (YearMonth.from(date) == ym) acc.add(a)
                }
                UsagePeriod(
                    label = ym.month.getDisplayName(
                        java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH
                    ),
                    cost = acc.cost,
                    flashTokens = acc.flashTokens,
                    proTokens = acc.proTokens
                )
            }

            val todayAcc = byDate[today] ?: UsageAccumulator()

            val monthAcc = UsageAccumulator()
            byDate.forEach { (date, acc) ->
                if (YearMonth.from(date) == month) monthAcc.add(acc)
            }

            return UsageData(
                todaySummary = todayAcc.toSummary(),
                daily = daily,
                weekly = weekly,
                monthly = monthAcc.toSummary(),
                last5Weeks = last5Weeks,
                yearMonths = yearMonths
            )
        }

        private fun extractDays(jsonElement: JsonElement?): List<DayEntry>? {
            if (jsonElement == null) return null
            val root = jsonElement as? JsonObject ?: return null
            val data = root["data"] as? JsonObject ?: run {
                Log.w(TAG, "extractDays: data is not JsonObject, type=${root["data"]?.javaClass?.simpleName}")
                return null
            }
            val bizCode = (data["biz_code"] as? JsonPrimitive)?.longOrNull
            Log.d(TAG, "extractDays biz_code=$bizCode")
            if (bizCode == null || bizCode != 0L) return null

            val bizData = data["biz_data"] ?: return null
            val container = when (bizData) {
                is JsonArray -> (bizData.firstOrNull() as? JsonObject)
                is JsonObject -> bizData
                else -> {
                    Log.w(TAG, "extractDays: biz_data type=${bizData.javaClass.simpleName}")
                    null
                }
            } ?: return null

            val daysArray = container["days"] as? JsonArray ?: run {
                Log.w(TAG, "extractDays: days not found or not array")
                return null
            }
            return daysArray.mapNotNull { it.parseDayEntry() }
        }

        private fun JsonElement.parseDayEntry(): DayEntry? {
            val obj = this as? JsonObject ?: return null
            val date = (obj["date"] as? JsonPrimitive)?.content ?: return null
            val dataArray = obj["data"] as? JsonArray ?: return null
            val models = dataArray.mapNotNull { it.parseModelEntry() }
            if (models.isEmpty()) return null
            return DayEntry(date, models)
        }

        private fun JsonElement.parseModelEntry(): ModelEntry? {
            val obj = this as? JsonObject ?: return null
            val model = (obj["model"] as? JsonPrimitive)?.content ?: return null
            val usageArray = obj["usage"] as? JsonArray ?: return null
            val usages = usageArray.mapNotNull { it.parseUsageEntry() }
            return ModelEntry(model, usages)
        }

        private fun JsonElement.parseUsageEntry(): UsageEntry? {
            val obj = this as? JsonObject ?: return null
            val type = (obj["type"] as? JsonPrimitive)?.content ?: return null
            val amount = (obj["amount"] as? JsonPrimitive)?.content ?: "0"
            return UsageEntry(type, amount)
        }

        private fun tryParseDate(raw: String): LocalDate? {
            return runCatching { LocalDate.parse(raw.take(10)) }.getOrNull()
        }

        private fun classifyModel(model: String): ModelType? {
            val lower = model.lowercase()
            return when {
                lower.contains("deepseek-chat") && lower.contains("deepseek-reasoner") -> null
                lower.contains("pro") || lower.contains("reasoner") -> ModelType.PRO
                else -> ModelType.FLASH
            }
        }
    }

    private data class DayEntry(val date: String, val data: List<ModelEntry>)
    private data class ModelEntry(val model: String, val usage: List<UsageEntry>)
    private data class UsageEntry(val type: String, val amount: String)

    private enum class ModelType { FLASH, PRO }

    private data class UsageAccumulator(
        var cost: Double = 0.0,
        var flashTokens: Long = 0,
        var proTokens: Long = 0
    ) {
        fun add(other: UsageAccumulator) {
            cost += other.cost
            flashTokens += other.flashTokens
            proTokens += other.proTokens
        }

        fun toSummary() = UsageSummary(
            cost = cost,
            flashTokens = flashTokens,
            proTokens = proTokens
        )
    }
}

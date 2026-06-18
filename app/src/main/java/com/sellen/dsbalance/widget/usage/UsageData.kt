package com.sellen.dsbalance.widget.usage

data class UsageSummary(
    val cost: Double,
    val flashTokens: Long,
    val proTokens: Long
)

data class UsagePeriod(
    val label: String,
    val cost: Double,
    val flashTokens: Long,
    val proTokens: Long
)

data class UsageData(
    val todaySummary: UsageSummary,
    val daily: List<UsagePeriod>,
    val weekly: List<UsagePeriod>,
    val monthly: UsageSummary,
    val last5Weeks: List<UsagePeriod> = emptyList(),
    val yearMonths: List<UsagePeriod> = emptyList()
)

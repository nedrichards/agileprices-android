package com.nedrichards.agileprices

import android.content.Context
import java.time.Duration
import java.time.Instant

internal interface PriceAlerts {
    fun alertsEnabled(context: Context): Boolean
    fun openNotificationSettings(context: Context)
    suspend fun update(context: Context, scheduleNextBoundary: Boolean = true): Instant?
}

internal data class AtOrBelowZeroAlert(
    val currentPrice: PriceWindow,
    val positiveAt: Instant?,
    val nextBoundary: Instant,
)

internal fun atOrBelowZeroAlert(snapshot: PriceSnapshot, now: Instant): AtOrBelowZeroAlert? {
    val current = snapshot.currentPrice ?: return null
    if (now < current.validFrom || now >= current.validTo || current.pricePencePerKwh > 0.0) return null

    var cursor = current.validTo
    val futurePrices = snapshot.sparklinePrices
        .filter { it.validFrom >= current.validTo && it.validTo > now }
        .sortedByValidFrom()
    for (price in futurePrices) {
        if (price.validFrom != cursor || price.pricePencePerKwh > 0.0) break
        cursor = price.validTo
    }

    return AtOrBelowZeroAlert(
        currentPrice = current,
        positiveAt = futurePrices.firstOrNull { it.validFrom == cursor && it.pricePencePerKwh > 0.0 }?.validFrom,
        nextBoundary = current.validTo,
    )
}

internal fun AtOrBelowZeroAlert.detailText(now: Instant): String {
    val positiveAt = positiveAt ?: return "At or below zero until ${formatTime(nextBoundary)}; later rates unavailable"
    val remaining = Duration.between(now, positiveAt).toCompactDurationText()
    return "At or below zero for $remaining; positive from ${formatTime(positiveAt)}"
}

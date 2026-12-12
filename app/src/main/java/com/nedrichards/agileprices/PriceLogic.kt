package com.nedrichards.agileprices

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class ApplianceTimerMode {
    Start,
    Finish,
}

fun extractProductCode(selectedTariffCode: String): String =
    selectedTariffCode.split("-").drop(2).dropLast(1).joinToString("-")

fun currentPriceAt(prices: List<PriceWindow>, now: Instant): PriceWindow? =
    prices.firstOrNull { it.validFrom <= now && now < it.validTo }

internal fun List<PriceWindow>.sortedByValidFrom(): List<PriceWindow> =
    sortedBy { it.validFrom }

fun findBestLoadWindow(
    prices: List<PriceWindow>,
    now: Instant,
    durationMinutes: Int,
    searchHorizonMinutes: Int,
): BestWindow? {
    prices.requireSortedByValidFrom()
    return findCheapestContinuousSlotSorted(prices, now, durationMinutes, searchHorizonMinutes)
        ?: findCheapestBoundarySlotSorted(prices, now, durationMinutes, searchHorizonMinutes, wholeHourStartsOnly = false)
        ?: findCheapestBoundarySlotSorted(prices, now, durationMinutes, searchHorizonMinutes, wholeHourStartsOnly = true)
}

fun findCheapestContinuousSlot(
    prices: List<PriceWindow>,
    now: Instant,
    durationMinutes: Int,
    searchHorizonMinutes: Int,
): BestWindow? {
    prices.requireSortedByValidFrom()
    return findCheapestContinuousSlotSorted(prices, now, durationMinutes, searchHorizonMinutes)
}

fun findBestTimerWindow(
    prices: List<PriceWindow>,
    now: Instant,
    durationMinutes: Int,
    searchHorizonMinutes: Int,
    mode: ApplianceTimerMode,
): BestWindow? {
    prices.requireSortedByValidFrom()
    if (durationMinutes <= 0 || searchHorizonMinutes <= 0) return null

    val anchor = now.nextMinuteBoundary()
    val duration = Duration.ofMinutes(durationMinutes.toLong())
    val cutoff = anchor.plus(Duration.ofMinutes(searchHorizonMinutes.toLong()))
    val maximumDelayHours = searchHorizonMinutes / 60

    return (0..maximumDelayHours).mapNotNull { delayHours ->
        val timerTime = anchor.plus(Duration.ofHours(delayHours.toLong()))
        val start = when (mode) {
            ApplianceTimerMode.Start -> timerTime
            ApplianceTimerMode.Finish -> timerTime.minus(duration)
        }
        val end = when (mode) {
            ApplianceTimerMode.Start -> timerTime.plus(duration)
            ApplianceTimerMode.Finish -> timerTime
        }
        if (start < anchor || end > cutoff) return@mapNotNull null

        weightedAveragePrice(prices, start, end)?.let { average ->
            BestWindow(start, end, average)
        }
    }.minByOrNull { it.averagePricePencePerKwh }
}

fun findLoadWindowStartingNow(
    prices: List<PriceWindow>,
    now: Instant,
    durationMinutes: Int,
    searchHorizonMinutes: Int,
): BestWindow? {
    prices.requireSortedByValidFrom()
    if (durationMinutes <= 0 || searchHorizonMinutes <= 0) return null

    val start = now.nextMinuteBoundary()
    val end = start.plus(Duration.ofMinutes(durationMinutes.toLong()))
    val cutoff = start.plus(Duration.ofMinutes(searchHorizonMinutes.toLong()))
    if (end > cutoff) return null

    return weightedAveragePrice(prices, start, end)?.let { average ->
        BestWindow(start, end, average)
    }
}

private fun findCheapestContinuousSlotSorted(
    prices: List<PriceWindow>,
    now: Instant,
    durationMinutes: Int,
    searchHorizonMinutes: Int,
): BestWindow? {
    if (durationMinutes <= 0 || searchHorizonMinutes <= 0) return null

    val firstCandidate = now.nextMinuteBoundary()
    val duration = Duration.ofMinutes(durationMinutes.toLong())
    val cutoff = firstCandidate.plus(Duration.ofMinutes(searchHorizonMinutes.toLong()))
    // Cost is linear while both ends slide through unchanged rates. Only check
    // the ends of each such interval, including both sides of sub-minute changes.
    val lastCandidate = cutoff.minusSeconds(60)
    val candidates = sortedSetOf(firstCandidate, lastCandidate)
    fun addBoundary(boundary: Instant) {
        if (boundary < firstCandidate || boundary > lastCandidate) return
        candidates.add(boundary.truncatedTo(ChronoUnit.MINUTES))
        candidates.add(boundary.nextMinuteBoundary())
    }
    for (price in prices) {
        addBoundary(price.validFrom)
        addBoundary(price.validTo)
        addBoundary(price.validFrom.minus(duration))
        addBoundary(price.validTo.minus(duration))
    }

    var best: BestWindow? = null
    for (start in candidates) {
        val end = start.plus(duration)
        val average = weightedAveragePrice(prices, start, end) ?: continue
        if (best == null || average < best.averagePricePencePerKwh) {
            best = BestWindow(start, end, average)
        }
    }
    return best
}

internal fun Instant.nextMinuteBoundary(): Instant {
    val truncated = truncatedTo(ChronoUnit.MINUTES)
    return if (truncated == this) truncated else truncated.plus(Duration.ofMinutes(1))
}

fun findCheapestBoundarySlot(
    prices: List<PriceWindow>,
    now: Instant,
    durationMinutes: Int,
    searchHorizonMinutes: Int,
    wholeHourStartsOnly: Boolean,
): BestWindow? {
    prices.requireSortedByValidFrom()
    return findCheapestBoundarySlotSorted(prices, now, durationMinutes, searchHorizonMinutes, wholeHourStartsOnly)
}

private fun findCheapestBoundarySlotSorted(
    prices: List<PriceWindow>,
    now: Instant,
    durationMinutes: Int,
    searchHorizonMinutes: Int,
    wholeHourStartsOnly: Boolean,
): BestWindow? {
    if (durationMinutes <= 0 || searchHorizonMinutes <= 0) return null

    val duration = Duration.ofMinutes(durationMinutes.toLong())
    val cutoff = now.plus(Duration.ofMinutes(searchHorizonMinutes.toLong()))
    val candidates = prices
        .filter { it.validFrom >= now && it.validFrom < cutoff }
        .filter { !wholeHourStartsOnly || it.validFrom.atZone(ZoneId.systemDefault()).minute == 0 }
        .mapNotNull { price ->
            weightedAveragePrice(prices, price.validFrom, price.validFrom.plus(duration))?.let { average ->
                BestWindow(price.validFrom, price.validFrom.plus(duration), average)
            }
        }

    return candidates.minByOrNull { it.averagePricePencePerKwh }
}

private fun weightedAveragePrice(
    prices: List<PriceWindow>,
    start: Instant,
    end: Instant,
): Double? {
    val durationMillis = Duration.between(start, end).toMillis()
    if (durationMillis <= 0) return null

    var cursor = start
    var totalPriceMillis = 0.0

    for (price in prices) {
        if (price.validTo <= cursor) continue
        if (price.validFrom >= end) break
        if (price.validFrom > cursor) return null

        val overlapStart = maxOf(cursor, price.validFrom)
        val overlapEnd = minOf(end, price.validTo)
        if (overlapEnd <= overlapStart) continue

        totalPriceMillis += price.pricePencePerKwh * Duration.between(overlapStart, overlapEnd).toMillis()
        cursor = overlapEnd
        if (cursor >= end) return totalPriceMillis / durationMillis
    }

    return null
}

private fun List<PriceWindow>.requireSortedByValidFrom() {
    require(isSortedByValidFrom()) {
        "Price windows must be sorted by validFrom before price calculations."
    }
}

private fun List<PriceWindow>.isSortedByValidFrom(): Boolean {
    for (index in 1 until size) {
        if (this[index - 1].validFrom > this[index].validFrom) return false
    }
    return true
}

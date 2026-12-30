package com.nedrichards.agileprices

import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class PriceSurfacePresentationTest {
    @Test
    fun lowestIntervalCombinesAdjacentEqualLowsOnly() {
        val now = Instant.parse("2026-01-05T12:00:00Z")
        fun slot(index: Long) = PriceWindow(now.plusSeconds(index * 1800), now.plusSeconds((index + 1) * 1800), -2.0)
        val slots = listOf(slot(0).copy(pricePencePerKwh = 10.0), slot(1), slot(2), slot(4))
        assertEquals(slot(1).copy(validTo = slot(2).validTo), lowestInterval(slots))
    }

    @Test
    fun tileDisambiguatesTomorrowAndRepeatedHours() = withUtcTimeZone {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
        val start = Instant.parse("2026-10-25T00:00:00Z")
        val snapshot = loadedSnapshot(0.0).copy(bestWindow = BestWindow(start, start.plusSeconds(3600), -1.2))
        assertEquals(
            "Best Tomorrow 01:00 BST-01:00 GMT\n-1.2p avg",
            snapshot.tilePresentation(start.minusSeconds(7200)).detail,
        )
    }

    @Test
    fun watchClipsPartialTariffsAndKeepsRealExtremes() {
        val now = Instant.parse("2026-01-05T12:13:00Z")
        val prices = List(49) {
            val start = now.minusSeconds(780).plusSeconds(1800L * it)
            PriceWindow(start, start.plusSeconds(1800), if (it == 0) -2.0 else 123.4)
        }
        val visible = wearChartPrices(prices, now)
        assertEquals(now, visible.first().validFrom)
        assertEquals(now.plusSeconds(86400), visible.last().validTo)
        assertEquals("Next 24h", sparklineLabel(visible, now))
        assertEquals(WearSparklineScale(-2.0, 123.4, true), wearSparklineScale(visible))
        assertEquals("Next 17m", sparklineLabel(visible.take(1), now))
    }

    @Test
    fun pickerLimitsIncludeOnlyCompleteRuns() {
        assertEquals(listOf(30, 60), planningOptions(true, 30, 60))
        assertEquals(120, planningOptions(false, 90, 60).first())
        assertEquals(480, planningOptions(false, 480, 60).first())
        assertEquals(1440, planningOptions(false, 480, 60).last())
    }

    @Test
    fun priceGraphLabelPreservesAnExtendedAvailableHorizon() {
        val now = Instant.parse("2026-01-05T12:00:00Z")
        val prices = List(60) { index ->
            val start = now.plusSeconds(index * 30L * 60L)
            PriceWindow(start, start.plusSeconds(30 * 60), index.toDouble())
        }

        assertEquals("Next 30h", sparklineLabel(prices, now))
    }

    @Test
    fun priceGraphMarksTheTomorrowBoundaryAtTheFirstNewDaySlot() {
        val now = Instant.parse("2026-01-05T23:30:00Z")
        val prices = listOf(
            PriceWindow(now, now.plusSeconds(30 * 60), 8.2),
            PriceWindow(now.plusSeconds(30 * 60), now.plusSeconds(60 * 60), 6.4),
        )

        assertEquals(
            PriceGraphDayTransition(index = 1, label = "Tomorrow"),
            firstPriceGraphDayTransition(prices, now, ZoneId.of("UTC")),
        )
    }

    @Test
    fun tileAndComplicationShowLoadedState() = withUtcTimeZone {
        val snapshot = loadedSnapshot(price = 8.2)

        val tile = snapshot.tilePresentation(Instant.parse("2026-01-05T12:00:00Z"))
        val complication = snapshot.complicationPresentation()

        assertEquals("8.2", tile.currentText)
        assertEquals("p/kWh now", tile.caption)
        assertEquals("Best 13:00-14:00\n4.0p avg", tile.detail)
        assertEquals("8.2p", complication.text)
        assertEquals(
            "Current Agile electricity price 8.2 pence per kilowatt hour",
            complication.contentDescription,
        )
    }

    @Test
    fun tileAndComplicationShowNegativePriceState() = withUtcTimeZone {
        val snapshot = loadedSnapshot(price = -1.2)

        val tile = snapshot.tilePresentation(Instant.parse("2026-01-05T12:00:00Z"))
        val complication = snapshot.complicationPresentation()

        assertEquals("-1.2", tile.currentText)
        assertEquals("p/kWh now", tile.caption)
        assertEquals("Best 13:00-14:00\n4.0p avg", tile.detail)
        assertEquals("-1.2p", complication.text)
        assertEquals(
            "Current Agile electricity price -1.2 pence per kilowatt hour",
            complication.contentDescription,
        )
    }

    @Test
    fun tileAndComplicationShowNoSetupState() {
        val snapshot = PriceSnapshot(
            currentPrice = null,
            bestWindow = null,
            fetchedAt = null,
            validUntil = null,
            status = SnapshotStatus.NoSetup,
        )

        val tile = snapshot.tilePresentation(Instant.parse("2026-01-05T12:00:00Z"))
        val complication = snapshot.complicationPresentation()

        assertEquals("Setup", tile.currentText)
        assertEquals("Choose region", tile.caption)
        assertEquals("Choose a region to load Agile prices", tile.detail)
        assertEquals("Setup", complication.text)
        assertEquals("Agile Prices needs a region setup", complication.contentDescription)
    }

    @Test
    fun tileAndComplicationShowStaleState() = withUtcTimeZone {
        val snapshot = PriceSnapshot(
            currentPrice = null,
            bestWindow = null,
            fetchedAt = Instant.parse("2026-01-05T09:00:00Z"),
            validUntil = Instant.parse("2026-01-05T11:00:00Z"),
            status = SnapshotStatus.Stale,
        )

        val tile = snapshot.tilePresentation(Instant.parse("2026-01-05T12:00:00Z"))
        val complication = snapshot.complicationPresentation()

        assertEquals("Stale", tile.currentText)
        assertEquals("Cached data expired", tile.caption)
        assertEquals("Cache ended 5 Jan 11:00", tile.detail)
        assertEquals("Stale", complication.text)
        assertEquals("Cached Agile electricity prices are stale", complication.contentDescription)
    }

    @Test
    fun tileAndComplicationShowNoDataState() {
        val snapshot = PriceSnapshot(
            currentPrice = null,
            bestWindow = null,
            fetchedAt = null,
            validUntil = null,
            status = SnapshotStatus.Error,
        )

        val tile = snapshot.tilePresentation(Instant.parse("2026-01-05T12:00:00Z"))
        val complication = snapshot.complicationPresentation()

        assertEquals("No data", tile.currentText)
        assertEquals("Price data unavailable", tile.caption)
        assertEquals("No cached price data", tile.detail)
        assertEquals("No data", complication.text)
        assertEquals("Agile electricity price data is unavailable", complication.contentDescription)
    }

    private fun loadedSnapshot(price: Double): PriceSnapshot =
        PriceSnapshot(
            currentPrice = PriceWindow(
                validFrom = Instant.parse("2026-01-05T12:00:00Z"),
                validTo = Instant.parse("2026-01-05T12:30:00Z"),
                pricePencePerKwh = price,
            ),
            bestWindow = BestWindow(
                start = Instant.parse("2026-01-05T13:00:00Z"),
                end = Instant.parse("2026-01-05T14:00:00Z"),
                averagePricePencePerKwh = 4.0,
            ),
            fetchedAt = Instant.parse("2026-01-05T11:58:00Z"),
            validUntil = Instant.parse("2026-01-06T00:00:00Z"),
            status = SnapshotStatus.Loaded,
        )

    private fun withUtcTimeZone(block: () -> Unit) {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            block()
        } finally {
            TimeZone.setDefault(original)
        }
    }
}

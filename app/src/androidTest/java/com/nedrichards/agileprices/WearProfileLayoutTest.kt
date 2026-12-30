package com.nedrichards.agileprices

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.hasTestTag
import org.junit.Assert.assertTrue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WearProfileLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun suggestionRequiresConfirmationAndCanBeReplacedManually() {
        val suggestion = mutableStateOf<ElectricityRegion?>(ukElectricityRegions.first { it.code != "_C" })
        var selected: ElectricityRegion? = null
        compose.setContent {
            WearProfile(192.dp, 192.dp, 1.3f) {
                WearRegionSetupScreen(
                    busy = false, message = null, suggestedRegion = suggestion.value,
                    onSelectRegion = { selected = it },
                    onConfirmSuggestedRegion = { selected = suggestion.value },
                    onDismissSuggestedRegion = { suggestion.value = null },
                )
            }
        }
        compose.onNodeWithText("Choose manually").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(null, selected) }
        compose.onNodeWithText("London").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("_C", selected?.code) }
    }

    @Test
    fun offlineRetryAnnouncesResultBesideRefresh() {
        val cached = mutableStateOf(false)
        var attempts = 0
        compose.setContent {
            WearProfile(192.dp, 192.dp, 1f) {
                WearPriceScreen(
                    snapshot = loadedSnapshot(),
                    settings = if (cached.value) settings() else settings().copy(cachedPrices = emptyList()),
                    now = now, busy = false, message = null,
                    onRefresh = { cached.value = true }, onLoadDurationChanged = {},
                    onSearchHorizonChanged = {}, onChangeRegion = {},
                    recover = {
                        if (++attempts == 1) throw java.io.IOException()
                        cached.value = true
                    },
                )
            }
        }
        compose.onNodeWithTag("price_list").performScrollToNode(hasTestTag("wear_settings_action"))
        compose.onNodeWithTag("wear_settings_action").performClick()
        compose.onNodeWithTag("refresh_status").performScrollTo()
        if (attempts > 0) compose.onNodeWithText("Prices unavailable", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("refresh_action").performScrollTo().performClick()
        compose.onNodeWithTag("refresh_status").performScrollTo()
        compose.onNodeWithText("Updated", substring = true).assertIsDisplayed()
        val status = compose.onNodeWithTag("refresh_status").fetchSemanticsNode()
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite,
            status.config[androidx.compose.ui.semantics.SemanticsProperties.LiveRegion])
    }

    @Test
    fun roundPriceScreenshots() {
        val profile = mutableStateOf(192 to 1f)
        compose.setContent {
            val (width, scale) = profile.value
            WearProfile(width.dp, width.dp, scale) {
                val prices = sampleUpcomingPrices().mapIndexed { index, slot ->
                    if (index in 8..13) slot.copy(pricePencePerKwh = 6.0 + index - 8) else slot
                }
                val data = loadedSnapshot().copy(
                    startNowWindow = findLoadWindowStartingNow(prices, now, 180, 480),
                    startTimerWindow = findBestTimerWindow(prices, now, 180, 480, ApplianceTimerMode.Start),
                    finishTimerWindow = findBestTimerWindow(prices, now, 180, 480, ApplianceTimerMode.Finish),
                    sparklinePrices = prices,
                    bestWindow = findBestLoadWindow(prices, now, durationMinutes = 180, searchHorizonMinutes = 480),
                )
                PriceScreen(
                    data.copy(currentPrice = data.currentPrice?.copy(pricePencePerKwh = -123.4)),
                    settings().copy(loadDurationMinutes = 180), now, false, null, {}, {}, {}, {},
                )
            }
        }
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        for (width in listOf(192, 240)) {
            for (scale in listOf(1f, 1.3f)) {
                compose.runOnIdle { profile.value = width to scale }
                val list = compose.onNodeWithTag("price_list")
                fun capture(name: String) {
                    val image = compose.onNodeWithTag("profile").captureToImage().asAndroidBitmap()
                    cache.resolve("wear-$name.png").outputStream().use {
                        check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                    }
                }
                list.performScrollToIndex(0)
                capture("${width}dp-$scale")
                list.performScrollToIndex(2)
                val chart = compose.onNodeWithTag("price_sparkline")
                fun summary() = chart.fetchSemanticsNode().config[
                    androidx.compose.ui.semantics.SemanticsProperties.ContentDescription
                ].single()
                assertTrue(summary().contains("Best run") && summary().contains("8.5 pence"))
                capture("run-${width}dp-$scale")
                chart.performClick()
                assertTrue(!summary().contains("Best run"))
                capture("graph-${width}dp-$scale")
                chart.performClick()
            }
        }
    }

    @Test
    fun smallRoundLoadedProfileSupportsLargerFont() {
        compose.setContent {
            WearProfile(width = 192.dp, height = 192.dp, fontScale = 1.3f) {
                PriceScreen(
                    snapshot = loadedSnapshot(),
                    settings = settings(),
                    now = now,
                    busy = false,
                    message = null,
                    onRefresh = {},
                    onLoadDurationChanged = {},
                    onSearchHorizonChanged = {},
                    onChangeRegion = {},
                )
            }
        }

        compose.onNodeWithText("8.2").assertIsDisplayed()
        compose.onNodeWithText("p/kWh now").assertIsDisplayed()
        compose.onNodeWithText("Start now").assertIsDisplayed()
        compose.onNodeWithText("Start in 1h").assertIsDisplayed()
        compose.onNodeWithTag("price_list").performScrollToNode(hasText("Finish in 2h"))
        compose.onNodeWithText("Finish in 2h").assertIsDisplayed()
        compose.onNodeWithText("4.2p\u00a0avg", useUnmergedTree = true).assertHeightIsAtLeast(12.dp)
        compose.onNodeWithTag("price_list").performScrollToNode(hasTestTag("price_sparkline"))
        val description = compose.onNodeWithTag("price_sparkline").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single()
        assertTrue(description.contains("Cheapest") && description.contains("4.0 pence"))
    }

    @Test
    fun smallRoundPlanningControlsExposeLimitsAndAllowAdjustment() {
        var duration = 30
        compose.setContent {
            WearProfile(width = 192.dp, height = 192.dp, fontScale = 1.3f) {
                PriceScreen(
                    snapshot = loadedSnapshot(),
                    settings = settings().copy(loadDurationMinutes = 30),
                    now = now,
                    busy = false,
                    message = null,
                    onRefresh = {},
                    onLoadDurationChanged = { duration = it },
                    onSearchHorizonChanged = {},
                    onChangeRegion = {},
                )
            }
        }
        compose.onNodeWithTag("price_list").performScrollToNode(hasText("Run time"))
        compose.onNodeWithText("Run time").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("time_picker").performRotaryScrollInput {
            repeat(5) { rotateToScrollVertically(40f) }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Confirm").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertTrue(duration > 30 && duration <= 480) }
        compose.onNodeWithText("Search").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.onNodeWithTag("price_list").performScrollToNode(hasTestTag("wear_status"))
        compose.onNodeWithTag("wear_status").assertIsDisplayed()
        compose.onNodeWithTag("wear_settings_action").assertIsDisplayed()
    }

    @Test
    fun largeRoundLoadedProfileSupportsLargerFont() {
        compose.setContent {
            WearProfile(width = 240.dp, height = 240.dp, fontScale = 1.3f) {
                PriceScreen(
                    snapshot = loadedSnapshot(),
                    settings = settings(),
                    now = now,
                    busy = false,
                    message = null,
                    onRefresh = {},
                    onLoadDurationChanged = {},
                    onSearchHorizonChanged = {},
                    onChangeRegion = {},
                )
            }
        }

        compose.onNodeWithText("8.2").assertIsDisplayed()
        compose.onNodeWithText("p/kWh now").assertIsDisplayed()
        compose.onNodeWithText("Start in 1h").assertIsDisplayed()
    }

    @Test
    fun smallRoundSetupProfileSupportsLargerFont() {
        var selected: ElectricityRegion? = null
        var requestedLocation = false

        compose.setContent {
            WearProfile(width = 192.dp, height = 192.dp, fontScale = 1.3f) {
                RegionSetupScreen(
                    busy = false,
                    message = "Choose a region to load Agile prices",
                    onSelectRegion = { selected = it },
                    onSuggestRegion = { requestedLocation = true },
                )
            }
        }

        compose.onNodeWithText("Choose region").assertIsDisplayed()
        compose.onNodeWithText("Use my location").performScrollTo().performClick()
        compose.onNodeWithText("Choose manually").performScrollTo().performClick()
        compose.onNodeWithText("London")
            .performScrollTo()
            .assertIsDisplayed()

        compose.onNodeWithText("London").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("_C", selected?.code)
            assertEquals(true, requestedLocation)
        }
    }

    @Composable
    private fun WearProfile(
        width: Dp,
        height: Dp,
        fontScale: Float,
        content: @Composable () -> Unit,
    ) {
        val density = LocalDensity.current
        val screen = androidx.compose.ui.platform.LocalConfiguration.current
        val fit = minOf(1f, screen.screenWidthDp / width.value, screen.screenHeightDp / height.value)
        CompositionLocalProvider(LocalDensity provides Density(density.density * fit, fontScale)) {
            MaterialTheme {
                Box(
                    modifier = Modifier
                        .requiredSize(width = width, height = height)
                        .testTag("profile").clip(CircleShape).background(MaterialTheme.colorScheme.background),
                ) {
                    content()
                }
            }
        }
    }

    private fun loadedSnapshot(): PriceSnapshot =
        PriceSnapshot(
            currentPrice = PriceWindow(
                validFrom = now,
                validTo = now.plusSeconds(30 * 60),
                pricePencePerKwh = 8.2,
            ),
            bestWindow = BestWindow(
                start = Instant.parse("2026-01-05T13:00:00Z"),
                end = Instant.parse("2026-01-05T14:00:00Z"),
                averagePricePencePerKwh = 4.0,
            ),
            startNowWindow = BestWindow(
                start = now,
                end = now.plusSeconds(60 * 60),
                averagePricePencePerKwh = 8.2,
            ),
            startTimerWindow = BestWindow(
                start = now.plusSeconds(60 * 60),
                end = now.plusSeconds(2 * 60 * 60),
                averagePricePencePerKwh = 4.0,
            ),
            finishTimerWindow = BestWindow(
                start = now.plusSeconds(60 * 60),
                end = now.plusSeconds(2 * 60 * 60),
                averagePricePencePerKwh = 4.2,
            ),
            fetchedAt = now,
            validUntil = Instant.parse("2026-01-06T00:00:00Z"),
            status = SnapshotStatus.Loaded,
            upcoming = sampleUpcomingPrices(),
            sparklinePrices = sampleUpcomingPrices(),
        )

    private fun settings(): AgileSettings =
        AgileSettings(
            selectedRegionCode = "_C",
            selectedTariffCode = "E-1R-AGILE-26-05-01-C",
            loadDurationMinutes = 60,
            searchHorizonMinutes = 480,
            cachedPrices = sampleUpcomingPrices(),
            fetchedAt = now,
            lastRefreshMessage = null,
        )

    private companion object {
        val now: Instant = Instant.parse("2026-01-05T12:00:00Z")

        fun sampleUpcomingPrices(): List<PriceWindow> =
            List(48) { index ->
                val validFrom = now.plusSeconds(index * 30L * 60L)
                PriceWindow(
                    validFrom = validFrom,
                    validTo = validFrom.plusSeconds(30 * 60),
                    pricePencePerKwh = when (index) {
                        0 -> 8.2
                        2, 3 -> 4.0
                        else -> 10.0 + (index % 8)
                    },
                )
            }
    }
}

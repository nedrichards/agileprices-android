package com.nedrichards.agileprices

import android.content.Context
import java.time.Duration
import java.time.Instant
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AgileRepository(
    private val settingsStore: SettingsDataSource,
    private val octopusApi: OctopusClient = OctopusApi(),
    private val clock: () -> Instant = Instant::now,
    private val surfaceUpdater: PriceSurfaceUpdater? = null,
) {
    val settings: Flow<AgileSettings> = settingsStore.settings

    val snapshots: Flow<PriceSnapshot> =
        settings.map { settings -> settings.toSnapshot(clock()) }

    // Background surfaces need the current rate, sometimes the cheapest run,
    // but never the full set of appliance timer recommendations.
    internal suspend fun surfaceSnapshot(includeBestWindow: Boolean): PriceSnapshot =
        withContext(Dispatchers.Default) {
            settings.first().toSnapshot(clock(), includeBestWindow, includeTimers = false)
        }

    val appState: Flow<AgileAppState> =
        settings.combine(minuteTicks()) { settings, _ ->
            val now = clock()
            AgileAppState(settings, settings.toSnapshot(now), now)
        }

    // The lifecycle-aware collector restarts this clock immediately on resume.
    private fun minuteTicks(): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(60_000L - Math.floorMod(clock().toEpochMilli(), 60_000L))
        }
    }

    suspend fun configureRegion(regionCode: String): TariffOption {
        val product = octopusApi.discoverLatestAgileProduct()
        val tariff = buildRegionToTariffsMap(product, regionCodeToName)[regionCode]
            ?.firstOrNull()
            ?: throw OctopusApiException("No Agile tariff was found for ${regionCodeToName[regionCode] ?: regionCode}.")

        settingsStore.saveSelectedTariff(regionCode = regionCode, tariffCode = tariff.code)
        runCatchingPreservingCancellation {
            refresh(tariffCode = tariff.code)
        }
        return tariff
    }

    suspend fun refresh() {
        val settings = settings.first()
        val tariffCode = settings.selectedTariffCode
        if (tariffCode.isNullOrBlank()) {
            val regionCode = settings.selectedRegionCode
                ?: throw OctopusApiException("Choose a region before refreshing prices.")
            configureRegion(regionCode)
            return
        }

        refresh(
            tariffCode = tariffCode,
            regionCode = settings.selectedRegionCode,
            allowTariffRollover = true,
            hasCachedPrices = settings.cachedPrices.isNotEmpty(),
        )
    }

    suspend fun setLoadDurationMinutes(value: Int) {
        settingsStore.saveLoadDurationMinutes(value)
    }

    suspend fun setSearchHorizonMinutes(value: Int) {
        settingsStore.saveSearchHorizonMinutes(value)
    }

    private suspend fun refresh(
        tariffCode: String,
        regionCode: String? = null,
        allowTariffRollover: Boolean = false,
        hasCachedPrices: Boolean = false,
    ) {
        val now = clock()
        val productCode = extractProductCode(tariffCode)
        runCatchingPreservingCancellation {
            octopusApi.standardUnitRates(
                productCode = productCode,
                tariffCode = tariffCode,
                periodFrom = now.minus(Duration.ofHours(1)),
                periodTo = now.plus(Duration.ofHours(defaultFetchHorizonHours)),
            )
        }.onSuccess { prices ->
            if (prices.isEmpty() && allowTariffRollover && regionCode != null) {
                refreshLatestTariffForRegion(regionCode = regionCode, previousTariffCode = tariffCode)
                return
            }
            val sortedPrices = prices.sortedByValidFrom()
            settingsStore.saveCache(
                tariffCode = tariffCode,
                prices = sortedPrices,
                fetchedAt = now,
                message = if (sortedPrices.isEmpty()) "No future rates were returned." else null,
            )
            surfaceUpdater?.requestUpdates()
        }.onFailure { error ->
            if (allowTariffRollover && regionCode != null &&
                error is OctopusApiException && (error.statusCode == 404 || error.statusCode == 410)
            ) {
                val recovered = runCatchingPreservingCancellation {
                    refreshLatestTariffForRegion(regionCode = regionCode, previousTariffCode = tariffCode)
                }.isSuccess
                if (recovered) return
            }
            val detail = error.userFacingRefreshMessage()
            settingsStore.saveRefreshMessage(
                tariffCode,
                if (hasCachedPrices) {
                    "Using cached prices. Last refresh failed: $detail"
                } else {
                    detail
                },
            )
            throw error
        }
    }

    private suspend fun refreshLatestTariffForRegion(
        regionCode: String,
        previousTariffCode: String,
    ) {
        val product = octopusApi.discoverLatestAgileProduct()
        val tariff = buildRegionToTariffsMap(product, regionCodeToName)[regionCode]
            ?.firstOrNull()
            ?: throw OctopusApiException("No active Agile tariff was found for ${regionCodeToName[regionCode] ?: regionCode}.")

        if (tariff.code == previousTariffCode) {
            throw OctopusApiException("No newer Agile tariff was found for ${regionCodeToName[regionCode] ?: regionCode}.")
        }

        settingsStore.saveSelectedTariff(regionCode, tariff.code, previousTariffCode)
        refresh(tariffCode = tariff.code)
    }

    private fun AgileSettings.toSnapshot(
        now: Instant,
        includeBestWindow: Boolean = true,
        includeTimers: Boolean = true,
    ): PriceSnapshot {
        if (selectedTariffCode.isNullOrBlank()) {
            return PriceSnapshot(
                currentPrice = null,
                bestWindow = null,
                fetchedAt = fetchedAt,
                validUntil = null,
                status = SnapshotStatus.NoSetup,
                message = lastRefreshMessage,
            )
        }

        val validPrices = cachedPrices
        val current = currentPriceAt(validPrices, now)
        val best = if (!includeBestWindow) null else findBestLoadWindow(
            prices = validPrices,
            now = now,
            durationMinutes = loadDurationMinutes,
            searchHorizonMinutes = searchHorizonMinutes,
        )
        val startTimerWindow = if (!includeTimers) null else findBestTimerWindow(
            prices = validPrices,
            now = now,
            durationMinutes = loadDurationMinutes,
            searchHorizonMinutes = searchHorizonMinutes,
            mode = ApplianceTimerMode.Start,
        )
        val startNowWindow = if (!includeTimers) null else findLoadWindowStartingNow(
            prices = validPrices,
            now = now,
            durationMinutes = loadDurationMinutes,
            searchHorizonMinutes = searchHorizonMinutes,
        )
        val finishTimerWindow = if (!includeTimers) null else findBestTimerWindow(
            prices = validPrices,
            now = now,
            durationMinutes = loadDurationMinutes,
            searchHorizonMinutes = searchHorizonMinutes,
            mode = ApplianceTimerMode.Finish,
        )
        val validUntil = validPrices.maxOfOrNull { it.validTo }
        val status = when {
            validPrices.isEmpty() -> SnapshotStatus.Error
            validUntil != null && validUntil <= now -> SnapshotStatus.Stale
            current == null -> SnapshotStatus.Stale
            else -> SnapshotStatus.Loaded
        }

        val graphHorizon = now.plus(Duration.ofHours(defaultFetchHorizonHours))
        return PriceSnapshot(
            currentPrice = current,
            bestWindow = best,
            fetchedAt = fetchedAt,
            validUntil = validUntil,
            status = status,
            message = lastRefreshMessage,
            upcoming = validPrices
                .filter { it.validFrom >= now }
                .take(8),
            sparklinePrices = validPrices
                .filter { it.validTo > now && it.validFrom < graphHorizon },
            startNowWindow = startNowWindow,
            startTimerWindow = startTimerWindow,
            finishTimerWindow = finishTimerWindow,
        )
    }

    companion object {
        const val defaultFetchHorizonHours = 36L
    }
}

internal fun Throwable.userFacingRefreshMessage(): String {
    if (looksLikeDeviceClockTlsFailure()) {
        return "Secure connection failed. Check your device’s date and time, then try again."
    }
    return when (this) {
        is OctopusApiException -> message ?: "Could not refresh prices."
        is java.io.IOException -> "Could not load prices. Check your connection and try again."
        else -> "Could not read prices. Try again later."
    }
}

private fun Throwable.looksLikeDeviceClockTlsFailure(): Boolean {
    var current: Throwable? = this
    while (current != null) {
        if (current is SSLException) return true
        val detail = "${current::class.qualifiedName.orEmpty()} ${current.message.orEmpty()}".lowercase()
        if (
            "chain validation" in detail ||
            "certpathvalidator" in detail ||
            "certificate" in detail && "valid" in detail
        ) {
            return true
        }
        current = current.cause
    }
    return false
}

fun createRepository(context: Context): AgileRepository =
    AgileRepository(
        settingsStore = SettingsStore(context.applicationContext),
        surfaceUpdater = if (context.isWatchDevice()) {
            WearPriceSurfaceUpdater(context.applicationContext)
        } else {
            PhonePriceSurfaceUpdater(context.applicationContext)
        },
    )

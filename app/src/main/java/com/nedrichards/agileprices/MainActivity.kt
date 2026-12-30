package com.nedrichards.agileprices

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.wear.compose.material3.Picker
import androidx.wear.compose.material3.rememberPickerState
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.dynamicColorScheme
import androidx.window.core.layout.WindowSizeClass
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.content.ContextCompat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = createRepository(applicationContext)
        val surface = chooseSurface(applicationContext.isWatchDevice())

        setContent {
            AgilePricesApp(
                repository = repository,
                surface = surface,
                adaptiveWidthClass = currentAdaptiveWidthClass(),
            )
        }
    }
}

internal enum class AgileSurface {
    Wear,
    Phone,
}

internal enum class AdaptiveWidthClass {
    Compact,
    Medium,
    Expanded,
}

internal fun chooseSurface(isWatchDevice: Boolean): AgileSurface =
    if (isWatchDevice) AgileSurface.Wear else AgileSurface.Phone

@Composable
private fun currentAdaptiveWidthClass(): AdaptiveWidthClass {
    val windowSizeClass = currentWindowAdaptiveInfo(supportLargeAndXLargeWidth = true).windowSizeClass
    return when {
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) ->
            AdaptiveWidthClass.Expanded
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ->
            AdaptiveWidthClass.Medium
        else -> AdaptiveWidthClass.Compact
    }
}

@Composable
private fun AgilePricesApp(
    repository: AgileRepository,
    surface: AgileSurface,
    adaptiveWidthClass: AdaptiveWidthClass,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val appState by repository.appState.collectAsStateWithLifecycle(
        initialValue = AgileAppState(
            settings = AgileSettings(null, null, 60, 480, emptyList(), null, null),
            snapshot = PriceSnapshot(null, null, null, null, SnapshotStatus.Loading),
            now = Instant.now(),
        ),
        lifecycle = lifecycleOwner.lifecycle,
        context = Dispatchers.Default,
    )
    val settings = appState.settings
    val snapshot = appState.snapshot
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val locationSuggester = remember { RegionLocationSuggester(appContext) }
    var busy by remember { mutableStateOf(false) }
    var findingRegion by remember { mutableStateOf(false) }
    var actionMessage by remember { mutableStateOf<String?>(null) }
    var choosingRegion by remember { mutableStateOf(false) }
    var suggestedRegion by remember { mutableStateOf<ElectricityRegion?>(null) }

    DisposableEffect(locationSuggester) {
        onDispose { locationSuggester.close() }
    }

    val applySuggestedRegion: (Result<String>) -> Unit = { result ->
        findingRegion = false
        result.onSuccess { code ->
            val region = ukElectricityRegions.firstOrNull { it.code == code }
            if (region == null) {
                busy = false
                actionMessage = "The location did not match a known electricity region."
            } else {
                suggestedRegion = region
                busy = false
                actionMessage = null
            }
        }.onFailure {
            busy = false
            actionMessage = it.message ?: "Could not request your location. Choose your region manually."
        }
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && findingRegion) locationSuggester.request(applySuggestedRegion)
        else {
            findingRegion = false
            busy = false
            if (!granted) {
                actionMessage = "Location permission was not granted. Choose your region manually."
            }
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            actionMessage = null
            scope.launch { priceAlerts?.update(appContext) }
        } else {
            actionMessage = "Notification permission was not granted. You can still enable it in Android settings."
        }
        priceAlerts?.openNotificationSettings(appContext)
    }

    LaunchedEffect(actionMessage) {
        if (actionMessage == "Prices refreshed") {
            kotlinx.coroutines.delay(5_000)
            actionMessage = null
        }
    }

    val now = appState.now
    LaunchedEffect(settings.selectedTariffCode) {
        if (!settings.selectedTariffCode.isNullOrBlank()) RefreshWorker.schedule(appContext)
    }
    val autoRefreshKey = remember(settings, snapshot, now, surface) {
        if (surface == AgileSurface.Wear && settings.needsWearConnectionRecovery(now)) null
        else if (shouldRefreshOnStart(settings, snapshot, now)) settings.autoRefreshKey(now)
        else null
    }
    LaunchedEffect(lifecycleOwner, autoRefreshKey) {
        if (autoRefreshKey == null || busy) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            busy = true
            actionMessage = "Refreshing"
            try {
                runCatchingPreservingCancellation { repository.refresh() }
                    .onFailure { actionMessage = it.userFacingRefreshMessage() }
                    .onSuccess { actionMessage = null }
            } catch (error: CancellationException) {
                actionMessage = null
                throw error
            } finally {
                busy = false
            }
        }
    }

    fun selectRegion(region: ElectricityRegion) {
        suggestedRegion = null
        if (findingRegion) {
            locationSuggester.cancel()
            findingRegion = false
            busy = false
            actionMessage = null
        }
        scope.launch {
            busy = true
            actionMessage = "Loading ${region.name}"
            try {
                runCatchingPreservingCancellation { repository.configureRegion(region.code) }
                    .onSuccess {
                        RefreshWorker.schedule(appContext)
                        actionMessage = null
                        choosingRegion = false
                    }
                    .onFailure { actionMessage = it.userFacingRefreshMessage() }
            } catch (error: CancellationException) {
                actionMessage = null
                throw error
            } finally {
                busy = false
            }
        }
    }

    AgilePricesContent(
        surface = surface,
        adaptiveWidthClass = adaptiveWidthClass,
        snapshot = snapshot,
        settings = settings,
        now = now,
        busy = busy,
        findingRegion = findingRegion,
        message = actionMessage,
        choosingRegion = choosingRegion,
        suggestedRegion = suggestedRegion,
        onSelectRegion = ::selectRegion,
        onRefresh = {
            scope.launch {
                busy = true
                actionMessage = "Refreshing"
                try {
                    runCatchingPreservingCancellation { repository.refresh() }
                        .onSuccess { actionMessage = if (surface == AgileSurface.Wear) "Prices refreshed" else null }
                        .onFailure { actionMessage = it.userFacingRefreshMessage() }
                } catch (error: CancellationException) {
                    actionMessage = null
                    throw error
                } finally {
                    busy = false
                }
            }
        },
        onLoadDurationChanged = { value ->
            scope.launch { repository.setLoadDurationMinutes(value) }
        },
        onSearchHorizonChanged = { value ->
            scope.launch { repository.setSearchHorizonMinutes(value) }
        },
        onChangeRegion = {
            actionMessage = null
            choosingRegion = true
        },
        onDismissRegionPicker = {
            if (findingRegion) {
                locationSuggester.cancel()
                findingRegion = false
                busy = false
            }
            actionMessage = null
            choosingRegion = false
            suggestedRegion = null
        },
        onConfirmSuggestedRegion = { suggestedRegion?.let(::selectRegion) },
        onDismissSuggestedRegion = { suggestedRegion = null },
        onSuggestRegion = {
            busy = true
            findingRegion = true
            actionMessage = "Finding your electricity region…"
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                locationSuggester.request(applySuggestedRegion)
            } else {
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        },
        onCancelLocationLookup = {
            locationSuggester.cancel()
            findingRegion = false
            busy = false
            actionMessage = null
        },
        onOpenNegativePriceAlertSettings = {
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                priceAlerts?.openNotificationSettings(appContext)
            }
        },
    )
}

private data class AutoRefreshKey(
    val tariffCode: String?,
    val validUntil: Instant?,
    val hasCachedPrices: Boolean,
    val expectedHorizon: Instant,
)

private fun AgileSettings.autoRefreshKey(now: Instant): AutoRefreshKey =
    AutoRefreshKey(
        tariffCode = selectedTariffCode,
        validUntil = cachedPrices.maxOfOrNull { it.validTo },
        hasCachedPrices = cachedPrices.isNotEmpty(),
        expectedHorizon = expectedPriceHorizon(now),
    )

internal fun shouldRefreshOnStart(
    settings: AgileSettings,
    snapshot: PriceSnapshot,
    now: Instant,
): Boolean {
    if (settings.selectedTariffCode.isNullOrBlank()) return false
    if (snapshot.status == SnapshotStatus.Stale) return true
    return settings.requiresMorePriceData(now)
}

@Composable
internal fun AgilePricesContent(
    surface: AgileSurface = AgileSurface.Wear,
    adaptiveWidthClass: AdaptiveWidthClass = AdaptiveWidthClass.Compact,
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    now: Instant,
    busy: Boolean,
    findingRegion: Boolean = false,
    message: String?,
    choosingRegion: Boolean,
    suggestedRegion: ElectricityRegion? = null,
    onSelectRegion: (ElectricityRegion) -> Unit,
    onRefresh: () -> Unit,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
    onChangeRegion: () -> Unit,
    onDismissRegionPicker: () -> Unit,
    onConfirmSuggestedRegion: () -> Unit = {},
    onDismissSuggestedRegion: () -> Unit = {},
    onSuggestRegion: () -> Unit = {},
    onCancelLocationLookup: () -> Unit = {},
    onOpenNegativePriceAlertSettings: () -> Unit = {},
) {
    val showingSetup = choosingRegion || snapshot.status == SnapshotStatus.NoSetup
    BackHandler(enabled = choosingRegion && snapshot.status != SnapshotStatus.NoSetup) {
        onDismissRegionPicker()
    }

    if (surface == AgileSurface.Phone && showingSetup && suggestedRegion != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissSuggestedRegion,
            title = { androidx.compose.material3.Text("Use ${suggestedRegion.name}?") },
            text = { androidx.compose.material3.Text("Check the suggested region against your electricity account.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = onConfirmSuggestedRegion) {
                    androidx.compose.material3.Text("Use region")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = onDismissSuggestedRegion) {
                    androidx.compose.material3.Text("Choose manually")
                }
            },
        )
    }
    when (surface) {
        AgileSurface.Wear -> AgilePricesWearContent(
            showingSetup = showingSetup,
            suggestedRegion = suggestedRegion,
            snapshot = snapshot,
            settings = settings,
            now = now,
            busy = busy,
            findingRegion = findingRegion,
            message = message,
            onSelectRegion = onSelectRegion,
            onRefresh = onRefresh,
            onLoadDurationChanged = onLoadDurationChanged,
            onSearchHorizonChanged = onSearchHorizonChanged,
            onChangeRegion = onChangeRegion,
            onConfirmSuggestedRegion = onConfirmSuggestedRegion,
            onDismissSuggestedRegion = onDismissSuggestedRegion,
            onSuggestRegion = onSuggestRegion,
            onCancelLocationLookup = onCancelLocationLookup,
        )
        AgileSurface.Phone -> AgilePricesPhoneContent(
            showingSetup = showingSetup,
            widthClass = adaptiveWidthClass,
            snapshot = snapshot,
            settings = settings,
            now = now,
            busy = busy,
            findingRegion = findingRegion,
            message = message,
            onSelectRegion = onSelectRegion,
            onRefresh = onRefresh,
            onLoadDurationChanged = onLoadDurationChanged,
            onSearchHorizonChanged = onSearchHorizonChanged,
            onChangeRegion = onChangeRegion,
            onSuggestRegion = onSuggestRegion,
            onCancelLocationLookup = onCancelLocationLookup,
            onOpenNegativePriceAlertSettings = onOpenNegativePriceAlertSettings,
        )
    }
}

@Composable
internal fun AgilePricesWearContent(
    showingSetup: Boolean,
    suggestedRegion: ElectricityRegion?,
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    now: Instant,
    busy: Boolean,
    findingRegion: Boolean,
    message: String?,
    onSelectRegion: (ElectricityRegion) -> Unit,
    onRefresh: () -> Unit,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
    onChangeRegion: () -> Unit,
    onConfirmSuggestedRegion: () -> Unit,
    onDismissSuggestedRegion: () -> Unit,
    onSuggestRegion: () -> Unit,
    onCancelLocationLookup: () -> Unit,
) {
    AgileWearTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            if (showingSetup) {
                WearRegionSetupScreen(
                    busy = busy,
                    findingRegion = findingRegion,
                    message = message,
                    suggestedRegion = suggestedRegion,
                    onSelectRegion = onSelectRegion,
                    onSuggestRegion = onSuggestRegion,
                    onCancelLocationLookup = onCancelLocationLookup,
                    onConfirmSuggestedRegion = onConfirmSuggestedRegion,
                    onDismissSuggestedRegion = onDismissSuggestedRegion,
                )
            } else {
                WearPriceScreen(
                    snapshot = snapshot,
                    settings = settings,
                    now = now,
                    busy = busy,
                    message = message,
                    onRefresh = onRefresh,
                    onLoadDurationChanged = onLoadDurationChanged,
                    onSearchHorizonChanged = onSearchHorizonChanged,
                    onChangeRegion = onChangeRegion,
                )
            }
        }
    }
}

@Composable
private fun AgileWearTheme(content: @Composable () -> Unit) {
    val dynamicColorScheme = dynamicColorScheme(LocalContext.current)
    if (dynamicColorScheme != null) {
        MaterialTheme(colorScheme = dynamicColorScheme, content = content)
    } else {
        MaterialTheme(content = content)
    }
}

@Composable
internal fun RegionSetupScreen(
    busy: Boolean,
    findingRegion: Boolean = false,
    message: String?,
    onSelectRegion: (ElectricityRegion) -> Unit,
    onSuggestRegion: () -> Unit = {},
    onCancelLocationLookup: () -> Unit = {},
) {
    WearRegionSetupScreen(
        busy = busy,
        findingRegion = findingRegion,
        message = message,
        onSelectRegion = onSelectRegion,
        onSuggestRegion = onSuggestRegion,
        onCancelLocationLookup = onCancelLocationLookup,
    )
}

@Composable
internal fun WearRegionSetupScreen(
    busy: Boolean,
    findingRegion: Boolean = false,
    message: String?,
    suggestedRegion: ElectricityRegion? = null,
    onSelectRegion: (ElectricityRegion) -> Unit,
    onSuggestRegion: () -> Unit = {},
    onCancelLocationLookup: () -> Unit = {},
    onConfirmSuggestedRegion: () -> Unit = {},
    onDismissSuggestedRegion: () -> Unit = {},
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(suggestedRegion) { scrollState.scrollTo(0) }
    var choosingManually by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onRotaryScrollEvent {
                    scope.launch { scrollState.scrollBy(it.verticalScrollPixels) }
                    true
                }
                .focusRequester(focusRequester)
                .focusable()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Choose region",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (message != null) {
                Text(
                    text = message,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (suggestedRegion != null) {
                Text("Suggested region", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(suggestedRegion.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Check this against your electricity account.", fontSize = 11.sp, textAlign = TextAlign.Center)
                PillAction("Use ${suggestedRegion.name}", enabled = !busy, onClick = onConfirmSuggestedRegion)
                PillAction("Choose manually", enabled = !busy, onClick = { choosingManually = true; onDismissSuggestedRegion() }, filled = false)
            } else {
                PillAction(
                    text = if (findingRegion) "Cancel location lookup" else "Use my location",
                    enabled = !busy || findingRegion,
                    onClick = if (findingRegion) onCancelLocationLookup else onSuggestRegion,
                    filled = false,
                )
                PillAction(
                    text = if (choosingManually) "Hide regions" else "Choose manually",
                    enabled = !busy || findingRegion,
                    onClick = { if (findingRegion) onCancelLocationLookup(); choosingManually = !choosingManually },
                )
                Text("Location used once on this watch.", fontSize = 10.sp, textAlign = TextAlign.Center)
                if (choosingManually) {
                    ukElectricityRegions.forEach { region ->
                        PillAction(
                            text = region.name,
                            enabled = !busy || findingRegion,
                            onClick = { onSelectRegion(region) },
                        )
                    }
                }
            }
        }
        ScrollIndicator(
            state = scrollState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .testTag("setup_scroll_indicator"),
        )
    }
}

@Composable
internal fun PriceScreen(
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    now: Instant,
    busy: Boolean,
    message: String?,
    onRefresh: () -> Unit,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
    onChangeRegion: () -> Unit,
) {
    WearPriceScreen(
        snapshot = snapshot,
        settings = settings,
        now = now,
        busy = busy,
        message = message,
        onRefresh = onRefresh,
        onLoadDurationChanged = onLoadDurationChanged,
        onSearchHorizonChanged = onSearchHorizonChanged,
        onChangeRegion = onChangeRegion,
    )
}

@Composable
internal fun WearPriceScreen(
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    now: Instant,
    busy: Boolean,
    message: String?,
    onRefresh: () -> Unit,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
    onChangeRegion: () -> Unit,
    recover: suspend (android.content.Context) -> Unit = ::recoverWearPrices,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val needsConnection = context.isWatchDevice() && settings.needsWearConnectionRecovery(now)
    var recoveryAttempt by remember { mutableStateOf(0) }
    var connecting by remember { mutableStateOf(false) }
    var recoveryMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(needsConnection, settings.selectedTariffCode, recoveryAttempt, lifecycleOwner) {
        if (needsConnection) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                connecting = true
                recoveryMessage = "Connecting to update prices…"
                try {
                    runCatchingPreservingCancellation { recover(context) }
                        .onSuccess { recoveryMessage = "No current price returned. Try again later." }
                        .onFailure { recoveryMessage = "Prices unavailable. Connect to the internet and retry." }
                } finally {
                    connecting = false
                }
                // One bounded attempt per visible session, or explicit Retry.
                kotlinx.coroutines.awaitCancellation()
            }
        } else {
            recoveryMessage = null
        }
    }
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var showRun by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    var planningPicker by remember { mutableStateOf<PlanningField?>(null) }

    LaunchedEffect(settingsOpen, planningPicker) {
        if (!settingsOpen && planningPicker == null) focusRequester.requestFocus()
    }

    BackHandler(settingsOpen || planningPicker != null) {
        planningPicker = null
        settingsOpen = false
    }
    planningPicker?.let { picker ->
        PlanningPicker(settings, picker) { minutes ->
            if (picker == PlanningField.Run) onLoadDurationChanged(minutes) else onSearchHorizonChanged(minutes)
            planningPicker = null
        }
        return
    }
    if (settingsOpen) {
        WearSettingsScreen(
            settings = settings,
            busy = busy || connecting,
            status = when {
                needsConnection -> recoveryMessage
                else -> message ?: snapshot.message ?: snapshot.secondaryStatusText()
            },
            onBack = { settingsOpen = false },
            onRefresh = { if (needsConnection) recoveryAttempt++ else onRefresh() },
            onChangeRegion = onChangeRegion,
            onWifi = if (needsConnection) ({ openWearWifiSettings(context) }) else null,
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .onRotaryScrollEvent {
                    scope.launch { listState.scrollBy(it.verticalScrollPixels) }
                    true
                }
                .focusRequester(focusRequester)
                .focusable()
                .testTag("price_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                PriceHeader(
                    snapshot = snapshot,
                    now = now,
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PlanningField.entries.forEach { field ->
                        val minutes = field.minutes(settings)
                        val value = Duration.ofMinutes(minutes.toLong()).toCompactDurationText()
                        Box(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(role = Role.Button, onClickLabel = "Change ${field.title}") {
                                    planningPicker = field
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .padding(vertical = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(field.title, fontSize = 10.sp, lineHeight = 12.sp,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Text(value, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
                }
            }
            if (snapshot.sparklinePrices.isNotEmpty()) {
                item {
                    PriceSparkline(
                        prices = snapshot.sparklinePrices,
                        bestWindow = snapshot.bestWindow,
                        showRun = showRun,
                        onToggle = { showRun = !showRun },
                        now = now,
                    )
                }
            }
            item {
                PillAction(
                    text = "Settings",
                    enabled = true,
                    onClick = { settingsOpen = true },
                    modifier = Modifier.testTag("wear_settings_action"),
                    filled = false,
                )
            }
            item {
                val status = if (needsConnection) recoveryMessage ?: "Connect to update prices"
                    else message ?: snapshot.message ?: snapshot.secondaryStatusText()
                Text(status, fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center,
                    color = if (needsConnection || snapshot.status in listOf(SnapshotStatus.Stale, SnapshotStatus.Error))
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("wear_status"))
            }
        }
        ScrollIndicator(
            state = listState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .testTag("price_scroll_indicator"),
        )
    }
}

internal fun planningOptions(run: Boolean, duration: Int, horizon: Int): List<Int> =
    if (run) (30..minOf(horizon, 480) step 30).toList()
    else (minimumSearchMinutes(duration)..1440 step 60).toList()

private enum class PlanningField(val title: String) {
    Run("Run time"), Search("Search");

    fun minutes(settings: AgileSettings) =
        if (this == Run) settings.loadDurationMinutes else settings.searchHorizonMinutes
}

@Composable
private fun PlanningPicker(settings: AgileSettings, field: PlanningField, onConfirm: (Int) -> Unit) {
    val options = planningOptions(field == PlanningField.Run, settings.loadDurationMinutes, settings.searchHorizonMinutes)
    val value = field.minutes(settings)
    val state = rememberPickerState(
        initialNumberOfOptions = options.size,
        initiallySelectedIndex = options.indexOf(value).coerceAtLeast(0),
        shouldRepeatOptions = false,
    )
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun label(index: Int) = Duration.ofMinutes(options[index].toLong()).toCompactDurationText()
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(field.title, style = MaterialTheme.typography.labelMedium)
        Picker(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth().focusRequester(focus).testTag("time_picker"),
            contentDescription = { label(state.selectedOptionIndex) },
        ) { index -> Text(label(index), style = MaterialTheme.typography.titleMedium) }
        PillAction("Confirm", enabled = !state.isScrollInProgress, onClick = {
            val selected = options[state.selectedOptionIndex]
            onConfirm(selected)
        })
    }
}

@Composable
private fun WearSettingsScreen(
    settings: AgileSettings,
    busy: Boolean,
    status: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onChangeRegion: () -> Unit,
    onWifi: (() -> Unit)?,
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().focusRequester(focus).onRotaryScrollEvent { scope.launch { scrollState.scrollBy(it.verticalScrollPixels) }; true }
            .focusable().verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Settings", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            PillAction(if (busy) "Refreshing…" else "Refresh", enabled = !busy, modifier = Modifier.testTag("refresh_action"), onClick = onRefresh, filled = false)
            status?.let { Text(it, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.testTag("refresh_status").semantics { liveRegion = LiveRegionMode.Polite }) }
            onWifi?.let { PillAction("Wi-Fi settings", onClick = it, filled = false) }
            Text("${settings.selectedRegionCode?.let { regionCodeToName[it] ?: it } ?: "No region"} · ${settings.selectedTariffCode ?: "No tariff"}", fontSize = 10.sp, textAlign = TextAlign.Center)
            PillAction("Change region", onClick = onChangeRegion, filled = false)
            PillAction("Back to prices", onClick = onBack, filled = false)
        }
        ScrollIndicator(state = scrollState, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun PriceSparkline(
    bestWindow: BestWindow?,
    showRun: Boolean,
    onToggle: () -> Unit,
    prices: List<PriceWindow>,
    now: Instant,
) {
    val visiblePrices = wearChartPrices(prices, now)
    if (visiblePrices.isEmpty()) return
    val cheapest = lowestInterval(visiblePrices)
    val last = visiblePrices.last().validTo
    val label = sparklineLabel(visiblePrices, now)
    val availableRun = bestWindow?.takeIf { it.start >= now && it.end <= last && it.start < it.end }
    val run = availableRun?.takeIf { showRun }
    val runRange = run?.let { formatWindowRange(it.start, it.end, now) }
    val average = run?.averagePricePencePerKwh?.formatPrice()
    val peak = visiblePrices.maxOf { it.pricePencePerKwh }
    val range = formatWindowRange(cheapest.validFrom, cheapest.validTo, now)
    val scale = wearSparklineScale(visiblePrices)
    val minPrice = scale.minimum
    val maxPrice = scale.maximum
    val priceRange = (maxPrice - minPrice).takeIf { it > 0.0 } ?: 1.0
    val lineColor = MaterialTheme.colorScheme.primary
    val markerColor = MaterialTheme.colorScheme.onSurface
    val baselineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val highlightColor = MaterialTheme.colorScheme.tertiary
    val panelColor = MaterialTheme.colorScheme.surfaceContainer

    val summary = "$label. Cheapest $range at ${minPrice.formatPrice()} pence per kilowatt hour. " +
        "Highest ${peak.formatPrice()} pence per kilowatt hour." +
        if (run != null) " Best run $runRange, average $average pence per kilowatt hour." else ""
    val toggle = if (availableRun == null) Modifier else Modifier.clickable(
        role = Role.Button,
        onClickLabel = if (run != null) "Show lowest price interval" else "Show best run",
        onClick = onToggle,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(panelColor)
            .testTag("price_sparkline")
            .then(toggle)
            .semantics { contentDescription = summary }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("Low ${minPrice.formatPrice()}p · High ${peak.formatPrice()}p",
            fontSize = 10.sp, lineHeight = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Canvas(Modifier.fillMaxWidth().height(48.dp)) {
            val span = Duration.between(now, last).toMillis().coerceAtLeast(1)
            fun x(time: Instant) = size.width * Duration.between(now, time).toMillis() / span
            val inset = 5.dp.toPx()
            for (quarter in 1..3) {
                val tick = size.width * quarter / 4
                drawLine(baselineColor.copy(alpha = 0.25f), Offset(tick, 0f), Offset(tick, size.height), 1.dp.toPx())
            }
            fun y(price: Double) = if (maxPrice == minPrice) size.height / 2 else
                inset + (size.height - 2 * inset) * ((maxPrice - price) / priceRange).toFloat()
            if (scale.showsZeroBaseline) {
                drawLine(baselineColor, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx())
            }
            val centre = (x(cheapest.validFrom) + x(cheapest.validTo)) / 2
            if (run != null) {
                val left = x(run.start)
                val right = x(run.end)
                val mid = (left + right) / 2
                drawLine(highlightColor.copy(alpha = 0.28f), Offset(mid, 0f), Offset(mid, size.height), right - left)
                drawLine(highlightColor, Offset(left, 1.5.dp.toPx()), Offset(right, 1.5.dp.toPx()), 3.dp.toPx())
            } else {
                drawLine(highlightColor.copy(alpha = 0.4f), Offset(centre, 0f),
                    Offset(centre, size.height), maxOf(10.dp.toPx(), x(cheapest.validTo) - x(cheapest.validFrom)))
            }
            visiblePrices.forEachIndexed { index, slot ->
                val start = Offset(x(slot.validFrom), y(slot.pricePencePerKwh))
                val previous = visiblePrices.getOrNull(index - 1)
                if (previous?.validTo == slot.validFrom) {
                    drawLine(lineColor, Offset(start.x, y(previous.pricePencePerKwh)), start, 1.5.dp.toPx())
                }
                drawLine(if (slot.pricePencePerKwh <= 0) highlightColor else lineColor,
                    start, Offset(x(slot.validTo), start.y), 2.dp.toPx())
            }
            val radius = 4.dp.toPx()
            val marker = Offset(centre.coerceIn(radius, size.width - radius), y(minPrice))
            drawCircle(panelColor, radius + 1.dp.toPx(), marker)
            drawCircle(markerColor, radius, marker)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Now", Modifier.weight(1f), fontSize = 10.sp, lineHeight = 12.sp)
            Text(formatTime(now.plus(Duration.between(now, last).dividedBy(2))),
                fontSize = 10.sp, lineHeight = 12.sp)
            Text(formatTime(last), Modifier.weight(1f), fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.End)
        }
        Text(
            if (run != null) "Best run $runRange" else "Lowest $range",
            fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold,
            color = if (run != null) highlightColor else markerColor,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
        if (availableRun != null) {
            Text(
                if (run != null) "${average}p avg · Tap for low" else "Tap for best run",
                fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun lowestInterval(prices: List<PriceWindow>): PriceWindow {
    val lowest = prices.minBy { it.pricePencePerKwh }
    var end = lowest.validTo
    for (slot in prices.drop(prices.indexOf(lowest) + 1)) {
        if (slot.validFrom != end || slot.pricePencePerKwh != lowest.pricePencePerKwh) break
        end = slot.validTo
    }
    return lowest.copy(validTo = end)
}

internal fun wearChartPrices(prices: List<PriceWindow>, now: Instant): List<PriceWindow> {
    val end = now.plus(Duration.ofHours(24))
    return prices.filter { it.validTo > now && it.validFrom < end }
        .map { it.copy(validFrom = maxOf(now, it.validFrom), validTo = minOf(end, it.validTo)) }
}

internal data class WearSparklineScale(
    val minimum: Double,
    val maximum: Double,
    val showsZeroBaseline: Boolean,
)

internal fun wearSparklineScale(prices: List<PriceWindow>): WearSparklineScale {
    val dataMinimum = prices.minOf { it.pricePencePerKwh }
    val dataMaximum = prices.maxOf { it.pricePencePerKwh }
    val showsZeroBaseline = dataMinimum < 0.0
    return WearSparklineScale(
        minimum = dataMinimum,
        maximum = if (showsZeroBaseline) maxOf(0.0, dataMaximum) else dataMaximum,
        showsZeroBaseline = showsZeroBaseline,
    )
}

internal fun sparklineLabel(prices: List<PriceWindow>, now: Instant): String {
    return "Next ${Duration.between(now, prices.last().validTo).toCompactDurationText()}"
}

@Composable
private fun PriceHeader(
    snapshot: PriceSnapshot,
    now: Instant,
) {
    val timerPresentation = snapshot.wearTimerPresentation(now)
    val enlargedText = LocalDensity.current.fontScale > 1f
    val currentPrice = snapshot.currentPrice?.pricePencePerKwh
    val currentPriceColor = when {
        currentPrice == null || snapshot.status != SnapshotStatus.Loaded -> MaterialTheme.colorScheme.error
        currentPrice <= 0.0 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = Modifier
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = snapshot.primaryPriceValueForApp(),
            fontSize = if (enlargedText) 24.sp else 27.sp,
            lineHeight = if (enlargedText) 26.sp else 29.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = currentPriceColor,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = snapshot.primaryPriceCaption(),
            lineHeight = 13.sp,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            if (timerPresentation.comparison == null && timerPresentation.timers.isEmpty()) {
                Text("No complete window", fontSize = 10.sp, textAlign = TextAlign.Center)
            }
            timerPresentation.comparison?.let { RecommendationLine(it, enlargedText, comparison = true) }
            timerPresentation.timers.forEach { RecommendationLine(it, enlargedText) }
        }
    }
}

@Composable
private fun RecommendationLine(row: WearTimerRow, enlarged: Boolean, comparison: Boolean = false) {
    val color = if (row.price <= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
    val weight = if (comparison) FontWeight.Medium else FontWeight.SemiBold
    val modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    if (enlarged) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
            Text(row.label, fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(row.average.replace(" avg", "\u00a0avg"), fontSize = 12.sp, lineHeight = 14.sp,
                fontWeight = weight, color = color, textAlign = TextAlign.Center)
        }
    } else {
        BasicText(
            text = row.text,
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall.copy(
                color = color, lineHeight = 16.sp, fontWeight = weight, textAlign = TextAlign.Center,
            ),
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 13.sp, stepSize = 0.5.sp),
            maxLines = 1,
        )
    }
}

@Composable
private fun PillAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = true,
) {
    val background = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainer
        filled -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val foreground = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
        filled -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = foreground,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

fun Double.formatPrice(): String =
    String.format(Locale.UK, "%.1f", this)

fun formatTime(instant: Instant): String =
    timeFormatter.format(instant.atZone(ZoneId.systemDefault()))

fun formatDateTime(instant: Instant): String =
    dateTimeFormatter.format(instant.atZone(ZoneId.systemDefault()))

fun formatWindowRange(
    start: Instant,
    end: Instant,
    reference: Instant = Instant.now(),
): String {
    val zone = ZoneId.systemDefault()
    val startDateTime = start.atZone(zone)
    val endDateTime = end.atZone(zone)
    val startDate = startDateTime.toLocalDate()
    val referenceDate = reference.atZone(zone).toLocalDate()
    val formatter = if (startDateTime.needsZoneDisambiguation(zone, endDateTime)) {
        ambiguousTimeFormatter
    } else {
        timeFormatter
    }
    val prefix = when (startDate) {
        referenceDate -> ""
        referenceDate.plusDays(1) -> "Tomorrow "
        else -> "${dateFormatter.format(startDateTime)} "
    }
    return "$prefix${formatter.format(startDateTime)}-${formatter.format(endDateTime)}"
}

private fun ZonedDateTime.needsZoneDisambiguation(
    zone: ZoneId,
    end: ZonedDateTime,
): Boolean {
    val rules = zone.rules
    return rules.getValidOffsets(toLocalDateTime()).size > 1 ||
        rules.getValidOffsets(end.toLocalDateTime()).size > 1 ||
        !end.toLocalDateTime().isAfter(toLocalDateTime())
}

private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
private val ambiguousTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm z", Locale.UK)
private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.UK)
private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

@Preview
@Composable
private fun PriceScreenPreview() {
    MaterialTheme {
        WearPriceScreen(
            snapshot = PriceSnapshot(
                currentPrice = PriceWindow(Instant.now(), Instant.now().plusSeconds(1800), 8.2),
                bestWindow = BestWindow(Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200), -1.4),
                fetchedAt = Instant.now(),
                validUntil = Instant.now().plusSeconds(86400),
                status = SnapshotStatus.Loaded,
                upcoming = emptyList(),
            ),
            settings = AgileSettings("_C", "E-1R-AGILE-24-10-01-C", 60, 480, emptyList(), Instant.now(), null),
            now = Instant.now(),
            busy = false,
            message = null,
            onRefresh = {},
            onLoadDurationChanged = {},
            onSearchHorizonChanged = {},
            onChangeRegion = {},
        )
    }
}

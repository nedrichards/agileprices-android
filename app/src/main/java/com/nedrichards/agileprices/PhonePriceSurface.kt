// Both flavors share this source; chooseSurface routes watch devices to the Wear UI.
@file:SuppressLint("WearMaterialTheme")

package com.nedrichards.agileprices

import android.annotation.SuppressLint
import android.graphics.Paint as AndroidPaint
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun AgilePricesPhoneContent(
    showingSetup: Boolean,
    widthClass: AdaptiveWidthClass,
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
    onSuggestRegion: () -> Unit,
    onCancelLocationLookup: () -> Unit,
    onOpenNegativePriceAlertSettings: () -> Unit,
) {
    AgilePhoneTheme {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { innerPadding ->
            if (showingSetup) {
                PhoneRegionSetupScreen(
                    widthClass = widthClass,
                    busy = busy,
                    findingRegion = findingRegion,
                    message = message ?: snapshot.message,
                    onSelectRegion = onSelectRegion,
                    onSuggestRegion = onSuggestRegion,
                    onCancelLocationLookup = onCancelLocationLookup,
                    modifier = Modifier.padding(innerPadding),
                )
            } else {
                PhonePriceScreen(
                    widthClass = widthClass,
                    snapshot = snapshot,
                    settings = settings,
                    now = now,
                    busy = busy,
                    message = message,
                    onRefresh = onRefresh,
                    onLoadDurationChanged = onLoadDurationChanged,
                    onSearchHorizonChanged = onSearchHorizonChanged,
                    onChangeRegion = onChangeRegion,
                    onOpenNegativePriceAlertSettings = onOpenNegativePriceAlertSettings,
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
    }
}

@Composable
private fun AgilePhoneTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}

@Composable
internal fun PhoneRegionSetupScreen(
    widthClass: AdaptiveWidthClass,
    busy: Boolean,
    findingRegion: Boolean = false,
    message: String?,
    onSelectRegion: (ElectricityRegion) -> Unit,
    onSuggestRegion: () -> Unit = {},
    onCancelLocationLookup: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp)
    val regionButton: @Composable (ElectricityRegion) -> Unit = { region ->
        Button(
            onClick = { onSelectRegion(region) },
            enabled = !busy || findingRegion,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = region.name,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Start,
            )
        }
    }

    if (widthClass != AdaptiveWidthClass.Compact) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 220.dp),
            modifier = modifier
                .fillMaxSize()
                .testTag("phone_setup_grid"),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "Choose region",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (message != null) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "Optional. Uses one location fix locally and does not store it. Check the suggestion against your electricity account.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                OutlinedButton(
                    onClick = if (findingRegion) onCancelLocationLookup else onSuggestRegion,
                    enabled = !busy || findingRegion,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (findingRegion) "Cancel location lookup" else "Use my location") }
            }
            items(ukElectricityRegions) { region -> regionButton(region) }
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("phone_setup_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                text = "Choose region",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (message != null) {
            item {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Text(
                text = "Optional. Uses one location fix locally and does not store it. Check the suggestion against your electricity account.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            OutlinedButton(
                onClick = if (findingRegion) onCancelLocationLookup else onSuggestRegion,
                enabled = !busy || findingRegion,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (findingRegion) "Cancel location lookup" else "Use my location") }
        }
        items(ukElectricityRegions) { region ->
            regionButton(region)
        }
    }
}

@Composable
internal fun PhonePriceScreen(
    widthClass: AdaptiveWidthClass,
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    now: Instant,
    busy: Boolean,
    message: String?,
    onRefresh: () -> Unit,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
    onChangeRegion: () -> Unit,
    onOpenNegativePriceAlertSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (widthClass) {
        AdaptiveWidthClass.Compact -> CompactPhonePriceScreen(
            snapshot = snapshot,
            settings = settings,
            now = now,
            busy = busy,
            message = message,
            onRefresh = onRefresh,
            onLoadDurationChanged = onLoadDurationChanged,
            onSearchHorizonChanged = onSearchHorizonChanged,
            onChangeRegion = onChangeRegion,
            onOpenNegativePriceAlertSettings = onOpenNegativePriceAlertSettings,
            modifier = modifier,
        )
        AdaptiveWidthClass.Medium,
        AdaptiveWidthClass.Expanded -> WidePhonePriceScreen(
            widthClass = widthClass,
            snapshot = snapshot,
            settings = settings,
            now = now,
            busy = busy,
            message = message,
            onRefresh = onRefresh,
            onLoadDurationChanged = onLoadDurationChanged,
            onSearchHorizonChanged = onSearchHorizonChanged,
            onChangeRegion = onChangeRegion,
            onOpenNegativePriceAlertSettings = onOpenNegativePriceAlertSettings,
            modifier = modifier,
        )
    }
}

@Composable
private fun CompactPhonePriceScreen(
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    now: Instant,
    busy: Boolean,
    message: String?,
    onRefresh: () -> Unit,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
    onChangeRegion: () -> Unit,
    onOpenNegativePriceAlertSettings: () -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("phone_compact_price_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            PhonePriceHero(snapshot = snapshot)
        }
        item {
            PhoneBestWindowPanel(
                snapshot = snapshot,
                loadDurationMinutes = settings.loadDurationMinutes,
                now = now,
            )
        }
        item {
            PhoneControlsPanel(
                settings = settings,
                onLoadDurationChanged = onLoadDurationChanged,
                onSearchHorizonChanged = onSearchHorizonChanged,
            )
        }
        if (snapshot.sparklinePrices.isNotEmpty()) {
            item {
                PhoneInteractivePriceGraph(
                    prices = snapshot.sparklinePrices,
                    bestWindow = snapshot.bestWindow,
                    now = now,
                )
            }
        }
        item {
            PhoneStatusAndSetupPanel(
                snapshot = snapshot,
                settings = settings,
                busy = busy,
                message = message,
                onRefresh = onRefresh,
                onChangeRegion = onChangeRegion,
                onOpenNegativePriceAlertSettings = onOpenNegativePriceAlertSettings,
            )
        }
    }
}

@Composable
private fun WidePhonePriceScreen(
    widthClass: AdaptiveWidthClass,
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    now: Instant,
    busy: Boolean,
    message: String?,
    onRefresh: () -> Unit,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
    onChangeRegion: () -> Unit,
    onOpenNegativePriceAlertSettings: () -> Unit,
    modifier: Modifier,
) {
    val graphPaneWeight = if (widthClass == AdaptiveWidthClass.Expanded) 1.65f else 1.3f
    val graphHeight = if (widthClass == AdaptiveWidthClass.Expanded) 240.dp else 200.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("phone_desktop_workspace"),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 1280.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(20.dp)
                .testTag("phone_two_pane"),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusGroup()
                    .testTag("phone_planning_pane"),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item { PhonePriceHero(snapshot = snapshot) }
                item {
                    PhoneBestWindowPanel(
                        snapshot = snapshot,
                        loadDurationMinutes = settings.loadDurationMinutes,
                        now = now,
                    )
                }
                item {
                    PhoneStatusAndSetupPanel(
                        snapshot = snapshot,
                        settings = settings,
                        busy = busy,
                        message = message,
                        onRefresh = onRefresh,
                        onChangeRegion = onChangeRegion,
                        onOpenNegativePriceAlertSettings = onOpenNegativePriceAlertSettings,
                    )
                }
            }
            LazyColumn(
                modifier = Modifier
                    .weight(graphPaneWeight)
                    .fillMaxHeight()
                    .focusGroup()
                    .testTag("phone_graph_pane"),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (snapshot.sparklinePrices.isNotEmpty()) {
                    item {
                        PhoneInteractivePriceGraph(
                            prices = snapshot.sparklinePrices,
                            bestWindow = snapshot.bestWindow,
                            now = now,
                            chartHeight = graphHeight,
                            graphHorizon = Duration.ofHours(30),
                        )
                    }
                }
                item {
                    PhoneControlsPanel(
                        settings = settings,
                        onLoadDurationChanged = onLoadDurationChanged,
                        onSearchHorizonChanged = onSearchHorizonChanged,
                    )
                }
            }
        }
    }
}

@Composable
private fun PhonePriceHero(
    snapshot: PriceSnapshot,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Agile Prices",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = snapshot.phoneCurrentPriceText(),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("phone_current_price"),
            )
        }
    }
}

@Composable
private fun PhoneBestWindowPanel(
    snapshot: PriceSnapshot,
    loadDurationMinutes: Int,
    now: Instant,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = cheapestWindowLabel(loadDurationMinutes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            val bestWindow = snapshot.bestWindow
            if (bestWindow == null) {
                Text(
                    text = "No complete window",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = snapshot.secondaryStatusText(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = formatWindowRange(bestWindow.start, bestWindow.end, now),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${bestWindow.averagePricePencePerKwh.formatPrice()}p/kWh average",
                    style = MaterialTheme.typography.titleMedium,
                )
                val timerRecommendations = snapshot.timerRecommendationPresentations(now)
                if (timerRecommendations.isNotEmpty()) {
                    timerRecommendations.forEach { recommendation ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = recommendation.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = recommendation.timerValue,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(72.dp),
                                )
                                recommendation.detail?.let { detail ->
                                    TimerDetail(
                                        detail = detail,
                                        label = recommendation.label,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerDetail(
    detail: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = detail,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.semantics {
            contentDescription = detail
        }.testTag("phone_timer_detail_${label.lowercase().replace(' ', '_')}"),
    )
}

@Composable
private fun PhoneInteractivePriceGraph(
    prices: List<PriceWindow>,
    bestWindow: BestWindow?,
    now: Instant,
    chartHeight: Dp = 140.dp,
    graphHorizon: Duration = Duration.ofHours(24),
) {
    val visiblePrices = remember(prices, now, graphHorizon) {
        val end = now.plus(graphHorizon)
        prices.filter { it.validTo > now && it.validFrom < end }
    }
    if (visiblePrices.size < 2) return

    val label = remember(visiblePrices, now) { sparklineLabel(visiblePrices, now) }
    val defaultIndex = visiblePrices.indexOfFirst { it.validFrom <= now && it.validTo > now }
        .takeIf { it >= 0 }
        ?: 0
    var selectedStart by remember(prices) { mutableStateOf<Instant?>(null) }
    val selectedIndex = selectedStart
        ?.let { start -> visiblePrices.indexOfFirst { it.validFrom == start } }
        ?.takeIf { it >= 0 }
        ?: defaultIndex
    val coercedSelectedIndex = selectedIndex.coerceIn(visiblePrices.indices)
    val selectedPrice = visiblePrices[coercedSelectedIndex]
    val cheapestIndex = remember(visiblePrices) {
        visiblePrices.indices.minBy { visiblePrices[it].pricePencePerKwh }
    }
    val cheapestPrice = visiblePrices[cheapestIndex]
    val minPrice = cheapestPrice.pricePencePerKwh
    val maxPrice = remember(visiblePrices) { visiblePrices.maxOf { it.pricePencePerKwh } }
    val priceRange = (maxPrice - minPrice).takeIf { it > 0.0 } ?: 1.0
    val dayTransition = remember(visiblePrices, now) { firstPriceGraphDayTransition(visiblePrices, now) }
    val graphInsights = remember(visiblePrices, now) {
        priceGraphInsights(visiblePrices, cheapestPrice, minPrice, maxPrice, now)
    }
    val lineColor = MaterialTheme.colorScheme.primary
    val markerColor = MaterialTheme.colorScheme.onSurface
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val highlightColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val selectedColor = MaterialTheme.colorScheme.tertiary
    val cheapestColor = MaterialTheme.colorScheme.error
    val density = LocalDensity.current.density
    val dayLabelPaint = remember(baselineColor, density) {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = baselineColor.toArgb()
            textSize = 11f * density
        }
    }
    val zeroLabelPaint = remember(dayLabelPaint) {
        AndroidPaint(dayLabelPaint).apply { textAlign = AndroidPaint.Align.RIGHT }
    }
    val dayDivider = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) }
    val selectedStatus = selectedPrice.bestWindowStatus(bestWindow)
    val selectedPriceText = buildString {
        append(selectedPrice.pricePencePerKwh.formatPrice())
        append("p/kWh")
        if (selectedStatus != null) {
            append(" · ")
            append(selectedStatus)
        }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Upcoming prices",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("phone_selected_price"),
            ) {
                Text(
                    text = formatWindowRange(selectedPrice.validFrom, selectedPrice.validTo, now),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = selectedPriceText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight)
                    .testTag("phone_price_sparkline")
                    .pointerHoverIcon(PointerIcon.Crosshair)
                    .onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            return@onKeyEvent false
                        }
                        when (event.key) {
                            Key.DirectionLeft -> {
                                selectedStart =
                                    visiblePrices[(coercedSelectedIndex - 1).coerceAtLeast(0)].validFrom
                                true
                            }
                            Key.DirectionRight -> {
                                selectedStart =
                                    visiblePrices[(coercedSelectedIndex + 1).coerceAtMost(visiblePrices.lastIndex)].validFrom
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable()
                    .pointerInput(visiblePrices) {
                        fun updateSelection(x: Float) {
                            selectedStart = visiblePrices[
                                x.nearestPriceIndex(width = size.width, slotCount = visiblePrices.size)
                            ].validFrom
                        }
                        detectTapGestures { offset -> updateSelection(offset.x) }
                    }
                    .pointerInput(visiblePrices) {
                        fun updateSelection(x: Float) {
                            selectedStart = visiblePrices[
                                x.nearestPriceIndex(width = size.width, slotCount = visiblePrices.size)
                            ].validFrom
                        }
                        detectHorizontalDragGestures(
                            onDragStart = { offset -> updateSelection(offset.x) },
                            onHorizontalDrag = { change, _ -> updateSelection(change.position.x) },
                        )
                    }
                    .semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            coercedSelectedIndex.toFloat(),
                            0f..visiblePrices.lastIndex.toFloat(),
                            steps = visiblePrices.size - 2,
                        )
                        setProgress { requested ->
                            if (!requested.isFinite()) return@setProgress false
                            val index = requested.roundToInt().coerceIn(visiblePrices.indices)
                            if (index == coercedSelectedIndex) return@setProgress false
                            selectedStart = visiblePrices[index].validFrom
                            true
                        }
                        contentDescription = buildString {
                            append("$label price graph")
                            if (minPrice < 0.0 && maxPrice > 0.0) append(" with zero-price baseline")
                            dayTransition?.let { append(" and ${it.label} boundary") }
                        }
                        stateDescription = "${formatWindowRange(selectedPrice.validFrom, selectedPrice.validTo, now)} " +
                            "at ${selectedPrice.pricePencePerKwh.formatPrice()} pence per kilowatt hour"
                    },
            ) {
                val top = 8f
                val bottom = size.height - 8f
                val plotHeight = bottom - top
                val slotWidth = size.width / visiblePrices.size.toFloat()
                fun xFor(index: Int): Float = slotWidth * (index + 0.5f)
                fun slotStartX(index: Int): Float = slotWidth * index
                fun slotEndX(index: Int): Float = slotWidth * (index + 1)
                fun yFor(price: Double): Float =
                    top + ((maxPrice - price) / priceRange).toFloat() * plotHeight

                val bestStartIndex = bestWindow?.let { window ->
                    visiblePrices.indexOfFirst { it.validTo > window.start && it.validFrom < window.end }
                } ?: -1
                val bestEndIndex = bestWindow?.let { window ->
                    visiblePrices.indexOfLast { it.validTo > window.start && it.validFrom < window.end }
                } ?: -1
                if (bestStartIndex >= 0 && bestEndIndex >= bestStartIndex) {
                    val left = slotStartX(bestStartIndex)
                    val right = slotEndX(bestEndIndex)
                    drawRoundRect(
                        color = highlightColor,
                        topLeft = Offset(left, 0f),
                        size = Size(right - left, size.height),
                        cornerRadius = CornerRadius(8f, 8f),
                    )
                }

                if (minPrice < 0.0 && maxPrice > 0.0) {
                    val zeroY = yFor(0.0)
                    drawLine(
                        color = baselineColor,
                        start = Offset(0f, zeroY),
                        end = Offset(size.width, zeroY),
                        strokeWidth = 1f,
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        "0p",
                        size.width - 4f,
                        (zeroY - 4f).coerceAtLeast(top + 11f * density),
                        zeroLabelPaint,
                    )
                }

                dayTransition?.let { transition ->
                    val boundaryX = slotStartX(transition.index)
                    drawLine(
                        color = baselineColor.copy(alpha = 0.8f),
                        start = Offset(boundaryX, 0f),
                        end = Offset(boundaryX, size.height),
                        strokeWidth = 1f,
                        pathEffect = dayDivider,
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        transition.label,
                        (boundaryX + 5f).coerceAtMost(size.width - dayLabelPaint.measureText(transition.label) - 4f),
                        top + 11f * density,
                        dayLabelPaint,
                    )
                }

                val path = Path()
                visiblePrices.forEachIndexed { index, price ->
                    val pointX = xFor(index)
                    val pointY = yFor(price.pricePencePerKwh)
                    if (index == 0) {
                        path.moveTo(pointX, pointY)
                    } else {
                        path.lineTo(pointX, pointY)
                    }
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 4f),
                )
                drawCircle(
                    color = markerColor,
                    radius = 5f,
                    center = Offset(xFor(0), yFor(visiblePrices.first().pricePencePerKwh)),
                )
                drawCircle(
                    color = cheapestColor,
                    radius = 5.5f,
                    center = Offset(xFor(cheapestIndex), yFor(cheapestPrice.pricePencePerKwh)),
                )
                val selectedX = xFor(coercedSelectedIndex)
                drawLine(
                    color = selectedColor,
                    start = Offset(selectedX, 0f),
                    end = Offset(selectedX, size.height),
                    strokeWidth = 2f,
                )
                drawCircle(
                    color = selectedColor,
                    radius = 7f,
                    center = Offset(selectedX, yFor(selectedPrice.pricePencePerKwh)),
                )
            }
            GraphTimeLabels(
                start = "Current",
                middle = formatTime(visiblePrices[visiblePrices.lastIndex / 2].validFrom),
                end = formatTime(visiblePrices.last().validTo),
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.testTag("phone_price_insights"),
            ) {
                graphInsights.forEachIndexed { index, insight ->
                    Text(
                        text = insight,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (index == 0) {
                            Modifier.testTag("phone_cheapest_price")
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
    }
}

private fun Float.nearestPriceIndex(
    width: Int,
    slotCount: Int,
): Int {
    if (slotCount <= 1 || width <= 0) return 0
    return ((coerceIn(0f, width.toFloat()) / width.toFloat()) * slotCount)
        .toInt()
        .coerceIn(0, slotCount - 1)
}

internal data class PriceGraphDayTransition(
    val index: Int,
    val label: String,
)

internal fun firstPriceGraphDayTransition(
    prices: List<PriceWindow>,
    now: Instant,
    zoneId: ZoneId = ZoneId.systemDefault(),
): PriceGraphDayTransition? {
    if (prices.size < 2) return null

    var previousDate = prices.first().validFrom.atZone(zoneId).toLocalDate()
    val tomorrow = now.atZone(zoneId).toLocalDate().plusDays(1)
    prices.drop(1).forEachIndexed { offset, price ->
        val currentDate = price.validFrom.atZone(zoneId).toLocalDate()
        if (currentDate != previousDate) {
            val label = if (currentDate == tomorrow) {
                "Tomorrow"
            } else {
                currentDate.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            }
            return PriceGraphDayTransition(index = offset + 1, label = label)
        }
        previousDate = currentDate
    }
    return null
}

private fun PriceWindow.bestWindowStatus(bestWindow: BestWindow?): String? {
    if (bestWindow == null) return null
    return if (validTo > bestWindow.start && validFrom < bestWindow.end) {
        "In cheapest run"
    } else {
        null
    }
}

private fun priceGraphInsights(
    prices: List<PriceWindow>,
    cheapestPrice: PriceWindow,
    minPrice: Double,
    maxPrice: Double,
    now: Instant,
): List<String> {
    val insights = mutableListOf(
        "Cheapest visible slot ${formatWindowRange(cheapestPrice.validFrom, cheapestPrice.validTo, now)} · ${cheapestPrice.pricePencePerKwh.formatPrice()}p/kWh",
    )
    val negativeSlots = prices.count { it.pricePencePerKwh < 0.0 }
    if (negativeSlots > 0) {
        val slotText = if (negativeSlots == 1) "half-hour" else "half-hours"
        insights += "Negative prices for $negativeSlots $slotText"
    }
    val swing = maxPrice - minPrice
    if (swing >= 10.0) {
        insights += "Price swing ${swing.formatPrice()}p/kWh across the visible range"
    }
    return insights
}

private fun cheapestWindowLabel(durationMinutes: Int): String =
    "Cheapest ${Duration.ofMinutes(durationMinutes.toLong()).toCompactDurationText()} window"

@Composable
private fun GraphTimeLabels(
    start: String,
    middle: String,
    end: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(start, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(middle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(end, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PhoneControlsPanel(
    settings: AgileSettings,
    onLoadDurationChanged: (Int) -> Unit,
    onSearchHorizonChanged: (Int) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Planning",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            PhoneDurationControl(
                label = "Run time",
                valueText = Duration.ofMinutes(settings.loadDurationMinutes.toLong()).toCompactDurationText(),
                value = settings.loadDurationMinutes,
                range = 30f..480f,
                steps = 14,
                onValueChanged = { onLoadDurationChanged(it.roundToStep(30, 30, 480)) },
            )
            PhoneDurationControl(
                label = "Search horizon",
                valueText = "${settings.searchHorizonMinutes / 60}h",
                value = settings.searchHorizonMinutes,
                range = 60f..1440f,
                steps = 22,
                onValueChanged = { onSearchHorizonChanged(it.roundToStep(60, 60, 1440)) },
            )
        }
    }
}

@Composable
private fun PhoneDurationControl(
    label: String,
    valueText: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChanged: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = onValueChanged,
            valueRange = range,
            steps = steps,
            modifier = Modifier.semantics {
                contentDescription = "Adjust phone $label"
                stateDescription = valueText
            },
        )
    }
}

@Composable
private fun PhoneStatusAndSetupPanel(
    snapshot: PriceSnapshot,
    settings: AgileSettings,
    busy: Boolean,
    message: String?,
    onRefresh: () -> Unit,
    onChangeRegion: () -> Unit,
    onOpenNegativePriceAlertSettings: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (message == null && snapshot.message == null && snapshot.status == SnapshotStatus.Loaded) {
                PhoneSetupLine(
                    "Updated",
                    snapshot.fetchedAt?.let { formatDateTime(it) } ?: "Current price loaded",
                )
            } else {
                Text(
                    text = message ?: snapshot.message ?: snapshot.secondaryStatusText(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PhoneSetupLine("Cache", snapshot.validUntil?.let { "Until ${formatDateTime(it)}" } ?: "No cached rates")
            OutlinedButton(
                onClick = onRefresh,
                enabled = !busy,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("phone_refresh_action"),
            ) {
                Text(if (busy) "Refreshing" else "Refresh")
            }
            val context = LocalContext.current
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            var alertsEnabled by remember(context) {
                mutableStateOf(NegativePriceNotifier.alertsEnabled(context))
            }
            androidx.compose.runtime.DisposableEffect(lifecycleOwner, context) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        alertsEnabled = NegativePriceNotifier.alertsEnabled(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            PhoneSetupLine("Price alerts", if (alertsEnabled) "On" else "Off")
            Text(
                text = "Alerts you while the current price is at or below zero.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onOpenNegativePriceAlertSettings,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("phone_negative_alert_settings"),
            ) {
                Text("Manage price alert settings")
            }
            PhoneSetupLine("Data", "Octopus Energy API")
            PhoneSetupLine("Region", settings.selectedRegionCode?.let { regionCodeToName[it] ?: it } ?: "No region")
            PhoneSetupLine("Tariff", settings.selectedTariffCode ?: "No tariff")
            OutlinedButton(
                onClick = onChangeRegion,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Change region")
            }
        }
    }
}

@Composable
private fun PhoneSetupLine(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun PriceSnapshot.phoneCurrentPriceText(): String =
    if (status == SnapshotStatus.Loaded) {
        currentPrice?.pricePencePerKwh?.let { "${it.formatPrice()}p/kWh" } ?: "--"
    } else {
        primaryPriceValueForApp()
    }

private fun Float.roundToStep(
    step: Int,
    minimum: Int,
    maximum: Int,
): Int {
    val rounded = (this / step).roundToInt() * step
    return rounded.coerceIn(minimum, maximum)
}

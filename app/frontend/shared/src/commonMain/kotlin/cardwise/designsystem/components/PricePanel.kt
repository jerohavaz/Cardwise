package cardwise.designsystem.components

import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.multiplatform.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.multiplatform.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.multiplatform.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.multiplatform.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.multiplatform.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.multiplatform.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.multiplatform.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.multiplatform.cartesian.data.lineSeries
import com.patrykandpatrick.vico.multiplatform.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.multiplatform.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.multiplatform.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.multiplatform.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.multiplatform.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.multiplatform.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.multiplatform.cartesian.marker.CartesianMarkerVisibilityListener
import com.patrykandpatrick.vico.multiplatform.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.multiplatform.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.multiplatform.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.multiplatform.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.multiplatform.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.multiplatform.common.DashedShape
import com.patrykandpatrick.vico.multiplatform.common.Fill
import com.patrykandpatrick.vico.multiplatform.common.Insets
import com.patrykandpatrick.vico.multiplatform.common.data.ExtraStore
import com.patrykandpatrick.vico.multiplatform.common.component.ShapeComponent
import com.patrykandpatrick.vico.multiplatform.common.component.rememberLineComponent
import com.patrykandpatrick.vico.multiplatform.common.component.rememberTextComponent
import cardwise.designsystem.theme.CardwiseTheme

/** Dates of the chart points; stored with the points so both always match. */
private val LabelsKey = ExtraStore.Key<List<String>>()

/**
 * Price history as a line chart (Vico) with a dotted line at the first price.
 * Prices (right) and dates (below) only show while the user holds the chart.
 * [points] are the prices in chronological order, [labels] their dates.
 * Pressing and dragging marks a point; [onSelect] gets its index, or null when released.
 */
@Composable
fun PriceChart(
    points: List<Double>,
    labels: List<String>,
    formatValue: (Double) -> String,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CardwiseTheme.colors
    val modelProducer = remember { CartesianChartModelProducer() }
    LaunchedEffect(points, labels) {
        if (points.isNotEmpty()) {
            modelProducer.runTransaction {
                lineSeries { series(points) }
                extras { it[LabelsKey] = labels }
            }
        }
    }
    val min = points.minOrNull() ?: 0.0
    val max = points.maxOrNull() ?: 1.0
    // Space above and below scales with the price, so cheap and expensive cards look alike;
    // at least 2 % of the price keeps tiny changes from looking like big jumps.
    val padding = maxOf((max - min) * 0.15, max * 0.02)
    val line = LineCartesianLayer.rememberLine(
        fill = remember(colors.blue) { LineCartesianLayer.LineFill.single(Fill(colors.blue)) },
        stroke = LineCartesianLayer.LineStroke.Continuous(thickness = 2.dp, cap = StrokeCap.Round),
    )
    val startLineComponent = rememberLineComponent(
        fill = remember(colors.muted) { Fill(colors.muted) },
        thickness = 1.dp,
        shape = remember { DashedShape(dashLength = 2.dp, gapLength = 4.dp) },
    )
    val start = points.firstOrNull() ?: 0.0
    val startLine = remember(start, startLineComponent) { HorizontalLine(y = { start }, line = startLineComponent) }
    // The axes always take their space, so the chart does not jump; only their labels appear on press.
    var pressed by remember { mutableStateOf(false) }
    // Labels fade in and slide a few dp into place: prices from the right, dates from below.
    val reveal by animateFloatAsState(if (pressed) 1f else 0f, tween(durationMillis = 200))
    val labelStyle = TextStyle(color = colors.muted.copy(alpha = reveal), fontSize = 11.sp)
    val slide = 6.dp
    val priceLabel = rememberAxisLabelComponent(style = labelStyle, margins = Insets(end = slide * reveal))
    // Top and bottom margin always add up to [slide], so the axis keeps its height.
    val dateLabel = rememberAxisLabelComponent(
        style = labelStyle,
        margins = Insets(top = slide * (1 - reveal), bottom = slide * reveal),
    )
    val dot = remember(colors.blue, colors.surface) {
        ShapeComponent(fill = Fill(colors.blue), shape = CircleShape, strokeFill = Fill(colors.surface), strokeThickness = 2.dp)
    }
    val marker = rememberDefaultCartesianMarker(
        // The date moves along a strip above the chart; the space below it keeps the top price label clear.
        label = rememberTextComponent(
            style = TextStyle(color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            margins = Insets(bottom = 10.dp),
        ),
        valueFormatter = remember {
            DefaultCartesianMarker.ValueFormatter { context, targets ->
                context.model.extraStore[LabelsKey][targets.first().x.toInt()]
            }
        },
        indicator = remember(dot) { { _: Color -> dot } },
        indicatorSize = 12.dp,
    )
    // The chart keeps the same listener while dragging, so it always calls the latest onSelect.
    val currentOnSelect by rememberUpdatedState(onSelect)
    val listener = remember {
        object : CartesianMarkerVisibilityListener {
            override fun onShown(marker: CartesianMarker, targets: List<CartesianMarker.Target>) {
                pressed = true
                currentOnSelect(targets.first().x.toInt())
            }

            override fun onUpdated(marker: CartesianMarker, targets: List<CartesianMarker.Target>) =
                currentOnSelect(targets.first().x.toInt())

            override fun onHidden(marker: CartesianMarker) {
                pressed = false
                currentOnSelect(null)
            }
        }
    }
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(
                lineProvider = LineCartesianLayer.LineProvider.series(line),
                rangeProvider = remember(min, max) { CartesianLayerRangeProvider.fixed(minY = min - padding, maxY = max + padding) },
            ),
            endAxis = VerticalAxis.rememberEnd(
                line = null,
                label = priceLabel,
                // Inside the chart, so the prices need no extra space.
                horizontalLabelPosition = VerticalAxis.HorizontalLabelPosition.Inside,
                valueFormatter = remember(formatValue) { CartesianValueFormatter { _, value, _ -> formatValue(value) } },
                tick = null,
                guideline = null,
                itemPlacer = remember { VerticalAxis.ItemPlacer.count(count = { 3 }) },
            ),
            bottomAxis = HorizontalAxis.rememberBottom(
                line = null,
                label = dateLabel,
                valueFormatter = remember {
                    CartesianValueFormatter { context, value, _ -> context.model.extraStore[LabelsKey][value.toInt()] }
                },
                tick = null,
                guideline = null,
                // About four dates, however many points there are.
                itemPlacer = remember(points.size) { HorizontalAxis.ItemPlacer.aligned(spacing = { maxOf(1, points.size / 4) }) },
            ),
            marker = marker,
            markerVisibilityListener = listener,
            decorations = listOf(startLine),
            markerController = CartesianMarkerController.rememberShowOnPress(consumeMoveEvents = true),
        ),
        modelProducer = modelProducer,
        modifier = modifier,
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        zoomState = rememberVicoZoomState(zoomEnabled = false),
    )
}

/**
 * Market panel: label, price, change in the selected range, chart and range tabs.
 * While a point is marked ([onSelectPoint]) the caller shows its date, price and change in the header.
 * With fewer than two [points] the chart area shows [emptyText]; [rangeInfo] stands next to the tabs.
 * [footer] is shown at the bottom of the panel, e.g. to choose what the chart shows.
 */
@Composable
fun PricePanel(
    label: String,
    price: String,
    trend: String?,
    trendPositive: Boolean,
    points: List<Double>,
    labels: List<String>,
    formatValue: (Double) -> String,
    onSelectPoint: (Int?) -> Unit,
    emptyText: String,
    ranges: List<String>,
    selectedRange: Int,
    onSelectRange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    rangeInfo: String? = null,
    footer: @Composable () -> Unit = {},
) {
    val colors = CardwiseTheme.colors
    Panel(modifier) {
        Text(label, style = CardwiseTheme.typography.caption, color = colors.muted)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(price, style = CardwiseTheme.typography.price, color = colors.text, modifier = Modifier.weight(1f))
            if (trend != null) {
                Text(
                    text = (if (trendPositive) "▲ " else "▼ ") + trend,
                    style = CardwiseTheme.typography.labelStrong,
                    color = if (trendPositive) colors.success else colors.danger,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        val chartModifier = Modifier.fillMaxWidth().height(160.dp).padding(top = 11.dp)
        if (points.size < 2) {
            Box(chartModifier, contentAlignment = Alignment.Center) {
                Text(emptyText, style = CardwiseTheme.typography.caption, color = colors.muted)
            }
        } else {
            PriceChart(points, labels, formatValue, onSelectPoint, chartModifier)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ranges.forEachIndexed { index, range ->
                RangeTab(range, selected = index == selectedRange, onClick = { onSelectRange(index) })
            }
            Spacer(Modifier.weight(1f))
            if (rangeInfo != null) {
                Text(rangeInfo, style = CardwiseTheme.typography.caption, color = colors.muted)
            }
        }
        footer()
    }
}

/** Plain text tab; the selected one gets a soft background. */
@Composable
private fun RangeTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = CardwiseTheme.colors
    val shape = CardwiseTheme.shapes.sm
    Text(
        text = text,
        style = CardwiseTheme.typography.labelStrong,
        color = if (selected) colors.text else colors.muted,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.surface2 else Color.Transparent, shape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Preview
@Composable
private fun PricePanelPreview() = PreviewContainer {
    PricePanel(
        label = "Cardmarket-Trend",
        price = "14,80 €",
        trend = "3,41 %",
        trendPositive = true,
        points = listOf(12.1, 12.7, 12.4, 13.3, 14.1, 13.8, 14.8),
        labels = listOf("12.12.", "13.12.", "14.12.", "15.12.", "16.12.", "17.12.", "18.12."),
        formatValue = { "${it.toInt()} €" },
        onSelectPoint = {},
        emptyText = "Noch kein Preisverlauf",
        ranges = listOf("1W", "1M", "Max"),
        selectedRange = 2,
        onSelectRange = {},
        rangeInfo = "seit 19.12.2026",
    )
}

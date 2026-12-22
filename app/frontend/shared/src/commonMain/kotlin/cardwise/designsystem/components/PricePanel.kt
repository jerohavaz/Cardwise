package cardwise.designsystem.components

import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.multiplatform.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.multiplatform.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.multiplatform.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.multiplatform.cartesian.data.lineSeries
import com.patrykandpatrick.vico.multiplatform.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.multiplatform.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.multiplatform.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.multiplatform.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.multiplatform.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.multiplatform.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.multiplatform.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.multiplatform.common.DashedShape
import com.patrykandpatrick.vico.multiplatform.common.Fill
import com.patrykandpatrick.vico.multiplatform.common.component.rememberLineComponent
import cardwise.designsystem.theme.CardwiseTheme

/**
 * Price history as a line chart (Vico) with a dotted line at the first price.
 * [points] are the prices in chronological order.
 */
@Composable
fun PriceChart(
    points: List<Double>,
    modifier: Modifier = Modifier,
) {
    val colors = CardwiseTheme.colors
    val modelProducer = remember { CartesianChartModelProducer() }
    LaunchedEffect(points) {
        if (points.isNotEmpty()) modelProducer.runTransaction { lineSeries { series(points) } }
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
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(
                lineProvider = LineCartesianLayer.LineProvider.series(line),
                rangeProvider = remember(min, max) { CartesianLayerRangeProvider.fixed(minY = min - padding, maxY = max + padding) },
            ),
            decorations = listOf(startLine),
        ),
        modelProducer = modelProducer,
        modifier = modifier,
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        zoomState = rememberVicoZoomState(zoomEnabled = false),
    )
}

/**
 * Market panel: label, price, change in the selected range, chart and range tabs.
 * With fewer than two [points] the chart area shows [emptyText]; [rangeInfo] stands next to the tabs.
 */
@Composable
fun PricePanel(
    label: String,
    price: String,
    trend: String?,
    trendPositive: Boolean,
    points: List<Double>,
    emptyText: String,
    ranges: List<String>,
    selectedRange: Int,
    onSelectRange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    rangeInfo: String? = null,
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
        val chartModifier = Modifier.fillMaxWidth().height(120.dp).padding(top = 11.dp)
        if (points.size < 2) {
            Box(chartModifier, contentAlignment = Alignment.Center) {
                Text(emptyText, style = CardwiseTheme.typography.caption, color = colors.muted)
            }
        } else {
            PriceChart(points, chartModifier)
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
        label = "Cardmarket-Trend · Stand 18.12.2026",
        price = "14,80 €",
        trend = "3,41 %",
        trendPositive = true,
        points = listOf(12.1, 12.7, 12.4, 13.3, 14.1, 13.8, 14.8),
        emptyText = "Noch kein Preisverlauf",
        ranges = listOf("1W", "1M", "Max"),
        selectedRange = 2,
        onSelectRange = {},
        rangeInfo = "seit 19.12.2026",
    )
}

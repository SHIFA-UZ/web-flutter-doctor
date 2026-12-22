package shifa.doctor.ui.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import kotlin.math.ceil

// Finance charts (roadmap 5.3, DOC-8): drawn on a Canvas like ui/analytics/AnalyticsCharts.kt. The widgets format
// nothing: callers pass every text and the axis label function.

class ChartSeries(
    val label: String,
    val color: Color,
)

// One value per series, stacked from the bottom.
class BarGroup(
    val label: String,
    val values: List<Long>,
)

class DonutSlice(
    val label: String,
    val value: Long,
    val color: Color,
)

// A row per item: label, meta, value text, and a horizontal bar split by series (empty parts: an empty track).
class BarRow(
    val label: String,
    val meta: String,
    val value: String,
    val parts: List<Long>,
)

/** Each value as a share of the tallest stack (negatives count as 0); all 0 or empty → all 0, nothing divided. */
internal fun barFractions(
    groups: List<BarGroup>,
    max: Long = stackTop(groups),
): List<List<Float>> = groups.map { g -> g.values.map { if (max > 0) it.coerceAtLeast(0).toFloat() / max else 0f } }

// The tallest stack (negatives count as 0).
private fun stackTop(groups: List<BarGroup>) = groups.maxOfOrNull { g -> g.values.sumOf { it.coerceAtLeast(0) } } ?: 0

/** Degrees per slice, in order; a slice of 0 (or below) gets 0; all 0 → all 0. */
internal fun donutSweeps(values: List<Long>): List<Float> {
    val total = values.sumOf { it.coerceAtLeast(0) }
    return values.map { if (total > 0) 360f * it.coerceAtLeast(0) / total else 0f }
}

/** 0 for no visits, else 0.12 + 0.88 × count / max. */
internal fun heatAlpha(
    count: Int,
    max: Int,
): Float = if (count <= 0 || max <= 0) 0f else HEAT_MIN + (1 - HEAT_MIN) * count / max

/** Bars, stacked when there is more than one series. One series = a plain bar chart. */
@Composable
fun ShifaBarChart(
    series: List<ChartSeries>,
    groups: List<BarGroup>,
    summary: String,
    modifier: Modifier = Modifier,
    selected: Int? = null,
    onSelect: ((Int) -> Unit)? = null,
    axisLabel: (Long) -> String = { it.toString() },
    labelEvery: Int = 1,
) {
    val measurer = rememberTextMeasurer()
    val axis = ShifaTextStyles.caption().copy(color = ShifaColors.Text.Tertiary)
    val grid = ShifaColors.Chart.Grid
    val top = stackTop(groups)
    val fractions = barFractions(groups, top)
    // Split before multiplying: no Long overflow near Long.MAX_VALUE.
    val ticks = (0..GRID_STEPS).map { top / GRID_STEPS * it + top % GRID_STEPS * it / GRID_STEPS }
    val tickTexts = ticks.map(axisLabel)
    val tap =
        if (onSelect == null || groups.isEmpty()) {
            Modifier
        } else {
            Modifier.pointerInput(tickTexts, groups.size, onSelect) {
                detectTapGestures { at ->
                    val left = tickTexts.maxOf { measurer.measure(it, axis).size.width } + GAP.toPx()
                    val slot = (size.width - left) / groups.size
                    if (at.x >= left) onSelect(((at.x - left) / slot).toInt().coerceIn(0, groups.lastIndex))
                }
            }
        }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(ShifaSize.S180)
            .semantics { contentDescription = summary }
            .then(tap),
    ) {
        val gap = GAP.toPx()
        val labels = tickTexts.map { measurer.measure(it, axis) }
        val left = labels.maxOf { it.size.width } + gap
        val bottom = size.height - measurer.measure("0", axis).size.height - gap
        val height = bottom - TOP_GAP.toPx()
        // Five grid lines with their values; an all-0 chart keeps only the 0.
        for (i in ticks.indices) {
            val y = bottom - height * i / GRID_STEPS
            drawLine(grid, Offset(left, y), Offset(size.width, y), ShifaSize.S1.toPx())
            if (top > 0 || i == 0) {
                val t = labels[i]
                drawText(t, topLeft = Offset(left - gap - t.size.width, y - t.size.height / 2))
            }
        }
        if (groups.isEmpty()) return@Canvas
        val slot = (size.width - left) / groups.size
        val barWidth = (slot * BAR_SHARE).coerceAtMost(BAR_MAX.toPx())
        val corner = CornerRadius(BAR_RADIUS.toPx())
        var lastLabelEnd = Float.NEGATIVE_INFINITY
        groups.forEachIndexed { g, group ->
            val alpha = if (selected == null || selected == g) 1f else DIMMED
            val x = left + slot * g + (slot - barWidth) / 2
            // The stack's segments inside one bar with rounded top corners.
            val stack = height * fractions[g].take(series.size).sum()
            val zero = CornerRadius.Zero
            val bar = RoundRect(x, bottom - stack, x + barWidth, bottom, corner, corner, zero, zero)
            clipPath(Path().apply { addRoundRect(bar) }) {
                var y = bottom
                fractions[g].forEachIndexed { s, f ->
                    val color = series.getOrNull(s)?.color ?: return@forEachIndexed
                    if (f <= 0f) return@forEachIndexed
                    val h = height * f
                    y -= h
                    drawRect(color, Offset(x, y), Size(barWidth, h), alpha = alpha)
                }
            }
            // Every n-th label, skipped when it would touch the one before it (large text).
            if (g % labelEvery.coerceAtLeast(1) == 0) {
                val t = measurer.measure(group.label, axis)
                val lx = (x + barWidth / 2 - t.size.width / 2).coerceIn(0f, maxOf(0f, size.width - t.size.width))
                if (lx > lastLabelEnd + gap) {
                    drawText(t, topLeft = Offset(lx, size.height - t.size.height))
                    lastLabelEnd = lx + t.size.width
                }
            }
        }
    }
}

/** A row per item: label, meta, value text, and a horizontal bar split by series. */
@Composable
fun ShifaBarList(
    series: List<ChartSeries>,
    rows: List<BarRow>,
    modifier: Modifier = Modifier,
) {
    val fractions = barFractions(rows.map { BarGroup(it.label, it.parts) })
    val track = ShifaColors.Chart.Grid
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
        rows.forEachIndexed { r, row ->
            Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm)) {
                    Text(
                        row.label,
                        Modifier.weight(1f),
                        style = ShifaTextStyles.legend(),
                        color = ShifaColors.Text.Primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(row.value, style = ShifaTextStyles.legend(), color = ShifaColors.Text.Primary)
                }
                Text(row.meta, style = ShifaTextStyles.caption(), color = ShifaColors.Text.Tertiary)
                // The parts side by side on a rounded track; no parts (the server's "Other" row): the track alone.
                Canvas(Modifier.fillMaxWidth().height(ShifaSize.S8).clip(ShifaRadius.Full).background(track)) {
                    var x = 0f
                    fractions[r].forEachIndexed { s, f ->
                        val color = series.getOrNull(s)?.color ?: return@forEachIndexed
                        if (f <= 0f) return@forEachIndexed
                        val w = size.width * f
                        drawRect(color, Offset(x, 0f), Size(w, size.height))
                        x += w
                    }
                }
            }
        }
    }
}

/** A ring of slices from the top, clockwise, with a title (and a line under it) in its middle. */
@Composable
fun ShifaDonut(
    slices: List<DonutSlice>,
    centerTitle: String,
    summary: String,
    modifier: Modifier = Modifier,
    centerMeta: String? = null,
) {
    val sweeps = donutSweeps(slices.map { it.value })
    val track = ShifaColors.Chart.Grid
    Box(modifier.size(ShifaSize.S160).clearAndSetSemantics { contentDescription = summary }, Alignment.Center) {
        Canvas(Modifier.size(ShifaSize.S160)) {
            val width = RING_WIDTH.toPx()
            val inset = Offset(width / 2, width / 2)
            val ring = Size(size.width - width, size.height - width)
            drawArc(track, 0f, 360f, false, inset, ring, style = Stroke(width))
            var start = -90f
            sweeps.forEachIndexed { i, sweep ->
                if (sweep > 0f) drawArc(slices[i].color, start, sweep, false, inset, ring, style = Stroke(width))
                start += sweep
            }
        }
        Column(
            Modifier.width(ShifaSize.S160 - RING_WIDTH * 2),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                centerTitle,
                style = ShifaTextStyles.panelTitle(),
                color = ShifaColors.Text.Primary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            centerMeta?.let {
                Text(
                    it,
                    style = ShifaTextStyles.caption(),
                    color = ShifaColors.Text.Secondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** cells[row][column] = count; a missing cell counts as 0. */
@Composable
fun ShifaHeatMap(
    rowLabels: List<String>,
    columnLabels: List<String>,
    cells: List<List<Int>>,
    summary: String,
    modifier: Modifier = Modifier,
    color: Color = ShifaColors.Chart.Series1,
) {
    val max = cells.maxOfOrNull { row -> row.maxOrNull() ?: 0 } ?: 0
    val label = ShifaTextStyles.caption()
    // The row labels' column is as wide as the widest one (full weekday names).
    val measurer = rememberTextMeasurer()
    val widest = rowLabels.maxOfOrNull { measurer.measure(it, label).size.width } ?: 0
    val density = LocalDensity.current
    val labelWidth = with(density) { widest.toDp() }
    val headWidth = with(density) { (columnLabels.maxOfOrNull { measurer.measure(it, label).size.width } ?: 0).toDp() }
    val gap = ShifaSpacing.Gap.Xs
    BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary }) {
        // Every n-th column label when they would not fit over their cells (24 hours on a phone).
        val cell = (maxWidth - labelWidth - gap * columnLabels.size) / columnLabels.size.coerceAtLeast(1)
        val every = ceil((headWidth + gap) / (cell + gap).coerceAtLeast(gap)).toInt().coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs)) {
                Box(Modifier.width(labelWidth))
                columnLabels.forEachIndexed { c, text ->
                    Text(
                        if (c % every == 0) text else "",
                        Modifier.weight(1f).wrapContentWidth(unbounded = true),
                        style = label,
                        color = ShifaColors.Text.Tertiary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            rowLabels.forEachIndexed { r, name ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        name,
                        Modifier.width(labelWidth),
                        style = label,
                        color = ShifaColors.Text.Secondary,
                        maxLines = 1,
                    )
                    columnLabels.indices.forEach { c ->
                        val alpha = heatAlpha(cells.getOrNull(r)?.getOrNull(c) ?: 0, max)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(ShifaSize.S20)
                                .background(ShifaColors.Bg.Canvas, ShifaRadius.Xs)
                                .background(color.copy(alpha = alpha), ShifaRadius.Xs),
                        )
                    }
                }
            }
        }
    }
}

/** A colour dot and the label of each series. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLegend(
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
) = FlowRow(
    modifier,
    horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md),
    verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs),
) {
    series.forEach {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(ShifaSize.S10).background(it.color, ShifaRadius.Xs))
            Text(it.label, style = ShifaTextStyles.legend(), color = ShifaColors.Text.Primary)
        }
    }
}

private const val GRID_STEPS = 4 // five lines: 0 and four steps up to the tallest stack
private const val BAR_SHARE = 0.6f // a bar fills this much of its slot
private const val DIMMED = 0.35f // the bars around the selected one
private const val HEAT_MIN = 0.12f
private val GAP = ShifaSize.S8
private val TOP_GAP = ShifaSize.S10
private val BAR_MAX = ShifaSize.S28
private val BAR_RADIUS = ShifaSize.S4
private val RING_WIDTH = ShifaSize.S28

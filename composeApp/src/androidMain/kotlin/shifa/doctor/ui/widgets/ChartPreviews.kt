package shifa.doctor.ui.widgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.ui.theme.Gallery
import shifa.doctor.ui.theme.ShifaColors

// The finance chart kit (DOC-8). Amounts are minor units; the axis prints millions of so'm.
private const val MILLION = 100_000_000L
private val millions: (Long) -> String = { "${it / MILLION}M" }
private val inApp = ChartSeries("In app", ShifaColors.Chart.Series1)
private val atClinic = ChartSeries("At the clinic", ShifaColors.Chart.Series3)
private val weeks = listOf("3 Nov", "10 Nov", "17 Nov", "24 Nov", "1 Dec", "8 Dec", "15 Dec")

@Preview
@Composable
internal fun BarChartPreview() =
    Gallery {
        ShifaBarChart(
            listOf(inApp),
            weeks.zip(listOf(2L, 5L, 3L, 8L, 0L, 6L, 4L)) { w, v -> BarGroup(w, listOf(v * MILLION)) },
            "Collected per week",
            axisLabel = millions,
        )
    }

@Preview
@Composable
internal fun StackedBarChartPreview() =
    Gallery {
        ShifaBarChart(
            listOf(inApp, atClinic),
            weeks.zip(listOf(1L to 1L, 3L to 2L, 2L to 1L, 5L to 3L, 0L to 0L, 2L to 4L, 3L to 1L)) { w, (a, c) ->
                BarGroup(w, listOf(a * MILLION, c * MILLION))
            },
            "Collected per week, in app and at the clinic",
            selected = 3,
            onSelect = {},
            axisLabel = millions,
            labelEvery = 2,
        )
        ChartLegend(listOf(inApp, atClinic))
    }

@Preview
@Composable
internal fun BarListPreview() =
    Gallery {
        ShifaBarList(
            listOf(inApp, atClinic),
            listOf(
                BarRow("Consultation", "12 payments", "2.4M UZS", listOf(15 * MILLION / 10, 9 * MILLION / 10)),
                BarRow(
                    "Dental cleaning and a very long service name",
                    "5 payments",
                    "1.1M UZS",
                    listOf(0, 11 * MILLION / 10),
                ),
                BarRow("X-ray", "3 payments", "450K UZS", listOf(45 * MILLION / 100, 0)),
                BarRow("Other", "4 payments", "300K UZS", emptyList()),
            ),
        )
    }

@Preview
@Composable
internal fun DonutPreview() =
    Gallery {
        ShifaDonut(
            listOf(
                DonutSlice("Dr. Karimova", 5 * MILLION, ShifaColors.Chart.Series1),
                DonutSlice("Dr. Aliev", 3 * MILLION, ShifaColors.Chart.Series2),
                DonutSlice("Dr. Usmonov", 0, ShifaColors.Chart.Series4),
                DonutSlice("Other", MILLION, ShifaColors.Chart.Grid),
            ),
            "9M UZS",
            "Collected by doctor",
            centerMeta = "Collected",
        )
    }

@Preview
@Composable
internal fun HeatMapPreview() =
    Gallery {
        ShifaHeatMap(
            listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"),
            (8..18).map { it.toString().padStart(2, '0') },
            listOf(
                listOf(0, 1, 2, 4, 3, 1, 0, 2, 3, 1, 0),
                listOf(1, 2, 5, 6, 2, 0, 1, 3, 2, 0, 0),
                listOf(0, 0, 3, 8, 4, 1, 2, 2, 1, 1, 0),
                listOf(2, 3, 4, 3, 2, 1, 0, 1, 2, 3, 1),
                listOf(0, 1, 1, 2, 5, 7, 3, 1, 0, 0, 0),
                listOf(0, 0, 1),
            ),
            "Paid visits by weekday and hour",
        )
    }

// Every widget with no data: grid and track only, nothing divided by zero.
@Preview
@Composable
internal fun ChartsEmptyPreview() =
    Gallery {
        ShifaBarChart(listOf(inApp, atClinic), weeks.map { BarGroup(it, listOf(0, 0)) }, "No payments")
        ShifaBarChart(listOf(inApp), emptyList(), "No payments")
        ShifaBarList(listOf(inApp, atClinic), listOf(BarRow("Consultation", "0 payments", "0 UZS", listOf(0, 0))))
        ShifaDonut(emptyList(), "0 UZS", "No payments")
        // All 24 hours on a phone: every other hour is labelled.
        ShifaHeatMap(
            listOf("Monday", "Tuesday"),
            (0..23).map { it.toString().padStart(2, '0') },
            emptyList(),
            "No paid visits",
        )
    }

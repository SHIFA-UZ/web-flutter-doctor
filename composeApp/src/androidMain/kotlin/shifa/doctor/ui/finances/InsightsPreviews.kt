package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.InsightBucket
import shifa.doctor.data.model.InsightDoctor
import shifa.doctor.data.model.InsightDoctors
import shifa.doctor.data.model.InsightHeatCell
import shifa.doctor.data.model.InsightPeriod
import shifa.doctor.data.model.InsightService
import shifa.doctor.data.model.InsightServices
import shifa.doctor.data.model.InsightSums
import shifa.doctor.data.model.Insights
import shifa.doctor.data.model.ToApprove
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.widgets.LocalWideLayout

// The Insights tab (DOC-9) on its own, inside the page's padding. Three months in weeks, in so'm.
private const val M = 100_000_000L // one million so'm in minor units

private val weeks =
    listOf(
        "2026-09-28",
        "2026-10-05",
        "2026-10-12",
        "2026-10-19",
        "2026-10-26",
        "2026-11-02",
        "2026-11-09",
        "2026-11-16",
        "2026-11-23",
        "2026-11-30",
        "2026-12-07",
        "2026-12-14",
        "2026-12-21",
    )

private val insights =
    Insights(
        period = InsightPeriod("3m", timeZone = "Asia/Tashkent", bucket = "WEEK"),
        currency = "UZS",
        collected = InsightSums(41, 12_500 * M / 1000, 30 * M / 100, 2, 12_200 * M / 1000, deltaPercent = 11),
        app = InsightSums(25, 8 * M, 30 * M / 100, 2, 77 * M / 10, sharePercent = 63),
        clinic = InsightSums(16, 45 * M / 10, 0, 0, 45 * M / 10, sharePercent = 37),
        toApprove = ToApprove(4, listOf(CurrencyTotal("UZS", 3, 12 * M / 10))),
        trend =
            weeks.mapIndexed { i, w ->
                val app = (i % 4 + 1) * M / 2
                val clinic = (i % 3) * M / 3
                InsightBucket(w, null, (i % 5 + 1).toLong(), app, clinic, app + clinic)
            },
        byService =
            InsightServices(
                listOf(
                    InsightService("Consultation", 12, 2 * M, 16 * M / 10, 36 * M / 10),
                    InsightService("Dental cleaning", 8, 3 * M / 2, 0, 3 * M / 2),
                    InsightService(null, 5, 0, 9 * M / 10, 9 * M / 10),
                ),
                otherPaymentCount = 3,
                otherCollectedMinor = 4 * M / 10,
            ),
        byDoctor =
            InsightDoctors(
                listOf(
                    InsightDoctor(3, "Bobur Aliyev", 20, 6 * M, 49),
                    InsightDoctor(4, "Nodira Karimova", 15, 5 * M, 41),
                    InsightDoctor(null, null, 4, 9 * M / 10, 7),
                ),
                otherPaymentCount = 2,
                otherCollectedMinor = 3 * M / 10,
            ),
        heatmap =
            listOf(
                InsightHeatCell(1, 9, 7),
                InsightHeatCell(1, 10, 3),
                InsightHeatCell(2, 11, 4),
                InsightHeatCell(3, 9, 2),
                InsightHeatCell(4, 14, 5),
                InsightHeatCell(5, 16, 1),
                InsightHeatCell(6, 10, 2),
            ),
        busiestWeekday = 1,
        busiestHour = 9,
    )

private val shown =
    InsightsUiState(
        doctorOptions = listOf(FinanceOption(3, "Bobur Aliyev"), FinanceOption(4, "Nodira Karimova")),
        data = insights,
        loading = false,
    )

@Composable
private fun Tab(
    state: InsightsUiState,
    wide: Boolean = false,
) = CompositionLocalProvider(LocalWideLayout provides wide) {
    Box(
        Modifier
            .fillMaxSize()
            .background(ShifaColors.Bg.Canvas)
            .padding(if (wide) ShifaSpacing.Inset.Lg else ShifaSpacing.Inset.Md),
    ) { InsightsScreenContent(state, InsightsActions()) }
}

@Preview(widthDp = 402, heightDp = 2600)
@Composable
internal fun InsightsPhonePreview() = PreviewTheme { Tab(shown) }

@Preview(widthDp = 1440, heightDp = 1600)
@Composable
internal fun InsightsWidePreview() = PreviewTheme { Tab(shown, wide = true) }

// The clinic also takes dollars: the currency dropdown, and To approve's second line in the other currency.
@Preview(widthDp = 402, heightDp = 1000)
@Composable
internal fun InsightsOtherCurrenciesPreview() =
    PreviewTheme {
        Tab(
            shown.copy(
                data =
                    insights.copy(
                        otherCurrencies = listOf("USD"),
                        toApprove =
                            ToApprove(
                                5,
                                listOf(CurrencyTotal("UZS", 3, 12 * M / 10), CurrencyTotal("USD", 2, 2_000)),
                            ),
                    ),
            ),
        )
    }

// No payments in the period: zero tiles, every chart card says so.
@Preview(widthDp = 402, heightDp = 1400)
@Composable
internal fun InsightsEmptyPreview() =
    PreviewTheme {
        Tab(
            shown.copy(
                data =
                    Insights(
                        period = InsightPeriod("30d", bucket = "WEEK"),
                        currency = "UZS",
                        trend = weeks.takeLast(5).map { InsightBucket(it) },
                    ),
            ),
        )
    }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun InsightsLoadingPreview() = PreviewTheme { Tab(InsightsUiState()) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun InsightsErrorPreview() =
    PreviewTheme {
        Tab(
            InsightsUiState(
                loading = false,
                error = CodeBanner(Res.string.clinicFinanceLoadFailed, requestId = "req-7f3a"),
            ),
        )
    }

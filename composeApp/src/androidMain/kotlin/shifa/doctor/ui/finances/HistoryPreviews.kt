package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.HistoryPayment
import shifa.doctor.data.model.PaymentTotals
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.widgets.LocalWideLayout
import shifa.doctor.ui.widgets.TableSort

// The History tab (DOC-6) on its own, inside the page's padding. Times are in Tashkent.
private val doctors = listOf(FinanceOption(3, "Bobur Aliyev"), FinanceOption(4, "Nodira Karimova"))

// A partial refund gives back 50 000 UZS, as the focus preview's totals say.
private fun refunded(
    status: String,
    amount: Long,
) = when (status) {
    "REFUNDED" -> amount
    "PARTIALLY_REFUNDED" -> 5_000_000L
    else -> 0L
}

private fun row(
    n: Long,
    channel: String = "CLINIC",
    status: String = "PAID",
    amount: Long = 15_000_000,
    currency: String? = "UZS",
    patient: String? = "Dilnoza Yusupova",
    service: String? = "Consultation",
) = HistoryPayment(
    ref = "PAY-$n",
    number = n,
    channel = channel,
    status = status,
    amountMinor = amount,
    refundedMinor = refunded(status, amount),
    collectedMinor = amount - refunded(status, amount),
    currency = currency,
    paidAt = "2026-12-20T09:14:03Z",
    providerName = if (channel == "APP") "Click" else null,
    clinicMethod = if (channel == "CLINIC") "CASH" else null,
    patientId = n,
    patientName = patient,
    appointmentId = patient?.let { n },
    appointmentStartAt = patient?.let { "2026-12-20T09:00:00Z" },
    serviceTitle = service,
    doctorId = patient?.let { 3 },
    doctorName = patient?.let { "Bobur Aliyev" },
)

private val rows =
    listOf(
        row(114),
        row(113, channel = "APP", amount = 30_000_000, patient = "Jasur Rahimov", service = "Cleaning"),
        row(112, status = "PARTIALLY_REFUNDED", amount = 45_000_000, patient = "Malika Tursunova"),
        row(111, channel = "APP", status = "REFUNDED", patient = "Aziz Karimov"),
        row(110, patient = null, service = null), // the appointment was deleted
        row(109, currency = null, patient = "Sardor Ergashev"), // no currency: no amount
    )

private val listed =
    HistoryUiState(
        zone = "Asia/Tashkent",
        rows = rows,
        total = 37,
        pages = 5,
        totals = listOf(PaymentTotals("UZS", 37, 910_000_000, 5_000_000, 905_000_000)),
        doctors = doctors,
        loading = false,
    )

@Composable
private fun Tab(
    state: HistoryUiState,
    wide: Boolean = false,
) = CompositionLocalProvider(LocalWideLayout provides wide) {
    Box(
        Modifier
            .fillMaxSize()
            .background(ShifaColors.Bg.Canvas)
            .padding(if (wide) ShifaSpacing.Inset.Lg else ShifaSpacing.Inset.Md),
    ) { HistoryScreenContent(state, HistoryActions()) }
}

@Preview(widthDp = 402, heightDp = 1200)
@Composable
internal fun HistoryListPreview() = PreviewTheme { Tab(listed) }

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun HistoryListWidePreview() =
    PreviewTheme { Tab(listed.copy(pageSize = 12, sort = TableSort("amount", true)), wide = true) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun HistoryNonePreview() =
    PreviewTheme {
        Tab(listed.copy(rows = emptyList(), total = 0, totals = emptyList()))
    }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun HistoryNoMatchPreview() =
    PreviewTheme {
        Tab(listed.copy(rows = emptyList(), total = 0, totals = emptyList(), query = "Rustam", channel = "APP"))
    }

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun HistoryFocusPreview() =
    PreviewTheme {
        Tab(
            listed.copy(
                rows = listOf(rows[2]),
                total = 1,
                pages = 1,
                totals = listOf(PaymentTotals("UZS", 1, 45_000_000, 5_000_000, 40_000_000)),
                query = "PAY-112",
                focusRef = "PAY-112",
            ),
            wide = true,
        )
    }

@Preview(widthDp = 402, heightDp = 1200)
@Composable
internal fun HistoryTwoCurrenciesPreview() =
    PreviewTheme {
        Tab(
            listed.copy(
                rows = listOf(rows[0], row(108, channel = "APP", amount = 2_000, currency = "USD")),
                total = 39,
                totals =
                    listOf(
                        PaymentTotals("UZS", 38, 910_000_000, 5_000_000, 905_000_000),
                        PaymentTotals("USD", 1, 2_000, 0, 2_000),
                    ),
            ),
        )
    }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun HistoryErrorPreview() =
    PreviewTheme {
        Tab(
            HistoryUiState(
                zone = "Asia/Tashkent",
                loading = false,
                error = CodeBanner(Res.string.clinicFinanceLoadFailed, requestId = "req-7f3a"),
            ),
        )
    }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun HistoryLoadingPreview() = PreviewTheme { Tab(HistoryUiState(zone = "Asia/Tashkent")) }

// PAY-112's visit was cancelled after payment and the line still holds money: the server says a refund is owed.
private val owed = listed.copy(rows = rows.map { if (it.number == 112L) it.copy(refundDue = true) else it })

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun HistoryRefundOwedPreview() = PreviewTheme { Tab(owed) }

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun HistoryRefundOwedWidePreview() = PreviewTheme { Tab(owed.copy(pageSize = 12), wide = true) }

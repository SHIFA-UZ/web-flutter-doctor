package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.data.model.ApprovalCounts
import shifa.doctor.data.model.ApprovalGroup
import shifa.doctor.data.model.ApprovalRow
import shifa.doctor.data.model.ConfirmedRow
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.generated.resources.financesConfirmed
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.widgets.LocalWideLayout

// The Approvals tab's content (DOC-3) on the page's canvas, in the demo clinic's zone (Tashkent, UTC+5).

private fun row(
    id: Long,
    day: String,
    bucket: String,
    hour: Int,
    patient: String,
    service: String,
    price: Long,
    currency: String? = "UZS",
    canConfirm: Boolean = true,
    hint: String? = null,
) = ApprovalRow(
    appointmentId = id,
    startAt = "${day}T${(hour - 5).toString().padStart(2, '0')}:00:00Z",
    endAt = "${day}T${(hour - 5).toString().padStart(2, '0')}:30:00Z",
    clinicDay = day,
    bucket = bucket,
    canConfirm = canConfirm,
    hint = hint,
    appointmentStatus = "SCHEDULED",
    patientId = 1000 + id,
    patientName = patient,
    doctorId = 22,
    doctorName = "Bobur Aliyev",
    serviceTitle = service,
    priceMinor = price,
    currency = currency,
)

private val ROWS =
    listOf(
        row(301, "2026-12-18", "OVERDUE", 10, "Dilnoza Yusupova", "Cleaning", 30_000_000, hint = "VISIT_PASSED"),
        row(302, "2026-12-20", "OVERDUE", 15, "Sardor Karimov", "Consultation", 15_000_000, hint = "VISIT_PASSED"),
        row(303, "2026-12-22", "TODAY", 9, "Malika Tursunova", "Consultation", 15_000_000, hint = "VISIT_ENDED"),
        row(304, "2026-12-22", "TODAY", 16, "Jasur Rahimov", "Whitening", 80_000_000),
        row(305, "2026-12-23", "TOMORROW", 11, "Nodira Azimova", "Cleaning", 30_000_000, canConfirm = false),
    )

private fun total(
    count: Long,
    amount: Long,
    currency: String = "UZS",
) = CurrencyTotal(currency, count, amount)

private val GROUPS =
    listOf(
        ApprovalGroup("OVERDUE", null, 2, listOf(total(2, 45_000_000))),
        ApprovalGroup("TODAY", "2026-12-22", 2, listOf(total(2, 95_000_000))),
        ApprovalGroup("TOMORROW", "2026-12-23", 1, listOf(total(1, 30_000_000))),
    )

private val LIST =
    ApprovalsUiState(
        zone = "Asia/Tashkent",
        rows = ROWS,
        groups = GROUPS,
        counts = ApprovalCounts(all = 5, today = 2, upcoming = 1, overdue = 2),
        count = 5,
        totals = listOf(total(5, 170_000_000)),
        doctors = listOf(FinanceOption(22, "Bobur Aliyev", 5)),
        services = listOf("Cleaning", "Consultation", "Whitening"),
        confirmedToday =
            listOf(
                ConfirmedRow(
                    paymentRef = "PAY-131",
                    appointmentId = 299,
                    patientName = "Aziza Nurmatova",
                    serviceTitle = "Consultation",
                    amountMinor = 15_000_000,
                    currency = "UZS",
                    method = "CASH",
                    paidAt = "2026-12-22T05:12:00Z",
                    confirmedByName = "Gulnora Saidova",
                ),
            ),
        confirmedTodayCount = 1,
        confirmedTodayTotals = listOf(total(1, 15_000_000)),
        loading = false,
    )

@Composable
private fun Tab(
    state: ApprovalsUiState,
    wide: Boolean = false,
) = PreviewTheme {
    CompositionLocalProvider(LocalWideLayout provides wide) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ShifaColors.Bg.Canvas)
                .padding(horizontal = if (wide) ShifaSpacing.Inset.Lg else ShifaSpacing.Inset.Md),
        ) { ApprovalsScreenContent(state, ApprovalsActions()) }
    }
}

@Preview(widthDp = 402, heightDp = 1400)
@Composable
internal fun ApprovalsListPreview() = Tab(LIST)

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun ApprovalsListWidePreview() = Tab(LIST, wide = true)

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ApprovalsTwoCurrenciesPreview() =
    Tab(
        LIST.copy(
            rows = ROWS.take(2) + row(306, "2026-12-19", "OVERDUE", 12, "John Smith", "Consultation", 2_000, "USD"),
            groups = listOf(ApprovalGroup("OVERDUE", null, 3, listOf(total(2, 45_000_000), total(1, 2_000, "USD")))),
            doctorId = 22,
            doctors = listOf(FinanceOption(22, "Bobur Aliyev", 3)),
            counts = ApprovalCounts(all = 3, overdue = 3),
            count = 3,
            totals = listOf(total(2, 45_000_000), total(1, 2_000, "USD")),
            confirmedToday = emptyList(),
        ),
    )

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ApprovalsEmptyPreview() =
    Tab(
        ApprovalsUiState(zone = "Asia/Tashkent", rows = emptyList(), loading = false),
    )

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ApprovalsNoMatchPreview() =
    Tab(
        LIST.copy(
            rows = emptyList(),
            groups = emptyList(),
            counts = ApprovalCounts(),
            count = 0,
            totals = emptyList(),
            query = "Karimova",
            confirmedToday = emptyList(),
        ),
    )

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun ApprovalsFocusPreview() = Tab(LIST.copy(focusId = 304), wide = true)

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ApprovalsAlreadyPaidPreview() =
    Tab(LIST.copy(alreadyPaid = true, alreadyPaidRef = "PAY-131", unverified = setOf(303)))

// After a confirm whose receipt failed, on a truncated answer.
@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ApprovalsConfirmedPreview() =
    Tab(
        LIST.copy(
            success =
                CodeBanner(Res.string.financesConfirmed, error = false, args = listOf("#PAY-132", "Malika Tursunova")),
            successRef = "PAY-132",
            receiptWarning = true,
            truncated = true,
        ),
    )

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ApprovalsErrorPreview() =
    Tab(
        ApprovalsUiState(
            zone = "Asia/Tashkent",
            loading = false,
            error = CodeBanner(Res.string.clinicFinanceLoadFailed, requestId = "req-7f3a"),
        ),
    )

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ApprovalsLoadingPreview() = Tab(ApprovalsUiState(zone = "Asia/Tashkent"))

package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.data.model.PaymentDetail
import shifa.doctor.data.model.ReceiptInfo
import shifa.doctor.data.model.RefundRow
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.theme.ShifaDimens
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.widgets.LocalSheetDocked
import shifa.doctor.ui.widgets.LocalWideLayout

// The payment detail sheet (DOC-7), drawn without its host.
private fun refund(
    id: Long,
    minor: Long,
    status: String,
    reason: String?,
    by: String,
    at: String,
) = RefundRow(id, minor, "UZS", "CLINIC", status, reason, by, at)

private val appPayment =
    PaymentDetail(
        ref = "PAY-101",
        number = 101,
        channel = "APP",
        status = "PAID",
        amountMinor = 15_000_000,
        collectedMinor = 15_000_000,
        currency = "UZS",
        paidAt = "2026-12-20T09:14:03Z",
        providerCode = "click",
        providerName = "Click",
        patientId = 77,
        patientName = "Dilnoza Rakhimova",
        appointmentId = 5012,
        appointmentStartAt = "2026-12-20T09:00:00Z",
        serviceTitle = "Consultation",
        doctorId = 3,
        doctorName = "Bobur Aliyev",
        refundableMinor = 15_000_000,
        refundRoutes = listOf("CLINIC"),
    )

private val clinicPayment =
    appPayment.copy(
        ref = "PAY-102",
        number = 102,
        channel = "CLINIC",
        status = "PARTIALLY_REFUNDED",
        amountMinor = 30_000_000,
        refundedMinor = 8_000_000,
        collectedMinor = 22_000_000,
        providerCode = null,
        providerName = null,
        clinicMethod = "CASH",
        confirmedByName = "Malika Yusupova",
        reference = "Desk receipt 4471",
        note = "Paid less: the patient brought part of the cleaning kit.",
        receipt = ReceiptInfo("receipt-desk-4471.pdf", "application/pdf", 120_000, "2026-12-20T09:20:00Z"),
        canAttachReceipt = true,
        refundableMinor = 22_000_000,
        refunds =
            listOf(
                refund(301, 5_000_000, "REFUNDED", "OVERCHARGE", "Malika Yusupova", "2026-12-21T06:00:00Z"),
                refund(302, 3_000_000, "IN_TRANSIT", null, "Bobur Aliyev", "2026-12-22T07:30:00Z"),
            ),
    )

private val refundedPayment =
    appPayment.copy(
        ref = "PAY-107",
        number = 107,
        status = "REFUNDED",
        refundedMinor = 15_000_000,
        collectedMinor = 0,
        refundableMinor = 0,
        refundRoutes = emptyList(),
        refunds =
            listOf(
                refund(303, 15_000_000, "REFUNDED", "VISIT_CANCELLED", "Malika Yusupova", "2026-12-21T10:00:00Z"),
            ),
    )

@Composable
private fun Sheet(state: PaymentDetailUiState) = PaymentDetailSheetContent(state, {}, {}, {}, {}, {}, {}, {})

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun PaymentDetailAppPreview() =
    PreviewTheme { Sheet(PaymentDetailUiState("PAY-101", "Asia/Tashkent", appPayment, loading = false)) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun PaymentDetailClinicPreview() =
    PreviewTheme { Sheet(PaymentDetailUiState("PAY-102", "Asia/Tashkent", clinicPayment, loading = false)) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun PaymentDetailRefundedPreview() =
    PreviewTheme { Sheet(PaymentDetailUiState("PAY-107", "Asia/Tashkent", refundedPayment, loading = false)) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun PaymentDetailNotFoundPreview() =
    PreviewTheme { Sheet(PaymentDetailUiState("PAY-999", "Asia/Tashkent", loading = false, notFound = true)) }

// From 560 wide the host shows the sheet as a dialog at most 480 wide.
@Preview(widthDp = 560, heightDp = 960)
@Composable
internal fun PaymentDetailWidePreview() =
    PreviewTheme {
        CompositionLocalProvider(LocalWideLayout provides true, LocalSheetDocked provides false) {
            Box(Modifier.padding(ShifaSpacing.Inset.Lg).widthIn(max = ShifaDimens.Layout.DialogMax)) {
                Sheet(PaymentDetailUiState("PAY-102", "Asia/Tashkent", clinicPayment, loading = false))
            }
        }
    }

// FIN-D5b: an owed refund is the filled action, first in the dialog's row.
@Preview(widthDp = 560, heightDp = 960)
@Composable
internal fun PaymentDetailRefundOwedWidePreview() =
    PreviewTheme {
        CompositionLocalProvider(LocalWideLayout provides true, LocalSheetDocked provides false) {
            Box(Modifier.padding(ShifaSpacing.Inset.Lg).widthIn(max = ShifaDimens.Layout.DialogMax)) {
                val owed = clinicPayment.copy(refundDue = true)
                Sheet(PaymentDetailUiState("PAY-102", "Asia/Tashkent", owed, loading = false))
            }
        }
    }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun PaymentDetailRefundOwedPreview() =
    PreviewTheme {
        Sheet(PaymentDetailUiState("PAY-102", "Asia/Tashkent", clinicPayment.copy(refundDue = true), loading = false))
    }

package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.data.model.PaymentDetail
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaDimens
import shifa.doctor.ui.widgets.LocalSheetDocked

// The refund step (DOC-10), drawn without its host: a tray on phones, a dialog when wide.
private val payment =
    PaymentDetail(
        ref = "PAY-1042",
        number = 1042,
        channel = "CLINIC",
        status = "PAID",
        amountMinor = 30_000_000,
        collectedMinor = 30_000_000,
        currency = "UZS",
        clinicMethod = "CASH",
        patientName = "Dilnoza Rahimova",
        serviceTitle = "Cleaning",
        refundableMinor = 30_000_000,
        refundRoutes = listOf("CLINIC"),
    )

private val partlyRefunded =
    payment.copy(
        status = "PARTIALLY_REFUNDED",
        refundedMinor = 5_000_000,
        collectedMinor = 25_000_000,
        refundableMinor = 25_000_000,
    )

@Composable
private fun Step(state: RefundUiState) = PreviewTheme { RefundContent(state, RefundActions()) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun RefundFullPreview() = Step(RefundUiState(payment))

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun RefundPartialPreview() =
    Step(RefundUiState(partlyRefunded, amount = "120000", reason = "SERVICE_NOT_PROVIDED"))

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun RefundErrorsPreview() = Step(RefundUiState(partlyRefunded, amount = "400000", tried = true))

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun RefundWidePreview() =
    PreviewTheme {
        Box(Modifier.fillMaxSize().background(ShifaColors.Bg.Canvas), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalSheetDocked provides false) {
                Box(Modifier.widthIn(max = ShifaDimens.Layout.DialogMax)) {
                    RefundContent(RefundUiState(partlyRefunded, amount = "75000"), RefundActions())
                }
            }
        }
    }

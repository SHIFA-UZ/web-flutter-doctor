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
import kotlinx.datetime.Instant
import shifa.doctor.data.documents.UploadFile
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.paymentOutcomeUnknown
import shifa.doctor.ui.clinic.PayMethod
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaDimens
import shifa.doctor.ui.widgets.LocalSheetDocked

// The confirm and not-collected sheets (DOC-4), drawn without their host: a tray on phones, a dialog when wide.
private val target =
    ConfirmTarget(
        appointmentId = 202,
        patientName = "Dilnoza Rahimova",
        start = Instant.parse("2026-12-22T05:30:00Z"),
        end = Instant.parse("2026-12-22T06:00:00Z"),
        zone = "Asia/Tashkent",
        doctorId = 22,
        doctorName = "Bobur Aliyev",
        serviceTitle = "Cleaning",
        priceMinor = 30_000_000,
        currency = "UZS",
    )

private val loaded =
    ConfirmPaymentUiState(target).let {
        it.copy(services = it.services + ServiceChoice("doctor:22:service:9", "Consultation", 15_000_000))
    }

@Composable
private fun Sheet(state: ConfirmPaymentUiState) = PreviewTheme { ConfirmPaymentContent(state, ConfirmPaymentActions()) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ConfirmPaymentSheetPreview() = Sheet(loaded)

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ConfirmPaymentErrorsPreview() = Sheet(loaded.copy(amount = "", tried = true))

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ConfirmPaymentAdjustedPreview() =
    Sheet(loaded.copy(service = loaded.services[1], amount = "150000", method = PayMethod.Cash, tried = true))

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ConfirmPaymentReceiptPreview() =
    Sheet(
        loaded.copy(
            method = PayMethod.Card,
            reference = "TRM-55120",
            receipt = UploadFile(ByteArray(245_000), "terminal-slip.pdf", "application/pdf"),
        ),
    )

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun ConfirmPaymentUnsurePreview() =
    Sheet(loaded.copy(method = PayMethod.Cash, unsure = true, error = CodeBanner(Res.string.paymentOutcomeUnknown)))

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun ConfirmPaymentWidePreview() =
    PreviewTheme {
        Box(Modifier.fillMaxSize().background(ShifaColors.Bg.Canvas), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalSheetDocked provides false) {
                Box(Modifier.widthIn(max = ShifaDimens.Layout.DialogMax)) {
                    ConfirmPaymentContent(loaded.copy(method = PayMethod.Transfer), ConfirmPaymentActions())
                }
            }
        }
    }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun NotCollectedSheetPreview() =
    PreviewTheme { NotCollectedContent(NotCollectedUiState(tried = true), target, {}, {}, {}) }

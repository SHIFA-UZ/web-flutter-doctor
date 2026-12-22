package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.documents.UploadFile
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.HistoryPayment
import shifa.doctor.data.model.PaymentTotals
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.clinicPaymentMethodCard
import shifa.doctor.generated.resources.clinicPaymentMethodCash
import shifa.doctor.generated.resources.financesAtClinic
import shifa.doctor.generated.resources.financesInApp
import shifa.doctor.generated.resources.financesMethodBankTransfer
import shifa.doctor.generated.resources.financesPaymentConfirmedChip
import shifa.doctor.generated.resources.financesReceiptFailed
import shifa.doctor.generated.resources.financesReceiptTooLarge
import shifa.doctor.generated.resources.financesReceiptWrongType
import shifa.doctor.generated.resources.financesStatusPartlyRefunded
import shifa.doctor.generated.resources.financesStatusRefundPending
import shifa.doctor.generated.resources.ic_info_16
import shifa.doctor.generated.resources.ic_x_16
import shifa.doctor.generated.resources.paymentMethodCardTerminal
import shifa.doctor.generated.resources.paymentPaid
import shifa.doctor.generated.resources.paymentRefunded
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.ShifaIconButton
import shifa.doctor.ui.widgets.ShifaIconButtonVariant
import shifa.doctor.ui.widgets.StatusTone
import shifa.doctor.utils.DocumentPickerResult
import shifa.doctor.utils.Money
import shifa.doctor.utils.tr

// The small shared pieces of Finances (DOC-2). Later packages read them and never copy them.

/** `PAY-12` as shown: `#PAY-12`. */
internal fun payRef(ref: String): String = "#$ref"

/** `APP` → "In app", `CLINIC` → "At the clinic"; anything else as it came. */
@Composable
internal fun channelLabel(channel: String?): String =
    when (channel) {
        "APP" -> tr(Res.string.financesInApp)
        "CLINIC" -> tr(Res.string.financesAtClinic)
        else -> channel.orEmpty()
    }

/** How a History line was paid: the desk method of a clinic line, the provider's name of an app line. */
@Composable
internal fun methodLabel(row: HistoryPayment): String =
    if (row.channel == "CLINIC") {
        deskMethodLabel(row.clinicMethod)
    } else {
        row.providerName ?: tr(Res.string.clinicPaymentMethodCard)
    }

/** One of the three desk methods (`CASH`, `CARD_EXTERNAL`, `TRANSFER`); anything else as it came. */
@Composable
internal fun deskMethodLabel(code: String?): String =
    when (code) {
        "CASH" -> tr(Res.string.clinicPaymentMethodCash)
        "CARD_EXTERNAL" -> tr(Res.string.paymentMethodCardTerminal)
        "TRANSFER" -> tr(Res.string.financesMethodBankTransfer)
        else -> code.orEmpty()
    }

/** A payment line's status for `StatusBadge`: "Payment confirmed" for a paid clinic line; an unknown code as is. */
@Composable
internal fun statusLabel(
    status: String?,
    channel: String?,
): String =
    when (status) {
        "PAID" -> tr(if (channel == "CLINIC") Res.string.financesPaymentConfirmedChip else Res.string.paymentPaid)
        "PARTIALLY_REFUNDED" -> tr(Res.string.financesStatusPartlyRefunded)
        "REFUNDED" -> tr(Res.string.paymentRefunded)
        "REFUND_PENDING" -> tr(Res.string.financesStatusRefundPending)
        else -> status.orEmpty()
    }

internal fun statusTone(status: String?): StatusTone =
    when (status) {
        "PAID" -> StatusTone.Brand
        "PARTIALLY_REFUNDED", "REFUND_PENDING" -> StatusTone.Warn
        "REFUNDED" -> StatusTone.Info
        else -> StatusTone.Neutral
    }

/**
 * The one place a per-currency total is printed: each entry in the server's order, joined by " · ", never added.
 * An entry without a currency is left out; nothing gives an empty string.
 */
internal fun totalsText(totals: List<CurrencyTotal>): String =
    totals.mapNotNull { t -> t.currency?.let { Money.format(t.amountMinor, it) } }.joinToString(" · ")

/** History's footer sum: each currency's collected amount, printed like [totalsText]. */
internal fun collectedText(totals: List<PaymentTotals>): String =
    totalsText(totals.map { CurrencyTotal(it.currency, 0, it.collectedMinor) })

/** Every single amount of a row or a sheet: no currency, no amount ("—"); a currency is never assumed. */
internal fun moneyText(
    minor: Long,
    currency: String?,
): String = currency?.let { Money.format(minor, it) } ?: "—"

/** A compact amount with its currency code ("150K UZS"); "—" without one. `Money.compact` alone is for chart axes. */
internal fun compactText(
    minor: Long,
    currency: String?,
): String = currency?.let { Money.compact(minor, it) + "\u00A0" + it } ?: "—"

private val RECEIPT_EXTENSIONS = setOf("pdf", "jpg", "jpeg", "png")
private const val RECEIPT_MAX_BYTES = 10 * 1024 * 1024

/** Why a picked file cannot be a receipt, or null when it can: PDF, JPG or PNG, 10 MB at most (section 4.8). */
internal fun receiptProblem(file: DocumentPickerResult): StringResource? =
    when {
        file.readFailed -> Res.string.financesReceiptFailed
        file.fileName.substringAfterLast('.', "").lowercase() !in RECEIPT_EXTENSIONS ->
            Res.string.financesReceiptWrongType
        file.fileBytes.size > RECEIPT_MAX_BYTES -> Res.string.financesReceiptTooLarge
        else -> null
    }

/** The upload of a checked file; the type follows the extension. */
internal fun DocumentPickerResult.toReceipt(): UploadFile =
    UploadFile(
        fileBytes,
        fileName,
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            else -> "image/jpeg"
        },
    )

/**
 * A neutral note (section 5, rule 12: `ShifaBanner` has no info type): a focus line, the truncated line, an
 * explanation. With [onClose], a close button described by [closeLabel].
 */
@Composable
internal fun InfoNote(
    text: String,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    closeLabel: String? = null,
) = Row(
    modifier.fillMaxWidth().background(ShifaColors.Bg.Canvas, ShifaRadius.ControlMd).padding(ShifaSize.S12),
    horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(Res.drawable.ic_info_16), null, tint = ShifaColors.Text.Secondary)
    Text(text, Modifier.weight(1f), style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Primary)
    onClose?.let { ShifaIconButton(Res.drawable.ic_x_16, closeLabel, it, variant = ShifaIconButtonVariant.Ghost) }
}

/**
 * The doctor filter of History and Insights (section 4.12): the clinic's members with a doctor profile, by name. A
 * failed roster read gives no options (the dropdown then offers "All doctors" only).
 */
internal suspend fun ClinicsRepository.doctorOptions(clinicId: Long): List<FinanceOption> =
    members(clinicId)
        .getOrNull()
        .orEmpty()
        .mapNotNull { m -> m.doctorProfileId?.let { FinanceOption(it, m.displayName) } }
        .sortedBy { it.name.orEmpty().lowercase() }

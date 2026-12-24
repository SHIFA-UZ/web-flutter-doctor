package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toFailureReason
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.documents.UploadFile
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.HistoryPayment
import shifa.doctor.data.model.PaymentTotals
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.clinicFinanceMonthAllTime
import shifa.doctor.generated.resources.clinicPaymentMethodCard
import shifa.doctor.generated.resources.clinicPaymentMethodCash
import shifa.doctor.generated.resources.financesAllDoctors
import shifa.doctor.generated.resources.financesAlreadyConfirmed
import shifa.doctor.generated.resources.financesAlreadyConfirmedRef
import shifa.doctor.generated.resources.financesAmountTooLarge
import shifa.doctor.generated.resources.financesAmountWholeSums
import shifa.doctor.generated.resources.financesAtClinic
import shifa.doctor.generated.resources.financesInApp
import shifa.doctor.generated.resources.financesMethodBankTransfer
import shifa.doctor.generated.resources.financesPaymentConfirmedChip
import shifa.doctor.generated.resources.financesPeriodLast30
import shifa.doctor.generated.resources.financesPeriodLast3Months
import shifa.doctor.generated.resources.financesPeriodLast6Months
import shifa.doctor.generated.resources.financesPeriodThisMonth
import shifa.doctor.generated.resources.financesReceiptFailed
import shifa.doctor.generated.resources.financesReceiptTooLarge
import shifa.doctor.generated.resources.financesReceiptWrongType
import shifa.doctor.generated.resources.financesRefundOwed
import shifa.doctor.generated.resources.financesStatusPartlyRefunded
import shifa.doctor.generated.resources.financesStatusRefundPending
import shifa.doctor.generated.resources.financesUnavailable
import shifa.doctor.generated.resources.ic_info_16
import shifa.doctor.generated.resources.ic_wallet_22
import shifa.doctor.generated.resources.ic_x_16
import shifa.doctor.generated.resources.offlineActionUnavailable
import shifa.doctor.generated.resources.paymentMethodCardTerminal
import shifa.doctor.generated.resources.paymentPaid
import shifa.doctor.generated.resources.paymentRefunded
import shifa.doctor.generated.resources.retry
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.EmptyState
import shifa.doctor.ui.widgets.ShifaDropdown
import shifa.doctor.ui.widgets.ShifaIconButton
import shifa.doctor.ui.widgets.ShifaIconButtonVariant
import shifa.doctor.ui.widgets.ShifaSecondaryButton
import shifa.doctor.ui.widgets.StatusBadge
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

/** The warning beside a line's status when the server says a refund is owed (`refundDue`). */
@Composable
internal fun RefundOwedBadge() = StatusBadge(tr(Res.string.financesRefundOwed), tone = StatusTone.Warn)

/** The period choices of History and Insights, shortest first; History adds "All time" at the end ([all]). */
internal fun periods(all: Boolean): List<Pair<String, StringResource>> =
    listOf(
        "mtd" to Res.string.financesPeriodThisMonth,
        "30d" to Res.string.financesPeriodLast30,
        "3m" to Res.string.financesPeriodLast3Months,
        "6m" to Res.string.financesPeriodLast6Months,
    ) + listOfNotNull(("all" to Res.string.clinicFinanceMonthAllTime).takeIf { all })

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
): String = currency?.let { Money.compact(minor) + "\u00A0" + it } ?: "—"

/** The backend refuses an amount above 10^15 minor units. */
internal const val AMOUNT_CAP_MINOR = 1_000_000_000_000_000L

// More digits than any amount up to the cap has: Money.parse gives null for some of these (beyond Long).
private const val AMOUNT_CAP_DIGITS = 16

/**
 * Why [text], read as [minor] in [currency], is an amount the backend would refuse or the field can't read: above the
 * cap (also a number too long to read), or a fraction UZS doesn't have. Null otherwise; "0" and empty are the caller's.
 */
internal fun amountProblem(
    text: String,
    minor: Long?,
    currency: String?,
): StringResource? =
    when {
        minor != null -> Res.string.financesAmountTooLarge.takeIf { minor > AMOUNT_CAP_MINOR }
        text.count(Char::isDigit) > AMOUNT_CAP_DIGITS -> Res.string.financesAmountTooLarge
        currency.equals("UZS", ignoreCase = true) && text.any { it == '.' || it == ',' } ->
            Res.string.financesAmountWholeSums
        else -> null
    }

private val RECEIPT_EXTENSIONS = setOf("pdf", "jpg", "jpeg", "png")
private const val RECEIPT_MAX_BYTES = 10 * 1024 * 1024

/**
 * Why a picked file cannot be a receipt, or null when it can: a PDF, JPG or PNG that is not empty, 10 MB at most
 * (section 4.8; the backend refuses an empty file as `RECEIPT_FILE_INVALID`).
 */
internal fun receiptProblem(file: DocumentPickerResult): StringResource? =
    when {
        file.readFailed -> Res.string.financesReceiptFailed
        file.fileName.substringAfterLast('.', "").lowercase() !in RECEIPT_EXTENSIONS || file.fileBytes.isEmpty() ->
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

/** A table cell's one line, cut with an ellipsis ([wrap]: whole, on more lines); [bold] for a row's main value. */
@Composable
internal fun cellText(
    text: String,
    bold: Boolean = false,
    wrap: Boolean = false,
) = Text(
    text,
    style = ShifaTextStyles.tableCell().let { if (bold) it.copy(fontWeight = FontWeight.Bold) else it },
    color = ShifaColors.Text.Primary,
    maxLines = if (wrap) Int.MAX_VALUE else 1,
    overflow = TextOverflow.Ellipsis,
)

/** A cell's small second line, cut with an ellipsis ([wrap]: whole, on more lines). */
@Composable
internal fun small(
    text: String,
    wrap: Boolean = false,
) = Text(
    text,
    style = ShifaTextStyles.metaSmall(),
    color = ShifaColors.Text.Tertiary,
    maxLines = if (wrap) Int.MAX_VALUE else 1,
    overflow = TextOverflow.Ellipsis,
)

/** A filter dropdown of History and Insights; [open] holds which of the screen's dropdowns ([n]) is open. */
@Composable
internal fun <T> Choice(
    open: MutableState<Int?>,
    n: Int,
    label: String,
    options: List<Pair<T, String>>,
    value: T,
    pick: (T) -> Unit,
    modifier: Modifier,
) = ShifaDropdown(
    label,
    options.map { it.second },
    options.firstOrNull { it.first == value }?.second,
    { pick(options[it].first) },
    open.value == n,
    { open.value = if (it) n else null },
    modifier,
)

/** The doctor filter's options: "All doctors" first, then the roster by name. */
@Composable
internal fun doctorChoices(doctors: List<FinanceOption>): List<Pair<Long?, String>> =
    listOf<Pair<Long?, String>>(null to tr(Res.string.financesAllDoctors)) +
        doctors.map { d -> d.id to historyCellText(d.name) }

/** A `yyyy-MM-dd` day from the server; null when it is none. */
internal fun localDay(text: String?): LocalDate? = text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/** The tab's state when Finances is unavailable for this clinic, with Retry. */
@Composable
internal fun FinancesUnavailable(onRetry: () -> Unit) =
    EmptyState(tr(Res.string.financesUnavailable), Res.drawable.ic_wallet_22) {
        ShifaSecondaryButton(tr(Res.string.retry), onRetry)
    }

/** "Already paid" with the existing payment's reference when the server named it. */
@Composable
internal fun alreadyPaidText(ref: String?): String =
    ref?.let { tr(Res.string.financesAlreadyConfirmedRef, payRef(it)) } ?: tr(Res.string.financesAlreadyConfirmed)

/** Uploads [file] as the receipt of payment [ref] and tracks the outcome under [source]. */
internal suspend fun FinancesRepository.attachReceiptTracked(
    clinicId: Long,
    ref: String,
    file: UploadFile,
    tracker: Tracker,
    source: String,
): Result<Unit> =
    attachReceipt(clinicId, ref, file).also { result ->
        tracker.track(
            result.exceptionOrNull()?.let { FinancesEvents.ReceiptAttachFailed(source, it.toFailureReason()) }
                ?: FinancesEvents.ReceiptAttached(source),
        )
    }

/** A failed receipt upload's banner: offline, or the upload failed (with the request id). */
internal fun receiptFailedBanner(e: Throwable): CodeBanner =
    CodeBanner(
        if (e is ApiException.NetworkError) Res.string.offlineActionUnavailable else Res.string.financesReceiptFailed,
        requestId = e.requestId,
    )

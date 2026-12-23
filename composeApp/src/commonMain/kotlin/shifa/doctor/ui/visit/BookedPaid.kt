package shifa.doctor.ui.visit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shifa.doctor.data.clinics.clinicsRepository
import shifa.doctor.data.model.AppointmentDetail
import shifa.doctor.data.profile.profileRepository
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.financesAlreadyConfirmed
import shifa.doctor.generated.resources.financesAlreadyConfirmedRef
import shifa.doctor.generated.resources.financesApprovePayment
import shifa.doctor.generated.resources.financesConfirmedNoRef
import shifa.doctor.generated.resources.financesNoAccessBody
import shifa.doctor.generated.resources.financesPaymentUnverified
import shifa.doctor.generated.resources.financesReceiptFailed
import shifa.doctor.generated.resources.financesReceiptNotUploaded
import shifa.doctor.generated.resources.ic_alert_circle_16
import shifa.doctor.generated.resources.retry
import shifa.doctor.generated.resources.visitBookedPaid
import shifa.doctor.generated.resources.visitBookedPaidService
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.finances.ConfirmPaymentSheet
import shifa.doctor.ui.finances.ConfirmTarget
import shifa.doctor.ui.finances.InfoNote
import shifa.doctor.ui.finances.SheetOutcome
import shifa.doctor.ui.finances.payRef
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.widgets.ShifaBanner
import shifa.doctor.ui.widgets.ShifaBannerType
import shifa.doctor.ui.widgets.ShifaLink
import shifa.doctor.ui.widgets.ShifaSecondaryButton
import shifa.doctor.utils.tr

/** The reference of the payment that already covers this visit's booked service, or null (server fields only). */
internal fun bookedPaidRef(visit: AppointmentDetail?): String? =
    visit?.takeIf { it.paymentStatus == "PAID" }?.paymentRef?.takeIf { it.isNotBlank() }

/**
 * The confirm sheet's target for this visit, only while the server says this user may confirm its payment now and the
 * visit names its clinic and currency (the same rule as the appointment panel's `canConfirm`; no rule of the app's).
 */
internal fun visitConfirmTarget(
    visit: AppointmentDetail?,
    zone: String?,
): ConfirmTarget? {
    val v = visit?.takeIf { it.canConfirmPayment && it.clinicId != null } ?: return null
    return ConfirmTarget(
        v.id,
        v.patientName,
        v.start,
        v.end,
        zone,
        v.doctorId,
        null,
        v.serviceTitle,
        v.paymentAmountMinor,
        v.paymentCurrency ?: return null,
    )
}

/**
 * How the confirm sheet ended, on the visit (as the appointment panel updates its row, DOC-5). [outcome] null: closed
 * after an unknown outcome. Every end hides the button; only a confirm stamps the payment (the screen reads the visit
 * again after the others). A receipt that didn't upload points to History only with Finances access ([financeAccess]).
 */
internal fun VisitUiState.afterConfirm(
    outcome: SheetOutcome?,
    financeAccess: Boolean,
): VisitUiState {
    val v = visit ?: return this
    val shut = v.copy(canConfirmPayment = false)
    return when (outcome) {
        is SheetOutcome.Confirmed ->
            copy(
                visit =
                    shut.copy(
                        paymentStatus = "PAID",
                        paymentChannel = "CLINIC",
                        paymentRef = outcome.payment.paymentRef.ifBlank { null },
                        paymentNotCollected = false,
                    ),
                banner =
                    when {
                        !outcome.payment.receiptFailed ->
                            CodeBanner(Res.string.financesConfirmedNoRef, false, args = listOf(v.patientName.orEmpty()))
                        financeAccess -> CodeBanner(Res.string.financesReceiptNotUploaded)
                        else -> CodeBanner(Res.string.financesReceiptFailed)
                    },
            )
        is SheetOutcome.AlreadyPaid ->
            copy(
                visit = shut,
                banner =
                    outcome.paymentRef?.let {
                        CodeBanner(Res.string.financesAlreadyConfirmedRef, args = listOf(payRef(it)))
                    } ?: CodeBanner(Res.string.financesAlreadyConfirmed),
            )
        SheetOutcome.Forbidden -> copy(visit = shut, banner = CodeBanner(Res.string.financesNoAccessBody))
        // An unknown outcome: locked until a fresh read of the visit (section 5, rule 14).
        else -> copy(visit = shut, paymentUnverified = true)
    }
}

/** The payment fields of [fresh] on this visit; the rest (status, signature, notes) stays. */
internal fun AppointmentDetail.withPaymentOf(fresh: AppointmentDetail) =
    copy(
        paymentStatus = fresh.paymentStatus,
        paymentChannel = fresh.paymentChannel,
        paymentRef = fresh.paymentRef,
        serviceTitle = fresh.serviceTitle,
        paymentAmountMinor = fresh.paymentAmountMinor,
        paymentCurrency = fresh.paymentCurrency,
        clinicId = fresh.clinicId,
        canConfirmPayment = fresh.canConfirmPayment,
        paymentNotCollected = fresh.paymentNotCollected,
        refundRequired = fresh.refundRequired,
    )

/**
 * "Approve payment" (FU-D1) while the server allows it; it opens [VisitConfirmSheet]. After an unknown outcome, the
 * appointment panel's warning with Retry instead, until a read of the visit succeeded.
 */
@Composable
internal fun ApprovePaymentButton(
    state: VisitUiState,
    actions: VisitActions,
) {
    if (state.paymentUnverified) {
        Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
            ShifaBanner(
                tr(Res.string.financesPaymentUnverified),
                Res.drawable.ic_alert_circle_16,
                ShifaBannerType.Warning,
            )
            ShifaLink(tr(Res.string.retry), actions.verifyPayment, enabled = !state.verifyingPayment)
        }
    } else if (visitConfirmTarget(state.visit, zone = null) != null) {
        ShifaSecondaryButton(tr(Res.string.financesApprovePayment), actions.approvePayment, Modifier.fillMaxWidth())
    }
}

/** "Booked service: paid, #PAY-12" above the treatment-plan panel, so the service is not charged again. Text only. */
@Composable
internal fun BookedPaidNote(visit: AppointmentDetail?) {
    val ref = bookedPaidRef(visit) ?: return
    val title = visit?.serviceTitle?.takeIf { it.isNotBlank() }
    InfoNote(
        if (title != null) {
            tr(Res.string.visitBookedPaidService, title, payRef(ref))
        } else {
            tr(Res.string.visitBookedPaid, payRef(ref))
        },
    )
}

/**
 * The appointment panel's confirm sheet for [visit] (as it was when the button was tapped); [onEnd] gets how it ended
 * and whether the user may open Finances in its clinic, [onCancel] a plain close.
 */
@Composable
internal fun VisitConfirmSheet(
    visit: AppointmentDetail,
    onEnd: (SheetOutcome?, financeAccess: Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val clinicId = visit.clinicId ?: return
    val target = visitConfirmTarget(visit, profileRepository.me.value?.profile?.timeZone) ?: return
    val end = { outcome: SheetOutcome? ->
        onEnd(outcome, clinicsRepository.state.value.clinics.any { it.clinicId == clinicId && it.canAccessFinances })
    }
    ConfirmPaymentSheet(
        clinicId,
        target,
        "appointment",
        onClose = { unknown -> if (unknown) end(null) else onCancel() },
        onConfirmed = { end(SheetOutcome.Confirmed(it)) },
        onAlreadyPaid = { end(SheetOutcome.AlreadyPaid(it)) },
        onForbidden = { end(SheetOutcome.Forbidden) },
    )
}

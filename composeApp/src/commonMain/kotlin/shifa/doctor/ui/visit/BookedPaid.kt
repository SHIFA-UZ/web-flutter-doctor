package shifa.doctor.ui.visit

import androidx.compose.runtime.Composable
import shifa.doctor.data.model.AppointmentDetail
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.visitBookedPaid
import shifa.doctor.generated.resources.visitBookedPaidService
import shifa.doctor.ui.finances.InfoNote
import shifa.doctor.ui.finances.payRef
import shifa.doctor.utils.tr

/** The reference of the payment that already covers this visit's booked service, or null (server fields only). */
internal fun bookedPaidRef(visit: AppointmentDetail?): String? =
    visit?.takeIf { it.paymentStatus == "PAID" }?.paymentRef?.takeIf { it.isNotBlank() }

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

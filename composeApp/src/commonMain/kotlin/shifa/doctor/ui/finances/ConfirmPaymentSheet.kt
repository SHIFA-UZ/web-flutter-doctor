package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.datetime.Instant
import shifa.doctor.data.model.PaymentConfirmed

/** What the confirm and not-collected sheets need to know about the visit. */
data class ConfirmTarget(
    val appointmentId: Long,
    val patientName: String?,
    val start: Instant?,
    val end: Instant?,
    val zone: String?, // the clinic's time zone
    val doctorId: Long?,
    val doctorName: String?,
    val serviceTitle: String?,
    val priceMinor: Long?, // the BOOKED price of the visit; null: unknown, the amount field starts empty
    val currency: String, // no default; an opener builds a target only for a visit whose currency is known
)

/**
 * "Confirm payment" (DOC-4 builds it). [onClose] says whether it was closed after an unknown outcome (the opener then
 * keeps that visit's money actions off until one read of it succeeded); [onAlreadyPaid] is the 409
 * `PAYMENT_ALREADY_CONFIRMED`, never a success ([paymentRef][onAlreadyPaid] null when this clinic doesn't hold the
 * other payment). [source]: `approvals` / `appointment`.
 */
@Composable
internal fun ConfirmPaymentSheet(
    clinicId: Long,
    target: ConfirmTarget,
    source: String,
    onClose: (unknownOutcome: Boolean) -> Unit,
    onConfirmed: (PaymentConfirmed) -> Unit,
    onAlreadyPaid: (paymentRef: String?) -> Unit,
    onForbidden: () -> Unit,
) = Box(Modifier.fillMaxSize())

/** "Mark as not collected" (DOC-4 builds it): a reason, no money. */
@Composable
internal fun NotCollectedSheet(
    clinicId: Long,
    target: ConfirmTarget,
    source: String,
    onClose: () -> Unit,
    onDone: () -> Unit,
    onForbidden: () -> Unit,
) = Box(Modifier.fillMaxSize())

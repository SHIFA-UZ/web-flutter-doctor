package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shifa.doctor.data.model.PaymentDetail

/** The refund step of the payment sheet (DOC-10 builds it); [onRefunded] gets the refunded amount in minor units. */
@Composable
internal fun RefundStep(
    clinicId: Long,
    payment: PaymentDetail,
    onBack: () -> Unit,
    onRefunded: (Long) -> Unit,
    onForbidden: () -> Unit,
) = Box(Modifier.fillMaxSize())

package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.model.PaymentDetail

/** One payment of History (DOC-7 builds it): facts, refunds, the receipt; [source] is the tracking source. */
@Composable
internal fun PaymentDetailSheet(
    clinic: MyClinic,
    ref: String,
    source: String,
    onClose: () -> Unit,
    onOpenAppointment: (PaymentDetail) -> Unit,
    onForbidden: () -> Unit,
) = Box(Modifier.fillMaxSize())

package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shifa.doctor.data.model.MyClinic

/** The Approvals tab (DOC-3 builds it): visits paid at the clinic that wait for "Mark as paid". */
@Composable
internal fun ApprovalsTab(
    clinic: MyClinic,
    focusAppointmentId: Long?,
    host: FinancesHost,
) = Box(Modifier.fillMaxSize())

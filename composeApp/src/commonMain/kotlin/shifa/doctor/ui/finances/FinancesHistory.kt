package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shifa.doctor.data.model.MyClinic

/** The History tab (DOC-6 builds it): every payment of the clinic, focused on [focusRef] when a link named one. */
@Composable
internal fun HistoryTab(
    clinic: MyClinic,
    focusRef: String?,
    host: FinancesHost,
) = Box(Modifier.fillMaxSize())

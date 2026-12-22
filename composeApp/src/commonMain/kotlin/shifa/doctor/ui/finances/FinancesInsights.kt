package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shifa.doctor.data.model.MyClinic

/** The Insights tab (DOC-9 builds it): the clinic's collected money over a period. */
@Composable
internal fun InsightsTab(
    clinic: MyClinic,
    host: FinancesHost,
) = Box(Modifier.fillMaxSize())

package shifa.doctor.ui.widgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.ic_alert_circle_20
import shifa.doctor.generated.resources.ic_check_circle_20
import shifa.doctor.ui.theme.Gallery
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSpacing

// `KpiCard`'s note line (DOC-9): under a delta, and alone.
@Preview
@Composable
internal fun KpiNotePreview() =
    Gallery(background = ShifaColors.Bg.Canvas) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
            KpiCard(
                "Collected",
                "12.2M UZS",
                Res.drawable.ic_check_circle_20,
                Modifier.weight(1f),
                delta = "11%",
                deltaNote = "vs the previous period",
                note = "Refunds are counted in the period of the original payment, so earlier periods can change.",
            )
            KpiCard(
                "To approve",
                "1.2M UZS",
                Res.drawable.ic_alert_circle_20,
                Modifier.weight(1f),
                tone = KpiTone.Err,
                note = "4 in-clinic payments up to today\n20.00 USD",
            )
        }
    }

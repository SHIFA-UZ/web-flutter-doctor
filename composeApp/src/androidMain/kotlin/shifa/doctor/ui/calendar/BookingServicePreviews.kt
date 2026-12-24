package shifa.doctor.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.datetime.Instant
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.data.model.PatientOption
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.utils.PracticeClock

// D7 (DOC-11): the booking form's optional service. 4 November, now 10:15 Tashkent; free 11:30–13:00 at location 1.
private val clock =
    PracticeClock(
        "Asia/Tashkent",
        { Instant.parse("2026-11-04T05:15:00Z") },
        { kotlinx.datetime.TimeZone.of("Asia/Tashkent") },
    )

private val free =
    listOf(
        CalendarEntry.FreeSlot(
            Instant.parse("2026-11-04T06:30:00Z"),
            Instant.parse("2026-11-04T07:00:00Z"),
            1,
            "Shifa Clinic",
        ),
        CalendarEntry.FreeSlot(
            Instant.parse("2026-11-04T07:00:00Z"),
            Instant.parse("2026-11-04T07:30:00Z"),
            1,
            "Shifa Clinic",
        ),
    )

private val services =
    listOf(
        BookingService(serviceId = 5, title = "Consultation", priceMinor = 15_000_000, currency = "UZS"),
        BookingService(catalogItemId = 41, title = "Teeth cleaning", priceMinor = 30_000_000, currency = "UZS"),
        BookingService(serviceId = 7, title = "Follow-up check", priceMinor = 0, currency = "UZS"),
    )

private fun state(service: BookingService?) =
    BookingUiState(
        free.first(),
        clock,
        "Check-up",
        day = free,
        patient = PatientOption(3, "Anna Karimova"),
        services = services,
        service = service,
    )

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun BookingServicePreview() = PreviewTheme { BookingContent(state(services[0]), BookingActions()) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun BookingServiceFreePreview() = PreviewTheme { BookingContent(state(services[2]), BookingActions()) }

// The picker tray, drawn without its host (a tray on phones, a dialog when wide).
@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun BookingServicePickerPreview() =
    PreviewTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            ServicePickerTray(state(services[1]), BookingActions())
        }
    }

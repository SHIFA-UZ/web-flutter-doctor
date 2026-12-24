package shifa.doctor.ui.calendar

import androidx.compose.runtime.Composable
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import shifa.doctor.data.calendar.CalendarCache
import shifa.doctor.data.calendar.DayKey
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.utils.PracticeClock

// FU-D1: a visit paid in the app at 09:00 that the clinic owes a refund for (now 10:15 Tashkent, 4 November).
private val clock =
    PracticeClock(
        "Asia/Tashkent",
        { Instant.parse("2026-11-04T05:15:00Z") },
        { kotlinx.datetime.TimeZone.of("Asia/Tashkent") },
    )

private val owed =
    CalendarEntry.Appointment(
        Instant.parse("2026-11-04T04:00:00Z"),
        Instant.parse("2026-11-04T04:30:00Z"),
        101,
        11,
        "Dilnoza Rahimova",
        null,
        "CONFIRMED",
        "PAID",
        "Follow-up",
        "Shifa Clinic",
        1,
        "Shifa Clinic",
        paymentChannel = "APP",
        paymentRef = "PAY-120",
        serviceTitle = "Consultation",
        paymentAmountMinor = 15_000_000,
        paymentCurrency = "UZS",
        clinicId = 1,
        refundRequired = true,
    )

private fun calendar(details: Boolean) =
    CalendarUiState(
        clock = clock,
        cache = CalendarCache(days = mapOf(DayKey(LocalDate(2026, 11, 4)) to listOf(owed))),
        details = details,
    )

// The compact row: "Confirmed · Paid · Refund owed · Shifa Clinic".
@Composable
internal fun CalendarRefundOwedPreview() = PreviewTheme { CalendarContent(calendar(false), CalendarActions()) }

// Show details: the warning chip after the payment chip.
@Composable
internal fun CalendarRefundOwedDetailsPreview() = PreviewTheme { CalendarContent(calendar(true), CalendarActions()) }

// The panel's payment block: "Refund owed", then To payment (Finances access in clinic 1), the way to the refund.
@Composable
internal fun PaymentPanelRefundOwedPreview() =
    PreviewTheme { AppointmentPanel(PanelUiState(owed, clock, financeClinicIds = setOf(1)), PanelActions()) }

package shifa.doctor.ui.calendar

import androidx.compose.runtime.Composable
import kotlinx.datetime.Instant
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.utils.PracticeClock

// Finances (DOC-5): the appointment panel of a clinic visit at 09:00 (now 10:15 Tashkent, 4 November), clinic 1.
private val clock =
    PracticeClock(
        "Asia/Tashkent",
        { Instant.parse("2026-11-04T05:15:00Z") },
        { kotlinx.datetime.TimeZone.of("Asia/Tashkent") },
    )

private val visit =
    CalendarEntry.Appointment(
        Instant.parse("2026-11-04T04:00:00Z"),
        Instant.parse("2026-11-04T04:30:00Z"),
        202,
        14,
        "Malika Tursunova",
        null,
        "COMPLETED",
        "PAY_IN_CLINIC",
        "Check-up",
        "Shifa Clinic",
        1,
        "Shifa Clinic",
        serviceTitle = "Consultation",
        paymentAmountMinor = 15_000_000,
        paymentCurrency = "UZS",
        clinicId = 1,
        canConfirmPayment = true,
    )

@Composable
private fun Panel(state: PanelUiState) = PreviewTheme { AppointmentPanel(state, PanelActions()) }

// Pay in clinic, the visit day reached: Approve payment and Not collected.
@Composable
internal fun PaymentPanelPayInClinicPreview() = Panel(PanelUiState(visit, clock))

// Confirmed at the desk: "Payment confirmed", To payment (Finances access) and Add receipt (may confirm); the receipt
// chosen in the confirm sheet didn't upload, so the warning points to Add receipt.
@Composable
internal fun PaymentPanelConfirmedPreview() =
    Panel(
        PanelUiState(
            visit.copy(
                paymentStatus = "PAID",
                paymentChannel = "CLINIC",
                paymentRef = "PAY-131",
                canConfirmPayment = false,
            ),
            clock,
            financeClinicIds = setOf(1),
            confirmClinicIds = setOf(1),
            receiptWarning = true,
        ),
    )

// Marked "not collected": the chip says so, Approve payment stays, the link goes.
@Composable
internal fun PaymentPanelNotCollectedPreview() = Panel(PanelUiState(visit.copy(paymentNotCollected = true), clock))

// 409 "already paid": the warning with the other payment's reference, no button.
@Composable
internal fun PaymentPanelAlreadyPaidPreview() =
    Panel(
        PanelUiState(
            visit.copy(canConfirmPayment = false),
            clock,
            alreadyPaid = true,
            alreadyPaidRef = "PAY-130",
        ),
    )

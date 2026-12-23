package shifa.doctor.ui.visit

import androidx.compose.runtime.Composable
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import shifa.doctor.data.model.AppointmentDetail
import shifa.doctor.data.model.TreatmentPlanSummary
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.utils.PracticeClock

private val now = Instant.parse("2026-11-04T05:12:30Z")

private val visit =
    AppointmentDetail(
        id = 102,
        patientId = 12,
        patientName = "Jasur Karimov",
        startAt = "2026-11-04T05:00:00Z",
        endAt = "2026-11-04T05:30:00Z",
        status = "IN_PROGRESS",
        paymentStatus = "PAID",
        paymentRef = "PAY-12",
        paymentChannel = "CLINIC",
        serviceTitle = "Consultation",
    )

// DOC-13: an open visit whose booked service is already paid: the note above the treatment-plan panel, drawn by the
// screen itself so the golden also guards the placement.
@Composable
internal fun VisitBookedPaidPreview() = Visit(visit)

// FU-D1: the booked service is to be paid at the clinic and the server lets this doctor confirm it: Approve payment.
@Composable
internal fun VisitApprovePaymentPreview() =
    Visit(
        visit.copy(
            paymentStatus = "PAY_IN_CLINIC",
            paymentRef = null,
            paymentChannel = null,
            paymentAmountMinor = 15_000_000,
            paymentCurrency = "UZS",
            clinicId = 1,
            canConfirmPayment = true,
        ),
    )

@Composable
private fun Visit(visit: AppointmentDetail) =
    PreviewTheme {
        VisitContent(
            VisitUiState(loading = false, visit = visit),
            VisitNotesState(),
            VisitActions(),
            clock = PracticeClock("Asia/Tashkent", { now }, { TimeZone.of("Asia/Tashkent") }),
            now = { now },
            plan =
                VisitPlanState(
                    clinicId = 1,
                    plans =
                        listOf(
                            TreatmentPlanSummary(
                                501,
                                clinicId = 1,
                                title = "Treatment of 36 and 46",
                                linesCompletedCount = 1,
                                linesTotalCount = 4,
                            ),
                        ),
                    selectedId = 501,
                ),
        )
    }

package shifa.doctor.ui.visit

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import shifa.doctor.data.model.AppointmentDetail
import shifa.doctor.data.model.PaymentConfirmed
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.financesAlreadyConfirmedRef
import shifa.doctor.generated.resources.financesConfirmedNoRef
import shifa.doctor.generated.resources.financesNoAccessBody
import shifa.doctor.generated.resources.financesReceiptFailed
import shifa.doctor.generated.resources.financesReceiptNotUploaded
import shifa.doctor.ui.finances.SheetOutcome

class BookedPaidTest {
    @Test
    fun `a paid visit with a reference gives the reference`() {
        listOf("APP", "CLINIC").forEach { channel ->
            val visit = AppointmentDetail(paymentStatus = "PAID", paymentRef = "PAY-12", paymentChannel = channel)
            assertThat(bookedPaidRef(visit)).isEqualTo("PAY-12")
        }
    }

    @Test
    fun `a pay-in-clinic, a free and a refunded visit give nothing`() {
        listOf("PAY_IN_CLINIC", "NOT_REQUIRED", "REFUNDED", null).forEach { status ->
            assertThat(bookedPaidRef(AppointmentDetail(paymentStatus = status, paymentRef = "PAY-12"))).isNull()
        }
        assertThat(bookedPaidRef(null)).isNull()
    }

    @Test
    fun `a paid visit without a reference gives nothing`() {
        assertThat(bookedPaidRef(AppointmentDetail(paymentStatus = "PAID"))).isNull()
        assertThat(bookedPaidRef(AppointmentDetail(paymentStatus = "PAID", paymentRef = " "))).isNull()
    }

    // FU-D1: "Approve payment" on the visit, from the server's fields of `GET appointments/{id}`.
    private val payable =
        AppointmentDetail(
            id = 7,
            patientName = "A",
            doctorId = 3,
            startAt = "2026-11-04T05:00:00Z",
            endAt = "2026-11-04T05:30:00Z",
            paymentStatus = "PAY_IN_CLINIC",
            paymentAmountMinor = 15_000_000,
            paymentCurrency = "UZS",
            serviceTitle = "Consultation",
            clinicId = 1,
            canConfirmPayment = true,
        )

    @Test
    fun `Approve payment shows exactly when the server says so and the visit has a clinic and a currency`() {
        val target = visitConfirmTarget(payable, "Asia/Tashkent")!!
        assertThat(target.appointmentId).isEqualTo(7L)
        assertThat(target.doctorId).isEqualTo(3L)
        assertThat(target.priceMinor).isEqualTo(15_000_000L)
        assertThat(target.currency).isEqualTo("UZS")
        assertThat(target.zone).isEqualTo("Asia/Tashkent")
        // An old backend sends no flag; no clinic or no currency: nothing (the app never guesses one).
        assertThat(visitConfirmTarget(payable.copy(canConfirmPayment = false), null)).isNull()
        assertThat(visitConfirmTarget(payable.copy(clinicId = null), null)).isNull()
        assertThat(visitConfirmTarget(payable.copy(paymentCurrency = null), null)).isNull()
        assertThat(visitConfirmTarget(null, null)).isNull()
    }

    @Test
    fun `a confirm stamps the payment and hides the button, so the paid note shows`() {
        val after = VisitUiState(visit = payable).afterConfirm(SheetOutcome.Confirmed(PaymentConfirmed("PAY-40")), true)
        assertThat(visitConfirmTarget(after.visit, null)).isNull()
        assertThat(bookedPaidRef(after.visit)).isEqualTo("PAY-40")
        assertThat(after.visit?.paymentChannel).isEqualTo("CLINIC")
        assertThat(after.banner?.text).isEqualTo(Res.string.financesConfirmedNoRef)
        assertThat(after.banner?.args).containsExactly("A")
        val failed = SheetOutcome.Confirmed(PaymentConfirmed("PAY-40", receiptFailed = true))
        assertThat(VisitUiState(visit = payable).afterConfirm(failed, true).banner?.text)
            .isEqualTo(Res.string.financesReceiptNotUploaded)
        // Without Finances access the text doesn't send the user to History.
        assertThat(VisitUiState(visit = payable).afterConfirm(failed, false).banner?.text)
            .isEqualTo(Res.string.financesReceiptFailed)
    }

    @Test
    fun `already paid, a 403 and an unknown outcome hide the button and stamp nothing`() {
        val paid = VisitUiState(visit = payable).afterConfirm(SheetOutcome.AlreadyPaid("PAY-39"), true)
        assertThat(paid.banner?.text).isEqualTo(Res.string.financesAlreadyConfirmedRef)
        assertThat(paid.banner?.args).containsExactly("#PAY-39")
        val forbidden = VisitUiState(visit = payable).afterConfirm(SheetOutcome.Forbidden, true)
        assertThat(forbidden.banner?.text).isEqualTo(Res.string.financesNoAccessBody)
        val unknown = VisitUiState(visit = payable).afterConfirm(null, true)
        assertThat(unknown.banner).isNull()
        // Locked (warning and Retry) until a read of the visit succeeded.
        assertThat(unknown.paymentUnverified).isTrue()
        assertThat(paid.paymentUnverified).isFalse()
        listOf(paid, forbidden, unknown).forEach {
            assertThat(it.visit).isEqualTo(payable.copy(canConfirmPayment = false))
        }
    }

    @Test
    fun `a read after the sheet takes only the payment fields, so an End meanwhile stays`() {
        val ended = payable.copy(status = "COMPLETED", canConfirmPayment = false)
        val fresh = ended.copy(status = "IN_PROGRESS", paymentStatus = "PAID", paymentRef = "PAY-40")
        val merged = ended.withPaymentOf(fresh)
        assertThat(merged.status).isEqualTo("COMPLETED")
        assertThat(bookedPaidRef(merged)).isEqualTo("PAY-40")
        assertThat(merged.canConfirmPayment).isFalse()
    }
}

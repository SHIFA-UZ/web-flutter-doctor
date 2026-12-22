package shifa.doctor.ui.visit

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import shifa.doctor.data.model.AppointmentDetail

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
}

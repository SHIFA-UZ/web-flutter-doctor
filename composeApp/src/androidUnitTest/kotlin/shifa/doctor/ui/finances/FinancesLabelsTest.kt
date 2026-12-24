@file:Suppress("ktlint:standard:max-line-length")

package shifa.doctor.ui.finances

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.PaymentTotals
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.financesReceiptFailed
import shifa.doctor.generated.resources.financesReceiptTooLarge
import shifa.doctor.generated.resources.financesReceiptWrongType
import shifa.doctor.utils.DocumentPickerResult
import shifa.doctor.utils.Money

class FinancesLabelsTest {
    @Test
    fun `one currency prints one amount`() {
        assertThat(totalsText(listOf(CurrencyTotal("UZS", 3, 45_000_000)))).isEqualTo(Money.format(45_000_000, "UZS"))
    }

    @Test
    fun `two currencies print both in the server's order and are never added`() {
        val totals = listOf(CurrencyTotal("UZS", 3, 45_000_000), CurrencyTotal("USD", 1, 2_000))
        assertThat(totalsText(totals)).isEqualTo(Money.format(45_000_000, "UZS") + " · " + Money.format(2_000, "USD"))
        assertThat(
            totalsText(totals.reversed()),
        ).isEqualTo(Money.format(2_000, "USD") + " · " + Money.format(45_000_000, "UZS"))
    }

    @Test
    fun `no totals print nothing`() {
        assertThat(totalsText(emptyList())).isEmpty()
    }

    @Test
    fun `an entry without a currency is left out and a single amount without one prints a dash`() {
        assertThat(
            totalsText(listOf(CurrencyTotal(null, 1, 5), CurrencyTotal("UZS", 1, 100))),
        ).isEqualTo(Money.format(100, "UZS"))
        assertThat(totalsText(listOf(CurrencyTotal(null, 1, 5)))).isEmpty()
        assertThat(moneyText(100, null)).isEqualTo("—")
        assertThat(moneyText(2_000, "USD")).isEqualTo(Money.format(2_000, "USD"))
    }

    @Test
    fun `a compact amount carries its currency code`() {
        assertThat(compactText(15_000_000, "UZS")).isEqualTo("150K\u00A0UZS")
        assertThat(compactText(15_000_000, null)).isEqualTo("—")
    }

    @Test
    fun `a docx, an empty file, a file over 10 MB and an unreadable file are refused, a pdf, jpg, jpeg and png pass`() {
        fun file(
            name: String,
            size: Int = 10,
            failed: Boolean = false,
        ) = DocumentPickerResult("uri", name, ByteArray(size), failed)
        assertThat(receiptProblem(file("a.docx"))).isEqualTo(Res.string.financesReceiptWrongType)
        assertThat(receiptProblem(file("a.pdf", 10 * 1024 * 1024 + 1))).isEqualTo(Res.string.financesReceiptTooLarge)
        assertThat(receiptProblem(file("a.pdf", failed = true))).isEqualTo(Res.string.financesReceiptFailed)
        listOf("a.pdf", "b.jpg", "d.png").forEach {
            assertThat(receiptProblem(file(it, size = 0))).isEqualTo(Res.string.financesReceiptWrongType)
        }
        listOf("a.pdf", "b.JPG", "c.jpeg", "d.png").forEach { assertThat(receiptProblem(file(it))).isNull() }
        assertThat(file("d.png").toReceipt().mime).isEqualTo("image/png")
        assertThat(file("c.jpeg").toReceipt().mime).isEqualTo("image/jpeg")
        assertThat(file("a.pdf").toReceipt().mime).isEqualTo("application/pdf")
    }

    @Test
    fun `the history sum prints each currency's collected amount`() {
        val totals =
            listOf(
                PaymentTotals("UZS", 37, 910_000_000, 5_000_000, 905_000_000),
                PaymentTotals("USD", 1, 2_000, 0, 2_000),
            )
        assertThat(
            collectedText(totals),
        ).isEqualTo(Money.format(905_000_000, "UZS") + " · " + Money.format(2_000, "USD"))
    }

    private fun clinics(answer: String) =
        ClinicsRepository(
            {
                createHttpClient(
                    { null },
                    MockEngine {
                        if (answer.isEmpty()) {
                            respond("{}", HttpStatusCode.InternalServerError)
                        } else {
                            respond(answer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        }
                    },
                )
            },
            com.russhwolf.settings.MapSettings(),
            { "u1" },
        )

    @Test
    fun `doctor options are the members with a doctor profile, by name`() =
        runBlocking {
            val roster =
                """[{"doctorProfileId":22,"displayName":"bobur Aliyev","membershipRole":"DOCTOR"},
                {"userId":5,"displayName":"Anna","membershipRole":"RECEPTIONIST"},
                {"doctorProfileId":21,"displayName":"Aziza Karimova","membershipRole":"CLINIC_ADMIN"}]"""
            assertThat(clinics(roster).doctorOptions(1))
                .containsExactly(FinanceOption(21, "Aziza Karimova"), FinanceOption(22, "bobur Aliyev"))
                .inOrder()
        }

    @Test
    fun `a failed roster read gives no options`() =
        runBlocking {
            assertThat(clinics("").doctorOptions(1)).isEmpty()
        }

    @Test
    fun `history and insights list the periods shortest first and only history has all time, last`() {
        assertThat(periods(all = false).map { it.first }).containsExactly("mtd", "30d", "3m", "6m").inOrder()
        assertThat(periods(all = true).map { it.first }).containsExactly("mtd", "30d", "3m", "6m", "all").inOrder()
    }
}

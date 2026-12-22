@file:Suppress("ktlint:standard:max-line-length")

package shifa.doctor.data.model

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.KSerializer
import org.junit.Test
import shifa.doctor.data.api.apiJson

class FinancesModelsTest {
    // Each model with its currency read from an answer; the reader coerces, so a default code would sneak in here.
    private val currencyOf: List<Pair<KSerializer<*>, (Any?) -> String?>> =
        listOf(
            CurrencyTotal.serializer() to { (it as CurrencyTotal).currency },
            ApprovalRow.serializer() to { (it as ApprovalRow).currency },
            ConfirmedRow.serializer() to { (it as ConfirmedRow).currency },
            HistoryPayment.serializer() to { (it as HistoryPayment).currency },
            PaymentTotals.serializer() to { (it as PaymentTotals).currency },
            RefundRow.serializer() to { (it as RefundRow).currency },
            PaymentDetail.serializer() to { (it as PaymentDetail).currency },
            Insights.serializer() to { (it as Insights).currency },
        )

    @Test
    fun `a row without a currency reads as null, never UZS`() {
        currencyOf.forEach { (serializer, currency) ->
            assertThat(currency(apiJson.decodeFromString(serializer, """{"amountMinor":100}"""))).isNull()
        }
    }

    @Test
    fun `a null currency reads as null`() {
        currencyOf.forEach { (serializer, currency) ->
            assertThat(currency(apiJson.decodeFromString(serializer, """{"currency":null}"""))).isNull()
        }
    }

    @Test
    fun `a payment detail without a currency cannot be refunded`() {
        val p =
            apiJson.decodeFromString(
                PaymentDetail.serializer(),
                """{"refundableMinor":100,"refundRoutes":["CLINIC"]}""",
            )
        assertThat(p.canRefund).isFalse()
        assertThat(p.copy(currency = "UZS").canRefund).isTrue()
    }
}

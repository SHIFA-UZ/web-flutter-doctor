package shifa.doctor.utils

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MoneyTest {
    private val g = ' '
    private val n = ' '

    @Test
    fun `UZS is whole sums, grouped, tiyin only below half a sum`() {
        assertThat(Money.format(125_000_000, "UZS")).isEqualTo("1${g}250${g}000${n}UZS")
        assertThat(Money.format(15_000_000, "uzs")).isEqualTo("150${g}000${n}UZS") // dev's consultationPriceMinor
        assertThat(Money.format(0, "UZS")).isEqualTo("0${n}UZS")
        assertThat(Money.format(-45_000_000, "UZS")).isEqualTo("−450${g}000${n}UZS")
        assertThat(Money.format(149, "UZS")).isEqualTo("1${n}UZS")
        // Less than half a sum would read "0 UZS" for money that exists: its tiyin are shown (FIN-D5b).
        assertThat(Money.format(30, "UZS")).isEqualTo("0.30${n}UZS")
        assertThat(Money.format(-5, "UZS")).isEqualTo("\u22120.05${n}UZS")
        assertThat(Money.format(50, "UZS")).isEqualTo("1${n}UZS")
        assertThat(Money.format(Long.MAX_VALUE, "UZS")).doesNotContain("\u2212") // no overflow into a sign
        assertThat(
            Money.format(Long.MIN_VALUE, "USD"),
        ).isEqualTo("\u221292${g}233${g}720${g}368${g}547${g}758.08${n}USD")
    }

    @Test
    fun `other currencies show two decimals`() {
        assertThat(Money.format(125_050, "USD")).isEqualTo("1${g}250.50${n}USD")
        assertThat(Money.format(5, "EUR")).isEqualTo("0.05${n}EUR")
    }

    @Test
    fun `typed amounts parse to minor units`() {
        assertThat(Money.parse("1 250 000", "UZS")).isEqualTo(125_000_000)
        assertThat(Money.parse("1250000", "UZS")).isEqualTo(125_000_000)
        assertThat(Money.parse("1250.50", "USD")).isEqualTo(125_050)
        assertThat(Money.parse("1250,5", "USD")).isEqualTo(125_050)
        listOf("", ".", ",", "12a", "1.2.3", "1.234", "92233720368547758.08").forEach {
            assertThat(Money.parse(it, "USD")).isNull()
        }
        assertThat(Money.parse("1250.50", "UZS")).isNull() // no tiyin
    }

    @Test
    fun `compact amounts are whole units, then K, M and B with one decimal, no code`() {
        assertThat(Money.compact(0)).isEqualTo("0")
        assertThat(Money.compact(99_900)).isEqualTo("999")
        assertThat(Money.compact(15_000_000)).isEqualTo("150K")
        assertThat(Money.compact(120_000_000)).isEqualTo("1.2M")
        assertThat(Money.compact(99_995_000)).isEqualTo("1M") // 999 950 rounds up to the next unit
        assertThat(Money.compact(100_000_000_000)).isEqualTo("1B")
        assertThat(Money.compact(-15_000_000)).isEqualTo("\u2212150K")
        assertThat(Money.compact(250_050)).isEqualTo("2.5K")
        // The backend's cap (10^15 minor units) is 10 trillion sums: a total can reach it.
        assertThat(Money.compact(1_000_000_000_000_000)).isEqualTo("10T")
        assertThat(Money.compact(99_995_000_000_000)).isEqualTo("1T")
    }
}

package shifa.doctor.utils

import kotlin.math.abs

/**
 * The one money formatter (CORE-09; flow 09 README "Money formatting", 09 §8). Amounts are integers in minor units
 * (1/100) with a currency code. UZS shows whole units, not tiyin: "1 250 000 UZS"; only less than half a sum shows
 * its tiyin ("0.30 UZS"), since a rounded "0 UZS" would hide money that exists (FIN-D5b). Other currencies show two
 * decimals: "1 250.50 USD". Thousands are grouped with a narrow no-break space (the spec's thin space, but one a line
 * can't break inside); the currency follows after a no-break space. Zero is "0 UZS"; "—" is for "no value", not here.
 */
object Money {
    private const val GROUP = ' '
    private const val NBSP = ' '
    private const val MINUS = '−'

    fun format(
        minor: Long,
        currency: String,
    ): String {
        val code = currency.uppercase()
        val sign = if (minor < 0) MINUS.toString() else ""
        // Quotient and remainder of the magnitude, computed without abs() (abs(Long.MIN_VALUE) stays negative).
        val whole = abs(minor / 100)
        val cents = abs(minor % 100)
        val number =
            if (code == "UZS" && (whole > 0 || cents == 0L || cents >= 50)) {
                group(if (cents >= 50) whole + 1 else whole) // tiyin are not shown: round to the nearest sum
            } else {
                "${group(whole)}.${cents.toString().padStart(2, '0')}"
            }
        return "$sign$number$NBSP$code"
    }

    /**
     * An amount the doctor typed ("1 250 000", "1250000", "1250.50", "1250,5") to minor units; null when it isn't one.
     * UZS takes whole units only.
     */
    fun parse(
        text: String,
        currency: String,
    ): Long? {
        val clean = text.filterNot { it.isWhitespace() || it == GROUP || it == NBSP }.replace(',', '.')
        if (clean.none(
                Char::isDigit,
            ) || clean.count { it == '.' } > 1 || clean.any { !it.isDigit() && it != '.' }
        ) {
            return null
        }
        val whole = clean.substringBefore('.').ifEmpty { "0" }
        val fraction = clean.substringAfter('.', "")
        if (fraction.length > 2 || (currency.equals("UZS", ignoreCase = true) && fraction.isNotEmpty())) return null
        val units = whole.toLongOrNull() ?: return null
        val cents = fraction.padEnd(2, '0').toLong()
        if (units > (Long.MAX_VALUE - cents) / 100) return null
        return units * 100 + cents
    }

    /**
     * A short amount for KPI tiles and chart axes, without the currency code: whole units below 1 000, then `150K`,
     * `1.2M`, `1.2B`, `1.2T` (one decimal, dropped when it is 0). The letters are the same in every locale (the
     * design's).
     * One rule for every currency; the minor part is dropped.
     */
    fun compact(minor: Long): String {
        val units = abs(minor / 100)
        val sign = if (minor < 0 && units > 0) MINUS.toString() else ""
        if (units < 1_000) return "$sign$units"

        // Tenths of the largest unit the amount reaches, rounded; a rounding up to 1 000 takes the next unit
        // (999 950 is "1M", not "1000K").
        fun tenths(unit: Long) = (units * 10 + unit / 2) / unit
        val steps = listOf(1_000L to "K", 1_000_000L to "M", 1_000_000_000L to "B", 1_000_000_000_000L to "T")
        val (unit, letter) = steps.last { (u, _) -> units >= u || tenths(u) >= 10 && tenths(u / 1_000) >= 10_000 }
        val n = tenths(unit)
        val text = if (n % 10 == 0L) "${n / 10}" else "${n / 10}.${n % 10}"
        return "$sign$text$letter"
    }

    /** A whole count grouped like money ("12 345"; REPORT-01's SMS count). */
    fun group(value: Long): String =
        value.toString().reversed().chunked(
            3,
        ).joinToString(GROUP.toString()).reversed()
}

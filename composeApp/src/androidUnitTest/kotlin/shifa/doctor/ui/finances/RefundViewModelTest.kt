@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.ui.finances

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.DayKey
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.PaymentDetail
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.amountBucket
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.amountGreaterThanZero
import shifa.doctor.generated.resources.financesAmountTooLarge
import shifa.doctor.generated.resources.financesAmountWholeSums
import shifa.doctor.generated.resources.financesRefundFailed
import shifa.doctor.generated.resources.financesRefundTooMuch
import shifa.doctor.generated.resources.paymentOutcomeUnknown
import shifa.doctor.generated.resources.paymentStillProcessing
import shifa.doctor.stopAll
import shifa.doctor.utils.Money

@OptIn(ExperimentalCoroutinesApi::class)
class RefundViewModelTest {
    private val created = mutableListOf<androidx.lifecycle.ViewModel>()

    // "path body" of every refund, and its Idempotency-Key.
    private val writes = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val keys = java.util.concurrent.CopyOnWriteArrayList<String?>()
    private val reads = java.util.concurrent.atomic.AtomicInteger()

    // Answers to the refund calls, in order; null = no answer at all. Empty: 201.
    private val refundAnswers = ArrayDeque<Pair<HttpStatusCode, String>?>()
    private var detail: Pair<HttpStatusCode, String> =
        HttpStatusCode.OK to
            """{"ref":"PAY-1042","number":1042,"channel":"CLINIC","status":"PARTIALLY_REFUNDED","amountMinor":30000000,"refundedMinor":20000000,"collectedMinor":10000000,"currency":"UZS","refundableMinor":10000000,"refundRoutes":["CLINIC"]}"""

    private val client =
        createHttpClient(
            { null },
            MockEngine { req ->
                val path = req.url.encodedPath.removePrefix("/api/")
                val answer: Pair<HttpStatusCode, String>? =
                    when {
                        path.endsWith("/refunds") && req.method == HttpMethod.Post -> {
                            writes += "$path ${req.body.toByteArray().decodeToString()}"
                            keys += req.headers["Idempotency-Key"]
                            if (refundAnswers.isEmpty()) {
                                HttpStatusCode.Created to """{"refundId":311,"paymentRef":"PAY-1042","refundableMinor":0}"""
                            } else {
                                refundAnswers.removeFirst()
                            }
                        }
                        path == "clinics/1/finance/payment-history/PAY-1042" -> detail.also { reads.incrementAndGet() }
                        path == "calendar" -> HttpStatusCode.OK to "[]"
                        else -> HttpStatusCode.NotFound to "{}"
                    }
                if (answer == null) throw java.io.IOException("no answer")
                respond(answer.second, answer.first, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
    private val repo = FinancesRepository { client }
    private val calendar = CalendarRepository({ client })
    private val tracker = RecordingTracker()
    private val visitDay = DayKey(LocalDate(2026, 12, 22))

    private val payment =
        PaymentDetail(
            ref = "PAY-1042",
            number = 1042,
            channel = "CLINIC",
            status = "PAID",
            amountMinor = 30_000_000,
            collectedMinor = 30_000_000,
            currency = "UZS",
            patientName = "Dilnoza Rahimova",
            appointmentStartAt = "2026-12-22T05:30:00Z",
            refundableMinor = 30_000_000,
            refundRoutes = listOf("CLINIC"),
        )
    private val partly = payment.copy(refundedMinor = 5_000_000, refundableMinor = 25_000_000)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        created.stopAll()
        Dispatchers.resetMain()
    }

    private fun waitFor(check: () -> Boolean) {
        repeat(300) {
            if (check()) return
            Thread.sleep(10)
        }
        error("timed out")
    }

    private fun vm(p: PaymentDetail = payment): RefundViewModel =
        RefundViewModel(1, p, repo, tracker, calendar).also {
            created += it
        }

    private fun RefundViewModel.sendAndWait(): RefundUiState {
        val before = writes.size
        send()
        waitFor { writes.size > before && !state.value.busy }
        return state.value
    }

    private fun conflict(code: String) = HttpStatusCode.Conflict to """{"status":409,"code":"$code","requestId":"r9"}"""

    private val refundPath = "clinics/1/finance/payment-history/PAY-1042/refunds"

    @Test
    fun `the step starts with everything that can still be refunded`() {
        val full = vm().state.value
        assertThat(full.amount).isEqualTo("300000")
        assertThat(full.amountMinor).isEqualTo(30_000_000)
        assertThat(full.full).isTrue()
        assertThat(full.percent).isEqualTo(100f)

        val part = vm(partly).state.value
        assertThat(part.amountMinor).isEqualTo(25_000_000)
        assertThat(part.full).isFalse() // something was refunded before
    }

    @Test
    fun `a quick amount is rounded to the step and never passes the limit`() {
        // 100 000 sums or more: steps of 1 000 sums. 25 % of 250 000 = 62 500 → 63 000.
        assertThat(refundStep(partly, 25)).isEqualTo(6_300_000)
        // Below 100 000 sums: steps of 100 sums. 75 % of 33 333 = 24 999.75 → 25 000.
        val small = payment.copy(amountMinor = 3_333_300, refundableMinor = 3_333_300)
        assertThat(refundStep(small, 75)).isEqualTo(2_500_000)
        // 99 % of 4 095 = 4 054.05 would round up to 4 100, above what is left: capped at 4 095.
        val odd = payment.copy(amountMinor = 409_500, refundableMinor = 409_500)
        assertThat(refundStep(odd, 99)).isEqualTo(409_500)
        assertThat(refundStep(payment.copy(refundableMinor = 0), 50)).isEqualTo(0)

        val classToTest = vm(partly)
        classToTest.percent(25f)
        assertThat(classToTest.state.value.amount).isEqualTo("63000")
    }

    @Test
    fun `zero and too much show their errors as typed and send nothing`() {
        val classToTest = vm(partly)
        assertThat(classToTest.state.value.amountError).isNull()
        classToTest.amount("250 001")
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesRefundTooMuch) // before any tap
        assertThat(classToTest.state.value.valid).isFalse() // the button is off
        classToTest.amount("0")
        classToTest.send()
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.amountGreaterThanZero)
        classToTest.amount("")
        classToTest.send()
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.amountGreaterThanZero)
        classToTest.amount("250 001")
        classToTest.send()
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesRefundTooMuch)
        // Refused before anything is launched: no send started.
        assertThat(classToTest.state.value.busy).isFalse()
        assertThat(writes).isEmpty()
        classToTest.amount("250 000")
        assertThat(classToTest.state.value.amountError).isNull()
        classToTest.amount("1000.5")
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountWholeSums)
        classToTest.amount("12345678901234567890")
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountTooLarge)
    }

    @Test
    fun `an amount above the backend's cap is refused even when more is left`() {
        val huge = payment.copy(amountMinor = 3_000_000_000_000_000, refundableMinor = 3_000_000_000_000_000)
        val classToTest = vm(huge)
        classToTest.amount("10 000 000 000 001") // 10^15 minor units and one sum
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountTooLarge)
        assertThat(classToTest.state.value.valid).isFalse()
        classToTest.send()
        assertThat(classToTest.state.value.busy).isFalse()
        assertThat(writes).isEmpty()
        classToTest.amount("10 000 000 000 000") // the cap itself
        assertThat(classToTest.state.value.valid).isTrue()
    }

    @Test
    fun `the card route is disabled unless the payment allows it`() {
        val classToTest = vm()
        assertThat(classToTest.state.value.cardAllowed).isFalse()
        classToTest.route("CARD")
        assertThat(classToTest.state.value.route).isEqualTo("CLINIC")

        val card = vm(payment.copy(refundRoutes = listOf("CLINIC", "CARD")))
        card.route("CARD")
        assertThat(card.state.value.route).isEqualTo("CARD")
        card.sendAndWait()
        assertThat(writes.single()).isEqualTo("""$refundPath {"amountMinor":30000000,"route":"CARD"}""")
    }

    @Test
    fun `a refund sends amount, route and reason with a key`() {
        val classToTest = vm()
        classToTest.amount("100 000")
        classToTest.reason("OVERCHARGE")
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.refunded != null }
        assertThat(writes.single()).isEqualTo(
            """$refundPath {"amountMinor":10000000,"route":"CLINIC","reasonCode":"OVERCHARGE"}""",
        )
        assertThat(keys.single()).isNotEmpty()
        assertThat(classToTest.state.value.refunded).isEqualTo(10_000_000)
        assertThat(classToTest.state.value.error).isNull()
    }

    @Test
    fun `the request carries amount, route and reason and no currency`() {
        val classToTest = vm()
        classToTest.reason("VISIT_CANCELLED")
        classToTest.sendAndWait()
        val body = writes.single().substringAfter(' ')
        assertThat(body).isEqualTo("""{"amountMinor":30000000,"route":"CLINIC","reasonCode":"VISIT_CANCELLED"}""")
        assertThat(body).doesNotContain("currency")
        assertThat(body).doesNotContain("note")
    }

    @Test
    fun `the slider's percent becomes an amount on the step and 100 percent is exactly the refundable amount`() {
        val odd = partly.copy(refundableMinor = 25_030_000)
        val classToTest = vm(odd)
        classToTest.percent(33.4f) // 33 % of 250 300 = 82 599 → 83 000
        assertThat(classToTest.state.value.amountMinor).isEqualTo(8_300_000)
        assertThat(classToTest.state.value.percent).isWithin(0.1f).of(33.16f)
        classToTest.percent(100f)
        assertThat(classToTest.state.value.amountMinor).isEqualTo(25_030_000)

        // UZS is typed in whole sums: the whole sums of what is left mean all of it, so no tiyin stay behind.
        val tiyin = vm(partly.copy(refundableMinor = 10_099))
        assertThat(tiyin.state.value.amount).isEqualTo("100")
        assertThat(tiyin.state.value.amountMinor).isEqualTo(10_099)
        tiyin.percent(50f)
        tiyin.percent(100f)
        assertThat(tiyin.state.value.amountMinor).isEqualTo(10_099)
        // Less than one sum left: the step still opens on all of it; a typed zero stays zero.
        val crumbs = vm(partly.copy(refundableMinor = 99))
        assertThat(crumbs.state.value.amountMinor).isEqualTo(99)
        crumbs.amount("0")
        assertThat(crumbs.state.value.amountMinor).isEqualTo(0)
        assertThat(crumbs.state.value.valid).isFalse()
    }

    @Test
    fun `Full sends exactly what is left, tiyin included, whatever the field shows`() {
        listOf(99L, 1_234_567L).forEach { left ->
            val classToTest = vm(partly.copy(refundableMinor = left))
            classToTest.amount("1")
            classToTest.percent(100f)
            assertThat(classToTest.state.value.valid).isTrue()
            assertThat(classToTest.state.value.amountError).isNull()
            classToTest.sendAndWait()
            assertThat(writes.last()).isEqualTo("""$refundPath {"amountMinor":$left,"route":"CLINIC"}""")
        }
    }

    @Test
    fun `a refund, or closing after a lost answer, drops the visit's cached calendar days`() {
        runBlocking { calendar.day(visitDay) }
        assertThat(calendar.state.value.days).isNotEmpty()
        val classToTest = vm()
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.refunded != null }
        assertThat(calendar.state.value.days).isEmpty()

        refundAnswers += HttpStatusCode.BadGateway to "{}"
        runBlocking { calendar.day(visitDay) }
        val lost = vm()
        lost.sendAndWait()
        assertThat(calendar.state.value.days).isNotEmpty()
        assertThat(lost.back()).isTrue()
        assertThat(calendar.state.value.days).isEmpty()
    }

    @Test
    fun `a full UZS refund typed in whole sums sends the tiyin too`() {
        val classToTest = vm(partly.copy(refundableMinor = 1_234_567))
        classToTest.amount("12 345")
        classToTest.sendAndWait()
        assertThat(writes.single()).isEqualTo("""$refundPath {"amountMinor":1234567,"route":"CLINIC"}""")
    }

    @Test
    fun `after a lost answer everything is locked and retry sends the same body with the same key`() {
        refundAnswers += null
        val classToTest = vm()
        classToTest.amount("50000")
        val s = classToTest.sendAndWait()
        assertThat(s.unsure).isTrue()
        assertThat(s.error?.text).isEqualTo(Res.string.paymentOutcomeUnknown)
        assertThat(s.refunded).isNull()
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.refunded != null }
        assertThat(writes).hasSize(2)
        assertThat(writes[1]).isEqualTo(writes[0])
        assertThat(keys[1]).isEqualTo(keys[0])
    }

    @Test
    fun `a field change after an unknown outcome is ignored`() {
        refundAnswers += HttpStatusCode.ServiceUnavailable to "{}"
        val classToTest = vm(payment.copy(refundRoutes = listOf("CLINIC", "CARD")))
        classToTest.amount("50000")
        val before = classToTest.sendAndWait()
        classToTest.amount("1")
        classToTest.percent(25f)
        classToTest.route("CARD")
        classToTest.reason("OTHER")
        assertThat(classToTest.state.value).isEqualTo(before)
        classToTest.sendAndWait()
        assertThat(writes[1]).isEqualTo(writes[0])
        assertThat(keys[1]).isEqualTo(keys[0])
    }

    @Test
    fun `still processing keeps the key - Retry sends it again and Close goes back without a new send`() {
        refundAnswers += conflict("IDEMPOTENCY_IN_PROGRESS")
        refundAnswers += conflict("IDEMPOTENCY_IN_PROGRESS")
        val classToTest = vm()
        val s = classToTest.sendAndWait()
        assertThat(s.unsure).isTrue()
        assertThat(s.error?.text).isEqualTo(Res.string.paymentStillProcessing)
        classToTest.sendAndWait()
        assertThat(keys[1]).isEqualTo(keys[0])
        assertThat(classToTest.back()).isTrue()
        classToTest.send()
        assertThat(classToTest.state.value.busy).isFalse() // busy is set before any send starts
        assertThat(writes).hasSize(2)
    }

    @Test
    fun `closing after a lost answer drops the key and goes back so the detail is read again`() {
        refundAnswers += HttpStatusCode.BadGateway to "{}"
        val classToTest = vm()
        classToTest.sendAndWait()
        val changed = repo.changed.value
        assertThat(classToTest.back()).isTrue()
        assertThat(repo.changed.value).isEqualTo(changed + 1)
        classToTest.send()
        assertThat(classToTest.state.value.busy).isFalse() // busy is set before any send starts
        assertThat(writes).hasSize(1)

        // A plain Back asks nothing to read again (the opener reads the detail anyway).
        val plain = vm()
        val now = repo.changed.value
        assertThat(plain.back()).isTrue()
        assertThat(repo.changed.value).isEqualTo(now)
    }

    @Test
    fun `no text says that nothing was refunded after a lost answer`() {
        listOf(
            null,
            HttpStatusCode.BadGateway to "{}",
            HttpStatusCode.GatewayTimeout to "{}",
            conflict("IDEMPOTENCY_KEY_REUSED"),
        )
            .forEach { answer ->
                refundAnswers += answer
                val s = vm().sendAndWait()
                assertThat(s.unsure).isTrue()
                assertThat(s.error?.text).isEqualTo(Res.string.paymentOutcomeUnknown)
                assertThat(s.error?.text).isNotEqualTo(Res.string.financesRefundFailed)
            }
    }

    @Test
    fun `a refused refund gets a new key for the next send`() {
        refundAnswers += HttpStatusCode.BadRequest to """{"status":400,"code":"VALIDATION","requestId":"r1"}"""
        val classToTest = vm()
        val s = classToTest.sendAndWait()
        assertThat(s.unsure).isFalse()
        assertThat(s.error?.text).isEqualTo(Res.string.financesRefundFailed)
        assertThat(s.error?.requestId).isEqualTo("r1")
        classToTest.amount("100000") // editable again
        assertThat(classToTest.state.value.amount).isEqualTo("100000")
        classToTest.sendAndWait()
        assertThat(keys[1]).isNotEqualTo(keys[0])
    }

    @Test
    fun `a 409 reads the payment again, lowers the amount to what is left and says so`() {
        refundAnswers += conflict("CONFLICT")
        val classToTest = vm()
        classToTest.sendAndWait()
        waitFor { reads.get() == 1 && !classToTest.state.value.busy }
        val s = classToTest.state.value
        assertThat(s.payment.refundableMinor).isEqualTo(10_000_000)
        assertThat(s.amountMinor).isEqualTo(10_000_000)
        assertThat(s.unsure).isFalse()
        assertThat(s.error?.text).isEqualTo(Res.string.financesRefundTooMuch)
        assertThat(s.error?.args).containsExactly(Money.format(10_000_000, "UZS"))
        assertThat(s.full).isFalse()

        classToTest.sendAndWait()
        assertThat(writes[1]).contains(""""amountMinor":10000000""")
        assertThat(keys[1]).isNotEqualTo(keys[0])
    }

    @Test
    fun `a 409 whose fresh read takes the card route away goes back to the clinic route`() {
        refundAnswers += conflict("CONFLICT")
        val classToTest = vm(payment.copy(refundRoutes = listOf("CLINIC", "CARD")))
        classToTest.route("CARD")
        classToTest.sendAndWait()
        waitFor { reads.get() == 1 && !classToTest.state.value.busy }
        assertThat(classToTest.state.value.route).isEqualTo("CLINIC")
        assertThat(classToTest.state.value.cardAllowed).isFalse()
    }

    @Test
    fun `a 409 whose fresh read lists no route keeps the refund off`() {
        refundAnswers += conflict("CONFLICT")
        detail = HttpStatusCode.OK to detail.second.replace("[\"CLINIC\"]", "[]")
        val classToTest = vm()
        classToTest.sendAndWait()
        waitFor { reads.get() == 1 && !classToTest.state.value.busy }
        assertThat(classToTest.state.value.error?.text).isEqualTo(Res.string.financesRefundFailed)
        assertThat(classToTest.state.value.valid).isFalse()
        classToTest.send()
        assertThat(classToTest.state.value.busy).isFalse()
        assertThat(writes).hasSize(1)
    }

    @Test
    fun `a 409 whose fresh read fails says the refund failed`() {
        refundAnswers += conflict("CONFLICT")
        detail = HttpStatusCode.InternalServerError to "{}"
        val classToTest = vm()
        classToTest.sendAndWait()
        waitFor { reads.get() == 1 && !classToTest.state.value.busy }
        assertThat(classToTest.state.value.error?.text).isEqualTo(Res.string.financesRefundFailed)
        assertThat(classToTest.state.value.payment).isEqualTo(payment)
    }

    @Test
    fun `a 403 closes the step through onForbidden`() {
        refundAnswers += HttpStatusCode.Forbidden to """{"status":403,"code":"FORBIDDEN"}"""
        val classToTest = vm()
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.forbidden }
        assertThat(classToTest.state.value.refunded).isNull()
        classToTest.send()
        assertThat(classToTest.state.value.busy).isFalse() // busy is set before any send starts
        assertThat(writes).hasSize(1)
    }

    @Test
    fun `the event carries a bucket and the route, never the amount or the reference`() {
        val classToTest = vm()
        classToTest.reason("PATIENT_COMPLAINT")
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.refunded != null }
        val event = tracker.events.single()
        assertThat(event)
            .isEqualTo(
                FinancesEvents.RefundRecorded("clinic", amountBucket(30_000_000, "UZS"), true, "patient_complaint"),
            )
        assertThat(event.properties.keys).containsNoneOf("amount", "amount_minor", "ref", "payment_ref")
        assertThat(event.properties.values.map { it.toString() }).containsNoneOf("30000000", "PAY-1042")

        refundAnswers += null
        vm().sendAndWait()
        assertThat(tracker.events.last()).isEqualTo(FinancesEvents.RefundFailed("clinic", "network"))
    }
}

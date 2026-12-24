@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.ui.finances

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.DayKey
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.PaymentConfirmed
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.amountBucket
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.data.treatmentplans.TreatmentPlansRepository
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.financesAlreadyConfirmed
import shifa.doctor.generated.resources.financesAmountError
import shifa.doctor.generated.resources.financesAmountTooLarge
import shifa.doctor.generated.resources.financesAmountWholeSums
import shifa.doctor.generated.resources.financesConfirmFailed
import shifa.doctor.generated.resources.financesHintTooEarly
import shifa.doctor.generated.resources.financesNotConfirmable
import shifa.doctor.generated.resources.financesReceiptTooLarge
import shifa.doctor.generated.resources.financesReceiptWrongType
import shifa.doctor.generated.resources.offlineActionUnavailable
import shifa.doctor.generated.resources.paymentOutcomeUnknown
import shifa.doctor.generated.resources.paymentStillProcessing
import shifa.doctor.stopAll
import shifa.doctor.ui.clinic.PayMethod
import shifa.doctor.utils.DocumentPickerResult

@OptIn(ExperimentalCoroutinesApi::class)
class ConfirmPaymentViewModelTest {
    private val created = mutableListOf<androidx.lifecycle.ViewModel>()

    // "path body" of every write, and the Idempotency-Key of each confirm.
    private val writes = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val keys = java.util.concurrent.CopyOnWriteArrayList<String?>()
    private val servicesReads = java.util.concurrent.atomic.AtomicInteger()
    private var services: Pair<HttpStatusCode, String> =
        HttpStatusCode.OK to
            """[{"key":"catalog:5","title":"Cleaning (deep)","defaultPriceMinor":20000000,"currency":"UZS","active":true},
            {"key":"doctor:22:service:9","title":"Consultation","defaultPriceMinor":15000000,"currency":"UZS","active":true},
            {"key":"catalog:6","title":"Old","defaultPriceMinor":100,"currency":"UZS","active":false},
            {"key":"catalog:9","title":"Cleaning","defaultPriceMinor":30000000,"currency":"UZS","active":true},
            {"key":"catalog:7","title":"Abroad","defaultPriceMinor":2000,"currency":"USD","active":true}]"""

    // Answers to the confirm calls, in order; null = no answer at all.
    private val confirmAnswers = ArrayDeque<Pair<HttpStatusCode, String>?>()
    private var receiptStatus = HttpStatusCode.OK
    private var notCollectedAnswer: Pair<HttpStatusCode, String>? = HttpStatusCode.OK to "{}"
    private val ok = HttpStatusCode.OK to """{"paymentRef":"PAY-131","paidAt":"2026-12-22T06:00:00Z"}"""

    private val client =
        createHttpClient(
            { null },
            MockEngine { req ->
                val path = req.url.encodedPath.removePrefix("/api/")
                val answer: Pair<HttpStatusCode, String>? =
                    when {
                        path == "treatment-plans/plan-services" -> services.also { servicesReads.incrementAndGet() }
                        path == "calendar" -> HttpStatusCode.OK to "[]"
                        path.endsWith("confirm-payment") -> {
                            writes += "$path ${req.body.toByteArray().decodeToString()}"
                            keys += req.headers["Idempotency-Key"]
                            if (confirmAnswers.isEmpty()) ok else confirmAnswers.removeFirst()
                        }
                        path.endsWith("not-collected") -> {
                            writes += "$path ${req.body.toByteArray().decodeToString()}"
                            notCollectedAnswer
                        }
                        path.endsWith("/receipt") -> {
                            writes += path
                            receiptStatus to "{}"
                        }
                        else -> HttpStatusCode.OK to "{}"
                    }
                if (answer == null) throw java.io.IOException("no answer")
                respond(answer.second, answer.first, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
    private val repo = FinancesRepository { client }
    private val calendar = CalendarRepository({ client })
    private val tracker = RecordingTracker()
    private val visitDay = DayKey(LocalDate(2026, 12, 22))

    private val target =
        ConfirmTarget(
            appointmentId = 202,
            patientName = "Dilnoza Rahimova",
            start = Instant.parse("2026-12-22T05:30:00Z"),
            end = Instant.parse("2026-12-22T06:00:00Z"),
            zone = "Asia/Tashkent",
            doctorId = 22,
            doctorName = "Bobur Aliyev",
            serviceTitle = "Cleaning",
            priceMinor = 30_000_000,
            currency = "UZS",
        )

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

    private fun vm(): ConfirmPaymentViewModel =
        ConfirmPaymentViewModel(1, target, "approvals", repo, TreatmentPlansRepository { client }, calendar, tracker)
            .also { created += it }

    private fun loaded(): ConfirmPaymentViewModel = vm().also { v -> waitFor { v.state.value.services.size == 3 } }

    private fun notCollected() =
        NotCollectedViewModel(1, target, "appointment", repo, calendar, tracker).also {
            created += it
        }

    private fun ConfirmPaymentViewModel.sendAndWait(): ConfirmPaymentUiState {
        val before = writes.size
        confirm()
        waitFor { writes.size > before && (!state.value.busy || state.value.outcome != null) }
        return state.value
    }

    private fun cacheVisitDay() = runBlocking { calendar.day(visitDay) }

    private fun conflict(code: String) = HttpStatusCode.Conflict to """{"status":409,"code":"$code","requestId":"r9"}"""

    private val pdf = DocumentPickerResult("u", "slip.pdf", ByteArray(10))

    @Test
    fun `the sheet starts with the booked service and its price`() {
        val s = vm().state.value
        assertThat(s.service).isEqualTo(ServiceChoice(null, "Cleaning", 30_000_000))
        assertThat(s.services.first()).isEqualTo(s.service)
        assertThat(s.amount).isEqualTo("300000")
        assertThat(s.adjusted).isFalse()
    }

    @Test
    fun `choosing another service sets the amount to its price and sends its key unchanged`() {
        val classToTest = loaded()
        assertThat(classToTest.state.value.services.map { it.key })
            .containsExactly(null, "catalog:5", "doctor:22:service:9")
            .inOrder()
        classToTest.service(classToTest.state.value.services[2])
        assertThat(classToTest.state.value.amount).isEqualTo("150000")
        classToTest.method(PayMethod.Cash)
        classToTest.note("discount")
        classToTest.sendAndWait()
        assertThat(writes.last()).contains(""""serviceKey":"doctor:22:service:9"""")
        waitFor { classToTest.state.value.outcome != null }

        val other = loaded()
        other.service(other.state.value.services[1])
        other.method(PayMethod.Card)
        other.note("deep clean")
        other.sendAndWait()
        assertThat(writes.last()).contains(""""serviceKey":"catalog:5"""")
    }

    @Test
    fun `a cheaper service still needs a note because the booked price differs`() {
        val classToTest = loaded()
        classToTest.service(classToTest.state.value.services[2])
        classToTest.method(PayMethod.Cash)
        assertThat(classToTest.state.value.adjusted).isTrue()
        classToTest.confirm()
        assertThat(classToTest.state.value.noteError).isTrue()
        assertThat(writes).isEmpty()
    }

    @Test
    fun `the booked price again needs no note even with another service`() {
        val classToTest = loaded()
        classToTest.service(classToTest.state.value.services[1])
        classToTest.amount("300 000")
        assertThat(classToTest.state.value.adjusted).isFalse()
        classToTest.method(PayMethod.Transfer)
        classToTest.sendAndWait()
        assertThat(writes.single()).isEqualTo(
            """clinics/1/finance/appointments/202/confirm-payment {"amountMinor":30000000,"method":"TRANSFER","currency":"UZS","serviceKey":"catalog:5"}""",
        )
    }

    @Test
    fun `a failed services read leaves the booked service only`() {
        services = HttpStatusCode.InternalServerError to "{}"
        val classToTest = vm()
        waitFor { servicesReads.get() == 1 }
        Thread.sleep(50)
        assertThat(classToTest.state.value.services).containsExactly(ServiceChoice(null, "Cleaning", 30_000_000))
        assertThat(classToTest.state.value.error).isNull()
    }

    @Test
    fun `an amount with any other character is ignored, not stripped into another amount`() {
        val classToTest = vm()
        classToTest.amount("-100")
        classToTest.amount("1e3")
        assertThat(classToTest.state.value.amount).isEqualTo("300000")
        classToTest.amount("250 000,5")
        assertThat(classToTest.state.value.amount).isEqualTo("250 000,5")
        assertThat(classToTest.state.value.amountMinor).isNull() // UZS takes whole units only
    }

    @Test
    fun `choosing a service without a price empties the amount`() {
        val classToTest = vm()
        classToTest.service(ServiceChoice("catalog:8", "Unpriced", null))
        assertThat(classToTest.state.value.amount).isEmpty()
    }

    @Test
    fun `an empty amount and no method show both errors and send nothing`() {
        val classToTest = vm()
        classToTest.amount("")
        classToTest.confirm()
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountError)
        assertThat(classToTest.state.value.methodError).isTrue()
        assertThat(writes).isEmpty()
    }

    @Test
    fun `a fraction, a sum above the backend's cap and 0 each say what is wrong, and 0 asks for no note`() {
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.amount("1500.50")
        classToTest.confirm()
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountWholeSums)
        classToTest.note("Paid ahead for the series") // so nothing but the amount stops a send
        classToTest.amount("10 000 000 000 001") // one sum over 10^15 minor units
        classToTest.confirm()
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountTooLarge)
        classToTest.amount("12345678901234567890") // beyond what a Long holds
        classToTest.confirm()
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountTooLarge)
        assertThat(classToTest.state.value.busy).isFalse()
        classToTest.amount("10 000 000 000 000") // the cap itself
        assertThat(classToTest.state.value.amountError).isNull()
        classToTest.amount("0")
        assertThat(classToTest.state.value.amountError).isEqualTo(Res.string.financesAmountError)
        assertThat(classToTest.state.value.adjusted).isFalse()
        assertThat(classToTest.state.value.noteError).isFalse()
        assertThat(writes).isEmpty()
    }

    @Test
    fun `confirm sends the body with a key and reports the reference`() {
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.reference("SLIP-7")
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(writes.single()).isEqualTo(
            """clinics/1/finance/appointments/202/confirm-payment {"amountMinor":30000000,"method":"CASH","currency":"UZS","reference":"SLIP-7"}""",
        )
        assertThat(keys.single()).isNotEmpty()
        assertThat(classToTest.state.value.outcome)
            .isEqualTo(SheetOutcome.Confirmed(PaymentConfirmed("PAY-131", "2026-12-22T06:00:00Z")))
    }

    @Test
    fun `after a lost answer the fields are locked and retry sends the same body with the same key`() {
        confirmAnswers += null
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        val s = classToTest.sendAndWait()
        assertThat(s.unsure).isTrue()
        assertThat(s.error?.text).isEqualTo(Res.string.paymentOutcomeUnknown)
        assertThat(s.outcome).isNull()
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(writes).hasSize(2)
        assertThat(writes[1]).isEqualTo(writes[0])
        assertThat(keys[1]).isEqualTo(keys[0])
    }

    @Test
    fun `closing after a lost answer drops the key, drops the cached days, asks every list to read again and tells the opener the outcome is unknown`() {
        confirmAnswers += HttpStatusCode.BadGateway to "{}"
        cacheVisitDay()
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.sendAndWait()
        val changed = repo.changed.value
        assertThat(calendar.state.value.days).isNotEmpty()
        assertThat(classToTest.close()).isTrue()
        assertThat(repo.changed.value).isEqualTo(changed + 1)
        assertThat(calendar.state.value.days).isEmpty()

        // The intent ended: nothing more is sent from this sheet (the opener reads the visit first).
        classToTest.confirm()
        Thread.sleep(50)
        assertThat(writes).hasSize(1)
        assertThat(classToTest.state.value.busy).isFalse()
    }

    @Test
    fun `a field change after an unknown outcome is ignored and Retry sends the same body`() {
        confirmAnswers += HttpStatusCode.ServiceUnavailable to "{}"
        val classToTest = loaded()
        classToTest.method(PayMethod.Cash)
        classToTest.pickReceipt(pdf)
        classToTest.sendAndWait()
        classToTest.amount("1")
        classToTest.method(PayMethod.Card)
        classToTest.note("changed")
        classToTest.reference("X")
        classToTest.service(classToTest.state.value.services[1])
        classToTest.removeReceipt()
        assertThat(classToTest.state.value.amount).isEqualTo("300000")
        assertThat(classToTest.state.value.method).isEqualTo(PayMethod.Cash)
        assertThat(classToTest.state.value.receipt?.fileName).isEqualTo("slip.pdf")
        classToTest.sendAndWait()
        assertThat(writes[1]).isEqualTo(writes[0])
        assertThat(keys[1]).isEqualTo(keys[0])
    }

    @Test
    fun `a plain cancel tells the opener nothing is unknown`() {
        cacheVisitDay()
        val changed = repo.changed.value
        assertThat(vm().close()).isFalse()
        assertThat(repo.changed.value).isEqualTo(changed)
        assertThat(calendar.state.value.days).isNotEmpty()
    }

    @Test
    fun `still processing keeps the key and has its own text`() {
        confirmAnswers += conflict("IDEMPOTENCY_IN_PROGRESS")
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        val s = classToTest.sendAndWait()
        assertThat(s.unsure).isTrue()
        assertThat(s.error?.text).isEqualTo(Res.string.paymentStillProcessing)
        classToTest.sendAndWait()
        assertThat(keys[1]).isEqualTo(keys[0])
    }

    @Test
    fun `a 429 keeps the key, and keeps an unknown outcome unknown`() {
        confirmAnswers += null
        confirmAnswers += HttpStatusCode.TooManyRequests to """{"code":"RATE_LIMITED"}"""
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.sendAndWait()
        assertThat(classToTest.sendAndWait().unsure).isTrue()
        classToTest.sendAndWait()
        assertThat(keys.distinct()).hasSize(1)
    }

    @Test
    fun `already paid closes through onAlreadyPaid with the server's reference, drops the cached days and asks every list to read again`() {
        confirmAnswers += HttpStatusCode.Conflict to """{"code":"PAYMENT_ALREADY_CONFIRMED","paymentRef":"PAY-77","paymentChannel":"CLINIC"}"""
        cacheVisitDay()
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.pickReceipt(pdf)
        val changed = repo.changed.value
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(classToTest.state.value.outcome).isEqualTo(SheetOutcome.AlreadyPaid("PAY-77"))
        assertThat(repo.changed.value).isEqualTo(changed + 1)
        assertThat(calendar.state.value.days).isEmpty()
        Thread.sleep(50)
        assertThat(writes.none { it.endsWith("/receipt") }).isTrue() // never onto someone else's payment
    }

    @Test
    fun `already paid uploads no receipt, reports no confirmation and fires no confirmed event`() {
        confirmAnswers += conflict("PAYMENT_ALREADY_CONFIRMED")
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.pickReceipt(pdf)
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.outcome != null }
        Thread.sleep(50)
        assertThat(writes.none { it.endsWith("/receipt") }).isTrue()
        assertThat(classToTest.state.value.outcome).isNotInstanceOf(SheetOutcome.Confirmed::class.java)
        assertThat(tracker.events.none { it is FinancesEvents.PaymentConfirmed }).isTrue()
        assertThat(tracker.events).contains(FinancesEvents.PaymentConfirmFailed("approvals", "cash", "conflict"))
    }

    @Test
    fun `already paid without a reference passes null`() {
        confirmAnswers += HttpStatusCode.Conflict to """{"code":"PAYMENT_ALREADY_CONFIRMED","paymentChannel":"APP"}"""
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(classToTest.state.value.outcome).isEqualTo(SheetOutcome.AlreadyPaid(null))
    }

    @Test
    fun `too early and not confirmable have their own texts and do not lock the sheet`() {
        confirmAnswers += conflict("PAYMENT_TOO_EARLY")
        confirmAnswers += conflict("PAYMENT_NOT_CONFIRMABLE")
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        val changed = repo.changed.value
        val early = classToTest.sendAndWait()
        assertThat(early.error?.text).isEqualTo(Res.string.financesHintTooEarly)
        assertThat(early.unsure).isFalse()
        val not = classToTest.sendAndWait()
        assertThat(not.error?.text).isEqualTo(Res.string.financesNotConfirmable)
        assertThat(not.unsure).isFalse()
        assertThat(repo.changed.value).isEqualTo(changed + 2)
        assertThat(keys[1]).isNotEqualTo(keys[0]) // refused for sure: the key was dropped
        classToTest.method(PayMethod.Card)
        assertThat(classToTest.state.value.method).isEqualTo(PayMethod.Card)
    }

    @Test
    fun `a note the server asks for shows the note error`() {
        confirmAnswers += HttpStatusCode.BadRequest to """{"code":"PAYMENT_NOTE_REQUIRED"}"""
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        val s = classToTest.sendAndWait()
        assertThat(s.noteError).isTrue()
        assertThat(s.unsure).isFalse()
        classToTest.confirm()
        assertThat(writes).hasSize(1) // no note yet: nothing sent
    }

    @Test
    fun `a 403 closes through onForbidden`() {
        confirmAnswers += HttpStatusCode.Forbidden to """{"code":"FORBIDDEN"}"""
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.sendAndWait()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(classToTest.state.value.outcome).isEqualTo(SheetOutcome.Forbidden)
    }

    @Test
    fun `another sure refusal shows the general text with the request id`() {
        confirmAnswers += HttpStatusCode.NotFound to """{"code":"NOT_FOUND","requestId":"r1"}"""
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        val s = classToTest.sendAndWait()
        assertThat(s.error?.text).isEqualTo(Res.string.financesConfirmFailed)
        assertThat(s.error?.requestId).isEqualTo("r1")
        assertThat(s.unsure).isFalse()
    }

    @Test
    fun `a docx or a file over 10 MB is refused`() {
        val classToTest = vm()
        classToTest.pickReceipt(DocumentPickerResult("u", "slip.docx", ByteArray(10)))
        assertThat(classToTest.state.value.receipt).isNull()
        assertThat(classToTest.state.value.receiptError).isEqualTo(Res.string.financesReceiptWrongType)
        classToTest.pickReceipt(DocumentPickerResult("u", "slip.png", ByteArray(10 * 1024 * 1024 + 1)))
        assertThat(classToTest.state.value.receipt).isNull()
        assertThat(classToTest.state.value.receiptError).isEqualTo(Res.string.financesReceiptTooLarge)
        classToTest.pickReceipt(pdf)
        assertThat(classToTest.state.value.receipt?.mime).isEqualTo("application/pdf")
        assertThat(classToTest.state.value.receiptError).isNull()
        classToTest.removeReceipt()
        assertThat(classToTest.state.value.receipt).isNull()
    }

    @Test
    fun `the receipt is uploaded after the confirm and its failure is reported, not hidden`() {
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.pickReceipt(pdf)
        classToTest.confirm()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(writes.last()).isEqualTo("clinics/1/finance/payment-history/PAY-131/receipt")
        assertThat((classToTest.state.value.outcome as SheetOutcome.Confirmed).payment.receiptFailed).isFalse()
        assertThat(tracker.events).contains(FinancesEvents.ReceiptAttached("confirm"))

        receiptStatus = HttpStatusCode.BadRequest
        val failing = vm()
        failing.method(PayMethod.Cash)
        failing.pickReceipt(pdf)
        failing.confirm()
        waitFor { failing.state.value.outcome != null }
        assertThat((failing.state.value.outcome as SheetOutcome.Confirmed).payment)
            .isEqualTo(PaymentConfirmed("PAY-131", "2026-12-22T06:00:00Z", receiptFailed = true))
        assertThat(tracker.events.filterIsInstance<FinancesEvents.ReceiptAttachFailed>()).hasSize(1)
    }

    @Test
    fun `a 403 on the receipt keeps the payment confirmed and asks for the no-access path`() {
        receiptStatus = HttpStatusCode.Forbidden
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.pickReceipt(pdf)
        classToTest.confirm()
        waitFor { classToTest.state.value.outcome != null }
        val outcome = classToTest.state.value.outcome as SheetOutcome.Confirmed
        assertThat(outcome.payment.receiptFailed).isFalse() // no "add it from History" beside the no-access text
        assertThat(outcome.receiptForbidden).isTrue()
        val calls = mutableListOf<String>()
        outcome.deliver(
            { calls += "confirmed ${it.paymentRef}" },
            { calls += "already paid" },
            { calls += "no access" },
        )
        assertThat(calls).containsExactly("confirmed PAY-131", "no access").inOrder()
    }

    @Test
    fun `a confirm and a not-collected mark each drop the cached days around the visit`() {
        cacheVisitDay()
        val classToTest = vm()
        classToTest.method(PayMethod.Cash)
        classToTest.confirm()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(calendar.state.value.days).isEmpty()

        cacheVisitDay()
        val mark = notCollected()
        mark.reason("Patient left")
        mark.send()
        waitFor { mark.state.value.outcome != null }
        assertThat(calendar.state.value.days).isEmpty()
    }

    @Test
    fun `not collected needs a reason and sends it`() {
        val classToTest = notCollected()
        classToTest.send()
        assertThat(classToTest.state.value.reasonError).isTrue()
        assertThat(writes).isEmpty()
        classToTest.reason(" Patient left ")
        classToTest.send()
        waitFor { classToTest.state.value.outcome != null }
        assertThat(
            writes.single(),
        ).isEqualTo("""clinics/1/finance/appointments/202/not-collected {"reason":"Patient left"}""")
        assertThat(classToTest.state.value.outcome).isEqualTo(SheetOutcome.Marked)
        assertThat(tracker.events).contains(FinancesEvents.NotCollectedMarked("appointment"))
    }

    @Test
    fun `not collected shows its own texts for already paid, offline and a 403`() {
        notCollectedAnswer = conflict("PAYMENT_ALREADY_CONFIRMED")
        val changed = repo.changed.value
        val paid = notCollected()
        paid.reason("x")
        paid.send()
        waitFor { paid.state.value.error != null }
        assertThat(paid.state.value.error?.text).isEqualTo(Res.string.financesAlreadyConfirmed)
        assertThat(repo.changed.value).isEqualTo(changed + 1)

        notCollectedAnswer = null
        val offline = notCollected()
        offline.reason("x")
        offline.send()
        waitFor { offline.state.value.error != null }
        assertThat(offline.state.value.error?.text).isEqualTo(Res.string.offlineActionUnavailable)

        notCollectedAnswer = HttpStatusCode.Forbidden to "{}"
        val forbidden = notCollected()
        forbidden.reason("x")
        forbidden.send()
        waitFor { forbidden.state.value.outcome != null }
        assertThat(forbidden.state.value.outcome).isEqualTo(SheetOutcome.Forbidden)
    }

    @Test
    fun `the event carries a bucket, never the amount`() {
        val classToTest = vm()
        classToTest.method(PayMethod.Card)
        classToTest.confirm()
        waitFor { classToTest.state.value.outcome != null }
        val event = tracker.events.filterIsInstance<FinancesEvents.PaymentConfirmed>().single()
        assertThat(event).isEqualTo(
            FinancesEvents.PaymentConfirmed(
                "approvals",
                "card_external",
                amountBucket(30_000_000, "UZS"),
                false,
                false,
                false,
            ),
        )
        assertThat(event.properties.values.map { it.toString() }.none { it.contains("300000") }).isTrue()
    }

    @Test
    fun `no error text says the payment was not confirmed after a lost answer`() {
        listOf(
            null,
            HttpStatusCode.InternalServerError to "{}",
            conflict("IDEMPOTENCY_KEY_REUSED"),
            HttpStatusCode.RequestTimeout to "{}",
        )
            .forEach { answer ->
                confirmAnswers += answer
                val classToTest = vm()
                classToTest.method(PayMethod.Cash)
                val s = classToTest.sendAndWait()
                assertThat(s.unsure).isTrue()
                assertThat(s.error?.text).isNotEqualTo(Res.string.financesConfirmFailed)
                assertThat(s.error?.text).isEqualTo(Res.string.paymentOutcomeUnknown)
            }
    }
}

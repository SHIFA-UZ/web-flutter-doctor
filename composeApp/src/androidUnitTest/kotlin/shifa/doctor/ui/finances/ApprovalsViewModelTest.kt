@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.ui.finances

import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.model.PaymentConfirmed
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.financesConfirmed
import shifa.doctor.stopAll
import shifa.doctor.ui.calendar.unverifiedPayments
import shifa.doctor.utils.Money

@OptIn(ExperimentalCoroutinesApi::class)
class ApprovalsViewModelTest {
    private val scheduler = TestCoroutineScheduler()
    private val queries = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val created = mutableListOf<ApprovalsViewModel>()
    private val tracker = RecordingTracker()

    // What the next read answers: a status and a body.
    private var status = HttpStatusCode.OK
    private var error = """{"status":500,"code":"INTERNAL","requestId":"req-a"}"""
    private var last = true
    private var truncated = false

    // Set: every read waits for it (a read held in flight).
    private var hold: CompletableDeferred<Unit>? = null

    private fun row(
        id: Long,
        day: String,
        bucket: String,
        currency: String? = "UZS",
    ) =
        """{"appointmentId":$id,"startAt":"${day}T05:00:00Z","endAt":"${day}T05:30:00Z","clinicDay":"$day","bucket":"$bucket","canConfirm":true,"patientId":${id + 1000},"patientName":"P$id","doctorId":22,"doctorName":"Bobur","serviceTitle":"Cleaning","priceMinor":45000000${currency?.let { ""","currency":"$it"""" }.orEmpty()}}"""

    private fun page(n: Int) =
        if (n == 0) {
            listOf(
                row(301, "2026-12-18", "OVERDUE"),
                row(302, "2026-12-20", "OVERDUE"),
                row(303, "2026-12-22", "TODAY"),
            )
        } else {
            listOf(row(304, "2026-12-22", "TODAY", currency = null))
        }

    private val engine =
        MockEngine { req ->
            hold?.await()
            queries += req.url.encodedQuery
            if (status != HttpStatusCode.OK) {
                return@MockEngine respond(error, status, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val n = req.url.parameters["page"]!!.toInt()
            val body =
                """{"content":${page(n)},"totalElements":4,"last":${n > 0 || last},"page":$n,"size":50,
                "counts":{"all":4,"today":2,"upcoming":0,"overdue":2},"count":4,
                "totals":[{"currency":"UZS","count":3,"amountMinor":135000000},{"currency":"USD","count":1,"amountMinor":2000}],
                "groups":[{"bucket":"OVERDUE","clinicDay":null,"count":2,"totals":[{"currency":"UZS","count":1,"amountMinor":45000000},{"currency":"USD","count":1,"amountMinor":2000}]},
                          {"bucket":"TODAY","clinicDay":"2026-12-22","count":2,"totals":[{"currency":"UZS","count":2,"amountMinor":90000000}]}],
                "doctors":[{"id":22,"name":"Bobur","count":4}],"services":["Cleaning"],
                "confirmedToday":[],"confirmedTodayCount":0,"confirmedTodayTotals":[],
                "today":"2026-12-22","timeZone":"Asia/Tashkent","truncated":$truncated}"""
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
    private val repo = FinancesRepository { createHttpClient({ null }, engine) }
    private val clinic = MyClinic(1, "Shifa Demo Clinic", "Asia/Tashkent", "UZS", canAccessFinances = true)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

    @After fun tearDown() {
        unverifiedPayments.clear()
        created.stopAll()
        Dispatchers.resetMain()
    }

    private fun settle(check: () -> Boolean) {
        repeat(300) {
            if (check()) return
            Thread.sleep(10)
        }
        error("timed out")
    }

    private fun ApprovalsViewModel.idle() = settle { !state.value.loading && !state.value.loadingMore }

    private fun vm(focus: Long? = null) =
        ApprovalsViewModel(clinic, focus, repo, tracker).also {
            created += it
            it.idle()
        }

    private fun ApprovalsViewModel.rowOf(id: Long) = state.value.rows!!.first { it.appointmentId == id }

    @Test
    fun `the first read shows the rows under the server's groups with its counts and totals`() {
        val classToTest = vm()
        val s = classToTest.state.value
        assertThat(queries.single()).isEqualTo("filter=ALL&page=0&size=50")
        assertThat(s.zone).isEqualTo("Asia/Tashkent")
        assertThat(s.counts.overdue).isEqualTo(2L)
        assertThat(s.count).isEqualTo(4L)
        assertThat(s.totals.map { it.currency }).containsExactly("UZS", "USD").inOrder()
        val grouped = groupRows(s.groups, s.rows!!)
        assertThat(grouped.map { it.first.bucket }).containsExactly("OVERDUE", "TODAY").inOrder()
        assertThat(grouped[1].second.map { it.appointmentId }).containsExactly(303L)
    }

    @Test
    fun `rows of several overdue days sit in one overdue group`() {
        val s = vm().state.value
        val overdue = groupRows(s.groups, s.rows!!).first()
        assertThat(overdue.second.map { it.appointmentId }).containsExactly(301L, 302L).inOrder()
        assertThat(overdue.second.map { it.clinicDay }.distinct()).hasSize(2)
    }

    @Test
    fun `a group with two currencies prints both amounts and adds nothing`() {
        val group = vm().state.value.groups.first()
        assertThat(totalsText(group.totals))
            .isEqualTo(Money.format(45_000_000, "UZS") + " · " + Money.format(2_000, "USD"))
    }

    @Test
    fun `a chip, a doctor, a service and a settled search each read page 0 with that filter`() {
        val classToTest = vm()
        classToTest.filter(ApprovalFilter.Today)
        classToTest.idle()
        assertThat(queries.last()).isEqualTo("filter=TODAY&page=0&size=50")
        classToTest.doctor(22)
        classToTest.idle()
        assertThat(queries.last()).isEqualTo("filter=TODAY&doctorId=22&page=0&size=50")
        classToTest.service("Cleaning")
        classToTest.idle()
        assertThat(queries.last()).isEqualTo("filter=TODAY&doctorId=22&service=Cleaning&page=0&size=50")
        classToTest.query("Dil")
        scheduler.advanceTimeBy(401)
        scheduler.runCurrent()
        settle { queries.size == 5 }
        assertThat(queries.last()).isEqualTo("filter=TODAY&q=Dil&doctorId=22&service=Cleaning&page=0&size=50")
        assertThat(tracker.events.filterIsInstance<FinancesEvents.ApprovalsFiltered>()).containsExactly(
            FinancesEvents.ApprovalsFiltered("today", false, false, false),
            FinancesEvents.ApprovalsFiltered("today", false, true, false),
            FinancesEvents.ApprovalsFiltered("today", false, true, true),
            FinancesEvents.ApprovalsFiltered("today", true, true, true),
        ).inOrder()
    }

    @Test
    fun `typing reads once after the pause, not per key`() {
        val classToTest = vm()
        classToTest.query("D")
        classToTest.query("Di")
        classToTest.query("Dil")
        scheduler.advanceTimeBy(399)
        scheduler.runCurrent()
        assertThat(queries).hasSize(1)
        scheduler.advanceTimeBy(2)
        scheduler.runCurrent()
        settle { queries.size == 2 }
        classToTest.idle()
        assertThat(queries.last()).contains("q=Dil")
        assertThat(tracker.events.filterIsInstance<FinancesEvents.ApprovalsFiltered>()).hasSize(1)
    }

    @Test
    fun `load more appends the next page and stops at the last`() {
        last = false
        val classToTest = vm()
        assertThat(classToTest.state.value.last).isFalse()
        classToTest.more()
        classToTest.idle()
        assertThat(queries.last()).isEqualTo("filter=ALL&page=1&size=50")
        assertThat(classToTest.state.value.rows!!.map { it.appointmentId }).containsExactly(301L, 302L, 303L, 304L)
        assertThat(classToTest.state.value.last).isTrue()
        classToTest.more()
        assertThat(classToTest.state.value.loadingMore).isFalse() // refused at once, nothing launched
        assertThat(queries).hasSize(2)
    }

    @Test
    fun `a failed first read shows the error with its request id and retry reads again`() {
        status = HttpStatusCode.InternalServerError
        val classToTest = vm()
        assertThat(classToTest.state.value.rows).isNull()
        assertThat(classToTest.state.value.error!!.requestId).isEqualTo("req-a")
        status = HttpStatusCode.OK
        classToTest.load()
        classToTest.idle()
        assertThat(classToTest.state.value.rows).hasSize(3)
        assertThat(classToTest.state.value.error).isNull()
    }

    @Test
    fun `a failed reload keeps the rows`() {
        val classToTest = vm()
        status = HttpStatusCode.InternalServerError
        classToTest.load()
        classToTest.idle()
        assertThat(classToTest.state.value.rows).hasSize(3)
        assertThat(classToTest.state.value.error).isNotNull()
    }

    @Test
    fun `a 403 asks the page for the no-access state`() {
        status = HttpStatusCode.Forbidden
        error = """{"status":403,"code":"FORBIDDEN"}"""
        assertThat(vm().state.value.forbidden).isTrue()
    }

    @Test
    fun `a missing route shows not available`() {
        status = HttpStatusCode.NotFound
        error = """{"status":404,"code":"NOT_FOUND"}"""
        val s = vm().state.value
        assertThat(s.unavailable).isTrue()
        assertThat(s.error).isNull()
    }

    @Test
    fun `the focused visit is marked and any filter change clears it`() {
        val classToTest = vm(focus = 303)
        assertThat(classToTest.state.value.focusId).isEqualTo(303L)
        classToTest.filter(ApprovalFilter.Overdue)
        assertThat(classToTest.state.value.focusId).isNull()
        // Not on page 0 (confirmed meanwhile): no focus.
        assertThat(vm(focus = 999).state.value.focusId).isNull()
    }

    @Test
    fun `a later link moves the focus on the same list with the default filters`() {
        val classToTest = vm()
        classToTest.filter(ApprovalFilter.Overdue)
        classToTest.idle()
        classToTest.focus(303)
        classToTest.idle()
        assertThat(queries.last()).isEqualTo("filter=ALL&page=0&size=50")
        assertThat(classToTest.state.value.focusId).isEqualTo(303L)
        classToTest.focus(303) // the same link again: nothing new
        assertThat(queries).hasSize(3)
        classToTest.focus(null) // the page forgot the link it handed over: the focus stays, nothing is read
        assertThat(queries).hasSize(3)
        assertThat(classToTest.state.value.focusId).isEqualTo(303L)
        classToTest.clearFocus()
        classToTest.focus(303) // so the same link works again
        classToTest.idle()
        assertThat(queries).hasSize(4)
        assertThat(classToTest.state.value.focusId).isEqualTo(303L)
    }

    @Test
    fun `load more is off after a failed filter change`() {
        last = false
        val classToTest = vm()
        status = HttpStatusCode.InternalServerError
        classToTest.filter(ApprovalFilter.Today)
        classToTest.idle()
        classToTest.more()
        assertThat(classToTest.state.value.loadingMore).isFalse() // refused at once, nothing launched
        assertThat(queries).hasSize(2)
    }

    @Test
    fun `a failed load more keeps its button as the retry, and the retry reads that page`() {
        last = false
        val classToTest = vm()
        status = HttpStatusCode.InternalServerError
        classToTest.more()
        classToTest.idle()
        assertThat(classToTest.state.value.moreFailed).isTrue()
        assertThat(classToTest.state.value.rows).hasSize(3)
        status = HttpStatusCode.OK
        classToTest.more() // the same page again
        classToTest.idle()
        assertThat(queries.last()).isEqualTo("filter=ALL&page=1&size=50")
        assertThat(classToTest.state.value.rows).hasSize(4)
        assertThat(classToTest.state.value.moreFailed).isFalse()
        assertThat(classToTest.state.value.error).isNull()
    }

    @Test
    fun `a visit confirmed elsewhere reloads the list`() {
        val classToTest = vm()
        repo.touch()
        settle { queries.size == 2 }
        classToTest.idle()
        assertThat(queries.last()).isEqualTo("filter=ALL&page=0&size=50")
    }

    @Test
    fun `confirmed shows the reference and the link to History`() {
        val classToTest = vm()
        classToTest.confirm(classToTest.rowOf(303))
        assertThat(classToTest.state.value.confirming!!.currency).isEqualTo("UZS")
        classToTest.confirmed(PaymentConfirmed("PAY-131"), "P303")
        val s = classToTest.state.value
        assertThat(s.confirming).isNull()
        assertThat(s.success!!.text).isEqualTo(Res.string.financesConfirmed)
        assertThat(s.success!!.error).isFalse()
        assertThat(s.success!!.args).containsExactly("#PAY-131", "P303").inOrder()
        assertThat(s.successRef).isEqualTo("PAY-131")
        assertThat(s.receiptWarning).isFalse()
    }

    @Test
    fun `a confirm from another place removes the banner of an earlier confirm here and its receipt warning, the own confirm keeps it`() {
        val classToTest = vm()
        classToTest.confirm(classToTest.rowOf(303))
        repo.touch() // this page's own confirm counts before its banner comes
        classToTest.confirmed(PaymentConfirmed("PAY-131", receiptFailed = true), "P303")
        classToTest.idle()
        assertThat(classToTest.state.value.successRef).isEqualTo("PAY-131")
        repo.touch() // the appointment panel confirms another visit
        settle { classToTest.state.value.success == null }
        assertThat(classToTest.state.value.successRef).isNull()
        assertThat(classToTest.state.value.receiptWarning).isFalse()
    }

    @Test
    fun `a confirmed or already paid visit stays off until the reload succeeded`() {
        val classToTest = vm()
        classToTest.confirm(classToTest.rowOf(303))
        status = HttpStatusCode.InternalServerError
        classToTest.confirmed(PaymentConfirmed("PAY-131"), "P303")
        classToTest.idle()
        assertThat(classToTest.state.value.actionable(classToTest.rowOf(303))).isFalse()
        status = HttpStatusCode.OK
        classToTest.confirm(classToTest.rowOf(302))
        classToTest.alreadyPaid(null)
        assertThat(classToTest.state.value.unverified).contains(302L)
        classToTest.idle()
        assertThat(classToTest.state.value.unverified).isEmpty()
    }

    @Test
    fun `a confirm whose receipt failed shows the warning too`() {
        val classToTest = vm()
        classToTest.confirmed(PaymentConfirmed("PAY-131", receiptFailed = true), "P303")
        assertThat(classToTest.state.value.success).isNotNull()
        assertThat(classToTest.state.value.receiptWarning).isTrue()
    }

    @Test
    fun `a truncated answer shows the note`() {
        truncated = true
        assertThat(vm().state.value.truncated).isTrue()
    }

    @Test
    fun `already paid closes the sheet and shows the warning with the reference and the History link, and no success banner`() {
        val classToTest = vm()
        classToTest.confirm(classToTest.rowOf(303))
        classToTest.alreadyPaid("PAY-9")
        val s = classToTest.state.value
        assertThat(s.confirming).isNull()
        assertThat(s.alreadyPaid).isTrue()
        assertThat(s.alreadyPaidRef).isEqualTo("PAY-9")
        assertThat(s.success).isNull()
        assertThat(s.successRef).isNull()
    }

    @Test
    fun `already paid without a reference shows the plain warning and no link`() {
        val classToTest = vm()
        classToTest.confirm(classToTest.rowOf(303))
        classToTest.alreadyPaid(null)
        assertThat(classToTest.state.value.alreadyPaid).isTrue()
        assertThat(classToTest.state.value.alreadyPaidRef).isNull()
    }

    @Test
    fun `after an unknown outcome the visit's actions stay off until a reload succeeded, and a failed reload offers Retry`() {
        val classToTest = vm()
        classToTest.confirm(classToTest.rowOf(303))
        status = HttpStatusCode.InternalServerError
        hold = CompletableDeferred()
        classToTest.closeSheets(unknownOutcome = true)
        // Off at once, while the read is held in flight: neither action opens a sheet.
        assertThat(classToTest.state.value.loading).isTrue()
        assertThat(classToTest.state.value.unverified).containsExactly(303L)
        classToTest.confirm(classToTest.rowOf(303))
        classToTest.notCollect(classToTest.rowOf(303))
        assertThat(classToTest.state.value.confirming).isNull()
        assertThat(classToTest.state.value.notCollecting).isNull()
        hold!!.complete(Unit)
        hold = null
        classToTest.idle()
        var s = classToTest.state.value
        assertThat(s.confirming).isNull()
        assertThat(s.unverified).containsExactly(303L)
        assertThat(s.error).isNotNull()
        assertThat(s.actionable(classToTest.rowOf(303))).isFalse()
        classToTest.confirm(classToTest.rowOf(303))
        assertThat(classToTest.state.value.confirming).isNull()
        status = HttpStatusCode.OK
        classToTest.load()
        classToTest.idle()
        s = classToTest.state.value
        assertThat(s.unverified).isEmpty()
        assertThat(s.actionable(classToTest.rowOf(303))).isTrue()
    }

    @Test
    fun `a visit left unverified by the panel or the visit screen stays off here until a read succeeded, and back`() {
        val classToTest = vm()
        unverifiedPayments += 303L // the panel closed its confirm sheet after an unknown outcome
        unverifiedPayments += 999L // a visit this list does not show (another clinic's, say)
        status = HttpStatusCode.InternalServerError
        classToTest.load()
        classToTest.idle()
        assertThat(classToTest.state.value.actionable(classToTest.rowOf(303))).isFalse()
        classToTest.confirm(classToTest.rowOf(303))
        assertThat(classToTest.state.value.confirming).isNull()
        status = HttpStatusCode.OK
        classToTest.load()
        classToTest.idle()
        assertThat(classToTest.state.value.actionable(classToTest.rowOf(303))).isTrue()
        assertThat(unverifiedPayments).containsExactly(999L) // only what the answer shows is lifted
        unverifiedPayments.clear()
        // The other way: an unknown outcome here locks the visit for the panel and the visit screen too.
        classToTest.confirm(classToTest.rowOf(302))
        hold = CompletableDeferred()
        classToTest.closeSheets(unknownOutcome = true)
        assertThat(unverifiedPayments).containsExactly(302L)
        hold!!.complete(Unit)
        hold = null
        classToTest.idle()
    }

    @Test
    fun `load more lifts the shared lock of a visit its page shows`() {
        last = false
        val classToTest = vm()
        unverifiedPayments += 304L
        classToTest.load()
        classToTest.idle()
        assertThat(unverifiedPayments).containsExactly(304L) // not on page 0: still locked
        classToTest.more()
        classToTest.idle()
        assertThat(unverifiedPayments).isEmpty()
    }

    @Test
    fun `a read after a 403 starts without the no-access flag, and only a new 403 sets it again`() {
        status = HttpStatusCode.Forbidden
        error = """{"status":403,"code":"FORBIDDEN"}"""
        val classToTest = vm()
        assertThat(classToTest.state.value.forbidden).isTrue()
        status = HttpStatusCode.OK
        hold = CompletableDeferred()
        classToTest.load()
        assertThat(classToTest.state.value.forbidden).isFalse() // the tab reads again on showing before it watches
        hold!!.complete(Unit)
        hold = null
        classToTest.idle()
        assertThat(classToTest.state.value.forbidden).isFalse()
    }

    @Test
    fun `a row without a currency prints a dash and cannot be confirmed`() {
        last = false
        val classToTest = vm()
        classToTest.more()
        classToTest.idle()
        val row = classToTest.rowOf(304)
        assertThat(moneyText(row.priceMinor, row.currency)).isEqualTo("—")
        assertThat(classToTest.state.value.actionable(row)).isFalse()
        classToTest.confirm(row)
        classToTest.notCollect(row)
        assertThat(classToTest.state.value.confirming).isNull()
        assertThat(classToTest.state.value.notCollecting).isNull()
    }
}

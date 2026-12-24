@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.ui.finances

import com.google.common.truth.Truth.assertThat
import com.russhwolf.settings.MapSettings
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
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.stopAll
import shifa.doctor.utils.Money
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private val scheduler = TestCoroutineScheduler()
    private val created = mutableListOf<HistoryViewModel>()

    // Every History read's query parameters, in order.
    private val reads = CopyOnWriteArrayList<Map<String, String>>()
    private var historyStatus = HttpStatusCode.OK
    private var membersStatus = HttpStatusCode.OK
    private var twoCurrencies = false
    private var memberReads = 0

    // When set, the read without a channel waits for it (a slow answer to an older filter).
    private var gate: CompletableDeferred<Unit>? = null

    private val clinic = MyClinic(1, "Shifa Demo Clinic", "Asia/Tashkent", "UZS", canAccessFinances = true)

    private val rows =
        """{"ref":"PAY-114","number":114,"channel":"CLINIC","status":"PAID","amountMinor":15000000,"refundedMinor":0,"collectedMinor":15000000,"currency":"UZS","paidAt":"2026-12-20T09:14:03Z","clinicMethod":"CASH","patientId":7,"patientName":"Dilnoza","appointmentId":5012,"appointmentStartAt":"2026-12-20T09:00:00Z","serviceTitle":"Consultation","doctorId":3,"doctorName":"Bobur"},""" +
            """{"ref":"PAY-110","number":110,"channel":"APP","status":"PAID","amountMinor":30000000,"collectedMinor":30000000,"currency":"UZS","paidAt":"2026-12-19T09:14:03Z","providerName":"Click","patientId":null,"patientName":null,"appointmentId":null,"serviceTitle":null,"doctorId":null},""" +
            """{"ref":"PAY-109","number":109,"channel":"CLINIC","status":"PAID","amountMinor":5000000,"collectedMinor":5000000,"currency":null,"paidAt":"2026-12-18T09:14:03Z"}"""
    private val appRow =
        """{"ref":"PAY-113","number":113,"channel":"APP","status":"PAID","amountMinor":2000,"collectedMinor":2000,"currency":"USD","paidAt":"2026-12-20T10:00:00Z","providerName":"Stripe"}"""

    private fun answer(channel: String?): String {
        val totals =
            if (twoCurrencies) {
                """[{"currency":"UZS","paymentCount":37,"grossMinor":910000000,"refundedMinor":5000000,"collectedMinor":905000000},{"currency":"USD","paymentCount":2,"grossMinor":2000,"refundedMinor":0,"collectedMinor":2000}]"""
            } else {
                """[{"currency":"UZS","paymentCount":37,"grossMinor":910000000,"refundedMinor":5000000,"collectedMinor":905000000}]"""
            }
        val content = if (channel == "APP") "[$appRow]" else "[$rows]"
        return """{"content":$content,"number":0,"size":8,"totalElements":${if (twoCurrencies) 39 else 37},"totalPages":6,"totals":$totals,"timeZone":"Asia/Tashkent","from":null,"to":null}"""
    }

    private val client =
        createHttpClient(
            { null },
            MockEngine { req ->
                val path = req.url.encodedPath.removePrefix("/api/")
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                when (path) {
                    "clinics/1/members" -> {
                        memberReads++
                        if (membersStatus != HttpStatusCode.OK) {
                            respond("""{"status":500,"code":"INTERNAL"}""", membersStatus, json)
                        } else {
                            respond(
                                """[{"doctorProfileId":4,"displayName":"Nodira"},{"userId":9,"displayName":"Desk"},{"doctorProfileId":3,"displayName":"Bobur"}]""",
                                HttpStatusCode.OK,
                                json,
                            )
                        }
                    }
                    "clinics/1/finance/payment-history" -> {
                        val params = req.url.parameters.names().associateWith { req.url.parameters[it].orEmpty() }
                        reads += params
                        if (params["channel"] == null) gate?.await()
                        if (historyStatus != HttpStatusCode.OK) {
                            respond(
                                """{"status":${historyStatus.value},"code":"X","requestId":"req-h"}""",
                                historyStatus,
                                json,
                            )
                        } else {
                            respond(answer(params["channel"]), HttpStatusCode.OK, json)
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, json)
                }
            },
        )
    private val repo = FinancesRepository { client }
    private val tracker = RecordingTracker()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

    @After fun tearDown() {
        gate?.complete(Unit)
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

    /** Opened on a phone (8 rows), first read answered. */
    private fun opened(focusRef: String? = null): HistoryViewModel =
        HistoryViewModel(clinic, focusRef, repo, ClinicsRepository({ client }, MapSettings(), { "u1" }), tracker).also {
            created += it
            it.pageSize(false)
            settled(it)
        }

    private fun settled(vm: HistoryViewModel) = settle { !vm.state.value.loading }

    private fun HistoryViewModel.after(action: HistoryViewModel.() -> Unit): Map<String, String> {
        val before = reads.size
        action()
        settle { reads.size > before && !state.value.loading }
        return reads.last()
    }

    @Test
    fun `the first read asks for the newest payments and shows the server's total, page count and collected sum`() {
        val classToTest = opened()
        assertThat(reads.single())
            .isEqualTo(mapOf("page" to "0", "size" to "8", "period" to "all", "sort" to "paidAt", "dir" to "desc"))
        val s = classToTest.state.value
        assertThat(s.rows!!.map { it.ref }).containsExactly("PAY-114", "PAY-110", "PAY-109").inOrder()
        assertThat(s.total).isEqualTo(37L)
        assertThat(s.pages).isEqualTo(6) // the server's totalPages, not 37 / 8
        assertThat(s.zone).isEqualTo("Asia/Tashkent")
        assertThat(collectedText(s.totals)).isEqualTo(Money.format(905_000_000, "UZS"))
    }

    @Test
    fun `two currencies print both collected sums in the footer and add nothing`() {
        twoCurrencies = true
        val s = opened().state.value
        assertThat(s.totals.map { it.currency }).containsExactly("UZS", "USD").inOrder()
        assertThat(collectedText(s.totals))
            .isEqualTo("${Money.format(905_000_000, "UZS")} · ${Money.format(2000, "USD")}")
        assertThat(s.total).isEqualTo(39L)
    }

    @Test
    fun `a row without an appointment shows dashes and still opens`() {
        val classToTest = opened()
        val row = classToTest.state.value.rows!![1]
        assertThat(listOf(row.patientName, row.serviceTitle, row.doctorName).map(::historyCellText))
            .containsExactly("—", "—", "—")
        assertThat(historyCellText(historyTimeText(row.appointmentStartAt, "Asia/Tashkent"))).isEqualTo("—")
        classToTest.open(row.ref)
        assertThat(classToTest.state.value.openRef).isEqualTo("PAY-110")
        assertThat(tracker.events).contains(FinancesEvents.PaymentOpened("history"))
        classToTest.close()
        assertThat(classToTest.state.value.openRef).isNull()
    }

    @Test
    fun `each filter reads page 0 and sends its code`() {
        val classToTest = opened()
        classToTest.after { page(2) }
        assertThat(classToTest.after { channel("APP") }).containsAtLeast("page", "0", "channel", "APP")
        classToTest.after { page(1) }
        assertThat(classToTest.after { status("PARTIALLY_REFUNDED") })
            .containsAtLeast("page", "0", "status", "PARTIALLY_REFUNDED")
        assertThat(classToTest.after { doctor(3) }).containsAtLeast("page", "0", "doctorId", "3")
        assertThat(classToTest.after { period("mtd") }).containsAtLeast("page", "0", "period", "mtd")
        assertThat(classToTest.state.value.filtered).isTrue()
        assertThat(tracker.events.last())
            .isEqualTo(FinancesEvents.HistoryFiltered("app", "partially_refunded", "mtd", false, true))
        val cleared = classToTest.after { clearFilters() }
        assertThat(cleared.keys).containsNoneOf("channel", "status", "doctorId", "q")
        assertThat(cleared["period"]).isEqualTo("all")
        assertThat(classToTest.state.value.filtered).isFalse()
    }

    @Test
    fun `a typed search is read once typing stops`() {
        val classToTest = opened()
        classToTest.query("Dil")
        classToTest.query("Dilnoza")
        assertThat(reads).hasSize(1) // not yet
        classToTest.page(2) // the old search's pages: off while the search waits
        assertThat(reads).hasSize(1)
        val before = reads.size
        scheduler.advanceTimeBy(401)
        scheduler.runCurrent()
        settle { reads.size > before && !classToTest.state.value.loading }
        assertThat(reads).hasSize(2)
        assertThat(reads.last()).containsAtLeast("q", "Dilnoza", "page", "0")
    }

    @Test
    fun `a column toggles its direction and a new column starts as the rules say`() {
        val classToTest = opened()
        classToTest.after { sort("patient") }
        assertThat(classToTest.state.value.sort.let { it.key to it.descending }).isEqualTo("patient" to false)
        classToTest.after { sort("patient") }
        assertThat(classToTest.state.value.sort.descending).isTrue()
        classToTest.after { sort("amount") }
        assertThat(classToTest.state.value.sort.let { it.key to it.descending }).isEqualTo("amount" to true)
        classToTest.after { sort("ref") }
        assertThat(classToTest.state.value.sort.descending).isTrue()
        classToTest.after { sort("paidAt") }
        assertThat(classToTest.state.value.sort.descending).isFalse()
        assertThat(tracker.events).contains(FinancesEvents.HistorySorted("paid_at", false))
    }

    @Test
    fun `sorting sends sort and dir as two parameters`() {
        val classToTest = opened()
        assertThat(classToTest.after { sort("amount") }).containsAtLeast("sort", "amount", "dir", "desc", "page", "0")
        assertThat(classToTest.after { sort("amount") }).containsAtLeast("sort", "amount", "dir", "asc")
    }

    @Test
    fun `the page size follows the layout and a change reads page 0`() {
        val classToTest = opened()
        classToTest.after { page(1) }
        assertThat(classToTest.after { pageSize(true) }).containsAtLeast("size", "12", "page", "0")
        val before = reads.size
        classToTest.pageSize(true) // the same layout again: nothing read
        assertThat(reads).hasSize(before)
        classToTest.after { sort("amount") }
        // A phone has no column headers: back to the newest first.
        assertThat(classToTest.after { pageSize(false) })
            .containsAtLeast("size", "8", "page", "0", "sort", "paidAt", "dir", "desc")
    }

    @Test
    fun `a page past the end is never asked for`() {
        val classToTest = opened()
        assertThat(classToTest.after { page(10) }).containsAtLeast("page", "5")
        val before = reads.size
        classToTest.page(-3)
        settled(classToTest)
        classToTest.page(-3) // already on page 0
        assertThat(reads.drop(before).map { it["page"] }).containsNoneOf("-3", "6", "10")
    }

    @Test
    fun `a focused reference searches for it, opens the detail and Show all clears both`() {
        val classToTest = opened("PAY-112")
        assertThat(reads.single()).containsAtLeast("q", "PAY-112")
        val s = classToTest.state.value
        assertThat(s.focusRef).isEqualTo("PAY-112")
        assertThat(s.openRef).isEqualTo("PAY-112")
        assertThat(tracker.events).contains(FinancesEvents.PaymentOpened("link"))
        classToTest.close()
        val all = classToTest.after { showAll() }
        assertThat(all.keys).doesNotContain("q")
        assertThat(classToTest.state.value.focusRef).isNull()
        assertThat(classToTest.state.value.query).isEmpty()
        val before = reads.size
        classToTest.focus("PAY-112") // the same link (the tab shown again): nothing
        assertThat(reads).hasSize(before)
        classToTest.focus(null) // the page forgot the link it handed over: nothing
        assertThat(reads).hasSize(before)
        val again = classToTest.after { focus("PAY-112") } // so the same link works again
        assertThat(again).containsAtLeast("q", "PAY-112")
        assertThat(classToTest.state.value.openRef).isEqualTo("PAY-112")
        classToTest.after { channel("APP") }
        val next = classToTest.after { focus("PAY-120") } // a new link: its search alone, opened
        assertThat(next).containsAtLeast("q", "PAY-120", "page", "0")
        assertThat(next.keys).doesNotContain("channel")
        assertThat(classToTest.state.value.openRef).isEqualTo("PAY-120")
    }

    @Test
    fun `a search is cut at the route's 100 characters`() {
        val classToTest = opened()
        classToTest.query("x".repeat(150))
        assertThat(classToTest.state.value.query).hasLength(100)
    }

    @Test
    fun `a refund made in the detail reloads the page`() {
        val classToTest = opened()
        classToTest.after { page(2) }
        val again = classToTest.after { repo.touch() }
        assertThat(again).containsAtLeast("page", "2")
    }

    @Test
    fun `403 asks for no access, a missing route says not available, a failed reload keeps the rows`() {
        val classToTest = opened()
        historyStatus = HttpStatusCode.InternalServerError
        classToTest.after { page(3) }
        assertThat(classToTest.state.value.rows).hasSize(3)
        assertThat(classToTest.state.value.shownPage).isEqualTo(0) // the rows shown are still page 1's
        assertThat(classToTest.state.value.error?.requestId).isEqualTo("req-h")
        historyStatus = HttpStatusCode.NotFound
        classToTest.after { load() }
        assertThat(classToTest.state.value.unavailable).isTrue()
        historyStatus = HttpStatusCode.Forbidden
        classToTest.after { load() }
        assertThat(classToTest.state.value.forbidden).isTrue()
        assertThat(classToTest.state.value.rows).isNull() // nothing to show when the tab is shown again
    }

    @Test
    fun `the doctor options come from the clinic roster and a failed roster read leaves only All doctors`() {
        val classToTest = opened()
        settle { classToTest.state.value.doctors.isNotEmpty() }
        assertThat(classToTest.state.value.doctors)
            .containsExactly(FinanceOption(3, "Bobur"), FinanceOption(4, "Nodira"))
            .inOrder()
        membersStatus = HttpStatusCode.InternalServerError
        val failed = opened()
        settle { memberReads == 2 }
        Thread.sleep(50)
        assertThat(failed.state.value.doctors).isEmpty()
        assertThat(failed.state.value.error).isNull()
    }

    @Test
    fun `a row without a currency prints a dash`() {
        val row = opened().state.value.rows!!.last()
        assertThat(row.currency).isNull()
        assertThat(moneyText(row.amountMinor, row.currency)).isEqualTo("—")
    }

    @Test
    fun `a late answer to an older filter does not overwrite a newer one`() {
        val classToTest = opened()
        gate = CompletableDeferred()
        classToTest.load() // waits at the gate
        settle { reads.size == 2 }
        classToTest.after { channel("APP") }
        gate!!.complete(Unit)
        Thread.sleep(100)
        assertThat(classToTest.state.value.rows!!.map { it.ref }).containsExactly("PAY-113")
        assertThat(classToTest.state.value.loading).isFalse()
    }
}

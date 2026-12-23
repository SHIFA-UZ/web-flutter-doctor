@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.ui.finances

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.runComposeUiTest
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.InsightHeatCell
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.registerComposeHost
import shifa.doctor.stopAll
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.utils.Money
import java.util.concurrent.CopyOnWriteArrayList

// Robolectric only for the three checks that read the drawn page (the refund note, the "Other" lines, empty cards).
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InsightsViewModelTest {
    private val scheduler = TestCoroutineScheduler()
    private val created = mutableListOf<InsightsViewModel>()

    // Every Insights read's query parameters, in order.
    private val reads = CopyOnWriteArrayList<Map<String, String>>()
    private var status = HttpStatusCode.OK
    private var twoCurrencies = false
    private var noCurrency = false
    private var empty = false
    private var nullFigures = false
    private var serviceOther = 3L
    private var doctorOther = 30_000_000L

    // When set, the next read waits for it (a slow older answer); the reads after it do not.
    private var gate: CompletableDeferred<Unit>? = null

    private val clinic = MyClinic(1, "Shifa Demo Clinic", "Asia/Tashkent", "UZS", canAccessFinances = true)

    private fun answer(
        p: Map<String, String>,
        no: Int,
    ): String {
        val c = p["currency"] ?: "UZS"
        val currency = if (noCurrency) "null" else "\"$c\""
        val others = if (twoCurrencies) (if (c == "USD") """["UZS"]""" else """["USD"]""") else "[]"
        val n = if (empty) 0 else no // the read's number: tells two answers apart
        val k = if (c == "USD") 1L else 100_000L // USD amounts are small
        val delta = if (nullFigures) "null" else "11"
        val share = if (nullFigures) "null" else "63"
        val totals =
            if (twoCurrencies) {
                // USD first: the tile must pick its own currency's entry, not the first one.
                """[{"currency":"USD","count":2,"amountMinor":2000},{"currency":"UZS","count":3,"amountMinor":120000000}]"""
            } else {
                """[{"currency":"UZS","count":3,"amountMinor":120000000}]"""
            }
        val trend =
            (0..3).joinToString(",") {
                """{"from":"2026-12-0${it + 1}","to":"2026-12-0${it + 2}","paymentCount":$n,"appCollectedMinor":${n * k},"clinicCollectedMinor":0,"collectedMinor":${n * k}}"""
            }
        val services = if (empty) "[]" else """[{"serviceTitle":"Consultation","paymentCount":$n,"appCollectedMinor":${n * k},"clinicCollectedMinor":0,"collectedMinor":${n * k}},{"serviceTitle":null,"paymentCount":1,"appCollectedMinor":0,"clinicCollectedMinor":$k,"collectedMinor":$k}]"""
        val doctors = if (empty) "[]" else """[{"doctorId":3,"doctorName":"Bobur","paymentCount":$n,"collectedMinor":${n * k},"sharePercent":null}]"""
        val heat = if (empty) "[]" else """[{"weekday":1,"hour":9,"paidVisits":7},{"weekday":7,"hour":18,"paidVisits":1}]"""
        val busiest = if (empty) """"busiestWeekday":null,"busiestHour":null""" else """"busiestWeekday":1,"busiestHour":9"""
        return """{"period":{"code":"${p["period"]}","timeZone":"Asia/Tashkent","bucket":"WEEK"},"currency":$currency,"otherCurrencies":$others,""" +
            """"collected":{"paymentCount":$n,"grossMinor":${n * k},"refundedMinor":0,"refundCount":0,"collectedMinor":${n * k},"previousCollectedMinor":0,"deltaPercent":${if (empty) "null" else delta}},""" +
            """"app":{"paymentCount":$n,"collectedMinor":${n * k},"sharePercent":${if (empty) "null" else share}},"clinic":{"paymentCount":0,"collectedMinor":0,"sharePercent":${if (nullFigures || empty) "null" else "37"}},""" +
            """"toApprove":{"count":5,"totals":$totals},"trend":[$trend],""" +
            """"byService":{"items":$services,"otherPaymentCount":${if (empty) 0 else serviceOther},"otherCollectedMinor":${if (empty) 0 else serviceOther * k}},""" +
            """"byDoctor":{"items":$doctors,"otherPaymentCount":${if (doctorOther > 0) 2 else 0},"otherCollectedMinor":${if (empty) 0 else doctorOther}},""" +
            """"heatmap":$heat,$busiest}"""
    }

    private val client =
        createHttpClient(
            { null },
            MockEngine { req ->
                val path = req.url.encodedPath.removePrefix("/api/")
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                when (path) {
                    "clinics/1/members" ->
                        respond(
                            """[{"doctorProfileId":4,"displayName":"Nodira"},{"userId":9,"displayName":"Desk"},{"doctorProfileId":3,"displayName":"Bobur"}]""",
                            HttpStatusCode.OK,
                            json,
                        )
                    "clinics/1/finance/insights" -> {
                        val params = req.url.parameters.names().associateWith { req.url.parameters[it].orEmpty() }
                        reads += params
                        val no = reads.size
                        gate?.let {
                            gate = null
                            it.await()
                        }
                        if (status != HttpStatusCode.OK) {
                            respond("""{"status":${status.value},"code":"X","requestId":"req-i"}""", status, json)
                        } else {
                            respond(answer(params, no), HttpStatusCode.OK, json)
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, json)
                }
            },
        )
    private val repo = FinancesRepository { client }
    private val tracker = RecordingTracker()

    @Before fun setUp() {
        registerComposeHost()
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
    }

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

    /** Opened, first read answered. */
    private fun opened(): InsightsViewModel =
        InsightsViewModel(clinic, repo, ClinicsRepository({ client }, MapSettings(), { "u1" }), tracker).also {
            created += it
            settled(it)
        }

    private fun settled(vm: InsightsViewModel) = settle { reads.isNotEmpty() && !vm.state.value.loading }

    private fun InsightsViewModel.after(action: InsightsViewModel.() -> Unit): Map<String, String> {
        val before = reads.size
        action()
        settle { reads.size > before && !state.value.loading }
        return reads.last()
    }

    private fun tiles(vm: InsightsViewModel) = vm.state.value.data!!.tiles()

    /** The page as drawn for the state [vm] reached (its work stopped first). */
    private fun drawn(
        vm: InsightsViewModel,
        check: androidx.compose.ui.test.ComposeUiTest.() -> Unit,
    ) {
        created.stopAll()
        val state = vm.state.value
        runComposeUiTest {
            setContent { PreviewTheme { InsightsScreenContent(state, InsightsActions()) } }
            check()
        }
    }

    @Test
    fun `the first read asks for 3m, no doctor, no channel and no currency`() {
        opened()
        assertThat(reads.single()).isEqualTo(mapOf("period" to "3m"))
    }

    @Test
    fun `the doctor options come from the clinic roster`() {
        val classToTest = opened()
        settle { classToTest.state.value.doctorOptions.isNotEmpty() }
        assertThat(classToTest.state.value.doctorOptions)
            .containsExactly(FinanceOption(3, "Bobur"), FinanceOption(4, "Nodira"))
            .inOrder()
    }

    @Test
    fun `no other currencies shows no currency control`() {
        val data = opened().state.value.data!!
        assertThat(data.otherCurrencies).isEmpty()
        assertThat(data.currencyOptions()).isEmpty()
        assertThat(reads.single().keys).doesNotContain("currency")
    }

    @Test
    fun `choosing another currency reads again with the currency parameter and prints that answer's figures`() {
        twoCurrencies = true
        val classToTest = opened()
        assertThat(classToTest.state.value.data!!.currencyOptions()).containsExactly("UZS", "USD").inOrder()
        assertThat(classToTest.after { currency("USD") }).containsAtLeast("currency", "USD", "period", "3m")
        val data = classToTest.state.value.data!!
        assertThat(data.currency).isEqualTo("USD")
        assertThat(data.currencyOptions()).containsExactly("USD", "UZS").inOrder()
        val shown = tiles(classToTest)
        assertThat(shown[0].full).isEqualTo(Money.format(2, "USD")) // the second read: 2 × 1 cent
        assertThat(shown[3].full).isEqualTo(Money.format(2_000, "USD")) // To approve: the USD entry
        assertThat(shown[3].count).isEqualTo(2L)
        assertThat(shown[3].elsewhere).isEqualTo(Money.format(120_000_000, "UZS"))
        assertThat(tracker.events.last()).isEqualTo(FinancesEvents.InsightsFiltered("3m", "all", false))
        // A later filter keeps the chosen currency.
        assertThat(classToTest.after { period("mtd") }).containsAtLeast("currency", "USD", "period", "mtd")
    }

    @Test
    fun `to approve prints the entry of the answer's currency with its own count`() {
        twoCurrencies = true
        val classToTest = opened()
        classToTest.after { doctor(3) }
        val approve = tiles(classToTest)[3]
        assertThat(approve.value).isEqualTo(compactText(120_000_000, "UZS"))
        assertThat(approve.full).isEqualTo(Money.format(120_000_000, "UZS"))
        assertThat(approve.count).isEqualTo(3L) // the entry's count, not toApprove.count (5, all doctors)
    }

    @Test
    fun `to approve entries in other currencies are a second line and are never added`() {
        twoCurrencies = true
        val approve = tiles(opened())[3]
        assertThat(approve.elsewhere).isEqualTo(Money.format(2_000, "USD"))
        assertThat(approve.full).isEqualTo(Money.format(120_000_000, "UZS"))
        twoCurrencies = false
        assertThat(tiles(opened())[3].elsewhere).isEmpty()
    }

    @Test
    fun `a null delta shows no change and a null share prints no percent, only the count`() {
        val shown = tiles(opened())
        assertThat(shown[0].delta).isEqualTo("11%")
        assertThat(shown[0].deltaUp).isTrue()
        assertThat(shown[1].percent).isEqualTo(63)
        nullFigures = true
        val vm = opened()
        val none = tiles(vm)
        assertThat(none[0].delta).isNull()
        assertThat(none[1].percent).isNull()
        assertThat(none[2].percent).isNull()
        drawn(vm) {
            onNodeWithContentDescription("In app, ", substring = true).assertExists()
            assertThat(onAllNodes(hasContentDescription("% of collected", substring = true)).fetchSemanticsNodes())
                .isEmpty()
        }
    }

    @Test
    fun `every tile amount carries its currency code`() {
        val shown = tiles(opened())
        assertThat(shown).hasSize(4)
        shown.forEach {
            assertThat(it.value).endsWith("\u00A0UZS")
            assertThat(it.full).endsWith("\u00A0UZS")
        }
    }

    @Test
    fun `the collected tile always carries the refund note`() {
        nullFigures = true // no change figure: the note is there all the same
        drawn(opened()) {
            onNodeWithContentDescription("Collected, ", substring = true)
                .assertExists()
            onNodeWithContentDescription("earlier periods can change", substring = true).assertExists()
        }
    }

    @Test
    fun `an answer without a currency prints dashes and adds nothing`() {
        noCurrency = true
        twoCurrencies = true
        val data = opened().state.value.data!!
        val shown = data.tiles()
        shown.forEach {
            assertThat(it.value).isEqualTo("—")
            assertThat(it.full).isEqualTo("—")
        }
        // Each other entry printed on its own, in its own currency.
        assertThat(shown[3].elsewhere).isEqualTo("${Money.format(2_000, "USD")} · ${Money.format(120_000_000, "UZS")}")
        assertThat(shown[3].count).isEqualTo(0L)
    }

    @Test
    fun `the other row of by service and the other slice of by doctor show only above 0`() {
        drawn(opened()) { assertThat(onAllNodesWithText("Other").fetchSemanticsNodes()).hasSize(2) }
        serviceOther = 0 // only the doctor's rest: its legend line (and slice) alone
        drawn(opened()) { assertThat(onAllNodesWithText("Other").fetchSemanticsNodes()).hasSize(1) }
        doctorOther = 0
        drawn(opened()) { assertThat(onAllNodesWithText("Other").fetchSemanticsNodes()).isEmpty() }
        serviceOther = 3 // only the services' rest
        val services = opened()
        assertThat(services.state.value.data!!.byDoctor.otherCollectedMinor).isEqualTo(0L)
        drawn(services) { assertThat(onAllNodesWithText("Other").fetchSemanticsNodes()).hasSize(1) }
    }

    @Test
    fun `each filter reads again with its code and clears the selected bar`() {
        val classToTest = opened()
        classToTest.selectBucket(1)
        assertThat(classToTest.state.value.bucket).isEqualTo(1)
        assertThat(classToTest.after { period("6m") }).containsAtLeast("period", "6m")
        assertThat(classToTest.state.value.bucket).isNull()
        classToTest.selectBucket(2)
        assertThat(classToTest.after { channel("CLINIC") }).containsAtLeast("channel", "CLINIC")
        assertThat(classToTest.state.value.bucket).isNull()
        assertThat(classToTest.after { doctor(4) }).containsAtLeast("doctorId", "4")
        assertThat(tracker.events.last()).isEqualTo(FinancesEvents.InsightsFiltered("6m", "clinic", true))
        val all = classToTest.after { channel(null) }
        assertThat(all.keys).doesNotContain("channel")
        assertThat(tracker.events.last()).isEqualTo(FinancesEvents.InsightsFiltered("6m", "all", true))
    }

    @Test
    fun `a slow older answer never replaces a newer one`() {
        val classToTest = opened()
        gate = CompletableDeferred()
        val held = gate!!
        classToTest.load() // the second read waits at the gate
        settle { reads.size == 2 }
        classToTest.channel("APP") // locked while a read runs: nothing read
        assertThat(reads).hasSize(2)
        classToTest.after { load() } // the third read answers first
        held.complete(Unit) // the older read was cancelled; if its answer still came, the read number drops it
        Thread.sleep(100)
        assertThat(classToTest.state.value.data!!.collected.paymentCount).isEqualTo(3L)
        assertThat(classToTest.state.value.loading).isFalse()
    }

    @Test
    fun `no payments shows the empty charts, not an error`() {
        empty = true
        val classToTest = opened()
        val s = classToTest.state.value
        assertThat(s.error).isNull()
        assertThat(s.data!!.tiles().map { it.full }).containsExactly(
            Money.format(0, "UZS"),
            Money.format(0, "UZS"),
            Money.format(0, "UZS"),
            Money.format(120_000_000, "UZS"), // To approve does not follow the period
        ).inOrder()
        drawn(classToTest) {
            assertThat(onAllNodesWithText("No payments in this period").fetchSemanticsNodes()).hasSize(5)
        }
    }

    @Test
    fun `403 asks for no access and a missing route says not available`() {
        val classToTest = opened()
        status = HttpStatusCode.InternalServerError
        classToTest.after { load() }
        assertThat(classToTest.state.value.data).isNotNull() // a failed reload keeps the figures
        assertThat(classToTest.state.value.error?.requestId).isEqualTo("req-i")
        status = HttpStatusCode.NotFound
        classToTest.after { load() }
        assertThat(classToTest.state.value.unavailable).isTrue()
        status = HttpStatusCode.OK
        classToTest.after { load() }
        status = HttpStatusCode.Forbidden
        classToTest.after { load() }
        assertThat(classToTest.state.value.forbidden).isTrue()
        assertThat(classToTest.state.value.data).isNull() // no figure stays after a 403
    }

    @Test
    fun `a failed filter change never leaves the old figures under the new filters`() {
        val classToTest = opened()
        status = HttpStatusCode.InternalServerError
        classToTest.after { load() } // the same filters: the figures stay with the banner
        assertThat(classToTest.state.value.data).isNotNull()
        classToTest.after { doctor(3) }
        assertThat(classToTest.state.value.data).isNull() // the load error with Retry, not the clinic's figures
        assertThat(classToTest.state.value.error?.requestId).isEqualTo("req-i")
        status = HttpStatusCode.OK
        assertThat(classToTest.after { load() }).containsAtLeast("doctorId", "3")
        assertThat(classToTest.state.value.data).isNotNull()
    }

    @Test
    fun `the currency parameter goes when the answer lists no other currencies`() {
        twoCurrencies = true
        val classToTest = opened()
        classToTest.after { currency("USD") }
        assertThat(classToTest.state.value.currency).isEqualTo("USD")
        twoCurrencies = false // under the next filters only one currency has payments: no control
        assertThat(classToTest.after { channel("APP") }).containsAtLeast("currency", "USD")
        assertThat(classToTest.state.value.currency).isNull()
        assertThat(classToTest.after { load() }.keys).doesNotContain("currency")
        // A failed switch drops the figures and the dropdown with them: the parameter goes too.
        twoCurrencies = true
        classToTest.after { load() }
        status = HttpStatusCode.InternalServerError
        assertThat(classToTest.after { currency("USD") }).containsAtLeast("currency", "USD")
        assertThat(classToTest.state.value.data).isNull()
        assertThat(classToTest.state.value.currency).isNull()
    }

    @Test
    fun `a confirmed payment elsewhere reads the insights again`() {
        val classToTest = opened()
        classToTest.after { period("30d") }
        assertThat(classToTest.after { repo.touch() }).containsAtLeast("period", "30d")
        assertThat(reads).hasSize(3)
    }

    @Test
    fun `the heat map has Monday to Saturday, Sunday only with a cell, and every hour from the first to the last`() {
        val (days, hours, counts) = heatGrid(listOf(InsightHeatCell(2, 14, 3), InsightHeatCell(1, 9, 7)))
        assertThat(days).containsExactly(1, 2, 3, 4, 5, 6).inOrder()
        assertThat(hours).containsExactly(9, 10, 11, 12, 13, 14).inOrder()
        assertThat(counts[0]).containsExactly(7, 0, 0, 0, 0, 0).inOrder()
        assertThat(counts[1]).containsExactly(0, 0, 0, 0, 0, 3).inOrder()
        assertThat(heatGrid(emptyList()).second).isEmpty()
        assertThat(heatGrid(listOf(InsightHeatCell(7, 18, 1))).first).contains(7)
    }
}

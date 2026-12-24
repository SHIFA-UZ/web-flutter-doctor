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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.Instant
import org.junit.After
import org.junit.Before
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.profile.ProfileRepository
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.stopAll

@OptIn(ExperimentalCoroutinesApi::class)
class FinancesViewModelTest {
    private val created = mutableListOf<androidx.lifecycle.ViewModel>()
    private val paths = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var clinics = """[{"clinicId":1,"name":"Shifa Demo Clinic","canAccessFinances":true}]"""
    private var count = 3
    private var countForbidden = false
    private var countFails = false

    // The day (and doctor) the calendar answers with visit 77; any other day is empty.
    private var visitDay = "2026-12-22"

    // Set: the count waits for it (a count read held in flight).
    private var countHold: CompletableDeferred<Unit>? = null
    private val client =
        createHttpClient(
            { null },
            MockEngine { req ->
                val path = req.url.encodedPath.removePrefix("/api/")
                paths += path + (req.url.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty())
                val body =
                    when {
                        path == "me/clinics" -> clinics
                        path.endsWith("approvals/count") && countForbidden ->
                            return@MockEngine respond(
                                """{"status":403,"code":"FORBIDDEN"}""",
                                HttpStatusCode.Forbidden,
                                headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        path.endsWith("approvals/count") && countFails ->
                            return@MockEngine respond("{}", HttpStatusCode.InternalServerError)
                        path.endsWith("approvals/count") -> {
                            countHold?.await()
                            """{"count":$count}"""
                        }
                        path == "calendar" && req.url.parameters["day"] == visitDay ->
                            """[{"type":"APPOINTMENT","appointmentId":77,"startAt":"2026-12-22T18:30:00Z","endAt":"2026-12-22T19:00:00Z","patientName":"Dilnoza"}]"""
                        path == "calendar" -> "[]"
                        else -> "{}"
                    }
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
    private val clinicsRepo = ClinicsRepository({ client }, com.russhwolf.settings.MapSettings(), { "u1" })
    private val calendar = CalendarRepository({ client })
    private val finances = FinancesRepository { client }
    private val tracker = RecordingTracker()

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        FinancesFocus.pending.value = null
    }

    @After fun tearDown() {
        created.stopAll()
        FinancesFocus.pending.value = null
        Dispatchers.resetMain()
    }

    private fun vm(): FinancesViewModel {
        runBlocking { clinicsRepo.mine() }
        return FinancesViewModel(
            clinicsRepo,
            finances,
            calendar,
            ProfileRepository { client },
            tracker,
        )
            .also { created += it }
    }

    private fun waitFor(check: () -> Boolean) {
        repeat(200) {
            if (check()) return
            Thread.sleep(10)
        }
        error("timed out")
    }

    @Test
    fun `no clinic with access shows the no-access state`() {
        clinics = """[{"clinicId":1,"name":"Shifa Demo Clinic","canAccessFinances":false}]"""
        val classToTest = vm()
        assertThat(classToTest.state.value.known).isTrue()
        assertThat(classToTest.state.value.noAccess).isTrue()
        assertThat(tracker.events).contains(FinancesEvents.NoAccessShown("role"))
        assertThat(paths.none { it.endsWith("approvals/count") }).isTrue()
    }

    @Test
    fun `a 403 from a tab switches to no access and reads the clinics again`() {
        val classToTest = vm()
        assertThat(classToTest.state.value.noAccess).isFalse()
        classToTest.noAccess()
        assertThat(classToTest.state.value.noAccess).isTrue()
        waitFor { paths.count { it == "me/clinics" } == 2 }
        assertThat(classToTest.state.value.noAccess).isTrue() // the same clinic: the 403 stands
        assertThat(tracker.events).contains(FinancesEvents.NoAccessShown("forbidden"))
    }

    @Test
    fun `the first tab is Approvals when something waits, else Insights`() {
        val hold = CompletableDeferred<Unit>().also { countHold = it }
        val waiting = vm()
        // No tab is drawn before the first count decides it (Approvals, then a jump to Insights).
        waitFor { paths.any { it.endsWith("approvals/count") } }
        assertThat(waiting.state.value.tabReady).isFalse()
        hold.complete(Unit)
        waitFor { waiting.state.value.approvalsCount == 3L }
        assertThat(waiting.state.value.tab).isEqualTo(FinancesTab.Approvals)
        assertThat(waiting.state.value.tabReady).isTrue()
        count = 0
        val none = vm()
        waitFor { paths.count { it.endsWith("approvals/count") } == 2 }
        waitFor { none.state.value.tab == FinancesTab.Insights }
    }

    @Test
    fun `after a failed first count, a count read after a write never switches the tab`() {
        countFails = true
        val classToTest = vm()
        waitFor { paths.count { it.endsWith("approvals/count") } == 1 }
        waitFor { classToTest.state.value.tabReady } // a failed count shows the tab it has
        countFails = false
        count = 0
        finances.touch() // a confirm on the last waiting visit, its receipt upload still running
        waitFor { paths.count { it.endsWith("approvals/count") } == 2 }
        Thread.sleep(200)
        // A later count that answers is a marker: once it shows, the zero before it was applied too.
        count = 7
        finances.touch()
        waitFor { classToTest.state.value.approvalsCount == 7L }
        assertThat(classToTest.state.value.tab).isEqualTo(FinancesTab.Approvals)
    }

    @Test
    fun `a pending payment focus opens History and is consumed once`() {
        val classToTest = vm()
        waitFor { classToTest.state.value.approvalsCount == 3L }
        FinancesFocus.pending.value = FinancesTarget.Payment("PAY-12")
        waitFor { classToTest.state.value.tab == FinancesTab.History }
        assertThat(classToTest.state.value.focusRef).isEqualTo("PAY-12")
        assertThat(FinancesFocus.pending.value).isNull()
        assertThat(tracker.events).contains(FinancesEvents.TabSelected("history", "link"))
        classToTest.focusTaken("PAY-1") // a late answer for an older link: the newer one stays
        assertThat(classToTest.state.value.focusRef).isEqualTo("PAY-12")
        classToTest.focusTaken("PAY-12") // History took it: forgotten here, the tab stays
        assertThat(classToTest.state.value.focusRef).isNull()
        assertThat(classToTest.state.value.tab).isEqualTo(FinancesTab.History)
        classToTest.selectTab(FinancesTab.Approvals)
        assertThat(classToTest.state.value.tab).isEqualTo(FinancesTab.Approvals) // nothing pending re-applies
    }

    @Test
    fun `a focus that names another clinic opens that clinic, and no access there shows the no-access state`() {
        clinics =
            """[{"clinicId":1,"name":"A","canAccessFinances":true},{"clinicId":2,"name":"B","canAccessFinances":true},
            {"clinicId":3,"name":"C","canAccessFinances":false}]"""
        val classToTest = vm()
        assertThat(classToTest.state.value.clinic?.clinicId).isEqualTo(1)
        FinancesFocus.pending.value = FinancesTarget.Approval(77, clinicId = 2)
        waitFor { classToTest.state.value.clinic?.clinicId == 2L }
        assertThat(classToTest.state.value.focusAppointmentId).isEqualTo(77)
        assertThat(classToTest.state.value.tab).isEqualTo(FinancesTab.Approvals)
        FinancesFocus.pending.value = FinancesTarget.Payment("PAY-1", clinicId = 3)
        waitFor { classToTest.state.value.clinic == null }
        assertThat(classToTest.state.value.focusRef).isEqualTo("PAY-1")
        assertThat(classToTest.state.value.noAccess).isTrue()
    }

    @Test
    fun `the tab count is read for the page's clinic, also after a focus link opened another clinic`() {
        clinics = """[{"clinicId":1,"name":"A","canAccessFinances":true},{"clinicId":2,"name":"B","canAccessFinances":true}]"""
        val classToTest = vm()
        waitFor { paths.contains("clinics/1/finance/approvals/count") }
        count = 9
        FinancesFocus.pending.value = FinancesTarget.Approval(77, clinicId = 2)
        waitFor { classToTest.state.value.approvalsCount == 9L }
        assertThat(paths).contains("clinics/2/finance/approvals/count")
    }

    @Test
    fun `an appointment is looked for on its day in the doctor's zone and then on the neighbouring days`() =
        runBlocking {
            // 2026-12-23T00:30 in Tashkent; the calendar has the visit on the 22nd (the doctor's zone was another).
            val clinic = MyClinic(1, timeZone = "Asia/Tashkent", address = "Chilonzor 9")
            val own =
                findAppointment(
                    calendar,
                    clinic,
                    21,
                    "Asia/Tashkent",
                    77,
                    Instant.parse("2026-12-22T19:30:00Z"),
                    21,
                    null,
                )
            assertThat(own?.first?.appointmentId).isEqualTo(77)
            assertThat(own?.second).isNull()
            assertThat(paths.filter { it.startsWith("calendar") })
                .containsExactly("calendar?day=2026-12-23", "calendar?day=2026-12-23", "calendar?day=2026-12-22")
                .inOrder()
            paths.clear()
            visitDay = "none"
            assertThat(
                findAppointment(
                    CalendarRepository({
                        client
                    }),
                    clinic,
                    21,
                    "Asia/Tashkent",
                    78,
                    Instant.parse("2026-12-22T09:00:00Z"),
                    null,
                    null,
                ),
            )
                .isNull()
            assertThat(paths.filter { it.startsWith("calendar") }.map { it.substringAfter("day=") })
                .containsExactly("2026-12-22", "2026-12-22", "2026-12-21", "2026-12-23")
                .inOrder()
        }

    @Test
    fun `a staff account looks every visit up as a colleague's`() =
        runBlocking {
            val clinic = MyClinic(1, timeZone = "Asia/Tashkent", address = "Chilonzor 9")
            val found =
                findAppointment(calendar, clinic, null, null, 77, Instant.parse("2026-12-22T18:30:00Z"), 22, "Bobur")
            assertThat(found?.first?.appointmentId).isEqualTo(77)
            assertThat(found?.second?.doctorId).isEqualTo(22)
            assertThat(found?.second?.clinicId).isEqualTo(1)
            assertThat(paths.first { it.startsWith("calendar") }).isEqualTo("calendar?day=2026-12-22&doctorId=22")
            paths.clear()
            assertThat(
                findAppointment(calendar, clinic, null, null, 77, Instant.parse("2026-12-22T18:30:00Z"), null, null),
            ).isNull()
            assertThat(paths).isEmpty()
        }

    @Test
    fun `another clinic chosen in the workspace drops the focus of the previous one`() {
        clinics = """[{"clinicId":1,"name":"A","canAccessFinances":true},{"clinicId":2,"name":"B","canAccessFinances":true}]"""
        val classToTest = vm()
        FinancesFocus.pending.value = FinancesTarget.Payment("PAY-1")
        waitFor { classToTest.state.value.focusRef == "PAY-1" }
        clinicsRepo.select(2)
        waitFor { classToTest.state.value.clinic?.clinicId == 2L }
        assertThat(classToTest.state.value.focusRef).isNull()
    }

    @Test
    fun `a 403 on the page's count shows the no-access state`() {
        countForbidden = true
        val classToTest = vm()
        waitFor { classToTest.state.value.forbidden }
        assertThat(classToTest.state.value.noAccess).isTrue()
    }

    @Test
    fun `opened again after a 403, the page asks again and shows the tabs once access is back`() {
        countForbidden = true
        val classToTest = vm()
        waitFor { classToTest.state.value.forbidden }
        classToTest.reopened() // still refused: the state stays
        // Both 403s handled: the start, the first 403, the reopening and the second 403 each read the clinics.
        waitFor { paths.count { it == "me/clinics" } == 4 }
        assertThat(paths.count { it.endsWith("approvals/count") }).isEqualTo(2)
        assertThat(classToTest.state.value.noAccess).isTrue()
        countForbidden = false
        classToTest.reopened()
        waitFor { !classToTest.state.value.forbidden }
        assertThat(classToTest.state.value.noAccess).isFalse()
    }
}

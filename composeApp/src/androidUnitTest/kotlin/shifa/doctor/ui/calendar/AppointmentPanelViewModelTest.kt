@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.ui.calendar

import com.google.common.truth.Truth.assertThat
import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Test
import shifa.doctor.data.api.createHttpClient
import shifa.doctor.data.appointments.AppointmentsRepository
import shifa.doctor.data.appointments.CancelReason
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.DayKey
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.documents.DocumentsRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.data.model.PaymentConfirmed
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.events.CalendarEvents
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.appointmentCancelled
import shifa.doctor.generated.resources.appointmentMoved
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.generated.resources.durationChanged
import shifa.doctor.generated.resources.financesConfirmedNoRef
import shifa.doctor.generated.resources.financesNoAccessBody
import shifa.doctor.generated.resources.financesNotCollectedDone
import shifa.doctor.generated.resources.financesReceiptAdded
import shifa.doctor.generated.resources.financesReceiptFailed
import shifa.doctor.generated.resources.financesReceiptTooLarge
import shifa.doctor.generated.resources.financesReceiptWrongType
import shifa.doctor.generated.resources.noShowMarked
import shifa.doctor.generated.resources.noSummaryYet
import shifa.doctor.stopAll
import shifa.doctor.ui.finances.FinancesFocus
import shifa.doctor.ui.finances.FinancesTarget
import shifa.doctor.ui.navigation.ShellNotice
import shifa.doctor.utils.DocumentPickerResult
import shifa.doctor.utils.PracticeClock

// Practice zone Tashkent (UTC+5), now 08:00 there on 4 November. The appointment is 10:00–10:30, two free slots follow.
@OptIn(ExperimentalCoroutinesApi::class)
class AppointmentPanelViewModelTest {
    private val clock =
        PracticeClock("Asia/Tashkent", { Instant.parse("2026-11-04T03:00:00Z") }, { TimeZone.of("Asia/Tashkent") })
    private val today = LocalDate(2026, 11, 4)
    private val read = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val writes = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var failWrites = false
    private var failCode = "SLOT_TAKEN"
    private val tracker = RecordingTracker()
    private var failDay: String? = null
    private var empty = false
    private val doctors = java.util.concurrent.CopyOnWriteArrayList<String>()

    // Finances (DOC-5): the appointment row's payment fields, the user's clinics and the receipt route.
    private var extra = ""
    private var clinicsJson = """[{"clinicId":1,"name":"Shifa","canAccessFinances":true,"canConfirmPayments":true}]"""
    private var receiptStatus = HttpStatusCode.OK
    private val clinicReads = java.util.concurrent.atomic.AtomicInteger()
    private val financeCalls = java.util.concurrent.CopyOnWriteArrayList<String>()

    // FU-D1: `GET appointments/{id}` (the visit's own payment facts).
    private var detailJson =
        """{"id":7,"paymentStatus":"PAY_IN_CLINIC","paymentAmountMinor":15000000,"paymentCurrency":"UZS","serviceTitle":"Consultation","clinicId":1,"canConfirmPayment":true,"refundRequired":true}"""
    private val detailReads = java.util.concurrent.CopyOnWriteArrayList<String>()

    // Set: day reads wait for it (a check held in flight).
    private var dayHold: CompletableDeferred<Unit>? = null
    private val engine =
        MockEngine { req ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (req.method == HttpMethod.Get && req.url.encodedPath.matches(Regex("/api/appointments/\\d+"))) {
                detailReads += req.url.encodedPath
                return@MockEngine respond(detailJson, HttpStatusCode.OK, json)
            }
            if (req.method == HttpMethod.Get) {
                val day = req.url.parameters["day"]!!
                read += day
                dayHold?.await()
                req.url.parameters["doctorId"]?.let { doctors += it }
                if (empty) return@MockEngine respond("[]", HttpStatusCode.OK, json)
                if (day == failDay) {
                    return@MockEngine respond(
                        """{"status":503,"code":"UNAVAILABLE","requestId":"req-day"}""",
                        HttpStatusCode.ServiceUnavailable,
                        json,
                    )
                }
                return@MockEngine respond(
                    """[{"type":"APPOINTMENT","startAt":"${day}T05:00:00Z","endAt":"${day}T05:30:00Z","appointmentId":7,"patientId":14,"patientName":"A","status":"CONFIRMED","locationId":1$extra},
                    {"type":"FREE_SLOT","startAt":"${day}T05:30:00Z","endAt":"${day}T06:00:00Z","locationId":1},
                    {"type":"FREE_SLOT","startAt":"${day}T06:00:00Z","endAt":"${day}T06:30:00Z","locationId":1}]""",
                    HttpStatusCode.OK,
                    json,
                )
            }
            writes += "${req.method.value} ${req.url.encodedPath} ${req.body.toByteArray().decodeToString()}"
            if (failWrites) {
                respond("""{"status":409,"code":"$failCode","requestId":"req-appt"}""", HttpStatusCode.Conflict, json)
            } else {
                respond("", HttpStatusCode.OK)
            }
        }
    private val calendar = CalendarRepository({ createHttpClient({ null }, engine) })
    private val appointments = AppointmentsRepository { createHttpClient({ null }, engine) }
    private val clinics =
        ClinicsRepository(
            {
                createHttpClient(
                    { null },
                    MockEngine {
                        clinicReads.incrementAndGet()
                        respond(clinicsJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    },
                )
            },
            MapSettings(),
            { "u1" },
        )
    private val finances =
        FinancesRepository {
            createHttpClient(
                { null },
                MockEngine { req ->
                    financeCalls += "${req.method.value} ${req.url.encodedPath}"
                    respond(
                        if (receiptStatus == HttpStatusCode.OK) {
                            "{}"
                        } else {
                            """{"status":${receiptStatus.value},"code":"X","requestId":"req-receipt"}"""
                        },
                        receiptStatus,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
        }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        runBlocking { calendar.day(DayKey(today)) }
        read.clear()
    }

    private val screen = CoroutineScope(UnconfinedTestDispatcher())

    private val created = mutableListOf<AppointmentPanelViewModel>()

    @After fun tearDown() {
        screen.cancel()
        created.stopAll()
        ShellNotice.pending.value = null
        FinancesFocus.pending.value = null
        Dispatchers.resetMain()
    }

    private fun settle(check: () -> Boolean) {
        repeat(300) {
            if (check()) return
            Thread.sleep(10)
        }
    }

    private fun opened(
        documents: DocumentsRepository = DocumentsRepository({ createHttpClient({ null }, engine) }),
    ): AppointmentPanelViewModel =
        opened(
            calendar.state.value.days.getValue(DayKey(today)).filterIsInstance<CalendarEntry.Appointment>().single(),
            documents,
        )

    private fun opened(
        entry: CalendarEntry.Appointment,
        documents: DocumentsRepository = DocumentsRepository({ createHttpClient({ null }, engine) }),
    ): AppointmentPanelViewModel {
        // The screen runs follow() while it is shown.
        return AppointmentPanelViewModel(
            entry,
            clock,
            calendar,
            appointments,
            tracker = tracker,
            documents = documents,
            clinics = clinics,
            finances = finances,
        ).also {
                vm ->
            created += vm
            screen.launch { vm.follow() }
        }
    }

    @Test
    fun `Open Summary finds the visit's filed summary, and says so when there is none`() {
        var docs =
            """[{"id":30,"title":"Appointment documentation","category":"APPOINTMENT_NOTE","appointmentId":6},
               {"id":31,"title":"Blood test","category":"BLOOD_TEST","appointmentId":7},
               {"id":32,"title":"Appointment documentation","category":"APPOINTMENT_NOTE","appointmentId":7}]"""
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val documents =
            DocumentsRepository({ createHttpClient({ null }, MockEngine { respond(docs, HttpStatusCode.OK, json) }) })
        val classToTest = opened(documents)
        classToTest.openSummary()
        settle { classToTest.state.value.summary != null }
        assertThat(classToTest.state.value.summary?.id).isEqualTo(32L)
        assertThat(classToTest.state.value.banner).isNull()
        classToTest.ui { it.copy(summary = null) }
        docs = """[{"id":30,"title":"Appointment documentation","category":"APPOINTMENT_NOTE","appointmentId":6}]"""
        classToTest.openSummary()
        settle { !classToTest.state.value.busy && classToTest.state.value.banner != null }
        assertThat(classToTest.state.value.summary).isNull()
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.noSummaryYet)
        assertThat(writes).isEmpty()
    }

    @Test
    fun `the length can grow over the free slots after it, and applying re-reads the day`() {
        val classToTest = opened()
        settle { classToTest.state.value.day.isNotEmpty() }
        assertThat(classToTest.durations).containsExactly(30, 60, 90).inOrder()
        classToTest.ui { it.copy(minutes = 60) }
        classToTest.applyDuration()
        settle { !classToTest.state.value.busy && classToTest.state.value.banner != null }
        assertThat(
            writes.single(),
        ).isEqualTo("""PUT /api/appointments/7/change {"startAt":"2026-11-04T05:00:00Z","slotMinutes":60}""")
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.durationChanged)
        assertThat(read).contains(today.toString())
    }

    @Test
    fun `a move keeps the length, refreshes both days and follows the appointment there`() {
        val classToTest = opened()
        val tomorrow = LocalDate(2026, 11, 5)
        classToTest.rescheduleOn(tomorrow)
        settle { classToTest.state.value.rescheduleSlots != null }
        val slot = classToTest.state.value.rescheduleSlots!!.first()
        classToTest.ui { it.copy(target = slot) }
        classToTest.move()
        settle { classToTest.state.value.closed }
        assertThat(
            writes.single(),
        ).isEqualTo("""PUT /api/appointments/7/change {"startAt":"2026-11-05T05:30:00Z","slotMinutes":30}""")
        assertThat(read).containsAtLeast(today.toString(), tomorrow.toString())
        assertThat(classToTest.state.value.rescheduleDate).isNull()
        assertThat(clock.local(classToTest.state.value.appointment.start).date).isEqualTo(tomorrow)
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.appointmentMoved)
    }

    @Test
    fun `a failed cancel keeps the question open with the request id, a good one closes with a notice`() {
        val classToTest = opened()
        classToTest.ui { it.copy(askCancel = true) }
        failWrites = true
        classToTest.cancel()
        settle { !classToTest.state.value.busy && classToTest.state.value.cancelError != null }
        assertThat(classToTest.state.value.askCancel).isTrue()
        assertThat(classToTest.state.value.closed).isFalse()
        assertThat(classToTest.state.value.cancelError?.requestId).isEqualTo("req-appt")
        // It may have gone through: the day is read again.
        assertThat(read).contains(today.toString())
        read.clear()

        failWrites = false
        classToTest.cancel()
        settle { classToTest.state.value.closed }
        assertThat(writes.last()).isEqualTo("DELETE /api/appointments/7 ")
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.appointmentCancelled)
        assertThat(read).contains(today.toString())
    }

    @Test
    fun `a colleague's panel pages and reads their days, and has no main button`() {
        val entry =
            calendar.state.value.days.getValue(DayKey(today)).filterIsInstance<CalendarEntry.Appointment>().single()
        val classToTest =
            AppointmentPanelViewModel(
                entry,
                clock,
                calendar,
                appointments,
                doctorId = 22,
                clinics = clinics,
                finances = finances,
            ).also { created += it }
        assertThat(classToTest.state.value.cta).isNull()
        classToTest.rescheduleMonth(1)
        classToTest.rescheduleOn(LocalDate.fromEpochDays(today.toEpochDays() + 1))
        settle { doctors.size > 20 }
        assertThat(doctors.toSet()).containsExactly("22")
    }

    @Test
    fun `a failed slot read says so with the request id instead of no slots`() {
        val classToTest = opened()
        failDay = "2026-11-06"
        classToTest.rescheduleOn(LocalDate(2026, 11, 6))
        settle { classToTest.state.value.rescheduleError != null }
        assertThat(classToTest.state.value.rescheduleSlots).isNull()
        assertThat(classToTest.state.value.rescheduleError?.requestId).isEqualTo("req-day")
        failDay = null
        classToTest.rescheduleOn(LocalDate(2026, 11, 6))
        settle { classToTest.state.value.rescheduleSlots != null }
        assertThat(classToTest.state.value.rescheduleError).isNull()
        // Past days are closed.
        classToTest.rescheduleOn(LocalDate(2026, 11, 3))
        assertThat(classToTest.state.value.rescheduleDate).isEqualTo(LocalDate(2026, 11, 6))
    }

    @Test
    fun `an unapplied duration pick survives other days arriving in the cache`() {
        val classToTest = opened()
        settle { classToTest.state.value.day.isNotEmpty() }
        classToTest.ui { it.copy(minutes = 90) }
        runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 9))) }
        assertThat(classToTest.state.value.minutes).isEqualTo(90)
    }

    @Test
    fun `back asks before dropping an unapplied length, and the panel closes when its visit is gone`() {
        val classToTest = opened()
        settle { classToTest.state.value.day.isNotEmpty() }
        classToTest.ui { it.copy(minutes = 60) }
        classToTest.back()
        assertThat(classToTest.state.value.askDiscard).isTrue()
        classToTest.back()
        assertThat(classToTest.state.value.askDiscard).isFalse()
        assertThat(classToTest.state.value.closed).isFalse()

        empty = true
        runBlocking { calendar.day(DayKey(today), force = true) }
        settle { classToTest.state.value.closed }
        assertThat(classToTest.state.value.closed).isTrue()
    }

    @Test
    fun `a picked reason goes with the cancel, Other with its text, none is the plain delete`() {
        val classToTest = opened()
        classToTest.ui { it.copy(askCancel = true, cancelReason = CancelReason.OTHER, cancelOther = " Out of town ") }
        classToTest.cancel()
        settle { classToTest.state.value.closed }
        assertThat(writes.last())
            .isEqualTo("POST /api/appointments/7/cancel {\"reasonCode\":\"OTHER\",\"note\":\"Out of town\"}")

        val plain = opened()
        plain.ui { it.copy(askCancel = true) }
        plain.cancel()
        settle { plain.state.value.closed }
        assertThat(writes.last()).isEqualTo("DELETE /api/appointments/7 ")
    }

    @Test
    fun `mark as no-show sends whether to tell the patient, closes the question and records the status`() {
        val classToTest = opened()
        classToTest.ui { it.copy(askNoShow = true, notifyNoShow = false) }
        classToTest.noShow()
        settle { !classToTest.state.value.busy && classToTest.state.value.banner != null }
        assertThat(writes.last()).isEqualTo("POST /api/appointments/7/no-show {\"notify\":false}")
        assertThat(classToTest.state.value.askNoShow).isFalse()
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.noShowMarked)
        // The day is read again: the calendar (and this panel, which follows it) shows the backend's NO_SHOW.
        assertThat(read).contains(today.toString())
    }

    @Test
    fun `cancel, duration and payment reminder are tracked by their outcome`() {
        val classToTest = opened()
        settle { classToTest.state.value.day.isNotEmpty() }
        failWrites = true
        classToTest.ui { it.copy(minutes = 60) }
        classToTest.applyDuration()
        settle { !classToTest.state.value.busy && classToTest.state.value.banner != null }
        classToTest.cancel()
        settle { !classToTest.state.value.busy && classToTest.state.value.cancelError != null }
        failWrites = false
        classToTest.applyDuration()
        settle { !classToTest.state.value.busy && classToTest.state.value.banner?.error == false }
        classToTest.remindPayment()
        settle { tracker.events.size == 4 }
        classToTest.ui { it.copy(cancelReason = CancelReason.PATIENT_REQUEST) }
        classToTest.cancel()
        settle { classToTest.state.value.closed }
        assertThat(tracker.events)
            .containsExactly(
                CalendarEvents.AppointmentDurationChangeFailed("conflict", isOnBehalf = false),
                CalendarEvents.AppointmentCancelFailed("conflict", isOnBehalf = false),
                CalendarEvents.AppointmentDurationChanged(60, isOnBehalf = false),
                CalendarEvents.PaymentReminderSent,
                CalendarEvents.AppointmentCancelled(CancelReason.PATIENT_REQUEST, isVideo = false, isOnBehalf = false),
            ).inOrder()
    }

    @Test
    fun `a move and a no-show are tracked, a refused no-show as not_allowed`() {
        val classToTest = opened()
        failWrites = true
        failCode = "NO_SHOW_NOT_ALLOWED"
        classToTest.noShow()
        settle { !classToTest.state.value.busy && classToTest.state.value.banner != null }
        failWrites = false
        classToTest.ui { it.copy(notifyNoShow = true) }
        classToTest.noShow()
        settle { !classToTest.state.value.busy && classToTest.state.value.banner?.error == false }
        classToTest.rescheduleOn(LocalDate(2026, 11, 5))
        settle { classToTest.state.value.rescheduleSlots != null }
        classToTest.ui { it.copy(target = it.rescheduleSlots!!.first()) }
        classToTest.move()
        settle { classToTest.state.value.closed }
        assertThat(tracker.events)
            .containsExactly(
                CalendarEvents.AppointmentNoShowFailed("not_allowed"),
                CalendarEvents.AppointmentNoShowMarked(isPatientNotified = true, isVideo = false),
                CalendarEvents.AppointmentRescheduled(isVideo = false, isOnBehalf = false),
            ).inOrder()
    }

    // --- Finances (DOC-5) ---

    private val payInClinic =
        ""","paymentStatus":"PAY_IN_CLINIC","paymentAmountMinor":15000000,"paymentCurrency":"UZS","serviceTitle":"Consultation","clinicId":1,"canConfirmPayment":true"""
    private val paidAtClinic =
        ""","paymentStatus":"PAID","paymentChannel":"CLINIC","paymentRef":"PAY-40","clinicId":1"""

    // What the confirm and not-collected sheets do before they report (DOC-4): the cached days around the visit go.
    private fun sheetDropsTheDay() = calendar.dropDaysAround(Instant.parse("2026-11-04T05:00:00Z"))

    // The row of a day read with [fields], the clinics read, and the panel open on it.
    private fun panel(fields: String): AppointmentPanelViewModel {
        extra = fields
        runBlocking {
            calendar.day(DayKey(today), force = true)
            clinics.mine()
        }
        read.clear()
        return opened().also { vm -> settle { vm.state.value.confirmClinicIds.isNotEmpty() } }
    }

    private val row =
        CalendarEntry.Appointment(
            Instant.parse("2026-11-04T05:00:00Z"),
            Instant.parse("2026-11-04T05:30:00Z"),
            7,
            14,
            "A",
            null,
            "CONFIRMED",
            "PAY_IN_CLINIC",
            "",
            null,
            paymentAmountMinor = 15_000_000,
            paymentCurrency = "UZS",
            clinicId = 1,
            canConfirmPayment = true,
        )

    @Test
    fun `Approve payment shows exactly when the server says so and the row has a clinic and a currency`() {
        val classToTest = panel(payInClinic)
        assertThat(classToTest.state.value.canConfirm).isTrue()
        assertThat(classToTest.state.value.canMarkNotCollected).isTrue()
        classToTest.approvePayment()
        val target = classToTest.state.value.confirming!!
        assertThat(target.appointmentId).isEqualTo(7L)
        assertThat(target.priceMinor).isEqualTo(15_000_000L)
        assertThat(target.currency).isEqualTo("UZS")
        assertThat(target.serviceTitle).isEqualTo("Consultation")
        assertThat(target.zone).isEqualTo("Asia/Tashkent")
        assertThat(writes).isEmpty()
    }

    @Test
    fun `a row without the flag shows no button`() {
        val classToTest = panel(payInClinic.replace(""","canConfirmPayment":true""", ""))
        assertThat(classToTest.state.value.canConfirm).isFalse()
        assertThat(classToTest.state.value.canMarkNotCollected).isFalse()
        classToTest.approvePayment()
        classToTest.notCollected()
        assertThat(classToTest.state.value.confirming).isNull()
        assertThat(classToTest.state.value.notCollecting).isNull()
    }

    @Test
    fun `no clinic id on the row hides the button even with the flag and an open clinic scope`() {
        // A colleague's calendar opened from clinic 1's schedule: the scope names a clinic, the row doesn't.
        val classToTest =
            AppointmentPanelViewModel(
                row.copy(clinicId = null),
                clock,
                calendar,
                appointments,
                doctorId = 22,
                clinics = clinics,
                finances = finances,
            ).also { created += it }
        assertThat(classToTest.state.value.canConfirm).isFalse()
        classToTest.approvePayment()
        assertThat(classToTest.state.value.confirming).isNull()
    }

    @Test
    fun `a row without a currency shows no button`() {
        val classToTest = PanelUiState(row.copy(paymentCurrency = null), clock)
        assertThat(classToTest.canConfirm).isFalse()
        assertThat(classToTest.confirmTarget(3)).isNull()
    }

    @Test
    fun `a not collected visit keeps Approve payment and loses the Not collected link`() {
        val classToTest = PanelUiState(row.copy(paymentNotCollected = true), clock)
        assertThat(classToTest.canConfirm).isTrue()
        assertThat(classToTest.canMarkNotCollected).isFalse()
    }

    @Test
    fun `To payment shows only with a reference, a clinic id on the row and Finances access in that clinic`() {
        val paid =
            row.copy(
                paymentStatus = "PAID",
                paymentChannel = "CLINIC",
                paymentRef = "PAY-40",
                canConfirmPayment = false,
            )
        assertThat(PanelUiState(paid, clock, financeClinicIds = setOf(1)).toPayment).isTrue()
        assertThat(PanelUiState(paid.copy(paymentRef = null), clock, financeClinicIds = setOf(1)).toPayment).isFalse()
        assertThat(PanelUiState(paid, clock, financeClinicIds = setOf(2)).toPayment).isFalse()
        // Clinics not read yet: hidden (never fail open).
        assertThat(PanelUiState(paid, clock).toPayment).isFalse()
    }

    @Test
    fun `a paid visit whose payment has no clinic shows no To payment`() {
        val online = row.copy(paymentStatus = "PAID", paymentChannel = "APP", paymentRef = "PAY-41", clinicId = null)
        assertThat(PanelUiState(online, clock, financeClinicIds = setOf(1), confirmClinicIds = setOf(1)).toPayment)
            .isFalse()
    }

    @Test
    fun `To payment hands the row's clinic to Finances`() {
        val classToTest = panel(paidAtClinic)
        assertThat(classToTest.state.value.toPayment).isTrue()
        classToTest.toPayment()
        assertThat(FinancesFocus.pending.value).isEqualTo(FinancesTarget.Payment("PAY-40", clinicId = 1))
        assertThat(tracker.events).containsExactly(FinancesEvents.PaymentOpened("appointment"))
    }

    @Test
    fun `a confirmed payment updates the row, clears the flag, reads the day again and shows the banner`() {
        val classToTest = panel(payInClinic)
        // What the server answers once the payment is in.
        extra = paidAtClinic
        sheetDropsTheDay()
        classToTest.confirmed(PaymentConfirmed("PAY-40"))
        val local = classToTest.state.value
        assertThat(local.appointment.paymentStatus).isEqualTo("PAID")
        assertThat(local.appointment.paymentChannel).isEqualTo("CLINIC")
        assertThat(local.appointment.paymentRef).isEqualTo("PAY-40")
        assertThat(local.canConfirm).isFalse()
        assertThat(local.banner?.text).isEqualTo(Res.string.financesConfirmedNoRef)
        assertThat(local.banner?.args).containsExactly("A")
        assertThat(local.receiptWarning).isFalse()
        settle { read.contains(today.toString()) && calendar.state.value.days[DayKey(today)] != null }
        assertThat(read).contains(today.toString())
        assertThat(classToTest.state.value.canConfirm).isFalse()
        assertThat(classToTest.state.value.toPayment).isTrue()
    }

    @Test
    fun `a failed day read after a confirm does not bring the button back`() {
        val classToTest = panel(payInClinic)
        failDay = today.toString()
        sheetDropsTheDay()
        classToTest.confirmed(PaymentConfirmed("PAY-40"))
        settle { read.contains(today.toString()) }
        Thread.sleep(100)
        // The old row was dropped from the cache, so no stale emission can undo the local update.
        assertThat(calendar.state.value.days[DayKey(today)]).isNull()
        runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 9))) }
        assertThat(classToTest.state.value.canConfirm).isFalse()
        assertThat(classToTest.state.value.appointment.paymentRef).isEqualTo("PAY-40")
    }

    @Test
    fun `a confirm whose receipt failed shows the warning that names Add receipt`() {
        val classToTest = panel(payInClinic)
        extra = paidAtClinic
        sheetDropsTheDay()
        classToTest.confirmed(PaymentConfirmed("PAY-40", receiptFailed = true))
        assertThat(classToTest.state.value.receiptWarning).isTrue()
        // The warning points to the link on this screen, which a receptionist can use.
        assertThat(classToTest.state.value.addReceipt).isTrue()
    }

    @Test
    fun `already paid hides the button, stamps nothing, reads the day again and shows the warning with the reference`() {
        val classToTest = panel(payInClinic)
        failDay = today.toString()
        sheetDropsTheDay()
        classToTest.alreadyPaid("PAY-9")
        val s = classToTest.state.value
        assertThat(s.canConfirm).isFalse()
        assertThat(s.alreadyPaid).isTrue()
        assertThat(s.alreadyPaidRef).isEqualTo("PAY-9")
        assertThat(s.appointment.paymentStatus).isEqualTo("PAY_IN_CLINIC")
        assertThat(s.appointment.paymentChannel).isNull()
        assertThat(s.appointment.paymentRef).isNull()
        assertThat(s.banner).isNull()
        settle { read.contains(today.toString()) }
        assertThat(read).contains(today.toString())
        assertThat(tracker.events).isEmpty()
    }

    @Test
    fun `Add receipt shows for a clinic payment with a reference in a clinic where the user may confirm, and not otherwise`() {
        val paid =
            row.copy(
                paymentStatus = "PAID",
                paymentChannel = "CLINIC",
                paymentRef = "PAY-40",
                canConfirmPayment = false,
            )
        assertThat(PanelUiState(paid, clock, confirmClinicIds = setOf(1)).addReceipt).isTrue()
        assertThat(PanelUiState(paid, clock, confirmClinicIds = setOf(2)).addReceipt).isFalse()
        assertThat(PanelUiState(paid, clock).addReceipt).isFalse()
        assertThat(PanelUiState(paid.copy(paymentRef = null), clock, confirmClinicIds = setOf(1)).addReceipt).isFalse()
        assertThat(PanelUiState(paid.copy(paymentChannel = "APP"), clock, confirmClinicIds = setOf(1)).addReceipt)
            .isFalse()
        assertThat(PanelUiState(paid.copy(clinicId = null), clock, confirmClinicIds = setOf(1)).addReceipt).isFalse()
    }

    @Test
    fun `Add receipt refuses a wrong file before any call and uploads a good one`() {
        val classToTest = panel(paidAtClinic)
        classToTest.pickReceipt(DocumentPickerResult("u", "notes.docx", ByteArray(10)))
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesReceiptWrongType)
        classToTest.pickReceipt(DocumentPickerResult("u", "big.pdf", ByteArray(10 * 1024 * 1024 + 1)))
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesReceiptTooLarge)
        assertThat(financeCalls).isEmpty()

        classToTest.pickReceipt(DocumentPickerResult("u", "receipt.PDF", ByteArray(2_048)))
        settle { classToTest.state.value.banner?.text == Res.string.financesReceiptAdded }
        assertThat(financeCalls).containsExactly("POST /api/clinics/1/finance/payment-history/PAY-40/receipt")
        assertThat(classToTest.state.value.receiptBusy).isFalse()
        assertThat(classToTest.state.value.addReceipt).isTrue()
        assertThat(tracker.events).containsExactly(FinancesEvents.ReceiptAttached("appointment"))
    }

    @Test
    fun `a 403 on Add receipt hides it`() {
        val classToTest = panel(paidAtClinic)
        receiptStatus = HttpStatusCode.Forbidden
        classToTest.pickReceipt(DocumentPickerResult("u", "receipt.png", ByteArray(10)))
        settle { !classToTest.state.value.receiptBusy && classToTest.state.value.banner != null }
        assertThat(classToTest.state.value.addReceipt).isFalse()
        // The clinics are read again (one read opened the panel).
        settle { clinicReads.get() == 2 }
        assertThat(clinicReads.get()).isEqualTo(2)
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesReceiptFailed)
        assertThat(classToTest.state.value.banner?.requestId).isEqualTo("req-receipt")
        assertThat(tracker.events.single()).isInstanceOf(FinancesEvents.ReceiptAttachFailed::class.java)
    }

    @Test
    fun `closing after an unknown outcome hides the payment actions until the day was read, and a failed read offers Retry`() {
        val classToTest = panel(payInClinic)
        classToTest.approvePayment()
        failDay = today.toString()
        sheetDropsTheDay()
        classToTest.closeConfirm(true)
        assertThat(classToTest.state.value.confirming).isNull()
        assertThat(classToTest.state.value.paymentUnverified).isTrue()
        settle { read.contains(today.toString()) }
        assertThat(read).contains(today.toString())
        Thread.sleep(100)
        assertThat(classToTest.state.value.paymentUnverified).isTrue()
        assertThat(classToTest.state.value.canConfirm).isFalse()
        assertThat(classToTest.state.value.canMarkNotCollected).isFalse()
        // Another cache emission doesn't bring them back.
        runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 9))) }
        assertThat(classToTest.state.value.canConfirm).isFalse()

        // The panel closed and opened again on the same visit: still locked, and it reads the day itself.
        read.clear()
        val again = opened(row)
        assertThat(again.state.value.paymentUnverified).isTrue()
        settle { read.contains(today.toString()) }
        assertThat(read).contains(today.toString())
        Thread.sleep(100)
        assertThat(again.state.value.canConfirm).isFalse()
        // The failed check says so (Retry no longer looks as if it did nothing) and its link is on again.
        assertThat(again.state.value.banner?.text).isEqualTo(Res.string.clinicFinanceLoadFailed)
        assertThat(again.state.value.verifying).isFalse()

        // Retry: the day reads now, so the server's row decides again.
        failDay = null
        read.clear()
        val hold = CompletableDeferred<Unit>().also { dayHold = it }
        again.verifyPayment()
        settle { read.contains(today.toString()) }
        again.verifyPayment() // a second tap while the check runs starts nothing
        assertThat(again.state.value.verifying).isTrue()
        hold.complete(Unit)
        settle { !again.state.value.paymentUnverified }
        assertThat(read.count { it == today.toString() }).isEqualTo(1)
        assertThat(again.state.value.banner).isNull() // the failed check's text went with the success
        assertThat(read).contains(today.toString())
        assertThat(again.state.value.paymentUnverified).isFalse()
        assertThat(again.state.value.canConfirm).isTrue()
        // Unlocked for good: a panel opened now starts unlocked.
        assertThat(opened(row).state.value.paymentUnverified).isFalse()
    }

    @Test
    fun `a plain cancel changes nothing`() {
        val classToTest = panel(payInClinic)
        classToTest.approvePayment()
        classToTest.closeConfirm(false)
        assertThat(classToTest.state.value.confirming).isNull()
        assertThat(classToTest.state.value.paymentUnverified).isFalse()
        assertThat(classToTest.state.value.canConfirm).isTrue()
        assertThat(read).isEmpty()
        assertThat(writes).isEmpty()
    }

    @Test
    fun `a 403 hides the buttons`() {
        val classToTest = panel(payInClinic)
        classToTest.approvePayment()
        failDay = today.toString()
        classToTest.forbidden()
        assertThat(classToTest.state.value.confirming).isNull()
        assertThat(classToTest.state.value.canConfirm).isFalse()
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesNoAccessBody)
        settle { clinicReads.get() == 2 }
        assertThat(clinicReads.get()).isEqualTo(2)
        settle { read.contains(today.toString()) }
        Thread.sleep(100)
        // The cached row (still saying "may confirm") is gone: another day arriving can't bring the button back.
        runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 9))) }
        assertThat(classToTest.state.value.canConfirm).isFalse()
    }

    @Test
    fun `a not collected mark updates the row and says so`() {
        val classToTest = panel(payInClinic)
        classToTest.notCollected()
        assertThat(classToTest.state.value.notCollecting?.appointmentId).isEqualTo(7L)
        failDay = today.toString()
        sheetDropsTheDay()
        classToTest.notCollectedDone()
        assertThat(classToTest.state.value.notCollecting).isNull()
        assertThat(classToTest.state.value.appointment.paymentNotCollected).isTrue()
        assertThat(classToTest.state.value.canConfirm).isTrue()
        assertThat(classToTest.state.value.canMarkNotCollected).isFalse()
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.financesNotCollectedDone)
    }

    // --- FU-D1: every opener gets the server's payment facts ---

    // A row an opener built itself (a plan's visit, ClinicPlans), on a day no one has read: no payment facts.
    private val planRow =
        CalendarEntry.Appointment(
            Instant.parse("2026-11-10T05:00:00Z"),
            Instant.parse("2026-11-10T05:30:00Z"),
            7,
            14,
            "A",
            null,
            "CONFIRMED",
            "PAY_IN_CLINIC",
            "",
            null,
        )

    @Test
    fun `a row no cached day holds gets the server's payment facts from the visit, a cached row is not read again`() {
        val cached = opened()
        settle { cached.state.value.day.isNotEmpty() }
        Thread.sleep(50)
        assertThat(detailReads).isEmpty()

        val classToTest = opened(planRow)
        settle { classToTest.state.value.canConfirm }
        assertThat(detailReads).containsExactly("/api/appointments/7")
        val a = classToTest.state.value.appointment
        assertThat(a.clinicId).isEqualTo(1L)
        assertThat(a.paymentAmountMinor).isEqualTo(15_000_000L)
        assertThat(a.refundRequired).isTrue()
        // The rest of the row stays the opener's.
        assertThat(a.start).isEqualTo(planRow.start)
        assertThat(classToTest.state.value.confirmTarget(3)?.currency).isEqualTo("UZS")
    }

    @Test
    fun `an old backend's visit answer without the flag shows no button`() {
        detailJson = """{"id":7,"paymentStatus":"PAY_IN_CLINIC","serviceTitle":"Consultation"}"""
        val classToTest = opened(planRow)
        // The answer was taken (its service shows), and without the flag there is no button.
        settle { classToTest.state.value.appointment.serviceTitle != null }
        assertThat(detailReads).containsExactly("/api/appointments/7")
        assertThat(classToTest.state.value.appointment.serviceTitle).isEqualTo("Consultation")
        assertThat(classToTest.state.value.canConfirm).isFalse()
    }

    @Test
    fun `a visit answer that arrives after the row changed does not overwrite it`() {
        val asked = planRow.copy(paymentCurrency = "UZS", clinicId = 1, canConfirmPayment = true)
        val answer =
            shifa.doctor.data.model.AppointmentDetail(
                id = 7,
                paymentStatus = "PAY_IN_CLINIC",
                paymentCurrency = "UZS",
                clinicId = 1,
                canConfirmPayment = true,
                refundRequired = true,
            )
        // Confirmed meanwhile: the local row stays, so the button can't come back.
        val paid = asked.copy(paymentStatus = "PAID", paymentRef = "PAY-40", canConfirmPayment = false)
        val confirmed = PanelUiState(paid, clock)
        assertThat(confirmed.withVisitPayment(asked, answer)).isEqualTo(confirmed)
        // Unchanged: the answer's facts are taken.
        assertThat(PanelUiState(asked, clock).withVisitPayment(asked, answer).appointment.refundRequired).isTrue()
    }
}

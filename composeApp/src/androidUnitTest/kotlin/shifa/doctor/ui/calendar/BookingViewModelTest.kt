@file:Suppress("ktlint:standard:max-line-length") // JSON fixtures

package shifa.doctor.ui.calendar

import com.google.common.truth.Truth.assertThat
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
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.DayKey
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.data.model.PatientOption
import shifa.doctor.data.patients.PatientsRepository
import shifa.doctor.data.services.ServicesRepository
import shifa.doctor.data.tracking.RecordingTracker
import shifa.doctor.data.tracking.events.CalendarEvents
import shifa.doctor.data.treatmentplans.TreatmentPlansRepository
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.appointmentBookedFor
import shifa.doctor.generated.resources.bookingFailed
import shifa.doctor.generated.resources.bookingRangeUnavailable
import shifa.doctor.generated.resources.bookingServiceNotSaved
import shifa.doctor.generated.resources.patientAssignedName
import shifa.doctor.stopAll
import shifa.doctor.ui.navigation.ShellNotice
import shifa.doctor.utils.PracticeClock

// Practice zone Tashkent (UTC+5), now 08:00 there on 4 November. 6 November: 09:00, 09:30, 10:00 free at location 1
// (UTC 04:00–05:30) and 09:00 at location 2.
@OptIn(ExperimentalCoroutinesApi::class)
class BookingViewModelTest {
    private val clock =
        PracticeClock("Asia/Tashkent", { Instant.parse("2026-11-04T03:00:00Z") }, { TimeZone.of("Asia/Tashkent") })
    private val read = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val posted = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var bookStatus = HttpStatusCode.OK
    private var taken = false
    private var patientReads = 0
    private var patientsHold = CompletableDeferred(Unit)

    // D7: the booking answer, the service lists and what was asked of them.
    private var bookAnswer = ""
    private var servicesStatus = HttpStatusCode.OK
    private val serviceReads = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val engine =
        MockEngine { req ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            val path = req.url.encodedPath
            when {
                req.method == HttpMethod.Post -> {
                    posted += req.body.toByteArray().decodeToString()
                    if (bookStatus == HttpStatusCode.OK) {
                        if (bookAnswer.isEmpty()) {
                            respond(
                                "",
                                HttpStatusCode.OK,
                            )
                        } else {
                            respond(bookAnswer, HttpStatusCode.OK, json)
                        }
                    } else {
                        respond(
                            """{"status":${bookStatus.value},"code":"X","requestId":"req-book"}""",
                            bookStatus,
                            json,
                        )
                    }
                }
                path.endsWith("doctors/me/services") -> {
                    serviceReads += "services"
                    if (servicesStatus == HttpStatusCode.OK) {
                        respond(OWN_SERVICES, HttpStatusCode.OK, json)
                    } else {
                        respond("""{"status":500,"code":"X"}""", servicesStatus, json)
                    }
                }
                path.endsWith("treatment-plans/plan-services") -> {
                    serviceReads += "plan-services?${req.url.encodedQuery}"
                    respond(PLAN_SERVICES, HttpStatusCode.OK, json)
                }
                path.endsWith("for-assignment") -> {
                    patientReads++
                    patientsHold.await()
                    respond(
                        """{"content":[{"id":7,"name":"Zarina Usmonova"},{"id":3,"name":"Anna Karimova"},{"id":null,"name":"No id"}],"last":true}""",
                        HttpStatusCode.OK,
                        json,
                    )
                }
                else -> {
                    val day = req.url.parameters["day"]!!
                    read += day
                    respond(
                        """[{"type":"FREE_SLOT","startAt":"${day}T04:00:00Z","endAt":"${day}T04:30:00Z","locationId":1,"locationLabel":"Main"},
                        ${if (taken) "" else """{"type":"FREE_SLOT","startAt":"${day}T04:30:00Z","endAt":"${day}T05:00:00Z","locationId":1,"locationLabel":"Main"},"""}
                        {"type":"FREE_SLOT","startAt":"${day}T05:00:00Z","endAt":"${day}T05:30:00Z","locationId":1,"locationLabel":"Main"},
                        {"type":"FREE_SLOT","startAt":"${day}T04:00:00Z","endAt":"${day}T04:30:00Z","locationId":2,"locationLabel":"Branch"}]""",
                        HttpStatusCode.OK,
                        json,
                    )
                }
            }
        }
    private val calendar = CalendarRepository({ createHttpClient({ null }, engine) })
    private val screen = CoroutineScope(UnconfinedTestDispatcher())

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    private val created = mutableListOf<BookingViewModel>()
    private val tracker = RecordingTracker()

    @After fun tearDown() {
        screen.cancel()
        created.stopAll()
        ShellNotice.pending.value = null
        Dispatchers.resetMain()
    }

    private fun settle(check: () -> Boolean) {
        repeat(300) {
            if (check()) return
            Thread.sleep(10)
        }
    }

    private fun opened(
        date: LocalDate = LocalDate(2026, 11, 6),
        wait: Boolean = true,
        scope: CalendarScope? = null,
        followUp: Boolean = false,
    ): BookingViewModel {
        val slot =
            runBlocking { calendar.day(DayKey(date, scope?.doctorId)).getOrThrow() }
                .filterIsInstance<CalendarEntry.FreeSlot>().first { it.locationId == 1L }
        read.clear()
        val vm =
            BookingViewModel(
                slot,
                clock,
                if (followUp) "Follow-up" else "Check-up",
                calendar,
                AppointmentsRepository { createHttpClient({ null }, engine) },
                PatientsRepository(client = { createHttpClient({ null }, engine) }),
                scope = scope,
                services = ServicesRepository { createHttpClient({ null }, engine) },
                plans = TreatmentPlansRepository { createHttpClient({ null }, engine) },
                tracker = tracker,
                followUp = followUp,
            )
        screen.launch { vm.follow() }
        created += vm
        settle { vm.state.value.day != null && (!wait || vm.state.value.patients != null) }
        return vm
    }

    @Test
    fun `two consecutive slots book as 60 minutes at the slot's location, then close with the name`() {
        val classToTest = opened()
        val s = classToTest.state.value
        assertThat(s.starts.map { it.locationId }.distinct()).containsExactly(1L)
        assertThat(s.ends).hasSize(3)
        classToTest.ui { it.copy(end = it.ends[1]) }
        classToTest.pickPatient(s.patients!!.first())
        classToTest.book()
        settle { classToTest.state.value.closed }
        assertThat(posted.single()).isEqualTo(
            """{"startAt":"2026-11-06T04:00:00Z","slotMinutes":60,"patientId":3,"isVideo":false,"reason":"Check-up","location":"Main","locationId":1}""",
        )
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.patientAssignedName)
        assertThat(ShellNotice.pending.value?.args).containsExactly("Anna Karimova")
        assertThat(read).contains("2026-11-06")
    }

    @Test
    fun `a visit's follow-up is booked as Follow-up and says when it is booked`() {
        val classToTest = opened(followUp = true)
        classToTest.pickPatient(classToTest.state.value.patients!!.first())
        classToTest.book()
        settle { classToTest.state.value.closed }
        assertThat(posted.single()).contains(""""reason":"Follow-up"""")
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.appointmentBookedFor)
        assertThat(ShellNotice.pending.value?.args).containsExactly("06.11.2026", "09:00").inOrder()
    }

    @Test
    fun `booking on a colleague's behalf names the doctor and follows their day, not the doctor's own`() {
        // The doctor's own day is cached and fresh; the colleague's booking must leave it so.
        runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 6))) }
        val classToTest = opened(scope = CalendarScope(22, "Bobur Aliyev", "Asia/Tashkent", "Amir Temur 1"))
        assertThat(classToTest.state.value.day).isNotNull()
        classToTest.pickPatient(classToTest.state.value.patients!!.first())
        classToTest.book()
        settle { classToTest.state.value.closed }
        assertThat(posted.single()).contains("\"resourceDoctorId\":22")
        // The colleague's day was read again; the doctor's own is still fresh (no read when shown again).
        read.clear()
        runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 6))) }
        assertThat(read).isEmpty()
    }

    @Test
    fun `a video booking carries no location id, an empty reason sends the default`() {
        val classToTest = opened()
        classToTest.pickPatient(classToTest.state.value.patients!!.last())
        classToTest.ui { it.copy(video = true, reason = "  ") }
        classToTest.book()
        settle { posted.isNotEmpty() }
        assertThat(posted.single()).isEqualTo(
            """{"startAt":"2026-11-06T04:00:00Z","slotMinutes":30,"patientId":7,"isVideo":true,"reason":"Check-up","location":"Video Consultation"}""",
        )
    }

    @Test
    fun `no patient, no request - and a past day cannot be booked at all`() {
        val classToTest = opened()
        classToTest.book()
        assertThat(classToTest.state.value.patientMissing).isTrue()
        val past = opened(LocalDate(2026, 11, 3))
        assertThat(past.state.value.pastDay).isTrue()
        past.ui { it.copy(patient = shifa.doctor.data.model.PatientOption(3, "Anna")) }
        past.book()
        assertThat(posted).isEmpty()
    }

    @Test
    fun `booking is tracked by its outcome, a taken range as slot_taken`() {
        val classToTest = opened()
        classToTest.pickPatient(classToTest.state.value.patients!!.first())
        bookStatus = HttpStatusCode.Conflict
        classToTest.book()
        settle { classToTest.state.value.banner != null }
        bookStatus = HttpStatusCode.OK
        classToTest.book()
        settle { classToTest.state.value.closed }
        assertThat(tracker.events)
            .containsExactly(
                CalendarEvents.BookingFailed("slot_taken", "calendar", isVideo = false, isOnBehalf = false),
                CalendarEvents.AppointmentBooked("calendar", isVideo = false, isOnBehalf = false, minutes = 30),
            ).inOrder()
    }

    @Test
    fun `a colleague's booking and a day that has ended are tracked`() {
        val past =
            opened(LocalDate(2026, 11, 3), scope = CalendarScope(22, "Bobur Aliyev", "Asia/Tashkent", "Amir Temur 1"))
        past.book()
        assertThat(tracker.events)
            .containsExactly(CalendarEvents.BookingFailed("past_day", "calendar", isVideo = false, isOnBehalf = true))
    }

    @Test
    fun `a taken range re-reads the day and keeps the form with its message`() {
        val classToTest = opened()
        classToTest.pickPatient(classToTest.state.value.patients!!.first())
        bookStatus = HttpStatusCode.Conflict
        classToTest.book()
        settle { classToTest.state.value.banner != null }
        val s = classToTest.state.value
        assertThat(s.closed).isFalse()
        assertThat(s.banner?.text).isEqualTo(Res.string.bookingRangeUnavailable)
        assertThat(s.banner?.requestId).isEqualTo("req-book")
        assertThat(read).contains("2026-11-06")
    }

    @Test
    fun `the picker lists by name, searches name or id, and drops rows without an id`() {
        val classToTest = opened()
        assertThat(
            classToTest.state.value.patients!!.map {
                it.name
            },
        ).containsExactly("Anna Karimova", "Zarina Usmonova").inOrder()
        classToTest.ui { it.copy(query = "zar") }
        assertThat(classToTest.state.value.shown.map { it.id }).containsExactly(7L)
        classToTest.ui { it.copy(query = "3") }
        assertThat(classToTest.state.value.shown.map { it.id }).containsExactly(3L)
    }

    @Test
    fun `a new start resets the end, back asks once something was picked`() {
        val classToTest = opened()
        classToTest.ui { it.copy(end = it.ends.last()) }
        classToTest.pickStart(classToTest.state.value.starts[1])
        assertThat(classToTest.state.value.minutes).isEqualTo(30)
        classToTest.back()
        assertThat(classToTest.state.value.askDiscard).isTrue()
    }

    @Test
    fun `after a conflict the range is narrowed to what is still free before a retry`() {
        val classToTest = opened()
        classToTest.ui { it.copy(end = it.ends[1]) }
        classToTest.pickPatient(classToTest.state.value.patients!!.first())
        bookStatus = HttpStatusCode.Conflict
        taken = true // 09:30 is booked meanwhile
        classToTest.book()
        settle { classToTest.state.value.banner != null }
        assertThat(classToTest.state.value.minutes).isEqualTo(30)
        assertThat(classToTest.state.value.rangeFree).isTrue()
    }

    @Test
    fun `opening the picker during the prefetch reads the list once`() {
        patientsHold = CompletableDeferred()
        val classToTest = opened(wait = false)
        settle { patientReads == 1 }
        classToTest.openPicker()
        patientsHold.complete(Unit)
        settle { classToTest.state.value.patients != null }
        assertThat(patientReads).isEqualTo(1)
        assertThat(classToTest.state.value.picking).isTrue()
    }

    @Test
    fun `a start taken meanwhile moves back to a free one with a message, an emptied day blocks Book`() {
        val classToTest = opened()
        classToTest.pickStart(classToTest.state.value.starts[1]) // 09:30
        taken = true
        runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 6)), force = true) }
        settle { classToTest.state.value.banner != null }
        val s = classToTest.state.value
        assertThat(s.start.start).isEqualTo(s.slot.start)
        assertThat(s.banner?.text).isEqualTo(Res.string.bookingRangeUnavailable)
        assertThat(s.rangeFree).isTrue()
        // A day read as empty is not "unknown": nothing is free.
        assertThat(s.copy(day = emptyList()).rangeFree).isFalse()
    }

    @Test
    fun `booking from a patient's record starts with that patient chosen`() {
        val slot =
            runBlocking { calendar.day(DayKey(LocalDate(2026, 11, 6))).getOrThrow() }
                .filterIsInstance<CalendarEntry.FreeSlot>().first { it.locationId == 1L }
        val classToTest =
            BookingViewModel(
                slot,
                clock,
                "Check-up",
                calendar,
                AppointmentsRepository { createHttpClient({ null }, engine) },
                PatientsRepository(client = { createHttpClient({ null }, engine) }),
                patient = PatientOption(7, "Zarina Usmonova"),
                services = ServicesRepository { createHttpClient({ null }, engine) },
                plans = TreatmentPlansRepository { createHttpClient({ null }, engine) },
            ).also { created += it }
        assertThat(classToTest.state.value.patient?.id).isEqualTo(7L)
        assertThat(classToTest.state.value.picking).isFalse()
        // Leaving untouched doesn't ask to discard: the patient came with the screen.
        assertThat(classToTest.state.value.dirty).isFalse()
    }

    // D7: the optional service.
    private val staff = CalendarScope(22, "Bobur Aliyev", "Asia/Tashkent", "Amir Temur 1", clinicId = 1)

    private fun withServices(scope: CalendarScope? = null): BookingViewModel =
        opened(scope = scope).also { vm ->
            settle { vm.state.value.services != null }
            vm.pickPatient(vm.state.value.patients!!.first())
        }

    private fun BookingViewModel.bookAndClose() {
        book()
        settle { state.value.closed }
        assertThat(state.value.closed).isTrue()
    }

    @Test
    fun `own calendar reads the doctor's services and prices them for the slot's location`() {
        val classToTest = withServices()
        assertThat(serviceReads).containsExactly("services")
        // The location's row wins over the general one; a service priced only elsewhere and an inactive one are left out.
        assertThat(classToTest.state.value.services).containsExactly(
            BookingService(serviceId = 5, title = "Consultation", priceMinor = 18_000_000, currency = "UZS"),
            BookingService(serviceId = 7, title = "Free check", priceMinor = 0),
        ).inOrder()
    }

    @Test
    fun `a colleague's or a staff booking reads the clinic's plan services for that doctor`() {
        val classToTest = withServices(staff)
        assertThat(serviceReads).containsExactly("plan-services?clinicId=1&doctorIds=22")
        assertThat(classToTest.state.value.services).containsExactly(
            BookingService(catalogItemId = 41, title = "Cleaning", priceMinor = 30_000_000, currency = "UZS"),
            BookingService(serviceId = 9, title = "X-ray", priceMinor = 5_000_000, currency = "UZS"),
        ).inOrder()
        // A colleague's calendar outside a clinic has no list to read: no row.
        val noClinic = opened(scope = CalendarScope(22, "Bobur Aliyev", "Asia/Tashkent", "Amir Temur 1"))
        assertThat(noClinic.state.value.services).isNull()
        assertThat(serviceReads).hasSize(1)
    }

    @Test
    fun `a catalogue row is sent as catalogItemId and a doctor-service row as serviceId, never both`() {
        bookAnswer = """{"id":900,"serviceTitle":"Cleaning"}"""
        val catalogue = withServices(staff)
        catalogue.pickService(catalogue.state.value.services!![0])
        catalogue.bookAndClose()
        assertThat(posted.last()).endsWith(""""resourceDoctorId":22,"catalogItemId":41}""")
        assertThat(posted.last()).doesNotContain("serviceId")
        val own = withServices(staff)
        own.pickService(own.state.value.services!![1])
        own.bookAndClose()
        assertThat(posted.last()).endsWith(""""resourceDoctorId":22,"serviceId":9}""")
        assertThat(posted.last()).doesNotContain("catalogItemId")
    }

    @Test
    fun `a failed services read hides the row and the booking still works`() {
        servicesStatus = HttpStatusCode.InternalServerError
        val classToTest = opened()
        settle { serviceReads.isNotEmpty() }
        assertThat(serviceReads).containsExactly("services")
        classToTest.pickPatient(classToTest.state.value.patients!!.first())
        classToTest.bookAndClose()
        // Checked after the booking, long after the failed read was handled: no row, no error.
        assertThat(classToTest.state.value.services).isNull()
        assertThat(classToTest.state.value.banner).isNull()
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.patientAssignedName)
    }

    @Test
    fun `no service sends the request without serviceId and catalogItemId, as before`() {
        val classToTest = withServices()
        classToTest.bookAndClose()
        assertThat(posted.single()).isEqualTo(
            """{"startAt":"2026-11-06T04:00:00Z","slotMinutes":30,"patientId":3,"isVideo":false,"reason":"Check-up","location":"Main","locationId":1}""",
        )
    }

    @Test
    fun `switching to a video call clears the service and sends none`() {
        val classToTest = withServices()
        classToTest.pickService(classToTest.state.value.services!!.first())
        classToTest.pickVideo(true)
        assertThat(classToTest.state.value.service).isNull()
        classToTest.bookAndClose()
        assertThat(posted.single()).doesNotContain("serviceId")
        // Even a service left in the state is not sent with a video booking.
        val left = withServices()
        left.pickService(left.state.value.services!!.first())
        left.ui { it.copy(video = true) }
        left.bookAndClose()
        assertThat(posted.last()).doesNotContain("serviceId")
        assertThat(tracker.events.filterIsInstance<CalendarEvents.AppointmentBooked>().map { it.withService })
            .containsExactly(false, false)
    }

    @Test
    fun `a service the server refuses shows the booking failure text and stays chosen`() {
        val classToTest = withServices()
        val service = classToTest.state.value.services!!.first()
        classToTest.pickService(service)
        bookStatus = HttpStatusCode.BadRequest
        classToTest.book()
        settle { classToTest.state.value.banner != null }
        assertThat(classToTest.state.value.banner?.text).isEqualTo(Res.string.bookingFailed)
        assertThat(classToTest.state.value.service).isEqualTo(service)
        assertThat(classToTest.state.value.closed).isFalse()
        assertThat((tracker.events.single() as CalendarEvents.BookingFailed).reason).isNotEqualTo("slot_taken")
    }

    @Test
    fun `a chosen service makes the form dirty`() {
        val classToTest = opened()
        settle { classToTest.state.value.services != null }
        assertThat(classToTest.state.value.dirty).isFalse()
        classToTest.pickService(classToTest.state.value.services!!.first())
        assertThat(classToTest.state.value.dirty).isTrue()
        classToTest.back()
        assertThat(classToTest.state.value.askDiscard).isTrue()
    }

    @Test
    fun `the booked event says whether a service was chosen`() {
        bookAnswer = """{"serviceId":5,"serviceTitle":"Consultation"}"""
        val classToTest = withServices()
        classToTest.pickService(classToTest.state.value.services!!.first())
        classToTest.bookAndClose()
        assertThat(tracker.events.single())
            .isEqualTo(CalendarEvents.AppointmentBooked("calendar", false, false, 30, withService = true))
        assertThat(tracker.events.single().properties).containsEntry("with_service", true)
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.patientAssignedName)
    }

    @Test
    fun `a booking with a service whose answer names none warns that the service was not saved, and the booking still counts as made`() {
        bookAnswer = """{"id":900,"status":"CONFIRMED"}"""
        val classToTest = withServices()
        classToTest.pickService(classToTest.state.value.services!!.first())
        classToTest.bookAndClose()
        assertThat(posted.single()).contains(""""serviceId":5""")
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.bookingServiceNotSaved)
        assertThat(ShellNotice.pending.value?.success).isFalse()
        assertThat(tracker.events.single()).isInstanceOf(CalendarEvents.AppointmentBooked::class.java)
        assertThat(read).contains("2026-11-06")
    }

    @Test
    fun `an answer with only a serviceTitle counts as saved`() {
        bookAnswer = """{"id":900,"serviceId":null,"serviceTitle":"Cleaning"}"""
        val classToTest = withServices(staff)
        classToTest.pickService(classToTest.state.value.services!!.first())
        classToTest.bookAndClose()
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.patientAssignedName)
        assertThat(ShellNotice.pending.value?.success).isTrue()
    }

    @Test
    fun `a booking without a service never warns and is sent through book as before`() {
        // An answer that names no service: book() does not read it.
        bookAnswer = """{"id":900}"""
        val classToTest = withServices()
        classToTest.bookAndClose()
        assertThat(posted.single()).doesNotContain("serviceId")
        assertThat(ShellNotice.pending.value?.text).isEqualTo(Res.string.patientAssignedName)
        assertThat(ShellNotice.pending.value?.success).isTrue()
    }

    private companion object {
        const val OWN_SERVICES =
            """[{"id":5,"title":"Consultation","isActive":true,"prices":[{"amountMinor":15000000,"currency":"UZS"},{"amountMinor":18000000,"currency":"UZS","locationId":1}]},
            {"id":6,"title":"Branch only","isActive":true,"prices":[{"amountMinor":9000000,"currency":"UZS","locationId":2}]},
            {"id":7,"title":"Free check","isActive":true,"isFreeConsultation":true},
            {"id":8,"title":"Old","isActive":false,"prices":[{"amountMinor":100,"currency":"UZS"}]}]"""
        const val PLAN_SERVICES =
            """[{"key":"catalog:41","kind":"CLINIC_CATALOG","catalogItemId":41,"title":"Cleaning","defaultPriceMinor":30000000,"currency":"UZS","active":true},
            {"key":"doctor:22:service:9","kind":"DOCTOR_SERVICE","doctorServiceId":9,"title":"X-ray","defaultPriceMinor":5000000,"currency":"UZS","active":true},
            {"key":"catalog:42","kind":"CLINIC_CATALOG","catalogItemId":42,"title":"Retired","defaultPriceMinor":100,"currency":"UZS","active":false},
            {"key":"package:3","kind":"PACKAGE","doctorServiceId":10,"title":"Unknown kind","defaultPriceMinor":100,"currency":"UZS","active":true}]"""
    }
}

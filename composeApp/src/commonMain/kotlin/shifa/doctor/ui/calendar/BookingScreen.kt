package shifa.doctor.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toFailureReason
import shifa.doctor.data.api.toUserMessage
import shifa.doctor.data.appointments.AppointmentsRepository
import shifa.doctor.data.appointments.BookRequest
import shifa.doctor.data.appointments.appointmentsRepository
import shifa.doctor.data.calendar.CalendarCache
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.DayKey
import shifa.doctor.data.calendar.calendarRepository
import shifa.doctor.data.calendar.chainEnds
import shifa.doctor.data.calendar.changed
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.data.model.DoctorService
import shifa.doctor.data.model.PatientOption
import shifa.doctor.data.model.PlanServiceOption
import shifa.doctor.data.patients.PatientsRepository
import shifa.doctor.data.patients.patientsRepository
import shifa.doctor.data.profile.profileRepository
import shifa.doctor.data.services.ServicesRepository
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.events.CalendarEvents
import shifa.doctor.data.treatmentplans.TreatmentPlansRepository
import shifa.doctor.data.treatmentplans.treatmentPlansRepository
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.appointmentBookedFor
import shifa.doctor.generated.resources.assignPatient
import shifa.doctor.generated.resources.book
import shifa.doctor.generated.resources.bookingEndTime
import shifa.doctor.generated.resources.bookingFailed
import shifa.doctor.generated.resources.bookingRangeUnavailable
import shifa.doctor.generated.resources.bookingSameDayPast
import shifa.doctor.generated.resources.bookingService
import shifa.doctor.generated.resources.bookingServiceFree
import shifa.doctor.generated.resources.bookingServiceNone
import shifa.doctor.generated.resources.bookingServiceNotSaved
import shifa.doctor.generated.resources.bookingServicePayInClinic
import shifa.doctor.generated.resources.bookingServicePrice
import shifa.doctor.generated.resources.clinicAddress
import shifa.doctor.generated.resources.defaultVisitReason
import shifa.doctor.generated.resources.durationLabelShort
import shifa.doctor.generated.resources.failedToLoadPatients
import shifa.doctor.generated.resources.financesServiceOption
import shifa.doctor.generated.resources.followUpReasonDefault
import shifa.doctor.generated.resources.ic_alert_circle_16
import shifa.doctor.generated.resources.pastSlotCannotAssign
import shifa.doctor.generated.resources.patientAssignedName
import shifa.doctor.generated.resources.patientNumber
import shifa.doctor.generated.resources.place
import shifa.doctor.generated.resources.pleaseSelectPatient
import shifa.doctor.generated.resources.reason
import shifa.doctor.generated.resources.selected
import shifa.doctor.generated.resources.slotDetails
import shifa.doctor.generated.resources.startTime
import shifa.doctor.generated.resources.time
import shifa.doctor.generated.resources.videoCall
import shifa.doctor.generated.resources.willBeBookedAsVideoCall
import shifa.doctor.generated.resources.willBeBookedAtClinic
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.finances.moneyText
import shifa.doctor.ui.navigation.Notice
import shifa.doctor.ui.navigation.ShellNotice
import shifa.doctor.ui.patients.PatientPickerSheet
import shifa.doctor.ui.patients.matching
import shifa.doctor.ui.profile.BackStep
import shifa.doctor.ui.profile.DiscardChangesSheet
import shifa.doctor.ui.profile.FormExitEffects
import shifa.doctor.ui.profile.ProfileChip
import shifa.doctor.ui.profile.backStep
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.LocalCardOnSurface
import shifa.doctor.ui.widgets.OptionItem
import shifa.doctor.ui.widgets.ShifaBanner
import shifa.doctor.ui.widgets.ShifaBannerType
import shifa.doctor.ui.widgets.ShifaChip
import shifa.doctor.ui.widgets.ShifaDropdown
import shifa.doctor.ui.widgets.ShifaInputField
import shifa.doctor.ui.widgets.ShifaOptionList
import shifa.doctor.ui.widgets.ShifaPrimaryButton
import shifa.doctor.ui.widgets.ShifaSection
import shifa.doctor.ui.widgets.ShifaSettingsItem
import shifa.doctor.ui.widgets.ShifaSheetHost
import shifa.doctor.ui.widgets.ShifaSubHeader
import shifa.doctor.ui.widgets.ShifaTray
import shifa.doctor.utils.PracticeClock
import shifa.doctor.utils.displayDate
import shifa.doctor.utils.displayTime
import shifa.doctor.utils.displayTimeRange
import shifa.doctor.utils.tr
import kotlin.time.Duration.Companion.seconds

/** One row of the service picker (D7). Exactly one of the two ids is set. [priceMinor] 0 = free; a preview only. */
data class BookingService(
    val serviceId: Long? = null,
    val catalogItemId: Long? = null,
    val title: String,
    val priceMinor: Long,
    val currency: String? = null,
)

data class BookingUiState(
    val slot: CalendarEntry.FreeSlot,
    val clock: PracticeClock,
    // Prefilled in the app's language (04/06 §11), sent when the field is left empty.
    val defaultReason: String,
    // Null until the day is read (an empty read day means nothing is free).
    val day: List<CalendarEntry>? = null,
    val start: CalendarEntry.FreeSlot = slot,
    val end: Instant = slot.end,
    val video: Boolean = false,
    // How the booking was opened (Home's Video Call chip: video), so leaving it untouched asks nothing.
    val presetVideo: Boolean = false,
    val reason: String = defaultReason,
    val patient: PatientOption? = null,
    // The patient the screen opened with (from a patient's record): not a change of the doctor's.
    val preset: PatientOption? = null,
    val patientMissing: Boolean = false,
    // The picker: everyone bookable (read once), the search, its error.
    val picking: Boolean = false,
    // The create-patient sheet over the picker (PAT-04), its open stamp; null when closed.
    val creating: Long? = null,
    val patients: List<PatientOption>? = null,
    val patientsError: CodeBanner? = null,
    val query: String = "",
    val saving: Boolean = false,
    val banner: CodeBanner? = null,
    val askDiscard: Boolean = false,
    val closed: Boolean = false,
    val now: Instant = clock.nowInstant(),
    // D7: the services the booking can carry; null = not read, or the read failed (the row stays hidden).
    val services: List<BookingService>? = null,
    val service: BookingService? = null,
    val pickingService: Boolean = false,
) {
    val date: LocalDate get() = clock.local(slot.start).date

    /** Before today in the practice zone: nothing can be booked (today stays bookable, walk-ins included). */
    val pastDay: Boolean get() = date < clock.local(now).date

    /** Start choices: the day's free slots at the tapped slot's location (a booking never changes venue). */
    val starts: List<CalendarEntry.FreeSlot>
        get() = (freeStarts + slot).distinctBy { it.start }.sortedBy { it.start }

    /** The day's free slots at the tapped slot's location, as read. */
    private val freeStarts: List<CalendarEntry.FreeSlot>
        get() = day.orEmpty().filterIsInstance<CalendarEntry.FreeSlot>().filter { it.locationId == slot.locationId }

    /** End choices: the chain of free slots from the start (same location, no gap). */
    val ends: List<Instant> get() =
        chainEnds(
            day.orEmpty(),
            start.start,
            start.locationId,
        ).ifEmpty { listOf(start.end) }

    val minutes: Int get() = (end - start.start).inWholeMinutes.toInt()

    /** The start is in the day's free slots again (it may have been taken meanwhile). */
    val startFree: Boolean
        get() =
            day == null ||
                day.any {
                    it is CalendarEntry.FreeSlot && it.start == start.start && it.locationId == start.locationId
                }

    /** The picked start is free and the chain still reaches the picked end. */
    val rangeFree: Boolean get() = startFree && end in ends

    /**
     * After the day changed: a start taken meanwhile moves to one still free (the tapped slot first) with a banner, so
     * the doctor sees the new time and the selector never strands them; an end the chain no longer reaches goes back to
     * the start's own.
     */
    fun reconciled(): BookingUiState {
        if (!startFree) {
            val free = freeStarts.firstOrNull { it.start == slot.start } ?: freeStarts.firstOrNull() ?: return this
            return copy(start = free, end = free.end, banner = banner ?: CodeBanner(Res.string.bookingRangeUnavailable))
        }
        return if (end in ends) this else copy(end = start.end)
    }

    val dirty: Boolean
        get() =
            patient != preset ||
                video != presetVideo ||
                reason != defaultReason ||
                start.start != slot.start ||
                end != slot.end ||
                service != null

    val shown: List<PatientOption> get() = patients.orEmpty().matching(query)
}

/**
 * CAL-7 (flow 04/06, spec 03 §1.6, §1.10): books a free slot for a patient: the slot from the calendar, the patient from
 * the picker, clinic or video, a start among the day's free slots at that location and an end along the chain, and a
 * reason. `POST /schedule/book` sends the UTC start and the chain's minutes, `locationId` only in person. A 409 / 400
 * means the range was taken: the day is read again and the form stays. Success reads the day, closes and the shell says
 * who was booked.
 */
class BookingViewModel(
    slot: CalendarEntry.FreeSlot,
    clock: PracticeClock,
    defaultReason: String,
    private val calendar: CalendarRepository = calendarRepository,
    private val appointments: AppointmentsRepository = appointmentsRepository,
    private val patients: PatientsRepository = patientsRepository,
    // Booking from a patient's record (PAT-07): already chosen, still changeable.
    patient: PatientOption? = null,
    // Home's Video Call chip (HOME-03): starts as a video call, still changeable.
    video: Boolean = false,
    // Booking on a colleague's behalf (CAL-10): their day, `resourceDoctorId`, the clinic as the venue.
    private val scope: CalendarScope? = null,
    private val services: ServicesRepository = ServicesRepository(),
    private val plans: TreatmentPlansRepository = treatmentPlansRepository,
    private val tracker: Tracker = Tracking,
    // A visit's Book follow-up (flow 05/14): its success says when it is booked.
    private val followUp: Boolean = false,
) : ViewModel() {
    // ponytail: the shell knows the exact entry (Home's agenda vs the calendar, record vs visit); this is what the form
    // can tell from its own arguments.
    private val entry =
        if (patient != null) {
            "patient"
        } else if (video) {
            "home_video"
        } else {
            "calendar"
        }

    private val _state =
        MutableStateFlow(
            BookingUiState(
                slot,
                clock,
                defaultReason,
                patient = patient,
                preset = patient,
                video = video,
                presetVideo = video,
            ),
        )
    val state: StateFlow<BookingUiState> = _state.asStateFlow()

    init {
        // The picker opens instantly when the list is already there (04/06 §6 target).
        if (!_state.value.pastDay) {
            loadPatients()
            loadServices()
        }
    }

    /**
     * D7: the doctor's own services on the own calendar, the clinic's plan services for that doctor on a colleague's or
     * a staff booking; a scope without a clinic has none. A failed read leaves the row hidden: the service is optional.
     */
    private fun loadServices() {
        val scope = scope
        val locationId = _state.value.slot.locationId
        viewModelScope.launch {
            val list =
                when {
                    scope == null ->
                        services.services().map { all ->
                            all.filter { it.isActive }.mapNotNull { it.forBooking(locationId) }
                        }
                    scope.clinicId != null ->
                        plans.planServices(scope.clinicId, listOf(scope.doctorId)).map { rows ->
                            rows.filter { it.active }.mapNotNull { it.forBooking() }
                        }
                    else -> return@launch
                }
            list.onSuccess { l -> _state.update { it.copy(services = l) } }
        }
    }

    fun openServicePicker() {
        if (!_state.value.saving) _state.update { it.copy(pickingService = true) }
    }

    /** Clinic or video; a video booking carries no service (the server refuses a priced one). Locked while saving. */
    fun pickVideo(video: Boolean) {
        if (!_state.value.saving) _state.update { it.copy(video = video, service = it.service.takeUnless { video }) }
    }

    /** Null = "No service". Locked while the request runs, like the place chips. */
    fun pickService(service: BookingService?) {
        if (!_state.value.saving) _state.update { it.copy(service = service, pickingService = false) }
    }

    /** Follows the day in the cache and the clock while the screen is shown (see AppointmentPanelViewModel). */
    suspend fun follow() =
        coroutineScope {
            launch { calendar.state.collect(::onCache) }
            while (true) {
                delay(TICK)
                _state.update { it.copy(now = it.clock.nowInstant()) }
            }
        }

    private fun onCache(cache: CalendarCache) =
        _state.update { s ->
            val day = cache.days[DayKey(s.date, scope?.doctorId)] ?: return@update s
            // The day changed under the form: keep the end only while the chain still reaches it (after a save).
            s.copy(day = day).let { if (it.saving) it else it.reconciled() }
        }

    fun ui(change: (BookingUiState) -> BookingUiState) = _state.update(change)

    fun pickStart(slot: CalendarEntry.FreeSlot) = _state.update { it.copy(start = slot, end = slot.end) }

    fun openPicker() {
        if (_state.value.saving) return
        _state.update { it.copy(picking = true) }
        if (_state.value.patients == null) loadPatients()
    }

    /** A patient made from the picker joins the list and is picked (flow 06/02 §2). */
    fun patientCreated(p: shifa.doctor.data.model.Patient) {
        val option = PatientOption(p.id, p.name, p.photoUrl)
        _state.update {
                s ->
            s.copy(
                creating = null,
                patients =
                    (
                        s.patients.orEmpty().filter {
                            it.id != p.id
                        } + option
                    ).sortedBy { it.name.orEmpty().lowercase() },
            )
        }
        pickPatient(option)
    }

    fun pickPatient(patient: PatientOption) =
        _state.update { it.copy(patient = patient, picking = false, patientMissing = false, query = "") }

    private var patientsLoad: Job? = null

    /** One read at a time: opening the picker during the prefetch waits for it instead of racing it. */
    fun loadPatients() {
        if (patientsLoad?.isActive == true) return
        _state.update { it.copy(patientsError = null) }
        patientsLoad =
            viewModelScope.launch {
                patients.forAssignment().fold(
                    onSuccess = { list -> _state.update { it.copy(patients = list, patientsError = null) } },
                    onFailure = { e ->
                        _state.update {
                            it.copy(
                                patientsError =
                                    CodeBanner(
                                        e.toUserMessage(Res.string.failedToLoadPatients),
                                        requestId = e.requestId,
                                    ),
                            )
                        }
                    },
                )
            }
    }

    fun back() =
        _state.update {
            when (backStep(it.saving, it.askDiscard, it.dirty)) {
                BackStep.Stay -> it
                BackStep.CloseQuestion -> it.copy(askDiscard = false)
                BackStep.Ask -> it.copy(askDiscard = true)
                BackStep.Close -> it.copy(closed = true)
            }
        }

    fun book() {
        // The day may have turned since the last tick: "past" is decided on the clock now.
        _state.update { it.copy(now = it.clock.nowInstant()) }
        val s = _state.value
        if (s.saving) return
        // The day ended while the form was open: the warning replaces the form, nothing is sent.
        if (s.pastDay) return tracker.track(CalendarEvents.BookingFailed("past_day", entry, s.video, scope != null))
        val patient = s.patient
        val id = patient?.id
        if (id == null) return _state.update { it.copy(patientMissing = true) }
        val service = s.service.takeUnless { s.video }
        _state.update { it.copy(saving = true, banner = null) }
        val request =
            BookRequest(
                startAt = s.start.start.toString(),
                slotMinutes = s.minutes,
                patientId = id,
                isVideo = s.video,
                reason = s.reason.trim().ifEmpty { s.defaultReason },
                // Only for older backends; this one labels video and known locations itself (BookingDtos).
                location = if (s.video) VIDEO_LOCATION else s.start.locationLabel ?: scope?.venue ?: CLINIC_LOCATION,
                locationId = s.start.locationId.takeUnless { s.video },
                resourceDoctorId = scope?.doctorId,
                // Never with a video booking (the server refuses a priced one); never a price.
                serviceId = service?.serviceId,
                catalogItemId = service?.catalogItemId,
            )
        viewModelScope.launch {
            // With a service the answer is read: an older backend ignores it and books without a payment.
            val result =
                if (service != null) {
                    appointments.bookWithService(
                        request,
                    )
                } else {
                    appointments.book(request).map { true }
                }
            // Taken or not, the day is read again: a conflict shows why, a lost answer may hide a booking.
            calendar.changed(s.clock, s.date, doctorId = scope?.doctorId)
            result.fold(
                onSuccess = { stored ->
                    tracker.track(
                        CalendarEvents.AppointmentBooked(entry, s.video, scope != null, s.minutes, service != null),
                    )
                    ShellNotice.pending.value =
                        if (!stored) {
                            Notice(Res.string.bookingServiceNotSaved)
                        } else if (followUp) {
                            val at = s.clock.local(s.start.start)
                            Notice(
                                Res.string.appointmentBookedFor,
                                true,
                                listOf(displayDate(at.date), displayTime(at.time)),
                            )
                        } else {
                            Notice(Res.string.patientAssignedName, true, listOf(name(patient)))
                        }
                    _state.update { it.copy(saving = false, closed = true) }
                },
                onFailure = { e ->
                    // With a service a 400 is the service refused (BE-W11): the general text, the service stays chosen.
                    val taken = e is ApiException && (e.status == 409 || e.status == 400 && service == null)
                    tracker.track(
                        CalendarEvents.BookingFailed(
                            if (taken) "slot_taken" else e.toFailureReason(),
                            entry,
                            s.video,
                            scope != null,
                        ),
                    )
                    val text =
                        if (taken) {
                            Res.string.bookingRangeUnavailable
                        } else {
                            e.toUserMessage(
                                Res.string.bookingFailed,
                            )
                        }
                    // The day was read again above: a range that no longer fits is narrowed before a retry.
                    _state.update {
                        it.copy(
                            saving = false,
                            banner = CodeBanner(text, requestId = e.requestId),
                        ).reconciled()
                    }
                },
            )
        }
    }

    private companion object {
        val TICK = 30.seconds
        const val VIDEO_LOCATION = "Video Consultation"
        const val CLINIC_LOCATION = "Clinic Address"

        // The notice is shown later in the shell: the name goes as it is (a nameless patient by number).
        fun name(p: PatientOption) = p.name?.takeIf { it.isNotBlank() } ?: "#${p.id}"

        /**
         * The price the server would snapshot (BE-W11): free = 0; else the row for [locationId], else the general row.
         * A priced service with neither is left out (the server refuses it).
         */
        fun DoctorService.forBooking(locationId: Long?): BookingService? {
            val row = prices.firstOrNull { it.locationId == locationId } ?: prices.firstOrNull { it.locationId == null }
            if (isFreeConsultation) return BookingService(id, null, title, 0, row?.currency)
            return row?.let { BookingService(id, null, title, it.amountMinor, it.currency) }
        }

        /** A catalogue row is sent as `catalogItemId`, a doctor-service row as `serviceId`; any other row is left out. */
        fun PlanServiceOption.forBooking(): BookingService? {
            val catalog = catalogItemId.takeIf { kind == "CLINIC_CATALOG" }
            val service = doctorServiceId.takeIf { kind == "DOCTOR_SERVICE" }
            if (catalog == null && service == null) return null
            return BookingService(service, catalog, title, defaultPriceMinor, currency)
        }
    }
}

@Composable
fun BookingScreen(
    slot: CalendarEntry.FreeSlot,
    opened: Long,
    onClose: () -> Unit,
    patient: PatientOption? = null,
    video: Boolean = false,
    // A colleague's free slot from the clinic doctor schedule (CAL-10).
    scope: CalendarScope? = null,
    // A visit's Book follow-up (flow 05/14): "Follow-up" as the reason, "Appointment booked for …" when done.
    followUp: Boolean = false,
) {
    val defaultReason = tr(if (followUp) Res.string.followUpReasonDefault else Res.string.defaultVisitReason)
    val viewModel =
        viewModel(key = "booking-${slot.start}-${slot.locationId}-${scope?.doctorId}-$opened-$followUp") {
            BookingViewModel(
                slot,
                scope?.let { PracticeClock(it.zone) } ?: PracticeClock(profileRepository.me.value?.profile?.timeZone),
                defaultReason,
                patient = patient,
                video = video,
                scope = scope,
                followUp = followUp,
            )
        }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.follow() }
    FormExitEffects(state.closed, {}, onClose, viewModel::back)
    BookingContent(
        state,
        BookingActions(
            back = viewModel::back,
            ui = viewModel::ui,
            pickStart = viewModel::pickStart,
            openPicker = viewModel::openPicker,
            pickPatient = viewModel::pickPatient,
            patientCreated = viewModel::patientCreated,
            retryPatients = viewModel::loadPatients,
            book = viewModel::book,
            openServicePicker = viewModel::openServicePicker,
            pickService = viewModel::pickService,
            video = viewModel::pickVideo,
        ),
    )
    // The stateful create sheet lives here, not in the stateless content (PAT-04).
    state.creating?.let { opened ->
        shifa.doctor.ui.patients.CreatePatientSheet(opened, viewModel::patientCreated, {
            viewModel.ui { it.copy(creating = null) }
        })
    }
}

class BookingActions(
    val back: () -> Unit = {},
    val ui: ((BookingUiState) -> BookingUiState) -> Unit = {},
    val pickStart: (CalendarEntry.FreeSlot) -> Unit = {},
    val openPicker: () -> Unit = {},
    val pickPatient: (PatientOption) -> Unit = {},
    val patientCreated: (shifa.doctor.data.model.Patient) -> Unit = {},
    val retryPatients: () -> Unit = {},
    val book: () -> Unit = {},
    val openServicePicker: () -> Unit = {},
    val pickService: (BookingService?) -> Unit = {},
    val video: (Boolean) -> Unit = {},
)

@Composable
private fun patientName(p: PatientOption) =
    p.name?.takeIf { it.isNotBlank() } ?: tr(Res.string.patientNumber, p.id.toString())

@Composable
fun BookingContent(
    state: BookingUiState,
    actions: BookingActions,
) {
    Column(Modifier.fillMaxSize().background(ShifaColors.Bg.Canvas).imePadding()) {
        ShifaSubHeader(tr(Res.string.slotDetails), Modifier.statusBarsPadding(), onBack = actions.back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(ShifaSpacing.Inset.Md),
            verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Stack.Md),
        ) {
            codeBanner(state.banner) { actions.ui { it.copy(banner = null) } }?.invoke()
            Summary(state)
            if (state.pastDay) {
                ShifaBanner(
                    tr(Res.string.pastSlotCannotAssign),
                    Res.drawable.ic_alert_circle_16,
                    ShifaBannerType.Warning,
                )
            } else {
                Form(state, actions)
            }
        }
        if (!state.pastDay) {
            Column(
                Modifier.fillMaxWidth().background(
                    ShifaColors.Bg.Surface,
                ).navigationBarsPadding().padding(ShifaSpacing.Inset.Md),
            ) {
                ShifaPrimaryButton(
                    tr(Res.string.book),
                    actions.book,
                    Modifier.fillMaxWidth(),
                    enabled = !state.saving && state.rangeFree,
                    loading = state.saving,
                )
            }
        }
    }
    if (state.picking) PatientPicker(state, actions)
    if (state.pickingService) ServicePicker(state, actions)
    if (state.askDiscard) {
        DiscardChangesSheet(
            onDiscard = { actions.ui { it.copy(askDiscard = false, closed = true) } },
            onKeep = { actions.ui { it.copy(askDiscard = false) } },
        )
    }
}

/** "4 November 2026 · 09:00 – 10:00", the length, and where (the location chip, 04/06 §8 target). */
@Composable
private fun Summary(state: BookingUiState) =
    ShifaSection(null) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShifaSize.S4)) {
            val start = state.clock.local(state.start.start)
            val end = state.clock.local(state.end)
            Text(
                "${longDate(start.date)} · ${displayTimeRange(start.time, end.time)}",
                style = ShifaTextStyles.panelTitle(),
                color = ShifaColors.Text.Primary,
            )
            Text(
                "${tr(Res.string.durationLabelShort)}: ${duration(state.minutes)}",
                style = ShifaTextStyles.metaSmall(),
                color = ShifaColors.Text.Secondary,
            )
            val place = if (state.video) tr(Res.string.videoCall) else state.start.locationLabel
            place?.let {
                ProfileChip(
                    it,
                    if (state.video) ShifaColors.Bg.InfoSubtle else ShifaColors.Bg.SuccessSubtle,
                    ShifaColors.Text.Primary,
                )
            }
        }
    }

@Composable
private fun Form(
    state: BookingUiState,
    actions: BookingActions,
) {
    if (state.start.start < state.now) {
        // Today's slot that has begun: still bookable for a walk-in, but say so (04/06 §13).
        Text(tr(Res.string.bookingSameDayPast), style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Secondary)
    }
    ShifaSection(null) {
        Column(Modifier.fillMaxWidth()) {
            ShifaSettingsItem(
                tr(Res.string.assignPatient),
                actions.openPicker,
                subtitle = state.patient?.let { "${tr(Res.string.selected)}: ${patientName(it)}" },
                divider = false,
            )
            if (state.patientMissing) {
                Text(
                    tr(Res.string.pleaseSelectPatient),
                    style = ShifaTextStyles.metaSmall(),
                    color = ShifaColors.Text.Error,
                )
            }
        }
    }
    ShifaSection(tr(Res.string.place)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
            // A white section: the chips take the canvas fill.
            CompositionLocalProvider(LocalCardOnSurface provides true) {
                Row(horizontalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
                    // Locked while the request runs: it already carries the values shown.
                    ShifaChip(
                        tr(Res.string.clinicAddress),
                        !state.video,
                        { actions.video(false) },
                    )
                    ShifaChip(
                        tr(Res.string.videoCall),
                        state.video,
                        { actions.video(true) },
                    )
                }
            }
            Text(
                tr(if (state.video) Res.string.willBeBookedAsVideoCall else Res.string.willBeBookedAtClinic),
                style = ShifaTextStyles.metaSmall(),
                color = ShifaColors.Text.Secondary,
            )
        }
    }
    if (!state.video && !state.services.isNullOrEmpty()) ServiceCard(state, actions)
    TimeCard(state, actions)
    ShifaInputField(
        state.reason,
        { v -> actions.ui { it.copy(reason = v) } },
        tr(Res.string.reason),
        Modifier.fillMaxWidth(),
        enabled = !state.saving,
    )
}

/** D7: the optional service; its price is a preview, the server snapshots its own. */
@Composable
private fun ServiceCard(
    state: BookingUiState,
    actions: BookingActions,
) = ShifaSection(null) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShifaSize.S4)) {
        val service = state.service
        ShifaSettingsItem(
            tr(Res.string.bookingService),
            actions.openServicePicker,
            subtitle = service?.title ?: tr(Res.string.bookingServiceNone),
            divider = false,
        )
        if (service != null) {
            Text(
                tr(Res.string.bookingServicePrice, moneyText(service.priceMinor, service.currency)),
                style = ShifaTextStyles.dialogBody(),
                color = ShifaColors.Text.Primary,
            )
            Text(
                tr(if (service.priceMinor > 0) Res.string.bookingServicePayInClinic else Res.string.bookingServiceFree),
                style = ShifaTextStyles.metaSmall(),
                color = ShifaColors.Text.Secondary,
            )
        }
    }
}

@Composable
private fun ServicePicker(
    state: BookingUiState,
    actions: BookingActions,
) = ShifaSheetHost({ actions.ui { it.copy(pickingService = false) } }) { ServicePickerTray(state, actions) }

/** "No service" first, then "{title} · {price}". Drawn without its host in previews. */
@Composable
internal fun ServicePickerTray(
    state: BookingUiState,
    actions: BookingActions,
) {
    val list = state.services.orEmpty()
    ShifaTray(tr(Res.string.bookingService), { actions.ui { it.copy(pickingService = false) } }) {
        val items =
            listOf(OptionItem(tr(Res.string.bookingServiceNone), selected = state.service == null)) +
                list.map {
                    OptionItem(
                        tr(Res.string.financesServiceOption, it.title, moneyText(it.priceMinor, it.currency)),
                        selected = it == state.service,
                    )
                }
        ShifaOptionList(
            items,
            { i -> actions.pickService(list.getOrNull(i - 1)) },
            Modifier.heightIn(max = ShifaSize.S320).verticalScroll(rememberScrollState()),
            role = Role.RadioButton,
        )
    }
}

@Composable
private fun TimeCard(
    state: BookingUiState,
    actions: BookingActions,
) = ShifaSection(tr(Res.string.time)) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
        val starts = state.starts
        val ends = state.ends
        var menu by remember { mutableStateOf<String?>(null) }

        fun label(at: Instant) = displayTime(state.clock.local(at).time)
        // Only a real choice gets a dropdown (04/06 §6): one start or one end is just the slot.
        if (starts.size > 1) {
            ShifaDropdown(
                tr(Res.string.startTime),
                starts.map { label(it.start) },
                label(state.start.start),
                onSelect = { i ->
                    actions.pickStart(starts[i])
                    menu = null
                },
                expanded = menu == START,
                onExpandedChange = { menu = if (it && !state.saving) START else null },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (ends.size > 1) {
            ShifaDropdown(
                tr(Res.string.bookingEndTime),
                ends.map { "${label(it)} · ${duration((it - state.start.start).inWholeMinutes.toInt())}" },
                "${label(state.end)} · ${duration(state.minutes)}",
                onSelect = { i ->
                    actions.ui { it.copy(end = ends[i]) }
                    menu = null
                },
                expanded = menu == END,
                onExpandedChange = { menu = if (it && !state.saving) END else null },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (starts.size <= 1 && ends.size <= 1) {
            Text(
                "${label(state.start.start)} – ${label(state.end)}",
                style = ShifaTextStyles.dialogBody(),
                color = ShifaColors.Text.Primary,
            )
        }
    }
}

private const val START = "start"
private const val END = "end"

/** Flow 04/06 §3b: the shared picker, with "New patient" (PAT-04) opening its sheet over it. */
@Composable
private fun PatientPicker(
    state: BookingUiState,
    actions: BookingActions,
) = PatientPickerSheet(
    tr(Res.string.assignPatient),
    state.patients?.let { state.shown },
    state.patientsError,
    state.query,
    { q -> actions.ui { it.copy(query = q) } },
    actions.pickPatient,
    actions.retryPatients,
    { actions.ui { it.copy(picking = false) } },
    onNew = { actions.ui { it.copy(creating = shifa.doctor.utils.currentInstant().toEpochMilliseconds()) } },
)

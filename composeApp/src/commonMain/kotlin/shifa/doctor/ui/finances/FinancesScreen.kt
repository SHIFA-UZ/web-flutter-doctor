package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.calendarRepository
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.clinics.ClinicsState
import shifa.doctor.data.clinics.clinicsRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.finance.financesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.profile.ProfileRepository
import shifa.doctor.data.profile.profileRepository
import shifa.doctor.data.tracking.TrackScreen
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.appointmentGone
import shifa.doctor.generated.resources.financesBackToHome
import shifa.doctor.generated.resources.financesNoAccessBody
import shifa.doctor.generated.resources.financesNoAccessTitle
import shifa.doctor.generated.resources.financesSubtitle
import shifa.doctor.generated.resources.financesTabApprovals
import shifa.doctor.generated.resources.financesTabInsights
import shifa.doctor.generated.resources.history
import shifa.doctor.generated.resources.ic_lock_18
import shifa.doctor.generated.resources.navFinances
import shifa.doctor.ui.calendar.CalendarScope
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.widgets.EmptyState
import shifa.doctor.ui.widgets.LocalWideLayout
import shifa.doctor.ui.widgets.ShifaListSkeleton
import shifa.doctor.ui.widgets.ShifaPageToolbar
import shifa.doctor.ui.widgets.ShifaSecondaryButton
import shifa.doctor.ui.widgets.TabItem
import shifa.doctor.ui.widgets.TrackScreenView
import shifa.doctor.ui.widgets.UnderlineTabs
import shifa.doctor.utils.tr

/** The page's three tabs (Revenue, payouts and export are out of this version). */
enum class FinancesTab { Insights, Approvals, History }

/** Where a link into Finances leads; [clinicId] is the clinic the link belongs to (null: the user's finance clinic). */
sealed interface FinancesTarget {
    val clinicId: Long?

    data class Approval(
        val appointmentId: Long,
        override val clinicId: Long? = null,
    ) : FinancesTarget

    data class Payment(
        val ref: String,
        override val clinicId: Long? = null,
    ) : FinancesTarget
}

/** Set from outside Finances (the appointment panel, a web address); the shell opens the tab, the page takes it. */
object FinancesFocus {
    val pending = MutableStateFlow<FinancesTarget?>(null)
}

/** What the tabs may ask of the page. */
class FinancesHost(
    val noAccess: () -> Unit = {}, // a 403: show the no-access state
    val openPayment: (String) -> Unit = {}, // History, focused on this reference
    // id, start, doctorId, doctorName
    val openAppointment: (Long, Instant?, Long?, String?) -> Unit = { _, _, _, _ -> },
    // A tab took this link (a payment reference or an appointment id): the page forgets it, so the same link works again.
    val focusTaken: (Any) -> Unit = {},
)

@Stable
data class FinancesUiState(
    val known: Boolean = false, // me/clinics has answered
    val clinic: MyClinic? = null, // the clinic the page shows
    val forbidden: Boolean = false, // a 403 arrived
    val tab: FinancesTab = FinancesTab.Approvals,
    val approvalsCount: Long = 0, // of the page's clinic (the shell's badge can be another clinic's)
    val focusAppointmentId: Long? = null,
    val focusRef: String? = null,
    val opening: Long? = null, // the appointment being looked up to open (its row is dimmed)
    val banner: CodeBanner? = null,
    // The first tab is known (the first count answered or failed, a tap, a link): until then the page shows its
    // skeleton, so it never shows Approvals and then jumps to Insights.
    val tabReady: Boolean = false,
) {
    val noAccess: Boolean get() = forbidden || (known && clinic == null)
}

/**
 * The Finances page (DOC-2): which clinic it shows, its tab, the Approvals count of that clinic, links in, and the
 * no-access state. Visibility is the server's `canAccessFinances` only (any account type); the tabs are their own
 * screens. A link that names a clinic opens that clinic, or no access when it gives none, until the next link.
 */
class FinancesViewModel(
    private val clinics: ClinicsRepository = clinicsRepository,
    private val finances: FinancesRepository = financesRepository,
    private val calendar: CalendarRepository = calendarRepository,
    private val profile: ProfileRepository = profileRepository,
    private val tracker: Tracker = Tracking,
) : ViewModel() {
    private val _state = MutableStateFlow(FinancesUiState())
    val state: StateFlow<FinancesUiState> = _state.asStateFlow()

    // The clinic the last link named; null follows the user's finance clinic.
    private var linked: Long? = null

    // The first tab is chosen once, by the first count (or by a tap or a link before it).
    private var tabDecided = false
    private var countRead: Job? = null

    // How many 403s arrived: a count read that started before the last one can't end that no-access state.
    private var denials = 0

    init {
        viewModelScope.launch { clinics.state.collect { apply(it) } }
        viewModelScope.launch { FinancesFocus.pending.filterNotNull().collect(::focus) }
        // A count after a write never picks the tab: switching away would drop an open confirm sheet and its upload.
        viewModelScope.launch {
            finances.changed.drop(1).collect {
                tabDecided = true
                readCount()
            }
        }
    }

    /** [s]'s clinic for the page; [fromLink]: a link set the focus, else another clinic drops it (never asked there). */
    private fun apply(
        s: ClinicsState,
        fromLink: Boolean = false,
    ) {
        if (!s.known) return
        val id = linked
        val clinic =
            if (id == null) s.financeClinic else s.clinics.firstOrNull { it.clinicId == id && it.canAccessFinances }
        val before = _state.value
        val same = clinic?.clinicId == before.clinic?.clinicId
        _state.update {
            it.copy(
                known = true,
                clinic = clinic,
                forbidden = it.forbidden && same,
                approvalsCount = if (same) it.approvalsCount else 0,
                // A link that came before the clinics were known keeps its focus too.
                focusAppointmentId = it.focusAppointmentId.takeIf { same || fromLink || !before.known },
                focusRef = it.focusRef.takeIf { same || fromLink || !before.known },
            )
        }
        if (!before.noAccess && _state.value.noAccess) tracker.track(FinancesEvents.NoAccessShown("role"))
        if (!same || !before.known) readCount()
    }

    private fun focus(target: FinancesTarget) {
        FinancesFocus.pending.value = null
        linked = target.clinicId
        tabDecided = true
        _state.update {
            when (target) {
                is FinancesTarget.Approval ->
                    it.copy(tab = FinancesTab.Approvals, focusAppointmentId = target.appointmentId, focusRef = null)
                is FinancesTarget.Payment ->
                    it.copy(tab = FinancesTab.History, focusRef = target.ref, focusAppointmentId = null)
            }.copy(tabReady = true)
        }
        tracker.track(FinancesEvents.TabSelected(_state.value.tab.key, "link"))
        apply(clinics.state.value, fromLink = true)
    }

    /**
     * The page's own Approvals count (the tab's number), for the clinic it shows; a failure keeps the last one, a 403
     * is the no-access state (section 3), and an answer ends an earlier no-access state (access is back).
     */
    private fun readCount() {
        val id = _state.value.clinic?.clinicId ?: return
        val deniedBefore = denials
        countRead?.cancel()
        countRead =
            viewModelScope.launch {
                val result = finances.approvalsCount(id)
                if ((result.exceptionOrNull() as? ApiException)?.status == 403) return@launch noAccess()
                val count = result.getOrNull()
                _state.update {
                    if (it.clinic?.clinicId != id) return@update it
                    val first =
                        when {
                            tabDecided || count == null -> it.tab
                            count > 0 -> FinancesTab.Approvals
                            else -> FinancesTab.Insights
                        }
                    it.copy(
                        approvalsCount = count ?: it.approvalsCount,
                        tab = first,
                        tabReady = true,
                        forbidden = it.forbidden && (count == null || denials != deniedBefore),
                    )
                }
                if (count != null) tabDecided = true
            }
    }

    fun selectTab(tab: FinancesTab) {
        tabDecided = true
        _state.update { it.copy(tab = tab) }
        tracker.track(FinancesEvents.TabSelected(tab.key, "tap"))
    }

    /** A tab's "View in History": History focused on [ref]. */
    fun openPayment(ref: String) {
        tabDecided = true
        _state.update { it.copy(tab = FinancesTab.History, focusRef = ref) }
        tracker.track(FinancesEvents.TabSelected(FinancesTab.History.key, "link"))
    }

    /** A 403 from any finance route: the no-access state, and the clinics read again (the role may have changed). */
    fun noAccess() {
        if (!_state.value.noAccess) tracker.track(FinancesEvents.NoAccessShown("forbidden"))
        denials++
        _state.update { it.copy(forbidden = true) }
        viewModelScope.launch { clinics.mine() }
    }

    /** The page is shown again: without access it asks again (a role change works without a restart). */
    fun reopened() {
        if (!_state.value.noAccess) return
        readCount()
        viewModelScope.launch { clinics.mine() }
    }

    /** A visit of a tab as its calendar row ([findAppointment]); [found] opens it, else the banner says it's gone. */
    fun openAppointment(
        appointmentId: Long,
        start: Instant?,
        doctorId: Long?,
        doctorName: String?,
        found: (CalendarEntry.Appointment, CalendarScope?) -> Unit,
    ) {
        val clinic = _state.value.clinic ?: return
        if (_state.value.opening != null) return
        _state.update { it.copy(opening = appointmentId, banner = null) }
        viewModelScope.launch {
            val me = profile.me.value?.profile
            val hit =
                findAppointment(calendar, clinic, me?.id, me?.timeZone, appointmentId, start, doctorId, doctorName)
            _state.update {
                it.copy(opening = null, banner = if (hit == null) CodeBanner(Res.string.appointmentGone) else null)
            }
            // The page moved on (another clinic) while looking: nothing opens.
            if (_state.value.clinic?.clinicId == clinic.clinicId) hit?.let { (entry, scope) -> found(entry, scope) }
        }
    }

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    /** A tab took [target] (a reference or an appointment id). Forgotten here, the same link focuses again later; a newer link stays. */
    fun focusTaken(target: Any) =
        _state.update {
            it.copy(
                focusRef = it.focusRef.takeIf { ref -> ref != target },
                focusAppointmentId = it.focusAppointmentId.takeIf { id -> id != target },
            )
        }
}

private val FinancesTab.key: String get() = name.lowercase()

internal val FinancesTab.trackScreen: TrackScreen
    get() =
        when (this) {
            FinancesTab.Insights -> TrackScreen.FinancesInsights
            FinancesTab.Approvals -> TrackScreen.FinancesApprovals
            FinancesTab.History -> TrackScreen.FinancesHistory
        }

/**
 * The Finances tab's root. [home] is the account's home tab (the no-access state's button); [openAppointment] pushes
 * the appointment panel over the page.
 */
@Composable
fun FinancesScreen(
    home: () -> Unit,
    openAppointment: (CalendarEntry.Appointment, CalendarScope?) -> Unit,
    viewModel: FinancesViewModel = viewModel { FinancesViewModel() },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val open by rememberUpdatedState(openAppointment)
    // A lookup that ends after the page left the screen opens nothing over another tab.
    val shown = remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { shown.value = false } }
    val host =
        remember(viewModel) {
            FinancesHost(
                noAccess = viewModel::noAccess,
                openPayment = viewModel::openPayment,
                focusTaken = viewModel::focusTaken,
                openAppointment = { id, start, doctorId, name ->
                    viewModel.openAppointment(id, start, doctorId, name) { e, s -> if (shown.value) open(e, s) }
                },
            )
        }
    LaunchedEffect(viewModel) { viewModel.reopened() }
    // Only a tab that is shown: before the first count the page is a skeleton.
    if (state.known && state.tabReady && !state.noAccess) TrackScreenView(state.tab.trackScreen)
    FinancesScreenContent(state, viewModel::selectTab, home, viewModel::dismissBanner) { tab ->
        val clinic = state.clinic ?: return@FinancesScreenContent
        when (tab) {
            FinancesTab.Insights -> InsightsTab(clinic, host)
            FinancesTab.Approvals -> ApprovalsTab(clinic, state.focusAppointmentId, host, state.opening)
            FinancesTab.History -> HistoryTab(clinic, state.focusRef, host, state.opening)
        }
    }
}

/** Stateless: header, the no-access state or a skeleton, else the tab strip over the selected tab's [body]. */
@Composable
internal fun FinancesScreenContent(
    state: FinancesUiState,
    onTab: (FinancesTab) -> Unit,
    home: () -> Unit,
    dismissBanner: () -> Unit,
    body: @Composable (FinancesTab) -> Unit, // the selected tab's content
) {
    val wide = LocalWideLayout.current
    Column(
        Modifier
            .fillMaxSize()
            .background(ShifaColors.Bg.Canvas)
            .statusBarsPadding()
            .padding(
                start = if (wide) ShifaSpacing.Inset.Lg else ShifaSpacing.Inset.Md,
                end = if (wide) ShifaSpacing.Inset.Lg else ShifaSpacing.Inset.Md,
                top = if (wide) ShifaSpacing.Inset.Lg else ShifaSize.S16,
            ),
        verticalArrangement = Arrangement.spacedBy(ShifaSize.S12),
    ) {
        ShifaPageToolbar(
            tr(Res.string.navFinances),
            subtitle = state.clinic?.takeIf { !state.noAccess }?.let { tr(Res.string.financesSubtitle, it.name) },
        )
        codeBanner(state.banner, dismissBanner)?.invoke()
        when {
            state.noAccess ->
                EmptyState(
                    tr(Res.string.financesNoAccessTitle),
                    Res.drawable.ic_lock_18,
                    body = tr(Res.string.financesNoAccessBody),
                ) { ShifaSecondaryButton(tr(Res.string.financesBackToHome), home) }
            !state.known || !state.tabReady -> ShifaListSkeleton(count = 3)
            else -> {
                val tabs = FinancesTab.entries
                UnderlineTabs(
                    tabs.map {
                        when (it) {
                            FinancesTab.Insights -> TabItem(tr(Res.string.financesTabInsights))
                            FinancesTab.Approvals ->
                                TabItem(
                                    tr(Res.string.financesTabApprovals),
                                    state.approvalsCount.toInt().takeIf { n -> n > 0 },
                                )
                            FinancesTab.History -> TabItem(tr(Res.string.history))
                        }
                    },
                    tabs.indexOf(state.tab),
                    { onTab(tabs[it]) },
                )
                Box(Modifier.weight(1f)) { body(state.tab) }
            }
        }
    }
}

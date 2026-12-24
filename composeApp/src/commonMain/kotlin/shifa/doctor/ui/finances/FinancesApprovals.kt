package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import shifa.doctor.data.api.endpointMissing
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toUserMessage
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.finance.financesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.ApprovalCounts
import shifa.doctor.data.model.ApprovalGroup
import shifa.doctor.data.model.ApprovalRow
import shifa.doctor.data.model.Approvals
import shifa.doctor.data.model.ConfirmedRow
import shifa.doctor.data.model.CurrencyTotal
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.model.PaymentConfirmed
import shifa.doctor.data.model.patientDisplayId
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.all
import shifa.doctor.generated.resources.clearFilters
import shifa.doctor.generated.resources.clinicFinanceInstallFilterOverdue
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.generated.resources.clinicFinanceLoadMore
import shifa.doctor.generated.resources.dismiss
import shifa.doctor.generated.resources.doctor
import shifa.doctor.generated.resources.financesAllDoctors
import shifa.doctor.generated.resources.financesAllServices
import shifa.doctor.generated.resources.financesApprovalsEmptyBody
import shifa.doctor.generated.resources.financesApprovalsEmptyTitle
import shifa.doctor.generated.resources.financesApprovalsFocus
import shifa.doctor.generated.resources.financesApprovalsNoMatchBody
import shifa.doctor.generated.resources.financesApprovalsNoMatchTitle
import shifa.doctor.generated.resources.financesApprovalsSearchHint
import shifa.doctor.generated.resources.financesApprovalsTruncated
import shifa.doctor.generated.resources.financesChipCount
import shifa.doctor.generated.resources.financesClearHighlight
import shifa.doctor.generated.resources.financesColAction
import shifa.doctor.generated.resources.financesColAppointment
import shifa.doctor.generated.resources.financesColPayment
import shifa.doctor.generated.resources.financesColPrice
import shifa.doctor.generated.resources.financesConfirmTitle
import shifa.doctor.generated.resources.financesConfirmed
import shifa.doctor.generated.resources.financesConfirmedNoRef
import shifa.doctor.generated.resources.financesConfirmedRow
import shifa.doctor.generated.resources.financesConfirmedToday
import shifa.doctor.generated.resources.financesDoctorToApprove
import shifa.doctor.generated.resources.financesGroupMeta
import shifa.doctor.generated.resources.financesHintTooEarly
import shifa.doctor.generated.resources.financesHintVisitEnded
import shifa.doctor.generated.resources.financesNotCollected
import shifa.doctor.generated.resources.financesNotCollectedDone
import shifa.doctor.generated.resources.financesPaymentConfirmedRef
import shifa.doctor.generated.resources.financesReceiptNotUploaded
import shifa.doctor.generated.resources.financesServiceLabel
import shifa.doctor.generated.resources.financesTomorrow
import shifa.doctor.generated.resources.financesViewInHistory
import shifa.doctor.generated.resources.ic_alert_circle_16
import shifa.doctor.generated.resources.ic_check_circle_16
import shifa.doctor.generated.resources.ic_more_v_16
import shifa.doctor.generated.resources.ic_wallet_22
import shifa.doctor.generated.resources.ic_x_16
import shifa.doctor.generated.resources.loading
import shifa.doctor.generated.resources.moreActions
import shifa.doctor.generated.resources.patient
import shifa.doctor.generated.resources.retry
import shifa.doctor.generated.resources.today
import shifa.doctor.generated.resources.upcoming
import shifa.doctor.ui.calendar.longDate
import shifa.doctor.ui.calendar.unverifiedPayments
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.theme.ShifaBreakpoint
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.DISABLED_ALPHA
import shifa.doctor.ui.widgets.DataTable
import shifa.doctor.ui.widgets.DataTableCard
import shifa.doctor.ui.widgets.DataTableSkeleton
import shifa.doctor.ui.widgets.EmptyState
import shifa.doctor.ui.widgets.LocalWideLayout
import shifa.doctor.ui.widgets.OptionItem
import shifa.doctor.ui.widgets.ShifaBanner
import shifa.doctor.ui.widgets.ShifaBannerType
import shifa.doctor.ui.widgets.ShifaButtonSize
import shifa.doctor.ui.widgets.ShifaChip
import shifa.doctor.ui.widgets.ShifaDropdown
import shifa.doctor.ui.widgets.ShifaIconButton
import shifa.doctor.ui.widgets.ShifaIconButtonVariant
import shifa.doctor.ui.widgets.ShifaLink
import shifa.doctor.ui.widgets.ShifaLoadError
import shifa.doctor.ui.widgets.ShifaOptionList
import shifa.doctor.ui.widgets.ShifaPrimaryButton
import shifa.doctor.ui.widgets.ShifaPullToRefreshBox
import shifa.doctor.ui.widgets.ShifaSearchField
import shifa.doctor.ui.widgets.ShifaSecondaryButton
import shifa.doctor.ui.widgets.ShifaSheetHost
import shifa.doctor.ui.widgets.ShifaTray
import shifa.doctor.ui.widgets.StatusBadge
import shifa.doctor.ui.widgets.StatusTone
import shifa.doctor.ui.widgets.TableColumn
import shifa.doctor.ui.widgets.rememberRootListState
import shifa.doctor.utils.PracticeClock
import shifa.doctor.utils.displayDate
import shifa.doctor.utils.displayTime
import shifa.doctor.utils.displayTimeRange
import shifa.doctor.utils.tr
import shifa.doctor.utils.trPlural

// The Approvals tab (DOC-3, exec/doctor-app.md section 4.4): visits paid at the clinic that wait for "Confirm payment".
// Every count, sum, group, bucket and `canConfirm` comes from the server; the app adds nothing up.

enum class ApprovalFilter(
    val wire: String,
) {
    All("ALL"),
    Today("TODAY"),
    Upcoming("UPCOMING"),
    Overdue("OVERDUE"),
}

@Stable
data class ApprovalsUiState(
    val zone: String?, // the answer's timeZone, else the clinic's
    val rows: List<ApprovalRow>? = null, // null: not read yet
    val groups: List<ApprovalGroup> = emptyList(),
    val counts: ApprovalCounts = ApprovalCounts(),
    val count: Long = 0, // the filtered set
    val totals: List<CurrencyTotal> = emptyList(), // the filtered set
    val doctors: List<FinanceOption> = emptyList(),
    val services: List<String> = emptyList(),
    val confirmedToday: List<ConfirmedRow> = emptyList(),
    val confirmedTodayCount: Long = 0,
    val confirmedTodayTotals: List<CurrencyTotal> = emptyList(),
    val truncated: Boolean = false,
    val filter: ApprovalFilter = ApprovalFilter.All,
    val query: String = "",
    val doctorId: Long? = null,
    val service: String? = null,
    val page: Int = 0,
    val last: Boolean = true,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: CodeBanner? = null,
    val moreFailed: Boolean = false, // [error] is a failed "Load more": shown at the end, where its retry is
    val unavailable: Boolean = false,
    val forbidden: Boolean = false, // a 403: the page shows the no-access state
    val focusId: Long? = null,
    val menuFor: Long? = null, // the row whose "more" menu is open
    val confirming: ConfirmTarget? = null,
    val notCollecting: ConfirmTarget? = null,
    val success: CodeBanner? = null,
    val successRef: String? = null,
    val receiptWarning: Boolean = false,
    val alreadyPaid: Boolean = false, // 409 PAYMENT_ALREADY_CONFIRMED: a warning, not a success
    val alreadyPaidRef: String? = null,
    val unverified: Set<Long> = emptySet(), // visits whose confirm had an unknown outcome; emptied by a successful read
) {
    val filtered: Boolean get() = query.isNotBlank() || doctorId != null || service != null

    /**
     * Whether [row]'s money actions are on: the server allows it, its currency is known, no outcome is unknown, here or
     * in the appointment panel or the visit screen ([unverifiedPayments]).
     */
    fun actionable(row: ApprovalRow): Boolean =
        row.canConfirm && row.currency != null && row.appointmentId !in unverified &&
            row.appointmentId !in unverifiedPayments
}

/**
 * The loaded rows under the answer's groups, in the server's order: the one `OVERDUE` group takes every overdue row,
 * any other group the rows of its clinic day. A group none of whose rows is loaded yet is left out ("Load more").
 */
internal fun groupRows(
    groups: List<ApprovalGroup>,
    rows: List<ApprovalRow>,
): List<Pair<ApprovalGroup, List<ApprovalRow>>> =
    groups
        .map { g ->
            g to
                rows.filter {
                    if (g.bucket == OVERDUE) {
                        it.bucket == OVERDUE
                    } else {
                        it.bucket != OVERDUE && it.clinicDay == g.clinicDay
                    }
                }
        }.filter { it.second.isNotEmpty() }

private const val OVERDUE = "OVERDUE"
private const val SEARCH_PAUSE_MS = 400L

class ApprovalsViewModel(
    private val clinic: MyClinic,
    focusAppointmentId: Long?,
    private val repo: FinancesRepository = financesRepository,
    private val tracker: Tracker = Tracking,
) : ViewModel() {
    private val _state = MutableStateFlow(ApprovalsUiState(zone = clinic.timeZone, focusId = focusAppointmentId))
    val state: StateFlow<ApprovalsUiState> = _state.asStateFlow()

    // One read at a time: a newer page-0 read cancels an older one (and a "Load more").
    private var read: Job? = null
    private var typing: Job? = null

    // The focus the page last asked for (a link into Approvals).
    private var linked = focusAppointmentId

    // The change count when this page's own success banner was set: a later change (a confirm in the appointment
    // panel, a refund) makes the banner and its receipt warning stale.
    private var bannerChange = repo.changed.value

    init {
        load()
        // A confirm, a mark or a closed sheet anywhere: page 0 again, without a banner a newer change made stale.
        viewModelScope.launch {
            repo.changed.drop(1).collect { n ->
                if (n > bannerChange) {
                    _state.update { it.copy(success = null, successRef = null, receiptWarning = false) }
                }
                load()
            }
        }
    }

    /**
     * Page 0 with the current filters. Its success clears the visits that were unverified when it started, here and
     * for the appointment panel and the visit screen.
     */
    fun load() {
        read?.cancel()
        _state.update { it.copy(loading = true, loadingMore = false, forbidden = false) }
        val s = _state.value
        val checking = s.unverified + unverifiedPayments
        read =
            viewModelScope.launch {
                repo.approvals(clinic.clinicId, s.filter.wire, s.query.trim(), s.doctorId, s.service, 0).fold(
                    { a ->
                        a.liftShared(checking)
                        _state.update {
                            it.applied(a).copy(
                                rows = a.rows,
                                page = 0,
                                unverified = it.unverified - checking,
                                // Not on page 0: confirmed meanwhile, so no note.
                                focusId = it.focusId?.takeIf { id -> a.rows.any { r -> r.appointmentId == id } },
                            )
                        }
                    },
                    ::failed,
                )
            }
    }

    /** The next page, only on top of rows that the current filters read (not after a failed or pending change). */
    fun more() {
        val s = _state.value
        // A failed "Load more" may be tried again; any other error waits for page 0 (Retry).
        if (s.last || s.rows == null || s.loading || (s.error != null && !s.moreFailed)) return
        if (read?.isActive == true) return
        if (typing?.isActive == true) return
        _state.update { it.copy(loadingMore = true) }
        val checking = unverifiedPayments.toSet()
        read =
            viewModelScope.launch {
                val next = s.page + 1
                repo.approvals(clinic.clinicId, s.filter.wire, s.query.trim(), s.doctorId, s.service, next).fold(
                    { a ->
                        a.liftShared(checking)
                        _state.update {
                            // ponytail: offset paging; a visit that moved across the page edge meanwhile can be
                            // skipped (the next reload shows it). A repeated one is dropped here.
                            val seen = it.rows.orEmpty().map { r -> r.appointmentId }.toSet()
                            it.applied(a).copy(
                                rows = it.rows.orEmpty() + a.rows.filter { r -> r.appointmentId !in seen },
                                page = next,
                            )
                        }
                    },
                    { e -> failed(e, more = true) },
                )
            }
    }

    // Shared locks lift only for visits a fresh answer shows: still waiting, or confirmed today.
    private fun Approvals.liftShared(checking: Set<Long>) {
        val shown = rows.map { it.appointmentId } + confirmedToday.mapNotNull { it.appointmentId }
        unverifiedPayments -= checking.filter { it in shown }
    }

    private fun ApprovalsUiState.applied(a: Approvals) =
        copy(
            zone = a.timeZone ?: clinic.timeZone,
            groups = a.groups,
            counts = a.counts,
            count = a.count,
            totals = a.totals,
            doctors = a.doctors,
            services = a.services,
            confirmedToday = a.confirmedToday,
            confirmedTodayCount = a.confirmedTodayCount,
            confirmedTodayTotals = a.confirmedTodayTotals,
            truncated = a.truncated,
            last = a.last,
            loading = false,
            loadingMore = false,
            error = null,
            moreFailed = false,
            unavailable = false,
        )

    // A failed read keeps the rows (and the unverified visits); the error says why, with Retry.
    private fun failed(
        e: Throwable,
        more: Boolean = false,
    ) = _state.update {
        when {
            // No rows kept: shown again later, the page must not show them before the next read answers.
            (e as? ApiException)?.status == 403 ->
                it.copy(loading = false, loadingMore = false, forbidden = true, rows = null)
            e.endpointMissing ->
                it.copy(loading = false, loadingMore = false, unavailable = true, error = null, focusId = null)
            else ->
                it.copy(
                    loading = false,
                    loadingMore = false,
                    unavailable = false, // the route answers now; this failure is a real one
                    moreFailed = more,
                    error =
                        CodeBanner(
                            e.toUserMessage(Res.string.clinicFinanceLoadFailed),
                            requestId = e.requestId,
                        ),
                )
        }
    }

    // A filter change starts over on page 0 and drops the focus. Locked while a read runs (section 3: the chips are
    // off during a reload; section 5 rule 13: the setter returns).
    private fun refilter(change: (ApprovalsUiState) -> ApprovalsUiState) {
        if (_state.value.loading || _state.value.loadingMore) return
        typing?.cancel()
        _state.update { change(it).copy(focusId = null) }
        tracked()
        load()
    }

    private fun tracked() =
        _state.value.let {
            tracker.track(
                FinancesEvents.ApprovalsFiltered(
                    it.filter.wire.lowercase(),
                    it.query.isNotBlank(),
                    it.doctorId != null,
                    it.service != null,
                ),
            )
        }

    fun filter(f: ApprovalFilter) = refilter({ it.copy(filter = f) })

    fun doctor(id: Long?) = refilter({ it.copy(doctorId = id) })

    fun service(name: String?) = refilter({ it.copy(service = name) })

    /** Typing: one read once it pauses, not one per key. */
    fun query(text: String) {
        _state.update { it.copy(query = text, focusId = null) }
        typing?.cancel()
        typing =
            viewModelScope.launch {
                delay(SEARCH_PAUSE_MS)
                tracked()
                load()
            }
    }

    fun clearFilters() = refilter({ it.copy(query = "", doctorId = null, service = null, filter = ApprovalFilter.All) })

    fun clearFocus() = _state.update { it.copy(focusId = null) }

    /** A new link into Approvals: the default filters, so the visit can be on page 0, and read again. */
    fun focus(id: Long?) {
        if (id == linked) return
        linked = id
        if (id == null) return // the page forgot the link it handed over; the focus stays until the user clears it
        typing?.cancel()
        _state.update {
            it.copy(focusId = id, query = "", doctorId = null, service = null, filter = ApprovalFilter.All)
        }
        load()
    }

    fun openMenu(id: Long?) = _state.update { it.copy(menuFor = id) }

    private fun ApprovalsUiState.target(row: ApprovalRow): ConfirmTarget? {
        if (!actionable(row)) return null
        val currency = row.currency ?: return null
        return ConfirmTarget(
            row.appointmentId,
            row.patientName,
            PracticeClock.parseInstant(row.startAt),
            PracticeClock.parseInstant(row.endAt),
            zone,
            row.doctorId,
            row.doctorName,
            row.serviceTitle,
            priceMinor = row.priceMinor,
            currency = currency,
        )
    }

    fun confirm(row: ApprovalRow) =
        _state.update { s -> s.target(row)?.let { s.copy(confirming = it, menuFor = null) } ?: s }

    fun notCollect(row: ApprovalRow) =
        _state.update { s -> s.target(row)?.let { s.copy(notCollecting = it, menuFor = null) } ?: s }

    /** A sheet closed; after an unknown outcome its visit stays off until a read that starts now has succeeded. */
    fun closeSheets(unknownOutcome: Boolean = false) {
        val visit = _state.value.confirming?.appointmentId
        _state.update { it.copy(confirming = null, notCollecting = null) }
        if (unknownOutcome) holdUntilRead(visit)
    }

    // The visit's money actions stay off until a read that starts now has succeeded (paid, or outcome unknown).
    private fun holdUntilRead(visit: Long?) {
        visit ?: return
        unverifiedPayments += visit // the panel and the visit screen lock it too
        _state.update { it.copy(unverified = it.unverified + visit) }
        load()
    }

    fun confirmed(
        result: PaymentConfirmed,
        patientName: String?,
    ) {
        val ref = result.paymentRef.takeIf { it.isNotBlank() }
        val patient = patientName ?: "—"
        val visit = _state.value.confirming?.appointmentId
        bannerChange = repo.changed.value
        _state.update {
            it.copy(
                confirming = null,
                success =
                    if (ref == null) {
                        CodeBanner(Res.string.financesConfirmedNoRef, error = false, args = listOf(patient))
                    } else {
                        CodeBanner(Res.string.financesConfirmed, error = false, args = listOf(payRef(ref), patient))
                    },
                successRef = ref,
                receiptWarning = result.receiptFailed,
                alreadyPaid = false,
                alreadyPaidRef = null,
            )
        }
        holdUntilRead(visit)
    }

    /** 409 `PAYMENT_ALREADY_CONFIRMED`: another payment exists. A warning, never a success. */
    fun alreadyPaid(ref: String?) {
        val visit = _state.value.confirming?.appointmentId
        _state.update {
            it.copy(
                confirming = null,
                alreadyPaid = true,
                alreadyPaidRef = ref?.takeIf { r -> r.isNotBlank() },
                success = null,
                successRef = null,
                receiptWarning = false,
            )
        }
        holdUntilRead(visit)
    }

    fun notCollected(patientName: String?) {
        bannerChange = repo.changed.value
        _state.update {
            it.copy(
                notCollecting = null,
                success =
                    CodeBanner(
                        Res.string.financesNotCollectedDone,
                        error = false,
                        args = listOf(patientName ?: "—"),
                    ),
                successRef = null,
                receiptWarning = false,
                alreadyPaid = false,
                alreadyPaidRef = null,
            )
        }
    }

    fun dismissSuccess() = _state.update { it.copy(success = null, successRef = null) }

    fun dismissReceiptWarning() = _state.update { it.copy(receiptWarning = false) }

    fun dismissAlreadyPaid() = _state.update { it.copy(alreadyPaid = false, alreadyPaidRef = null) }
}

/** Everything the content can ask for. */
internal class ApprovalsActions(
    val load: () -> Unit = {},
    val more: () -> Unit = {},
    val filter: (ApprovalFilter) -> Unit = {},
    val query: (String) -> Unit = {},
    val doctor: (Long?) -> Unit = {},
    val service: (String?) -> Unit = {},
    val clearFilters: () -> Unit = {},
    val clearFocus: () -> Unit = {},
    val openMenu: (Long?) -> Unit = {},
    val confirm: (ApprovalRow) -> Unit = {},
    val notCollect: (ApprovalRow) -> Unit = {},
    val open: (ApprovalRow) -> Unit = {},
    val openPayment: (String) -> Unit = {},
    val dismissSuccess: () -> Unit = {},
    val dismissReceiptWarning: () -> Unit = {},
    val dismissAlreadyPaid: () -> Unit = {},
)

/** The Approvals tab: the list, and the confirm and not-collected sheets over it. */
@Composable
internal fun ApprovalsTab(
    clinic: MyClinic,
    focusAppointmentId: Long?,
    host: FinancesHost,
    opening: Long?, // the visit the page is looking up to open
) {
    // One list per clinic; a later link only moves the focus.
    val vm =
        viewModel(key = "approvals-${clinic.clinicId}") { ApprovalsViewModel(clinic, focusAppointmentId) }
    LaunchedEffect(vm, focusAppointmentId) {
        vm.focus(focusAppointmentId)
        if (focusAppointmentId != null) host.focusTaken(focusAppointmentId)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) {
        // A 403 of an earlier showing: read again first (access may be back), then watch for a new one.
        if (vm.state.value.forbidden) vm.load()
        vm.state.map { it.forbidden }.distinctUntilChanged().collect {
            if (!it) return@collect
            // The page drops the open sheet with the tab: whatever it may have sent locks the visit until a read.
            vm.closeSheets(unknownOutcome = vm.state.value.confirming != null)
            host.noAccess()
        }
    }
    // While a visit is looked up no money sheet opens: the panel opening over the page would drop the sheet mid-send,
    // and its key with it, without the unknown-outcome lock.
    val lookingUp by rememberUpdatedState(opening != null)
    val actions =
        remember(vm, host) {
            ApprovalsActions(
                load = vm::load,
                more = vm::more,
                filter = vm::filter,
                query = vm::query,
                doctor = vm::doctor,
                service = vm::service,
                clearFilters = vm::clearFilters,
                clearFocus = vm::clearFocus,
                openMenu = vm::openMenu,
                confirm = { if (!lookingUp) vm.confirm(it) },
                notCollect = { if (!lookingUp) vm.notCollect(it) },
                open = { r ->
                    host.openAppointment(
                        r.appointmentId,
                        PracticeClock.parseInstant(r.startAt),
                        r.doctorId,
                        r.doctorName,
                    )
                },
                openPayment = host.openPayment,
                dismissSuccess = vm::dismissSuccess,
                dismissReceiptWarning = vm::dismissReceiptWarning,
                dismissAlreadyPaid = vm::dismissAlreadyPaid,
            )
        }
    ApprovalsScreenContent(state, actions, opening)
    val forbidden = {
        vm.closeSheets()
        host.noAccess()
    }
    state.confirming?.let { t ->
        ConfirmPaymentSheet(
            clinic.clinicId,
            t,
            "approvals",
            onClose = vm::closeSheets,
            onConfirmed = { vm.confirmed(it, t.patientName) },
            onAlreadyPaid = vm::alreadyPaid,
            onForbidden = forbidden,
        )
    }
    state.notCollecting?.let { t ->
        NotCollectedSheet(
            clinic.clinicId,
            t,
            "approvals",
            onClose = { vm.closeSheets() },
            onDone = { vm.notCollected(t.patientName) },
            onForbidden = forbidden,
        )
    }
}

/** Stateless: filters, banners and notes, then the groups (a table each from 1100 wide, else cards). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApprovalsScreenContent(
    state: ApprovalsUiState,
    actions: ApprovalsActions,
    opening: Long? = null,
) {
    val wide = LocalWideLayout.current
    val rows = state.rows
    val error = state.error
    // A result (paid, already paid, receipt not uploaded, a failed read) shows at the top of a list that may be
    // scrolled far down (row 20's "Confirm payment"): back to it, as the clinic workspace does. A tab re-tap goes up
    // too.
    val list = rememberRootListState()
    val topError = error?.takeIf { !state.moreFailed }
    LaunchedEffect(state.success, state.alreadyPaid, state.receiptWarning, topError) {
        if (state.success != null || state.alreadyPaid || state.receiptWarning || topError != null) {
            list.animateScrollToItem(0)
        }
    }
    // The table needs 1100 of content width; below it the phone's cards (at 840 the action was cut).
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val table = maxWidth >= ShifaBreakpoint.Sidebar
        ShifaPullToRefreshBox(rows != null && state.loading, actions.load, Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                contentPadding =
                    PaddingValues(
                        top = ShifaSize.S4,
                        bottom = if (wide) ShifaSpacing.Inset.Lg else ShifaSize.S120,
                    ),
                verticalArrangement = Arrangement.spacedBy(ShifaSize.S12),
            ) {
                item { Filters(state, actions, wide) }
                if (!state.unavailable) banners(state, actions, rows)
                when {
                    state.unavailable ->
                        item { FinancesUnavailable(actions.load) }
                    rows == null && error != null ->
                        item { ShifaLoadError(tr(error.text), actions.load, requestId = error.requestId) }
                    rows == null -> item { DataTableSkeleton(tr(Res.string.loading)) }
                    rows.isEmpty() -> item { Empty(state, actions) }
                    else -> {
                        // Keyed, so a row confirmed above the thumb leaves without its neighbours taking its place.
                        groupRows(state.groups, rows).forEach { (group, inGroup) ->
                            item(key = "group-${group.bucket}-${group.clinicDay}") { GroupHeader(group) }
                            if (table) {
                                item(key = "table-${group.bucket}-${group.clinicDay}") {
                                    GroupTable(inGroup, state, actions, opening)
                                }
                            } else {
                                items(inGroup, key = { it.appointmentId }) { RowCard(it, state, actions, opening) }
                            }
                        }
                        // A failed "Load more" keeps its error and the button (its retry) here, at the end.
                        if (state.moreFailed) item { codeBanner(state.error)?.invoke() }
                        if (!state.last && (state.error == null || state.moreFailed)) {
                            item {
                                ShifaSecondaryButton(
                                    tr(Res.string.clinicFinanceLoadMore),
                                    actions.more,
                                    Modifier.fillMaxWidth(),
                                    enabled = !state.loading,
                                    loading = state.loadingMore,
                                )
                            }
                        }
                    }
                }
                if (state.confirmedToday.isNotEmpty() && !state.unavailable) item { ConfirmedToday(state, actions) }
            }
        }
    }
    state.menuFor?.let { id ->
        val row = rows?.firstOrNull { it.appointmentId == id }
        ShifaSheetHost({ actions.openMenu(null) }) {
            ShifaTray(tr(Res.string.moreActions), { actions.openMenu(null) }) {
                ShifaOptionList(listOf(OptionItem(tr(Res.string.financesNotCollected))), {
                    row?.let(actions.notCollect) ?: actions.openMenu(null)
                })
            }
        }
    }
}

private fun LazyListScope.banners(
    state: ApprovalsUiState,
    actions: ApprovalsActions,
    rows: List<ApprovalRow>?,
) {
    // Over rows read before: they stay, the error says why and Retry reads again.
    if (rows != null && state.error != null && !state.moreFailed) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
                // No close: the rows below stay those of the last good read until Retry succeeds.
                codeBanner(state.error)?.invoke()
                ShifaLink(tr(Res.string.retry), actions.load)
            }
        }
    }
    state.success?.let { s ->
        item {
            val ref = state.successRef
            if (ref == null) {
                codeBanner(s, actions.dismissSuccess)?.invoke()
            } else {
                HistoryLinkBanner(tr(s.text, *s.args.toTypedArray()), actions.dismissSuccess) {
                    actions.dismissSuccess()
                    actions.openPayment(ref)
                }
            }
        }
    }
    if (state.receiptWarning) {
        item { Warning(tr(Res.string.financesReceiptNotUploaded), actions.dismissReceiptWarning) }
    }
    if (state.alreadyPaid) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
                val ref = state.alreadyPaidRef
                Warning(alreadyPaidText(ref), actions.dismissAlreadyPaid)
                // A reference comes only when this clinic holds that payment, so History can open it.
                ref?.let { ShifaLink(tr(Res.string.financesViewInHistory), { actions.openPayment(it) }) }
            }
        }
    }
    if (state.truncated) item { InfoNote(tr(Res.string.financesApprovalsTruncated)) }
    val focused = state.focusId?.let { id -> rows?.firstOrNull { it.appointmentId == id } }
    if (focused != null) {
        item {
            InfoNote(
                tr(Res.string.financesApprovalsFocus, focused.patientName ?: "—"),
                onClose = actions.clearFocus,
                closeLabel = tr(Res.string.financesClearHighlight),
            )
        }
    }
    val doctorId = state.doctorId
    // Only for an answer read with this doctor: the line would name the new doctor with the old figures.
    if (doctorId != null && rows != null && !state.loading && state.error == null) {
        item {
            val name = state.doctors.firstOrNull { it.id == doctorId }?.name ?: "—"
            val line = trPlural(Res.plurals.financesDoctorToApprove, state.count.toInt(), name, state.count)
            Text(
                listOf(line, totalsText(state.totals)).filter { it.isNotEmpty() }.joinToString(" · "),
                style = ShifaTextStyles.metaSmall(),
                color = ShifaColors.Text.Secondary,
            )
        }
    }
}

/**
 * The confirm's success with "View in History" as its action. It has no 4 s timer (the list would jump under the
 * pointer): it stays until closed, the link is used, or the next result replaces it.
 * ponytail: ShifaBanner's surface drawn here, as the kit banner has no action slot; use the slot once it has one.
 */
@Composable
private fun HistoryLinkBanner(
    text: String,
    onClose: () -> Unit,
    onLink: () -> Unit,
) = Row(
    Modifier
        .fillMaxWidth()
        .clip(ShifaRadius.ControlMd)
        .background(ShifaBannerType.Success.bg)
        .border(ShifaSize.S2, ShifaBannerType.Success.border, ShifaRadius.ControlMd)
        .padding(ShifaSpacing.Inset.Sm),
    horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(Res.drawable.ic_check_circle_16), null, tint = ShifaBannerType.Success.tint)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShifaSize.S4)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = ShifaColors.Text.Primary)
        ShifaLink(tr(Res.string.financesViewInHistory), onLink)
    }
    ShifaIconButton(Res.drawable.ic_x_16, tr(Res.string.dismiss), onClose, variant = ShifaIconButtonVariant.Ghost)
}

@Composable
private fun Warning(
    text: String,
    onClose: () -> Unit,
) = ShifaBanner(text, Res.drawable.ic_alert_circle_16, ShifaBannerType.Warning, onClose = onClose)

@Composable
private fun Filters(
    state: ApprovalsUiState,
    actions: ApprovalsActions,
    wide: Boolean,
) = Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S8)) {
    var doctorOpen by remember { mutableStateOf(false) }
    var serviceOpen by remember { mutableStateOf(false) }
    val search = @Composable { m: Modifier ->
        ShifaSearchField(state.query, actions.query, tr(Res.string.financesApprovalsSearchHint), m)
    }
    val doctor = @Composable { m: Modifier ->
        val options =
            state.doctors.map { d -> listOfNotNull(d.name ?: "—", d.count?.toString()).joinToString(" · ") }
        ShifaDropdown(
            tr(Res.string.doctor),
            listOf(tr(Res.string.financesAllDoctors)) + options,
            state.doctors.indexOfFirst { it.id == state.doctorId }.takeIf { it >= 0 }?.let { options[it] }
                ?: if (state.doctorId == null) tr(Res.string.financesAllDoctors) else "—",
            { i -> actions.doctor(if (i == 0) null else state.doctors[i - 1].id) },
            doctorOpen,
            { doctorOpen = it },
            m,
        )
    }
    val service = @Composable { m: Modifier ->
        ShifaDropdown(
            tr(Res.string.financesServiceLabel),
            listOf(tr(Res.string.financesAllServices)) + state.services,
            state.service ?: tr(Res.string.financesAllServices),
            { i -> actions.service(if (i == 0) null else state.services[i - 1]) },
            serviceOpen,
            { serviceOpen = it },
            m,
        )
    }
    if (wide) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            search(Modifier.weight(2f))
            doctor(Modifier.weight(1f))
            service(Modifier.weight(1f))
        }
    } else {
        search(Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8)) {
            doctor(Modifier.weight(1f))
            service(Modifier.weight(1f))
        }
    }
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ShifaSize.S6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ApprovalFilter.entries.forEach { f ->
            val (label, n) =
                when (f) {
                    ApprovalFilter.All -> Res.string.all to state.counts.all
                    ApprovalFilter.Today -> Res.string.today to state.counts.today
                    ApprovalFilter.Upcoming -> Res.string.upcoming to state.counts.upcoming
                    ApprovalFilter.Overdue -> Res.string.clinicFinanceInstallFilterOverdue to state.counts.overdue
                }
            // No counts before a read has answered: zeros would say nothing waits.
            val text = if (state.rows == null) tr(label) else tr(Res.string.financesChipCount, tr(label), n)
            ShifaChip(text, state.filter == f, { actions.filter(f) })
        }
    }
    // Not beside the no-match state's own "Clear filters".
    if (state.filtered && state.rows?.isEmpty() != true) ShifaLink(tr(Res.string.clearFilters), actions.clearFilters)
}

@Composable
private fun Empty(
    state: ApprovalsUiState,
    actions: ApprovalsActions,
) = if (!state.filtered && state.filter == ApprovalFilter.All) {
    EmptyState(
        tr(Res.string.financesApprovalsEmptyTitle),
        Res.drawable.ic_wallet_22,
        body = tr(Res.string.financesApprovalsEmptyBody),
    )
} else {
    EmptyState(
        tr(Res.string.financesApprovalsNoMatchTitle),
        Res.drawable.ic_wallet_22,
        body = tr(Res.string.financesApprovalsNoMatchBody),
    ) { ShifaLink(tr(Res.string.clearFilters), actions.clearFilters) }
}

/** "{count} · {sum}", or the count alone when there is no sum to print. */
@Composable
private fun meta(
    count: Long,
    totals: List<CurrencyTotal>,
): String =
    totalsText(totals).takeIf {
        it.isNotEmpty()
    }?.let { tr(Res.string.financesGroupMeta, count, it) } ?: "$count"

@Composable
private fun GroupHeader(group: ApprovalGroup) =
    Row(
        Modifier.fillMaxWidth().padding(top = ShifaSize.S8),
        horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val overdue = group.bucket == OVERDUE
        Text(
            when (group.bucket) {
                OVERDUE -> tr(Res.string.clinicFinanceInstallFilterOverdue)
                "TODAY" -> tr(Res.string.today)
                "TOMORROW" -> tr(Res.string.financesTomorrow)
                else -> localDay(group.clinicDay)?.let { longDate(it) } ?: group.clinicDay.orEmpty()
            },
            style = ShifaTextStyles.panelTitle(),
            color = if (overdue) ShifaColors.Text.Error else ShifaColors.Text.Primary,
        )
        Text(meta(group.count, group.totals), style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Secondary)
    }

/** "09:00 – 09:30" in the clinic's zone; "—" without times. */
private fun timeRange(
    row: ApprovalRow,
    zone: String?,
): String {
    val clock = PracticeClock(zone)
    val start = PracticeClock.parseInstant(row.startAt) ?: return "—"
    val end = PracticeClock.parseInstant(row.endAt)
    return if (end == null) {
        displayTime(
            clock.local(start).time,
        )
    } else {
        displayTimeRange(clock.local(start).time, clock.local(end).time)
    }
}

// The confirm sheet's date form (23.12.2026): one form along the flow.
private fun dayText(row: ApprovalRow): String = localDay(row.clinicDay)?.let { displayDate(it) } ?: "—"

/**
 * The Payment cell: why the visit waits, or why it can't be confirmed yet. No "Pay in clinic" badge (every row is), and
 * a past visit's hint names no date (the row shows it).
 */
@Composable
private fun PaymentCell(row: ApprovalRow) {
    val hint =
        when {
            !row.canConfirm -> tr(Res.string.financesHintTooEarly)
            row.hint == "VISIT_PASSED" || row.hint == "VISIT_ENDED" -> tr(Res.string.financesHintVisitEnded)
            else -> return
        }
    Text(hint, style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Secondary)
}

@Composable
private fun RowActions(
    row: ApprovalRow,
    state: ApprovalsUiState,
    actions: ApprovalsActions,
    full: Boolean = false, // the phone card's full-width button
) = Row(
    if (full) Modifier.fillMaxWidth() else Modifier,
    horizontalArrangement = Arrangement.spacedBy(ShifaSize.S4),
    verticalAlignment = Alignment.CenterVertically,
) {
    val on = state.actionable(row)
    ShifaPrimaryButton(
        tr(Res.string.financesConfirmTitle),
        { actions.confirm(row) },
        Modifier.weight(1f, fill = full),
        enabled = on,
        size = ShifaButtonSize.Compact,
        maxLines = 2, // "Подтвердить оплату" in a narrow table cell
    )
    if (on) {
        ShifaIconButton(
            Res.drawable.ic_more_v_16,
            tr(Res.string.moreActions),
            { actions.openMenu(row.appointmentId) },
            variant = ShifaIconButtonVariant.Ghost,
        )
    }
}

@Composable
private fun GroupTable(
    rows: List<ApprovalRow>,
    state: ApprovalsUiState,
    actions: ApprovalsActions,
    opening: Long?,
) = DataTable(
    // From 1100 wide only (cards below). The price and the headers stay whole on one line; "Confirm payment" may take
    // two lines; the service wraps and the patient and doctor are cut at the end.
    listOf(
        TableColumn(tr(Res.string.financesColAppointment), 1.1f),
        TableColumn(tr(Res.string.patient), 1.2f),
        TableColumn(tr(Res.string.financesServiceLabel), 1.1f),
        TableColumn(tr(Res.string.doctor), 1.0f),
        TableColumn(tr(Res.string.financesColPrice), 1.3f),
        TableColumn(tr(Res.string.financesColPayment), 1.4f),
        TableColumn(tr(Res.string.financesColAction), 1.8f),
    ),
    rows,
    actions.open,
    selected = { it.appointmentId == state.focusId },
    dimmed = { it.appointmentId == opening },
) { row, column ->
    when (column) {
        0 ->
            Column {
                cellText(timeRange(row, state.zone), bold = true)
                small(dayText(row))
            }
        1 ->
            Column {
                cellText(row.patientName ?: "—")
                row.patientId?.let { small(patientDisplayId(it)) }
            }
        2 -> cellText(row.serviceTitle ?: "—", wrap = true)
        3 -> cellText(row.doctorName ?: "—")
        // One line: an amount never breaks inside itself (its column is sized for it).
        4 -> cellText(moneyText(row.priceMinor, row.currency), bold = true)
        5 -> PaymentCell(row)
        else -> RowActions(row, state, actions)
    }
}

@Composable
private fun RowCard(
    row: ApprovalRow,
    state: ApprovalsUiState,
    actions: ApprovalsActions,
    opening: Long?,
) = Column(
    Modifier
        .fillMaxWidth()
        .then(if (row.appointmentId == opening) Modifier.alpha(DISABLED_ALPHA) else Modifier)
        .background(ShifaColors.Bg.Surface, ShifaRadius.ControlLg)
        .padding(ShifaSize.S8),
    verticalArrangement = Arrangement.spacedBy(ShifaSize.S8),
) {
    DataTableCard(
        main = {
            Column {
                cellText(row.patientName ?: "—", bold = true)
                row.patientId?.let { small(patientDisplayId(it)) }
            }
        },
        cells =
            listOf(
                tr(Res.string.financesColAppointment) to "${timeRange(row, state.zone)} · ${dayText(row)}",
                tr(Res.string.financesServiceLabel) to (row.serviceTitle ?: "—"),
                tr(Res.string.doctor) to (row.doctorName ?: "—"),
            ),
        selected = row.appointmentId == state.focusId,
        trailing = { cellText(moneyText(row.priceMinor, row.currency), bold = true) },
        onClick = { actions.open(row) },
    )
    PaymentCell(row)
    RowActions(row, state, actions, full = true)
}

@Composable
private fun ConfirmedToday(
    state: ApprovalsUiState,
    actions: ApprovalsActions,
) = Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S8)) {
    Row(
        Modifier.padding(top = ShifaSize.S8),
        horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            tr(Res.string.financesConfirmedToday),
            style = ShifaTextStyles.panelTitle(),
            color = ShifaColors.Text.Primary,
        )
        Text(
            meta(state.confirmedTodayCount, state.confirmedTodayTotals),
            style = ShifaTextStyles.metaSmall(),
            color = ShifaColors.Text.Secondary,
        )
    }
    Column(
        Modifier.fillMaxWidth().background(ShifaColors.Bg.Surface, ShifaRadius.ControlLg).padding(ShifaSize.S8),
        verticalArrangement = Arrangement.spacedBy(ShifaSize.S8),
    ) {
        val clock = PracticeClock(state.zone)
        state.confirmedToday.forEach { c ->
            val time = PracticeClock.parseInstant(c.paidAt)?.let { displayTime(clock.local(it).time) } ?: "—"
            // Stacked, so a phone shows the patient and the details in full beside the amount.
            Column(
                Modifier.fillMaxWidth().padding(ShifaSpacing.Inset.Xs),
                verticalArrangement = Arrangement.spacedBy(ShifaSize.S4),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8)) {
                    Box(Modifier.weight(1f)) { cellText(c.patientName ?: "—", bold = true) }
                    cellText(moneyText(c.amountMinor, c.currency), bold = true)
                }
                small(
                    tr(
                        Res.string.financesConfirmedRow,
                        c.serviceTitle ?: "—",
                        deskMethodLabel(c.method),
                        time,
                        c.confirmedByName ?: "—",
                    ),
                )
                if (c.paymentRef.isNotBlank()) {
                    StatusBadge(
                        tr(Res.string.financesPaymentConfirmedRef, payRef(c.paymentRef)),
                        // A link, not a status menu: no caret.
                        Modifier
                            .clip(ShifaRadius.Full)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(role = Role.Button) { actions.openPayment(c.paymentRef) },
                        tone = StatusTone.Brand,
                    )
                }
            }
        }
    }
}

package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import shifa.doctor.data.api.endpointMissing
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toUserMessage
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.clinics.clinicsRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.finance.financesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.HistoryPayment
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.model.PaymentTotals
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.allStatuses
import shifa.doctor.generated.resources.clearFilters
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.generated.resources.clinicPaymentsColAmount
import shifa.doctor.generated.resources.clinicTreatmentPlansPaymentStatus
import shifa.doctor.generated.resources.doctor
import shifa.doctor.generated.resources.financesAllChannels
import shifa.doctor.generated.resources.financesAtClinic
import shifa.doctor.generated.resources.financesChannelLabel
import shifa.doctor.generated.resources.financesColAppointment
import shifa.doctor.generated.resources.financesColChannel
import shifa.doctor.generated.resources.financesColId
import shifa.doctor.generated.resources.financesHistoryEmptyBody
import shifa.doctor.generated.resources.financesHistoryEmptyTitle
import shifa.doctor.generated.resources.financesHistoryFocus
import shifa.doctor.generated.resources.financesHistoryNoneBody
import shifa.doctor.generated.resources.financesHistoryNoneTitle
import shifa.doctor.generated.resources.financesHistoryRange
import shifa.doctor.generated.resources.financesHistorySearchHint
import shifa.doctor.generated.resources.financesInApp
import shifa.doctor.generated.resources.financesMethodOn
import shifa.doctor.generated.resources.financesPeriod
import shifa.doctor.generated.resources.financesServiceLabel
import shifa.doctor.generated.resources.financesShowAllPayments
import shifa.doctor.generated.resources.financesSortA11y
import shifa.doctor.generated.resources.financesStatusPartlyRefunded
import shifa.doctor.generated.resources.ic_wallet_22
import shifa.doctor.generated.resources.loading
import shifa.doctor.generated.resources.next
import shifa.doctor.generated.resources.patient
import shifa.doctor.generated.resources.paymentPaid
import shifa.doctor.generated.resources.paymentRefunded
import shifa.doctor.generated.resources.previous
import shifa.doctor.generated.resources.retry
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.theme.ShifaBreakpoint
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.DataTable
import shifa.doctor.ui.widgets.DataTableSkeleton
import shifa.doctor.ui.widgets.EmptyState
import shifa.doctor.ui.widgets.LocalWideLayout
import shifa.doctor.ui.widgets.PressVariant
import shifa.doctor.ui.widgets.ShifaLink
import shifa.doctor.ui.widgets.ShifaLoadError
import shifa.doctor.ui.widgets.ShifaPager
import shifa.doctor.ui.widgets.ShifaPullToRefreshBox
import shifa.doctor.ui.widgets.ShifaSearchField
import shifa.doctor.ui.widgets.ShifaTag
import shifa.doctor.ui.widgets.StatusBadge
import shifa.doctor.ui.widgets.TableColumn
import shifa.doctor.ui.widgets.TableSort
import shifa.doctor.ui.widgets.pressable
import shifa.doctor.ui.widgets.rememberRootScrollState
import shifa.doctor.utils.PracticeClock
import shifa.doctor.utils.displayDate
import shifa.doctor.utils.displayTime
import shifa.doctor.utils.tr
import shifa.doctor.utils.trPlural
import kotlin.time.Duration.Companion.milliseconds

@Stable
data class HistoryUiState(
    val zone: String?, // the answer's timeZone, else the clinic's
    val rows: List<HistoryPayment>? = null,
    val total: Long = 0, // the server's totalElements
    val pages: Int = 1, // the server's totalPages
    val totals: List<PaymentTotals> = emptyList(), // one entry per currency, over the whole filtered set
    val doctors: List<FinanceOption> = emptyList(), // from the clinic roster (section 4.12), not from this answer
    val query: String = "",
    val channel: String? = null, // APP | CLINIC
    val status: String? = null, // PAID | PARTIALLY_REFUNDED | REFUNDED
    val doctorId: Long? = null,
    val period: String = "all",
    val sort: TableSort = NEWEST_FIRST, // sent as sort=paidAt&dir=desc
    val page: Int = 0, // the page asked for
    val shownPage: Int = 0, // the page [rows] are: a failed read keeps the old rows and their range
    val pageSize: Int = PHONE_PAGE,
    val loading: Boolean = true,
    val error: CodeBanner? = null,
    val unavailable: Boolean = false,
    val forbidden: Boolean = false, // a 403 arrived: the page shows no access
    val focusRef: String? = null,
    val openRef: String? = null,
) {
    val filtered: Boolean
        get() = query.isNotBlank() || channel != null || status != null || doctorId != null || period != "all"
}

private val NEWEST_FIRST = TableSort("paidAt", true)
private const val PHONE_PAGE = 8
private const val WIDE_PAGE = 12
private val SEARCH_DEBOUNCE = 400.milliseconds
private const val QUERY_MAX = 100 // the route's limit

/**
 * DOC-6: every payment of [clinic], filtered, sorted and paged by the server; the footer's count and per-currency sums
 * are the server's. A link's [focusRef] searches for that payment and opens it. The doctor filter is the clinic roster.
 */
class HistoryViewModel(
    private val clinic: MyClinic,
    focusRef: String?,
    private val repo: FinancesRepository = financesRepository,
    clinics: ClinicsRepository = clinicsRepository,
    private val tracker: Tracker = Tracking,
) : ViewModel() {
    private val _state =
        MutableStateFlow(
            HistoryUiState(clinic.timeZone, query = focusRef.orEmpty(), focusRef = focusRef, openRef = focusRef),
        )
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    // The read on its way and its number: only the newest read may write its answer.
    private var reading: Job? = null
    private var readNo = 0
    private var typing: Job? = null

    // The first read waits for the layout's page size.
    private var started = false

    // The last link's reference: the same link again (the tab shown again) does not focus again.
    private var lastFocus = focusRef

    init {
        if (focusRef != null) tracker.track(FinancesEvents.PaymentOpened("link"))
        viewModelScope.launch {
            val doctors = clinics.doctorOptions(clinic.clinicId)
            _state.update { it.copy(doctors = doctors) }
        }
        // A refund or a receipt in the detail, a confirm in Approvals: the page reads again.
        viewModelScope.launch { repo.changed.drop(1).collect { if (started) load() } }
    }

    fun load() {
        val s = _state.value
        val no = ++readNo
        reading?.cancel()
        _state.update { it.copy(loading = true, unavailable = false, forbidden = false) }
        reading =
            viewModelScope.launch {
                val result =
                    repo.history(
                        clinic.clinicId,
                        s.query.trim(),
                        s.channel,
                        s.status,
                        s.doctorId,
                        s.period,
                        s.sort.key,
                        if (s.sort.descending) "desc" else "asc",
                        s.page,
                        s.pageSize,
                    )
                if (no != readNo) return@launch
                result.fold(
                    onSuccess = { h ->
                        // The set shrank under this page (a refund elsewhere): the last page instead, never past it.
                        if (h.rows.isEmpty() && s.page > 0 && h.pages - 1 < s.page) {
                            _state.update { it.copy(page = h.pages - 1) }
                            return@fold load()
                        }
                        _state.update {
                            it.copy(
                                zone = h.timeZone ?: clinic.timeZone,
                                rows = h.rows,
                                shownPage = s.page,
                                total = h.total,
                                pages = h.pages,
                                totals = h.totals,
                                loading = false,
                                error = null,
                            )
                        }
                    },
                    onFailure = { e ->
                        _state.update {
                            when {
                                // No rows kept: shown again later, they must not show before the next read.
                                (e as? ApiException)?.status == 403 ->
                                    it.copy(loading = false, forbidden = true, rows = null)
                                e.endpointMissing -> it.copy(loading = false, unavailable = true)
                                else ->
                                    it.copy(
                                        loading = false,
                                        error =
                                            CodeBanner(
                                                e.toUserMessage(Res.string.clinicFinanceLoadFailed),
                                                requestId = e.requestId,
                                            ),
                                    )
                            }
                        }
                    },
                )
            }
    }

    /** Typed search: read 400 ms after the last key, from page 0. */
    fun query(text: String) {
        _state.update { it.copy(query = text.take(QUERY_MAX), page = 0, focusRef = null) }
        typing?.cancel()
        typing =
            viewModelScope.launch {
                delay(SEARCH_DEBOUNCE)
                filtered()
            }
    }

    fun channel(v: String?) = change { it.copy(channel = v) }

    fun status(v: String?) = change { it.copy(status = v) }

    fun doctor(id: Long?) = change { it.copy(doctorId = id) }

    fun period(v: String) = change { it.copy(period = v) }

    /** The active column turns round; a new one starts descending for amount and ID, ascending otherwise. */
    fun sort(key: String) {
        val now = _state.value.sort
        val next = TableSort(key, if (now.key == key) !now.descending else key == "amount" || key == "ref")
        _state.update { it.copy(sort = next, page = 0) }
        tracker.track(FinancesEvents.HistorySorted(key.snake(), next.descending))
        load()
    }

    /**
     * A page the server listed; never one past the end; not while a read runs or a typed search waits (the pager is off
     * then: its page count belongs to the old search).
     */
    fun page(n: Int) {
        val s = _state.value
        val to = n.coerceIn(0, s.pages - 1)
        if (s.loading || typing?.isActive == true || to == s.shownPage) return
        _state.update { it.copy(page = to) }
        load()
    }

    /** 12 rows in the table, 8 as cards; the first call starts the first read, a change reads page 0. */
    fun pageSize(table: Boolean) {
        val size = if (table) WIDE_PAGE else PHONE_PAGE
        if (started && size == _state.value.pageSize) return
        started = true
        // Cards have no column headers: they show the default order. The old rows had another page size: not shown.
        _state.update {
            it.copy(pageSize = size, page = 0, shownPage = 0, rows = null, sort = if (table) it.sort else NEWEST_FIRST)
        }
        load()
    }

    fun clearFilters() = change { it.copy(query = "", channel = null, status = null, doctorId = null, period = "all") }

    /** "Show all payments": the focus and its search go. */
    fun showAll() {
        typing?.cancel()
        _state.update { it.copy(query = "", focusRef = null, page = 0) }
        load()
    }

    fun open(ref: String) {
        _state.update { it.copy(openRef = ref) }
        tracker.track(FinancesEvents.PaymentOpened("history"))
    }

    fun close() = _state.update { it.copy(openRef = null) }

    /** A new link while the tab lives: search for [ref] with every other filter cleared, and open it. */
    fun focus(ref: String?) {
        if (ref == lastFocus) return
        lastFocus = ref
        if (ref == null) return
        typing?.cancel()
        _state.update {
            it.copy(
                query = ref,
                channel = null,
                status = null,
                doctorId = null,
                period = "all",
                page = 0,
                focusRef = ref,
                openRef = ref,
            )
        }
        tracker.track(FinancesEvents.PaymentOpened("link"))
        if (started) load()
    }

    /** A filter change: page 0, the focus goes, the event, a new read. */
    private fun change(f: (HistoryUiState) -> HistoryUiState) {
        val before = _state.value
        if (f(before) == before) return
        typing?.cancel()
        _state.value = f(before).copy(page = 0, focusRef = null)
        filtered()
    }

    private fun filtered() {
        val s = _state.value
        tracker.track(
            FinancesEvents.HistoryFiltered(
                s.channel?.lowercase() ?: "all",
                s.status?.lowercase() ?: "all",
                s.period,
                s.query.isNotBlank(),
                s.doctorId != null,
            ),
        )
        load()
    }
}

/** `paidAt` → `paid_at`, for the event. */
private fun String.snake() = replace(Regex("[A-Z]")) { "_" + it.value.lowercase() }

/** A cell or line whose value may be gone (the appointment was deleted): "—". */
internal fun historyCellText(text: String?): String = text?.takeIf { it.isNotBlank() } ?: "—"

/** "22.12.2026, 14:30" in [zone]; null when [iso] is not a time. */
internal fun historyTimeText(
    iso: String?,
    zone: String?,
): String? =
    PracticeClock.parseInstant(iso)?.let {
        val t = PracticeClock(zone).local(it)
        "${displayDate(t.date)}, ${displayTime(t.time)}"
    }

private fun historyDateText(
    iso: String?,
    zone: String?,
): String? = PracticeClock.parseInstant(iso)?.let { displayDate(PracticeClock(zone).local(it).date) }

/** The History tab (DOC-6): every payment of the clinic, focused on [focusRef] when a link named one. */
@Composable
internal fun HistoryTab(
    clinic: MyClinic,
    focusRef: String?,
    host: FinancesHost,
    opening: Long?, // the visit the page is looking up to open
) {
    // One view model per clinic: coming back to the tab keeps the page; a new link refocuses it.
    val vm = viewModel(key = "finances-history-${clinic.clinicId}") { HistoryViewModel(clinic, focusRef) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm, focusRef) {
        vm.focus(focusRef)
        if (focusRef != null) host.focusTaken(focusRef)
    }
    LaunchedEffect(vm) {
        // A 403 of an earlier showing: read again first (access may be back), then watch for a new one.
        if (vm.state.value.forbidden) vm.load()
        vm.state.map { it.forbidden }.distinctUntilChanged().collect { if (it) host.noAccess() }
    }
    HistoryScreenContent(
        state,
        HistoryActions(
            load = vm::load,
            query = vm::query,
            channel = vm::channel,
            status = vm::status,
            doctor = vm::doctor,
            period = vm::period,
            sort = vm::sort,
            page = vm::page,
            clearFilters = vm::clearFilters,
            showAll = vm::showAll,
            pageSize = vm::pageSize,
            // No payment (and its refund step) opens while a visit is looked up: the panel would drop it mid-send.
            open = { if (opening == null) vm.open(it) },
        ),
        opening,
    )
    state.openRef?.let { ref ->
        PaymentDetailSheet(
            clinic,
            ref,
            onClose = vm::close,
            onOpenAppointment = { p ->
                p.appointmentId?.let { id ->
                    host.openAppointment(id, PracticeClock.parseInstant(p.appointmentStartAt), p.doctorId, p.doctorName)
                }
            },
            onForbidden = host.noAccess,
        )
    }
}

class HistoryActions(
    val load: () -> Unit = {},
    val query: (String) -> Unit = {},
    val channel: (String?) -> Unit = {},
    val status: (String?) -> Unit = {},
    val doctor: (Long?) -> Unit = {},
    val period: (String) -> Unit = {},
    val sort: (String) -> Unit = {},
    val page: (Int) -> Unit = {},
    val clearFilters: () -> Unit = {},
    val showAll: () -> Unit = {},
    val open: (String) -> Unit = {},
    val pageSize: (table: Boolean) -> Unit = {}, // the layout's page size; the first call starts the first read
)

/** Stateless: the filters, the focus note, then the table (from 1100 wide) or the cards with the pager, or a state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryScreenContent(
    state: HistoryUiState,
    actions: HistoryActions,
    opening: Long? = null,
) {
    val wide = LocalWideLayout.current
    // A new page starts at the top, as Patients' (its pager is at the end); a tab re-tap goes up too. Coming back to
    // the same page keeps its place.
    val scroll = rememberRootScrollState()
    var page by rememberSaveable { mutableIntStateOf(state.shownPage) }
    LaunchedEffect(state.shownPage) {
        if (state.shownPage != page) {
            page = state.shownPage
            scroll.scrollTo(0)
        }
    }
    // The table needs 1100 of content width; below it the phone's cards.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val table = maxWidth >= ShifaBreakpoint.Sidebar
        // Keyed on the callback too: another clinic's view model (another `vm::pageSize`) needs its first read.
        LaunchedEffect(table, actions.pageSize) { actions.pageSize(table) }
        ShifaPullToRefreshBox(state.loading && state.rows != null, actions.load, Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = if (wide) ShifaSpacing.Inset.Lg else ShifaSize.S120),
                verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Stack.Md),
            ) {
                Filters(state, actions, table)
                state.focusRef?.let { ref ->
                    Column {
                        InfoNote(tr(Res.string.financesHistoryFocus, payRef(ref)))
                        ShifaLink(tr(Res.string.financesShowAllPayments), actions.showAll)
                    }
                }
                if (state.rows != null && !state.unavailable) {
                    codeBanner(state.error)?.let {
                        it()
                        ShifaLink(tr(Res.string.retry), actions.load)
                    }
                }
                Body(state, actions, wide, table, opening)
            }
        }
    }
}

@Composable
private fun Body(
    state: HistoryUiState,
    actions: HistoryActions,
    wide: Boolean,
    table: Boolean,
    opening: Long?,
) {
    val rows = state.rows
    val error = state.error
    when {
        state.unavailable -> FinancesUnavailable(actions.load)
        rows == null && error != null ->
            ShifaLoadError(tr(error.text), actions.load, requestId = error.requestId)
        rows == null -> DataTableSkeleton(tr(Res.string.loading))
        rows.isEmpty() && state.filtered ->
            EmptyState(
                tr(Res.string.financesHistoryEmptyTitle),
                Res.drawable.ic_wallet_22,
                body = tr(Res.string.financesHistoryEmptyBody),
            ) { ShifaLink(tr(Res.string.clearFilters), actions.clearFilters) }
        rows.isEmpty() ->
            EmptyState(
                tr(Res.string.financesHistoryNoneTitle),
                Res.drawable.ic_wallet_22,
                body = tr(Res.string.financesHistoryNoneBody),
            )
        else -> {
            if (table) {
                Table(state, rows, actions, opening)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S8)) {
                    rows.forEach { Card(it, state, opening) { actions.open(it.ref) } }
                }
            }
            Footer(state, rows, actions, wide)
        }
    }
}

/**
 * Search and the four filters: in one line beside the table; on the cards (a phone, and below 1100 on the web) the
 * search over two pairs, so the values (a roster's doctor name too) have the room a row of four would cut.
 */
@Composable
private fun Filters(
    state: HistoryUiState,
    actions: HistoryActions,
    table: Boolean,
) {
    // Which dropdown is open (one at a time).
    val open = remember { mutableStateOf<Int?>(null) }

    val search: @Composable (Modifier) -> Unit = {
        ShifaSearchField(state.query, actions.query, tr(Res.string.financesHistorySearchHint), it)
    }
    val filters: List<@Composable (Modifier) -> Unit> =
        listOf(
            {
                Choice(
                    open,
                    0,
                    tr(Res.string.financesChannelLabel),
                    listOf(
                        null to tr(Res.string.financesAllChannels),
                        "APP" to tr(Res.string.financesInApp),
                        "CLINIC" to tr(Res.string.financesAtClinic),
                    ),
                    state.channel,
                    actions.channel,
                    it,
                )
            },
            {
                Choice(
                    open,
                    1,
                    tr(Res.string.clinicTreatmentPlansPaymentStatus),
                    listOf(
                        null to tr(Res.string.allStatuses),
                        "PAID" to tr(Res.string.paymentPaid),
                        "PARTIALLY_REFUNDED" to tr(Res.string.financesStatusPartlyRefunded),
                        "REFUNDED" to tr(Res.string.paymentRefunded),
                    ),
                    state.status,
                    actions.status,
                    it,
                )
            },
            {
                Choice(
                    open,
                    2,
                    tr(Res.string.doctor),
                    doctorChoices(state.doctors),
                    state.doctorId,
                    actions.doctor,
                    it,
                )
            },
            {
                Choice(
                    open,
                    3,
                    tr(Res.string.financesPeriod),
                    periods(all = true).map { (code, label) -> code to tr(label) },
                    state.period,
                    actions.period,
                    it,
                )
            },
        )
    Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
        if (table) {
            Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
                search(Modifier.weight(2f))
                filters.forEach { it(Modifier.weight(1f)) }
            }
        } else {
            search(Modifier.fillMaxWidth())
            filters.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
                    pair.forEach { it(Modifier.weight(1f)) }
                }
            }
        }
        // Not beside "Show all payments" (focus) or the empty state's own "Clear filters".
        if (state.filtered && state.focusRef == null && state.rows?.isEmpty() != true) {
            ShifaLink(tr(Res.string.clearFilters), actions.clearFilters)
        }
    }
}

@Composable
private fun Table(
    state: HistoryUiState,
    rows: List<HistoryPayment>,
    actions: HistoryActions,
    opening: Long?,
) {
    val columns =
        listOf(
            Triple(Res.string.financesColId, ID_WEIGHT, "ref"),
            Triple(Res.string.patient, PERSON_WEIGHT, "patient"),
            Triple(Res.string.financesColAppointment, WHEN_WEIGHT, "appointment"),
            Triple(Res.string.financesServiceLabel, SERVICE_WEIGHT, "service"),
            Triple(Res.string.clinicPaymentsColAmount, PRICE_WEIGHT, "amount"),
            Triple(Res.string.financesColChannel, CHANNEL_WEIGHT, "channel"),
            Triple(Res.string.clinicTreatmentPlansPaymentStatus, STATUS_WEIGHT, "status"),
        ).map { (title, weight, key) ->
            TableColumn(tr(title), weight, key, tr(Res.string.financesSortA11y, tr(title)))
        }
    DataTable(
        columns,
        rows,
        onRowClick = { actions.open(it.ref) },
        sort = state.sort,
        onSort = actions.sort,
        selected = { it.ref == state.focusRef },
        dimmed = { opening != null && it.appointmentId == opening },
    ) { row, column ->
        when (column) {
            0 -> cellText(payRef(row.ref), bold = true)
            1 ->
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S2)) {
                    cellText(historyCellText(row.patientName), bold = true)
                    small(historyCellText(row.doctorName))
                }
            2 -> cellText(historyCellText(historyTimeText(row.appointmentStartAt, state.zone)))
            3 -> cellText(historyCellText(row.serviceTitle), wrap = true)
            // One line: an amount never breaks inside itself (its column is sized for it).
            4 ->
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S2)) {
                    Text(
                        moneyText(row.amountMinor, row.currency),
                        style = ShifaTextStyles.tableCell(),
                        color = amountColor(row),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    RefundedLine(row)
                }
            5 ->
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S4)) {
                    ShifaTag(channelLabel(row.channel))
                    small(
                        tr(
                            Res.string.financesMethodOn,
                            methodLabel(row),
                            historyCellText(historyDateText(row.paidAt, state.zone)),
                        ),
                        wrap = true,
                    )
                }
            else ->
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S4)) {
                    StatusBadge(statusLabel(row.status, row.channel), tone = statusTone(row.status))
                    if (row.refundDue) RefundOwedBadge()
                }
        }
    }
}

/** A phone row: `#PAY-n` and the status; patient and amount; "{service} · {date}, {time}"; the channel. */
@Composable
private fun Card(
    row: HistoryPayment,
    state: HistoryUiState,
    opening: Long?,
    onClick: () -> Unit,
) = Column(
    Modifier
        .fillMaxWidth()
        // The app's tappable card: hand cursor, the selected ring, dimmed while its visit is looked up.
        .pressable(
            onClick,
            PressVariant.Card,
            selected = row.ref == state.focusRef,
            enabled = opening == null || row.appointmentId != opening,
        ).padding(ShifaSpacing.Inset.Sm),
    verticalArrangement = Arrangement.spacedBy(ShifaSize.S6),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            payRef(row.ref),
            Modifier.weight(1f),
            style = ShifaTextStyles.tableCell().copy(fontWeight = FontWeight.Bold),
            color = ShifaColors.Text.Primary,
        )
        StatusBadge(statusLabel(row.status, row.channel), tone = statusTone(row.status))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
        Text(
            historyCellText(row.patientName),
            Modifier.weight(1f),
            style = ShifaTextStyles.panelTitle(),
            color = ShifaColors.Text.Primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                moneyText(row.amountMinor, row.currency),
                style = ShifaTextStyles.panelTitle(),
                color = amountColor(row),
            )
            RefundedLine(row)
        }
    }
    small("${historyCellText(row.serviceTitle)} · ${historyCellText(historyTimeText(row.paidAt, state.zone))}")
    // Beside the channel, not the status: two badges there would push the reference off a 320 wide phone.
    Row(horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8), verticalAlignment = Alignment.CenterVertically) {
        ShifaTag(channelLabel(row.channel))
        if (row.refundDue) RefundOwedBadge()
    }
}

private fun amountColor(row: HistoryPayment) =
    if (row.status == "REFUNDED") ShifaColors.Text.Secondary else ShifaColors.Text.Primary

/** "−50 000 UZS" under the amount, as the refund summary writes it, when anything was refunded. */
@Composable
private fun RefundedLine(row: HistoryPayment) {
    if (row.refundedMinor <= 0) return
    Text(
        moneyText(-row.refundedMinor, row.currency),
        style = ShifaTextStyles.metaSmall(),
        color = ShifaColors.Text.Secondary,
        maxLines = 1,
    )
}

/** The server's range, count and per-currency sums (whole filtered set), and its page count. */
@Composable
private fun Footer(
    state: HistoryUiState,
    rows: List<HistoryPayment>,
    actions: HistoryActions,
    wide: Boolean,
) {
    val from = state.shownPage * state.pageSize + 1
    val summary =
        trPlural(
            Res.plurals.financesHistoryRange,
            state.total.toInt(),
            from,
            from + rows.size - 1,
            state.total,
            collectedText(state.totals),
        )
    // A phone has no room for the sentence beside five 44 buttons: it goes above them.
    if (!wide) Text(summary, style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Tertiary)
    ShifaPager(
        if (wide) summary else "",
        state.shownPage + 1,
        state.pages,
        { actions.page(it - 1) },
        tr(Res.string.previous),
        tr(Res.string.next),
    )
}

// The status badge can't wrap: its column fits "Оплата подтверждена" at 1440; the price stays on one line; the
// service and channel lines wrap.
private const val ID_WEIGHT = 0.9f
private const val PERSON_WEIGHT = 1.3f
private const val WHEN_WEIGHT = 1.2f
private const val SERVICE_WEIGHT = 1.2f
private const val PRICE_WEIGHT = 1.3f
private const val CHANNEL_WEIGHT = 1.4f
private const val STATUS_WEIGHT = 1.7f

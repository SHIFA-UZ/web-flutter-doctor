package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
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
import kotlinx.coroutines.flow.drop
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
import shifa.doctor.generated.resources.clinicFinanceMonthAllTime
import shifa.doctor.generated.resources.clinicTreatmentPlansPaymentStatus
import shifa.doctor.generated.resources.doctor
import shifa.doctor.generated.resources.financesAllChannels
import shifa.doctor.generated.resources.financesAllDoctors
import shifa.doctor.generated.resources.financesAtClinic
import shifa.doctor.generated.resources.financesChannelLabel
import shifa.doctor.generated.resources.financesColAppointment
import shifa.doctor.generated.resources.financesColChannel
import shifa.doctor.generated.resources.financesColId
import shifa.doctor.generated.resources.financesColPrice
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
import shifa.doctor.generated.resources.financesPeriodLast30
import shifa.doctor.generated.resources.financesPeriodLast3Months
import shifa.doctor.generated.resources.financesPeriodLast6Months
import shifa.doctor.generated.resources.financesPeriodThisMonth
import shifa.doctor.generated.resources.financesServiceLabel
import shifa.doctor.generated.resources.financesShowAllPayments
import shifa.doctor.generated.resources.financesSortA11y
import shifa.doctor.generated.resources.financesStatusPartlyRefunded
import shifa.doctor.generated.resources.financesUnavailable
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
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.DataTable
import shifa.doctor.ui.widgets.DataTableSkeleton
import shifa.doctor.ui.widgets.EmptyState
import shifa.doctor.ui.widgets.LocalWideLayout
import shifa.doctor.ui.widgets.ShifaDropdown
import shifa.doctor.ui.widgets.ShifaLink
import shifa.doctor.ui.widgets.ShifaLoadError
import shifa.doctor.ui.widgets.ShifaPager
import shifa.doctor.ui.widgets.ShifaSearchField
import shifa.doctor.ui.widgets.ShifaSecondaryButton
import shifa.doctor.ui.widgets.ShifaTag
import shifa.doctor.ui.widgets.StatusBadge
import shifa.doctor.ui.widgets.TableColumn
import shifa.doctor.ui.widgets.TableSort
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
                                (e as? ApiException)?.status == 403 -> it.copy(loading = false, forbidden = true)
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

    /** 12 rows when wide, 8 on a phone; the first call starts the first read, a change reads page 0. */
    fun pageSize(wide: Boolean) {
        val size = if (wide) WIDE_PAGE else PHONE_PAGE
        if (started && size == _state.value.pageSize) return
        started = true
        // A phone has no column headers: it shows the default order. The old rows had another page size: not shown.
        _state.update {
            it.copy(pageSize = size, page = 0, shownPage = 0, rows = null, sort = if (wide) it.sort else NEWEST_FIRST)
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
) {
    // One view model per clinic: coming back to the tab keeps the page; a new link refocuses it.
    val vm = viewModel(key = "finances-history-${clinic.clinicId}") { HistoryViewModel(clinic, focusRef) }
    val state by vm.state.collectAsStateWithLifecycle()
    val wide = LocalWideLayout.current
    LaunchedEffect(vm, focusRef) {
        vm.focus(focusRef)
        if (focusRef != null) host.focusTaken(focusRef)
    }
    LaunchedEffect(vm, wide) { vm.pageSize(wide) }
    LaunchedEffect(state.forbidden) { if (state.forbidden) host.noAccess() }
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
            open = vm::open,
        ),
    )
    state.openRef?.let { ref ->
        PaymentDetailSheet(
            clinic,
            ref,
            "history",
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
)

/** Stateless: the filters, the focus note, then the table (wide) or the cards (phone) with the pager, or a state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryScreenContent(
    state: HistoryUiState,
    actions: HistoryActions,
) {
    val wide = LocalWideLayout.current
    PullToRefreshBox(state.loading && state.rows != null, actions.load, Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = if (wide) ShifaSpacing.Inset.Lg else ShifaSize.S120),
            verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Stack.Md),
        ) {
            Filters(state, actions, wide)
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
            Body(state, actions, wide)
        }
    }
}

@Composable
private fun Body(
    state: HistoryUiState,
    actions: HistoryActions,
    wide: Boolean,
) {
    val rows = state.rows
    val error = state.error
    when {
        state.unavailable ->
            EmptyState(tr(Res.string.financesUnavailable), Res.drawable.ic_wallet_22) {
                ShifaSecondaryButton(tr(Res.string.retry), actions.load)
            }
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
            if (wide) {
                Table(state, rows, actions)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S8)) {
                    rows.forEach { Card(it, state) { actions.open(it.ref) } }
                }
            }
            Footer(state, rows, actions, wide)
        }
    }
}

/** Search and the four filters: in one line when wide, the search over two pairs on a phone. */
@Composable
private fun Filters(
    state: HistoryUiState,
    actions: HistoryActions,
    wide: Boolean,
) {
    // Which dropdown is open (one at a time).
    var open by remember { mutableStateOf<Int?>(null) }

    @Composable
    fun <T> Choice(
        n: Int,
        label: String,
        options: List<Pair<T, String>>,
        value: T,
        pick: (T) -> Unit,
        modifier: Modifier,
    ) = ShifaDropdown(
        label,
        options.map { it.second },
        options.firstOrNull { it.first == value }?.second,
        { pick(options[it].first) },
        open == n,
        { open = if (it) n else null },
        modifier,
    )

    val search: @Composable (Modifier) -> Unit = {
        ShifaSearchField(state.query, actions.query, tr(Res.string.financesHistorySearchHint), it)
    }
    val filters: List<@Composable (Modifier) -> Unit> =
        listOf(
            {
                Choice(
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
                    2,
                    tr(Res.string.doctor),
                    listOf<Pair<Long?, String>>(null to tr(Res.string.financesAllDoctors)) +
                        state.doctors.map { d -> d.id to historyCellText(d.name) },
                    state.doctorId,
                    actions.doctor,
                    it,
                )
            },
            {
                Choice(
                    3,
                    tr(Res.string.financesPeriod),
                    listOf(
                        "all" to tr(Res.string.clinicFinanceMonthAllTime),
                        "mtd" to tr(Res.string.financesPeriodThisMonth),
                        "30d" to tr(Res.string.financesPeriodLast30),
                        "3m" to tr(Res.string.financesPeriodLast3Months),
                        "6m" to tr(Res.string.financesPeriodLast6Months),
                    ),
                    state.period,
                    actions.period,
                    it,
                )
            },
        )
    Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
        if (wide) {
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
) {
    val columns =
        listOf(
            Triple(Res.string.financesColId, ID_WEIGHT, "ref"),
            Triple(Res.string.patient, PERSON_WEIGHT, "patient"),
            Triple(Res.string.financesColAppointment, WHEN_WEIGHT, "appointment"),
            Triple(Res.string.financesServiceLabel, SERVICE_WEIGHT, "service"),
            Triple(Res.string.financesColPrice, PRICE_WEIGHT, "amount"),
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
    ) { row, column ->
        when (column) {
            0 -> Cell(payRef(row.ref), bold = true)
            1 ->
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S2)) {
                    Cell(historyCellText(row.patientName), bold = true)
                    Small(historyCellText(row.doctorName))
                }
            2 -> Cell(historyCellText(historyTimeText(row.appointmentStartAt, state.zone)))
            3 -> Cell(historyCellText(row.serviceTitle))
            // An amount wraps and is never cut (a narrow table at 768).
            4 ->
                Text(
                    moneyText(row.amountMinor, row.currency),
                    style = ShifaTextStyles.tableCell(),
                    color = if (row.status == "REFUNDED") ShifaColors.Text.Secondary else ShifaColors.Text.Primary,
                )
            5 ->
                Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S4)) {
                    ShifaTag(channelLabel(row.channel))
                    Small(
                        tr(
                            Res.string.financesMethodOn,
                            methodLabel(row),
                            historyCellText(historyDateText(row.paidAt, state.zone)),
                        ),
                    )
                }
            else -> StatusBadge(statusLabel(row.status, row.channel), tone = statusTone(row.status))
        }
    }
}

/** A phone row: `#PAY-n` and the status; patient and amount; "{service} · {date}, {time}"; the channel. */
@Composable
private fun Card(
    row: HistoryPayment,
    state: HistoryUiState,
    onClick: () -> Unit,
) = Column(
    Modifier
        .fillMaxWidth()
        .clip(ShifaRadius.ControlMd)
        .background(if (row.ref == state.focusRef) ShifaColors.Bg.Selected else ShifaColors.Bg.Surface)
        .clickable(role = Role.Button, onClick = onClick)
        .padding(ShifaSpacing.Inset.Sm),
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
        Text(
            moneyText(row.amountMinor, row.currency),
            style = ShifaTextStyles.panelTitle(),
            color = if (row.status == "REFUNDED") ShifaColors.Text.Secondary else ShifaColors.Text.Primary,
        )
    }
    Small("${historyCellText(row.serviceTitle)} · ${historyCellText(historyTimeText(row.paidAt, state.zone))}")
    ShifaTag(channelLabel(row.channel))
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

@Composable
private fun Cell(
    text: String,
    bold: Boolean = false,
) = Text(
    text,
    style = ShifaTextStyles.tableCell().let { if (bold) it.copy(fontWeight = FontWeight.Bold) else it },
    color = ShifaColors.Text.Primary,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

@Composable
private fun Small(text: String) =
    Text(
        text,
        style = ShifaTextStyles.metaSmall(),
        color = ShifaColors.Text.Tertiary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )

private const val ID_WEIGHT = 0.9f
private const val PERSON_WEIGHT = 1.6f
private const val WHEN_WEIGHT = 1.2f
private const val SERVICE_WEIGHT = 1.3f
private const val PRICE_WEIGHT = 1.1f
private const val CHANNEL_WEIGHT = 1.6f
private const val STATUS_WEIGHT = 1.3f

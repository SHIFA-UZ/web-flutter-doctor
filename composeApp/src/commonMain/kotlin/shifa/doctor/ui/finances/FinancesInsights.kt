package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.DrawableResource
import shifa.doctor.data.api.endpointMissing
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toUserMessage
import shifa.doctor.data.clinics.ClinicsRepository
import shifa.doctor.data.clinics.clinicsRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.finance.financesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.FinanceOption
import shifa.doctor.data.model.InsightHeatCell
import shifa.doctor.data.model.Insights
import shifa.doctor.data.model.MyClinic
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.bookingServiceNone
import shifa.doctor.generated.resources.clinicFinanceLoadFailed
import shifa.doctor.generated.resources.clinicServiceCurrencyLabel
import shifa.doctor.generated.resources.doctor
import shifa.doctor.generated.resources.financesAllDoctors
import shifa.doctor.generated.resources.financesAllPayments
import shifa.doctor.generated.resources.financesAtClinic
import shifa.doctor.generated.resources.financesBucketSummary
import shifa.doctor.generated.resources.financesBusiest
import shifa.doctor.generated.resources.financesChartByDoctor
import shifa.doctor.generated.resources.financesChartByService
import shifa.doctor.generated.resources.financesChartChannel
import shifa.doctor.generated.resources.financesChartHeat
import shifa.doctor.generated.resources.financesChartOverTime
import shifa.doctor.generated.resources.financesHeatFewer
import shifa.doctor.generated.resources.financesHeatMore
import shifa.doctor.generated.resources.financesInApp
import shifa.doctor.generated.resources.financesKpiCollected
import shifa.doctor.generated.resources.financesKpiRefundNote
import shifa.doctor.generated.resources.financesKpiToApprove
import shifa.doctor.generated.resources.financesKpiVsPrevious
import shifa.doctor.generated.resources.financesNoPaidVisits
import shifa.doctor.generated.resources.financesNoPaymentsInPeriod
import shifa.doctor.generated.resources.financesPaymentsCount
import shifa.doctor.generated.resources.financesPeriod
import shifa.doctor.generated.resources.financesPeriodLast30
import shifa.doctor.generated.resources.financesPeriodLast3Months
import shifa.doctor.generated.resources.financesPeriodLast6Months
import shifa.doctor.generated.resources.financesPeriodThisMonth
import shifa.doctor.generated.resources.financesRefundsCount
import shifa.doctor.generated.resources.financesShareOfCollected
import shifa.doctor.generated.resources.financesToApproveFoot
import shifa.doctor.generated.resources.financesUnavailable
import shifa.doctor.generated.resources.financesWeekOf
import shifa.doctor.generated.resources.ic_alert_circle_20
import shifa.doctor.generated.resources.ic_check_circle_20
import shifa.doctor.generated.resources.ic_phone_20
import shifa.doctor.generated.resources.ic_users_20
import shifa.doctor.generated.resources.ic_wallet_22
import shifa.doctor.generated.resources.other
import shifa.doctor.generated.resources.paymentRefunded
import shifa.doctor.generated.resources.retry
import shifa.doctor.ui.analytics.shortMonth
import shifa.doctor.ui.calendar.WEEKDAYS
import shifa.doctor.ui.clinic.staffColor
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.BarGroup
import shifa.doctor.ui.widgets.BarRow
import shifa.doctor.ui.widgets.ChartLegend
import shifa.doctor.ui.widgets.ChartSeries
import shifa.doctor.ui.widgets.DonutSlice
import shifa.doctor.ui.widgets.EmptyState
import shifa.doctor.ui.widgets.KpiCard
import shifa.doctor.ui.widgets.KpiTone
import shifa.doctor.ui.widgets.LocalWideLayout
import shifa.doctor.ui.widgets.ShifaBarChart
import shifa.doctor.ui.widgets.ShifaBarList
import shifa.doctor.ui.widgets.ShifaChip
import shifa.doctor.ui.widgets.ShifaDonut
import shifa.doctor.ui.widgets.ShifaDropdown
import shifa.doctor.ui.widgets.ShifaHeatMap
import shifa.doctor.ui.widgets.ShifaLink
import shifa.doctor.ui.widgets.ShifaLoadError
import shifa.doctor.ui.widgets.ShifaSecondaryButton
import shifa.doctor.ui.widgets.ShifaSkeleton
import shifa.doctor.ui.widgets.heatAlpha
import shifa.doctor.utils.Money
import shifa.doctor.utils.displayDate
import shifa.doctor.utils.displayDayMonth
import shifa.doctor.utils.displayTime
import shifa.doctor.utils.tr
import shifa.doctor.utils.trPlural
import kotlin.math.abs
import kotlin.math.ceil

@Stable
data class InsightsUiState(
    val period: String = "3m", // 30d | mtd | 3m | 6m
    val doctorId: Long? = null,
    val channel: String? = null, // null = all, else APP or CLINIC
    val currency: String? = null, // null = the server's default (the clinic's currency)
    val doctorOptions: List<FinanceOption> = emptyList(), // from the clinic roster (section 4.12)
    val data: Insights? = null,
    val loading: Boolean = true,
    val error: CodeBanner? = null,
    val unavailable: Boolean = false,
    val forbidden: Boolean = false, // a 403 arrived: the page shows no access
    val bucket: Int? = null, // the selected bar; null = the last one
)

/**
 * DOC-9: the clinic's collected money over a period, one currency per answer. Every figure, share and change is the
 * server's; the app only lays them out. The doctor filter is the clinic roster.
 */
class InsightsViewModel(
    private val clinic: MyClinic,
    private val repo: FinancesRepository = financesRepository,
    clinics: ClinicsRepository = clinicsRepository,
    private val tracker: Tracker = Tracking,
) : ViewModel() {
    private val _state = MutableStateFlow(InsightsUiState())
    val state: StateFlow<InsightsUiState> = _state.asStateFlow()

    // The read on its way and its number: only the newest read may write its answer.
    private var reading: Job? = null
    private var readNo = 0

    // The filters [InsightsUiState.data] was read with: a failed read for other filters drops it, so figures never
    // stand under filters they don't belong to.
    private var shownFilters: List<Any?>? = null

    private fun InsightsUiState.filters() = listOf(period, doctorId, channel, currency)

    init {
        viewModelScope.launch {
            val doctors = clinics.doctorOptions(clinic.clinicId)
            _state.update { it.copy(doctorOptions = doctors) }
        }
        load()
        // A confirm in Approvals, a refund in History: the figures read again.
        viewModelScope.launch { repo.changed.drop(1).collect { load() } }
    }

    fun load() {
        val s = _state.value
        val no = ++readNo
        reading?.cancel()
        _state.update { it.copy(loading = true, forbidden = false) }
        reading =
            viewModelScope.launch {
                val result = repo.insights(clinic.clinicId, s.period, s.doctorId, s.channel, s.currency)
                if (no != readNo) return@launch
                result.fold(
                    onSuccess = { d ->
                        shownFilters = s.filters()
                        _state.update {
                            it.copy(
                                data = d,
                                // The parameter goes with the control: no other currencies, no currency sent.
                                currency = it.currency.takeIf { d.otherCurrencies.isNotEmpty() },
                                loading = false,
                                error = null,
                                unavailable = false,
                                bucket = it.bucket?.takeIf { b -> b < d.trend.size },
                            )
                        }
                    },
                    onFailure = { e ->
                        _state.update {
                            when {
                                // No access: no figure stays in the view model either.
                                (e as? ApiException)?.status == 403 ->
                                    it.copy(loading = false, forbidden = true, data = null)
                                e.endpointMissing -> it.copy(loading = false, unavailable = true, error = null)
                                else -> {
                                    val kept = s.filters() == shownFilters
                                    it.copy(
                                        loading = false,
                                        unavailable = false,
                                        data = it.data.takeIf { kept },
                                        // The dropdown goes with the figures, so its parameter goes too (Retry reads
                                        // the clinic's currency).
                                        currency = it.currency.takeIf { kept },
                                        error =
                                            CodeBanner(
                                                e.toUserMessage(Res.string.clinicFinanceLoadFailed),
                                                requestId = e.requestId,
                                            ),
                                    )
                                }
                            }
                        }
                    },
                )
            }
    }

    fun period(v: String) = change { it.copy(period = v) }

    fun doctor(id: Long?) = change { it.copy(doctorId = id) }

    fun channel(v: String?) = change { it.copy(channel = v) }

    /** Another currency of [Insights.otherCurrencies]: the whole page reads again in it. */
    fun currency(code: String) = change { it.copy(currency = code) }

    /** A bar of the figures on screen; not while a read runs (the bars may belong to the filters before it). */
    fun selectBucket(i: Int) = _state.update { if (it.loading) it else it.copy(bucket = i) }

    // A filter change: the selected bar goes, the event, a new read. Locked while a read runs (section 3: the filters
    // are off during a reload; section 5 rule 13: the setter returns).
    private fun change(f: (InsightsUiState) -> InsightsUiState) {
        val before = _state.value
        if (before.loading || f(before) == before) return
        _state.value = f(before).copy(bucket = null)
        val s = _state.value
        tracker.track(FinancesEvents.InsightsFiltered(s.period, s.channel?.lowercase() ?: "all", s.doctorId != null))
        load()
    }
}

/**
 * One KPI tile's figures, all from the server: the compact amount with its code, the full one for screen readers,
 * the count and share its note prints, the change, and (To approve only) the other currencies' entries.
 */
internal data class TileFigures(
    val value: String,
    val full: String,
    val count: Long,
    val percent: Int = 0,
    val delta: String? = null,
    val deltaUp: Boolean = true,
    val elsewhere: String = "",
)

/**
 * Collected, In app, At the clinic, To approve. To approve prints the entry of the answer's currency with its own
 * count (with a doctor filter `toApprove.count` counts every doctor); the other currencies' entries are a second line,
 * never added.
 */
internal fun Insights.tiles(): List<TileFigures> {
    val c = currency
    val here = c?.let { toApprove.totals.firstOrNull { t -> t.currency == it } }
    val delta = collected.deltaPercent
    val deltaText = delta?.let { "${abs(it)}%" }

    fun sums(
        minor: Long,
        count: Long,
        percent: Int? = null,
    ) = TileFigures(compactText(minor, c), moneyText(minor, c), count, percent ?: 0)
    return listOf(
        sums(collected.collectedMinor, collected.paymentCount).copy(delta = deltaText, deltaUp = (delta ?: 0) >= 0),
        sums(app.collectedMinor, app.paymentCount, app.sharePercent),
        sums(clinic.collectedMinor, clinic.paymentCount, clinic.sharePercent),
        sums(here?.amountMinor ?: 0, here?.count ?: 0).copy(
            elsewhere = totalsText(toApprove.totals.filter { it.currency != c }),
        ),
    )
}

/** The currency dropdown's options: none (no dropdown) unless the server lists other currencies; never a mix. */
internal fun Insights.currencyOptions(): List<String> =
    if (otherCurrencies.isEmpty()) emptyList() else listOfNotNull(currency) + otherCurrencies

/** The heat map's rows (Monday to Saturday, Sunday only when it has a cell), its hours, and the counts. */
internal fun heatGrid(cells: List<InsightHeatCell>): Triple<List<Int>, List<Int>, List<List<Int>>> {
    val valid = cells.filter { it.weekday in 1..7 && it.hour in 0..23 }
    val days = (1..6) + listOfNotNull(7.takeIf { valid.any { it.weekday == 7 } })
    val hours = valid.map { it.hour }.distinct().sorted()
    val visits = valid.associate { (it.weekday to it.hour) to it.paidVisits.toInt() }
    val counts = days.map { d -> hours.map { h -> visits[d to h] ?: 0 } }
    return Triple(days, hours, counts)
}

/** The Insights tab (DOC-9): the clinic's collected money over a period. */
@Composable
internal fun InsightsTab(
    clinic: MyClinic,
    host: FinancesHost,
) {
    // One view model per clinic: coming back to the tab keeps the filters and the figures.
    val vm = viewModel(key = "finances-insights-${clinic.clinicId}") { InsightsViewModel(clinic) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.forbidden) { if (state.forbidden) host.noAccess() }
    InsightsScreenContent(
        state,
        InsightsActions(
            load = vm::load,
            period = vm::period,
            doctor = vm::doctor,
            channel = vm::channel,
            currency = vm::currency,
            selectBucket = vm::selectBucket,
        ),
    )
}

class InsightsActions(
    val load: () -> Unit = {},
    val period: (String) -> Unit = {},
    val doctor: (Long?) -> Unit = {},
    val channel: (String?) -> Unit = {},
    val currency: (String) -> Unit = {},
    val selectBucket: (Int) -> Unit = {},
)

/** Stateless: the filters, then the four tiles and the five chart cards, or a state. Phone and wide arrange the same. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InsightsScreenContent(
    state: InsightsUiState,
    actions: InsightsActions,
) {
    val wide = LocalWideLayout.current
    val data = state.data
    PullToRefreshBox(state.loading && data != null, actions.load, Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = if (wide) ShifaSpacing.Inset.Lg else ShifaSize.S120),
            verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Stack.Md),
        ) {
            Filters(state, actions, wide)
            val error = state.error
            when {
                state.unavailable ->
                    EmptyState(tr(Res.string.financesUnavailable), Res.drawable.ic_wallet_22) {
                        ShifaSecondaryButton(tr(Res.string.retry), actions.load)
                    }
                data == null && error != null ->
                    ShifaLoadError(
                        tr(error.text),
                        actions.load,
                        requestId = error.requestId,
                    )
                data == null -> Skeletons(wide)
                else -> {
                    codeBanner(error)?.let {
                        it()
                        ShifaLink(tr(Res.string.retry), actions.load)
                    }
                    Tiles(data, wide)
                    Charts(data, state.bucket, actions, wide)
                }
            }
        }
    }
}

/** Period and doctor dropdowns, the channel chips, and the currency dropdown when the server lists other currencies. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(
    state: InsightsUiState,
    actions: InsightsActions,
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

    val period: @Composable (Modifier) -> Unit = {
        Choice(
            0,
            tr(Res.string.financesPeriod),
            listOf(
                "30d" to tr(Res.string.financesPeriodLast30),
                "mtd" to tr(Res.string.financesPeriodThisMonth),
                "3m" to tr(Res.string.financesPeriodLast3Months),
                "6m" to tr(Res.string.financesPeriodLast6Months),
            ),
            state.period,
            actions.period,
            it,
        )
    }
    val doctor: @Composable (Modifier) -> Unit = {
        Choice(
            1,
            tr(Res.string.doctor),
            listOf<Pair<Long?, String>>(null to tr(Res.string.financesAllDoctors)) +
                state.doctorOptions.map { d -> d.id to historyCellText(d.name) },
            state.doctorId,
            actions.doctor,
            it,
        )
    }
    val chips: @Composable () -> Unit = {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm),
            verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm),
        ) {
            listOf(
                null to Res.string.financesAllPayments,
                "APP" to Res.string.financesInApp,
                "CLINIC" to Res.string.financesAtClinic,
            ).forEach { (code, label) -> ShifaChip(tr(label), state.channel == code, { actions.channel(code) }) }
        }
    }
    val currencies = state.data?.currencyOptions().orEmpty()
    val currency: (@Composable (Modifier) -> Unit)? =
        if (currencies.isEmpty()) {
            null
        } else {
            {
                Choice(
                    2,
                    tr(Res.string.clinicServiceCurrencyLabel),
                    currencies.map { c -> c to c },
                    state.data?.currency,
                    { c -> c?.let(actions.currency) },
                    it,
                )
            }
        }
    if (wide) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            period(Modifier.weight(1f))
            doctor(Modifier.weight(1f))
            Box(Modifier.weight(2f)) { chips() }
            currency?.invoke(Modifier.weight(1f))
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
                period(Modifier.weight(1f))
                doctor(Modifier.weight(1f))
            }
            chips()
            currency?.invoke(Modifier.fillMaxWidth())
        }
    }
}

/** Two columns on a phone, four when wide. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tiles(
    data: Insights,
    wide: Boolean,
) {
    val (collected, app, clinic, approve) = data.tiles()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8),
        verticalArrangement = Arrangement.spacedBy(ShifaSize.S8),
        maxItemsInEachRow = if (wide) 4 else 2,
    ) {
        val cell = Modifier.weight(1f)
        Tile(
            tr(Res.string.financesKpiCollected),
            collected,
            Res.drawable.ic_check_circle_20,
            KpiTone.Brand,
            // A refund lowers the period of the original payment, so an earlier period can change (O23).
            tr(Res.string.financesKpiRefundNote),
            cell,
        )
        Tile(
            tr(Res.string.financesInApp),
            app,
            Res.drawable.ic_phone_20,
            KpiTone.Info,
            trPlural(Res.plurals.financesShareOfCollected, app.count.toInt(), app.percent, app.count),
            cell,
        )
        Tile(
            tr(Res.string.financesAtClinic),
            clinic,
            Res.drawable.ic_users_20,
            KpiTone.Warn,
            trPlural(Res.plurals.financesShareOfCollected, clinic.count.toInt(), clinic.percent, clinic.count),
            cell,
        )
        Tile(
            tr(Res.string.financesKpiToApprove),
            approve,
            Res.drawable.ic_alert_circle_20,
            KpiTone.Err,
            trPlural(Res.plurals.financesToApproveFoot, approve.count.toInt(), approve.count) +
                approve.elsewhere.takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty(),
            cell,
        )
    }
}

@Composable
private fun Tile(
    label: String,
    figures: TileFigures,
    icon: DrawableResource,
    tone: KpiTone,
    note: String,
    modifier: Modifier,
) {
    val deltaNote = figures.delta?.let { tr(Res.string.financesKpiVsPrevious) }
    // Screen readers hear the full amount, not the compact one, and the change with its direction.
    val change = figures.delta?.let { (if (figures.deltaUp) "+" else "\u2212") + it }
    val described = listOfNotNull(label, figures.full, change, deltaNote, note).joinToString(", ")
    KpiCard(
        label,
        figures.value,
        icon,
        modifier.clearAndSetSemantics { contentDescription = described },
        tone,
        delta = figures.delta,
        deltaUp = figures.deltaUp,
        deltaNote = deltaNote,
        note = note,
    )
}

/** Wide: two columns, the first card across both. Phone: one column. */
@Composable
private fun Charts(
    data: Insights,
    bucket: Int?,
    actions: InsightsActions,
    wide: Boolean,
) {
    val cards: List<@Composable (Modifier) -> Unit> =
        listOf(
            { OverTime(data, bucket, actions, wide, it) },
            { ByService(data, it) },
            { ByDoctor(data, it) },
            { Heat(data, it) },
            { Channel(data, it) },
        )
    Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Stack.Md)) {
        if (wide) {
            cards.first()(Modifier.fillMaxWidth())
            cards.drop(1).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md)) {
                    pair.forEach { it(Modifier.weight(1f)) }
                }
            }
        } else {
            cards.forEach { it(Modifier.fillMaxWidth()) }
        }
    }
}

/** A white card with its title; [empty] draws its own empty line instead of a chart of zeros. */
@Composable
private fun ChartCard(
    title: String,
    empty: Boolean,
    modifier: Modifier,
    emptyText: String = tr(Res.string.financesNoPaymentsInPeriod),
    content: @Composable () -> Unit,
) = Column(
    modifier.background(ShifaColors.Bg.Surface, ShifaRadius.ControlLg).padding(ShifaSpacing.Inset.Md),
    verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Md),
) {
    Text(
        title,
        Modifier.semantics { heading() },
        style = ShifaTextStyles.panelTitle(),
        color = ShifaColors.Text.Primary,
    )
    if (empty) Small(emptyText) else content()
}

@Composable
private fun channelSeries() =
    listOf(
        ChartSeries(tr(Res.string.financesInApp), ShifaColors.Chart.Series1),
        ChartSeries(tr(Res.string.financesAtClinic), ShifaColors.Chart.Series3),
    )

private fun localDay(text: String?): LocalDate? = text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

@Composable
private fun OverTime(
    data: Insights,
    bucket: Int?,
    actions: InsightsActions,
    wide: Boolean,
    modifier: Modifier,
) = ChartCard(
    tr(Res.string.financesChartOverTime),
    data.collected.paymentCount == 0L || data.trend.isEmpty(),
    modifier,
) {
    val c = data.currency
    val monthly = data.period.bucket == "MONTH"
    val series = channelSeries()

    @Composable
    fun label(from: String?) =
        localDay(from)?.let { if (monthly) tr(shortMonth(it.monthNumber)) else displayDayMonth(it) } ?: "—"
    val groups = data.trend.map { BarGroup(label(it.from), listOf(it.appCollectedMinor, it.clinicCollectedMinor)) }
    val selected = (bucket ?: data.trend.lastIndex).coerceIn(0, data.trend.lastIndex)
    ShifaBarChart(
        series,
        groups,
        tr(Res.string.financesChartOverTime),
        selected = selected,
        onSelect = actions.selectBucket,
        axisLabel = { if (c == null) "—" else Money.compact(it, c) },
        labelEvery = ceil(groups.size / if (wide) 9.0 else 5.0).toInt(),
    )
    ChartLegend(series)
    val b = data.trend[selected]
    val day = localDay(b.from)
    val title =
        when {
            day == null -> "—"
            monthly -> "${tr(shortMonth(day.monthNumber))} ${day.year}"
            else -> tr(Res.string.financesWeekOf, displayDate(day))
        }
    Small(
        "$title · " +
            trPlural(
                Res.plurals.financesBucketSummary,
                b.paymentCount.toInt(),
                moneyText(b.collectedMinor, c),
                b.paymentCount,
            ),
    )
}

@Composable
private fun ByService(
    data: Insights,
    modifier: Modifier,
) = ChartCard(
    tr(Res.string.financesChartByService),
    data.collected.paymentCount == 0L || (data.byService.items.isEmpty() && data.byService.otherPaymentCount == 0L),
    modifier,
) {
    val c = data.currency
    val s = data.byService
    val series = channelSeries()
    Small(trPlural(Res.plurals.financesPaymentsCount, data.collected.paymentCount.toInt(), data.collected.paymentCount))
    val rows =
        s.items.map {
            BarRow(
                it.serviceTitle ?: tr(Res.string.bookingServiceNone),
                trPlural(Res.plurals.financesPaymentsCount, it.paymentCount.toInt(), it.paymentCount),
                compactText(it.collectedMinor, c),
                listOf(it.appCollectedMinor, it.clinicCollectedMinor),
            )
        } +
            listOfNotNull(
                // The server's rest; no split is sent, so the row has no bar.
                BarRow(
                    tr(Res.string.other),
                    trPlural(Res.plurals.financesPaymentsCount, s.otherPaymentCount.toInt(), s.otherPaymentCount),
                    compactText(s.otherCollectedMinor, c),
                    emptyList(),
                ).takeIf { s.otherPaymentCount > 0 },
            )
    ShifaBarList(series, rows)
    ChartLegend(series)
}

@Composable
private fun ByDoctor(
    data: Insights,
    modifier: Modifier,
) = ChartCard(
    tr(Res.string.financesChartByDoctor),
    data.collected.paymentCount == 0L || (data.byDoctor.items.isEmpty() && data.byDoctor.otherCollectedMinor == 0L),
    modifier,
) {
    val c = data.currency
    val d = data.byDoctor
    val other = d.otherCollectedMinor > 0
    val slices =
        d.items.mapIndexed { i, it -> DonutSlice(historyCellText(it.doctorName), it.collectedMinor, staffColor(i)) } +
            listOfNotNull(
                DonutSlice(tr(Res.string.other), d.otherCollectedMinor, ShifaColors.Chart.Grid).takeIf { other },
            )
    Donut(
        slices,
        compactText(data.collected.collectedMinor, c),
        tr(Res.string.financesKpiCollected),
        tr(Res.string.financesChartByDoctor),
    )
    d.items.forEachIndexed { i, it ->
        LegendLine(
            staffColor(i),
            historyCellText(it.doctorName),
            "${it.sharePercent ?: 0}% · " +
                trPlural(
                    Res.plurals.financesPaymentsCount,
                    it.paymentCount.toInt(),
                    it.paymentCount,
                ),
            compactText(it.collectedMinor, c),
        )
    }
    if (other) {
        LegendLine(
            ShifaColors.Chart.Grid,
            tr(Res.string.other),
            trPlural(Res.plurals.financesPaymentsCount, d.otherPaymentCount.toInt(), d.otherPaymentCount),
            compactText(d.otherCollectedMinor, c),
        )
    }
}

@Composable
private fun Heat(
    data: Insights,
    modifier: Modifier,
) = ChartCard(
    tr(Res.string.financesChartHeat),
    data.collected.paymentCount == 0L || data.heatmap.isEmpty(),
    modifier,
    emptyText =
        if (data.collected.paymentCount == 0L) {
            tr(Res.string.financesNoPaymentsInPeriod)
        } else {
            tr(Res.string.financesNoPaidVisits)
        },
) {
    val (days, hours, counts) = heatGrid(data.heatmap)
    ShifaHeatMap(
        days.map { tr(WEEKDAYS[it - 1]) },
        hours.map { it.toString().padStart(2, '0') },
        counts,
        tr(Res.string.financesChartHeat),
    )
    val day = data.busiestWeekday?.let { WEEKDAYS.getOrNull(it - 1) }
    val hour = data.busiestHour?.takeIf { it in 0..23 }
    Small(
        if (day != null && hour != null) {
            tr(Res.string.financesBusiest, tr(day), hourText(hour), hourText((hour + 1) % 24))
        } else {
            tr(Res.string.financesNoPaidVisits)
        },
    )
    // The scale: the cell colours from the faintest to the strongest.
    Row(
        horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Small(tr(Res.string.financesHeatFewer))
        (1..SCALE_STEPS).forEach {
            Box(
                Modifier
                    .size(ShifaSize.S12)
                    .background(ShifaColors.Chart.Series1.copy(alpha = heatAlpha(it, SCALE_STEPS)), ShifaRadius.Xs),
            )
        }
        Small(tr(Res.string.financesHeatMore))
    }
}

private fun hourText(h: Int) = displayTime(LocalTime(h, 0))

@Composable
private fun Channel(
    data: Insights,
    modifier: Modifier,
) = ChartCard(tr(Res.string.financesChartChannel), data.collected.paymentCount == 0L, modifier) {
    val c = data.currency
    val (app, clinic, collected) = Triple(data.app, data.clinic, data.collected)
    Donut(
        listOf(
            DonutSlice(tr(Res.string.financesInApp), app.collectedMinor, ShifaColors.Chart.Series1),
            DonutSlice(tr(Res.string.financesAtClinic), clinic.collectedMinor, ShifaColors.Chart.Series3),
        ),
        "${app.sharePercent ?: 0}%",
        tr(Res.string.financesInApp),
        tr(Res.string.financesChartChannel),
    )
    LegendLine(
        ShifaColors.Chart.Series1,
        tr(Res.string.financesInApp),
        trPlural(Res.plurals.financesPaymentsCount, app.paymentCount.toInt(), app.paymentCount),
        moneyText(app.collectedMinor, c),
    )
    LegendLine(
        ShifaColors.Chart.Series3,
        tr(Res.string.financesAtClinic),
        trPlural(Res.plurals.financesPaymentsCount, clinic.paymentCount.toInt(), clinic.paymentCount),
        moneyText(clinic.collectedMinor, c),
    )
    LegendLine(
        ShifaColors.Chart.Grid,
        tr(Res.string.paymentRefunded),
        trPlural(Res.plurals.financesRefundsCount, collected.refundCount.toInt(), collected.refundCount),
        moneyText(collected.refundedMinor, c),
    )
}

@Composable
private fun Donut(
    slices: List<DonutSlice>,
    title: String,
    meta: String,
    summary: String,
) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    ShifaDonut(slices, title, summary, centerMeta = meta)
}

/** A colour dot, a label over its meta line, and the amount. */
@Composable
private fun LegendLine(
    color: Color,
    label: String,
    meta: String,
    value: String,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(ShifaSize.S10).background(color, ShifaRadius.Xs))
    Column(Modifier.weight(1f)) {
        Text(
            label,
            style = ShifaTextStyles.legend(),
            color = ShifaColors.Text.Primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Small(meta)
    }
    Text(value, style = ShifaTextStyles.legend(), color = ShifaColors.Text.Primary)
}

/** First load: four tile shapes and two card shapes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Skeletons(wide: Boolean) =
    Column(verticalArrangement = Arrangement.spacedBy(ShifaSpacing.Stack.Md)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShifaSize.S8),
            verticalArrangement = Arrangement.spacedBy(ShifaSize.S8),
            maxItemsInEachRow = if (wide) 4 else 2,
        ) {
            repeat(4) { ShifaSkeleton(Modifier.weight(1f).height(ShifaSize.S120), ShifaRadius.ControlLg) }
        }
        repeat(2) { ShifaSkeleton(Modifier.fillMaxWidth().height(ShifaSize.S240), ShifaRadius.ControlLg) }
    }

@Composable
private fun Small(text: String) = Text(text, style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Tertiary)

private const val SCALE_STEPS = 4

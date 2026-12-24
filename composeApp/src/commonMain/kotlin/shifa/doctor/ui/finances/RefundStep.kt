package shifa.doctor.ui.finances

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import shifa.doctor.data.api.IdempotencyKeys
import shifa.doctor.data.api.refusedForSure
import shifa.doctor.data.api.requestId
import shifa.doctor.data.api.toFailureReason
import shifa.doctor.data.api.toMoneyWriteMessage
import shifa.doctor.data.api.unsure
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.calendarRepository
import shifa.doctor.data.finance.FinancesRepository
import shifa.doctor.data.finance.financesRepository
import shifa.doctor.data.model.ApiException
import shifa.doctor.data.model.PaymentDetail
import shifa.doctor.data.model.RefundRequest
import shifa.doctor.data.tracking.Tracker
import shifa.doctor.data.tracking.Tracking
import shifa.doctor.data.tracking.amountBucket
import shifa.doctor.data.tracking.events.FinancesEvents
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.amountGreaterThanZero
import shifa.doctor.generated.resources.back
import shifa.doctor.generated.resources.close
import shifa.doctor.generated.resources.financesReason
import shifa.doctor.generated.resources.financesRefundAlready
import shifa.doctor.generated.resources.financesRefundAmount
import shifa.doctor.generated.resources.financesRefundCardUnavailable
import shifa.doctor.generated.resources.financesRefundCardWarning
import shifa.doctor.generated.resources.financesRefundClinicWarning
import shifa.doctor.generated.resources.financesRefundFailed
import shifa.doctor.generated.resources.financesRefundFull
import shifa.doctor.generated.resources.financesRefundInFull
import shifa.doctor.generated.resources.financesRefundKept
import shifa.doctor.generated.resources.financesRefundLeft
import shifa.doctor.generated.resources.financesRefundPart
import shifa.doctor.generated.resources.financesRefundPayment
import shifa.doctor.generated.resources.financesRefundReasonCancelled
import shifa.doctor.generated.resources.financesRefundReasonComplaint
import shifa.doctor.generated.resources.financesRefundReasonNone
import shifa.doctor.generated.resources.financesRefundReasonNotProvided
import shifa.doctor.generated.resources.financesRefundReasonOvercharge
import shifa.doctor.generated.resources.financesRefundRouteCard
import shifa.doctor.generated.resources.financesRefundRouteClinic
import shifa.doctor.generated.resources.financesRefundTo
import shifa.doctor.generated.resources.financesRefundTooMuch
import shifa.doctor.generated.resources.ic_alert_circle_16
import shifa.doctor.generated.resources.other
import shifa.doctor.generated.resources.paymentPaid
import shifa.doctor.generated.resources.retry
import shifa.doctor.ui.clinic.priceText
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.codeBanner
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.widgets.DialogTone
import shifa.doctor.ui.widgets.OptionItem
import shifa.doctor.ui.widgets.ShifaBanner
import shifa.doctor.ui.widgets.ShifaBannerType
import shifa.doctor.ui.widgets.ShifaChip
import shifa.doctor.ui.widgets.ShifaDialogSheet
import shifa.doctor.ui.widgets.ShifaDropdown
import shifa.doctor.ui.widgets.ShifaInputField
import shifa.doctor.ui.widgets.ShifaOptionList
import shifa.doctor.ui.widgets.ShifaSlider
import shifa.doctor.utils.Money
import shifa.doctor.utils.PracticeClock
import shifa.doctor.utils.tr
import kotlin.math.roundToLong

private const val AMOUNT_MAX = 20
private val QUICK_PERCENTS = listOf(25L, 50L, 75L)
private val ROUTES = listOf("CLINIC", "CARD")

// The reason codes (section 4.1) with their labels; null = no reason. The payment detail reads its refund lines from it too.
internal val REFUND_REASONS: List<Pair<String?, StringResource>> =
    listOf(
        null to Res.string.financesRefundReasonNone,
        "VISIT_CANCELLED" to Res.string.financesRefundReasonCancelled,
        "SERVICE_NOT_PROVIDED" to Res.string.financesRefundReasonNotProvided,
        "OVERCHARGE" to Res.string.financesRefundReasonOvercharge,
        "PATIENT_COMPLAINT" to Res.string.financesRefundReasonComplaint,
        "OTHER" to Res.string.other,
    )

/** An amount as the field shows it. UZS has whole sums only: rounded down, so it never reads more than is left. */
private fun amountText(
    minor: Long,
    currency: String,
): String = priceText(if (currency.equals("UZS", ignoreCase = true)) minor / 100 * 100 else minor, currency)

/**
 * [percent] of what can still be refunded, in minor units: rounded to the slider's step (UZS: 1 000 sums when the
 * payment is 100 000 sums or more, else 100; other currencies: one whole unit), never above what is left; 100 % is
 * exactly what is left. Arithmetic on one server amount, not a sum of rows.
 */
internal fun refundStep(
    payment: PaymentDetail,
    percent: Long,
): Long {
    val left = payment.refundableMinor
    if (left <= 0) return 0
    if (percent >= 100) return left
    val step =
        when {
            !payment.currency.equals("UZS", ignoreCase = true) -> 100L
            payment.amountMinor >= 10_000_000 -> 100_000L
            else -> 10_000L
        }
    val pct = percent.coerceAtLeast(0)
    val raw = left / 100 * pct + left % 100 * pct / 100 // never overflows
    return minOf((raw + step / 2) / step * step, left)
}

@Stable
data class RefundUiState(
    val payment: PaymentDetail, // replaced by a fresh read after a 409
    val amount: String = payment.currency?.let { amountText(payment.refundableMinor, it) }.orEmpty(), // as typed
    val route: String = "CLINIC",
    val reason: String? = null, // a reason code or null
    val busy: Boolean = false,
    val error: CodeBanner? = null,
    val unsure: Boolean = false, // unknown outcome: everything locked, only Retry and Close
    val refunded: Long? = null, // the refund went through: its amount
    val forbidden: Boolean = false, // 403: the opener shows no access
    val allLeft: Boolean = false, // Full or 100 % (and the step as it opens): exactly what is left, whatever is shown
) {
    // The step opens only with a currency (PaymentDetail.canRefund). UZS is typed in whole sums: the whole sums of what
    // is left mean all of it, tiyin included, so nothing stays behind that could never be refunded (also less than one
    // sum: [allLeft]).
    val amountMinor: Long?
        get() =
            payment.currency?.let { c ->
                val left = payment.refundableMinor
                if (allLeft) return@let left
                Money.parse(amount, c)?.let { m ->
                    if (c.equals("UZS", ignoreCase = true) && m > 0 && m == left / 100 * 100) left else m
                }
            }
    val cardAllowed: Boolean get() = "CARD" in payment.refundRoutes
    val full: Boolean get() = amountMinor == payment.refundableMinor && payment.refundedMinor == 0L

    // Above 0, not above what is left, not above the backend's cap ([amountError] says which).
    val valid: Boolean get() = payment.canRefund && amountError == null

    /** The amount field's error, as typed (its argument is what can be refunded). */
    val amountError: StringResource?
        get() =
            // Above the backend's cap, a fraction UZS has none of, or a number too long to read: not "more than 0".
            amountProblem(amount, amountMinor, payment.currency) ?: when {
                (amountMinor ?: 0) <= 0 -> Res.string.amountGreaterThanZero
                (amountMinor ?: 0) > payment.refundableMinor -> Res.string.financesRefundTooMuch
                else -> null
            }

    /** The slider's position: the amount as a percentage of what is left (the kit's slider is 0–100). */
    val percent: Float
        get() {
            val left = payment.refundableMinor
            return if (left <= 0) 0f else ((amountMinor ?: 0).toFloat() * 100f / left.toFloat()).coerceIn(0f, 100f)
        }
}

/**
 * DOC-10 (section 4.10, Refund): one Idempotency-Key for the open step, kept until the outcome is known. A lost answer
 * locks the step (every setter returns at once) with Retry (same body, same key) and Close; Close drops the key and
 * the opener reads the payment again before anything else can be refunded. A 409 `CONFLICT` reads the payment again
 * and lowers the amount; a 403 goes to no access.
 */
class RefundViewModel(
    private val clinicId: Long,
    payment: PaymentDetail,
    private val repo: FinancesRepository = financesRepository,
    private val tracker: Tracker = Tracking,
    private val calendar: CalendarRepository = calendarRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(RefundUiState(payment, allLeft = true))
    val state: StateFlow<RefundUiState> = _state.asStateFlow()
    private val keys = IdempotencyKeys()
    private var closed = false

    private fun edit(change: (RefundUiState) -> RefundUiState) =
        _state.update { s -> if (s.busy || s.unsure) s else change(s).copy(error = null) }

    /** Text with any other character is ignored, not stripped (as the confirm sheet's amount). */
    fun amount(text: String) {
        if (text.length <= AMOUNT_MAX && text.all { c -> c.isDigit() || c in " .," }) {
            edit { it.copy(amount = text, allLeft = false) }
        }
    }

    /** The slider and the quick chips: a percentage of what is left, on the step; 100 % is all of it. */
    fun percent(p: Float) =
        edit { s ->
            val pct = p.roundToLong()
            s.payment.currency?.let { c ->
                s.copy(amount = amountText(refundStep(s.payment, pct), c), allLeft = pct >= 100)
            } ?: s
        }

    fun route(r: String) = edit { s -> if (r == "CARD" && !s.cardAllowed) s else s.copy(route = r) }

    fun reason(code: String?) = edit { it.copy(reason = code) }

    /**
     * Back or Close: false while a send runs (the step stays). It ends the intent: the key goes, nothing more is sent
     * from this step, and after an unknown outcome every Finances list reads again (the opener reads the payment).
     */
    fun back(): Boolean {
        val s = _state.value
        if (s.busy) return false
        closed = true
        keys.done()
        if (s.unsure) {
            repo.touch()
            dropVisitDays()
        }
        return true
    }

    fun send() {
        val s = _state.value
        if (s.busy || s.refunded != null || s.forbidden || closed) return
        val currency = s.payment.currency ?: return
        val minor = s.amountMinor
        if (minor == null || !s.valid) return // the field says why; the button is off
        // route() and readAgain() keep CARD to a payment that lists it.
        val body = RefundRequest(minor, s.route, s.reason)
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            repo.refund(clinicId, s.payment.ref, body, keys.current()).fold(
                {
                    keys.done()
                    dropVisitDays()
                    tracker.track(
                        FinancesEvents.RefundRecorded(
                            body.route.lowercase(),
                            amountBucket(minor, currency),
                            s.full,
                            body.reasonCode?.lowercase() ?: "none",
                        ),
                    )
                    _state.update { it.copy(busy = false, unsure = false, refunded = minor) }
                },
                { e -> failed(e, body.route) },
            )
        }
    }

    // The visit's cached calendar days may still say paid (or "Refund owed"): the panel reads them again.
    private fun dropVisitDays() =
        calendar.dropDaysAround(PracticeClock.parseInstant(_state.value.payment.appointmentStartAt))

    private suspend fun failed(
        e: Throwable,
        route: String,
    ) {
        tracker.track(FinancesEvents.RefundFailed(route.lowercase(), e.toFailureReason()))
        // A code counts only on a sure refusal; anything that may have been saved is an unknown outcome first.
        val code = (e as? ApiException)?.code?.takeIf { e.refusedForSure }
        when {
            e is ApiException.Forbidden -> {
                keys.done()
                _state.update { it.copy(busy = false, forbidden = true) }
            }
            code == "CONFLICT" -> {
                keys.done()
                readAgain(e)
            }
            else -> {
                if (e.refusedForSure) keys.done()
                _state.update {
                    it.copy(
                        busy = false,
                        unsure = e.unsure(it.unsure),
                        error =
                            CodeBanner(
                                e.toMoneyWriteMessage(Res.string.financesRefundFailed),
                                requestId = e.requestId,
                            ),
                    )
                }
            }
        }
    }

    /** Someone refunded meanwhile: the fresh payment replaces the old one and the amount comes down to what is left. */
    private suspend fun readAgain(e: Throwable) {
        val failedBanner = CodeBanner(Res.string.financesRefundFailed, requestId = e.requestId)
        repo.payment(clinicId, _state.value.payment.ref).fold(
            { fresh ->
                val left = fresh.refundableMinor
                val currency = fresh.currency
                _state.update { s ->
                    if (currency == null) {
                        // A payment without a currency cannot be refunded (rule 15): read as a failed read.
                        s.copy(busy = false, unsure = false, error = failedBanner)
                    } else {
                        s.copy(
                            payment = fresh,
                            amount = amountText(minOf(s.amountMinor ?: 0, left).coerceAtLeast(0), currency),
                            route = if ("CARD" in fresh.refundRoutes) s.route else "CLINIC",
                            busy = false,
                            unsure = false,
                            // Nothing left or no route: send stays off (valid needs canRefund); Back reloads the detail.
                            error =
                                if (fresh.canRefund) {
                                    CodeBanner(
                                        Res.string.financesRefundTooMuch,
                                        requestId = e.requestId,
                                        args = listOf(moneyText(left, currency)),
                                    )
                                } else {
                                    failedBanner
                                },
                        )
                    }
                }
            },
            { r ->
                _state.update {
                    it.copy(busy = false, unsure = false, forbidden = r is ApiException.Forbidden, error = failedBanner)
                }
            },
        )
    }
}

/**
 * The refund step of the payment sheet (DOC-10); [onRefunded] gets the refunded amount in minor units. [vm] lives in
 * the step's own store, held by the opener above its sheet host: the key and the typed amount go when the opener leaves
 * the step, never when a resize across 560 swaps the tray and the dialog.
 */
@Composable
internal fun RefundStep(
    vm: RefundViewModel,
    onBack: () -> Unit,
    onRefunded: (Long) -> Unit,
    onForbidden: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.refunded) { state.refunded?.let(onRefunded) }
    LaunchedEffect(state.forbidden) { if (state.forbidden) onForbidden() }
    RefundContent(state, RefundActions(vm::amount, vm::percent, vm::route, vm::reason, vm::send, onBack))
}

/** The refund step's callbacks; the defaults do nothing (previews). */
internal class RefundActions(
    val amount: (String) -> Unit = {},
    val percent: (Float) -> Unit = {},
    val route: (String) -> Unit = {},
    val reason: (String?) -> Unit = {},
    val send: () -> Unit = {},
    val back: () -> Unit = {},
)

@Composable
private fun SummaryLine(
    label: String,
    value: String,
) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = ShifaTextStyles.metaSmall(), color = ShifaColors.Text.Secondary)
    Text(value, style = ShifaTextStyles.bodyText(), color = ShifaColors.Text.Primary)
}

@Composable
internal fun RefundContent(
    state: RefundUiState,
    actions: RefundActions,
) {
    val p = state.payment
    val currency = p.currency
    val minor = state.amountMinor ?: 0
    val left = p.refundableMinor
    // After a lost answer only Retry (the same body, the same key) and Close.
    val editable = !state.busy && !state.unsure
    // The banner (outcome unknown, failed, refunded meanwhile) comes into view: the body scrolls under the buttons.
    val banner = remember { BringIntoViewRequester() }
    LaunchedEffect(state.error) { if (state.error != null) inView(banner) }
    ShifaDialogSheet(
        tr(Res.string.financesRefundPayment),
        when {
            state.unsure -> tr(Res.string.retry)
            // The button names only an amount that can be refunded.
            !state.valid -> tr(Res.string.financesRefundPayment)
            state.full -> tr(Res.string.financesRefundInFull, moneyText(minor, currency))
            else -> tr(Res.string.financesRefundPart, moneyText(minor, currency))
        },
        actions.send,
        body = listOfNotNull(payRef(p.ref), p.patientName, p.serviceTitle).joinToString(" · "),
        tone = DialogTone.Destructive,
        cancelText = tr(if (state.unsure) Res.string.close else Res.string.back),
        onCancel = actions.back,
        confirmLoading = state.busy,
        confirmEnabled = state.valid,
    ) {
        state.error?.let { e -> codeBanner(e)?.let { Box(Modifier.bringIntoViewRequester(banner)) { it() } } }
        Column(
            Modifier
                .fillMaxWidth()
                .background(ShifaColors.Bg.Canvas, ShifaRadius.ControlMd)
                .padding(ShifaSize.S12),
            verticalArrangement = Arrangement.spacedBy(ShifaSize.S6),
        ) {
            SummaryLine(tr(Res.string.paymentPaid), moneyText(p.amountMinor, currency))
            if (p.refundedMinor > 0) {
                SummaryLine(
                    tr(Res.string.financesRefundAlready),
                    moneyText(-p.refundedMinor, currency),
                )
            }
            SummaryLine(tr(Res.string.financesRefundLeft), moneyText(left, currency))
        }
        val fieldError = state.amountError?.let { tr(it, moneyText(left, currency)) }
        // The field above the slider, not in its 88-wide value slot: a sum like "1 500 000" does not fit there.
        ShifaInputField(
            state.amount,
            actions.amount,
            tr(Res.string.financesRefundAmount, currency.orEmpty()),
            Modifier.fillMaxWidth(),
            // The line stays when empty, so the sheet keeps its height while the amount is typed.
            supportingText = fieldError.orEmpty(),
            isError = fieldError != null,
            enabled = editable,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        ShifaSlider(
            state.percent,
            actions.percent,
            tr(Res.string.financesRefundPart, moneyText(minor.coerceIn(0, left), currency)),
            tr(Res.string.financesRefundKept, moneyText((left - minor).coerceAtLeast(0), currency)),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ShifaSize.S6),
        ) {
            // One chip at most: on a tiny payment several percentages round to the same amount (the largest wins).
            val chosen = (QUICK_PERCENTS + 100L).lastOrNull { refundStep(p, it) == minor }
            QUICK_PERCENTS.forEach { pct ->
                ShifaChip("$pct%", chosen == pct, { actions.percent(pct.toFloat()) })
            }
            ShifaChip(tr(Res.string.financesRefundFull, moneyText(left, currency)), chosen == 100L, {
                actions.percent(100f)
            })
        }
        Column(verticalArrangement = Arrangement.spacedBy(ShifaSize.S6)) {
            Text(
                tr(Res.string.financesRefundTo),
                style = ShifaTextStyles.kpiLabel(),
                color = ShifaColors.Text.Secondary,
            )
            ShifaOptionList(
                listOf(
                    OptionItem(tr(Res.string.financesRefundRouteClinic), selected = state.route == "CLINIC"),
                    OptionItem(
                        tr(Res.string.financesRefundRouteCard),
                        selected = state.route == "CARD",
                        sub = tr(Res.string.financesRefundCardUnavailable).takeIf { !state.cardAllowed },
                        enabled = state.cardAllowed,
                    ),
                ),
                { i -> actions.route(ROUTES[i]) },
                role = Role.RadioButton,
            )
        }
        var open by remember { mutableStateOf(false) }
        ShifaDropdown(
            tr(Res.string.financesReason),
            REFUND_REASONS.map { tr(it.second) },
            tr(REFUND_REASONS.firstOrNull { it.first == state.reason }?.second ?: Res.string.financesRefundReasonNone),
            { i ->
                open = false
                REFUND_REASONS.getOrNull(i)?.let { actions.reason(it.first) }
            },
            open,
            { open = it && editable },
            Modifier.fillMaxWidth(),
        )
        // The hand-over instruction only for an amount that can be sent, and never after a lost answer: the money may
        // already have been handed back. While the amount can't be sent its place stays (unseen, unread), so the sheet
        // keeps its height with every key.
        if (!state.unsure) {
            val amount = moneyText(minor, currency)
            ShifaBanner(
                if (state.route == "CARD") {
                    tr(Res.string.financesRefundCardWarning, amount, p.providerName.orEmpty())
                } else {
                    tr(Res.string.financesRefundClinicWarning, amount)
                },
                Res.drawable.ic_alert_circle_16,
                ShifaBannerType.Warning,
                if (state.valid) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
            )
        }
    }
}
